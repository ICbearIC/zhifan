'use strict';
// Pictures live outside the text bank and localStorage. A single exported JSON reunites them.
const Media=(()=>{
  const maxImage=8*1024*1024,maxBank=48*1024*1024,storeName='pictures';
  const safeKey=s=>s!=='prototype'&&!Object.hasOwn(Object.prototype,s);
  const validId=s=>typeof s==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(s)&&safeKey(s);
  function check(ok,message){
    if(!ok)throw new Error(message);
  }
  function checkCourse(id){
    check(typeof id==='string'&&/^[A-Za-z][A-Za-z0-9_-]{0,127}$/.test(id)&&safeKey(id),'图片所属的课程编号无效');
  }
  function checkSize(size){
    check(size<=maxBank,'含图片的题库不能超过 48 MiB，请分批导出或压缩图片');
  }
  function format(header){
    if(header.startsWith('\xff\xd8\xff'))return 'jpeg';
    if(header.startsWith('\x89PNG\r\n\x1a\n'))return 'png';
    if(header.startsWith('RIFF')&&header.slice(8,12)==='WEBP')return 'webp';
    if(/^GIF8[79]a/.test(header))return 'gif';
    throw Error('无法识别图片，请选择 JPG、PNG、WebP 或 GIF 文件');
  }
  async function readImage(file){
    check(file&&typeof file.arrayBuffer==='function','请先选择图片文件');
    check(file.size<=maxImage,'每张图片不能超过 8 MiB');
    const bytes=new Uint8Array(await file.arrayBuffer());
    check(bytes.length<=maxImage,'每张图片不能超过 8 MiB');
    const type=format(String.fromCharCode(...bytes.subarray(0,12)));
    // Chunk boundaries must fall on a multiple of three bytes to avoid internal padding.
    let url='data:image/'+type+';base64,';
    for(let i=0;i<bytes.length;i+=24576)url+=btoa(String.fromCharCode(...bytes.subarray(i,i+24576)));
    return url;
  }
  function verified(url){
    const prefix=typeof url==='string'&&/^data:image\/(jpeg|png|webp|gif);base64,/.exec(url);
    check(prefix,'图片必须是 JPG、PNG、WebP 或 GIF 的 Base64 数据');
    const body=url.slice(prefix[0].length);
    check(body.length%4===0&&/^[A-Za-z0-9+/]+={0,2}$/.test(body),'图片的 Base64 数据无效');
    const padding=body.endsWith('==')?2:body.endsWith('=')?1:0;
    check(body.length/4*3-padding<=maxImage,'每张图片不能超过 8 MiB');
    check(format(atob(body.slice(0,16)))===prefix[1],'图片格式与文件头不一致');
    return url;
  }
  function validateImages(images){
    check(images&&typeof images==='object'&&!Array.isArray(images),'图片集合应按图片编号保存');
    const proto=Object.getPrototypeOf(images);
    check(!proto||!Object.getPrototypeOf(proto),'图片集合格式错误');
    let size=2;
    for(const [id,value] of Object.entries(images)){
      check(validId(id),'图片编号只能使用 1 至 64 位字母、数字、短横线或下划线，且不能使用保留名');
      size+=id.length+verified(value).length+6;
      checkSize(size);
    }
  }
  function extract(raw){
    check(typeof raw==='string','请提供题库文本');
    checkSize(raw.length);
    if(raw.length>maxBank/3)checkSize(new TextEncoder().encode(raw).byteLength);
    const plain={text:raw,images:{}};
    if(!/^\s*\{/.test(raw))return plain;
    let data;
    // A TSV question can begin with a brace. Leave format errors to the text parser.
    try{data=JSON.parse(raw.replace(/^\uFEFF/,''));}catch{return plain;}
    if(!Object.hasOwn(data,'images'))return plain;
    check(Object.keys(data).every(safeKey),'题库含有不允许的字段名');
    const images=data.images;
    validateImages(images);
    delete data.images;
    return {text:JSON.stringify(data),images};
  }
  function refs(item,side){
    const ids=new Set();
    const values=side==='question'?item?.figureIds:side==='answer'?item?.imageIds:null;
    if(Array.isArray(values)){
      for(const v of values){
        const id=Number.isSafeInteger(v)&&v>=0?String(v):v;
        if(validId(id))ids.add(id);
      }
    }
    if(side==='answer'&&Array.isArray(item?.pages)){
      for(const n of item.pages)if(Number.isSafeInteger(n)&&n>0)ids.add(String(n));
    }
    return [...ids];
  }

  function open(){
    return new Promise((resolve,reject)=>{
      const unavailable=()=>reject(Error('本地图片库不可用，请检查设备的存储设置'));
      let request;
      try{request=globalThis.indexedDB.open('zhifan-media-v1',1);}catch{return unavailable();}
      request.onupgradeneeded=()=>request.result.createObjectStore(storeName);
      request.onerror=unavailable;
      let blocked=false;
      request.onblocked=()=>{
        blocked=true;
        reject(Error('本地图片库被占用，请关闭其他练习页面后重试'));
      };
      request.onsuccess=()=>blocked?request.result.close():resolve(request.result);
    });
  }
  // Queue all requests synchronously. Resolve only after the complete transaction commits.
  async function transact(mode,queue){
    const db=await open();
    try{
      await new Promise((resolve,reject)=>{
        const fail=()=>reject(Error(mode==='readwrite'?'图片保存失败，请检查设备剩余空间':'读取图片失败，请检查本地存储设置'));
        let tx;
        try{
          tx=db.transaction(storeName,mode);
          tx.oncomplete=()=>resolve();
          tx.onabort=fail;
          queue(tx.objectStore(storeName));
        }catch{
          if(tx)tx.abort();
          fail();
        }
      });
    }finally{db.close();}
  }
  async function save(courseId,images){
    checkCourse(courseId);
    validateImages(images);
    const entries=Object.entries(images);
    if(!entries.length)return;
    await transact('readwrite',store=>{
      for(const [id,value] of entries)store.put(value,[courseId,id]);
    });
  }
  async function readMany(courseId,ids){
    const found=new Map();
    if(!ids.length||!globalThis.indexedDB)return found;
    await transact('readonly',store=>{
      for(const id of ids){
        const request=store.get([courseId,id]);
        request.onsuccess=()=>{if(request.result!==undefined)found.set(id,request.result);};
      }
    });
    return found;
  }
  async function get(courseId,id){
    checkCourse(courseId);
    if(Number.isSafeInteger(id)&&id>=0)id=String(id);
    check(validId(id),'图片编号无效');
    const result=await readMany(courseId,[id]);
    return result.has(id)?verified(result.get(id)):'';
  }
  async function collect(course,embedded={}){
    checkCourse(course.id);
    const ids=new Set(),required=new Set();
    for(const item of [...(course.cards||[]),...(course.quiz||[])]){
      // A page number can also be a text-only reference to an external textbook.
      for(const id of refs(item,'question'))required.add(id);
      for(const id of refs({imageIds:item.imageIds},'answer'))required.add(id);
      for(const id of refs(item,'answer'))ids.add(id);
    }
    for(const id of required)ids.add(id);
    const pending=[...ids].filter(id=>!Object.hasOwn(embedded,id));
    let saved;
    try{saved=await readMany(course.id,pending);}
    catch(error){
      if(pending.some(id=>required.has(id)))throw error;
      saved=new Map();
    }
    const missing=pending.filter(id=>required.has(id)&&!saved.has(id));
    check(!missing.length,'题库缺少图片 '+missing.slice(0,6).join('、')+'，请重新导入带图题库');
    const images={};
    for(const id of ids){
      if(!Object.hasOwn(embedded,id)){
        if(saved.has(id))images[id]=saved.get(id);
        continue;
      }
      const value=embedded[id];
      check(typeof value==='string','内置图片数据无效');
      images[id]=value.startsWith('data:')?value:'data:image/jpeg;base64,'+value;
    }
    validateImages(images);
    return images;
  }
  return {readImage,extract,refs,save,get,collect};
})();
if(typeof module!=='undefined')module.exports=Media;
