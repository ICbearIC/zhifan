'use strict';
// Motion is a progressive enhancement. A user action always commits immediately.
const StudyMotion=(()=>{
  const pages=['today','cards','run','me','library','saved','recap','redo','stats'];
  const compact=()=>!!window.matchMedia?.('(max-width: 820px), (pointer: coarse)').matches;
  const enabled=()=>compact()&&!window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const easing='cubic-bezier(.2,.75,.25,1)';
  const players=new WeakMap();
  let scrollingToAnswer=false;
  function play(el,frames,duration=170){
    if(!el?.animate||!enabled())return;
    players.get(el)?.cancel();
    players.set(el,el.animate(frames,{duration,easing}));
  }
  function arrive(el,x=0,y=0,ms=170){
    play(el,[{opacity:.35,transform:`translate3d(${x}px,${y}px,0)`},{opacity:1,transform:'none'}],ms);
  }
  function pop(el){
    play(el,[{transform:'scale(.75)',opacity:.5},{transform:'scale(1.08)',opacity:1,offset:.65},{transform:'scale(1)'}],180);
  }
  function navigate(root,from,to){
    scrollingToAnswer=false;
    if(from===to||!enabled())return;
    const direction=from==='run'?-1:to==='run'?1:Math.sign(pages.indexOf(to)-pages.indexOf(from));
    // Don't composite the whole (potentially very long) library on tab changes.
    // Never transform an ancestor of the fixed answer controls.
    const panel=root.querySelector('.taskPanel,.work h3,.profileHeading,.search,.stats .page');
    if(from==='me'||to==='me'){
      play(panel,[{opacity:.72,transform:`translate3d(${6*direction}px,0,0)`},{opacity:1,transform:'none'}],125);
    }else arrive(panel,12*direction,0,185);
  }
  function turn(root,previous,kind){
    if(!compact())return;
    const work=root.querySelector('.work');
    if(!work)return;
    // Never carry the reading position of a long solution into the next question.
    const bounds=work.getBoundingClientRect();
    if(bounds.top<0 || bounds.top>window.innerHeight*.54){
      window.scrollTo(0,Math.max(0,window.scrollY+bounds.top-12));
    }else if(scrollingToAnswer){
      // A quick second tap can arrive while the last answer is still scrolling.
      window.scrollTo(0,window.scrollY);
    }
    scrollingToAnswer=false;
    if(!enabled())return;
    const face=work.querySelector('.front h3,.quiz h3,.answer h3');
    if(face)arrive(face,kind==='mode'?0:14,kind==='mode'?7:0,185);
    else{
      arrive(work.querySelector('.done'),0,10,200);
      pop(work.querySelector('.bigIcon'));
    }
    const line=work.querySelector('.lineTrack i');
    const pct=line&&parseFloat(line.style.width);
    if(pct&&previous>0)play(line,[{transform:'scaleX('+previous/pct+')'},{transform:'scaleX(1)'}],205);
    const filled=work.querySelectorAll('.segments i.blue');
    if(filled.length)play(filled[filled.length-1],[{transform:'scaleX(.15)'},{transform:'scaleX(1)'}],170);
  }
  function reveal(el){
    if(!el||!enabled())return;
    // Keep text legible while the answer settles in, even for long definitions.
    arrive(el.querySelector('strong')||el.querySelector('h3'),0,8,180);
    arrive(el.querySelector('.ratings'),0,5,165);
  }
  function mark(el){
    play(el,[{opacity:.15,backgroundColor:'#ffdf81'},{opacity:1}],170);
  }
  let celebration=null;
  function clearCelebration(){
    if(!celebration)return;
    const {layer,flights}=celebration;
    celebration=null;
    for(const flight of flights)flight.cancel();
    layer.remove();
  }
  // Both answer types use the viewport. A rating can advance the card immediately.
  function celebrate(){
    clearCelebration();
    if(typeof window==='undefined'||typeof document==='undefined'||!document.body?.appendChild||
        document.hidden||window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)return;
    const layer=document.createElement('div');
    const w=window.innerWidth,h=window.innerHeight;
    if(!layer.animate||!w||!h)return;
    const colors=['#2775ff','#00bc95','#ffb308','#9961ff','#ff526b','#12b6ec','#ff742f'];
    const star='clip-path:polygon(50% 0,63% 35%,100% 50%,63% 65%,50% 100%,37% 65%,0 50%,37% 35%)';
    const flights=[];
    celebration={layer,flights};
    layer.setAttribute('aria-hidden','true');
    layer.style.cssText='position:fixed;inset:0;overflow:hidden;contain:strict;pointer-events:none;z-index:60';
    const size=Math.max(.86,Math.min(1.32,Math.min(w,h)/390));
    const random=(min,max)=>min+Math.random()*(max-min);
    function send(x,y,width,height,color,shape,frames,delay,duration){
      const bit=document.createElement('i');
      bit.style.cssText=`position:absolute;left:${x}px;top:${y}px;width:${width*size}px;height:${height*size}px;background:${color};${shape}`;
      layer.appendChild(bit);
      flights.push(bit.animate(frames,{delay,duration,fill:'both'}));
    }
    const key=(offset,x,y,angle,sx,sy,opacity)=>({
      offset,opacity,transform:`translate3d(${x}px,${y}px,0) rotate(${angle}deg) scale(${sx},${sy})`
    });
    // Two fans of tumbling confetti. Sample ballistic arcs once, then let the
    // compositor play them without measuring layout or scheduling JS each frame.
    for(const side of [-1,1]){
      for(let i=0;i<23;i++){
        const x=side===1?-6:w-2,y=h*random(.79,.93);
        const reach=side*w*(.10+(i/22)*.66+random(-.04,.04));
        const rise=h*random(.36,.84);
        const rotation=side*random(240,700);
        const sparkle=i%6===0,dot=i%6===3;
        const width=sparkle?16:dot?8:random(6,9);
        const frames=Array.from({length:13},(_,j)=>{
          const t=j/12,u=t/.45;
          const dx=reach*(1-(1-t)**1.55),dy=rise*(u*u-2*u);
          const flip=sparkle||dot?1:.22+.78*Math.abs(Math.cos(t*10+i));
          return key(t,dx,dy,rotation*t,flip,1,Math.min(.96,t*18,(1-t)*3.2));
        });
        send(x,y,width,sparkle||dot?width:random(12,21),colors[(i+(side>0?0:3))%colors.length],
          sparkle?star:dot?'border-radius:50%':'border-radius:2px',
          frames,random(0,128),random(980,1380));
      }
    }
    // Bursts at different heights and times keep the central reading area clear.
    const bursts=[[.20,.24,110],[.81,.34,235],[.52,.16,385]];
    bursts.forEach(([fx,fy,start],group)=>{
      const x=w*fx,y=h*fy,r=Math.min(w*.27,h*.19);
      const color=colors[[0,4,2][group]];
      for(let i=0;i<16;i++){
        const a=Math.PI*2*i/16+group*.32;
        const reach=r*random(.78,1.22),streak=i%2===0;
        const dx=Math.cos(a)*reach,dy=Math.sin(a)*reach;
        const angle=a*180/Math.PI;
        const fly=(t,out,drop,scale,opacity)=>key(t,dx*out,dy*out+drop,
          angle+(streak?0:120*t),scale,streak?1:scale,opacity);
        send(x,y,streak?23:14,streak?4:14,streak?color:colors[(group+i)%colors.length],
          streak?'border-radius:4px':star,[
            fly(0,0,0,.06,0),fly(.12,.32,0,1,1),fly(.35,.72,2,.9,.95),
            fly(.65,.94,10,.53,.8),fly(1,1,28,.04,0)
          ],start+random(0,32),streak?510:825);
      }
      // The final glint outlasts all other flights and owns cleanup.
      send(x-10*size,y-10*size,20,20,'#ffbb19',star,[
        key(0,0,0,0,.1,.1,0),key(.12,0,0,25,1.5,1.5,1),
        key(.42,0,6,75,.74,.74,.95),key(1,0,84,160,0,0,0)
      ],start,1160);
    });
    document.body.appendChild(layer);
    flights[flights.length-1].onfinish=()=>{
      if(celebration?.layer===layer)clearCelebration();
    };
  }
  function result(quiz){
    if(!compact()||!quiz)return;
    const explanation=quiz.querySelector('.explain');
    if(!explanation)return;
    const r=explanation.getBoundingClientRect();
    const visible=Math.min(108,r.height);
    const controls=quiz.querySelector('.nextBar');
    const bottom=controls?.classList?.contains('nextBar')?controls.getBoundingClientRect().top:window.innerHeight;
    const overflow=r.top+visible+12-bottom;
    scrollingToAnswer=overflow>0&&enabled()&&overflow<window.innerHeight*.6;
    if(overflow>0)window.scrollBy({top:overflow,behavior:scrollingToAnswer?'smooth':'auto'});
    arrive(explanation,0,6,160);
    for(const icon of quiz.querySelectorAll('.options button svg'))pop(icon);
  }
  function zoom(btn,event){
    const image=btn.querySelector('img'),viewport=btn.parentElement;
    if(!image?.naturalWidth||!viewport)return;
    const a=image.getBoundingClientRect();
    // Capture the visible size, then measure the new layout without an old transform.
    players.get(image)?.cancel();
    players.delete(image);
    if(!a.width||!a.height)return;
    const point=(at,start,len)=>Math.max(0,Math.min(1,(at-start)/len));
    const fx=event.detail?point(event.clientX,a.left,a.width):.5;
    const fy=event.detail?point(event.clientY,a.top,a.height):.5;
    const enlarged=btn.classList.toggle('enlarged');
    btn.setAttribute('aria-pressed',String(enlarged));
    const b=image.getBoundingClientRect(),box=viewport.getBoundingClientRect();
    viewport.scrollLeft=enlarged?b.left-box.left+fx*b.width-viewport.clientWidth/2:0;
    viewport.scrollTop=enlarged?b.top-box.top+fy*b.height-viewport.clientHeight/2:0;
    const end=image.getBoundingClientRect();
    if(end.width&&end.height)play(image,[
      {transformOrigin:'0 0',transform:`translate(${a.left-end.left}px,${a.top-end.top}px) scale(${a.width/end.width},${a.height/end.height})`},
      {transformOrigin:'0 0',transform:'none'}
    ],200);
  }
  function slideIn(root,direction){
    if(!root?.querySelectorAll||!enabled())return;
    const x=direction==='previous'?-22:22;
    // Transform only content, never the card containing the fixed answer bar.
    for(const el of root.querySelectorAll('.cardBody h3,.cardBody .options,.cardBody .answer>strong,.cardBody .explain')){
      arrive(el,x,0,185);
    }
  }
  function bindSwipe(root,onAction){
    const doc=root?.ownerDocument;
    if(!doc)return;
    let drag=null,ignoreUntil=0;
    const excluded='button:not([data-act="pick"]):not([data-act="blank"]),a,input,select,textarea,[contenteditable],summary,dialog,.ratings,.nextBar,.photoViewport,[data-no-swipe]';
    const blocked=()=>doc.hidden||doc.getSelection?.()?.isCollapsed===false||doc.querySelector('dialog[open]');
    function cancel(){
      drag?.hint?.remove();
      drag=null;
    }
    // A small direction cue follows the drag without changing card layout.
    function cue(dx){
      const sign=Math.sign(dx),amount=Math.min(1,Math.abs(dx)/drag.limit);
      if(!drag.hint){
        const hint=drag.hint=doc.createElement('span');
        hint.setAttribute('aria-hidden','true');
        hint.style.cssText='position:fixed;z-index:24;pointer-events:none;display:grid;place-items:center;left:0;top:0;width:36px;height:36px;border-radius:50%;box-shadow:0 2px 12px #14387620';
        drag.card.appendChild(hint);
      }
      const {hint,box,y}=drag;
      if(sign!==drag.sign){
        drag.sign=sign;
        hint.innerHTML=icon(sign>0?'back':'right',21);
      }
      const left=(sign>0?box.left:box.right-36)+sign*amount*14;
      hint.style.transform='translate3d('+left+'px,'+Math.max(0,y-18)+'px,0) scale('+(.76+.24*amount)+')';
      hint.style.background=amount===1?'var(--blue)':'white';
      hint.style.color=amount===1?'white':'var(--blue)';
      hint.style.opacity=String(.35+.65*amount);
    }
    // Listen in capture phase so a second finger outside the card cancels it too.
    function start(e){
      cancel();
      ignoreUntil=0;
      if(!e.isPrimary||e.button!==0||!root.contains(e.target))return;
      const card=e.target.closest('.cardBody,.exercise .done');
      if(!card||e.target.closest(excluded)||blocked())return;
      const box=card.getBoundingClientRect();
      drag={card,box,id:e.pointerId,x:e.clientX,y:e.clientY,t:e.timeStamp,scroll:window.scrollY,
        limit:Math.max(52,Math.min(90,box.width*.16)),motion:enabled()};
    }
    function trace(e){
      if(!drag||e.pointerId!==drag.id)return;
      const dx=e.clientX-drag.x,ax=Math.abs(dx),ay=Math.abs(e.clientY-drag.y);
      const end=e.type==='pointerup',elapsed=e.timeStamp-drag.t;
      // Once native scrolling, selection or a long press wins, don't reinterpret
      // a later sideways movement as a new gesture.
      if(!drag.card.isConnected||Math.abs(window.scrollY-drag.scroll)>8||
          (!drag.locked&&elapsed>450)||elapsed>1250||ay>10&&ax<ay*1.5)return cancel();
      if(!drag.locked&&ax>=12&&ax>=1.5*ay){
        if(blocked())return cancel();
        drag.locked=true;
      }
      if(!end){
        if(drag.locked&&drag.motion)cue(dx);
        return;
      }
      const commit=drag.locked&&ax>=drag.limit&&!blocked();
      // Android can dispatch a compatibility click after a drag from an option.
      // A real new pointerdown always clears this guard, even on rapid taps.
      if(drag.locked)ignoreUntil=e.timeStamp+450;
      cancel();
      if(commit)onAction(dx>0?'previous':'forward');
    }
    function click(e){
      if(e.detail===0||e.timeStamp>=ignoreUntil||!root.contains(e.target))return;
      ignoreUntil=0;
      e.preventDefault();
      e.stopImmediatePropagation();
    }
    const listeners={pointerdown:start,pointermove:trace,pointerup:trace,pointercancel:cancel,visibilitychange:cancel,click};
    for(const [type,fn] of Object.entries(listeners))doc.addEventListener(type,fn,{capture:true,passive:type!=='click'});
    return ()=>{
      cancel();
      for(const [type,fn] of Object.entries(listeners))doc.removeEventListener(type,fn,true);
    };
  }
  return {navigate,turn,reveal,mark,result,pop,arrive,zoom,celebrate,clearCelebration,bindSwipe,slideIn};
})();
