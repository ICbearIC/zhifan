const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const source=fs.readFileSync(path.join(__dirname,'../src/action-lens.js'),'utf8');

function fixture({reduced=false,webgl=true}={}){
  const observers=new Map(),views=new Set(),timers=[];
  const events=()=>({listeners:{},addEventListener(k,fn){this.listeners[k]=fn;}});
  class MutationObserver{
    constructor(fn){this.fn=fn;}
    observe(el){observers.set(el,this.fn);}
  }
  function node(localName,act){
    return {
      localName,nodeType:1,dataset:{act},children:[],animations:[],isConnected:true,
      offsetWidth:100,offsetHeight:50,classList:{contains(){return false;}},
      style:{setProperty(k,v){this[k]=v;}},
      getBoundingClientRect:()=>({left:20,top:600,width:100,height:50}),
      matches:sel=>!!act&&sel.includes('data-act="'+act+'"'),
      closest(sel){return sel==='.exercise'?main:this.matches(sel)?this:null;},
      querySelector(){return null;},
      getContext:kind=>kind==='2d'?{}:null,
      appendChild(child){child.parent=this;this.children.push(child);},
      remove(){
        this.isConnected=false;
        this.parent.children=this.parent.children.filter(child=>child!==this);
      },
      setAttribute(k,v){this[k]=v;},
      animate(){
        const motion={cancel(){this.cancelled=true;this.oncancel?.();}};
        this.animations.push(motion);
        return motion;
      }
    };
  }
  const html={dataset:{glass:'true'}},body=node('body');
  const main={...events(),buttons:[],querySelector:sel=>sel==='.exercise'?main:null,
    querySelectorAll:sel=>main.buttons.filter(b=>b.matches(sel))};
  const document={...events(),documentElement:html,body,createElement:tag=>node(tag),
    getElementById:id=>id==='main'?main:null};
  const reduce={...events(),matches:reduced};
  const window={...events(),MutationObserver,matchMedia:()=>reduce,WebGL2RenderingContext:class{},
    setTimeout(fn){timers.push(fn);},requestAnimationFrame(fn){fn();}};
  const engine={
    add(view){views.add(view);view.drawn();},
    remove(view){assert.ok(views.delete(view),'只解绑仍在使用的视图');},
    wake(){},resolveColor:()=>[1,1,1,1]
  };
  const StudyGlassEngine={getGlassEngine:()=>webgl?engine:null,SPRINGS:{press:{}},
    stepSpring(s,target){s.x=target;return false;}};
  vm.runInNewContext(source,{document,window,MutationObserver,StudyGlassEngine,
    getComputedStyle:()=>({getPropertyValue:()=>'#ffffff'})});
  const flush=()=>timers.splice(0).forEach(fn=>fn());
  function replace(...acts){
    const removedNodes=main.buttons;
    for(const b of removedNodes)b.isConnected=false;
    main.buttons=acts.map(act=>node('button',act));
    observers.get(main)([{addedNodes:main.buttons,removedNodes}]);
    flush();
    return main.buttons;
  }
  const send=(event,target,pointerId=1)=>(main.listeners[event]||window.listeners[event])({
    target,pointerId,isPrimary:true,button:0,clientX:45,detail:1
  });
  return {views,replace,send,body,flush,
    glass(on){html.dataset.glass=String(on);observers.get(html)();},
    reduced(on){reduce.matches=on;reduce.listeners.change();}};
}

test('查看答案切换到自评和下一题时，透镜随按钮重建，旧视图和回弹及时清理',()=>{
  const {views,replace,send,body}=fixture();
  const [flip]=replace('flip');
  assert.equal(views.size,1);
  assert.equal(flip.children.length,1);
  assert.equal(flip.children[0]['aria-hidden'],'true');
  send('click',flip);
  const ratings=replace('rate','rate','rate');
  assert.equal(views.size,3);
  assert.equal(flip.children.length,0);
  assert.equal(flip.dataset.lit,undefined);
  for(const b of ratings){
    assert.equal(b.children.length,1);
    assert.equal(b.animations.length,1);
  }
  send('click',ratings[2]);
  const [next]=replace('next');
  assert.equal(views.size,1);
  assert.ok(ratings.every(b=>b.children.length===0&&b.animations[0].cancelled));
  assert.equal(next.children.length,1);
  send('click',next);
  replace();
  assert.equal(views.size,0);
  assert.equal(body.children.length,1);
  assert.equal(body.children[0]['aria-hidden'],'true');
  body.children[0].animations[0].onfinish();
  assert.equal(body.children.length,0);
});

test('只有同一指针能取消按压，切题或失去焦点不会留下按住状态',()=>{
  const {views,replace,send}=fixture();
  const [button]=replace('flip'),[view]=views;
  const rest=view.lens().strength;
  send('pointerdown',button);
  view.step(1/60,false);
  assert.ok(view.lens().strength>rest);
  send('pointercancel',button,2);
  assert.equal(button.dataset.pressed,'');
  send('pointercancel',button);
  view.step(1/60,false);
  assert.equal(button.dataset.pressed,undefined);
  assert.equal(view.lens().strength,rest);
  send('pointerdown',button);send('blur',button);
  assert.equal(button.dataset.pressed,undefined);
  send('pointerdown',button);replace('next');
  assert.equal(button.dataset.pressed,undefined);
  assert.equal(view.lens(),null);
});

test('连续开关液态玻璃或减少动效时不会重复挂载，关闭后立即停止回弹',()=>{
  const {views,replace,send,glass,reduced}=fixture({reduced:true});
  const [button]=replace('rate');
  assert.equal(views.size,0);
  reduced(false);
  for(let i=0;i<3;i++){
    assert.equal(views.size,1);
    assert.equal(button.children.length,1);
    send('pointerdown',button);
    glass(false);
    send('pointerup',button);
    assert.equal(button.dataset.pressed,undefined);
    assert.equal(button.children.length,0);
    assert.equal(views.size,0);
    glass(true);
  }
  assert.equal(button.animations.length,0);
  send('pointerdown',button);send('pointerup',button);
  reduced(true);
  assert.ok(button.animations.at(-1).cancelled);
  assert.equal(views.size,0);
  send('pointerdown',button);
  assert.equal(button.dataset.pressed,undefined);
});

test('WebGL2 不可用时保留轻量反馈，已取消的点击不会触发下一张卡的回弹',()=>{
  const {replace,send,flush}=fixture({webgl:false});
  const [button]=replace('flip');
  assert.equal(button.children.length,0);
  send('pointerdown',button);
  assert.equal(button.dataset.pressed,'');
  send('pointerup',button);
  assert.equal(button.dataset.pressed,undefined);
  send('click',button);
  flush();
  const [next]=replace('next');
  assert.equal(next.animations.length,0);
});
