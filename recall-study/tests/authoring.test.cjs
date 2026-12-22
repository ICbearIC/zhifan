'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const Courses=require('../src/courses.js');

const metadata={title:' 数学复习 ',goal:'memory',minutes:15,date:'',today:'2027-01-01'};
const entries=[
  {kind:'cards',q:'负数的平方是什么符号？',a:'正',topic:'运算',key:true,ref:'讲义第 2 页'},
  {kind:'terms',q:'素数',a:'大于 1 且只有两个正因数的自然数。',topic:'定义'},
  {kind:'cloze',q:'三角形有 {{3}} 条边和 {{3}} 个角。'},
  {kind:'math',q:'(-2)³ = ?',a:'-8',topic:'运算'},
  {kind:'quiz',q:'以下哪个数是素数？',options:['1','2','4','6'],answer:1,topic:'定义'},
  {kind:'judge',q:'负数的平方是负数。',answer:1,why:'负数乘负数得正数。',topic:'运算'}
];

test('可创建六种题型并导出再导入，三种目标的初始计划彼此独立',()=>{
  const copy=structuredClone(entries);
  const d=Courses.author(null,metadata,entries);
  assert.deepEqual(entries,copy);
  assert.equal(d.title,'数学复习');
  assert.deepEqual(d.defaults,{goal:'memory',date:'',minutes:15});
  assert.deepEqual(d.topics,['运算','定义','未分章']);
  assert.deepEqual(d.cards.map(x=>x.ch),[1,2,3,1]);
  assert.deepEqual(d.quiz[1].options,['正确','错误']);
  assert.equal(d.quiz[1].why,entries[5].why);
  assert.equal(d.quiz[0].why,'2');
  assert.notEqual(d.quiz[0].options,entries[4].options);
  assert.deepEqual(Courses.parse(JSON.stringify(d)),d);
  const exam=Courses.author(null,{...metadata,goal:'exam',date:'2027-01-01',minutes:5},entries[0]);
  assert.deepEqual(exam.defaults,{goal:'exam',date:'2027-01-01',minutes:5});
  const training=Courses.author(null,{...metadata,goal:'apply',minutes:120},entries[3]);
  assert.deepEqual(training.defaults,{goal:'apply',date:'',minutes:120});
});

test('补录公共题干时沿用显式题号，之后只改小问不丢原题材料',()=>{
  const d=Courses.author(null,metadata,entries);
  const stem='已知甲乙两数均为整数。';
  const edited=Courses.author(d,metadata,entries.map((r,i)=>({...r,id:[...d.cards,...d.quiz][i].id,stem})));
  assert.deepEqual(edited.cards.map(x=>x.id),d.cards.map(x=>x.id));
  assert.deepEqual(edited.quiz.map(x=>x.id),d.quiz.map(x=>x.id));
  assert.ok([...edited.cards,...edited.quiz].every(x=>x.stem===stem));
  const changed=Courses.author(edited,metadata,{...entries[0],id:d.cards[0].id,q:'有几个正数？'});
  assert.equal(changed.cards[0].stem,stem);
  assert.equal(d.cards[0].stem,undefined);
});

test('题号不随顺序和答案改变，编辑后保留原始资料，并可继续补题',()=>{
  const d=Courses.author(null,metadata,entries);
  const reversed=Courses.author(null,metadata,[...entries].reverse());
  assert.equal(reversed.id,d.id);
  assert.equal(reversed.cards[3].id,d.cards[0].id);
  d.first=[d.cards[0].id];
  d.cards[0].tip='先看乘法符号';
  const snapshot=structuredClone(d);
  const first={kind:'cards',id:d.cards[0].id,q:'负数自乘得什么？',a:'正数'};
  const edited=Courses.author(d,{...metadata,title:'代数'},[first,{...entries[4],id:d.quiz[0].id,why:'其正因数为 1 和 2。'}]);
  assert.deepEqual(d,snapshot);
  assert.equal(edited.id,d.id);
  assert.deepEqual(edited.first,d.first);
  assert.equal(edited.title,'代数');
  assert.deepEqual(edited.cards[0],{...d.cards[0],...first});
  assert.deepEqual(edited.cards.slice(1),d.cards.slice(1));
  assert.equal(edited.quiz[0].id,d.quiz[0].id);
  assert.equal(edited.quiz[0].why,'其正因数为 1 和 2。');
  const more=Courses.author(edited,metadata,entries[0]);
  assert.equal(more.cards.length,5);
  assert.notEqual(more.cards[4].id,more.cards[0].id);
});

test('拒绝无效日期、空白或重复题、越界答案以及更改题型，失败也不修改原课程',()=>{
  const d=Courses.author(null,metadata,entries[0]),snapshot=structuredClone(d);
  const add=(r,overrides={})=>Courses.author(d,{...metadata,...overrides},r);
  for(const change of [{title:' '},{goal:'none'},{minutes:4},{minutes:5.5},{minutes:121},
    {goal:'exam',date:''},{goal:'exam',date:'2027-02-29'},{goal:'exam',date:'2026-12-31'}]){
    assert.throws(()=>add(entries[1],change),{code:'invalid'});
  }
  for(const row of [[],[entries[1],entries[1]],{...entries[0],q:' '+entries[0].q},
    {...entries[1],a:''},{...entries[2],q:'{{ }}'},{...entries[3],q:''},
    {...entries[4],options:['1','2',' 1','4']},{...entries[4],answer:4},
    {...entries[5],answer:-1},{...entries[1],id:'missing'},
    {...entries[1],id:d.cards[0].id}]){
    assert.throws(()=>add(row),{code:'invalid'});
  }
  assert.deepEqual(d,snapshot);
  assert.equal(add({...entries[0],topic:'其他'}).cards.length,2);
  assert.equal(add({...entries[0],kind:'math'}).cards.length,2);
});
