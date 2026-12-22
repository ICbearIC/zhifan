const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const code=fs.readFileSync(path.join(__dirname,'../src/glass.js'),'utf8');

function setup({glass=true,reduced=false}={}){
  const changes=[],events={},props={};
  const bar={
    dataset:{active:'practice'},getBoundingClientRect:()=>({left:0,right:200,width:200,top:700,bottom:765}),
    style:{setProperty:(key,v)=>props[key]=v,removeProperty:key=>delete props[key]},
    addEventListener:(event,fn)=>events[event]=fn,setPointerCapture(){},
    querySelector:selector=>({click:()=>changes.push(selector)})
  };
  const CSS={supports:(key,v)=>!v.includes('url(')};
  const document={getElementById:()=>bar,documentElement:{dataset:{glass:String(glass)}}};
  vm.runInNewContext(code,{document,CSS,window:{CSS,matchMedia:()=>({matches:reduced})}});
  const send=(type,x,other={})=>events[type]({type,target:{closest:()=>true},pointerId:8,isPrimary:true,
    button:0,clientX:x,clientY:735,...other});
  return {changes,send,props,bar};
}

test('底栏接管手势时忽略子按钮的失去捕获事件，松手只切换一次',()=>{
  const {send,changes,props,bar}=setup();
  send('pointerdown',45);
  send('pointermove',76);
  send('lostpointercapture',76);
  send('pointermove',145);
  assert.equal(props['--slide'],'95%');
  assert.equal(changes.length,0);
  send('pointerup',150);
  send('lostpointercapture',150,{target:bar});
  assert.deepEqual(changes,['[data-val="me"]']);
  assert.deepEqual(props,{});
});

test('轻点、拖至中线、手势取消或出界不触发额外切换',()=>{
  for(const [event,x,y] of [['pointerup',100,727],['pointercancel',160,730],['pointerup',165,530],['pointerup',30,730]]){
    const {send,changes,props}=setup();
    send('pointerdown',28);send('pointermove',x);send(event,x,{clientY:y});
    assert.equal(changes.length,0);assert.deepEqual(props,{});
  }
});

test('关闭玻璃和减少动态效果时不添加拖动反馈',()=>{
  for(const mode of [{glass:false},{reduced:true}]){
    const {send,changes,props}=setup(mode);
    send('pointerdown',45);send('pointermove',175);
    assert.deepEqual(props,{});send('pointerup',175);assert.deepEqual(changes,[]);
  }
});

const engineCode=fs.readFileSync(path.join(__dirname,'../src/glass-engine.js'),'utf8');
function loadEngine(document){
  return vm.runInNewContext(engineCode+'\nStudyGlassEngine',{window:{},document});
}

test('缺少 WebGL2 时玻璃引擎只请求一次上下文，后续调用持续返回 null',()=>{
  let canvases=0,attempts=0;
  const {getGlassEngine}=loadEngine({
    createElement(tag){
      assert.equal(tag,'canvas');
      canvases++;
      return {getContext(type){assert.equal(type,'webgl2');attempts++;return null;}};
    }
  });
  for(let i=0;i<5;i++)assert.equal(getGlassEngine(),null);
  assert.equal(canvases,1);
  assert.equal(attempts,1);
});

test('底栏滑动弹簧从静止位置平滑移动并收敛至目标',()=>{
  const {stepSpring,SPRINGS}=loadEngine({});
  const state={x:0,v:0};
  const step=()=>stepSpring(state,105,SPRINGS.slide,1/60);
  assert.equal(step(),true);
  assert.ok(state.x>0&&state.x<105);
  for(let frame=1;frame<120;frame++){
    if(!step())break;
  }
  assert.deepEqual(state,{x:105,v:0});
  assert.equal(step(),false);
});

function lensFixture(hz=60){
  const logic=fs.readFileSync(path.join(__dirname,'../src/nav-lens.js'),'utf8');
  const canvas={setAttribute(){},getContext:()=>({}),remove(){this.removed=true;}};
  const document={createElement:()=>canvas,createRange:()=>({selectNodeContents(){},getBoundingClientRect:()=>({})})};
  const mount=vm.runInNewContext(logic+'\nmountNavLens',{
    document,StudyGlassEngine:loadEngine({}),getComputedStyle:()=>({getPropertyValue:()=>'#fff'})
  });
  const buttons=[0,1].map(i=>({
    lastChild:{textContent:['练习','我'][i]},getBoundingClientRect:()=>({width:110,height:55}),
    querySelector:()=>({children:[],getBoundingClientRect:()=>({})})
  }));
  const bar={dataset:{active:'practice'},appendChild(){},querySelectorAll:()=>buttons,
    getBoundingClientRect:()=>({left:0,top:720,width:230,height:65})};
  let view;
  const handle=mount(bar,{add:v=>view=v,remove:v=>assert.equal(v,view),resolveColor:()=>[1,1,1,1],wake(){},
    light(){assert.fail('落位后不再开启第二次闪光');},lit:()=>true});
  const tick=()=>view.step(1/hz,false);
  const select=tab=>{bar.dataset.active=tab;handle.select();};
  // The two 110 px buttons have centres at 60 and 170, excluding the canvas margin.
  const position=()=>{
    const lens=view.lens();
    return lens?(lens.cx+lens.left-60)/110:Number(bar.dataset.active==='me');
  };
  return {handle,bar,view,tick,canvas,select,position};
}

test('透镜只在首帧绘制后接管选中块，拖动、落位、停止与关闭都保留两个按钮',()=>{
  const {handle,bar,view,tick,canvas}=lensFixture();
  assert.equal(view.lens(),null);
  handle.press();tick();
  assert.equal(bar.dataset.lens,undefined);
  view.drawn();assert.equal(bar.dataset.lens,'');
  handle.drag(.5);for(let i=0;i<60;i++)tick();
  const lens=view.lens();
  assert.equal(lens.cx+lens.left,115);
  assert.ok(lens.refraction.magnify>0&&lens.hy>55/2);
  handle.release();bar.dataset.active='me';handle.select();
  for(let i=0;i<120;i++)tick();
  assert.equal(view.lens(),null);
  assert.equal(bar.dataset.lens,undefined);
  handle.detach();assert(canvas.removed);
  assert.equal(bar.dataset.active,'me');
});

for(const hz of [60,120]){
  test(`底栏轻点双向切换（${hz} Hz）95% 行程用时 150–180ms，230ms 内撤下透镜`,()=>{
    const {bar,view,tick,select,position}=lensFixture(hz);
    for(const tab of ['me','practice']){
      select(tab);
      let before=0,t95=0,elapsed=0;
      for(let i=1;i<=hz/2;i++){
        tick();
        view.drawn();
        elapsed=i*1000/hz;
        const progress=tab==='me'?position():1-position();
        assert.ok(progress>=before&&progress<=1,'切换不回摆、不过冲');
        if(progress>=.95&&!t95)t95=elapsed;
        before=progress;
        if(!view.lens())break;
      }
      assert.ok(t95>=150&&t95<=180,`95% 耗时 ${t95}ms`);
      assert.ok(elapsed<=230,`停稳耗时 ${elapsed}ms`);
      assert.equal(view.lens(),null);
      assert.equal(bar.dataset.lens,undefined);
      assert.equal(before,1);
    }
  });

  test(`快速反向轻点（${hz} Hz）沿当前位置立即折返`,()=>{
    const {view,tick,select,position}=lensFixture(hz);
    select('me');
    for(let i=0;i<hz/15;i++)tick();
    const mid=position();
    assert.ok(mid>.25&&mid<.75);
    select('practice');
    assert.equal(position(),mid);
    tick();
    const back=position();
    assert.ok(back>0&&back<mid);
    select('me');
    assert.equal(position(),back);
    tick();
    assert.ok(position()>back);
    for(let i=0;i<hz/4;i++)tick();
    assert.equal(view.lens(),null);
    assert.equal(position(),1);
  });
}

test('轻量底栏采用同样的轻点节奏且手指拖动时不插值',()=>{
  const css=fs.readFileSync(path.join(__dirname,'../src/glass.css'),'utf8');
  const curve=css.match(/#bar:before\{[^}]*transition:transform (\d+)ms cubic-bezier\(([^)]+)\)/);
  assert.ok(curve);
  const ms=Number(curve[1]),[x1,y1,x2,y2]=curve[2].split(',').map(Number);
  const bezier=(t,a,b)=>3*t*(1-t)**2*a+3*t*t*(1-t)*b+t**3;
  let t=0;
  while(t<1&&bezier(t,y1,y2)<.95)t+=.001;
  const t95=bezier(t,x1,x2)*ms;
  assert.ok(t95>=150&&t95<=180&&ms<=230,`95% 耗时 ${t95}ms，总时长 ${ms}ms`);
  assert.match(css,/#bar\[data-dragging\]:before\{transition:box-shadow [^}]*\}/);
});
