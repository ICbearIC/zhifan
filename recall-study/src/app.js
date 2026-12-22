'use strict';
const $ = id => document.getElementById(id);
const esc = s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const {day,advance,group,mark,next,shuffle,streak}=Schedule;
const course=(()=>{try{return Courses.load(BANK,localStorage);}catch{return BANK;}})();
const {topics,cards,quiz}=course;
document.title='知返 · '+course.title;
const hasStars=!!course.exam?.stars?.length;
const all=cards.concat(quiz), lookup=new Map(all.map(x=>[x.id,x]));
const kindOf=x=>x.options?'quiz':x.kind||'cards';
const hasJudgments=quiz.some(x=>x.options.length===2);
const modes=[['cloze','挖空速记','挖空'],['terms','名词解释','名词'],['math','计算题','计算'],['quiz',hasJudgments?'选择判断':'选择自测',hasJudgments?'选择判断':'自测'],['cards','记忆闪卡','闪卡']].filter(([id])=>all.some(x=>kindOf(x)===id));
const typeName=x=>x.options?(x.options.length===2?'判断题':'选择题'):modes.find(([id])=>kindOf(x)===id)[1];
const key='zhifan.v1.'+course.id;
const initialMode=modes.find(([id])=>id!=='quiz')?.[0]||'quiz';
const defaults=()=>({v:1,revision:4,profile:Planner.config(course),course:course.id,mode:initialMode,ch:0,size:5,focus:false,goal:15,saved:[],records:{},days:{},completedDays:{},sets:{},date:day()});
let st=defaults(),storageOK=true;
try {
  const old=JSON.parse(localStorage.getItem(key));
  if(old?.course===course.id && old.v===1) {
    Object.assign(st,old);
    if(old.revision!==4||!modes.some(([id])=>id===st.mode)){
      Object.assign(st,{revision:4,mode:initialMode,ch:0,focus:false,sets:{},today:null,round:null});
      if(old.revision===3&&old.today?.date===day()&&Array.isArray(old.today.items)){
        st.today=Planner.build(course,st,Date.now(),old.today.items);
      }
    }
  }
} catch { storageOK=false; }
st.profile=Planner.config(course,st.profile);
if(!st.completedDays||typeof st.completedDays!=='object'||Array.isArray(st.completedDays))st.completedDays={};
st.saved=st.saved.filter(id=>lookup.has(id));
if(st.ch>topics.length)st.ch=0;
for(const id of Object.keys(st.records))if(!lookup.has(id))delete st.records[id];
const counts = (items,n) => items.filter(x=>x===n).length;
const isQuiz=()=>view==='run'||view==='redo'?!!current()?.options:st.mode==='quiz';
const deck=()=>all.filter(x=>kindOf(x)===st.mode);
const session=()=>view==='run'?st.round:view==='redo'?redoSet:st.sets[st.mode];
const current=()=>lookup.get(session()?.queue[session().index]);
const weak=item=>st.records[item.id]?.rating<2;
const levels={unseen:'还没练过',weak:'待巩固',checking:'待复测',stable:'跨日答对'};
function level(x){
  const r=st.records[x.id];
  if(!r)return 'unseen';
  if(r.rating<2)return 'weak';
  return (r.clean??r.stage)>=2?'stable':'checking';
}
function recordNote(x){
  const r=st.records[x.id];
  if(!r)return '';
  const date=day(r.due);
  const time=new Date(r.due);
  const slot=date===day()?'今天 '+String(time.getHours()).padStart(2,'0')+':'+String(time.getMinutes()).padStart(2,'0'):date;
  return `<small>${esc(x.concept||topics[x.ch-1])} · ${levels[level(x)]} · ${due(x)?'已到复习时间':slot+' 到期'}</small>`;
}
const due=item=>st.records[item.id]?.due<=Date.now();
const names=['没记住','有点模糊','记住了'], styles=['red','gold','green'];
let timer, view='today', practicePage='today', filters={ch:0,kind:'all',q:''};
function toast(msg){
  $('notice').textContent=msg;
  $('notice').classList.add('show');
  clearTimeout(timer); timer=setTimeout(()=>$('notice').classList.remove('show'),2300);
}
let savedState='';
function save() {
  try {
    const serialized=JSON.stringify(st);
    if(serialized!==savedState){
      localStorage.setItem(key,serialized);
      savedState=serialized;
    }
  }
  catch { storageOK=false; }
}
function resetDate() {
  if(st.date!==day()){
    recordCompletion();
    st.sets={};st.date=day();st.today=null;st.round=null;delete st.todayMinutes;
    past=redoSet=null;
    if(view==='run'||view==='redo')view='today';
    if(practicePage==='run')practicePage='today';
  }
}
function scope(){
  return deck().filter(x=>!x.extra&&(!st.ch||x.ch===st.ch)&&(!st.focus||x.key));
}
function start(pool=scope(),exclude=[],special='') {
  const first=special?[]:course.first;
  st.sets[st.mode]={...group(pool,st.records,st.size,first,exclude),special,source:special?pool.map(x=>x.id):null};
}
function init() {
  resetDate();
  prepareDay();
  recordCompletion();
  const s=session();
  const invalid=id=>!lookup.has(id)||kindOf(lookup.get(id))!==st.mode;
  if(view!=='run'&&view!=='redo'&&(!s||s.queue.some(invalid)||s.source?.some(invalid)))start();
  if(exercising())resumeDraft(session());
  if(isQuiz() && current() && session().order?.length!==current().options.length) session().order=current().options.length===2?[0,1]:(course.exam?.classroom?.includes(current().id)||current().sourceType==='原题')?[0,1,2,3]:shuffle([0,1,2,3]);
  save();
}
function rate(n){
  const s=session(), id=current().id;
  st.records[id]=Planner.answer(st.records[id],n);
  (st.days[day()]??={})[id]=n;
  mark(s,n);
  if(view==='cards')syncFreeAnswer(id,n);
  const choice=isQuiz();
  if(!choice)completeTurn(s);
  render(choice?'pick':'next');
  if(n===2)StudyMotion.celebrate();
}
function pick(i) {
  const s=session();
  if(s.pick!==null||!current()||!s.order.includes(i)) return;
  s.pick=i;
  rate(current().answer===i?2:0);
}
function selectChapter(id,selected, label='全部章节'){
  return `<select aria-label="章节范围" id="${id}"><option value="0">${label}</option>${topics.map((topic,i)=>`<option value="${i+1}" ${i+1===selected?'selected':''}>第 ${i+1} 章 · ${esc(topic)}</option>`).join('')}</select>`;
}
function tags(x){
  return `<div class="tags"><span class="tag">第 ${x.ch} 章 · ${esc(topics[x.ch-1])}</span>${x.key?`<span class="tag hot">${icon('star',15)}${hasStars?'红星':'重点'}</span>`:''}</div>`;
}
function embeddedImages(){
  return course===BANK&&typeof CLASS_PHOTOS!=='undefined'?CLASS_PHOTOS:{};
}
function visibleImages(x,side){
  const ids=Media.refs(x,side);
  if(course===BANK)return ids.filter(id=>Object.hasOwn(embeddedImages(),id));
  if(side==='question')return ids;
  return ids.filter(id=>course.pictureKeys?.includes(id)||x.imageIds?.some?.(v=>String(v)===id));
}
function imageLabel(x,side,id,i){
  return side==='question'?'题目图 '+(i+1):x.pages?.includes?.(Number(id))?'原图 P'+id:'参考图 '+(i+1);
}
function imageButtons(x,side){
  return visibleImages(x,side).map((id,i)=>`<button type="button" data-act="photo" data-val="${x.id}:${side}:${i}" class="sourceButton">${icon('eye',15)}${imageLabel(x,side,id,i)}</button>`).join('');
}
// Keep the shared prompt separate from numbered subquestions and cloze slots.
function questionStem(x){
  return x.stem?`<span class="questionStem">${esc(x.stem)}</span>`:'';
}
function extraTip(x){
  if(!x.tip||!x.stem)return x.tip||'';
  const normalize=s=>s.replace(/\s+/g,'');
  return normalize(x.stem).includes(normalize(x.tip))?'':x.tip;
}
function sourceCaption(x){
  const meta=[x.sourceType,x.context,x.kind==='terms'?x.ref:''].filter(Boolean);
  const figures=imageButtons(x,'question');
  const caption=esc(meta.join(' · '));
  const images=figures?`<div class="sourceLine">${figures}</div>`:'';
  if(!x.stem)return (caption?`<div class="sourceCaption">${caption}</div>`:'')+images;
  const short=x.kind==='terms'&&x.stem.length<=30;
  return `<div class="questionGroup${short?' topicGroup':''}">
    <div class="sourceCaption">${short?'':'<span>大题题干</span>'}${caption}</div>${questionStem(x)}${images}</div>`;
}
function sourceInfo(x){
  const note=x.note?`<details class="correction"${x.noteOpen===true?' open':''}><summary>${esc(x.noteTitle||'核对说明 · 与课件原文分开')}</summary><p>${esc(x.note)}</p></details>`:'';
  const ref=x.kind==='terms'&&exercising()?'':esc(x.ref);
  const buttons=imageButtons(x,'answer');
  return (ref||buttons?`<div class="sourceLine">${ref?'<small>'+ref+'</small>':''}${buttons}</div>`:'')+note;
}
let photoSequence=0;
async function photo(value){
  const token=++photoSequence;
  const [itemId,side,pos]=String(value).split(':');
  const direct=!side&&/^\d+$/.test(itemId);
  const x=direct?{pages:[Number(itemId)]}:lookup.get(itemId);
  if(!x)return;
  const ids=visibleImages(x,side||'answer'),i=direct?0:Number(pos),id=ids[i];
  if(!id)return;
  const label=imageLabel(x,side,id,i);
  const dialog=$('dialog'),wasPhoto=dialog.open&&dialog.className==='photoModal';
  const direction=wasPhoto?Math.sign(i-Number(dialog.dataset?.imageIndex||0)):0;
  const nav=ids.length<2?'':`<div class="photoNav"><button type="button" class="secondary" data-act="photo" data-val="${itemId}:${side}:${i-1}" ${!i?'disabled':''}>上一张</button>
    <span>${i+1} / ${ids.length}</span><button type="button" class="secondary" data-act="photo" data-val="${itemId}:${side}:${i+1}" ${i===ids.length-1?'disabled':''}>下一张</button></div>`;
  const src=embeddedImages()[id];
  if(!src&&!wasPhoto)modal(label,'<p>正在读取图片…</p>','photoModal');
  try{
    const url=src?(src.startsWith('data:')?src:'data:image/jpeg;base64,'+src):await Media.get(course.id,id);
    if(!url)throw Error('未找到这张图，请重新导入带图题库。');
    // Keep the previous image visible while the next full-size slide is decoding.
    if(wasPhoto&&typeof Image!=='undefined'){
      const preview=new Image();preview.src=url;
      try{await preview.decode();}catch{}
    }
    if(token!==photoSequence||((wasPhoto||!src)&&(!dialog.open||dialog.className!=='photoModal')))return;
    modal(label,`<p>点图片放大或还原，放大后可滑动查看。</p>
      <div class="photoViewport"><button type="button" data-act="zoom" aria-pressed="false" aria-label="切换原图大小"><img alt="${esc(label)}" src="${url}"></button></div>${nav}`,'photoModal');
    if(dialog.dataset)dialog.dataset.imageIndex=i;
    if(direction)StudyMotion.arrive(dialog.querySelector?.('.photoViewport img'),12*direction,0,170);
  }catch(e){
    if(token===photoSequence&&$('dialog').open&&$('dialog').className==='photoModal')modal(label,`<p>${esc(e.message)}</p>${nav}`,'photoModal');
  }
}
function bookmark(x) {
  const on=st.saved.includes(x.id);
  return `<button class="iconBtn bookmark ${on?'on':''}" data-act="bookmark" data-val="${x.id}" title="${on?'取消收藏':'收藏本题'}" aria-label="${on?'取消收藏':'收藏本题'}" aria-pressed="${on}">${icon('saved',22,on)}</button>`;
}
function examHeading(){
  const [y,m,d]=st.profile.date.split('-').map(Number);
  const left=(Date.UTC(y,m-1,d)-Date.parse(day()))/86400000;
  return st.profile.goal!=='exam'||left<0?Planner.goals[stageInfo().goal]:left===0?'今天考试':`${m} 月 ${d} 日考试 · 还有 ${left} 天`;
}
function starterIds(mode){
  return course.first.filter(id=>kindOf(lookup.get(id))===mode).slice(0,mode==='math'?2:5);
}
function fixedSet(mode,ids,special){
  if($('dialog').open)$('dialog').close();
  if(st.ch||st.focus)st.sets={};
  st.mode=mode;st.ch=0;st.focus=false;
  st.sets[mode]={...group(ids.map(id=>lookup.get(id)),{},ids.length,ids),special};
  go('cards');
}
let lastBar='';
function renderTabs(){
  const inPractice=['today','cards','run'].includes(view);
  if(inPractice)practicePage=view;
  const tab=inPractice?'practice':'me';
  if(lastBar===tab)return;
  lastBar=tab;
  if($('bar').dataset)$('bar').dataset.active=tab;
  // Keep the focused navigation button and its optical layer mounted during travel.
  const buttons=$('bar').querySelectorAll?.('button[data-act="tab"]');
  if(buttons?.length===2){
    for(const button of buttons){
      if(button.dataset.val===tab)button.setAttribute('aria-current','page');
      else button.removeAttribute('aria-current');
    }
    return;
  }
  $('bar').innerHTML=[['practice','练习','practice'],['me','我','person']].map(([id,label,pic])=>
    `<button data-act="tab" data-val="${id}" ${tab===id?'aria-current="page"':''}>${icon(pic,24)}${label}</button>`
  ).join('');
}
function personalSection(){
  return `<button class="backPersonal" data-act="go" data-val="me">${icon('back',18)}我</button>`+(view==='stats'?stats():library());
}
function progress() {
  const ratings=Object.values(st.days[day()]||{}), n=ratings.length;
  return `<section class="paper side daily"><div class="row"><h2>今日总练习</h2><button data-act="prefs" class="small-link">参考目标 ${icon('edit',16)}</button></div>
    <div class="summary"><div class="ring" style="--amount:${Math.min(100,100*n/st.goal)}%"><div><strong>${n}<small> / ${st.goal}</small></strong><span>今日已练</span></div></div>
      <ul>${[2,1,0].map(i=>`<li><i class="${styles[i]}"></i>${names[i]}<b>${counts(ratings,i)}</b></li>`).join('')}</ul>
    </div></section>`;
}
function settings(){
  return `<section class="settings"><h3>自由练习</h3>
    <label class="field"><span>章节范围</span>${selectChapter('chapter',st.ch)}</label>
    <div class="field"><span>每组题数</span><div class="sizes">${[5,10,15].map(n=>`<button data-act="size" data-val="${n}" aria-pressed="${st.size===n}">${n}</button>`).join('')}</div></div>
    <label class="field"><span>${hasStars?'只练红星':'只练重点'}</span><input type="checkbox" id="focus" role="switch" ${st.focus?'checked':''}></label>
  </section>`;
}
const gapParts=x=>x.q.split(/\{\{([^{}]+)\}\}/g);
function blankContent(text,i,visible){
  const n=(i+1)/2;
  return visible
    ? {html:`<mark>${esc(text)}</mark>`,label:`第 ${n} 空，${text}，点击遮住`}
    : {html:String(n),label:`揭晓第 ${n} 空`};
}
function clozeText(x,show=false,s=null) {
  return gapParts(x).map((p,i)=>{
    if(!(i%2))return esc(p);
    if(!s)return show?`<mark>${esc(p)}</mark>`:'____';
    const visible=show||!!s.revealed?.includes(i);
    const {html,label}=blankContent(p,i,visible);
    return `<button class="blank" data-act="blank" data-val="${i}" aria-pressed="${visible}" aria-label="${esc(label)}">${html}</button>`;
  }).join('');
}
function front(x,s) {
  const gap=x.kind==='cloze',term=x.kind==='terms';
  const cover=`<button class="coverAnswer" data-act="cover">${icon('covered',16)}${gap?'全部遮住':'遮住答案'}</button>`;
  if(!s.open && gap) return `<div class="front gaps">${sourceCaption(x)}<h3>${clozeText(x,false,s)}</h3>
    <div class="gapHelp" data-partial="${!!s.revealed?.length}"><small>点数字揭晓，再点答案遮住</small>${cover}</div>
    <button class="primary reveal" data-act="flip">${icon('eye')}核对全部<kbd>Space</kbd></button></div>`;
  if(!s.open) return `<div class="front ${x.kind==='math'?'math':''}"${term?'':' data-act="flip"'}>${sourceCaption(x)}<h3>${esc(x.q)}</h3>
    ${x.kind==='terms'?`<small>${x.sourceType==='PPT 勘误'?'按勘误稿背诵，翻卡后可对照原图':x.sourceType==='PPT 原文'?'按老师的原句背诵，再逐字核对':'试着说清定义和条件'}</small>`:x.kind==='math'?'<small>在纸上写出公式、代入过程和单位</small>':''}
    ${x.hint?`<button class="hint ${s.hint?'visible':''}" data-act="hint" aria-expanded="${s.hint}">${icon('bulb',18)}${s.hint?esc(x.hint):'给我提示'}</button>`:''}
    <button class="primary reveal" data-act="flip">${icon('eye')}${x.kind==='math'?'核对步骤':'查看答案'}<kbd>Space</kbd></button></div>`;
  return `<div class="answer ${gap?'gaps':''}">${sourceCaption(x)}<h3>${gap?clozeText(x,true,s):esc(x.q)}</h3>
    ${gap||term?cover:''}
    ${gap?'':`<strong class="${x.kind==='terms'?'originalText':x.kind==='math'?'stepsText':''}">${esc(x.a)}</strong>`}${extraTip(x)?`<p>${icon('bulb',17)}${esc(x.tip)}</p>`:''}
    ${sourceInfo(x)}
    <div class="ratings">${names.map((name,i)=>`<button data-act="rate" data-val="${i}" class="${styles[i]}">${icon(['sad','meh','smile'][i])}${name}</button>`).join('')}</div></div>`;
}
function choices(x,s) {
  const done=s.pick!==null;
  const judge=x.options.length===2;
  const right=s.pick===x.answer;
  const outcome=right?'答对了':'正确答案为 '+(judge?esc(x.options[x.answer]):'ABCD'[s.order.indexOf(x.answer)]);
  return `<div class="quiz">${sourceCaption(x)}<h3>${judge?'判断 · ':''}${esc(x.q)}</h3><div class="options ${judge?'judge':''}">${s.order.map((opt,i)=>{
    const style=done ? (opt===x.answer?'green':opt===s.pick?'red':''):'';
    return `<button data-act="pick" data-val="${opt}" class="${style}" ${done?'disabled':''}><b>${'ABCD'[i]}</b>${esc(x.options[opt])}${style?icon(style==='red'?'close':'check',18):''}</button>`;
  }).join('')}</div>${done?`<div class="explain">${esc(x.why)}${sourceInfo(x)}</div>
      <div class="nextBar"><b class="${right?'green':'red'}" role="status">${icon(right?'check':'close',18)}${outcome}</b>
      <button data-act="next" class="primary">${s.index+1<s.queue.length?'下一题':view==='run'?'查看小结':'查看本组结果'}${icon('right',17)}</button></div>`:''}</div>`;
}
function finished(s){
  if(!s.ids.length) return `<div class="empty"><h3>这个范围暂时没有题目</h3><button data-act="clear" class="primary">练习全部章节</button></div>`;
  const n=counts(Object.values(s.marked),2);
  return `<div class="empty done"><div class="bigIcon">${icon('check',36)}</div><h3>本组练习完成</h3>
    <p>本组共 ${s.ids.length} 题，${isQuiz()?'答对':'记住了'} ${n} 题。${s.ids.length>n?'还有 '+(s.ids.length-n)+' 题可以再巩固一下。':'下次会优先安排到期的题目。'}</p><div class="actions">${s.ids.length>n?'<button class="secondary" data-act="retry">再练薄弱题</button>':''}<button class="primary" data-act="shuffle">下一组</button></div>${historyLink(s)}</div>`;
}
function practice() {
  const s=session(), x=current(), isRepeat=x&&s.marked[x.id]!==undefined&&s.pick===null;
  return `<div class="exercise practicePage"><section class="paper work">
    <div class="row runBar"><button class="small-link" data-act="go" data-val="today">${icon('back',18)}返回练习</button>
      <b>自由练习</b><button data-act="shuffle" class="shuffle">${icon('shuffle',16)}换一组</button></div>
    <div class="modes row ${modes.length>3?'many':''}"><div>${modes.map(([id,label,short])=>`<button class="mode" data-act="mode" data-val="${id}" aria-label="${label}" aria-pressed="${st.mode===id}"><span>${label}</span><span>${short}</span></button>`).join('')}</div>
    </div>
    ${x?`<div class="cardBody"><div class="row">${tags(x)}${bookmark(x)}</div>
    ${isQuiz()?choices(x,s):front(x,s)}
    ${turnTrack(s,isRepeat?'<span class="repeat">再记一次</span>':s.special?`<button data-act="clear" class="repeat">${esc(s.special)} ${icon('close',14)}</button>`:'')}</div>`:finished(s)}
    </section></div>`;
}
const libraryPageSize=36, searchCache=new WeakMap();
let libraryPage=null;

function searchText(x){
  if(!searchCache.has(x))searchCache.set(x,[x.stem,x.q,x.a,x.tip,x.ref,x.concept,x.sourceType,x.context,x.alias,topics[x.ch-1],x.why,...(x.options||[])].join(' ').toLowerCase());
  return searchCache.get(x);
}
function libraryItems(){
  const q=filters.q.trim().toLowerCase();
  const saved=view==='saved'?new Set(st.saved):null;
  return all.filter(x=>(!saved||saved.has(x.id))&&(!x.extra||filters.kind==='extra'||view==='saved')&&(!filters.ch||x.ch===filters.ch)
    &&(filters.kind==='extra'&&x.extra||filters.kind==='all'||filters.kind===kindOf(x)||(filters.kind==='judge'&&x.options?.length===2)||(filters.kind==='choice'&&x.options?.length===4)
    ||filters.kind===level(x)||(filters.kind==='due'&&due(x))||(filters.kind==='key'&&x.key))
    &&(!q||searchText(x).includes(q)));
}
function libraryHeading(items){
  return `<div class="row results">共 ${items.length} 题<div class="actions">
    ${modes.filter(([id])=>items.some(x=>kindOf(x)===id)).map(([id,label])=>`<button data-act="selected" data-val="${id}" class="secondary">${id==='quiz'&&filters.kind==='judge'?'练判断题':id==='quiz'&&filters.kind==='choice'?'练选择题':label}</button>`).join('')}</div></div>`;
}
function libraryRows(items){
  return items.map(x=>`<article><details><summary><div>${tags(x)} <span class="type">${typeName(x)}${x.sourceType?' · '+esc(x.sourceType):''}${x.context?' · '+esc(x.context):''}${due(x)?' · 待复习':weak(x)?' · 待巩固':''}</span></div>${questionStem(x)}${x.kind==='cloze'?clozeText(x):esc(x.q)}</summary>
      <div class="detail">${imageButtons(x,'question')}${x.options?`<ol type="A">${x.options.map(o=>`<li>${esc(o)}</li>`).join('')}</ol>`:''}
      <strong>${x.kind==='cloze'?clozeText(x,true):esc(x.options?x.options[x.answer]:x.a)}</strong><p>${esc(x.why||extraTip(x)||'')}</p>${sourceInfo(x)}${recordNote(x)}
      <div class="actions"><button class="secondary" data-act="single" data-val="${x.id}">练习这道题</button>${course!==BANK?`<button class="secondary" data-act="editPictures" data-val="${x.id}">管理配图</button>`:''}</div></div></details>${bookmark(x)}</article>`).join('');
}
function stopLibraryRows(){
  libraryPage?.observer?.disconnect();
  libraryPage=null;
}
function libraryMore(page){
  const left=page.items.length-page.shown;
  return left>0?`<button class="secondary full" data-act="moreRows">加载更多 · 还有 ${left} 题</button>`:'';
}
function observeLibrary(page){
  const button=page.host.querySelector?.('[data-act="moreRows"]');
  if(!button||typeof IntersectionObserver!=='function')return;
  const observer=new IntersectionObserver(entries=>{
    // Ignore notifications queued before a new search, manual append or navigation.
    if(page===libraryPage&&observer===page.observer&&entries.some(x=>x.isIntersecting))moreLibraryRows();
  },{rootMargin:'0px 0px 480px 0px'});
  page.observer=observer;
  observer.observe(button);
}
function moreLibraryRows(){
  const page=libraryPage;
  if(!page)return;
  if(page.view!==view||page.host!==$('matches'))return stopLibraryRows();
  if(page.shown>=page.items.length)return;
  page.observer?.disconnect();
  page.observer=null;
  const from=page.shown;
  page.shown=Math.min(from+libraryPageSize,page.items.length);
  const button=page.host.querySelector?.('[data-act="moreRows"]');
  if(button){
    button.insertAdjacentHTML('beforebegin',libraryRows(page.items.slice(from,page.shown)));
    if(page.shown===page.items.length)button.remove();
    else button.textContent='加载更多 · 还有 '+(page.items.length-page.shown)+' 题';
  }else{
    page.host.innerHTML=libraryHeading(page.items)+libraryRows(page.items.slice(0,page.shown))+libraryMore(page);
  }
  if(page.shown<page.items.length)observeLibrary(page);
}
// Remove only the tapped bookmark, keeping other expanded answers and scroll anchors.
function removeSavedRow(button,id){
  const page=libraryPage,row=button.closest?.('article');
  const index=page?.items.findIndex(x=>x.id===id)??-1;
  if(!row||index<0||page.items.length===1||page.host!==$('matches'))return listRows(true);
  page.items.splice(index,1);
  row.remove();
  page.host.querySelector('.results').outerHTML=libraryHeading(page.items);
  const more=page.host.querySelector('[data-act="moreRows"]');
  if(!more){page.shown--;return;}
  more.insertAdjacentHTML('beforebegin',libraryRows([page.items[page.shown-1]]));
  const left=page.items.length-page.shown;
  if(left)more.textContent='加载更多 · 还有 '+left+' 题';
  else{
    page.observer?.disconnect();
    page.observer=null;
    more.remove();
  }
}
function listRows(keepPosition=false){
  const previous=libraryPage;
  stopLibraryRows();
  if(view!=='library'&&view!=='saved')return;
  const host=$('matches');
  if(!host)return;
  // Keep filtering and selection over the whole bank, not just the rendered rows.
  const items=libraryItems();
  const keep=keepPosition===true&&view==='saved'&&previous?.view===view&&previous.host===host;
  const shown=Math.min(items.length,keep?Math.max(previous.shown,libraryPageSize):libraryPageSize);
  const page=libraryPage={host,items,shown,view,observer:null};
  host.innerHTML=libraryHeading(items)+(shown?libraryRows(items.slice(0,shown))+libraryMore(page):
    `<div class="empty"><div class="bigIcon">${icon(view==='saved'?'saved':'search',30)}</div><h3>${view==='saved'&&!st.saved.length?'还没有收藏的题目':'没有符合条件的题目'}</h3><p>${view==='saved'&&!st.saved.length?'点一下卡片右上角的书签，就能在这里找到它。':'试试其他章节或关键词。'}</p><button data-act="go" data-val="cards" class="primary">回到练习</button></div>`);
  if(shown<items.length)observeLibrary(page);
}
function library(){
  return `<section class="paper page"><div class="row"><h1>${view==='saved'?'我的收藏':'考点卡库'}</h1>${view==='library'&&course!==BANK?'<button class="secondary" data-act="aiPaste">导入 AI 结果</button>':''}</div><p>${esc(course.origin)}</p>
  <div class="search"><label>${icon('search')}<input id="search" type="search" value="${esc(filters.q)}" aria-label="搜索考点" placeholder="搜索题目、答案或考点"></label>
  ${selectChapter('filterCh',filters.ch)}<select id="kind" aria-label="卡片类型">${[['all','全部题目'],['key',hasStars?'红星考点':'重点考点'],...modes,...(hasJudgments?[['choice','只看选择'],['judge','只看判断']]:[]),...Object.entries(levels),['due','到期复习'],...(all.some(x=>x.extra)?[['extra','教材补充']]:[])].map(([v,name])=>`<option value="${v}" ${filters.kind===v?'selected':''}>${name}</option>`).join('')}</select></div><div id="matches"></div></section>`;
}
function stats() {
  const days=Array.from({length:7},(_,i)=>day(advance(Date.now(),i-6)));
  const max=Math.max(...days.map(d=>Object.keys(st.days[d]||{}).length),st.goal);
  const num=all.filter(x=>!x.extra&&due(x)).length;
  return `<div class="layout stats"><section class="paper page"><h1>学习记录</h1>
   <p>近七天每天练过的题数，同一天重练同一道题只计一次。</p>
   <div class="chart">${days.map(d=>{const n=Object.keys(st.days[d]||{}).length;return `<div><b>${n}</b><i style="height:${3+95*n/max}px"></i>${d===day()?'今天':d.slice(5).replace('-','/')}</div>`}).join('')}</div>
   <h2>记忆情况</h2>
   <p>当天纠正后先列为待复测。至少两个不同日期都独立答对，才计入跨日答对。点下方数字查看对应题目。</p>
   <div class="mastery">${Object.entries(levels).map(([id,label])=>`<button class="${id}" data-act="level" data-val="${id}"><b>${all.filter(x=>!x.extra&&level(x)===id).length}</b>${label}</button>`).join('')}</div>
   <h2>各章练习进度</h2>${topics.map((t,i)=>{
     const items=all.filter(x=>!x.extra&&x.ch===i+1),n=items.filter(x=>st.records[x.id]).length;
     return `<button class="chapterRow" data-act="topic" data-val="${i+1}"><span>${esc(t)}</span><div><i style="width:${n/Math.max(1,items.length)*100}%"></i></div>${n} / ${items.length}</button>`;
   }).join('')}</section><aside>${progress()}<section class="paper side"><h2>复习安排</h2><p>记住的题隔 1、3、7、14、30 天到期。没记住的题 10 分钟后到期，模糊的题 1 小时后到期。当天纠正的题明天再测。每日清单按可用时间选题。</p>
   <button class="secondary full" data-act="due">到期复习 · ${num} 题</button><button class="secondary full" data-act="weak">待巩固 · ${all.filter(x=>!x.extra&&weak(x)).length} 题</button></section></aside></div>`;
}
// A hint, blank or reveal must not reset the surrounding page or its scroll state.
function setAnswerOpen(open){
  const s=session();
  if(!current()||isQuiz())return;
  s.open=open;
  s.hint=false;
  delete s.revealed;
  repaintFace(open?'flip':'cover');
}
function toggleBlank(button,index){
  const x=current(),s=session();
  if(x?.kind!=='cloze')return;
  const parts=gapParts(x);
  if(index%2!==1||index>=parts.length)return;
  // Older saved rounds can have open=true and a partial list of revealed indices.
  const slots=Array.from({length:(parts.length-1)/2},(_,n)=>2*n+1);
  const visible=s.open||!!s.revealed?.includes(index);
  const revealed=slots.filter(i=>i===index?!visible:s.open||s.revealed?.includes(i));
  if(revealed.length===slots.length)return setAnswerOpen(true);
  s.revealed=revealed;
  if(s.open){
    s.open=false;
    s.hint=false;
    return repaintFace('cover');
  }
  const help=button.closest?.('.front')?.querySelector('.gapHelp');
  if(!help||!storageOK)return render();
  save();
  if(!storageOK)return render();
  const {html,label}=blankContent(parts[index],index,!visible);
  button.innerHTML=html;
  button.setAttribute('aria-label',label);
  button.setAttribute('aria-pressed',String(!visible));
  help.dataset.partial=String(revealed.length>0);
  if(!visible)StudyMotion.mark(button.querySelector('mark'));
}
function repaintFace(action){
  const body=$('main').querySelector?.('.cardBody');
  const previous=body?.querySelector('.front,.answer');
  const x=current(),s=session();
  if(!previous||!x||x.options||!storageOK)return render();
  save();
  if(!storageOK)return render();
  previous.outerHTML=front(x,s);
  if(action==='hint')StudyMotion.arrive(body.querySelector('.hint'),0,4,135);
  else {
    StudyMotion.reveal(body.querySelector('.answer,.front'));
    window.StudyPanels?.illuminate(body,action==='flip');
  }
}
// Parse only the exercise layout into a detached fragment. Keep the banner, navigation
// and controls mounted, and update options in place so a tap never moves the question.
function patchExercise(root,reason){
  const work=root.querySelector?.('.work');
  if(!work)return false;
  const template=document.createElement('template');
  template.innerHTML=exercisePage();
  const nextRoot=template.content;
  const newWork=nextRoot.querySelector('.work');
  const existing=work.querySelector('.cardBody,.empty');
  const incoming=newWork?.querySelector('.cardBody,.empty');
  if(!existing||!incoming)return false;
  const previous=parseFloat(existing.querySelector('.lineTrack i')?.style.width);
  const quiz=existing.querySelector('.quiz');
  if(reason==='pick'&&quiz&&incoming.querySelector('.explain')){
    const answers=incoming.querySelectorAll('.options button');
    const buttons=quiz.querySelectorAll('.options button');
    if(buttons.length!==answers.length)return false;
    buttons.forEach((button,index)=>{
      const opt=answers[index];
      button.disabled=true;
      button.className=opt.className;
      const symbol=opt.querySelector('svg');
      if(symbol)button.append(symbol);
    });
    quiz.append(incoming.querySelector('.explain'),incoming.querySelector('.nextBar'));
    window.StudyPanels?.illuminate(existing);
    existing.querySelector('.track').replaceWith(incoming.querySelector('.track'));
  }else existing.replaceWith(incoming);
  if(view==='run'){
    work.querySelector('.runBar b').textContent=newWork.querySelector('.runBar b').textContent;
  }else if(reason==='mode'){
    for(const btn of work.querySelectorAll('.mode'))btn.setAttribute('aria-pressed',String(btn.dataset.val===st.mode));
  }
  if(reason==='pick')StudyMotion.result(quiz);
  else StudyMotion.turn(root,previous,reason);
  return true;
}
function exercisePage(){
  if(past)return showPast();
  return view==='run'?dailyExercise():view==='redo'?redoExercise():practice();
}
function pageContent(){
  if(exercising())return exercisePage();
  if(view==='today')return dashboard();
  if(view==='me')return personal();
  if(view==='appearance')return Appearance.screen();
  if(view==='recap')return recap();
  return personalSection();
}
function render(reason=''){
  if(view!=='library'&&view!=='saved')stopLibraryRows();
  StudyMotion.clearCelebration();
  init();renderTabs();
  const root=$('main');
  if(root.dataset){
    root.dataset.page=view;
    root.dataset.actions=String(exercising()&&!past&&!!current()&&(!isQuiz()||session().pick!==null));
  }
  if(storageOK&&exercising()&&!past&&['pick','next','mode','shuffle','retry'].includes(reason)
      &&patchExercise(root,reason))return;
  root.innerHTML=(!storageOK?'<p role="alert">本地存储不可用，请在离开前导出学习记录。</p>':'')+pageContent();
  if(view==='library'||view==='saved')listRows();
}
function go(page,kind='all',ch=0) {
  const from=view;
  past=null;
  if(from==='redo'&&page!=='redo')redoSet=null;
  if(from==='recap'&&page==='redo')rememberRecap();
  if(from==='recap'&&page!=='recap')recapPage=null;
  if(page!=='redo'&&page!=='recap')recapReturn=null;
  filters={q:'',kind,ch};
  view=page;render();
  if(page==='recap'&&recapReturn){
    if($('recapResult'))$('recapResult').value=recapPage.rating;
    window.scrollTo(0,recapReturn.scroll);
    recapReturn=null;
  }else window.scrollTo(0,0);
  StudyMotion.navigate($('main'),from,page);
  if(page!==from&&(exercising()||page==='recap'))window.StudyPanels?.illuminate($('main').querySelector?.('.cardBody,.monthSheet'));
}
function prefs() {
  modal('练习偏好',`
  ${settings()}
  <label class="field">自由练习参考题数<select id="goal">${[5,10,15,20,30,50].map(i=>`<option ${st.goal===i?'selected':''}>${i}</option>`).join('')}</select></label>
  <p>每道题每天计一次，以最后一次作答为准。组内重练不重复计数。</p>
  <h3>学习记录备份</h3>
  <p>${window.ZhifanHost?'进度和收藏只保存在本机应用中。换设备、卸载或清除数据前，请先导出备份。':'进度和收藏只保存在当前浏览器。换设备、换网址或清理数据前，请先导出备份。'}</p>
  <div class="actions"><button class="secondary" data-act="export">导出记录</button><button class="secondary" data-act="import">导入记录</button></div>
  <input type="file" id="file" accept=".json,application/json" hidden>
  <p id="status" role="status"></p>
  <h3>快捷键</h3><p>空格翻卡或继续，数字 1、2、3 评价记忆程度。选择题用数字 1 至 4 作答。</p><button class="primary full" data-act="close">完成</button>`);
}
function download(data={...st,sets:{},today:null,round:null},prefix='知返-',filename=prefix+course.id+'-'+day()+'.json'){
  const body=JSON.stringify(data,null,filename==='题库模板.json'?2:0);
  if(typeof window.ZhifanHost?.saveJson==='function'){
    window.ZhifanHost.saveJson(filename,body);
    return;
  }
  const url=URL.createObjectURL(new Blob([body],{type:'application/json'}));
  const a=document.createElement('a'); a.href=url; a.download=filename; a.click();
  setTimeout(()=>URL.revokeObjectURL(url),3000);
}
async function restore(file){
  if(!file)return;
  try{
    if(file.size>5*1024*1024) throw Error();
    const b=JSON.parse(await file.text());
    if(b.v!==1||b.course!==course.id||!Array.isArray(b.saved)||![5,10,15,20,30,50].includes(b.goal)) throw Error();
    const data=defaults();
    data.profile=Planner.config(course,b.profile);data.goal=b.goal; data.saved=[...new Set(b.saved.filter(id=>lookup.has(id)))];
    for(const [id,r] of Object.entries(b.records)){
      if(!lookup.has(id)) continue;
      if(![0,1,2].includes(r.rating)||!Number.isFinite(r.time)||!Number.isFinite(r.due)||![0,1,2,3,4,5].includes(r.stage)) throw Error();
      data.records[id]={time:r.time,due:r.due,stage:r.stage,rating:r.rating};
      for(const field of ['clean','misses','lastMiss'])if(Number.isSafeInteger(r[field])&&r[field]>=0)data.records[id][field]=r[field];
    }
    for(const [d,ratings] of Object.entries(b.days)){
      if(!/^\d{4}-\d{2}-\d{2}$/.test(d))throw Error();
      for(const [id,n] of Object.entries(ratings)) {
        if(lookup.has(id)&&[0,1,2].includes(n)) (data.days[d]??={})[id]=n;
      }
    }
    for(const [d,item] of Object.entries(b.completedDays||{})){
      if(!Number.isSafeInteger(item?.total)||item.total<1||item.total>Object.keys(data.days[d]||{}).length)continue;
      data.completedDays[d]={total:item.total};
    }
    if(!confirm('备份中有 '+Object.keys(data.records).length+' 道题的学习记录。导入后将替换当前进度、计划偏好和收藏，确定继续吗？'))return;
    st=data;$('dialog').close();go('today');toast('已导入学习记录');
  }catch{$('status').textContent='无法导入，请选择本课程导出的有效备份。';}
}
function changeScope(){
  st.sets={}; start(); render();
}
document.addEventListener('click',e=>{
  const btn=e.target.closest('[data-act]');
  if(!btn||btn.disabled)return;
  if(st.date!==day()){resetDate();return go('today');}
  const {act,val}=btn.dataset, s=session();
  if(recapAction(act,val,btn)||dailyAction(act,val))return;
  if(past&&['blank','hint','flip','cover','pick','rate','next'].includes(act))return;
  switch(act){
    case 'photo':return photo(val);
    case 'zoom':return StudyMotion.zoom(btn,e);
    case 'moreRows':return moreLibraryRows();
    case 'forward':case 'previous':return moveQuestion(act);
    case 'live':return showVisit(-1,'forward');
    case 'pastFlip':if(past){past.open=!past.open;render();}return;
    case 'tab': {
      const target=val==='me'?'me':practicePage;
      if(target!==view)go(target);
      else window.scrollTo(0,0);
      return;
    }
    case 'go': return go(val);
    case 'prefs': return prefs();
    case 'setTheme':case 'setGlass':return Appearance.choose(act,val);
    case 'classroom': return fixedSet('quiz',course.exam.classroom,'课堂选择');
    case 'starter': return fixedSet(val,starterIds(val),'考前摸底');
    case 'close': return $('dialog').close();
    case 'export': return download();
    case 'import': return $('file').click();
    case 'topic': return go('library','all',Number(val));
    case 'level': return go('library',val);
    case 'weak': case 'due': return go('library',act);
    case 'bookmark': {
      const on=st.saved.includes(val);
      if(on) st.saved=st.saved.filter(x=>x!==val);else st.saved.push(val);
      save();
      if(view==='saved')removeSavedRow(btn,val);
      else{
        const item=lookup.get(val);
        if(btn.classList){
          btn.classList.toggle('on',!on);
          btn.setAttribute('aria-pressed',String(!on));
          btn.title=on?'收藏本题':'取消收藏';
          btn.setAttribute('aria-label',btn.title);
          btn.innerHTML=icon('saved',22,!on);
          StudyMotion.pop(btn.querySelector('svg'));
        }else btn.outerHTML=bookmark(item);
      }
      return toast(on?'已取消收藏':'已加入我的收藏');
    }
    case 'selected': case 'single': {
      if(view==='recap'&&act==='single')return retryFromRecap(lookup.get(val));
      st.mode=act==='single'?kindOf(lookup.get(val)):val;
      const pool=act==='single'?[lookup.get(val)]:libraryItems().filter(x=>kindOf(x)===st.mode);
      st.ch=act==='single'?pool[0].ch:filters.ch;
      st.focus=act!=='single'&&filters.kind==='key';
      st.sets={}; start(pool,[],view==='saved'?'收藏练习':'指定练习');return go('cards');
    }
    case 'size':
      if(st.size!==Number(val)){
        st.size=Number(val);
        for(const size of $('dialog').querySelectorAll?.('[data-act="size"]')||[])size.setAttribute('aria-pressed',String(Number(size.dataset.val)===st.size));
        changeScope();
      }
      return;
    case 'mode': if(st.mode===val)return;st.mode=val;break;
    case 'clear': st.ch=0; st.focus=false;return changeScope();
    case 'shuffle':
      if(s.source?.length>st.size) start(s.source.map(id=>lookup.get(id)),s.ids,s.special);
      else start(scope(),s.ids);
      break;
    case 'retry': start(s.ids.filter(id=>s.marked[id]!==2).map(id=>lookup.get(id)),[],'薄弱题');break;
    case 'hint':s.hint=!s.hint;return repaintFace('hint');
    case 'blank':return toggleBlank(btn,Number(val));
    case 'flip':return setAnswerOpen(true);
    case 'cover':return setAnswerOpen(false);
    case 'pick':return pick(Number(val));
    case 'rate':if(s?.open&&!isQuiz())rate(Number(val));return;
    case 'next': if(!current()||!isQuiz()||s.pick===null)return;completeTurn(s);break;
  }
  render(act);
});
let searchFrame=0;
function queueSearch(e){
  if(view==='recap')return recapInput(e);
  if(e.target.id!=='search'||e.isComposing)return;
  filters.q=e.target.value;
  if(!window.requestAnimationFrame)return listRows();
  if(searchFrame)window.cancelAnimationFrame(searchFrame);
  searchFrame=window.requestAnimationFrame(()=>{
    searchFrame=0;
    if($('search')===e.target)listRows();
  });
}
document.addEventListener('input',queueSearch);
document.addEventListener('compositionend',queueSearch);
document.addEventListener('change',e=>{
  if(view==='recap')recapInput(e);
  const target=e.target;
  switch(target.id){
    case 'filterCh': filters.ch=Number(target.value);return listRows();
    case 'kind':filters.kind=target.value;return listRows();
    case 'goal':st.goal=Number(target.value);return render();
    case 'bankFile':return readBankFile(target);
    case 'batchImages':return showBatchImages(target);
    case 'authorFiguresPick':case 'authorImagesPick':return previewAttachment(target);
    case 'purpose':$('targetRow').hidden=target.value!=='exam';$('goalHint').textContent=purposeHint(target.value);return;
    case 'file':restore(target.files[0]);target.value='';return;
    case 'focus':st.focus=target.checked;break;
    case 'chapter':st.ch=Number(target.value);break;
    default: return;
  }
  changeScope();
});
document.addEventListener('keydown',e=>{
  if(!exercising()||$('dialog').open||e.ctrlKey||e.altKey||e.metaKey||e.repeat||e.target.closest('input,select,button'))return;
  if(st.date!==day())return go('today');
  if(e.key==='ArrowLeft'||e.key==='ArrowRight'){
    e.preventDefault();
    return moveQuestion(e.key==='ArrowLeft'?'previous':'forward');
  }
  if(past||!current())return;
  const s=session(),i=Number(e.key)-1;
  if(e.code==='Space'||e.key===' '||e.key==='Spacebar'||e.keyCode===32||e.key==='Enter'){
    e.preventDefault();
    if(!isQuiz())setAnswerOpen(!s.open);
    else if(s.pick!==null){completeTurn(s); render('next');}
  }else if(isQuiz()&&i>=0&&i<4)pick(s.order[i]);
  else if(!isQuiz()&&s.open&&i>=0&&i<3)rate(i);
});
window.zhifanBack=()=>{
  if($('dialog').open){$('dialog').close();return true;}
  if(past){showVisit(-1,'forward');return true;}
  if(view==='recap'&&recapPage?.date!=null)return recapAction('recapCalendar');
  if(view!=='today'){
    go(view==='me'?practicePage:view==='redo'?'recap':['stats','library','saved','recap','appearance'].includes(view)?'me':'today');
    return true;
  }
  return false;
};
function checkDay(){
  if(!document.hidden&&st.date!==day()){
    if($('dialog').open)$('dialog').close();
    go('today');
  }
}
document.addEventListener('visibilitychange',checkDay);
window.setInterval?.(checkDay,30000);
// A blanket WebView long-click handler would also swallow paste in the importer.
// Keep native editing intact, including the read-only prompt and its fallback.
function bindTouchMenus(){
  const root=document.documentElement;
  if(!root)return;
  const touch=window.matchMedia?.('(pointer: coarse) and (hover: none)');
  function update(){
    if(window.ZhifanHost||touch?.matches)root.dataset.touchUi='';
    else delete root.dataset.touchUi;
  }
  update();
  touch?.addEventListener?.('change',update);
  document.addEventListener('contextmenu',e=>{
    if(root.dataset.touchUi===undefined||e.target.isContentEditable||e.target.closest?.('input,textarea,select'))return;
    e.preventDefault();
  });
}
bindTouchMenus();
StudyMotion.bindSwipe($('main'),moveQuestion);
render();

