const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const source=fs.readFileSync(path.join(__dirname,'../src/motion.js'),'utf8');

function scenario({mobile=true,reduced=false}={}){
  const events=[],scroll=[];
  const window={
    matchMedia:query=>({matches:query.includes('reduced-motion')?reduced:mobile}),
    innerHeight:740,scrollY:610,
    scrollTo(x,y){scroll.push(['to',x,y]);},
    scrollBy({top,behavior}){scroll.push(['by',top,behavior]);}
  };
  const motion=vm.runInNewContext(source+'\nStudyMotion',{window});
  const node=(props={})=>({
    animate(frames,{duration}){
      const event={frames,duration};
      events.push(event);
      return {cancel(){event.cancelled=true;}};
    },...props
  });
  const face=node(),line=node({style:{width:'40%'}});
  const work={top:70,querySelector:sel=>sel==='.lineTrack i'?line:face,
    getBoundingClientRect(){return {top:this.top};},querySelectorAll:()=>[]};
  const root={querySelector:sel=>sel==='.work'?work:face};
  const quiz={querySelector:()=>node({getBoundingClientRect:()=>({top:720,height:400})}),
    querySelectorAll:()=>[node(),node()]};
  return {motion,events,scroll,node,work,root,quiz};
}
test('连续切换栏目时取消上一段动效，返回时反向进入',()=>{
  const {motion,events,root}=scenario();
  motion.navigate(root,'cards','library');
  motion.navigate(root,'library','cards');
  motion.navigate(root,'cards','cards');
  assert.equal(events.length,2);
  assert.equal(events[0].cancelled,true);
  assert.match(events[0].frames[0].transform,/\(12px,/);
  assert.match(events[1].frames[0].transform,/\(-12px,/);
});
test('练习和我之间轻点切换，页面在底栏到位之前进入',()=>{
  const {motion,events,root}=scenario();
  motion.navigate(root,'today','me');
  motion.navigate(root,'me','today');
  assert.equal(events.length,2);
  assert.ok(events.every(x=>x.duration<=140&&x.frames[0].opacity>=.7));
  assert.match(events[0].frames[0].transform,/\(6px,/);
  assert.match(events[1].frames[0].transform,/\(-6px,/);
});
test('滚过长解析后切题，题目回到屏内，进度条从上次的比例开始',()=>{
  const {motion,events,scroll,work,root}=scenario();
  work.top=-480;
  motion.turn(root,30,'next');
  assert.deepEqual(scroll,[['to',0,118]]);
  assert.equal(events[1].frames[0].transform,'scaleX(0.75)');
  assert.ok(events.every(e=>e.duration<=210));
});
test('选择题先露出判分，立即切题会打断滚动',()=>{
  const {motion,events,scroll,quiz,root}=scenario();
  motion.result(quiz);
  assert.deepEqual(scroll,[['by',100,'smooth']]);
  assert.equal(events.length,3);
  motion.turn(root,20,'next');
  assert.deepEqual(scroll[1],['to',0,610]);
});
test('长解析预留固定按钮与导航的高度，避免被底栏盖住',()=>{
  const {motion,scroll,node,quiz}=scenario();
  const controls={classList:{contains:key=>key==='nextBar'},getBoundingClientRect:()=>({top:606})};
  quiz.querySelector=sel=>sel==='.nextBar'?controls:node({getBoundingClientRect:()=>({top:645,height:1800})});
  motion.result(quiz);
  assert.deepEqual(scroll,[['by',159,'smooth']]);
});
test('减少动效时保留阅读定位，桌面宽屏不接管滚动',()=>{
  for(const mobile of [true,false]){
    const {motion,events,scroll,work,quiz,root,node}=scenario({mobile,reduced:mobile});
    motion.result(quiz);
    work.top=-800;
    motion.turn(root,30,'next');
    motion.navigate(root,'today','run');
    motion.reveal(node());
    motion.pop(node());
    motion.mark(node());
    assert.equal(events.length,0);
    assert.deepEqual(scroll,mobile?[['by',100,'auto'],['to',0,0]]:[]);
  }
});
test('课堂照片以点击位置为中心放大，连续点击立即还原',()=>{
  const {motion,events,node}=scenario();
  const viewport={clientWidth:320,clientHeight:240,getBoundingClientRect:()=>({left:0,top:0})};
  let enlarged=false,pressed;
  const img=node({naturalWidth:1280,getBoundingClientRect:()=>({
    left:-(viewport.scrollLeft||0),top:-(viewport.scrollTop||0),
    width:enlarged?960:320,height:enlarged?720:240
  })});
  const button={querySelector:()=>img,parentElement:viewport,classList:{toggle:()=>enlarged=!enlarged},
    setAttribute(key,value){if(key==='aria-pressed')pressed=value;}};
  motion.zoom(button,{detail:1,clientX:240,clientY:120});
  assert.equal(pressed,'true');
  assert.deepEqual([viewport.scrollLeft,viewport.scrollTop],[560,240]);
  motion.zoom(button,{detail:0});
  assert.equal(pressed,'false');
  assert.deepEqual([viewport.scrollLeft,viewport.scrollTop],[0,0]);
  assert.ok(events[0].cancelled);
});

function rewardScene(reduced=false){
  const layers=[];
  const window={innerWidth:390,innerHeight:760,matchMedia:query=>({matches:reduced&&query.includes('reduced-motion')})};
  const document={
    body:{appendChild(layer){layers.push(layer);}},
    createElement(){return {
      style:{},children:[],
      setAttribute(name,val){this[name]=val;},
      appendChild(child){this.children.push(child);},
      remove(){layers.splice(layers.indexOf(this),1);},
      animate(frames,timing){
        this.flight={frames,...timing,cancel(){this.cancelled=true;}};
        return this.flight;
      }
    };}
  };
  return {motion:vm.runInNewContext(source+'\nStudyMotion',{window,document}),layers,document,window};
}
test('全屏礼花从底部两角发射，上方多处绽放，短暂显示且不拦截手势',()=>{
  const {motion,layers,window:{innerWidth:w,innerHeight:h}}=rewardScene();
  motion.celebrate();
  const layer=layers[0];
  assert.equal(layer['aria-hidden'],'true');
  assert.match(layer.style.cssText,/position:fixed/);
  assert.match(layer.style.cssText,/pointer-events:none/);
  assert.ok(layer.children.length>=60&&layer.children.length<=110);
  assert.ok(layer.children.some(bit=>bit.style.cssText.includes('clip-path:polygon')));
  const origins=[];
  for(const {style,flight} of layer.children){
    const x=parseFloat(style.left??style.cssText.match(/left:\s*(-?[\d.]+)px/)?.[1]);
    const y=parseFloat(style.top??style.cssText.match(/top:\s*(-?[\d.]+)px/)?.[1]);
    assert.ok(Number.isFinite(x)&&Number.isFinite(y));
    origins.push({x,y});
    assert.ok(flight.duration>0&&flight.duration+(flight.delay??0)<=1600);
    assert.equal(flight.frames.at(-1).opacity,0);
  }
  const upper=origins.filter(({y})=>y<h*.6).map(({x})=>x);
  assert.ok(Math.max(...upper)-Math.min(...upper)>w*.22,'上方至少有两处不同的礼花');
  assert.ok(origins.some(({x,y})=>x<w*.25&&y>h*.65),'左下角发射彩带');
  assert.ok(origins.some(({x,y})=>x>w*.75&&y>h*.65),'右下角发射彩带');
});
test('连续答对只保留最新礼花，过期回调不误删，结束和手动退出都能清理',()=>{
  const {motion,layers}=rewardScene();
  motion.celebrate();
  const layer=layers[0];
  const done=layer.children.at(-1).flight.onfinish;
  motion.celebrate();
  assert.equal(layers.length,1);
  assert.notEqual(layer,layers[0]);
  assert.ok(layer.children.every(bit=>bit.flight.cancelled));
  done();
  assert.equal(layers.length,1);
  layers[0].children.at(-1).flight.onfinish();
  assert.equal(layers.length,0);
  motion.celebrate();
  motion.clearCelebration();
  motion.clearCelebration();
  assert.equal(layers.length,0);
});
test('无页面环境、页面隐藏以及减少动效时跳过礼花',()=>{
  const bare=vm.runInNewContext(source+'\nStudyMotion',{});
  bare.celebrate();
  bare.clearCelebration();
  for(const reduced of [true,false]){
    const {motion,layers,document}=rewardScene(reduced);
    document.hidden=!reduced;
    motion.celebrate();
    assert.equal(layers.length,0);
  }
});

function swipeScene(reduced=false){
  const listeners={},actions=[],hints=new Set(),animations=[];
  const window={scrollY:0,matchMedia:q=>({matches:!q.includes('reduced-motion')||reduced})};
  const document={
    addEventListener(type,fn){listeners[type]=fn;},
    removeEventListener(type){delete listeners[type];},
    getSelection(){return {isCollapsed:!this.selecting};},
    querySelector(selector){return selector==='dialog[open]'&&this.dialog;},
    createElement(){return {style:{},setAttribute(){},remove(){hints.delete(this);}};}
  };
  const card={isConnected:true,getBoundingClientRect:()=>({left:18,right:393,width:375}),appendChild:el=>hints.add(el)};
  const target={closest(selector){
    if(selector==='.cardBody,.exercise .done')return card;
    return this.excluded?this:null;
  }};
  const root={ownerDocument:document,contains:el=>el===target,
    querySelectorAll(selector){
      assert.ok(!/\.cardBody[,]|\.nextBar|\.ratings/.test(selector));
      return [{animate(frames){animations.push(frames);return {cancel(){}};}}];
    }
  };
  const motion=vm.runInNewContext(source+'\nStudyMotion',{window,document,icon:name=>name});
  const dispose=motion.bindSwipe(root,action=>actions.push(action));
  function emit(type,x=0,y=0,props={}){
    const e={target,type,pointerId:1,isPrimary:true,button:0,detail:1,clientX:x+180,clientY:y+250,
      timeStamp:type==='pointerdown'?100:200,preventDefault(){this.prevented=true;},
      stopImmediatePropagation(){this.stopped=true;},...props};
    listeners[type]?.(e);
    return e;
  }
  return {emit,document,actions,hints,dispose,target,card,window,motion,root,animations};
}
test('左右滑分别回看和前进，屏蔽拖动后的兼容点击，保留下一次正常点按',()=>{
  const {emit,actions,hints,dispose}=swipeScene();
  emit('pointerdown');emit('pointermove',92,10);
  assert.equal(hints.size,1);
  assert.equal(actions.length,0);
  emit('pointerup',101,12);
  assert.equal(hints.size,0);
  assert.deepEqual(actions,['previous']);
  const click=emit('click');
  assert.ok(click.prevented&&click.stopped);
  emit('pointerdown');emit('pointerup',-98);
  assert.deepEqual(actions,['previous','forward']);
  emit('pointerdown');emit('pointerup',4);
  assert.ok(!emit('click').prevented);
  dispose();
  emit('pointerdown');emit('pointerup',-100);
  assert.equal(actions.length,2);
});
test('短拖、折返、纵滑、长按、多指、取消、文字选择、弹窗和已替换卡片不切题',()=>{
  const {emit,document,actions,hints,target,card,window}=swipeScene();
  emit('pointerdown');emit('pointerup',26);
  emit('pointerdown');emit('pointermove',90);emit('pointerup',7);
  emit('pointerdown');emit('pointermove',6,30);emit('pointerup',132,40);
  emit('pointerdown');emit('pointerup',115,2,{timeStamp:750});
  emit('pointerdown');emit('pointermove',77);
  emit('pointerdown',0,0,{isPrimary:false,target:{},pointerId:2});emit('pointerup',103);
  emit('pointerdown');emit('pointermove',93);emit('pointercancel');emit('pointerup',139);
  emit('pointerdown');document.selecting=true;emit('pointerup',93);document.selecting=false;
  emit('pointerdown');emit('pointermove',90);document.dialog=true;emit('pointerup',105);document.dialog=false;
  target.excluded=true;emit('pointerdown');emit('pointerup',105);target.excluded=false;
  emit('pointerdown');window.scrollY=40;emit('pointerup',105);
  emit('pointerdown');card.isConnected=false;emit('pointerup',105);
  assert.equal(hints.size,0);
  assert.deepEqual(actions,[]);
});
test('内容按方向滑入，减少动态效果时仍能滑题且没有位移或跟手箭头',()=>{
  for(const reduced of [false,true]){
    const {emit,motion,root,hints,actions,animations}=swipeScene(reduced);
    emit('pointerdown');emit('pointermove',-92);
    assert.equal(hints.size,reduced?0:1);
    emit('pointerup',-103);
    assert.deepEqual(actions,['forward']);
    motion.slideIn(root,'previous');motion.slideIn(root,'forward');
    if(reduced)assert.equal(animations.length,0);
    else{
      assert.match(animations[0][0].transform,/\(-22px,/);
      assert.match(animations[1][0].transform,/\(22px,/);
    }
  }
});
