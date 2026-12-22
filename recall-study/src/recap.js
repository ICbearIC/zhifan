'use strict';
// A day stores the final rating for each question. Reading this view never calls
// the scheduler or marks a question as answered.
const recapLimit=24;
let recapPage=null,recapReturn=null;
function rememberRecap(){
  const {date,rating,query,shown}=recapPage;
  const open=Array.from($('main').querySelectorAll?.('.recapItem[open]')||[],el=>el.dataset.entry);
  recapReturn={month:recapPage.month,date,rating,query:$('recapSearch')?.value??query,shown,open:new Set(open),scroll:window.scrollY||0,types:[...(recapPage.replay?.types||[])]};
}

function recapHistory(){
  const dates=new Map(),seen=new Set();
  function add(date,id,rating,time=0){
    const x=lookup.get(id);
    if(!x||![0,1,2].includes(rating))return;
    if(!dates.has(date))dates.set(date,[]);
    dates.get(date).push({date,x,rating,time});
    seen.add(id);
  }
  for(const [date,results] of Object.entries(st.days||{})){
    if(!/^\d{4}-\d\d-\d\d$/.test(date)||!results)continue;
    for(const [id,rating] of Object.entries(results).reverse()){
      const when=st.records?.[id]?.time;
      add(date,id,rating,Number.isFinite(when)&&day(when)===date?when:0);
    }
  }
  // Earlier backups may have a latest review but no daily log. Preserve that
  // result without inventing dates, or duplicating an item after a timezone change.
  for(const [id,r] of Object.entries(st.records||{})){
    if(seen.has(id)||!r)continue;
    const when=Number.isFinite(r.time)&&Number.isFinite(+new Date(r.time))?r.time:null;
    add(when===null?'':day(when),id,r.rating,when??0);
  }
  const rows=[];
  for(const date of [...dates.keys()].sort().reverse()){
    rows.push(...dates.get(date).sort((a,b)=>b.time-a.time));
  }
  return rows;
}
function recapDate(date){
  if(!date)return '日期未记录';
  const label=Number(date.slice(5,7))+'月'+Number(date.slice(8))+'日';
  return date===day()?'今天 · '+label:date.slice(0,4)+'年'+label;
}
function recapRow({date,x,rating}){
  const label=x.options&&rating!==1?(rating===2?'答对了':'答错了'):names[rating];
  const cloze=x.kind==='cloze';
  const options=x.options?`<ol type="A">${x.options.map(o=>`<li>${esc(o)}</li>`).join('')}</ol>`:'';
  const answer=cloze?clozeText(x,true):esc(x.options?x.options[x.answer]:x.a);
  const note=x.why||extraTip(x)||'';
  const meta=[typeName(x),topics[x.ch-1]].filter(Boolean).join(' · ');
  const origin=[x.sourceType,x.context].filter(Boolean).join(' · ');
  const entry=date+'/'+x.id;
  return `<article><details class="recapItem" data-entry="${esc(entry)}" ${recapReturn?.open.has(entry)?'open':''}><summary>
    <span class="recapMeta"><span class="recapRating ${styles[rating]}">${label}</span>
      <span>${esc(meta)}</span>${icon('chevron',16)}</span>
    ${questionStem(x)}<span class="recapQuestion">${cloze?clozeText(x):esc(x.q)}</span></summary>
    <div class="detail">${origin?`<small>${esc(origin)}</small>`:''}${imageButtons(x,'question')}${options}
      <strong>${answer}</strong>${note?`<p>${esc(note)}</p>`:''}${sourceInfo(x)}
      <div class="actions"><button class="secondary" data-act="single" data-val="${esc(x.id)}">再练这道题</button></div>
    </div></details></article>`;
}
function recapBatch(limit=recapLimit){
  const {matches,shown,counts}=recapPage;
  const end=Math.min(matches.length,shown+limit);
  let html='';
  for(let i=shown;i<end;i++){
    const row=matches[i];
    if(recapPage.date==='all'&&row.date!==matches[i-1]?.date){
      html+=`<h2 class="recapDate">${recapDate(row.date)}<small>${counts.get(row.date)} 题</small></h2>`;
    }
    html+=recapRow(row);
  }
  recapPage.shown=end;
  return html;
}
function recapResults(date='all',rating='all',query=''){
  const counts=new Map();
  const matches=recapPage.rows.filter(row=>{
    if(date!=='all'&&date!==row.date||rating!=='all'&&Number(rating)!==row.rating)return false;
    if(query&&!searchText(row.x).includes(query))return false;
    counts.set(row.date,(counts.get(row.date)||0)+1);
    return true;
  });
  Object.assign(recapPage,{date,rating,query,matches,counts,shown:0});
  if(!matches.length)return '<p class="recapNone" role="status">没有符合条件的练习记录</p>';
  const batch=recapBatch(Math.max(recapLimit,recapReturn?.shown||0)),left=matches.length-recapPage.shown;
  return batch+(left?`<button class="secondary full" data-act="recapMore">加载更多 · 还有 ${left} 条</button>`:'');
}
function recap(){
  const rows=recapHistory(),countsByDay=new Map();
  for(const {date} of rows)countsByDay.set(date,(countsByDay.get(date)||0)+1);
  recapPage={rows,countsByDay,month:recapReturn?.month||day().slice(0,7)};
  if(recapReturn)return recapDetail(recapReturn.date,recapReturn.rating,recapReturn.query);
  return recapCalendar();
}
function planComplete(date){
  const total=st.completedDays?.[date]?.total;
  return Number.isSafeInteger(total)&&total>0&&recapPage.countsByDay.get(date)>=total;
}
function recapCalendar(){
  const {month,countsByDay}=recapPage;
  Object.assign(recapPage,{date:null,shown:0,matches:[],replay:null});
  const today=day(),thisMonth=today.slice(0,7),[year,m]=month.split('-').map(Number);
  const first=(new Date(year,m-1,1).getDay()+6)%7;
  const days=new Date(year,m,0).getDate();
  let finished=0,active=0,attempts=0,cells='<span aria-hidden="true"></span>'.repeat(first);
  for(let n=1;n<=days;n++){
    const date=month+'-'+String(n).padStart(2,'0');
    const count=countsByDay.get(date)||0,complete=planComplete(date),now=date===today;
    const state=complete?'isComplete':count?'isPracticed':'';
    if(complete)finished++;
    if(count)active++;
    attempts+=count;
    const description=complete?'计划已完成，练习 '+count+' 题':count?'练习 '+count+' 题':'无练习记录';
    cells+=`<button class="calendarDay ${state}" data-act="recapDayOpen" data-val="${date}"
      aria-label="${year}年${m}月${n}日，${now?'今天，':''}${description}" ${now?'aria-current="date"':''} ${date>today?'disabled':''}>
      <span>${n}${complete?icon('check',12):''}</span></button>`;
  }
  return `<button class="backPersonal" data-act="go" data-val="me">${icon('back',18)}我</button>
    <section class="paper page recap monthPage">
      <div class="row"><h1>练习回顾</h1><button class="allPractice" data-act="recapAll">全部练习${icon('right',16)}</button></div>
      <div class="monthSheet"><div class="monthHeading">
        <button data-act="recapMonth" data-val="-1" aria-label="上个月" ${year<=1000&&m===1?'disabled':''}>${icon('back',20)}</button>
        <h2 aria-live="polite">${year} 年 ${m} 月</h2>
        <button data-act="recapMonth" data-val="1" aria-label="下个月" ${month>=thisMonth?'disabled':''}>${icon('right',20)}</button>
      </div>
      <div class="weekHead">${[...'一二三四五六日'].map(n=>`<span>${n}</span>`).join('')}</div>
      <div class="calendarGrid">${cells}</div>
      <div class="monthLegend">
        <span><i>${icon('check',11)}</i>计划完成</span><span><i></i>有练习</span>
        ${month===thisMonth?'<span><i></i>今天</span>':'<button data-act="recapMonth" data-val="0">回到本月</button>'}
      </div>
      <div class="monthStats">
        <div><b>${finished}</b><small>完成天数</small></div>
        <div><b>${active}</b><small>练习天数</small></div>
        <div><b>${attempts}</b><small>练习题次</small></div>
      </div></div>
      <p class="monthHint">点日期查看当天练习。同一道题每天只计一次。</p>
    </section>`;
}
const replayKinds=[['wrong','答错'],['forgot','没记住'],['fuzzy','有点模糊']];
function prepareReplay(date){
  if(date==='all')return null;
  const counts={wrong:0,forgot:0,fuzzy:0},items=[];
  for(const row of recapPage.rows){
    if(row.date!==date)continue;
    const {x,rating}=row;
    const type=rating===1?'fuzzy':rating===0?(x.options?'wrong':'forgot'):null;
    if(type)counts[type]++;
    items.push({id:x.id,type});
  }
  if(!items.length)return null;
  return {items,counts,types:new Set((recapReturn?.types||[]).filter(t=>counts[t]))};
}
function replayPicker(){
  const {items,counts,types}=recapPage.replay;
  const n=items.filter(item=>types.has(item.type)).length;
  const weak=counts.wrong+counts.forgot+counts.fuzzy;
  return `<div class="replayActions">
      <button class="primary" data-act="redoDay" data-val="all">${icon('play',16,true)}重练全部 · ${items.length} 题</button>
      ${weak?`<button class="secondary" data-act="redoDay" data-val="${n?'selection':'weak'}">${n?'重练所选':'只练弱项'} · ${n||weak} 题</button>`:''}
    </div>
    ${weak?`<div class="replayKinds" role="group" aria-label="选择重练范围，可多选">
      ${replayKinds.map(([id,label])=>`<button data-act="redoFilter" data-val="${id}" aria-pressed="${types.has(id)}" ${counts[id]?'':'disabled'}>
        <i>${icon('check',13)}</i>${label}<b>${counts[id]}</b></button>`).join('')}
    </div>`:''}`;
}
function replayAction(act,val){
  const replay=recapPage.replay;
  if(!replay||!recapPage.date||recapPage.date==='all')return true;
  if(act==='redoFilter'){
    const {types,counts}=replay;
    if(!Object.hasOwn(counts,val)||!counts[val])return true;
    if(types.has(val))types.delete(val);else types.add(val);
    const panel=$('dayReplay');
    panel.innerHTML=replayPicker();
    panel.querySelector?.('[data-act="redoFilter"][data-val="'+val+'"]')?.focus({preventScroll:true});
  }else if(['all','weak','selection'].includes(val)){
    const selected=replay.items.filter(item=>val==='all'||(val==='weak'?!!item.type:replay.types.has(item.type)));
    const label=shortDate(recapPage.date)+' · '+({all:'全部重练',weak:'弱项重练',selection:'所选重练'})[val];
    startReplay(selected.map(item=>item.id),label);
  }
  return true;
}
function recapDetail(date,rating='all',query=''){
  const allDates=date==='all';
  const total=allDates?recapPage.rows.length:recapPage.countsByDay.get(date)||0;
  const title=allDates?'全部练习':recapDate(date);
  recapPage.date=date;
  recapPage.replay=prepareReplay(date);
  const complete=!allDates&&planComplete(date);
  const remaining=date===day()&&!complete?dayInfo().left:0;
  const note=complete?`<span class="calendarSuccess">${icon('check',15)}计划已完成</span>`:
      remaining?`<span>今日计划还剩 ${remaining} 次练习</span>`:'';
  const filter=`<div class="search recapFilters">
    <label>${icon('search')}<input id="recapSearch" type="search" value="${esc(query)}" aria-label="搜索练过的题" placeholder="搜索题目、答案或考点"></label>
    <select id="recapResult" aria-label="练习结果">
      ${[['all','全部结果'],['0','答错或没记住'],['1','有点模糊'],['2','答对或记住了']].map(([value,label])=>`<option value="${value}" ${rating===value?'selected':''}>${label}</option>`).join('')}
    </select></div>`;
  return `<button class="backPersonal" data-act="recapCalendar">${icon('back',18)}回到日历</button>
    <section class="paper page recap dayPage"><h1>${title}</h1>
      <div class="recapSub"><span>${allDates?'共 '+total+' 条记录':'已练 '+total+' 题'}</span>${note}</div>
      ${recapPage.replay?`<section id="dayReplay" aria-label="当天重练">${replayPicker()}</section>`:''}
      ${total?filter+`<div id="recapRows">${recapResults(date,rating,query.trim().toLowerCase())}</div>`:
        `<div class="empty">${icon('book',32)}<h3>${allDates?'还没有练习记录':'这一天没有练习记录'}</h3>
          ${date===day()||allDates?'<button class="primary" data-act="tab" data-val="practice">去练习</button>':'<button class="secondary" data-act="recapCalendar">选择其他日期</button>'}</div>`}
    </section>`;
}
function recapInput(e){
  if(view!=='recap'||!recapPage?.date||e.isComposing||!['recapSearch','recapResult'].includes(e.target.id))return;
  const rating=$('recapResult').value,query=$('recapSearch').value.trim().toLowerCase();
  if(rating===recapPage.rating&&query===recapPage.query)return;
  $('recapRows').innerHTML=recapResults(recapPage.date,rating,query);
}
function recapAction(act,val,btn){
  if(view!=='recap'||!recapPage)return false;
  if(act==='redoFilter'||act==='redoDay')return replayAction(act,val);
  if(!act.startsWith('recap'))return false;
  if(act==='recapMore'){
    btn.insertAdjacentHTML('beforebegin',recapBatch());
    const left=recapPage.matches.length-recapPage.shown;
    if(left)btn.textContent='加载更多 · 还有 '+left+' 条';
    else btn.remove();
    return true;
  }
  const root=$('main');
  if(act==='recapMonth'){
    const [y,m]=recapPage.month.split('-').map(Number);
    const delta=Number(val),now=day().slice(0,7);
    const target=delta?day(new Date(y,m-1+delta,1)).slice(0,7):now;
    if(![-1,0,1].includes(delta)||target>now||target<'1000-01')return true;
    recapPage.month=target;
    root.innerHTML=recapCalendar();
    StudyMotion.arrive(root.querySelector?.('.calendarGrid'),delta*10,0,145);
    root.querySelector?.('[data-act="recapMonth"][data-val="'+val+'"]:enabled')?.focus({preventScroll:true});
    return true;
  }
  if(act==='recapCalendar')root.innerHTML=recapCalendar();
  else if(act==='recapAll')root.innerHTML=recapDetail('all');
  else if(act==='recapDayOpen'&&val?.startsWith(recapPage.month+'-')&&val<=day())root.innerHTML=recapDetail(val);
  else return false;
  window.scrollTo(0,0);
  StudyMotion.arrive(root.querySelector?.('.monthHeading,.dayPage h1'),0,5,155);
  window.StudyPanels?.illuminate(root.querySelector?.('.monthSheet'));
  return true;
}
