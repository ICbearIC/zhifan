'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const Media=require('../src/media.js');
const Courses=require('../src/courses.js');
const jpeg='data:image/jpeg;base64,/9j/2Q==';
const gif='data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==';
const deck={id:'test',title:'示例',topics:['一'],cards:[{id:'card',q:'Q',a:'A',ch:1}]};

test('从文件签名识别四种格式，长图分块编码保持原始数据，拒绝未知和超大文件',async()=>{
  for(const [type,magic] of [['jpeg','ffd8ff'],['png','89504e470d0a1a0a'],['gif','474946383961'],['webp','524946460000000057454250']]){
    const bytes=Buffer.concat([Buffer.from(magic,'hex'),Buffer.alloc(24580,231)]);
    const url=await Media.readImage(new Blob([bytes]));
    assert.equal(url,'data:image/'+type+';base64,'+bytes.toString('base64'));
    assert.equal(Media.extract(JSON.stringify({images:{img:url}})).images.img,url);
  }
  await assert.rejects(Media.readImage(new Blob(['<svg/>'],{type:'image/png'})),/无法识别/);
  await assert.rejects(Media.readImage({size:8*1024*1024+1,arrayBuffer(){throw Error('不应读取')}}),/8 MiB/);
});

test('图片脱离文字题库限额，支持 BOM 并保持无图 JSON 和制表文本原样',()=>{
  const image='data:image/jpeg;base64,'+Buffer.concat([Buffer.from('ffd8ff','hex'),Buffer.alloc(1600000)]).toString('base64');
  const raw='\uFEFF'+JSON.stringify({...deck,images:{1:image}});
  assert(raw.length>2*1024*1024);
  const {text,images}=Media.extract(raw);
  assert.equal(images[1],image);
  assert.equal(Courses.parse(text).id,'test');
  assert(!text.includes('base64'));
  for(const source of ['{a}\t集合','  '+JSON.stringify(deck)+'\n','题目\t答案']){
    assert.deepEqual(Media.extract(source),{text:source,images:{}});
  }
  assert.throws(()=>Media.extract('x'.repeat(48*1024*1024+1)),/48 MiB/);
});

test('禁止危险字段、错误 MIME、非法编码，题干和答案按各自图片编号去重',()=>{
  for(const key of ['../a','constructor','prototype','toString','__proto__','a'.repeat(65)]){
    assert.throws(()=>Media.extract(JSON.stringify({images:{[key]:jpeg}})),/图片编号/);
  }
  for(const image of ['https://invalid.example/a.jpg','data:image/png;base64,/9j/2Q==',gif+'%','data:image/svg+xml;base64,QUJD','data:image/jpeg;base64,QQ==']){
    assert.throws(()=>Media.extract(JSON.stringify({images:{a:image}})));
  }
  const item={figureIds:['x','x','_0',4,'constructor',{}],imageIds:['a','1','b','__proto__'],pages:[1,2,0,-1,'3',4.5,2]};
  assert.deepEqual(Media.refs(item,'question'),['x','_0','4']);
  assert.deepEqual(Media.refs(item,'answer'),['a','1','b','2']);
  assert.deepEqual(Media.refs(null,'question'),[]);
});

test('无数据库时允许纯页码，嵌入图片可来自无前缀 JPEG，缺少显式引用则提示',async()=>{
  assert.deepEqual(await Media.collect(deck),{});
  const bank={id:'demo',cards:[{pages:[2,7]}],quiz:[{figureIds:['f'],imageIds:['2']}]};
  const images=await Media.collect(bank,{2:jpeg.split(',')[1],f:gif,unused:jpeg});
  assert.deepEqual(images,{2:jpeg,f:gif});
  await assert.rejects(Media.collect(bank,{2:jpeg}),/缺少图片 f/);
  await assert.rejects(Media.collect(bank,{f:gif}),/缺少图片 2/);
});

// Model the asynchronous request and transaction lifecycle without a browser dependency.
function fakeDatabase(){
  const records=new Map();
  let writes=0;
  const db={
    close(){},
    transaction(_,mode){
      if(mode==='readwrite')writes++;
      const pending=[],tx={objectStore(){return store;},abort(){tx.cancelled=true;}};
      const store={
        put(v,k){pending.push(()=>records.set(JSON.stringify(k),v));},
        get(k){
          const req={};
          pending.push(()=>{req.result=records.get(JSON.stringify(k));req.onsuccess();});
          return req;
        }
      };
      queueMicrotask(()=>{
        if(tx.cancelled||db.rejectWrites&&mode==='readwrite')return tx.onabort();
        for(const exec of pending)exec();
        tx.oncomplete();
      });
      return tx;
    }
  };
  return {open(){const req={result:db};queueMicrotask(()=>req.onsuccess());return req;},db,writes:()=>writes};
}
test('数据库按课程隔离图片，批量保存失败不覆盖旧图，导出只收集引用图且优先使用内嵌图',async()=>{
  const saved=Object.getOwnPropertyDescriptor(globalThis,'indexedDB');
  const fake=fakeDatabase();
  Object.defineProperty(globalThis,'indexedDB',{configurable:true,value:fake});
  try{
    await Media.save('demo',{1:jpeg,f:gif,unused:jpeg});
    assert.equal(fake.writes(),1);
    await Media.save('second',{1:gif});
    assert.equal(await Media.get('second',1),gif);
    assert.equal(await Media.get('demo','1'),jpeg);
    assert.equal(await Media.get('demo','no-such-image'),'');
    const bank={id:'demo',cards:[{pages:[1],figureIds:['f']}]};
    assert.deepEqual(await Media.collect(bank,{1:gif}),{1:gif,f:gif});
    await assert.rejects(Media.save('demo',{1:gif,bad:'x'}),/Base64/);
    fake.db.rejectWrites=true;
    await assert.rejects(Media.save('demo',{1:gif,f:jpeg}),/保存失败/);
    assert.deepEqual(await Media.collect(bank),{1:jpeg,f:gif});
  }finally{
    if(saved)Object.defineProperty(globalThis,'indexedDB',saved);
    else delete globalThis.indexedDB;
  }
});

function appHarness(){
  const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
  const template=require('../content/题库模板.json'),database=fakeDatabase(),memory=new Map();
  const localStorage={getItem:k=>memory.get(k)??null,setItem:(k,v)=>memory.set(k,v)};
  const base=Courses.validate(structuredClone(deck));
  return ()=>{
    const elements={dialog:{showModal(){this.open=true;},close(){this.open=false;}}};
    const sandbox=vm.createContext({BANK:base,BANK_TEMPLATE:template,AI_PROMPT:fs.readFileSync(path.join(__dirname,"../content/知返通用制题提示词.txt"),"utf8").trim(),Blob,TextEncoder,atob,btoa,localStorage,indexedDB:database,
      document:{addEventListener(){},getElementById:id=>elements[id]??={value:''}},confirm:()=>true,
      window:{location:{reload(){}},scrollTo(){},ZhifanHost:{saveJson(name,body){elements.output={name,data:JSON.parse(body)};}}}
    });
    const run=code=>vm.runInContext(code,sandbox);
    for(const name of ['courses','media','schedule','planner','icons','appearance','author','ai-import','ai-panel','motion','turns','recap','today','app'])run(fs.readFileSync(path.join(__dirname,'../src',name+'.js'),'utf8'));
    return {run,elements};
  };
}
test('同一应用下载模板，导入六种题型与目标，查看题目图、参考图并连图导出',async()=>{
  const load=appHarness(),a=load();
  a.run("dailyAction('template')");
  const {name,data}=a.elements.output;
  assert.equal(name,'题库模板.json');
  data.id='studyWords';data.title='新课';data.defaults={goal:'apply',minutes:22,date:''};
  data.cards[0].figureIds=['first'];data.cards[0].imageIds=['solution','first'];
  data.images={first:gif,solution:jpeg};
  await a.run('importBank('+JSON.stringify(JSON.stringify(data))+')');
  const b=load();
  assert.equal(b.run('course.title'),'新课');
  assert.equal(b.run('practiceTypes().length'),6);
  assert.equal(b.run('st.profile.minutes'),22);
  assert.equal(b.run('stageInfo().goal'),'apply');
  b.run("go('cards');st.mode='cards';start([cards[0]],[],'指定练习');render()");
  assert(b.elements.main.innerHTML.includes('题目图 1'));
  assert(!b.elements.main.innerHTML.includes('参考图 1'));
  await b.run("photo(cards[0].id+':question:0')");
  assert(b.elements.dialog.innerHTML.includes(gif));
  b.run("$('dialog').close();session().open=true;render()");
  assert(b.elements.main.innerHTML.includes('参考图 1'));
  await b.run("photo(cards[0].id+':answer:0')");
  assert(b.elements.dialog.innerHTML.includes(jpeg)&&b.elements.dialog.innerHTML.includes('下一张'));
  await b.run("photo(cards[0].id+':answer:1')");
  assert(b.elements.dialog.innerHTML.includes(gif));
  await b.run("exportBank()");
  assert.deepEqual(b.elements.output.data.images,data.images);
  assert.equal(b.elements.output.data.records,undefined);
  b.run("changeBank(BANK.id)");
  assert.equal(load().run('course.title'),deck.title);
});

test('首页可复制完整指令，粘贴示例需确认，错误能生成返修指令，不出现逐题表单',async()=>{
  const load=appHarness(),a=load();
  a.run("let copied='';window.ZhifanHost.copyStudyText=s=>copied=s;courses();dailyAction('copyPrompt')");
  assert(a.elements.dialog.innerHTML.includes('复制提示词'));
  assert(!/新建题库|添加题目|编辑题目|第一道题/.test(a.elements.dialog.innerHTML));
  assert(a.run('copied===AI_PROMPT'));
  a.run("aiPaste()");
  await a.run('reviewBatch('+JSON.stringify('{"课程":"数据","题目":[{"题型":"单选","问题":"测试","选项":["A","B"]}]}')+')');
  assert.match(a.elements.bankError.textContent,/第 1 题/);
  assert.equal(a.elements.fixPrompt.hidden,false);
  a.run("dailyAction('copyRepair')");
  assert.match(a.run('copied'),/单选/);
  const raw=a.run('AI_PROMPT').match(/^\{\r?\n[\s\S]*?^\}$/m)[0];
  await a.run('reviewBatch('+JSON.stringify('结果如下\n\x60\x60\x60json\n'+raw+'\n\x60\x60\x60')+')');
  assert.match(a.elements.dialog.innerHTML,/新增 <b>6/);
  assert.equal(load().run('course.title'),deck.title);
  await a.run('confirmBatch()');
  const b=load();
  assert.equal(b.run('course.title'),'示例课程');
  assert.equal(b.run('all.length'),6);
  assert.equal(b.run('course.aiProgress'),'已完成');
  b.run("go('cards');st.mode='quiz';start([quiz[0]],[],'指定练习');render()");
  assert.equal(b.run("session().order.join()"),'0,1,2,3');
});
test('两批追加后保留答题记录和图片，图片复用，答案冲突不污染旧题库',async()=>{
  const load=appHarness(),q={题型:'闪卡',章节:'外语',问题:'apple',答案:'苹果',题图:['apple.gif']};
  const raw=questions=>JSON.stringify(JSON.stringify({课程:'外语练习',题目:questions}));
  const a=load();a.run("courses()");
  await a.run('reviewBatch('+raw([q])+',true)');
  assert.match(a.elements.batchMatches.textContent,/apple.gif/);
  const file=new Blob([Buffer.from(gif.split(',')[1],'base64')]);file.name='apple.gif';
  a.elements.batchImages.files=[file];
  await a.run('confirmBatch()');
  const b=load();
  b.run("st.saved=[cards[0].id];st.profile.minutes=33;st.records[cards[0].id]=Planner.answer(null,2);save();aiPaste()");
  await b.run('reviewBatch('+raw([q,{题型:'名词解释',问题:'pear',答案:'梨',参考图:['apple.gif']}])+')');
  assert.match(b.elements.dialog.innerHTML,/重复跳过 1 题/);
  await b.run('confirmBatch()');
  const c=load();
  assert.equal(c.run('cards.length'),2);
  assert(c.run('st.saved[0]===cards[0].id&&st.records[cards[0].id].rating===2&&st.profile.minutes===33'));
  assert(c.run("cards[1].imageIds[0]===cards[0].figureIds[0]"));
  await c.run('exportBank()');
  assert.deepEqual(Object.values(c.elements.output.data.images),[gif]);
  c.run("aiPaste()");
  await c.run('reviewBatch('+raw([{...q,答案:'香蕉'}])+')');
  assert.match(c.elements.bankError.textContent,/答案冲突/);
  assert.equal(load().run("cards[0].a"),'苹果');
});
