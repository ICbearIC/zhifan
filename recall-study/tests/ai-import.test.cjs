'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const AI=require('../src/ai-import.js');
const Courses=require('../src/courses.js');
const Planner=require('../src/planner.js');
const read=p=>fs.readFileSync(path.join(__dirname,'..',p),'utf8');
const response=(...questions)=>JSON.stringify({课程:'英语',题目:questions});
const basic={题型:'闪卡',章节:'食物',问题:'apple',答案:'苹果'};
const multiple={题型:'单选',章节:'食物',问题:'哪一个是水果？',选项:['面包','苹果','牛奶','鸡蛋'],答案:'B',解析:'苹果是水果。'};

test('可复制提示词中的六道示范题能直接入库，编排计划，分组后答案不串题',()=>{
  const prompt=read('content/知返通用制题提示词.txt');
  const raw=prompt.match(/^\{\r?\n[\s\S]*?^\}$/m)[0];
  const {data,added,skipped,progress}=AI.prepare(raw);
  assert.equal(progress,'已完成');
  assert.equal(added,6);assert.equal(skipped,0);
  assert.match(data.id,/^ai-/);
  assert.equal(Courses.parse(JSON.stringify(data)).id,data.id);
  assert.deepEqual(data.defaults,{goal:'memory',minutes:15,date:''});
  assert.deepEqual(data.topics,['时间','运动']);
  assert.deepEqual([...data.cards,...data.quiz].map(Planner.kind),['cards','terms','cloze','math','quiz','judge']);
  assert.equal(data.cards[1].key,true);
  assert.equal(data.cards[2].sourceType,'原文');
  assert.equal(data.cards[3].ch,2);
  assert.equal(data.quiz[0].ref,'示例习题 第2题');
  assert.ok(data.quiz[0].stem.includes('90 秒'));
  assert.equal(data.quiz[0].stem,data.quiz[1].stem);
  assert.equal(data.quiz[0].options[data.quiz[0].answer],'1.5 分钟');
  assert.equal(data.quiz[1].options[data.quiz[1].answer],'错误');
  assert(Planner.build(data,{}).items.length);
});

test('公共题干和配图逐题保存，不同大题下相同小问可分批导入，独立题 ID 不变',()=>{
  const stem='实验一。\n初温 12 ℃，升温 5 ℃。';
  const first={题型:'计算',公共题干:stem,题图:['温度计.png'],问题:'（1）求末温。',答案:'17 ℃'};
  const second={...first,公共题干:'实验二。\n初温 20 ℃，升温 5 ℃。',答案:'25 ℃'};
  const next={...multiple,公共题干:stem,题图:first.题图};
  const before=AI.prepare(response(basic,first,next)).data;
  assert.equal(before.id,'ai-1ahhu77-2vh2x');
  assert.equal(before.cards[0].id,'q-17xslwg-ffrlkq');
  assert(!Object.hasOwn(before.cards[0],'stem'));
  assert.equal(before.cards[1].stem,stem);
  assert.equal(before.quiz[0].stem,stem);
  assert.deepEqual(before.quiz[0].figureFiles,first.题图);
  assert.deepEqual(before.cards[1].figureFiles,first.题图);
  const repeated={...first,问题:stem+'\n'+first.问题};
  const {data,added,skipped}=AI.prepare(response(second,repeated),before);
  assert.equal(added,1);
  assert.equal(skipped,1);
  assert.deepEqual(data.cards.slice(0,2),before.cards);
  assert.equal(data.cards[2].stem,second.公共题干);
  assert.notEqual(data.cards[2].id,data.cards[1].id);
  assert.equal(data.cards[2].id,AI.prepare(response(second)).data.cards[0].id);
  assert.deepEqual(Courses.parse(JSON.stringify(data)),data);
  assert.throws(()=>AI.prepare(response({...first,答案:'16 ℃'}),before),/冲突/);
});

test('保留公共题干中的数学符号与正常前缀，拒绝错误类型、冲突字段和挖空答案前置',()=>{
  const math={题型:'计算',问题:'已知集合的子集有多少个？',答案:'4 个',公共题干:'给定集合 A = {{1}, {2}}。'};
  const sub={...basic,大题题干:'苹果',问题:'苹果树',答案:'apple tree'};
  const {data}=AI.prepare(response(math,sub));
  assert.equal(data.cards[0].stem,math.公共题干);
  assert.equal(data.cards[1].q,'苹果树');
  assert.equal(data.cards[1].stem,'苹果');
  for(const x of [{...basic,公共题干:[]},{...basic,公共题干:'同上。'},{...sub,公共题干:'香蕉'},
    {题型:'挖空',公共题干:'计时 {{1}} 小时',问题:'等于 {{60}} 分钟。'}]){
    assert.throws(()=>AI.prepare(response(basic,x)),/第 2 题.*公共题干/);
  }
  data.quiz.push({id:'broken',q:'问题',ch:1,stem:{},options:['是','否'],answer:1,why:'解释'});
  assert.throws(()=>Courses.parse(JSON.stringify(data)),/公共题干/);
});

test('离线页面和 Node 同样处理 BOM、围栏、说明文字及重复导入，不接管原有 JSON 和表格',()=>{
  const ctx=vm.createContext({});
  for(const file of ['courses','ai-import'])vm.runInContext(read('src/'+file+'.js'),ctx);
  const raw=response({...basic,问题:'“apple”\n在短语 }{ 中',重点:'是',说明:'图片核对',考点:'词汇',题图:['图1.png','图1.png'],参考图:'答案.JPG'});
  const fenced='\uFEFF这里是答案。\r\n```JSON\r\n'+raw+'\r\n```\r\n完成';
  const expected=AI.prepare(raw);
  assert.deepEqual(AI.prepare(fenced),expected);
  assert.deepEqual(AI.prepare('这是题库\n'+raw+'\n以上。'),expected);
  ctx.raw=fenced;
  assert.deepEqual(JSON.parse(vm.runInContext('JSON.stringify(AIImport.prepare(raw))',ctx)),expected);
  const x=expected.data.cards[0];
  assert.deepEqual(x.figureFiles,['图1.png']);assert.deepEqual(x.referenceFiles,['答案.JPG']);
  assert.equal(x.key,true);assert.equal(x.note,'图片核对');assert.equal(x.concept,'词汇');
  assert.equal(expected.progress,'');
  const native=read('content/题库模板.json').trim();
  assert.equal(AI.prepare(native),null);
  assert.equal(AI.prepare('# 物理\n问题\t答案\t章节'),null);
  assert.equal(AI.unwrap('```json\n'+native+'\n```'),native);
  assert.throws(()=>AI.prepare(fenced+'\n'+fenced),/一批/);
});

test('容忍选择字母标点、判断简写、真值和数字答案，不能把错项变成正确项',()=>{
  const raw=response({...multiple,选项:['A. 面包','B、苹果','（C）牛奶','D：鸡蛋'],答案:'b. 苹果',重点:1},
    {题型:'判断题',问题:'5 + 5 = 20',答案:'错',重点:'否',解析:'5 + 5 = 10。'},
    {题型:'判断',问题:'2 + 2 = 4',答案:true,解析:'2 的 2 倍是 4。'},
    {题型:'计算题',问题:'5 + 3',答案:8});
  const {data}=AI.prepare(raw);
  assert.deepEqual(data.quiz[0].options,multiple.选项);
  assert.deepEqual(data.quiz.map(x=>x.answer),[1,1,0]);
  assert.deepEqual(data.quiz.map(x=>x.key),[true,false,false]);
  assert.equal(data.cards[0].a,'8');
  const english={...multiple,选项:['A child','The child','Children','One child']};
  assert.deepEqual(AI.prepare(response(english)).data.quiz[0].options,english.选项);
  assert.throws(()=>AI.prepare(response({...multiple,选项:['B. 茶','A. 水','C. 汤','D. 饭']})),/序号/);
  assert.throws(()=>AI.prepare(response(basic,{...multiple,答案:'A、苹果'})),/第 2 题.*答案/);
});

test('跨批次去重合并保留原课程的计划、题号、章节和关联图，检测冲突且不改写输入',()=>{
  const original=AI.prepare(response(basic,multiple)).data;
  original.defaults={goal:'apply',minutes:25,date:''};
  original.attachmentFiles=[['abc.png','pic']];
  original.cards[0].imageIds=['pic'];
  const before=structuredClone(original);
  const extra={题型:'闪卡',章节:'文具',问题:'pencil',答案:'铅笔'};
  const {data,added,skipped}=AI.prepare(response(extra,basic,extra,{...multiple,选项:['苹果','面包','牛奶','鸡蛋'],答案:'A'}),original);
  assert.deepEqual(original,before);
  assert.equal(added,1);assert.equal(skipped,3);
  assert.deepEqual(data.defaults,original.defaults);
  assert.deepEqual(data.topics,['食物','文具']);
  assert.deepEqual(data.attachmentFiles,original.attachmentFiles);
  assert.deepEqual(data.cards[0],original.cards[0]);
  assert.deepEqual(data.quiz,original.quiz);
  const single=AI.prepare(response(extra)).data;
  assert.equal(data.cards[1].id,single.cards[0].id);
  assert.equal(data.id,single.id);
  const duplicate=AI.prepare(response(extra,basic),data);
  assert.equal(duplicate.added,0);assert.equal(duplicate.skipped,2);
  assert.deepEqual(duplicate.data,data);assert.notEqual(duplicate.data,data);
  assert.throws(()=>AI.prepare(response(extra,{...basic,答案:'梨'}),original),/第 2 题.*冲突/);
  assert.throws(()=>AI.prepare(response(multiple,{...multiple,答案:'D'})),/第 2 题.*冲突/);
  assert.throws(()=>AI.prepare(response(basic).replace('英语','法语'),original),/课程/);
  assert.deepEqual(original,before);
});

test('格式问题定位到原始题号，拒绝路径、无答案、选项错位和不完整 JSON',()=>{
  for(const broken of [{题型:'名词解释',问题:'无答案'}, {...basic,题型:'多选'}, {...basic,重点:'看情况'}, {...basic,题型:'挖空',问题:'{{ }}'},
    {...basic,参考图:['../答案.png']},{...basic,题图:['https://example.com/a.png']},
    {...multiple,选项:['水','水','茶','酒']},{...multiple,答案:'AB'},{...multiple,解析:''},
    {题型:'判断',问题:'真假？',答案:'不确定',解析:'未知'}]){
    assert.throws(()=>AI.prepare(response(basic,basic,broken)),/第 3 题/);
  }
  assert.throws(()=>AI.prepare('{"课程":"英语","题目":['),/JSON 格式/);
  assert.throws(()=>AI.prepare('{"题目":[]}'),/课程/);
  assert.throws(()=>AI.prepare(response()),/至少一道题/);
});
