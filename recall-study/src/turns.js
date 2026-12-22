'use strict';
// A review is a cursor over the round, never a second live attempt.
let past=null,redoSet=null;
const exercising=()=>['run','cards','redo'].includes(view);
function visits(s){
  // Older versions saved the ordered queue and grades but not the selected option.
  if(!s.trail)s.trail=s.queue.slice(0,s.index).filter(id=>lookup.has(id)).map(id=>({id,grade:s.marked[id]}));
  return s.trail;
}
function completeTurn(s){
  const id=s.queue[s.index];
  if(!id)return;
  const entry={id,grade:s.marked[id]};
  if(s.pick!==null){entry.pick=s.pick;entry.order=s.order.slice();}
  s.trail=visits(s).filter(item=>!(item.skipped&&item.id===id));
  s.trail.push(entry);
  next(s);
}
function stashDraft(s){
  const id=s.queue[s.index];
  const {open,hint,revealed,order}=s;
  s.drafts=(s.drafts||[]).filter(item=>item.id!==id);
  s.drafts.push({id,face:{open,hint,revealed,order}});
  s.hint=s.open=false;
  delete s.revealed;
  delete s.order;
}
function resumeDraft(s){
  if(!s?.drafts?.length||s.pick!==null)return;
  const i=s.drafts.findIndex(item=>item.id===s.queue[s.index]);
  if(i>=0)Object.assign(s,s.drafts.splice(i,1)[0].face);
}
function forgetDraft(s,id){
  if(s.drafts)s.drafts=s.drafts.filter(item=>item.id!==id);
  if(s.trail)s.trail=s.trail.filter(item=>!(item.id===id&&item.skipped));
}
function stepControl(action,text,disabled=false){
  const prev=action==='previous';
  return `<button class="turnStep" data-act="${action}" aria-label="${prev?'上一题':text}" ${disabled?'disabled':''}>${prev?icon('back',16):''}${text}${prev?'':icon('right',16)}</button>`;
}
function turnTrack(s,extra=''){
  const daily=view==='run'||view==='redo'||s.queue.length>20,graded=s.pick!==null;
  const progress=daily?`<div class="lineTrack"><i style="width:${(s.index+1)/s.queue.length*100}%"></i></div>`:
    `<div class="segments">${s.queue.map((_,i)=>`<i class="${i<=s.index?'blue':''}"></i>`).join('')}</div>`;
  return `<div class="track">${stepControl('previous','上题',!visits(s).length)}
    ${extra}${progress}<span class="fraction"><b>${s.index+1}</b> / ${s.queue.length}</span>
    ${graded?'':stepControl('forward','跳过',s.index+1>=s.queue.length)}</div>`;
}
function historyLink(s){
  return s.index?`<button class="small-link historyLink" data-act="previous">${icon('back',17)}回看本轮</button>`:'';
}
function showPast(){
  const s=session(),list=visits(s),item=list[past.pos],x=lookup.get(item.id);
  const grade=item.skipped?'已跳过':x.options?(item.grade===2?'答对了':'答错了'):names[item.grade]||'已练习';
  const display=x.kind==='cloze'?clozeText(x,past.open):esc(x.q);
  const opts=x.options?(item.order||x.options.map((_,i)=>i)).map((opt,i)=>{
    const chosen=opt===item.pick,correct=opt===x.answer;
    const label=correct?'正确答案':chosen?'你的选择':'';
    return `<li class="${correct?'green':chosen?'red':''}"><b>${'ABCD'[i]}</b>${esc(x.options[opt])}${label?`<small>${label}</small>`:''}</li>`;
  }).join(''):'';
  const detail=past.open?`<div class="pastAnswer">${x.options?esc(x.why||''):x.kind==='cloze'?'':esc(x.a)}${extraTip(x)?`<p>${esc(x.tip)}</p>`:''}${sourceInfo(x)}</div>`:'';
  return `<div class="exercise pastPage"><section class="paper work">
    <div class="row runBar"><button class="small-link" data-act="live">${icon('back',17)}回到当前</button>
      <b>本轮回看 · ${grade}</b></div>
    <div class="cardBody"><div class="track">${stepControl('previous','上题',!past.pos)}
      <span class="fraction">${past.pos+1} / ${list.length}</span>
      ${stepControl('forward',past.pos+1===list.length?'回到当前':'下题')}</div>
      <div class="row">${tags(x)}${bookmark(x)}</div>
      <div class="pastContent">${sourceCaption(x)}<h3>${display}</h3>
      ${opts&&past.open?`<ol>${opts}</ol>`:''}
      <button class="secondary" data-act="pastFlip">${icon(past.open?'covered':'eye',17)}${past.open?'遮住答案':'查看答案'}</button>
      ${detail}</div></div>
    </section></div>`;
}
function showVisit(pos,direction){
  const item=visits(session())[pos];
  past=item?{pos,open:!!lookup.get(item.id)?.options&&!item.skipped}:null;
  render();
  window.scrollTo(0,0);
  StudyMotion.slideIn($('main'),direction);
}
function moveQuestion(action){
  if(!exercising()||$('dialog').open)return;
  if(st.date!==day())return go('today');
  $('notice').classList?.remove('show');
  const s=session(),list=visits(s),prev=action==='previous';
  if(past){
    const pos=past.pos+(prev?-1:1);
    if(pos>=0)showVisit(pos,action);
    return;
  }
  const id=s.queue[s.index];
  if(prev){
    if(!list.length)return;
    const prior=list[list.length-1];
    const at=prior.skipped?s.queue.indexOf(prior.id,s.index+1):-1;
    // A right swipe immediately after skipping restores the editable draft.
    if(id&&at>=0&&s.pick===null){
      stashDraft(s);
      s.queue.splice(s.index,0,...s.queue.splice(at,1));
      list.pop();
    }else return showVisit(list.length-1,action);
  }else if(!id)return;
  else if(s.pick!==null)completeTurn(s);
  else{
    if(s.index+1>=s.queue.length)return toast('本轮只剩这一题了');
    stashDraft(s);
    s.trail=list.filter(item=>!(item.skipped&&item.id===id));
    s.trail.push({id,skipped:true});
    s.queue.push(...s.queue.splice(s.index,1));
    toast('已跳过，本轮稍后再练');
  }
  render('next');
  StudyMotion.slideIn($('main'),action);
}
// Freeze the selected IDs: later answers can change today's ratings while we practice.
function startReplay(ids,label){
  if(!ids.length)return;
  redoSet={...Schedule.round([...new Set(ids)]),label};
  go('redo');
}
function retryFromRecap(x){
  if(!x)return;
  startReplay([x.id],'单题重练');
}
function redoExercise(){
  const s=session(),x=current();
  const remembered=x?0:s.ids.filter(id=>s.marked[id]===2).length;
  return `<div class="exercise runPage"><section class="paper work">
    <div class="row runBar"><button class="small-link" data-act="go" data-val="recap">${icon('back',18)}返回回顾</button><b>${esc(s.label)}</b></div>
    ${x?`<div class="cardBody"><div class="row">${tags(x)}${bookmark(x)}</div>
      ${x.options?choices(x,s):front(x,s)}${turnTrack(s)}</div>`:
      `<div class="empty done"><div class="bigIcon">${icon('check',36)}</div><h3>重练完成</h3>
      <p>共 ${s.ids.length} 题，答对或记住了 ${remembered} 题</p>
      <button class="primary" data-act="go" data-val="recap">返回回顾</button>${historyLink(s)}</div>`}
    </section></div>`;
}
