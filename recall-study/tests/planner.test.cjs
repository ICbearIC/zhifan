'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const P=require('../src/planner.js');
const S=require('../src/schedule.js');
const bank=require('../content/course.json');
const lookup=new Map([...bank.cards,...bank.quiz].map(x=>[x.id,x]));
const date='2026-12-19';
const at=d=>new Date(d+'T11:00:00').getTime();
const today=at(date);
const ids=plan=>plan.items.map(x=>x.id);
const seconds=plan=>plan.items.reduce((sum,x)=>sum+x.sec,0);
const start=(minutes,day=date,extra={})=>P.build(bank,{profile:{minutes,...extra}},at(day));
const sample=(n=25)=>({
  topics:['单元一'],quiz:[],cards:Array.from({length:n},(_,i)=>({
    id:'id'+i,ch:1,q:'题目'+i,a:'答案'+i,seconds:60
  }))
});

test('每天按 5、15、30 分钟预算排题，题号不重复，理由和时长完整',()=>{
  for(const minutes of [5,15,30])for(const goal of ['exam','memory','apply']){
    const plan=start(minutes,date,{goal});
    assert.equal(plan.minutes,minutes);
    assert.equal(plan.date,date);
    assert(plan.items.length>0);
    assert(seconds(plan)<=minutes*60);
    assert.equal(new Set(ids(plan)).size,plan.items.length);
    for(const item of plan.items){
      assert(item.why&&item.section);
      assert.equal(item.sec,P.cost(lookup.get(item.id)));
    }
  }
});

test('储能首日 5 分钟练五道挖空，15 分钟覆盖全部摸底题',()=>{
  const quick=start(5);
  assert.equal(quick.items.length,5);
  assert(quick.items.every(i=>P.kind(lookup.get(i.id))==='cloze'));
  const full=start(15);
  const first=[...bank.exam.classroom,'t14','t15','t16','t17','t26','math01','math03'];
  assert.deepEqual(ids(full).sort(),first.sort());
  assert.equal(full.items.filter(i=>i.section==='classroom').length,7);
  assert.equal(seconds(full),900);
});

test('阶段截止日包含当天，跨年、考试日、考后和改期均按本地日历计算',()=>{
  const phase=(d,p={})=>P.stage(bank,p,d);
  assert.equal(phase(date).left,18);
  for(const [d,index] of [['2026-12-22',0],['2026-12-23',1],['2026-12-28',2],
      ['2027-01-01',2],['2027-01-02',3],['2027-01-05',4],['2027-01-06',4]]){
    const stage=phase(d);
    assert.equal(stage.phase,index);
    assert.equal(stage.title,bank.exam.plan[index][3].title);
  }
  assert.equal(phase('2027-01-06').left,0);
  assert(phase('2027-01-05').endgame);
  assert.equal(phase('2027-01-07').goal,'memory');
  const shifted=phase('2026-12-23',{date:'2027-01-09'});
  assert.equal(shifted.phase,0);
  assert.equal(shifted.timeline[0].end,'2026-12-25');
  assert.equal(shifted.timeline.at(-1).end,'2027-01-09');
  assert.equal(phase(date,{goal:'memory'}).timeline.length,0);
  assert.equal(P.validDate('2027-02-29'),false);
  assert.equal(P.validDate('2028-02-29'),true);
});

test('阶段切换会改变实际题单，临考时回看课堂题',()=>{
  for(const [d,chs] of [['2026-12-23',[4,5]],['2026-12-28',[6,7]]]){
    assert(ids(start(5,d)).every(id=>chs.includes(lookup.get(id).ch)));
  }
  const last=ids(start(5,'2027-01-06'));
  assert(bank.exam.classroom.every(id=>last.includes(id)));
});

test('错后当次答对仍需次日重测，多次答对仅跨日才累计掌握天数',()=>{
  const dec31=at('2026-12-31');
  for(const rating of [0,1]){
    const missed=P.answer(null,rating,dec31);
    assert.equal(missed.due-dec31,(rating===0?10:60)*60000);
    let r=P.answer(missed,2,dec31+1000);
    assert.equal(r.stage,0);
    assert.equal(r.clean,0);
    assert.equal(r.misses,1);
    assert.equal(S.day(r.due),'2027-01-01');
    const next=at('2027-01-01');
    const repeat=P.build(sample(1),{records:{id0:r}},next);
    assert.equal(repeat.items[0].section,'weak');
    r=P.answer(r,2,next);
    assert.equal(r.clean,1);
    const twice=P.answer(r,2,next+2000);
    assert.equal(twice.clean,1);
    assert.equal(twice.due,r.due);
    const learned=P.answer(twice,2,at('2027-01-02'));
    assert.equal(learned.clean,2);
    assert.equal(learned.stage,2);
    assert.equal(S.day(learned.due),'2027-01-05');
    assert.equal(P.answer(learned,0,at('2027-01-05')).clean,0);
  }
});

test('同日、同状态重算结果稳定，跨日时均等候选有轮换机会',()=>{
  const b=sample(),state={profile:{minutes:5}};
  const plan=P.build(b,state,today);
  assert.deepEqual(plan,P.build(b,state,today+60000));
  const sets=new Set([19,20,21,22].map(day=>
    ids(P.build(b,state,at('2026-12-'+day))).sort().join(',')
  ));
  assert(sets.size>1,'同权新题连续四天都相同');
});

test('调整今日时长保留已答任务，不重复计入自由练习，第二天恢复默认',()=>{
  const b=sample();
  const profile={minutes:15};
  const old=P.build(b,{profile},today);
  const completed=ids(old).slice(0,3);
  const unrelated=b.cards.find(x=>!ids(old).includes(x.id)).id;
  const days={[date]:Object.fromEntries([...completed,unrelated].map(id=>[id,2]))};
  const state={profile,date,todayMinutes:5,days};
  const short=P.build(b,state,today,old.items);
  assert.deepEqual(ids(short).slice(0,3),completed);
  assert.equal(short.items.length,5);
  assert(!ids(short).includes(unrelated));
  const longer=P.build(b,{...state,todayMinutes:30},today,short.items);
  assert(completed.every(id=>ids(longer).includes(id)));
  assert.equal(longer.items.length,b.cards.length-1);
  assert.equal(P.build(b,state,S.advance(today,1),old.items).minutes,15);
  for(const id of ids(old))days[date][id]=2;
  assert.deepEqual(ids(P.build(b,state,today,old.items)),ids(old));
});

test('错题先于一般到期题，积压时仍留新题时间，延期数量可核对',()=>{
  const b=sample();
  const records=Object.fromEntries(b.cards.slice(0,15).map(x=>[x.id,P.answer(null,2,at('2026-12-18'))]));
  records.id6=P.answer(null,0,at('2026-12-18'));
  records.id7=P.answer(null,1,at('2026-12-18'));
  const plan=P.build(b,{profile:{minutes:5},records},today);
  assert.deepEqual(ids(plan).slice(0,2),['id6','id7']);
  assert(plan.items.some(i=>!records[i.id]));
  assert.equal(plan.waiting,15);
  assert.equal(plan.postponed,15-plan.items.filter(i=>records[i.id]).length);
  assert(seconds(plan)<=300);
});

test('短时练习也能容纳一题已到期的长计算，避免新卡长期挤占',()=>{
  const b=sample();
  Object.assign(b.cards[0],{kind:'math',seconds:225});
  for(const rating of [0,2]){
    const records={id0:P.answer(null,rating,at('2026-12-17'))};
    const plan=P.build(b,{profile:{minutes:5},records},today);
    assert(ids(plan).includes('id0'));
    assert.equal(plan.postponed,0);
    assert(seconds(plan)<=300);
  }
});

test('同一考点可用另一种问法强化，未来才到期的已会题暂不再出',()=>{
  const b=sample();
  b.cards[0].concept=b.cards[1].concept='单元一重点';
  const records={id0:P.answer(null,0,today-60000)};
  const state={records,days:{[date]:{id0:0}},profile:{minutes:5}};
  const plan=P.build(b,state,today);
  assert(!ids(plan).includes('id0'));
  assert.equal(plan.items[0].id,'id1');
  assert.equal(plan.items[0].why,'同考点换问法');
  const done=P.answer(null,2,today);
  assert.equal(P.build(sample(1),{records:{id0:done}},today+1000).items.length,0);
});

test('无考试计划的纯判断、纯闪卡和单题课程按实际题量运行',()=>{
  const quiz=sample(0);
  quiz.quiz=[{id:'judge1',ch:1,options:['正确','错误'],answer:1,q:'判断题',why:'解析'}];
  assert.equal(P.config(quiz).goal,'memory');
  assert.equal(P.config(quiz,{goal:'exam'}).goal,'memory');
  assert.equal(P.config(quiz,{goal:'exam',date:'2027-01-31'}).goal,'exam');
  const a=P.build(quiz,{},today);
  assert.deepEqual(ids(a),['judge1']);
  assert.equal(a.items[0].section,'judge');
  assert.equal(a.items[0].sec,P.cost(quiz.quiz[0]));
  const b=sample(1);
  assert.deepEqual(ids(P.build(b,{},today)),['id0']);
  b.cards[0].seconds=360;
  const tooLong=P.build(b,{profile:{minutes:5}},today);
  assert.equal(tooLong.minSec,360);
  assert.deepEqual(tooLong.items,[]);
});

test('长期记忆和解题训练按目标改变题型组合',()=>{
  const memory=start(15,date,{goal:'memory'});
  const apply=start(15,date,{goal:'apply'});
  const number=(plan,types)=>plan.items.filter(item=>types.includes(P.kind(lookup.get(item.id)))).length;
  assert(number(memory,['cloze','cards','terms'])>number(apply,['cloze','cards','terms']));
  assert(number(apply,['math','quiz','judge'])>number(memory,['math','quiz','judge']));
  assert(number(apply,['math'])>0);
});

test('章节和题型同时生效，旧任务、课堂重点和到期错题都不能越过筛选范围',()=>{
  const old=start(15);
  const profile={chapters:[6],types:['judge','math'],minutes:30};
  const state={profile,records:{p29a:P.answer(null,0,today-86400000)},days:{[date]:{p27a:2}}};
  const plan=P.build(bank,state,today,old.items);
  const want=[...lookup.values()].filter(x=>x.ch===6&&['judge','math'].includes(P.kind(x)));
  assert.equal(plan.poolSize,want.length);
  assert.deepEqual(ids(plan).sort(),want.map(x=>x.id).sort());
  assert.equal(plan.waiting,0);
  const empty=start(15,date,{chapters:[1],types:['math']});
  assert.equal(empty.poolSize,0);
  assert.deepEqual(empty.items,[]);
});

// A deterministic coverage check for the built-in course, not a prediction of learner outcomes.
function replay(minutes,missEvery=0){
  const state={profile:{goal:'exam',minutes},records:{},days:{}};
  let turns=0,weak=0,related=0;
  for(let day=0;day<18;day++){
    const now=new Date(2026,11,19+day,11).getTime();
    const plan=P.build(bank,state,now);
    assert(seconds(plan)<=minutes*60);
    assert.equal(new Set(ids(plan)).size,plan.items.length);
    for(const {id,section,why} of plan.items){
      turns++;
      if(section==='weak')weak++;
      if(why==='同考点换问法')related++;
      const rating=missEvery&&turns%missEvery===0?0:2;
      state.records[id]=P.answer(state.records[id],rating,now);
      if(!rating)state.records[id]=P.answer(state.records[id],0,now+120000);
      (state.days[plan.date]??={})[id]=rating;
    }
  }
  return {seen:Object.keys(state.records).map(id=>lookup.get(id)),weak,related};
}
test('模拟考前 18 天每天 15 分钟，无错题情况下覆盖全部高优先级题',()=>{
  const seen=new Set(replay(15).seen);
  const missing=[...lookup.values()].filter(x=>x.priority===3&&!seen.has(x));
  assert.deepEqual(missing.map(x=>x.id),[]);
});
test('模拟每天仅 5 分钟，考前仍练到七道课堂选择、名词和纸算',()=>{
  const {seen}=replay(5);
  const done=new Set(seen.map(x=>x.id));
  assert.deepEqual(bank.exam.classroom.filter(id=>!done.has(id)),[]);
  assert(seen.some(x=>P.kind(x)==='terms'),'缺少名词解释');
  assert(seen.some(x=>P.kind(x)==='math'),'缺少纸算');
});
test('连续 18 天每隔一题答错、重练也错时，复习和新题仍能兼顾',()=>{
  for(const minutes of [5,15]){
    const {seen,weak,related}=replay(minutes,2);
    assert(weak>0&&related>0);
    assert(bank.exam.classroom.every(id=>seen.includes(lookup.get(id))));
    assert(seen.some(x=>P.kind(x)==='terms'));
    assert(seen.some(x=>P.kind(x)==='math'));
  }
});
