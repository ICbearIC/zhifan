'use strict';
// One static field per capsule size. The backdrop itself is sampled by the browser,
// so moving content can refract without capturing the screen or re-drawing the page.
(()=>{
  const bar=document.getElementById('bar');
  if(!bar?.addEventListener||!window.CSS?.supports?.('backdrop-filter','blur(2px)'))return;
  const root=document.documentElement;
  const on=()=>root.dataset.glass==='true';
  const reduced=()=>window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
  let size='',defs;
  function optics(){
    if(!on()||!CSS.supports('backdrop-filter','blur(6px) url("#studyRefraction")'))return;
    const w=bar.offsetWidth,h=bar.offsetHeight,r=h/2;
    if(!w||!h||w>640||h>160||size===w+'x'+h)return;
    const canvas=document.createElement('canvas');
    canvas.width=w;canvas.height=h;
    const ctx=canvas.getContext('2d');
    if(!ctx)return;
    const field=ctx.createImageData(w,h),pixels=field.data;
    // Distance from the capsule centreline and the inward normal of its rounded rim.
    // A flat centre avoids doubling the text, the outer 12px bend the background.
    for(let y=0,i=0;y<h;y++)for(let x=0;x<w;x++,i+=4){
      const dx=x+.5-Math.min(w-r,Math.max(r,x+.5)),dy=y+.5-r;
      const d=Math.hypot(dx,dy),edge=Math.max(0,r-d);
      const slope=Math.pow(Math.max(0,1-edge/12),2);
      const gain=119*slope/(d||1);
      pixels[i]=128-dx*gain;pixels[i+1]=128-dy*gain;pixels[i+3]=255;
    }
    ctx.putImageData(field,0,0);
    if(!defs){
      defs=document.createElementNS('http://www.w3.org/2000/svg','svg');
      defs.setAttribute('aria-hidden','true');
      defs.style.cssText='position:absolute;top:0;left:0;width:0;height:0;pointer-events:none';
      defs.innerHTML='<defs><filter id="studyRefraction" color-interpolation-filters="sRGB" x="0%" y="0%" width="100%" height="100%"><feImage preserveAspectRatio="none" x="0" y="0" width="100%" height="100%" result="field"/><feDisplacementMap in="SourceGraphic" in2="field" scale="18" xChannelSelector="R" yChannelSelector="G"/></filter></defs>';
      document.body.appendChild(defs);
    }
    const map=defs.querySelector('feImage');
    if(!map)return;
    map.setAttribute('href',canvas.toDataURL());
    // Use a separate backdrop layer for the SVG reference. Some WebViews
    // discard the entire filter chain when one of its operations is unsupported.
    bar.parentElement.style.setProperty('--optics','url("#studyRefraction")');
    size=w+'x'+h;
  }
  function refresh(){
    try{optics();}catch{bar.parentElement.style.removeProperty('--optics');}
  }
  if(window.ResizeObserver)new ResizeObserver(refresh).observe(bar);
  if(window.MutationObserver)new MutationObserver(refresh).observe(root,{attributes:true,attributeFilter:['data-glass']});
  refresh();

  let drag=null,lens=null,failed=false;
  function syncLens(){
    if(!on()||reduced()){
      lens?.detach();lens=null;
    }else if(!lens&&!failed&&typeof StudyGlassEngine!=='undefined'){
      try{
        const engine=StudyGlassEngine.getGlassEngine();
        if(engine)lens=mountNavLens(bar,engine);
      }catch{lens=null;}
      if(!lens){
        failed=true;
        bar.dataset.renderer='css';
      }
    }else lens?.reset();
    const note=document.getElementById('glassNote');
    if(note&&typeof Appearance!=='undefined')note.textContent=Appearance.glassNote();
  }
  if(window.MutationObserver){
    new MutationObserver(syncLens).observe(root,{attributes:true,attributeFilter:['data-glass','data-theme']});
    new MutationObserver(()=>lens?.select()).observe(bar,{attributes:true,attributeFilter:['data-active']});
    window.matchMedia('(prefers-reduced-motion: reduce)').addEventListener?.('change',syncLens);
    window.addEventListener('resize',()=>lens?.reset());
    if(window.requestIdleCallback)window.requestIdleCallback(syncLens,{timeout:700});
    else window.setTimeout(syncLens,50);
  }
  function move(e){
    if(!drag||drag.id!==e.pointerId)return;
    const {box}=drag,x=Math.min(1,Math.max(0,(e.clientX-box.left)/box.width));
    bar.style.setProperty('--shine',(x*100)+'%');
    if(!drag.captured&&Math.abs(e.clientX-drag.start)>8){
      try{bar.setPointerCapture(e.pointerId);drag.captured=true;}catch{return;}
    }
    if(drag.captured){
      bar.dataset.dragging='';
      lens?.drag(2*x-.5);
      bar.style.setProperty('--slide',Math.min(100,Math.max(0,200*x-50))+'%');
    }
  }
  function end(e){
    // The original child sends this event when the nav takes over its capture.
    if(e.type==='lostpointercapture'&&e.target!==bar)return;
    if(!drag||e.pointerId!==drag.id)return;
    const {box,captured}=drag;
    drag=null;
    lens?.release();
    delete bar.dataset.touch;delete bar.dataset.dragging;
    bar.style.removeProperty('--slide');bar.style.removeProperty('--shine');
    if(!captured||e.type!=='pointerup'||e.clientY<box.top-16||e.clientY>box.bottom+16||
        e.clientX<box.left-12||e.clientX>box.right+12)return;
    const pos=(e.clientX-box.left)/box.width;
    if(Math.abs(pos-.5)<.07)return;
    const tab=pos>.5?'me':'practice';
    if(tab!==bar.dataset.active)bar.querySelector('[data-val="'+tab+'"]')?.click();
  }
  bar.addEventListener('pointerdown',e=>{
    if(!on()||reduced()||e.button!==0||!e.isPrimary||!e.target.closest('button'))return;
    drag={id:e.pointerId,start:e.clientX,box:bar.getBoundingClientRect()};
    if(e.target.closest('button').dataset?.val===bar.dataset.active)lens?.press();
    bar.dataset.touch='';
    move(e);
  });
  bar.addEventListener('pointermove',move);
  for(const name of ['pointerup','pointercancel','lostpointercapture'])bar.addEventListener(name,end);
})();
