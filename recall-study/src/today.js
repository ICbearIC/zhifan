'use strict';
// The daily run and the free-practice decks share answers, never the current screen.
const stageInfo=(date=day())=>Planner.stage(course,st.profile,date);
const doneToday=id=>Object.hasOwn(st.days[day()]||{},id);
const totalSeconds=items=>items.reduce((n,x)=>n+x.sec,0);
const duration=sec=>sec<60?sec+' 秒':(Math.round(sec/6)/10)+' 分钟';
const shortDate=date=>date.slice(5).replace('-','/');
const practiceTypes=()=>Object.keys(Planner.labels).filter(type=>all.some(x=>Planner.kind(x)===type));
const sectionNames={...Planner.labels,weak:'薄弱题复测',due:'到期复习',classroom:'课堂选择'};
function focusLine(info){
  const {chapters,types}=st.profile;
  if(!chapters.length&&!types.length)return info.title;
  const brief=list=>list.length>2?list.slice(0,2).join('、')+'等':list.join('、');
  return [brief(chapters.map(i=>topics[i-1]))||'全部章节',brief(types.map(t=>Planner.labels[t]))||'全部题型'].join(' · ');
}
// Keep the evidence while this day's actual plan and repeat queue still exist.
// A count of unrelated free-practice answers cannot establish completion.
function recordCompletion(){
  const plan=st.today,r=st.round;
  if(!plan?.items?.length||plan.date!==st.date||st.completedDays?.[plan.date])return;
  if(r&&r.index+(r.pick!=null?1:0)<r.queue.length)return;
  const answers=st.days[plan.date];
  if(!answers||!plan.items.every(({id})=>lookup.has(id)&&Object.hasOwn(answers,id)))return;
  (st.completedDays??={})[plan.date]={total:plan.items.length};
}
function prepareDay(){
  if(st.today?.date!==day()||st.today.items.some(i=>!lookup.has(i.id))||st.round?.queue.some(id=>!lookup.has(id))){
    st.today=Planner.build(course,st);
    st.round=null;
  }
}
function replan(){
  st.today=Planner.build(course,st,Date.now(),st.today?.items||[]);
  st.round=null;
  if(st.today.items.length)delete st.completedDays[st.today.date];
  if($('dialog').open)$('dialog').close();
  go('today');
}
function syncFreeAnswer(id,n){
  const r=st.round;
  if(!r||!r.ids.includes(id))return;
  // A card completed in the library can be counted without forcing it a second time.
  const tail=r.queue.slice(r.index);
  if(!tail.includes(id))return;
  forgetDraft(r,id);
  if(tail[0]===id)Object.assign(r,{open:false,pick:null,hint:false,order:null,revealed:[]});
  r.queue=[...r.queue.slice(0,r.index),...tail.filter(v=>v!==id)];
  r.marked[id]=n;
  if(n!==2&&!r.repeated.includes(id)){r.repeated.push(id);r.queue.splice(r.index+2,0,id);}
}
function launch(section=''){
  if(!st.round){
    const ids=st.today.items.map(i=>i.id).filter(id=>!doneToday(id));
    st.round={...group(ids.map(id=>lookup.get(id)),{},ids.length,ids),special:'今日计划'};
  }
  const r=st.round;
  if(section&&r.pick===null){
    const select=new Set(st.today.items.filter(i=>i.section===section).map(i=>i.id));
    const rest=r.queue.slice(r.index);
    const ordered=[...rest.filter(id=>select.has(id)),...rest.filter(id=>!select.has(id))];
    if(rest[0]!==ordered[0])Object.assign(r,{order:null,hint:false,open:false,revealed:[]});
    r.queue=[...r.queue.slice(0,r.index),...ordered];
  }
  go('run');
}
function dayHeading(){
  const now=new Date();
  return `<header class="dayHeading">
    <div class="row"><time datetime="${day()}">${now.getMonth()+1}月${now.getDate()}日 星期${'日一二三四五六'[now.getDay()]}</time>
      <button class="freeEntry" data-act="go" data-val="cards">自由练习${icon('right',16)}</button></div>
    <h1>${esc(course.title)}</h1><p>${examHeading()}</p>
  </header>`;
}
function progressDial(done,total){
  const progress=100*done/total;
  return `<div class="progressDial${total>99?' long':''}" role="progressbar" aria-label="今日计划进度" aria-valuenow="${done}" aria-valuemin="0" aria-valuemax="${total}">
    <svg viewBox="0 0 80 80" aria-hidden="true"><circle cx="40" cy="40" r="36"/>
      ${done?`<circle cx="40" cy="40" r="36" pathLength="100" stroke-dasharray="${progress} 100" transform="rotate(-90 40 40)"/>`:''}
    </svg><span><b>${done}</b><small>/${total}</small></span>
  </div>`;
}
function personal(){
  const row=(name,label,action,detail='',val='')=>`<button data-act="${action}"${val?' data-val="'+val+'"':''}>
    ${icon(name,21)}<b>${label}</b><span>${esc(detail)}</span>${icon('right',17)}</button>`;
  const items=Object.keys(st.days[day()]||{}).length;
  const exam=stageInfo().goal==='exam';
  return `<section class="personal"><div class="profileHeading">
    <div><h1>我</h1><p>${esc(course.title)}</p></div>
    <span>连续 ${streak(st.days)} 天</span></div>
    <div class="menuGroup paper">
      ${row('switch','我的题库','courses','切换 · AI 导入')}
      ${row('library','考点卡库','go',all.length+' 题','library')}
      ${row('saved','我的收藏','go',st.saved.length+' 题','saved')}
      ${row('history','练习回顾','go','今天已练 '+items+' 题','recap')}
      ${row('stats','学习记录','go','掌握情况','stats')}
    </div>
    <div class="menuGroup paper">
      ${row('today','学习计划','schedule','今天 '+st.today.minutes+' 分钟')}
      ${row('daily',exam?'考前安排':'复习安排','plan',exam?examHeading():Planner.goals[stageInfo().goal])}
      ${row('time','明日预告','forecast')}
      ${row('appearance','外观','go',Appearance.name,'appearance')}
      ${row('gear','练习偏好与备份','prefs')}
    </div>
  </section>`;
}
function schedulePanel(){
  modal('学习计划',`${planControls()}${dailyProgress()}`,'wide schedulePanel');
}
function dayInfo(){
  const items=st.today.items,missing=items.filter(x=>!doneToday(x.id)),r=st.round;
  const pending=r?r.queue.slice(r.index+(r.pick!==null?1:0)):missing.map(x=>x.id);
  const repeats=pending.filter(doneToday).length;
  return {items,missing,done:items.length-missing.length,repeats,left:pending.length,seconds:pending.reduce((s,id)=>s+Planner.cost(lookup.get(id)),0)};
}
function taskRows(items,interactive=true){
  return [...new Set(items.map(x=>x.section))].map(k=>{
    const rows=items.filter(x=>x.section===k);
    const completed=id=>interactive&&doneToday(id);
    const n=rows.filter(r=>completed(r.id)).length;
    const concepts=[...new Set(rows.map(r=>{const x=lookup.get(r.id);return x.concept||topics[x.ch-1];}))];
    const preview=concepts.slice(0,3).join('、')+(concepts.length>3?'等':'');
    const finished=n===rows.length;
    const estimate=finished?'已完成':'约 '+duration(totalSeconds(rows.filter(r=>!completed(r.id))));
    return `<details class="task"><summary>
      <i class="taskIcon ${finished?'complete':n?'partial':''}" aria-hidden="true">${finished?icon('check',17):n?`<svg viewBox="0 0 20 20"><circle cx="10" cy="10" r="9" pathLength="100" stroke-dasharray="${100*n/rows.length} 100"/></svg>`:''}</i>
      <span class="taskText"><b>${sectionNames[k]}</b><small>${esc(preview)}</small></span>
      <span class="taskMeta"><b>${finished?'已完成':(n?n+' / ':'')+rows.length+' 题'}</b></span>${icon('right',16)}</summary>
      <div class="taskQuestions"><small>共 ${rows.length} 题 · ${estimate}</small>${rows.map(i=>{
        const x=lookup.get(i.id);
        return `<div><small>${completed(i.id)?names[st.days[day()][i.id]]:esc(i.why)} · ${typeName(x)}${x.context?' · '+esc(x.context):''}${x.ref?' · '+esc(x.ref):''}</small>${questionStem(x)}<p>${x.kind==='cloze'?clozeText(x):esc(x.q)}</p></div>`;
      }).join('')}${interactive&&!finished&&st.round?.pick==null?`<button data-act="launch" data-val="${k}" class="secondary">从这组开始</button>`:''}</div></details>`;
  }).join('');
}
function dailyProgress(){
  const {items,done,repeats}=dayInfo();
  const ratings=items.filter(x=>doneToday(x.id)).map(x=>st.days[day()][x.id]);
  const n=items.length;
  return `<section class="paper side daily"><div class="row"><h2>计划进度</h2><span class="dateLabel">${shortDate(day())} · 周${'日一二三四五六'[new Date().getDay()]}</span></div>
    <div class="summary"><div class="ring" style="--amount:${n?100*done/n:0}%"><div><strong>${done}<small> / ${n}</small></strong><span>已练题数</span></div></div>
      <ul>${[2,1,0].map(i=>`<li><i class="${styles[i]}"></i>${names[i]}<b>${counts(ratings,i)}</b></li>`).join('')}</ul>
    </div>${repeats?`<p class="note">另有 ${repeats} 次重练，不重复计数。</p>`:''}</section>`;
}
function nextPlan(){
  return Planner.build(course,st,advance(Date.now(),1));
}
function nextLine(){
  const t=nextPlan(),due=t.items.filter(x=>['weak','due'].includes(x.section)).length;
  if(!t.items.length)return '暂无安排，会根据今天的作答更新';
  if(!due)return `暂排 ${t.items.length} 道新题，作答后更新`;
  return `预计复习 ${due} 题`+(due===t.items.length?'':`，另练 ${t.items.length-due} 道新题`);
}
function planControls(){
  const info=stageInfo();
  const cur=st.today.minutes;
  const slots=[...new Set([5,15,30,cur,st.profile.minutes])].sort((a,b)=>a-b);
  const custom=st.profile.types.length||st.profile.chapters.length;
  return `<section class="configSide">
    <div class="row"><h3>计划设置</h3><button data-act="profile" class="small-link">调整计划 ${icon('settings',17)}</button></div>
    <div class="row profileLine"><span>学习目标</span><strong>${Planner.goals[info.goal]}</strong></div>
    <div class="row profileLine"><span>今日可用时间</span><small>${cur!==st.profile.minutes?`明天恢复 ${st.profile.minutes} 分钟`:'分钟'}</small></div>
    <div class="sizes timeOptions">${slots.map(n=>`<button data-act="minutes" data-val="${n}" aria-label="今天 ${n} 分钟" aria-pressed="${cur===n}">${n}</button>`).join('')}</div>
    ${custom?'<button data-act="profile" class="small-link limited">已限定练习范围</button>':''}
  </section>`;
}
function dashboard(){
  const {items,left,done,seconds,repeats}=dayInfo();
  const info=stageInfo(),p=st.today;
  const hasTasks=items.length>0;
  const timeLeft=seconds<60?duration(seconds):Math.round(seconds/60)+' 分钟';
  const summary=`${left} ${repeats?'次练习':'题'} · 约 ${timeLeft}${repeats?'，含重练':''}`;
  const empty=!p.poolSize?'所选章节和题型没有交集，请调整练习范围。':p.minSec>p.minutes*60&&Number.isFinite(p.minSec)?'这组题需要更多时间，可调高今天的分钟数。':'今天没有需要安排的题。想再练一组，可进入自由练习。';
  return dayHeading()+`<div class="overview">
    <section class="paper focusToday">
      <div class="row"><div>
        <h2>${left?'今日练习':hasTasks?'今日练习完成':'今日计划'}</h2>
        <p>${left?'还剩 '+summary:hasTasks?'已练 '+done+' 题，明天会按掌握情况重排。':esc(focusLine(info))}</p>
      </div>${hasTasks?progressDial(done,items.length):''}</div>
      ${left?`<button data-act="launch" class="primary begin">${icon('play',16,true)}${done||st.round?'继续练习':'开始练习'}</button>`:''}
    </section>
    <section class="paper taskPanel">
    ${left&&(st.profile.types.length||st.profile.chapters.length)?`<p class="focusRange">${esc(focusLine(info))}</p>`:''}
    ${hasTasks?taskRows(items):`<div class="empty"><p>${empty}</p><button class="secondary" data-act="profile">调整计划</button></div>`}
    ${p.postponed?`<p class="deferred">另有 ${p.postponed} 道到期题暂缓，后续按时间安排。</p>`:''}
    </section></div>`;
}
function dailyExercise(){
  const x=current(),s=session(),item=x&&st.today.items.find(i=>i.id===x.id);
  const repeat=x&&Object.hasOwn(s.marked,x.id)&&s.pick===null;
  const label=x?`${typeName(x)} · ${repeat?'再记一次':esc(item?.why||'今日计划')}`:'今日小结';
  const uncertain=st.today.items.filter(i=>st.records[i.id]?.rating<2).length;
  const mistakes=st.today.items.filter(i=>st.records[i.id]?.lastMiss&&day(st.records[i.id].lastMiss)===day()).length;
  return `<div class="exercise runPage"><section class="paper work"><div class="row runBar"><button class="small-link" data-act="go" data-val="today">${icon('back',18)}返回练习</button><b>${label}</b></div>
   ${x?`<div class="cardBody"><div class="row">${tags(x)}${bookmark(x)}</div>${isQuiz()?choices(x,s):front(x,s)}
     ${turnTrack(s)}</div>`:
   `<div class="empty done"><div class="bigIcon">${icon('check',36)}</div><h3>今日计划已完成</h3><p>今天练了 ${dayInfo().done} 道计划题。${mistakes?`有 ${mistakes} 道曾经答错或模糊，${uncertain} 道还需巩固。`:'今天答出的题会逐步拉长复习间隔。'}<br>明天${nextLine()}。</p>
    <div class="actions"><button data-act="go" data-val="today" class="primary">返回练习</button></div>${historyLink(s)}</div>`}
    </section></div>`;
}

function modal(title,body,style=''){
  const d=$('dialog');
  d.className=style;
  d.innerHTML=`<div class="sheetWindow"><div class="sheetCrop"><div class="sheetFace"><div class="row"><h2 id="modalTitle">${esc(title)}</h2><button class="iconBtn" aria-label="关闭" data-act="close">${icon('close')}</button></div>${body}</div></div></div>`;
  if(!d.open)d.showModal();
  d.scrollTop=0;
}
function forecast(){
  const t=nextPlan(),info=stageInfo(t.date);
  modal(shortDate(t.date)+' 明日预告',`<p>${esc(focusLine(info))} · ${t.minutes} 分钟</p>
    <p>按目前的作答预计。继续练习后，题目会随之调整。</p>
    ${t.items.length?taskRows(t.items,false):'<p>暂时没有可安排的题目。</p>'}
    <button class="secondary full" data-act="close">返回</button>`,'wide');
}
function plan(){
  const info=stageInfo(),n=course.exam?.classroom?.length;
  modal(examHeading(),`<p>${esc(course.title)} · 每天 ${st.profile.minutes} 分钟</p>
    <div class="agenda">${info.timeline.map(({end,label,task},i)=>`<div ${i===info.phase?'aria-current="step"':''}><b>${label?esc(label):'至 '+shortDate(end)}</b><span>${esc(task)}</span></div>`).join('')}</div>
    ${!info.timeline.length?`<p>${info.goal==='exam'?'先过重点，临考回看薄弱题和关键考点。':info.goal==='memory'?'以挖空、名词和闪卡为主。隔天仍能独立答出，才逐步拉长复习间隔。':'优先安排计算和选择判断，再用同考点的其他题目复测。'}</p>`:''}
    <p>错题优先复测。连续记住后，按 1、3、7、14、30 天安排到期。时间不足时，未排入的题会留给后续计划。</p>
    ${n?`<h3>第一轮摸底</h3><div class="actions"><button class="secondary" data-act="classroom">课堂 ${n} 题</button>${['terms','math'].map(id=>{
      const ids=starterIds(id);
      return ids.length?`<button class="secondary" data-act="starter" data-val="${id}">${id==='terms'?'名词':'计算'} ${ids.length} 题</button>`:'';
    }).join('')}</div>`:''}
    <button class="primary full" data-act="profile">调整计划</button>`,'wide');
}
function profile(){
  const p=st.profile;
  function checks(list,col,values){
    return list.map(([id,t])=>`<label><input type="checkbox" name="${col}" value="${id}" ${!values.length||values.includes(id)?'checked':''}>${esc(t)}</label>`).join('');
  }
  modal('调整学习计划',`<p>${esc(course.title)} · 各题库独立设置</p>
    <label class="field">学习目标<select id="purpose">${Object.entries(Planner.goals).map(([value,label])=>`<option value="${value}" ${value===p.goal?'selected':''}>${label}</option>`).join('')}</select></label>
    <label id="targetRow" class="field" ${p.goal!=='exam'?'hidden':''}>考试日期<input type="date" id="deadline" min="${day()}" value="${p.date}"></label>
    <label class="field">每天可用时间（分钟）<input type="number" min="5" max="120" id="minutes" value="${p.minutes}"></label>
    <p id="goalHint">${purposeHint(p.goal)}</p>
    <h3>练习题型</h3><div class="checks">${checks(practiceTypes().map(t=>[t,Planner.labels[t]]),'types',p.types)}</div>
    <h3>章节范围</h3><div class="checks">${checks(topics.map((t,i)=>[i+1,t]),'chapters',p.chapters)}</div>
    <p>保存时会重排剩余任务，保留作答记录。若今天比较忙，可直接在首页临时缩短时间。</p>
    <p id="profileError" role="alert"></p><button class="primary full" data-act="applyProfile">保存并重排</button>`,'wide');
}
function purposeHint(goal){
  return {exam:'按考试倒计时、重点和错题分配时间。考试结束后转入长期记忆。',memory:'优先用挖空、名词和闪卡回忆知识，给到期题更多时间。',apply:'优先做计算、选择和判断。没有这些题型时用已有题练习。'}[goal];
}
function applyProfile(){
  const goal=$('purpose').value,minutes=Number($('minutes').value),date=$('deadline').value;
  const checked=name=>[...$('dialog').querySelectorAll(`input[name="${name}"]:checked`)].map(el=>el.value);
  const types=checked('types'),chapters=checked('chapters').map(Number);
  const error=msg=>{$('profileError').textContent=msg;};
  if(!Number.isInteger(minutes)||minutes<5||minutes>120)return error('请填写 5 到 120 之间的整数分钟数。');
  if(goal==='exam'&&(!Planner.validDate(date)||date<day()))return error('请选择今天或之后的考试日期。');
  if(!all.some(x=>!x.extra&&types.includes(Planner.kind(x))&&chapters.includes(x.ch)))return error('所选范围没有题目，请重新选择章节或题型。');
  st.profile=Planner.config(course,{goal,date,minutes,types:types.length===practiceTypes().length?[]:types,chapters:chapters.length===topics.length?[]:chapters});
  delete st.todayMinutes;
  replan();
}
function courses(){
  let banks;
  try{banks=Courses.list(BANK,localStorage);}catch{banks=[{id:course.id,count:all.length,title:course.title}];}
  modal('我的题库',`<section class="aiIntro">
    <div class="row"><h3>让 AI 整理题库</h3><button class="primary" data-act="copyPrompt">${icon('copy',16)}复制提示词</button></div>
    <p>把提示词和 PPT、题库或笔记一起发给豆包或其他 AI，再把完整结果导入知返。</p>
    <details class="promptView"><summary>查看通用提示词</summary>
    <textarea readonly rows="7" id="fullPrompt" aria-label="通用制题提示词">${esc(AI_PROMPT)}</textarea></details>
    <div id="copyStatus" role="status"></div>
    </section>
    <div class="actions bankActions"><button class="primary" data-act="aiPaste">粘贴 AI 结果</button><button class="secondary" data-act="readBank">导入文件</button></div>
    ${bankInput()}
    <p class="bankHint">支持 AI 返回的 JSON、知返题库和 TSV 闪卡。知返不会自动发送你的资料。</p>
    <p id="bankError" role="alert"></p>
    <h3>本机题库</h3>
    <div class="banks">${banks.map(b=>`<button data-act="switch" data-val="${b.id}" aria-pressed="${b.id===course.id}"><span>${esc(b.title)}<small>${b.count} 题${b.id===BANK.id?' · 内置':''}</small></span>${icon(b.id===course.id?'check':'right',18)}</button>`).join('')}</div>
    ${course.aiProgress?`<p class="bankHint">上次整理 · ${esc(course.aiProgress)}</p>`:''}
    <div class="bankTools"><button data-act="exportBank">导出当前题库（含图）</button>
    <button data-act="template">下载标准 JSON 模板</button></div>`,'wide bankManager');
}
function bankError(e){
  if($('bankError'))$('bankError').textContent=e.message||'无法导入，请检查文件格式。';
}
function changeBank(id){
  try{
    if(course.id!==id){Courses.select(BANK,localStorage,id);window.location.reload();}
    else $('dialog').close();
  }catch(e){bankError(e);}
}
async function exportBank(){
  try{
    const {photoSet,pictureKeys,...data}=course;
    const images=await Media.collect(course,embeddedImages());
    const {goal,date,minutes}=st.profile;
    const pack={...data,defaults:{goal,date,minutes},images};
    if(new Blob([JSON.stringify(pack)]).size>48*1024*1024)throw Error('题库超过 48 MiB，请压缩附图后再导出。');
    download(pack,'题库-');
  }catch(e){bankError(e);}
}
async function importBank(raw){
  try{
    const {text,images}=Media.extract(AIImport.unwrap(raw));
    const data=Courses.parse(text);
    delete data.pictureKeys;
    delete data.photoSet;
    if(data.id===BANK.id){
      if(!confirm('本机已内置同一题库。是否另存为独立副本？原题库和学习记录会保留。'))return;
      data.id='copy-'+data.id.slice(0,110);
      data.title+=' · 副本';
    }
    const updating=Courses.list(BANK,localStorage).some(b=>b.id===data.id);
    if(updating&&!confirm(`同 ID 的题库已存在。更新为《${data.title}》并保留相同题号的学习记录吗？`))return;
    if(Object.keys(images).length||[...data.cards,...data.quiz].some(x=>x.figureIds?.length||x.imageIds?.length)){
      const used=await Media.collect(data,images);
      data.pictureKeys=Object.keys(used);
      Courses.validate(data);
      await Media.save(data.id,used);
    }
    Courses.add(BANK,localStorage,data,updating);
    if(updating)refreshBankProgress(data.id);
    window.location.reload();
  }catch(e){bankError(e);}
}
async function readBankFile(input){
  const file=input.files[0];if(!file)return;
  try{
    if(file.size>48*1024*1024)throw Error('文件超过 48 MiB，请按章节拆分。');
    const raw=await file.text();
    if($('dialog').open&&$('bankFile')===input)await reviewBatch(raw,true);
  }catch(e){bankError(e);}
  input.value='';
}
function dailyAction(act,val){
  switch(act){
    case 'launch':launch(val||'');break;
    case 'minutes':
      if(st.today.minutes!==Number(val)){st.todayMinutes=Number(val);replan();}
      break;
    case 'schedule':schedulePanel();break;
    case 'profile':profile();break;
    case 'applyProfile':applyProfile();break;
    case 'forecast':forecast();break;
    case 'plan':plan();break;
    case 'courses':courses();break;
    case 'switch':changeBank(val);break;
    case 'aiPaste':aiPaste();break;
    case 'copyPrompt':copyStudyText(AI_PROMPT);break;
    case 'copyRepair':copyStudyText(repairPrompt());break;
    case 'reviewBatch':reviewBatch($('aiResponse').value);break;
    case 'confirmBatch':confirmBatch();break;
    case 'backBatch':aiPaste(activeBatch?.raw||'');break;
    case 'readBank':$('bankFile').click();break;
    case 'exportBank':exportBank();break;
    case 'template':download(BANK_TEMPLATE,'题库-','题库模板.json');break;
    case 'editPictures':editPictures(val);break;
    case 'savePictures':savePictures();break;
    default:return false;
  }
  return true;
}

