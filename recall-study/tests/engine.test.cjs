const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const S = require('../src/schedule.js');
const course=require('../content/course.json');
const sample=require('../content/example.json');
const t=+new Date(2026,11,31,22,55);
const pool=Array.from({length:20},(_,i)=>({id:'a'+i,key:i%2===0}));
test('课件数据和示例均能通过校验',async()=>{
  const {validate}=await import('../scripts/validate.mjs');
  validate(structuredClone(course));validate(structuredClone(sample));
});
test('拒绝重复题号、错误章节、无效答案',async()=>{
  const {validate}=await import('../scripts/validate.mjs');
  const base=structuredClone(sample);
  for(const change of [{id:base.cards[0].id},{ch:99},{answer:4},{options:['A','A','B','C']}]){
    const d=structuredClone(base);Object.assign(d.quiz[0],change);
    assert.throws(()=>validate(d));
  }
});
test('未碰过的题目与到期题的优先级',()=>{
  const records={a19:{rating:2,due:t-1},a18:{rating:0,due:t-1},a0:{rating:1,due:t+1}};
  const ids=S.group(pool,records,5,[],[],t).ids;
  assert.deepEqual(ids.slice(0,2),['a18','a19']);
  assert(!ids.includes('a0'));assert.equal(new Set(ids).size,5);
});
test('首组和换一组都按所选范围出题',()=>{
  const a=S.group(pool,{},5,['a9','a0']);
  assert.deepEqual(a.ids.slice(0,2),['a9','a0']);
  const b=S.group(pool,{},5,[],a.ids);
  assert(b.ids.every(id=>!a.ids.includes(id)));
  assert.equal(S.group(pool.slice(0,2),{},10).ids.length,2);
});
test('答错或模糊后隔两题重练，最末题也不丢失，不会无限重复',()=>{
  const s=S.group(pool,{},5);const id=s.ids[0];
  S.mark(s,0);
  assert.equal(s.queue[3],id);
  S.next(s);
  while(s.index<s.queue.length&&s.index<12){S.mark(s,1);S.next(s);}
  assert.equal(s.queue.length,10);assert.equal(s.index,10);
  assert.equal(Object.keys(s.marked).length,5);
});
test('弱题回访时间、跨年复习间隔与提前练习',()=>{
  assert.equal(S.review(null,0,t).due,t+600000);
  assert.equal(S.review(null,1,t).due,t+3600000);
  let r=S.review(null,2,t);
  assert.equal(S.day(r.due),'2027-01-01');
  assert.equal(S.review(r,2,t+30000).due,r.due);
  for(const days of [3,7,14,30,30]){
    const due=r.due;
    r=S.review(r,2,due);
    assert.equal(r.due,S.advance(due,days));
  }
  assert.equal(S.review(r,0,r.due).stage,0);
});
test('连续学习不受跨年和今天暂未学习影响',()=>{
  const days={'2026-12-31':{},'2026-12-30':{}};
  assert.equal(S.streak(days,t),2);
  assert.equal(S.streak(days,S.advance(t,1)),2);
  assert.equal(S.streak(days,S.advance(t,2)),0);
});
function interfaceTest(data,mem={},clock={now:+new Date(2026,11,19,11)}) {
  const slots={dialog:{showModal(){this.open=true;},close(){this.open=false;}},notice:{classList:{add(){},remove(){}}}},handlers={};
  const context=vm.createContext({
    BANK:data,AI_PROMPT:"测试",setTimeout(){},clearTimeout(){},Date:class extends Date{
      constructor(...args){if(args.length)super(...args);else super(clock.now);}
      static now(){return clock.now;}
    },document:{
      documentElement:{dataset:{}},querySelector(){return null;},
      getElementById(id){return slots[id]??={};},
      addEventListener(k,f){handlers[k]=f;}
    },localStorage:{getItem:k=>mem[k],setItem:(k,v)=>mem[k]=v},window:{scrollTo(){},location:{reload(){}}}
  });
  const run=src=>vm.runInContext(src,context);
  for (const f of ['courses','media','schedule','planner','icons','appearance','author','ai-import','ai-panel','motion','turns','recap','today','app'])run(fs.readFileSync(path.join(__dirname,'../src',f+'.js'),'utf8'));
  const click=(act,val)=>handlers.click({target:{closest:()=>({dataset:{act,val:val==null?undefined:String(val)}})}});
  return {run,slots,mem,handlers,click};
}
test('外观默认清透并开启液态玻璃，切换后重启和换课都沿用本机偏好',()=>{
  const a=interfaceTest(course);
  const appearance=app=>app.run('document.documentElement.dataset.theme+"/"+document.documentElement.dataset.glass');
  assert.equal(appearance(a),'ice/true');
  a.click('tab','me');
  assert.match(a.slots.main.innerHTML,/data-val="appearance"/);
  a.click('go','appearance');
  assert.match(a.slots.main.innerHTML,/data-val="ice" aria-pressed="true"/);
  assert.match(a.slots.main.innerHTML,/data-act="setGlass"[^>]*aria-checked="true"/);
  a.click('setTheme','paper');assert.equal(appearance(a),'paper/true');
  a.click('setGlass');assert.equal(appearance(a),'paper/false');
  a.click('setTheme','night');assert.equal(appearance(a),'night/false');
  const restart=interfaceTest(course,a.mem);
  assert.equal(appearance(restart),'night/false');
  const other=interfaceTest(sample,a.mem);
  assert.equal(appearance(other),'night/false');
  other.click('go','appearance');
  assert.match(other.slots.main.innerHTML,/data-val="night" aria-pressed="true"/);
  assert.match(other.slots.main.innerHTML,/data-act="setGlass"[^>]*aria-checked="false"/);
  other.click('setGlass');
  assert.equal(appearance(interfaceTest(course,a.mem)),'night/true');
});
test('外观存储损坏或包含未知值时回退，切换主题不改动每日进度和自由练习草稿',()=>{
  for(const invalid of ['{','null','{"theme":"unknown","glass":"false"}']){
    const a=interfaceTest(course,{'zhifan.appearance.v1':invalid});
    assert.equal(a.run('document.documentElement.dataset.theme'),'ice');
    assert.equal(a.run('document.documentElement.dataset.glass'),'true');
  }
  const a=interfaceTest(course);
  a.click('launch');a.click('pick',a.run('current().answer'));a.click('next');
  a.click('go','cards');a.click('blank',1);
  const before=a.run('JSON.stringify(st)');
  a.click('tab','me');a.click('go','appearance');
  a.click('setTheme','paper');a.click('setTheme','invalid');a.click('setGlass');
  assert.equal(a.run('document.documentElement.dataset.theme'),'paper');
  a.run('window.zhifanBack()');assert.equal(a.run('view'),'me');
  a.click('tab','practice');
  assert.equal(a.run('JSON.stringify(st)'),before);
  assert.match(a.slots.main.innerHTML,/<mark>PbSO₄<\/mark>/);
});
test('底栏只有练习和我，进入我后能找到管理功能，再回到原题',()=>{
  const a=interfaceTest(course);
  assert.equal(a.slots.bar.innerHTML.match(/<button/g).length,2);
  assert.match(a.slots.bar.innerHTML,/练习<\/button>.*我<\/button>/);
  assert.doesNotMatch(a.slots.main.innerHTML,/data-act="(?:prefs|courses|plan|forecast)"/);
  a.click('launch');
  const id=a.run('current().id');
  assert.doesNotMatch(a.slots.main.innerHTML,/<aside|class="banner"/);
  a.click('tab','me');
  for(const action of ['courses','schedule','plan','forecast','prefs']){
    assert(a.slots.main.innerHTML.includes('data-act="'+action+'"'));
  }
  for(const view of ['library','saved','stats']){
    assert(a.slots.main.innerHTML.includes('data-val="'+view+'"'));
    a.click('go',view);
    assert.equal(a.run('view'),view);
    a.run('window.zhifanBack()');
    assert.equal(a.run('view'),'me');
  }
  a.click('tab','practice');
  assert.equal(a.run('view'),'run');
  assert.equal(a.run('current().id'),id);
  a.click('go','today');a.click('go','cards');a.click('blank',1);
  a.click('tab','me');a.click('tab','practice');
  assert.equal(a.run('view'),'cards');
  assert.match(a.slots.main.innerHTML,/<mark>PbSO₄<\/mark>/);
});
test('长解析也有独立的下一题操作，答对和记住了各庆祝一次，答错不庆祝',()=>{
  const a=interfaceTest(structuredClone(course));
  a.slots.main.dataset={};
  a.run('let effects=0; StudyMotion.celebrate=()=>effects++');
  a.click('launch');
  a.run('current().why="解析".repeat(1600)');
  const correct=a.run('current().answer');
  a.click('next');assert.equal(a.run('session().index'),0);
  a.click('pick',correct);a.click('pick',correct);
  assert.equal(a.run('effects'),1);
  assert.equal(a.slots.main.dataset.actions,'true');
  assert.match(a.slots.main.innerHTML,/解析.{2000,}[\s\S]*class="nextBar"[\s\S]*data-act="next"[^>]*>下一题/);
  a.click('tab','me');a.click('tab','practice');
  assert.match(a.slots.main.innerHTML,/class="nextBar"/);
  assert.equal(a.run('effects'),1);
  a.click('next');assert.equal(a.slots.main.dataset.actions,'false');
  a.click('pick',a.run('(current().answer+1)%current().options.length'));
  assert.equal(a.run('effects'),1);
  assert.match(a.slots.main.innerHTML,/class="nextBar".*正确答案/);
  a.click('go','cards');a.click('flip');a.click('rate',2);
  assert.equal(a.run('effects'),2);
});
test('连续跳过不计分，跨刷新右滑撤回并原样恢复各题的填空进度',()=>{
  const a=interfaceTest(course);
  a.click('go','cards');
  const ids=a.run('session().queue.slice()');
  a.click('blank',1);a.click('forward');
  assert.equal(a.run('current().id'),ids[1]);
  a.click('flip');a.click('forward');
  assert.equal(a.run('current().id'),ids[2]);
  const b=interfaceTest(course,a.mem);
  b.click('go','cards');b.click('previous');
  assert.equal(b.run('current().id'),ids[1]);
  assert.equal(b.run('session().open'),true);
  b.click('previous');
  assert.equal(b.run('current().id'),ids[0]);
  assert.match(b.slots.main.innerHTML,/<mark>PbSO₄<\/mark>/);
  assert.equal(b.run('JSON.stringify(session().queue)'),JSON.stringify(ids));
  assert.equal(b.run('recapHistory().length'),0);
  b.click('flip');b.click('rate',2);
  assert.equal(b.run('current().id'),ids[1]);
  assert.equal(b.run('session().open'),true);
  assert.equal(b.run('recapHistory().length'),1);
});
test('已作答的题只能回看，来回滑动不重评，错误选项和选项顺序保留',()=>{
  const a=interfaceTest(course);
  a.click('launch');
  const original=a.run('current().id');
  const picked=a.run('(current().answer+1)%4');
  a.click('pick',picked);a.click('forward');
  const nextId=a.run('current().id');
  const before=a.run('JSON.stringify(st)');
  a.click('previous');
  assert.match(a.slots.main.innerHTML,/本轮回看 · 答错了/);
  assert.match(a.slots.main.innerHTML,/你的选择/);
  assert.equal(a.run('session().trail[0].id'),original);
  assert.equal(a.run('session().trail[0].pick'),picked);
  a.click('pick',0);a.click('rate',2);a.click('pastFlip');
  assert.doesNotMatch(a.slots.main.innerHTML,/你的选择/);
  a.click('forward');
  assert.equal(a.run('past'),null);
  assert.equal(a.run('current().id'),nextId);
  assert.equal(a.run('JSON.stringify(st)'),before);
  a.click('pick',a.run('current().answer'));
  a.click('previous');a.run('window.zhifanBack()');
  assert.match(a.slots.main.innerHTML,/答对了/);
  assert.equal(a.run('current().id'),nextId);
});
test('跳过移到末尾，最后一题不会被吞掉，完成页可回看最后一题',()=>{
  const a=interfaceTest(course);
  a.click('launch');
  const id=a.run('current().id'),remaining=a.run('dayInfo().left');
  a.click('forward');
  assert.equal(a.run('dayInfo().left'),remaining);
  assert.equal(a.run('session().queue.at(-1)'),id);
  for(let i=1;i<remaining;i++){
    if(a.run('isQuiz()')){a.click('pick',a.run('current().answer'));a.click('forward');}
    else{a.click('flip');a.click('rate',2);}
  }
  a.click('forward');
  assert.equal(a.run('current().id'),id);
  assert.equal(a.run('dayInfo().left'),1);
  assert.equal(a.run('recapHistory().length'),remaining-1);
  a.click('pick',a.run('current().answer'));a.click('forward');
  assert.match(a.slots.main.innerHTML,/今日计划已完成/);
  a.click('previous');
  assert.match(a.slots.main.innerHTML,/本轮回看 · 答对了/);
  a.click('live');
  assert.match(a.slots.main.innerHTML,/今日计划已完成/);
});
test('练习回顾单题重练独立于进行中的每日练习和自由题组',()=>{
  const a=interfaceTest(course);
  a.click('launch');
  a.click('pick',a.run('current().answer'));a.click('next');
  a.click('go','cards');a.click('blank',1);
  const decks=a.run('JSON.stringify([st.round,st.sets])');
  a.click('tab','me');a.click('go','recap');a.click('recapDayOpen',a.run('day()'));
  assert.match(a.slots.main.innerHTML,/再练这道题/);
  a.click('single','p27a');
  assert.equal(a.run('view'),'redo');
  a.click('pick',a.run('current().answer'));a.click('next');
  assert.match(a.slots.main.innerHTML,/重练完成/);
  a.run('window.zhifanBack()');assert.equal(a.run('view'),'recap');
  a.click('tab','practice');assert.equal(a.run('view'),'cards');
  assert.equal(a.run('JSON.stringify([st.round,st.sets])'),decks);
  assert.match(a.slots.main.innerHTML,/<mark>PbSO₄<\/mark>/);
});
test('替换成单卡课程后，可翻卡、自评、重练、去重和切换自测',()=>{
  const {run,slots}=interfaceTest(sample);
  assert(slots.main.innerHTML.includes(sample.title));
  run("go('cards')");
  run('session().open=true;render()');
  assert(slots.main.innerHTML.includes(sample.cards[0].a));
  run('rate(0);session().open=true;rate(2)');
  assert(slots.main.innerHTML.includes('本组练习完成'));
  assert.equal(run('Object.keys(st.days[day()]).length'),1);
  run("st.mode='quiz';render();pick(2)");
  assert(slots.main.innerHTML.includes('答对了'));
  assert.equal(run('Object.keys(st.days[day()]).length'),2);
});
test('纯闪卡课程可运行，题干按文本处理',async()=>{
  const data=structuredClone(sample);
  delete data.quiz;delete data.first;
  data.cards[0].q='<i>练习</i>';
  (await import('../scripts/validate.mjs')).validate(data);
  const {slots,run}=interfaceTest(data);
  run("go('cards')");
  assert(slots.main.innerHTML.includes('&lt;i&gt;'));
  assert(!slots.main.innerHTML.includes('选择自测'));
});
test('逐个挖空、刷新续答、揭晓全部、下一题和重练不泄露答案',()=>{
  const a=interfaceTest(course);
  a.run("go('cards')");
  assert.equal(a.run('st.mode'),'cloze');
  assert(!a.slots.main.innerHTML.includes('PbSO₄'));
  a.click('blank',1);
  assert(a.slots.main.innerHTML.includes('<mark>PbSO₄</mark>'));
  assert(!a.slots.main.innerHTML.includes('H₂O'));
  const {run,slots,click}=interfaceTest(course,a.mem);
  run("go('cards')");
  assert(slots.main.innerHTML.includes('<mark>PbSO₄</mark>'));
  click('blank',3);click('blank',5);
  assert(run('session().open'));
  assert(slots.main.innerHTML.includes('稀硫酸'));
  click('rate',0);
  assert(!slots.main.innerHTML.includes('<mark>'));
  assert.equal(run('session().queue[3]'),'g027');
  click('flip');click('rate',2);click('flip');click('rate',2);
  assert(!slots.main.innerHTML.includes('PbSO₄'));
});
test('名词题干和卡片背景不可翻开，遮住后同时清除提示、原文和评分入口',()=>{
  const bank=structuredClone(course);
  const item=bank.cards.find(x=>x.id==='t14');
  item.hint='提示只应在主动查看时出现';
  const a=interfaceTest(bank);
  a.click('single',item.id);
  const front=a.slots.main.innerHTML;
  assert.equal(front.match(/data-act="flip"/g).length,1);
  assert.match(front,/<button [^>]*data-act="flip"/);
  assert(!front.includes(item.a));
  a.click('hint');assert(a.slots.main.innerHTML.includes(item.hint));
  a.click('flip');assert(a.slots.main.innerHTML.includes(item.a));
  assert.match(a.slots.main.innerHTML,/data-act="cover"/);
  a.click('cover');a.click('rate',2);
  assert(!a.slots.main.innerHTML.includes(item.a));
  assert(!a.slots.main.innerHTML.includes(item.hint));
  assert.doesNotMatch(a.slots.main.innerHTML,/data-act="rate"/);
  assert.equal(a.run('current().id'),item.id);
  assert.equal(a.run('Object.keys(st.records).length'),0);
  const b=interfaceTest(bank,a.mem);b.run("go('cards')");
  assert(!b.slots.main.innerHTML.includes(item.a));
  b.click('flip');b.click('rate',2);
  assert.equal(b.run('st.records.t14.rating'),2);
});
test('填空能逐空遮回，全部揭晓后单独遮住时移除含答案的解析并保留其余空',()=>{
  const a=interfaceTest(course);
  a.click('single','g027');
  a.click('blank',1);a.click('blank',1);
  assert(!a.slots.main.innerHTML.includes('PbSO₄'));
  a.click('blank',3);a.click('flip');
  assert.match(a.slots.main.innerHTML,/总反应/);
  assert.equal((a.slots.main.innerHTML.match(/<mark>/g)||[]).length,3);
  a.click('blank',1);
  assert.doesNotMatch(a.slots.main.innerHTML,/PbSO₄|总反应|data-act="rate"/);
  assert.match(a.slots.main.innerHTML,/<mark>H₂O<\/mark>/);
  assert.match(a.slots.main.innerHTML,/<mark>稀硫酸<\/mark>/);
  const b=interfaceTest(course,a.mem);b.run("go('cards')");
  assert.deepEqual([...b.run('session().revealed')],[3,5]);
  b.click('blank',1);assert(b.run('session().open'));
  b.click('cover');assert.doesNotMatch(b.slots.main.innerHTML,/PbSO₄|稀硫酸|H₂O|总反应|data-act="rate"/);
  b.click('blank',5);b.click('cover');
  assert(!b.slots.main.innerHTML.includes('稀硫酸'));
  assert.equal(b.run('Object.keys(st.records).length'),0);
});
test('每日练习中键盘切换、逐空遮回、退出续练均不误计作答',()=>{
  const a=interfaceTest(course);
  a.click('minutes',5);a.click('launch');
  const id=a.run('current().id');
  const key=key=>a.handlers.keydown({target:{closest:()=>null},preventDefault(){},key});
  key(' ');assert(a.run('session().open'));
  a.click('blank',1);assert(!a.run('session().open'));
  key('Enter');key('Enter');key('3');
  assert.equal(a.run('dayInfo().done'),0);
  const b=interfaceTest(course,a.mem);b.click('launch');
  assert.equal(b.run('current().id'),id);
  assert.doesNotMatch(b.slots.main.innerHTML,/<mark>|data-act="rate"/);
  b.click('flip');b.click('rate',2);
  assert.equal(b.run('dayInfo().done'),1);
});
test('原版学习记录和收藏保留，旧组题切换为挖空',()=>{
  const key='zhifan.v1.'+course.id;
  const old={v:1,course:course.id,mode:'quiz',saved:['r201'],records:{r201:{rating:1}},sets:{quiz:{ids:['q1']}}};
  const {run}=interfaceTest(course,{[key]:JSON.stringify(old)});
  assert.equal(run('st.mode'),'cloze');assert.equal(run('st.saved[0]'),'r201');
  assert.equal(run('st.records.r201.rating'),1);assert(!run('st.sets.quiz'));
});
test('考前入口依次定位课堂选择、名词、计算，前两道计算对应平壁和相变',()=>{
  const {run,click,slots}=interfaceTest(course);
  click('plan');assert(slots.dialog.open);assert(slots.dialog.innerHTML.includes('课堂 7 题'));
  click('classroom');assert(!slots.dialog.open);
  assert.deepEqual([...run('session().ids')],course.exam.classroom);
  for(const id of course.exam.classroom){
    assert.equal(run('current().id'),id);
    assert.deepEqual([...run('session().order')].sort(),[0,1,2,3]);
    click('pick',run('current().answer'));
    assert(slots.main.innerHTML.includes('答对了'));click('next');
  }
  assert(slots.main.innerHTML.includes('本组练习完成'));
  click('starter','terms');assert.equal(run('session().ids.length'),5);
  assert(!slots.main.innerHTML.includes(run('current().a')));
  click('starter','math');assert.deepEqual([...run('session().ids')],['math01','math03']);
  assert(!slots.main.innerHTML.includes('1.456×10⁴'));click('flip');assert(slots.main.innerHTML.includes('1.456×10⁴'));
});
test('卡库支持判断、挖空和单题，判断只接受两个选项',()=>{
  const {run,click,slots}=interfaceTest(course);
  run("go('library','judge')");assert.equal(run('libraryItems().length'),14);
  click('selected','quiz');assert.deepEqual([...run('session().order')],[0,1]);
  click('pick',3);assert.equal(run('session().pick'),null);
  click('pick',run('current().answer'));assert(slots.main.innerHTML.includes('答对了'));
  run("go('library','cloze')");assert.equal(run('libraryItems().length'),80);
  assert(!slots.matches.innerHTML.includes('{{'));
  click('single','g027');assert.equal(run('st.mode'),'cloze');assert.equal(run('current().id'),'g027');
});
test('到期题很多时，一组至少留一个未见考点',()=>{
  const records=Object.fromEntries(pool.slice(0,19).map(x=>[x.id,{rating:1,due:t-1}]));
  assert(S.group(pool,records,5,[],[],t).ids.includes('a19'));
});
test('拒绝空白或不配对的挖空、无效日程、错误判断答案',async()=>{
  const {validate}=await import('../scripts/validate.mjs');
  for(const bad of ['空白','遗漏{{答案}','{{ }}','{{a}}}}','{{x{{y}}}}']){
    const data=structuredClone(course);data.cards[0].q=bad;assert.throws(()=>validate(data));
  }
  const d=structuredClone(course);d.exam.date='2027-02-29';assert.throws(()=>validate(d));
  const e=structuredClone(course);e.quiz.find(x=>x.options.length===2).answer=2;assert.throws(()=>validate(e));
});
test('逐题检查卡片、解析、页码和考前练习总数',()=>{
  const {click,slots,run}=interfaceTest(course);
  assert.equal(course.cards.length,226);assert.equal(course.quiz.length,61);
  for(const x of [...course.cards,...course.quiz]){
    click('single',x.id);
    assert.equal(run('current().id'),x.id);
    if(x.options)click('pick',x.answer);else click('flip');
    assert(slots.main.innerHTML.includes(x.ref),x.id);
    assert(!/undefined|\{\{|\}\}/.test(slots.main.innerHTML),x.id);
  }
});
test('首页展示题单，错题跨题型回访，刷新续练，做完后明日预告反映错因',()=>{
  let a=interfaceTest(course);
  assert.equal(a.run('view'),'today');
  assert(a.slots.main.innerHTML.includes('14 题 · 约 15 分钟'));
  assert(a.slots.main.innerHTML.includes('3.5 分钟'));
  a.click('launch');assert.equal(a.run('current().id'),'p27a');
  a.click('pick',a.run('(current().answer+1)%4'));
  assert(a.run('st.records.p27a.rating===0'));
  let b=interfaceTest(course,a.mem);
  assert(b.slots.main.innerHTML.includes('继续练习'));
  b.click('launch');assert(b.slots.main.innerHTML.includes('正确答案'));
  b.click('next');
  const seen=[];
  for(let n=0;n<20&&b.run('current()');n++){
    seen.push(b.run('current().id'));
    if(b.run('isQuiz()')){
      b.click('pick',b.run('current().answer'));b.click('next');
    }else{
      b.click('flip');b.click('rate',2);
    }
  }
  assert.equal(seen[2],'p27a');assert.equal(seen.length,14);
  assert(seen.includes('t14')&&seen.includes('math01'));
  assert(b.slots.main.innerHTML.includes('今日计划已完成'));
  assert.equal(b.run('dayInfo().done'),14);
  b.click('forecast');assert(b.slots.dialog.innerHTML.includes('错后再测'));
  b.click('close');b.click('go','today');
  assert(b.slots.main.innerHTML.includes('今日练习完成'));
});
test('临时缩时、分组优先、部分揭晓断点和跨零点换日',()=>{
  const clock={now:+new Date(2026,11,19,18)};
  const a=interfaceTest(course,{},clock);
  a.click('minutes',5);a.click('launch');a.click('blank',1);
  const b=interfaceTest(course,a.mem,clock);
  b.click('launch');assert(b.slots.main.innerHTML.includes('<mark>'));
  b.click('flip');b.click('rate',2);b.click('go','today');b.click('minutes',15);
  assert.equal(b.run('dayInfo().done'),1);
  b.click('launch','terms');assert.equal(b.run('current().kind'),'terms');
  b.click('go','today');b.click('minutes',5);
  clock.now+=86400000;b.handlers.visibilitychange();
  assert.equal(b.run('st.today.date'),'2026-12-20');
  assert.equal(b.run('st.today.minutes'),15);
  assert.equal(b.run('dayInfo().done'),0);
  assert.equal(b.run('st.round'),null);
});
test('计划和自由练习同步计数，暂停后完成的题不重复要求作答',()=>{
  const a=interfaceTest(course);
  a.click('launch');a.click('go','cards');a.click('single','p27a');
  a.click('pick',a.run('current().answer'));a.click('go','today');
  assert.equal(a.run('dayInfo().done'),1);
  a.click('launch');assert.equal(a.run('current().id'),'p27b');
});
test('限定章节和题型后立即重排，保存目标，再次打开仍生效',()=>{
  const a=interfaceTest(course);
  a.click('profile');
  a.slots.dialog.querySelectorAll=sel=>sel.includes('chapters')?[{value:'6'}]:[{value:'math'}];
  a.slots.purpose={value:'apply'};a.slots.minutes={value:'10'};a.slots.deadline={value:''};
  a.click('applyProfile');
  const b=interfaceTest(course,a.mem);
  assert.equal(b.run('st.profile.goal'),'apply');
  assert.equal(b.run('st.today.minutes'),10);
  assert(b.run("st.today.items.length>0&&st.today.items.every(i=>lookup.get(i.id).ch===6&&lookup.get(i.id).kind==='math')"));
  assert(b.slots.main.innerHTML.includes('锂离子电池 · 纸笔计算'));
});
test('粘贴换课后进度独立，支持纯判断，内置课程可切回',()=>{
  const a=interfaceTest(course);
  a.click('launch');a.click('pick',a.run('current().answer'));
  a.run("importBank('# Test\\nQ1\\tA1\\tTopic')");
  const b=interfaceTest(course,a.mem);assert.equal(b.run('course.title'),'Test');
  assert.equal(b.run('dayInfo().done'),0);b.click('launch');b.click('flip');b.click('rate',2);
  b.run("importBank(JSON.stringify({id:'onejudge',title:'单项判断',topics:['章'],quiz:[{id:'test',ch:1,q:'题目',options:['对','错'],answer:0,why:'解析'}]}))");
  const c=interfaceTest(course,a.mem);assert.equal(c.run('st.mode'),'quiz');
  c.click('launch');c.click('pick',0);c.click('next');assert(c.slots.main.innerHTML.includes('今日计划已完成'));
  c.click('switch',course.id);
  const d=interfaceTest(course,a.mem);assert.equal(d.run('course.title'),course.title);
  assert.equal(d.run('dayInfo().done'),1);assert(d.run('st.records.p27a.rating===2'));
});

test('记忆情况区分当日纠正与跨日独立答对，支持按状态回练',()=>{
  const clock={now:+new Date(2026,11,19,11)};
  const a=interfaceTest(course,{},clock);
  const practice=n=>{a.click('single','t14');a.click('flip');a.click('rate',n);};
  practice(0);practice(2);
  a.click('go','stats');assert(a.slots.main.innerHTML.includes('记忆情况'));
  a.click('level','checking');assert.equal(a.run('libraryItems().length'),1);
  clock.now+=86400000;a.handlers.visibilitychange();practice(2);
  assert.equal(a.run("level(lookup.get('t14'))"),'checking');
  clock.now+=86400000;a.handlers.visibilitychange();practice(2);
  a.click('level','stable');assert.equal(a.run('libraryItems().length'),1);
  assert(a.slots.matches.innerHTML.includes('到期'));
});

test('储能题库每道课内题均可对照原图，名词解释与打印稿一致',()=>{
  const pages=new Set(),items=course.cards.concat(course.quiz);
  const notes=fs.readFileSync(path.join(__dirname,'../储能名词解释-课件原文.md'),'utf8');
  assert.equal(items.filter(x=>x.kind==='terms').length,36);
  for(const x of items){
    if(x.extra)continue;
    assert(x.pages?.length&&x.sourceType,x.id);
    for(const n of x.pages)pages.add(n);
    if(x.kind==='terms'){
      assert.equal(x.sourceType,['t32','t33'].includes(x.id)?'PPT 勘误':'PPT 原文');
      assert(!x.tip);
      assert(notes.includes('> '+x.a),x.id);
    }
  }
  assert.equal(pages.size,74);
  for(const n of pages)assert(fs.existsSync(path.join(__dirname,'../content/photos','slide_'+String(n).padStart(2,'0')+'.jpg')),String(n));
});
test('课堂选择保留投影顺序，教材补充不混入日常练习',()=>{
  const a=interfaceTest(course);
  for(const id of course.exam.classroom){
    a.click('single',id);
    assert.equal(a.run('session().order.join()'),'0,1,2,3');
    assert.equal(a.run('current().sourceType'),'课堂原题');
  }
  assert.equal(a.run("go('library');libraryItems().length"),281);
  assert.equal(a.run("go('library','extra');libraryItems().length"),6);
  assert(a.run("libraryItems().every(x=>x.extra)"));
  assert(a.run("modes.every(([mode])=>{st.mode=mode;return scope().every(x=>!x.extra)})"));
  assert(a.run("st.today.items.every(it=>!lookup.get(it.id).extra)"));
});
test('名词先回想再对照老师原句与照片，安卓返回键逐层退出',()=>{
  const a=interfaceTest(course);
  a.run("const CLASS_PHOTOS={'19':'YQ=='}");
  const answer=course.cards.find(x=>x.id==='t14').a;
  a.click('single','t14');
  assert(!a.slots.main.innerHTML.includes(answer));
  a.click('flip');
  assert(a.slots.main.innerHTML.includes(answer));
  assert(a.slots.main.innerHTML.includes('原图 P19'));
  a.click('photo',19);
  assert(a.slots.dialog.innerHTML.includes('data:image/jpeg;base64,YQ=='));
  assert(a.run("window.zhifanBack()"));
  assert(!a.slots.dialog.open);
  assert(a.run("window.zhifanBack()"));
  assert.equal(a.run("view"),'today');
  assert(!a.run("window.zhifanBack()"));
});
test('当天补完任务后标绿，跨日、跨年与导入备份保留完成记录，旧版只有作答不推定完成',async()=>{
  const clock={now:+new Date(2026,11,31,15,30)};
  const a=interfaceTest(course,{},clock);
  a.click('minutes',5);a.click('launch');
  const total=a.run('st.today.items.length');
  assert(total>0);
  for(let i=0;i<total;i++){
    if(a.run('isQuiz()')){a.click('pick',a.run('current().answer'));a.click('next');}
    else{a.click('flip');a.click('rate',2);}
  }
  assert.equal(a.run('st.completedDays[day()].total'),total);
  const old=JSON.parse(a.run('JSON.stringify(st)'));
  delete old.completedDays;
  const key='zhifan.v1.'+course.id;
  clock.now+=86400000;
  const b=interfaceTest(course,{[key]:JSON.stringify(old)},clock);
  assert.equal(b.run('st.completedDays["2026-12-31"].total'),total);
  assert.equal(b.run('st.completedDays[day()]'),undefined);
  b.run("let sent;window.ZhifanHost={saveJson:(filename,body)=>sent=body};download()");
  const c=interfaceTest(course,{},clock);
  c.run("const confirm=()=>true");
  await c.run("restore({size:1,text:async()=>"+JSON.stringify(b.run('sent'))+"})");
  c.click('go','recap');c.click('recapMonth',-1);
  assert.match(c.slots.main.innerHTML,/isComplete" data-act="recapDayOpen" data-val="2026-12-31"/);
  old.today=old.round=null;
  const d=interfaceTest(course,{[key]:JSON.stringify(old)},clock);
  assert.equal(d.run('st.completedDays["2026-12-31"]'),undefined);
});
test('临时增加今日任务时，完成状态随新计划重新判断',()=>{
  const a=interfaceTest(course);
  a.click('minutes',5);a.click('launch');
  for(let i=0;i<40&&a.run('current()');i++){
    if(a.run('isQuiz()')){a.click('pick',a.run('current().answer'));a.click('next');}
    else{a.click('flip');a.click('rate',2);}
  }
  assert(a.run('st.completedDays[day()]'));
  a.click('go','today');a.click('minutes',30);
  assert(a.run('dayInfo().left>0'));
  assert.equal(a.run('st.completedDays[day()]'),undefined);
});
test('安卓导出接口与网页备份格式一致，可在另一端恢复和继续学习',async()=>{
  const a=interfaceTest(course);
  a.click('single','t14');a.click('flip');a.click('rate',2);
  a.run("let sent;window.ZhifanHost={saveJson:(name,body)=>{sent=[name,body]}};st.saved=['t14'];download()");
  assert.equal(a.run('sent[0]'),'知返-energy-storage-2026-12-19.json');
  const backup=a.run('sent[1]'),b=interfaceTest(course);
  assert.equal(JSON.parse(backup).course,course.id);
  b.run("const confirm=()=>true,clearTimeout=()=>{},setTimeout=()=>0;$('notice').classList={add(){}}");
  await b.run("restore({size:1,text:async()=>"+JSON.stringify(backup)+"})");
  assert.equal(b.run("st.records.t14.rating"),2);
  assert.equal(b.run("st.saved[0]"),'t14');
  assert.equal(b.slots.notice.textContent,'已导入学习记录');
  assert.equal(interfaceTest(course,b.mem).run('st.records.t14.rating'),2);
});

test('P5、P31、P46、P62、P81 勘误同步到答案、挖空与选择解析',()=>{
  const byId=new Map(course.cards.concat(course.quiz).map(x=>[x.id,x]));
  const text=key=>{const x=byId.get(key);return [x.q,x.a,x.tip,x.why].join(' ')};
  for(const id of byId.keys())assert.doesNotMatch(text(id),/结核能|电解制|比能量：位质量|单位为库仑\s*\(Ah/);
  assert.equal((text('r111').match(/释放结合能/g)||[]).length,2);
  assert.match(text('e05'),/释放结合能/);
  for(const id of ['r710','e48'])assert.match(text(id),/碱性电解质有助/);
  for(const id of ['e26','r502','g105'])assert(text(id).includes('负极（阳极）生成 Cd(OH)₂'));
  for(const id of ['e26','r503','g106'])assert(text(id).includes('正极（阴极）生成 Ni(OH)₂'));
  assert.match(text('t32'),/比能量：单位质量或单位体积/);
  assert.equal(byId.get('t33').a,byId.get('g205').q.replace(/[{}]/g,''));
  assert.match(text('t33'),/单位为库仑（C），常用安时（Ah）或毫安时（mAh）表示/);
  const a=interfaceTest(course);
  for(const id of ['t32','t33']){
    a.click('single',id);
    assert(a.slots.main.innerHTML.includes('按勘误稿背诵'));
    assert(!a.slots.main.innerHTML.includes('按老师的原句背诵'));
    a.click('flip');assert(a.slots.main.innerHTML.includes(byId.get(id).a));
  }
});
test('P52、54 按原表作答，复算仅作存疑说明',()=>{
  const a=interfaceTest(course),x=course.quiz.find(x=>x.id==='e33');
  assert.equal(x.options[x.answer],'1.319');
  assert(!x.options.includes('1.310'));
  a.click('single',x.id);
  assert(!a.slots.main.innerHTML.includes('1.310'));
  a.click('pick',x.answer);
  const html=a.slots.main.innerHTML;
  assert(html.includes('答对了')&&html.includes('总反应列为 1.319 V'));
  assert(html.includes('存疑')&&html.includes('class="correction" open'));
  assert(html.includes('+0.490 − (−0.820) = 1.310 V'));
});
test('P74 的挖空、纸算、闪卡统一四舍五入，翻卡并列原答与取舍理由',()=>{
  const a=interfaceTest(course);
  const recalculated=(39.67/(228*0.0575*0.95)).toFixed(2);
  assert.equal(recalculated,'3.19');
  for(const id of ['g219','math10','r619']){
    a.click('single',id);
    assert(!a.slots.main.innerHTML.includes('3.18 m'));
    assert(!a.slots.main.innerHTML.includes(recalculated));
    a.click('flip');
    const html=a.slots.main.innerHTML;
    assert(html.includes(recalculated)&&html.includes('PPT 原答 · 正极 2.41 m，负极 3.18 m'));
    assert(html.includes('class="correction" open')&&html.includes('小数第三位为 5'));
    assert(html.includes('课件未说明取舍方法'));
  }
});
