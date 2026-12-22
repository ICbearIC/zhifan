'use strict';
// Exercise buttons share the navigation lens's WebGL context. Text and icons stay
// native and selectable by accessibility services, above a non-interactive surface.
(()=>{
  const main=document.getElementById('main');
  if(!main||!window.MutationObserver||!window.matchMedia)return;
  const html=document.documentElement;
  const reduce=window.matchMedia('(prefers-reduced-motion: reduce)');
  const selector=['.exercise button.reveal[data-act="flip"]','.exercise .nextBar>button[data-act="next"]',
    '.exercise .ratings>button[data-act="rate"]','.focusToday button.begin','.replayActions button[data-act="redoDay"]'].join(',');
  const enabled=()=>html.dataset.glass==='true'&&!reduce.matches;
  const live=new Map();
  let engine=null,down=null,leaving=null,wake=null,scheduled=false;
  const clamp=t=>Math.max(0,Math.min(1,t));
  const rebound=[
    {transform:'scale(.956,.865)',opacity:.81},
    {transform:'scale(1.015,1.079)',offset:.34},
    {transform:'scale(.997,.981)',offset:.64},
    {transform:'scale(1)',opacity:1}
  ];
  function bounce(button,delay=0){
    if(!enabled()||!button.animate)return;
    const unit=live.get(button);
    unit?.arrival?.cancel();
    const motion=button.animate(rebound,{duration:232,delay,easing:'cubic-bezier(.19,.61,.31,1)',fill:'backwards'});
    if(unit)unit.arrival=motion;
  }

  function attach(button){
    const canvas=document.createElement('canvas');
    const ctx=canvas.getContext('2d');
    if(!ctx)return null;
    const css=getComputedStyle(button);
    const rgb=property=>engine.resolveColor(css.getPropertyValue(property).trim()).slice(0,3);
    const color=rgb('--material'),surface=rgb('--canvas');
    const w=button.offsetWidth,h=button.offsetHeight;
    if(!w||!h)return null;
    const isRating=button.dataset.act==='rate';
    const pad=16,top=12,pressure={x:0,v:0};
    let held=false,invalid=false;
    canvas.className='actionLens';
    canvas.setAttribute('aria-hidden','true');
    button.appendChild(canvas);
    const view={
      // Handle press locally to avoid the engine's full-surface flash on dark colours.
      canvas,ctx,choices:false,dirty:true,visible:true,
      step(dt,still){
        if(still||invalid)return false;
        return StudyGlassEngine.stepSpring(pressure,held?1:0,StudyGlassEngine.SPRINGS.press,dt);
      },
      lens(){
        if(invalid||!button.isConnected)return null;
        const box=button.getBoundingClientRect();
        const push=clamp(pressure.x);
        return {
          left:-pad,top:-top,width:w+2*pad,height:h+top+28,
          unit:h/120,cx:w/2+pad,cy:h/2+top,
          hx:w/2*(1+.008*pressure.x),hy:h/2*(1+.03*pressure.x),
          radius:999,bodyX:0,bevel:41+16*push,edgeClear:.18+.18*push,
          color,surface,shadow:.095-.045*push,shadowSoftness:24,shadowOffset:9,
          strength:(isRating ? .70 : .81)+.19*push,
          tune:{rim:1.17,rimWidth:1.05,inner:.51,fresnel:.85,caustic:.72},
          pointerLight:true,cursorLight:true,
          screenX:box.left+box.width/2,screenY:box.top+box.height/2
        };
      },
      drawn(){if(!invalid)button.dataset.lit='';},
      lost(){invalid=true;delete button.dataset.lit;canvas.hidden=true;}
    };
    engine.add(view);
    return {
      w,h,canvas,
      press(value){
        if(invalid)return;
        held=value;view.dirty=true;engine.wake();
      },
      remove(){
        invalid=true;
        engine.remove(view);canvas.remove();delete button.dataset.lit;
        this.arrival?.cancel();
      }
    };
  }
  // When the next question needs no buttons, only a short, non-clickable glint
  // remains. Never delay, intercept or redispatch the app's click to play a spring.
  function fadeOut({rect,fill}){
    if(!enabled()||!rect.width||!document.body.animate)return;
    wake?.remove();
    const el=document.createElement('div');
    el.className='actionWake';
    el.setAttribute('aria-hidden','true');
    Object.assign(el.style,{left:rect.left+'px',top:rect.top+'px',width:rect.width+'px',height:rect.height+'px',backgroundColor:fill});
    document.body.appendChild(el);wake=el;
    const motion=el.animate([{transform:'scale(.96,.85)',opacity:.55},
      {transform:'scale(1.01,1.07)',opacity:.28,offset:.42},
      {transform:'scale(.99,.93)',opacity:0}],{duration:182,easing:'ease-out'});
    motion.onfinish=motion.oncancel=()=>{el.remove();if(wake===el)wake=null;};
  }

  function reconcile(force=false){
    const on=enabled();
    const buttons=on?[...main.querySelectorAll(selector)]:[];
    const old=leaving;
    leaving=null;
    if(!on||force){release();wake?.remove();wake=null;}
    for(const [button,unit] of live){
      if(force||!on||!button.isConnected||!buttons.includes(button)||
          button.offsetWidth!==unit.w||button.offsetHeight!==unit.h){
        unit.remove();live.delete(button);
      }
    }
    if(down&&!down.button.isConnected)release();
    if(!on)return;
    if(buttons.length&&typeof StudyGlassEngine!=='undefined'&&window.WebGL2RenderingContext){
      try{
        engine=StudyGlassEngine.getGlassEngine();
        if(engine)for(const button of buttons)if(!live.has(button)){
          const unit=attach(button);
          if(unit)live.set(button,unit);
        }
      }catch{/* The CSS surfaces are usable even if WebGL initialization fails. */}
    }
    if(!force&&old&&!old.button.isConnected&&main.querySelector('.exercise')){
      if(!buttons.length)fadeOut(old);
      else for(const b of buttons){
        const r=b.getBoundingClientRect();
        const lag=Math.min(24,Math.abs(old.x-r.left-r.width/2)*.12);
        bounce(b,lag);
      }
    }
  }
  function release(event){
    if(!down||(event?.pointerId!=null&&event.pointerId!==down.id))return;
    const {button}=down;
    down=null;
    delete button.dataset.pressed;
    live.get(button)?.press(false);
    if(button.isConnected&&event&&enabled())bounce(button);
  }
  function match(e){
    const button=e.target.closest?.(selector);
    return button&&!button.disabled&&enabled()?button:null;
  }
  main.addEventListener('pointerdown',e=>{
    const button=match(e);
    if(!button||e.button!==0||!e.isPrimary)return;
    release();
    const rect=button.getBoundingClientRect();
    down={button,id:e.pointerId,rect};
    live.get(button)?.arrival?.cancel();
    button.style.setProperty('--touch-x',100*clamp((e.clientX-rect.left)/rect.width)+'%');
    button.dataset.pressed='';
    live.get(button)?.press(true);
  },{capture:true,passive:true});
  for(const name of ['pointercancel','pointerup'])window.addEventListener(name,release,{capture:true,passive:true});
  window.addEventListener('blur',()=>release());
  document.addEventListener('visibilitychange',()=>{if(document.hidden)release();});
  main.addEventListener('click',e=>{
    const button=match(e);
    if(!button||!button.closest('.exercise'))return;
    const rect=button.getBoundingClientRect();
    const ticket=leaving={button,rect,x:e.detail?e.clientX:rect.left+rect.width/2,fill:getComputedStyle(button).getPropertyValue('--material')};
    // A cancelled click must never cause an unrelated future update to bounce.
    window.setTimeout(()=>{if(leaving===ticket)leaving=null;},0);
  },{capture:true,passive:true});
  function scheduleResize(){
    if(scheduled)return;
    scheduled=true;
    window.requestAnimationFrame(()=>{scheduled=false;reconcile();});
  }
  const watcher=new MutationObserver(records=>{
    // Ignore canvas insertions and isolated changes such as individual blank text.
    if(records.some(r=>[...r.addedNodes,...r.removedNodes].some(n=>
      n.nodeType===1&&n.localName!=='canvas'&&(n.matches(selector)||n.querySelector('button')))))reconcile();
  });
  watcher.observe(main,{subtree:true,childList:true});
  new MutationObserver(()=>reconcile(true)).observe(html,{attributes:true,attributeFilter:['data-theme','data-glass']});
  reduce.addEventListener?.('change',()=>reconcile(true));
  window.addEventListener('resize',scheduleResize);
  if(window.requestIdleCallback)window.requestIdleCallback(()=>reconcile(),{timeout:750});
  else window.setTimeout(()=>reconcile(),50);
})();
