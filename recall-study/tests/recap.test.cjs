const test=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const path=require('node:path');
const read=file=>fs.readFileSync(path.join(__dirname,'../src',file),'utf8');

function fixture(additional=[],initial=null,extraQuiz=[]){
  const elements={recapSearch:{value:''},recapResult:{value:'all'},recapRows:{},
    notice:{classList:{add(){},remove(){}}}};
  // Use local noon after a leap day so the month boundary is stable in every time zone.
  const now=+new Date(2024,2,5,12);
  class FixtureDate extends Date{
    constructor(...args){if(args.length)super(...args);else super(now);}
    static now(){return now;}
  }
  const sample=structuredClone(require('../content/example.json'));
  sample.quiz.push(...extraQuiz);
  sample.cards.push({id:'t1',kind:'terms',ch:1,q:'术语 <b>',a:'按老师的原句核对。',sourceType:'PPT 原文',
    pages:[7],ref:'PPT P7',note:'勘误与正文分开'},
    {id:'g1',kind:'cloze',ch:1,q:'数字 {{3}} 单位 {{秒}}',a:'3 秒',ref:'例题',tip:'回忆单位'},
    ...additional);
  const handlers={};
  const context=vm.createContext({
    Date:FixtureDate,setTimeout(){},clearTimeout(){},
    BANK:sample,CLASS_PHOTOS:{7:'YQ=='},document:{getElementById:id=>elements[id]??={},addEventListener(type,fn){handlers[type]=fn;}},
    localStorage:{getItem(key){
      if(initial&&key==='zhifan.v1.'+sample.id)return JSON.stringify({v:1,course:sample.id,...initial});
      return null;
    },setItem(){}},window:{scrollTo(){}}
  });
  const run=src=>vm.runInContext(src,context);
  const scripts=Array.from(read('index.html').matchAll(/<script [^>]*src="([\w-]+\.js)"/g),m=>m[1]);
  for(const file of scripts)if(!['bank.js','photos.js'].includes(file))run(read(file));
  const filter=(id,value,composing=false)=>{
    elements[id].value=value;
    run(`recapInput({target:{id:'${id}'},isComposing:${composing}})`);
    return elements.recapRows.innerHTML;
  };
  const click=(act,val)=>handlers.click({target:{closest:()=>({dataset:{act,val}})}});
  const open=()=>{run("go('recap')");return elements.main.innerHTML;};
  const show=(act,val)=>{click(act,val);return elements.main.innerHTML;};
  return {run,filter,click,elements,open,show};
}

function dateButton(html,date){
  const button=(html.match(/<button\b[^>]*>/g)||[]).find(tag=>
    tag.includes('data-act="recapDayOpen"')&&tag.includes('data-val="'+date+'"'));
  assert.ok(button,'应该显示可回顾的日期 '+date);
  return button;
}

test('回顾先打开当月日历，只为已完成当日计划的日期标绿',()=>{
  const {run,open,show}=fixture();
  run("st.days={'2024-03-01':{test01:0},'2024-03-02':{card01:2,t1:2},'2024-03-03':{t1:2}};st.completedDays={'2024-03-01':{total:1},'2024-03-03':{total:2}}");
  const before=run('JSON.stringify(st)'),html=open();
  assert.doesNotMatch(html,/<article>|class="recapItem"/);
  assert.match(dateButton(html,'2024-03-01'),/\bisComplete\b/);
  assert.doesNotMatch(dateButton(html,'2024-03-02'),/\bisComplete\b/);
  assert.match(dateButton(html,'2024-03-02'),/\bisPracticed\b/);
  assert.doesNotMatch(dateButton(html,'2024-03-03'),/\bisComplete\b/);
  assert.match(dateButton(html,'2024-03-05'),/aria-current="date"/);
  assert.doesNotMatch(dateButton(html,'2024-03-05'),/\bisComplete\b|\bisPracticed\b/);
  const details=show('recapDayOpen','2024-03-01');
  assert.match(details,/答错了<\/span>/);
  assert.doesNotMatch(details,/术语|勘误与正文分开/);
  assert.match(dateButton(show('recapCalendar'),'2024-03-01'),/\bisComplete\b/);
  assert.equal(run('JSON.stringify(st)'),before);
});

test('无记录时按周一排列日期，今天可打开，未来日期和未来月份不可前往',()=>{
  const {open,show}=fixture();
  const html=open();
  // March 1, 2024 was Friday, so four empty cells precede it.
  const pad=html.split('class="calendarGrid">')[1].split('<button')[0];
  assert.equal(pad.match(/<span\b/g).length,4);
  assert.equal(html.match(/data-act="recapDayOpen"/g).length,31);
  assert.doesNotMatch(dateButton(html,'2024-03-05'),/disabled/);
  assert.match(dateButton(html,'2024-03-06'),/disabled/);
  assert.equal(show('recapMonth','1'),html);
  const empty=show('recapDayOpen','2024-03-05');
  assert.doesNotMatch(empty,/<article>/);
  assert.match(empty,/data-act="tab" data-val="practice"/);
  dateButton(show('recapCalendar'),'2024-03-05');
});

test('跨月、跨年后仍能回顾闰日，返回日历保留所查看的月份',()=>{
  const {run,open,show}=fixture();
  run("st.days={'2023-12-31':{test01:0},'2024-01-01':{t1:2},'2024-02-29':{g1:1},'2024-03-01':{card01:2}};st.completedDays={'2024-02-29':{total:1}}");
  dateButton(open(),'2024-03-01');
  const leap=show('recapMonth','-1');
  assert.match(dateButton(leap,'2024-02-29'),/\bisComplete\b/);
  assert.doesNotMatch(leap,/2024-02-(30|31)/);
  const details=show('recapDayOpen','2024-02-29');
  assert.match(details,/数字 ____ 单位 ____/);
  assert.equal(details.match(/<article>/g).length,1);
  dateButton(show('recapCalendar'),'2024-02-29');
  dateButton(show('recapMonth','-1'),'2024-01-01');
  dateButton(show('recapMonth','-1'),'2023-12-31');
  dateButton(show('recapMonth','1'),'2024-01-01');
  dateButton(show('recapMonth','0'),'2024-03-05');
});

test('无关自由练习和未结束的错题重练都不算完成，最后一题评分后留下完成凭据',()=>{
  const {run,click,open}=fixture();
  run("st.today.items=[{id:'test01',section:'quiz'}];st.days[day()]={card01:2};go('today')");
  assert.equal(run('st.completedDays[day()]'),undefined);
  click('launch');click('pick','0');
  assert.equal(run('st.round.queue.length'),2);
  assert.equal(run('st.completedDays[day()]'),undefined);
  click('next');click('pick','2');
  assert.equal(run('st.completedDays[day()].total'),1);
  assert.match(dateButton(open(),'2024-03-05'),/\bisComplete\b/);
  const saved=JSON.parse(run('JSON.stringify(st)'));
  assert.match(dateButton(fixture([],saved).open(),'2024-03-05'),/\bisComplete\b/);
});

test('从我的回顾重练一道题，返回时保留自由练习草稿和每日进度',()=>{
  const {run,click,elements}=fixture();
  run("go('cards');st.days[day()]={test01:0};session().open=true;save()");
  const progress=run('JSON.stringify([st.sets,st.round])');
  click('tab','me');
  assert.match(elements.main.innerHTML,/data-val="recap"/);
  click('go','recap');
  click('recapDayOpen',run('day()'));
  assert.match(elements.main.innerHTML,/答错了/);
  click('single','test01');
  assert.equal(run('view'),'redo');
  click('pick','2');click('next');
  assert.match(elements.main.innerHTML,/重练完成/);
  click('go','recap');
  assert.match(elements.main.innerHTML,/答对了/);
  click('tab','practice');
  assert.equal(run('view'),'cards');
  assert.equal(run('JSON.stringify([st.sets,st.round])'),progress);
});

test('练习回顾只展示已评分题，按日期倒排，保留同一题不同日的最终结果',()=>{
  const {run,filter,open,show}=fixture();
  run("st.days={'2024-03-01':{test01:0,card01:1,missing:0},'2024-03-03':{test01:2}};st.records={test01:{time:+new Date(2024,2,3),rating:2}}");
  const before=run('JSON.stringify(st)');
  open();
  const html=show('recapAll');
  assert.equal(html.match(/<article>/g).length,3);
  assert.ok(html.indexOf('答对了</span>')<html.indexOf('答错了</span>'));
  assert.match(html,/有点模糊<\/span>/);
  assert.doesNotMatch(html,/术语|勘误与正文分开|missing/);
  const right=filter('recapResult','2');
  assert.match(right,/答对了/);assert.doesNotMatch(right,/有点模糊|答错了/);
  assert.match(right,/data-act="single" data-val="test01"/);
  assert.match(right,/<ol type="A">.*<li>2 J<\/li>/);
  assert.match(right,/<strong>2 J<\/strong>/);
  filter('recapResult','all');
  show('recapCalendar');
  const old=show('recapDayOpen','2024-03-01');
  assert.equal(old.match(/<article>/g).length,2);
  assert.match(old,/答错了/);assert.doesNotMatch(old,/答对了/);
  assert.doesNotMatch(filter('recapResult','2'),/<article>/);
  filter('recapResult','all');
  const byText=filter('recapSearch','能量');
  assert.match(byText,/答错了/);
  assert.doesNotMatch(byText,/答对了|有点模糊/);
  assert.equal(run('JSON.stringify(st)'),before);
});

test('旧记录缺失逐日明细时保留原文、勘误与配图，不推测未知日期',()=>{
  const {open,show}=fixture([],{records:{t1:{time:+new Date(2024,2,2),rating:2},g1:{rating:1}}});
  const cal=open();
  assert.doesNotMatch(dateButton(cal,'2024-03-02'),/\bisComplete\b/);
  assert.match(dateButton(cal,'2024-03-02'),/\bisPracticed\b/);
  const html=show('recapAll');
  assert.match(html,/data-entry="2024-03-02\/t1"/);
  assert.match(html,/PPT 原文/);
  assert.match(html,/术语 &lt;b&gt;/);
  assert.match(html,/按老师的原句核对。/);
  assert.match(html,/data-act="photo" data-val="t1:answer:0"/);
  assert.match(html,/勘误与正文分开/);
  assert.match(html,/data-entry="\/g1"/);
  assert.match(html,/数字 ____ 单位 ____/);
  assert.match(html,/数字 <mark>3<\/mark> 单位 <mark>秒<\/mark>/);
});

test('多批回顾保留展开状态，搜索可命中尚未加载的题，输入法合成时不刷新',()=>{
  const extra=Array.from({length:60},(_,n)=>({id:'x'+n,ch:1,q:'练习'+n,a:n===0?'RARE':'答案'}));
  const {run,filter,open,show}=fixture(extra);
  run(`st.days={'2024-02-12':Object.fromEntries(all.filter(x=>x.id.startsWith('x')).map(x=>[x.id,2]))}`);
  open();
  const first=show('recapAll');
  assert.equal(first.match(/<article>/g).length,24);
  assert.doesNotMatch(first,/RARE/);
  assert.match(first,/还有 36 条/);
  run(`let extraHTML='',removed=false;
    const more={insertAdjacentHTML(position,html){extraHTML+=html;},remove(){removed=true;}}`);
  assert.equal(run("recapAction('recapMore',null,more)"),true);
  assert.match(run('more.textContent'),/还有 12 条/);
  run("recapAction('recapMore',null,more)");
  assert.equal(run('removed'),true);
  const tail=run('extraHTML');
  assert.equal(tail.match(/<article>/g).length,36);
  assert.match(tail,/RARE/);
  assert.doesNotMatch(tail,/class="recapDate"/);
  show('recapCalendar');show('recapAll');
  assert.equal(filter('recapSearch','ra',true),undefined);
  const result=filter('recapSearch','rare');
  assert.equal(result.match(/<article>/g).length,1);
  assert.match(result,/data-val="x0"/);
  assert.doesNotMatch(result,/recapMore/);
  assert.equal(run("recapAction('single','x0',null)"),false);
});

const replayDay='2024-03-02';
function replayFixture(){
  const app=fixture([],null,[{id:'j1',ch:1,q:'判断题',options:['正确','错误'],answer:1,why:'解析'}]);
  // The most recent results differ from the selected day's. Missing bank IDs
  // and questions that were only answered on another day must never be queued.
  app.run(`st.days={
    '2024-03-02':{test01:0,j1:0,g1:0,t1:1,missing:0},
    '2024-03-03':{test01:2,j1:2,t1:2,card01:0}
  }`);
  app.open();
  app.show('recapDayOpen',replayDay);
  return app;
}

function checkReplay(app,ids){
  assert.equal(app.run('view'),'redo');
  assert.deepEqual([...app.run('redoSet.queue')].sort(),[...ids].sort());
  assert.deepEqual([...app.run('redoSet.ids')].sort(),[...ids].sort());
}

function containsAction(html,action,val){
  return (html.match(/<[^>]*\bdata-act="[^"]+"[^>]*>/g)||[]).some(tag=>
    tag.includes('data-act="'+action+'"')&&tag.includes('data-val="'+val+'"'));
}

test('当天一键重练覆盖全部分页和已答对题，不受其他日期、每组题数和旧题号影响',()=>{
  const extra=Array.from({length:42},(_,i)=>({id:'d'+i,ch:1,q:'练习 '+i,a:'答案 '+i}));
  const app=fixture(extra);
  app.run(`st.days={'2024-03-02':{...Object.fromEntries(all.filter(x=>x.id.startsWith('d')).map(x=>[x.id,2])),missing:1,test01:0},
    '2024-03-03':{test01:2,card01:0}}`);
  app.open();
  const details=app.show('recapDayOpen',replayDay);
  assert(containsAction(details,'redoDay','all'));
  assert.match(details,/data-act="recapMore"/);
  const before=app.run('JSON.stringify([st.days,st.records,st.completedDays])');
  app.click('redoDay','all');
  checkReplay(app,['test01',...extra.map(x=>x.id)]);
  assert.equal(app.run('JSON.stringify([st.days,st.records,st.completedDays])'),before);
});

test('只练弱项一键合练三类，手选时替换成所选范围，取消勾选恢复合练',()=>{
  const app=replayFixture();
  assert(containsAction(app.elements.main.innerHTML,'redoDay','weak'));
  app.click('redoFilter','wrong');
  assert(containsAction(app.elements.dayReplay.innerHTML,'redoDay','selection'));
  app.click('redoFilter','wrong');
  assert(containsAction(app.elements.dayReplay.innerHTML,'redoDay','weak'));
  app.click('redoDay','weak');
  checkReplay(app,['test01','j1','g1','t1']);
  const today=fixture();
  today.run('st.days[day()]={test01:2,g1:2,card01:1}');
  today.open();today.click('recapDayOpen',today.run('day()'));
  today.click('redoDay','weak');
  checkReplay(today,['card01']);
});

test('只重练答错、没记住或模糊的题，支持多选和取消，两个选项的判断题归入答错',()=>{
  const details=replayFixture().elements.main.innerHTML;
  for(const type of ['wrong','forgot','fuzzy'])assert(containsAction(details,'redoFilter',type),type);
  const cases=[
    [['wrong'],['j1','test01']],
    [['forgot'],['g1']],
    [['fuzzy'],['t1']],
    [['wrong','forgot'],['j1','test01','g1']],
    [['wrong','fuzzy','forgot'],['j1','test01','g1','t1']],
    [['wrong','fuzzy','wrong'],['t1']]
  ];
  for(const [toggles,expected] of cases){
    const app=replayFixture();
    for(const type of toggles)app.click('redoFilter',type);
    app.click('redoDay','selection');
    checkReplay(app,expected);
  }
});

test('未选条件、取消全部、无练习记录或无匹配题都不会启动空重练',()=>{
  const app=replayFixture();
  const before=app.run('JSON.stringify(st)');
  app.click('redoDay','selection');
  assert.equal(app.run('view'),'recap');
  app.click('redoFilter','wrong');app.click('redoFilter','wrong');
  app.click('redoDay','selection');
  assert.equal(app.run('view'),'recap');
  app.click('recapCalendar');app.click('recapDayOpen','2024-03-01');
  app.click('redoDay','all');
  assert.equal(app.run('view'),'recap');
  app.click('recapCalendar');app.click('recapDayOpen','2024-03-03');
  app.click('redoFilter','fuzzy');app.click('redoDay','selection');
  assert.equal(app.run('view'),'recap');
  assert.equal(app.run('JSON.stringify(st)'),before);
});

test('重练今天的薄弱题时本轮名单保持不变，返回详情再按最新评级筛选',()=>{
  const app=fixture(),{run,click,elements}=app;
  run('st.days[day()]={test01:0,g1:1,t1:2,card01:0}');
  app.open();click('recapDayOpen',run('day()'));
  click('redoFilter','wrong');click('redoFilter','fuzzy');
  click('redoDay','selection');
  checkReplay(app,['test01','g1']);
  for(let i=0;i<2;i++){
    if(run('isQuiz()')){click('pick','2');click('next');}
    else{click('flip');click('rate','2');}
  }
  assert.match(elements.main.innerHTML,/重练完成/);
  click('go','recap');
  assert.equal(run('recapPage.date'),run('day()'));
  assert.equal(run('Object.keys(st.days[day()]).length'),4);
  click('redoDay','selection');
  assert.equal(run('view'),'recap');
  click('redoFilter','forgot');click('redoDay','selection');
  checkReplay(app,['card01']);
});

test('按日重练混合题时仅实际作答计入今天，原日期、每日队列、自由练习草稿和返回位置保留',()=>{
  const app=replayFixture(),{run,click,elements}=app;
  click('go','today');click('launch');click('go','cards');click('blank','1');
  const decks=run('JSON.stringify([st.round,st.sets])');
  const old=run('JSON.stringify(st.days["2024-03-02"])');
  app.open();click('recapDayOpen',replayDay);
  click('redoDay','all');
  checkReplay(app,['test01','j1','g1','t1']);
  assert.equal(run('Object.keys(st.days[day()]||{}).length'),0);
  const first=run('current().id');
  click('forward');
  assert.notEqual(run('current().id'),first);
  assert.equal(run('Object.keys(st.days[day()]||{}).length'),0);
  for(let i=0;i<4;i++){
    const id=run('current().id');
    if(run('isQuiz()')){
      click('pick',String(run('current().answer')));click('next');
    }else{
      click('flip');click('rate','2');
    }
    assert.equal(run('st.days[day()]["'+id+'"]'),2);
    assert.equal(run('Object.keys(st.days[day()]).length'),i+1);
  }
  assert.equal(run('current()'),undefined);
  assert.match(elements.main.innerHTML,/重练完成/);
  click('go','recap');
  assert.equal(run('recapPage.date'),replayDay);
  assert.equal(run('JSON.stringify(st.days["2024-03-02"])'),old);
  assert.equal(run('JSON.stringify([st.round,st.sets])'),decks);
  click('tab','practice');
  assert.equal(run('view'),'cards');
  assert.match(elements.main.innerHTML,/<mark>3<\/mark>/);
});
