'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const src=fs.readFileSync(require.resolve('../src/panels.js'),'utf8');

function setup(){
  const state={animations:[],reduced:false};
  const root={dataset:{glass:'true'},addEventListener(name,fn){state[name]=fn;}};
  const attrs=new Set();
  const dialog={open:true,animate(){},addEventListener(){},hasAttribute:key=>attrs.has(key),
    setAttribute:key=>attrs.add(key),removeAttribute:key=>attrs.delete(key)};
  const document={documentElement:root,getElementById:()=>dialog,
    createElement(){return {style:{},setAttribute(){},animate:animate,remove(){state.rim=null;}};}};
  function animate(frames,options){
    const animation={frames,options,currentTime:100,playState:'running',reversals:0,
      reverse(){this.reversals++;},
      finish(){this.playState='finished';this.onfinish?.();},
      cancel(){this.cancelled=true;}};
    state.animations.push(animation);
    return animation;
  }
  class MutationObserver{
    constructor(fn){state.change=fn;}
    observe(){}
  }
  const window={MutationObserver,matchMedia:()=>({matches:state.reduced}),setTimeout(fn){state.done=fn;}};
  vm.runInNewContext(src,{window,document,MutationObserver,clearTimeout(){}});
  const box={open:false,dataset:{},matches:()=>true,
    getBoundingClientRect(){return {height:this.open?424.25:69.5};},
    appendChild(el){state.rim=el;},animate};
  const summary={offsetHeight:70,getBoundingClientRect:()=>({height:69.5}),parentElement:box,
    nextElementSibling:{matches:()=>true},
    closest:query=>query==='summary'?summary:null};
  const tap=()=>{let intercepted=false;state.click({target:summary,preventDefault(){intercepted=true;}});return intercepted;};
  return {state,root,tap,dialog,box};
}
test('展开中反向收起再展开，共用同一条时间线，最后一帧不跳动',()=>{
  const {state,box,tap}=setup();
  assert(tap());assert(box.open);
  const [size,light]=state.animations;
  assert.equal(size.frames[0].height,'69.5px');
  assert.equal(size.frames[1].height,'424.25px');
  assert.equal(size.options.fill,'both');
  assert.equal(light.options.duration,size.options.duration);
  assert.equal(state.rim.style.top,'69.5px');
  tap();assert.equal(box.dataset.folding,'close');
  tap();assert.equal(box.dataset.folding,'open');
  assert.equal(state.animations.length,2);
  assert.equal(size.reversals,2);assert.equal(light.reversals,2);
  size.onfinish();assert.equal(box.dataset.folding,'open'); // stale event while still playing
  size.finish();
  assert(box.open);assert.equal(box.dataset.folding,undefined);
  assert(!state.rim&&size.cancelled&&light.cancelled);
  tap();assert.equal(state.animations[2].frames[1].height,'69.5px');
  state.animations[2].finish();assert(!box.open);
});
test('首帧前撤回不会闪到展开态，取消动画会释放高度和亮边',()=>{
  const {state,box,tap}=setup();
  tap();state.animations[0].currentTime=0;tap();
  assert.equal(box.open,false);assert(!state.rim);
  tap();state.animations[2].oncancel();
  assert(box.open);assert.equal(box.dataset.folding,undefined);
  assert(!state.rim);
});
test('面板退出时不再接收输入，立刻重开时取消退出状态',()=>{
  const {state,dialog}=setup();
  dialog.open=false;state.change();
  assert(dialog.inert&&dialog.hasAttribute('data-fold-away'));
  dialog.open=true;state.change();
  assert(!dialog.inert&&!dialog.hasAttribute('data-fold-away'));
  dialog.open=false;state.change();state.done();
  assert(!dialog.inert&&!dialog.hasAttribute('data-fold-away'));
});
test('减弱动态或关闭玻璃后，以原生方式开合',()=>{
  const {state,root,dialog,tap}=setup();
  dialog.open=false;
  for(const reduced of [true,false]){
    state.reduced=reduced;
    root.dataset.glass=String(reduced);
    assert(!tap());state.change();
    assert.equal(state.animations.length,0);
    assert(!dialog.hasAttribute('data-fold-away'));
  }
});

test('玻璃模式结束后不会再给任务内容或回顾正文套用旧的淡入动画',()=>{
  const css=fs.readFileSync(require.resolve('../src/style.css'),'utf8');
  const selectors=[...css.matchAll(/([^{}]+)\{[^{}]*animation:\s*detailIn\b/g)]
    .flatMap(match=>match[1].split(',')).filter(s=>/\.taskQuestions|\.detail\b/.test(s));
  for(const selector of selectors)assert.match(selector,/:root:not\(\[data-glass=true\]\)/);
  const panels=fs.readFileSync(require.resolve('../src/panels.css'),'utf8');
  assert.doesNotMatch(panels,/details\[data-folding[^{}]*\{[^{}]*animation:\s*rimIn/);
});
