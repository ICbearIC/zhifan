'use strict';
// Adapter for the MIT Liquid Glass UI engine. Only the two navigation labels
// and glyphs enter the texture, never the question bank or a screenshot.
function mountNavLens(bar,engine){
  const {SPRINGS,stepSpring}=StudyGlassEngine;
  // Match #bar:before's 216 ms fallback. Keep the original springs under the finger.
  const slide={omega:24,zeta:.87},settle={omega:54,zeta:1};
  const canvas=document.createElement('canvas');
  const ctx=canvas.getContext('2d');
  if(!ctx)return null;
  canvas.className='navLens';
  canvas.setAttribute('aria-hidden','true');
  bar.appendChild(canvas);
  const x={x:0,v:0},open={x:0,v:0};
  let target=0,held=false,active=false,box,cell,pad,origin,
      surface,track,tint,ink,accent,labels,painted=false;
  const padX=16,padY=19;
  const clamp=n=>Math.max(0,Math.min(1,n));
  const side=()=>bar.dataset.active==='me'?1:0;
  function measure(){
    box=bar.getBoundingClientRect();
    const buttons=[...bar.querySelectorAll('button[data-act="tab"]')];
    cell=buttons[0].getBoundingClientRect();
    pad=(box.width-cell.width*2)/2;
    origin=pad+cell.width/2;
    const style=getComputedStyle(bar);
    ink=style.getPropertyValue('--navy').trim();
    accent=style.getPropertyValue('--blue').trim();
    const rgb=name=>engine.resolveColor(style.getPropertyValue(name).trim()).slice(0,3);
    surface=rgb('--canvas');
    track=rgb('--surface');
    tint=rgb('--track');
    labels=buttons.map(button=>{
      const svg=button.querySelector('svg'),iconBox=svg.getBoundingClientRect();
      const text=button.lastChild,range=document.createRange();
      range.selectNodeContents(text);
      const rect=range.getBoundingClientRect(),font=getComputedStyle(button);
      const glyphs=Array.from(svg.children,g=>{
        const path=new Path2D(g.getAttribute('d')||'');
        if(g.localName==='circle')path.arc(+g.getAttribute('cx'),+g.getAttribute('cy'),+g.getAttribute('r'),0,Math.PI*2);
        return {path,spine:g.classList.contains('spine')};
      });
      return {glyphs,iconBox,rect,text:text.textContent,font:font.fontSize+' '+font.fontFamily};
    });
    painted=false;
  }
  function paintLabel(layer,label,selected){
    const {glyphs,iconBox:r,rect:t,font,text}=label;
    const color=selected?accent:ink;
    layer.save();
    layer.translate(r.left-box.left+padX,r.top-box.top+padY);
    layer.scale(r.width/24,r.height/24);
    layer.lineCap=layer.lineJoin='round';
    layer.lineWidth=selected?1.4:1.65;
    for(const {path,spine} of glyphs){
      layer.fillStyle=color;
      layer.strokeStyle=spine&&selected?(document.documentElement.dataset.theme==='night'?'#1c1c1e':'#fff'):color;
      if(selected&&!spine)layer.fill(path);
      layer.stroke(path);
    }
    layer.restore();
    layer.fillStyle=color;
    layer.font=(selected?'580 ':'520 ')+font;
    layer.textAlign='center';layer.textBaseline='alphabetic';
    const metrics=layer.measureText(text);
    const ascent=metrics.fontBoundingBoxAscent??metrics.actualBoundingBoxAscent;
    const descent=metrics.fontBoundingBoxDescent??metrics.actualBoundingBoxDescent;
    layer.fillText(text,t.left-box.left+padX+t.width/2,t.top-box.top+padY+(t.height+ascent-descent)/2);
  }
  function paint(back,front){
    if(painted)return false;
    back.fillStyle='rgb('+track.map(n=>Math.round(n*255)).join(',')+')';
    back.fillRect(padX,padY,box.width,box.height);
    for(const label of labels){
      paintLabel(back,label,true);
      paintLabel(front,label,true);
    }
    painted=true;
  }
  function stop(){
    held=active=false;
    delete bar.dataset.lens;
    x.v=open.x=open.v=0;
    target=side();
    view.dirty=true;
  }
  function start(){
    if(active)return;
    measure();
    x.x=target*cell.width;
    active=true;
    view.dirty=true;
  }
  const view={
    canvas,ctx,dirty:false,visible:true,
    step(dt,still){
      if(!active)return false;
      if(still||document.hidden){stop();return false;}
      const destination=target*cell.width;
      // A second tap redirects the lens from its current position immediately.
      if(!held&&x.v*(destination-x.x)<0)x.v=0;
      const travel=stepSpring(x,destination,held?SPRINGS.drag:slide,dt);
      const remaining=Math.abs(destination-x.x)/Math.max(1,cell.width);
      // Let the magnification recede during transit, without a second flash at rest.
      const lift=held?1:clamp((remaining-.1)*2);
      const spring=stepSpring(open,lift,held?SPRINGS.press:settle,dt);
      if(!held&&remaining<.003&&Math.abs(open.x)<.018){stop();return false;}
      return travel||spring;
    },
    lens(){
      if(!active)return null;
      const p=clamp(open.x),s=Math.min(1.12,Math.max(-.08,open.x));
      const cx=origin+x.x,cy=box.height/2;
      return {
        left:-padX,top:-padY,width:Math.ceil(box.width)+2*padX,height:box.height+padY+46,
        unit:cell.height/80,cx:cx+padX,cy:cy+padY,
        hx:cell.width*.5*(1+.12*s),hy:cell.height*.5*(1+.35*s),
        radius:999,bodyX:0,bevel:33.6+22.2*p,
        shadow:.07+.06*p,shadowSoftness:18+12*p,shadowOffset:9+10*p,
        strength:p,color:tint,surface,edgeClear:0,
        // Our icon sits above a second line of text. Leave both outside the
        // folded part of the rim when held, even on a 46 px landscape track.
        refraction:{paint,refract:(6+11*p)*.9*(.06+.94*p),magnify:.105*p,dispersion:.11*p,
          blurCenter:4-3.65*p,blurEdge:4-1.8*p,frost:1-p},
        cursorLight:true,pointerLight:true,screenX:box.left+cx,screenY:box.top+cy
      };
    },
    drawn(){if(active)bar.dataset.lens='';},
    lost(){stop();canvas.hidden=true;bar.dataset.renderer='css';}
  };
  target=side();
  engine.add(view);
  bar.dataset.renderer='webgl2';
  return {
    press(){start();held=true;engine.wake();},
    drag(position){start();held=true;target=clamp(position);engine.wake();},
    release(){held=false;target=side();engine.wake();},
    select(){
      if(held||target===side())return;
      start();target=side();engine.wake();
    },
    reset(){stop();engine.wake();},
    detach(){stop();engine.remove(view);canvas.remove();delete bar.dataset.renderer;}
  };
}
