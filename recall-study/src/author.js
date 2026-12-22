'use strict';
// A course can arrive in batches. Remember which selected files already have an image ID.
const AIPictures=(()=>{
  const media=typeof module!=='undefined'&&module.exports?require('./media.js'):Media;
  const keys=[['figureFiles','figureIds'],['referenceFiles','imageIds']];
  const items=data=>[...(data.cards||[]),...(data.quiz||[])];
  const matchKey=name=>name.trim().normalize('NFC').toLowerCase();
  const limit=48*1024*1024;
  function names(item,key){
    const files=item[key];
    if(!Array.isArray(files))return [];
    return files.filter(v=>typeof v==='string'&&v.trim()).map(v=>v.trim());
  }
  function list(data){
    const unique=new Map();
    for(const x of items(data))for(const [field] of keys)for(const name of names(x,field)){
      const key=matchKey(name);
      if(!unique.has(key))unique.set(key,name);
    }
    return [...unique.values()];
  }
  function previous(data){
    // Count only mappings referenced by a question. An unused identifier may no longer exist.
    const used=new Set(items(data).flatMap(x=>[...media.refs(x,'question'),...media.refs(x,'answer')]));
    const saved=new Map();
    if(Array.isArray(data.attachmentFiles))for(const pair of data.attachmentFiles){
      if(Array.isArray(pair)&&typeof pair[0]==='string'&&used.has(pair[1]))saved.set(matchKey(pair[0]),pair[1]);
    }
    return saved;
  }
  function checkSize(bytes){
    if(bytes>limit)throw Error('带图题库超过 48 MiB，请先压缩图片或分成多套题库。');
  }
  async function bind(input,files=[]){
    const data=JSON.parse(JSON.stringify(input)),images={},missing=[];
    const wanted=list(data);
    const existing=previous(data);
    const needed=new Set(wanted.map(matchKey).filter(k=>!existing.has(k)));
    const byName=new Map();
    for(const file of files){
      if(!file||typeof file.name!=='string')continue;
      const key=matchKey(file.name);
      if(!needed.has(key))continue;
      if(byName.has(key)&&byName.get(key)!==file)throw Error('选中了多张同名图片“'+file.name+'”，请只保留一张。');
      byName.set(key,file);
    }
    const content=new Map();
    let bytes=0;
    const mappings=[];
    for(const name of wanted){
      const key=matchKey(name);
      if(!existing.has(key)){
        const file=byName.get(key);
        if(!file){missing.push(name);continue;}
        let src;
        try{src=await media.readImage(file);}
        catch(e){throw Error('图片“'+name+'”读取失败。'+e.message);}
        let id=content.get(src);
        if(!id){
          id='img-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2);
          bytes+=id.length+src.length+6;
          checkSize(bytes);
          content.set(src,id);
          images[id]=src;
        }
        existing.set(key,id);
      }
      mappings.push([name,existing.get(key)]);
    }
    if(mappings.length)data.attachmentFiles=mappings;
    else delete data.attachmentFiles;
    for(const x of items(data))for(const [field,refs] of keys){
      for(const filename of names(x,field)){
        const id=existing.get(matchKey(filename));
        if(id&&!(x[refs]||[]).some(v=>String(v)===id))(x[refs]??=[]).push(id);
      }
    }
    checkSize(bytes+new Blob([JSON.stringify(data)]).size+12);
    return {data,images,missing};
  }
  return {list,bind};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=AIPictures;

function refreshBankProgress(id){
  const k='zhifan.v1.'+id;
  const saved=JSON.parse(localStorage.getItem(k)||'null');
  if(saved)localStorage.setItem(k,JSON.stringify({...saved,sets:{},today:null,round:null}));
}

// Text is imported as a full bank. Attachments can be managed separately on an existing item.
function editPictures(id){
  const item=lookup.get(id);
  if(!item||course===BANK)return;
  const existing=new Map();
  for(const x of all)for(const side of ['question','answer']){
    visibleImages(x,side).forEach((key,i)=>{
      if(!existing.has(key))existing.set(key,(x.pages?.includes?.(Number(key))?'P'+key:imageLabel(x,side,key,i))+' · '+x.q.replace(/[{}]/g,'').slice(0,26));
    });
  }
  const options=[...existing].map(([key,name])=>`<option value="${esc(key)}">${esc(name)}</option>`).join('');
  function section(field,title,side){
    const count=visibleImages(item,side).length;
    return `<div class="imageField"><label>${title}<input id="${field}" type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple></label>
      <img id="${field}Local" alt="第一张新图预览" hidden>
      ${existing.size?`<label>复用本题库图片<select id="${field}Pick"><option value="">选择已有图片（可选）</option>${options}</select></label>
        <img id="${field}Preview" alt="所选图片预览" hidden>`:''}
      ${count?`<label><input id="${field}Clear" type="checkbox">从本题移除原有 ${count} 张图</label>`:''}</div>`;
  }
  modal('管理配图',`${item.stem?`<p>${esc(item.stem)}</p>`:''}<p>${esc(item.q)}</p>
    <div class="authorImages">
    ${section('authorFigures','题目图 · 答题前可看','question')}
    ${section('authorImages','参考图 · 揭晓后可看','answer')}
    <p>支持 JPG、PNG、WebP、GIF，每张最多 8 MiB。新图会追加到已有图片之后。移除图片不影响其他题目。</p></div>
    <p role="alert" id="authorError"></p>
    <button class="primary full" id="authorSave" data-act="savePictures" data-question="${esc(id)}">保存配图</button>`,'wide author');
  for(const field of ['authorFigures','authorImages']){
    $(field)?.addEventListener?.('change',e=>previewAttachment(e.target));
  }
}
async function savePictures(){
  const saveBtn=$('authorSave'),error=$('authorError');
  if(!saveBtn||saveBtn.disabled||course===BANK)return;
  const active=()=>$('authorSave')===saveBtn&&$('dialog').open;
  saveBtn.disabled=true;error.textContent='';
  try{
    const data=JSON.parse(JSON.stringify(course));
    const item=data.cards.concat(data.quiz).find(x=>x.id===saveBtn.dataset.question);
    if(!item)throw Error('找不到原题，请重新打开题库。');
    const images={};
    const inputs=[['authorFigures','figureIds','figureFiles'],['authorImages','imageIds','referenceFiles']].map(([field,name,names])=>({
      name,names,files:Array.from($(field).files||[]),clear:$(field+'Clear')?.checked,reuse:$(field+'Pick')?.value
    }));
    let bytes=0;
    const ids=new Map();
    for(const {files,name,names,clear,reuse} of inputs){
      if(clear){delete item[name];delete item[names];if(name==='imageIds')delete item.pages;}
      for(const file of files){
        const src=await Media.readImage(file);
        if(!ids.has(src)){
          bytes+=src.length;
          if(bytes>48*1024*1024)throw Error('附图过大，请先压缩图片。');
          const id='img-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2);
          ids.set(src,id);images[id]=src;
        }
        if(!(item[name]||[]).includes(ids.get(src)))(item[name]??=[]).push(ids.get(src));
      }
      if(reuse&&!Media.refs(item,name==='imageIds'?'answer':'question').includes(reuse))(item[name]??=[]).push(reuse);
    }
    if(!active())return;
    Courses.validate(data);
    if(Object.keys(images).length){
      const used=await Media.collect(data,images);
      if(new Blob([JSON.stringify({...data,images:used})]).size>48*1024*1024)throw Error('附图使题库超过 48 MiB，请压缩图片或拆分题库。');
      if(!active())return;
      await Media.save(data.id,images);
    }
    if(!active())return;
    Courses.add(BANK,localStorage,data,true);
    window.location.reload();
  }catch(e){error.textContent=e.message||'未能保存，请检查本地存储空间。';}
  finally{saveBtn.disabled=false;}
}
async function previewAttachment(input){
  const file=input.files?.[0],id=input.value;
  const img=$(input.id.endsWith('Pick')?input.id.replace('Pick','Preview'):input.id+'Local');
  img.hidden=true;
  if(!file&&!id)return;
  const error=$('authorError');
  error.textContent='';
  try{
    const src=file?await Media.readImage(file):await Media.get(course.id,id);
    if(id===input.value&&file===input.files?.[0]&&src){img.src=src;img.hidden=false;}
  }catch(e){error.textContent=e.message;}
}
