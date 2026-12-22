'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const Courses=require('../src/courses.js');
const builtIn=require('../content/course.json');
const sample=require('../content/example.json');

function memory(){
  const values=new Map();
  return {
    values,
    getItem(key){return values.get(key)??null;},
    setItem(key,value){values.set(key,String(value));}
  };
}
const shortText='# 生活英语\napple\t苹果\t水果\nred\t红色\t颜色\npear\t梨\t水果';

test('构建脚本和离线页面共享同一套校验，兼容原储能题库和示例',async()=>{
  const {validate}=await import('../scripts/validate.mjs');
  assert.equal(validate,Courses.validate);
  for(const source of [builtIn,sample]){
    const d=structuredClone(source);
    assert.equal(validate(d),d);
    assert.deepEqual(Courses.parse('\uFEFF'+JSON.stringify(source)),d);
  }
  const runtime=vm.createContext({});
  vm.runInContext(fs.readFileSync(require.resolve('../src/courses.js'),'utf8'),runtime);
  assert.equal(vm.runInContext("Courses.parse('一秒\\t1000 毫秒').cards[0].a",runtime),'1000 毫秒');
});

test('纯判断题、仅含日期的考试配置与扩展计划均可用',()=>{
  const d=Courses.validate({
    id:'logic',title:'逻辑',topics:['符号'],exam:{date:'2028-02-29'},
    quiz:[{id:'q1',ch:1,q:'a = a',options:['正确','错误'],answer:0,why:'自反性',concept:'等式',priority:3,seconds:15}]
  });
  assert.deepEqual(d.cards,[]);
  assert.deepEqual(d.exam,{date:'2028-02-29',stars:[],classroom:[],plan:[]});
  d.exam.plan=[['2028-02-28','2 月 28 日','练习符号',{chapters:[1],focus:['q1'],extra:true}]];
  assert.equal(Courses.validate(d).quiz[0].priority,3);
  d.exam.plan[0][3].chapters=[2];
  assert.throws(()=>Courses.validate(d),/章节号/);
  d.exam.plan[0][3]={focus:[1]};
  assert.throws(()=>Courses.validate(d),/focus/);
});

test('制表符文本按章导入，增题、调序、修改答案后保留题号',()=>{
  const data=Courses.parse('\uFEFF\r\n'+shortText.replaceAll('\n','\r\n')+'\r\n');
  assert.equal(data.title,'生活英语');
  assert.equal(data.exam,undefined);
  assert.deepEqual(data.topics,['水果','颜色']);
  assert.deepEqual(data.cards.map(x=>x.ch),[1,2,1]);
  const next=Courses.parse('# 生活英语\nblue\t蓝色\t颜色\nred\t红\t颜色\napple\t苹果\t水果');
  assert.equal(next.id,data.id);
  assert.equal(next.cards[1].id,data.cards[1].id);
  assert.equal(next.cards[2].id,data.cards[0].id);
  const simple=Courses.parse('A\t1\nB\t2');
  assert.equal(simple.id,Courses.parse('B\t2\nA\t1').id);
  assert.equal(simple.topics.length,1);
  assert.deepEqual(simple.quiz,[]);
  assert.equal(Courses.parse('[0,1]\t闭区间').cards[0].q,'[0,1]');
});

test('题库切换跨刷新持久化，按内置课程隔离，不覆盖学习记录',()=>{
  const storage=memory(),d=Courses.parse(shortText);
  storage.setItem('zhifan.v1.'+d.id,'原有学习记录');
  assert.equal(Courses.load(builtIn,storage),builtIn);
  assert.deepEqual(Courses.add(builtIn,storage,d),d);
  assert.deepEqual(Courses.load(builtIn,storage),d);
  assert.deepEqual(Courses.list(builtIn,storage),[
    {id:builtIn.id,title:builtIn.title,count:builtIn.cards.length+builtIn.quiz.length},
    {id:d.id,title:d.title,count:3}
  ]);
  assert.deepEqual(Courses.list(sample,storage),[{id:sample.id,title:sample.title,count:2}]);
  assert.equal(Courses.select(builtIn,storage,builtIn.id),builtIn);
  assert.equal(Courses.load(builtIn,storage),builtIn);
  assert.throws(()=>Courses.select(builtIn,storage,'unknown'),{code:'missing'});
  assert.deepEqual(Courses.select(builtIn,storage,d.id),d);
  assert.equal(storage.getItem('zhifan.v1.'+d.id),'原有学习记录');
});

test('拒绝覆盖内置或静默替换，确认更新后仅变更目标课程',()=>{
  const storage=memory(),d=Courses.parse(shortText);
  Courses.add(builtIn,storage,d);
  Courses.add(builtIn,storage,structuredClone(sample));
  const update=Courses.parse(shortText+'\ngreen\t绿\t颜色');
  assert.throws(()=>Courses.add(builtIn,storage,update),{code:'duplicate'});
  assert.throws(()=>Courses.add(builtIn,storage,update,'true'),{code:'duplicate'});
  assert.throws(()=>Courses.add(builtIn,storage,structuredClone(builtIn),true),{code:'builtin'});
  assert.equal(Courses.load(builtIn,storage).id,sample.id);
  assert.equal(Courses.list(builtIn,storage)[1].count,3);
  Courses.add(builtIn,storage,update,true);
  assert.deepEqual(Courses.load(builtIn,storage),update);
  assert.deepEqual(Courses.list(builtIn,storage).map(x=>x.count),[builtIn.cards.length+builtIn.quiz.length,4,2]);
});

test('浏览器存储不可用、超出配额或数据损坏时保留原内容',()=>{
  const storage=memory();
  assert.equal(Courses.load(builtIn,null),builtIn);
  assert.equal(Courses.list(builtIn,null).length,1);
  assert.throws(()=>Courses.add(builtIn,null,Courses.parse(shortText)),{code:'storage'});
  const d=Courses.add(builtIn,storage,Courses.parse(shortText));
  const full={...storage,setItem(){throw new Error('quota');}};
  assert.throws(()=>Courses.select(builtIn,full,builtIn.id),{code:'storage'});
  assert.deepEqual(Courses.load(builtIn,storage),d);
  const [key]=storage.values.keys();
  storage.setItem(key,'{broken');
  assert.equal(Courses.load(builtIn,storage),builtIn);
  assert.throws(()=>Courses.add(builtIn,storage,d),{code:'storage'});
  assert.equal(storage.getItem(key),'{broken');
});

test('拒绝危险字段、无效题号、解析不完整和超限的数据',()=>{
  for(const bad of ['','# 标题','{bad','[]','\t答案','题目\t','a\tb\tc\td','a\tb\na\tc','a'.repeat(2*1024*1024+1)]){
    assert.throws(()=>Courses.parse(bad),{code:'invalid'});
  }
  assert.throws(()=>Courses.parse(Array.from({length:5001},(_,i)=>i+'\t答案').join('\n')),/5,000/);
  for(const value of ['__proto__','constructor','toString','prototype','x" onclick="','a.b','0abc','a'.repeat(129)]){
    const d=structuredClone(sample);
    assert.throws(()=>Courses.validate({...d,id:value}),{code:'invalid'});
    d.cards[0].id=value;
    assert.throws(()=>Courses.validate(d),{code:'invalid'});
  }
  const poisoned=JSON.stringify(sample).replace('"cards":','"extra":{"__proto__":{"polluted":true}},"cards":');
  assert.throws(()=>Courses.parse(poisoned),{code:'invalid'});
  assert.equal({}.polluted,undefined);
  for(const change of [{concept:42},{seconds:0},{seconds:1.2},{priority:4},{priority:'3'}]){
    const d=structuredClone(sample);
    Object.assign(d.cards[0],change);
    assert.throws(()=>Courses.validate(d),{code:'invalid'});
  }
});
