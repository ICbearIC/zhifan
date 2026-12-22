// Shared by the browser and the offline replay tests. All days follow the learner's calendar.
const Planner=(()=>{
  const S=typeof Schedule!=='undefined'?Schedule:require('./schedule.js');
  const goals={exam:'考前冲刺',memory:'长期记忆',apply:'解题训练'};
  const labels={cloze:'挖空速记',terms:'名词解释',math:'纸笔计算',cards:'记忆闪卡',quiz:'选择练习',judge:'判断辨析'};
  const times={cloze:60,terms:48,math:225,cards:40,quiz:30,judge:24};
  const weights={
    exam:{cloze:70,terms:62,math:74,cards:18,quiz:50,judge:16},
    memory:{cloze:135,terms:108,math:10,cards:115,quiz:24,judge:26},
    apply:{cloze:30,terms:38,math:185,cards:27,quiz:122,judge:97}
  };
  const kind=x=>x.options?(x.options.length===2?'judge':'quiz'):(x.kind||'cards');
  const cost=x=>x.seconds||times[kind(x)];
  const diff=(later,earlier)=>Math.round((Date.parse(later)-Date.parse(earlier))/86400000);
  const validDate=d=>typeof d==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(d)&&Number.isFinite(Date.parse(d))&&new Date(d).toISOString().slice(0,10)===d;
  function config(bank,input={}){
    if(bank.defaults)input={...bank.defaults,...input};
    const date=validDate(input?.date)?input.date:(bank.exam?.date||'');
    const goal=Object.hasOwn(goals,input?.goal)?input.goal:date?'exam':'memory';
    const chapters=Array.isArray(input?.chapters)?[...new Set(input.chapters.filter(n=>Number.isInteger(n)&&n>0&&n<=bank.topics.length))]:[];
    const types=Array.isArray(input?.types)?[...new Set(input.types.filter(k=>Object.hasOwn(labels,k)))]:[];
    return {goal:goal==='exam'&&!date?'memory':goal,date,minutes:Number.isInteger(input?.minutes)&&input.minutes>=5&&input.minutes<=120?input.minutes:15,chapters,types};
  }
  const allowed=(x,p)=>(!p.chapters.length||p.chapters.includes(x.ch))&&(!p.types.length||p.types.includes(kind(x)));
  function stage(bank,profile,date){
    const p=config(bank,profile);
    const left=p.goal==='exam'?diff(p.date,date):null;
    const goal=left!==null&&left<0?'memory':p.goal;
    const stages=goal==='exam'?(bank.exam?.plan||[]):[];
    const shift=stages.length?diff(p.date,bank.exam.date):0;
    const timeline=stages.map(([end,label,task,meta])=>({
      end:new Date(Date.parse(end)+shift*86400000).toISOString().slice(0,10),
      label:shift?'':label,task,meta:meta||{}
    }));
    const phase=timeline.findIndex(r=>r.end>=date);
    const meta=timeline[phase]?.meta||{};
    const endgame=goal==='exam'&&left<=1;
    const fallback=goal==='memory'?'间隔复习与主动回忆':goal==='apply'?'独立解题与错题复练':endgame?'考前查漏补缺':left<=4?'混合自测':'核心考点与到期复习';
    return {goal,left,timeline,phase,meta,endgame,title:meta.title||fallback};
  }
  // Do not award a second day of mastery for correcting a mistake within one session.
  function answer(last,rating,time=Date.now()){
    const r=S.review(last,rating,time);
    const same=last&&S.day(last.time)===S.day(time);
    r.lastMiss=rating<2?time:last?.lastMiss||0;
    r.misses=(last?.misses||0)+(rating<2?1:0);
    r.clean=rating<2?0:same?(last?.clean||0):(last?.clean||0)+1;
    if(rating===2&&r.lastMiss&&S.day(r.lastMiss)===S.day(time)){
      r.stage=0;r.due=S.advance(time,1);
    }
    return r;
  }
  function tie(str){
    let n=17;
    for(const c of str)n=Math.imul(n^c.charCodeAt(0),16777619);
    n=Math.imul(n^(n>>>16),0x45d9f3b);
    return ((n^(n>>>16))>>>0)/4294967296;
  }
  function build(bank,state,now=Date.now(),keep=[]){
    const date=S.day(now),p=config(bank,state.profile);
    const active=stage(bank,p,date);
    const {goal,meta,endgame,left}=active;
    const minutes=state.date===date&&Number.isInteger(state.todayMinutes)?Math.max(5,Math.min(120,state.todayMinutes)):p.minutes;
    const records=state.records||{},today=state.days?.[date]||{};
    const pool=[...bank.cards,...bank.quiz].filter(x=>!x.extra&&allowed(x,p));
    const byId=new Map(pool.map(x=>[x.id,x]));
    const classes=new Set(bank.exam?.classroom||[]);
    const focus=new Map((Array.isArray(meta.focus)?meta.focus:[]).map((id,i)=>[id,i]));
    const first=new Set(bank.first||[]);
    const weakConcepts=new Set(),knownConcepts=new Set();
    const ids=new Set(),concepts=new Set(),items=[];
    let remaining=minutes*60;
    const bucket=x=>classes.has(x.id)?'classroom':kind(x);
    function add(x,why,section){
      ids.add(x.id);
      if(x.concept)concepts.add(x.concept);
      items.push({id:x.id,why,section,sec:cost(x)});
      remaining-=cost(x);
    }
    // A plan edit counts only already-answered tasks. Unrelated free practice never displaces the syllabus.
    for(const item of keep){
      const x=byId.get(item.id);
      if(x&&!ids.has(x.id)&&Object.hasOwn(today,x.id))add(x,item.why,item.section);
    }
    for(const x of pool){
      const r=records[x.id];
      if(!r||!x.concept)continue;
      if(r.rating<2||(r.lastMiss&&r.clean<2))weakConcepts.add(x.concept);
      else if(r.rating===2&&r.due>now)knownConcepts.add(x.concept);
    }
    const due=[],fresh=[],fallback=[];
    const short=minutes<=5;
    const quickStart=short&&!pool.some(x=>records[x.id]&&S.day(records[x.id].time)!==date);
    const tier=x=>x.priority||(x.key?2:1);
    const priority=x=>goal==='exam'?tier(x)*45+(x.key?24:0):tier(x)*8;
    const inPhase=x=>Array.isArray(meta.chapters)&&meta.chapters.includes(x.ch);
    for(const x of pool){
      if(ids.has(x.id)||Object.hasOwn(today,x.id))continue;
      const r=records[x.id],type=kind(x),jitter=tie(date+'|'+x.id);
      const targeted=focus.has(x.id),phase=inPhase(x);
      const high=tier(x)===3||x.key||classes.has(x.id);
      const weak=r&&(r.rating<2||(r.lastMiss&&r.clean<2));
      const near=goal==='exam'&&left<=4;
      if(r){
        const daysAgo=diff(date,S.day(r.time));
        const finalReview=endgame&&high&&(daysAgo>=2||classes.has(x.id));
        if(r.due<=now||finalReview){
          const over=Math.max(0,Math.min(14,diff(date,S.day(r.due))));
          const why=r.rating===0?'上次没记住':r.rating===1?'上次有点模糊':weak?'错后再测':r.due<=now?'到期复习':'考前回看';
          const score=(weak?500:0)+(2-r.rating)*75+Math.min(r.misses||0,6)*12+over*30+priority(x)+(phase?35:0)+(endgame&&classes.has(x.id)?270:0)-r.stage*15+jitter;
          due.push({x,score,why,section:weak?'weak':'due'});
        }
        continue;
      }
      const related=weakConcepts.has(x.concept);
      let score=priority(x)+weights[goal][type]+jitter*12;
      if(first.has(x.id))score+=15;
      if(phase)score+=200;
      if(related)score+=155;
      else if(knownConcepts.has(x.concept))score-=85;
      if(targeted)score=1100-focus.get(x.id);
      if(quickStart&&type==='cloze'&&goal!=='apply')score+=goal==='exam'&&!endgame?1000:60;
      if(short&&goal==='exam'&&classes.has(x.id)&&!quickStart)score+=1200;
      if(near&&high)score+=80;
      if(endgame&&classes.has(x.id))score+=500;
      const why=targeted?(classes.has(x.id)?'课堂原题':'阶段必练'):related?'同考点换问法':endgame?'考前重点':phase?'本阶段新题':x.key?'重点新题':goal==='apply'?'解题训练':'尚未练过';
      const entry={x,why,score,section:bucket(x)};
      // Avoid opening low-priority new material on the eve of an exam.
      if(endgame&&!high&&!related&&!targeted)fallback.push(entry);
      else fresh.push(entry);
    }
    for(const list of [due,fresh,fallback])list.sort((a,b)=>b.score-a.score||a.x.id.localeCompare(b.x.id));
    const waiting=due.length;
    function fill(list,budget,unique=false,maxMath=Infinity){
      let spent=0,math=0;
      for(const {x,why,section} of list){
        if(spent>=budget||remaining<=0)break;
        if(ids.has(x.id)||cost(x)>remaining||spent+cost(x)>budget)continue;
        if(unique&&x.concept&&concepts.has(x.concept)&&!focus.has(x.id))continue;
        if(kind(x)==='math'&&math>=maxMath)continue;
        add(x,why,section);spent+=cost(x);
        if(kind(x)==='math')math++;
      }
    }
    const available=Math.max(0,remaining);
    const untried=goal==='exam'&&fresh.some(e=>classes.has(e.x.id));
    const share=endgame&&!untried?1:goal==='memory'?0.7:0.52;
    // One long overdue problem must still fit when the nominal review share is small.
    const top=due.find(e=>cost(e.x)<=remaining);
    const reserved=Math.max(available*share,top?cost(top.x):0);
    // On a series of very short days a full written exercise would otherwise never fit.
    const longTask=short&&goal==='exam'&&!endgame&&!untried&&!quickStart&&
      !pool.some(x=>kind(x)==='math'&&records[x.id]&&diff(date,S.day(records[x.id].time))<=2)&&
      fresh.find(e=>kind(e.x)==='math'&&focus.has(e.x.id)&&cost(e.x)<=remaining);
    if(longTask){
      if(top?.section==='weak')add(top.x,top.why,top.section);
      if(cost(longTask.x)<=remaining)add(longTask.x,longTask.why,longTask.section);
    }
    fill(due,reserved);
    const limit=goal==='apply'?Math.max(1,Math.floor(minutes/6)):goal==='exam'&&focus.size>5?2:1;
    fill(fresh,remaining,true,limit);
    fill(due,remaining);
    fill(fresh,remaining);
    if(!items.length&&!Object.keys(today).some(id=>byId.has(id)))fill(fallback,remaining,true);
    // Keep screen order identical to exercise order when several types are interleaved.
    const sections=[...new Set(items.map(i=>i.section))];
    items.sort((a,b)=>sections.indexOf(a.section)-sections.indexOf(b.section));
    return {date,minutes,items,waiting,postponed:waiting-due.filter(e=>ids.has(e.x.id)).length,
      minSec:Math.min(Infinity,...[...due,...fresh,...fallback].map(e=>cost(e.x))),poolSize:pool.length};
  }
  return {config,labels,kind,cost,goals,allowed,stage,build,answer,validDate};
})();
if(typeof module!=='undefined')module.exports=Planner;
