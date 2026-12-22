'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const art=require('../src/author.js');
const Media=require('../src/media.js');
const Courses=require('../src/courses.js');
const jpeg=Buffer.from('ffd8ffd9','hex');
const gif=Buffer.from('R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==','base64');
const file=(name,bytes=jpeg)=>Object.assign(new Blob([bytes]),{name});
const deck=()=>({
  id:'maps',title:'地理',topics:['地图'],
  cards:[{id:'map',q:'河流位置？',a:'答案',ch:1,figureFiles:['地图.jpg','地图.jpg'],referenceFiles:['说明.gif','资料.jpg']}],
  quiz:[{id:'direction',q:'河流向北。',ch:1,options:['正确','错误'],answer:1,why:'说明',referenceFiles:['地图.JPG']}]
});
test('按文件名关联图片，区分题图和参考图，重复引用仅存一份，忽略无关文件',async()=>{
  const input=deck();
  assert.deepEqual(art.list(input),['地图.jpg','说明.gif','资料.jpg']);
  const {data,images,missing}=await art.bind(input,[file('无关.jpg',Buffer.from('无效')),file('说明.gif',gif),file('地图.JPG')]);
  assert.deepEqual(input,deck());
  assert.deepEqual(missing,['资料.jpg']);
  assert.equal(Object.keys(images).length,2);
  assert.equal(data.cards[0].figureIds.length,1);
  assert.equal(data.cards[0].imageIds.length,1);
  assert.equal(data.cards[0].figureIds[0],data.quiz[0].imageIds[0]);
  assert.match(images[data.cards[0].figureIds[0]],/^data:image\/jpeg/);
  assert.match(images[data.cards[0].imageIds[0]],/^data:image\/gif/);
  assert.deepEqual(await Media.collect(data,images),images);
  Courses.validate(data);
});
test('缺图可以导入文字，补图和后续批次沿用已匹配图片编号，保留原有其他图片',async()=>{
  const {data:bare,missing}=await art.bind(deck(),[]);
  assert.deepEqual(missing,art.list(deck()));
  assert(!bare.cards[0].imageIds);
  bare.cards[0].figureIds=['prior'];
  const first=await art.bind(bare,[file('地图.jpg')]);
  const previous=first.data.cards[0].figureIds[1];
  first.data.cards.push({id:'river',ch:1,q:'流速',a:'变化',referenceFiles:['地图.jpg']});
  const second=await art.bind(first.data,[file('地图.jpg',gif),file('说明.gif',gif)]);
  assert.deepEqual(second.data.cards[0].figureIds,['prior',previous]);
  assert.deepEqual(second.data.cards[1].imageIds,[previous]);
  assert.deepEqual(second.missing,['资料.jpg']);
  assert.equal(Object.keys(second.images).length,1);
  const third=await art.bind(second.data,[file('资料.jpg')]);
  assert.deepEqual(third.missing,[]);
  assert.equal(third.data.cards[0].imageIds.length,2);
  const noChanges=await art.bind(third.data,[]);
  assert.deepEqual(noChanges.images,{});
  assert.deepEqual(noChanges.data,third.data);
});
test('同一批不同文件名但内容完全相同的图只存一份，不盲选同名文件，格式错误显示具体文件名',async()=>{
  const picture=file('地图.jpg');
  const {images}=await art.bind(deck(),[picture,picture,file('资料.jpg')]);
  assert.equal(Object.keys(images).length,1);
  await assert.rejects(art.bind(deck(),[picture,file('地图.jpg',gif)]),/同名图片/);
  await assert.rejects(art.bind(deck(),[file('说明.gif',Buffer.from('abc'))]),/说明.gif/);
});
test('配图界面只编辑附件，不写入题干、答案或练习进度',async()=>{
  const course=Courses.validate(deck()),all=course.cards.concat(course.quiz);
  const nodes={},localStorage={getItem(){return null;},setItem(){}};
  const context=vm.createContext({
    Blob,course,all,lookup:new Map(all.map(x=>[x.id,x])),BANK:{},Media:{...Media,async save(id,images){nodes.images=images;}},
    Courses:{...Courses,add(base,store,data,replace){nodes.saved=data;assert(replace);}},
    localStorage,$:id=>nodes[id]??={value:''},esc:s=>s,visibleImages:()=>[],
    modal(title,body){nodes.dialog={open:true,innerHTML:body};},window:{location:{reload(){nodes.reloaded=true;}}}
  });
  const run=source=>vm.runInContext(source,context);
  run(fs.readFileSync(path.join(__dirname,'../src/author.js'),'utf8'));
  run("editPictures('map')");
  assert(nodes.dialog.innerHTML.includes('data-act="savePictures"'));
  assert(!/textarea|type="text"|authorTitle|authorQ/.test(nodes.dialog.innerHTML));
  nodes.authorSave={dataset:{question:'map'}};
  nodes.authorFigures={files:[file('地图.jpg')]};
  await run('savePictures()');
  assert.equal(nodes.authorError.textContent,'');
  assert(nodes.reloaded);
  const x=nodes.saved.cards[0];
  assert.equal(x.id,'map');assert.equal(x.q,'河流位置？');assert.equal(x.a,'答案');
  assert(nodes.images[x.figureIds[0]].startsWith('data:image/jpeg;'));
});
