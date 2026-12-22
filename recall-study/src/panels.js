'use strict';
// The panel edge and its contents travel separately. Keep the native dialog,
// summary, keyboard and focus handling, including on older Android WebViews.
window.StudyPanels=(()=>{
  const motionOK=()=>typeof window.matchMedia==='function'&&
    !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const glass=()=>document.documentElement?.dataset.glass==='true';
  const active=new WeakMap();
  function fold(event){
    const summary=event.target.closest?.('summary');
    const box=summary?.parentElement;
    if(!box?.matches('details.task,article>details')||event.defaultPrevented||
        event.target.closest('button,a,input,textarea,select')||!glass()||!motionOK()||!box.animate)return;
    const content=summary.nextElementSibling;
    // A details block can contain other independent disclosures. Only take over
    // our two known layouts. Native expansion remains the no-motion fallback.
    if(!content?.matches('.taskQuestions,.detail')||!summary.offsetHeight)return;
    event.preventDefault();
    const current=active.get(box);
    if(current){
      // Reverse in place, without measuring, restarting the glow or snapping
      // the list to full height for a frame during a second tap.
      current.opening=!current.opening;
      box.dataset.folding=current.opening?'open':'close';
      if(!current.size.currentTime)return current.settle();
      current.size.reverse();
      current.light.reverse();
      return;
    }
    const opening=!box.open;
    const header=summary.getBoundingClientRect().height;
    box.open=true;
    const expanded=box.getBoundingClientRect().height;
    if(expanded<=header){box.open=opening;return;}

    // Measure the fractional, natural endpoints once. List text is never
    // transformed. Only the crop and a small, independently composited rim move.
    const duration=Math.round(Math.min(405,265+(expanded-header)*.135)*(opening?1:.83));
    const rim=document.createElement('i');
    rim.className='foldGlow';
    rim.setAttribute('aria-hidden','true');
    rim.style.top=header+'px';
    box.dataset.folding=opening?'open':'close';
    box.appendChild(rim);
    const options={duration,fill:'both'};
    const frames=[{height:header+'px'},{height:expanded+'px'}];
    const size=box.animate(opening?frames:frames.reverse(),{
      ...options,easing:opening?'cubic-bezier(.29,.13,.22,1)':'cubic-bezier(.32,.02,.32,1)'
    });
    const light=rim.animate([{opacity:0},{opacity:1,offset:.24},{opacity:.69,offset:.52},{opacity:0,offset:.94},{opacity:0}],
      {...options,direction:opening?'normal':'reverse'});
    const move={opening,size,light,settle};
    active.set(box,move);
    function settle(){
      if(active.get(box)!==move)return;
      active.delete(box);
      // Commit the native state before releasing the filled last frame.
      box.open=move.opening;
      size.onfinish=size.oncancel=null;
      size.cancel();
      light.cancel();
      rim.remove();
      delete box.dataset.folding;
    }
    size.onfinish=()=>{
      if(!size.pending&&size.playState==='finished')settle();
    };
    size.oncancel=settle;
  }

  function illuminate(el,opening=true){
    if(!el||!glass()||!motionOK()||!el.animate)return;
    // This empty layer is never a parent of the viewport-fixed answer controls.
    el.querySelector(':scope > .frameLight')?.remove();
    const light=document.createElement('i');
    light.className='frameLight';
    light.setAttribute('aria-hidden','true');
    el.appendChild(light);
    const arc='18px 55% 55% 18px / 18px 50% 50% 18px';
    const clear=getComputedStyle(el).borderRadius;
    const frames=[
      {borderRadius:arc,opacity:0,transform:'scaleX(.64)'},
      {borderRadius:'18px 21% 21% 18px / 18px 36% 36% 18px',opacity:.69,transform:'scaleX(.91)',offset:.17},
      {borderRadius:clear,opacity:.91,transform:'scaleX(1)',offset:.44},
      {borderRadius:clear,opacity:0,transform:'scaleX(1)'}
    ];
    const anim=light.animate(frames,{duration:opening?278:214,direction:opening?'normal':'reverse',
      easing:opening?'ease-out':'ease-in'});
    anim.onfinish=anim.oncancel=()=>light.remove();
  }

  function bind(dialog){
    if(!dialog?.addEventListener||!window.MutationObserver)return;
    let timer;
    function clear(){
      clearTimeout(timer);
      if(dialog.hasAttribute('data-fold-away')){
        dialog.removeAttribute('data-fold-away');
        dialog.inert=false;
      }
    }
    // close() still commits immediately. Keep only the inert painted surface for
    // the exit, independent of support for CSS discrete display transitions.
    new MutationObserver(()=>{
      clear();
      if(dialog.open||!glass()||!motionOK()||!dialog.animate)return;
      dialog.inert=true;
      dialog.setAttribute('data-fold-away','');
      timer=window.setTimeout(clear,265);
    }).observe(dialog,{attributes:true,attributeFilter:['open']});
    dialog.addEventListener('animationend',event=>{
      if(!dialog.open&&event.target===dialog&&event.animationName==='rimOut')clear();
    });
  }
  if(typeof document!=='undefined'&&document.documentElement?.addEventListener){
    document.documentElement.addEventListener('click',fold);
    bind(document.getElementById('dialog'));
  }
  return {illuminate};
})();
