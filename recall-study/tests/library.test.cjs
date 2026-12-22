const test=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const path=require('node:path');

function libraryTest(automatic=true){
  const observers=[],handlers={};
  const matches={
    innerHTML:'',
    querySelector(selector){
      return selector==='[data-act="moreRows"]'&&this.innerHTML.includes('data-act="moreRows"')?button:null;
    }
  };
  const button={
    insertAdjacentHTML(where,html){
      assert.equal(where,'beforebegin');
      matches.innerHTML=matches.innerHTML.replace(/<button [^>]*data-act="moreRows"/,html+'$&');
    },
    remove(){matches.innerHTML=matches.innerHTML.replace(/<button [^>]*data-act="moreRows"[^>]*>[^<]*<\/button>/,'');}
  };
  const slots={matches,notice:{classList:{add(){},remove(){}}}},BANK={...require('../content/example.json'),first:[],quiz:[],
    cards:Array.from({length:79},(_,i)=>({id:'c'+i,ch:1,q:'题目 '+i,a:i===78?'LAST':'答案'}))};
  const context=vm.createContext({BANK,setTimeout(){},clearTimeout(){},
    document:{getElementById:id=>slots[id]??={},addEventListener:(type,fn)=>handlers[type]=fn},
    localStorage:{getItem(){return null;},setItem(){}},window:{scrollTo(){}},
    IntersectionObserver:automatic?class{
      constructor(cb){this.fire=(isIntersecting=true)=>cb([{isIntersecting}]);observers.push(this);}
      observe(target){assert.equal(target,button);}
      disconnect(){this.stopped=true;}
    }:undefined
  });
  const run=src=>vm.runInContext(src,context);
  const read=file=>fs.readFileSync(path.join(__dirname,'../src',file),'utf8');
  for(const [,file] of read('index.html').matchAll(/<script [^>]*src="([\w-]+\.js)"/g)){
    if(!['bank.js','photos.js'].includes(file))run(read(file));
  }
  const click=(act,val)=>handlers.click({target:{closest:()=>({dataset:{act,val}})}});
  const count=()=>matches.innerHTML.match(/<article>/g)?.length||0;
  return {run,matches,click,count,observers};
}
test('卡库分批追加，保留已展开题目，最后一批移除加载入口',()=>{
  const {run,matches,click,count,observers}=libraryTest();
  run("go('library')");
  assert.equal(count(),36);
  assert.match(matches.innerHTML,/共 79 题/);
  matches.innerHTML=matches.innerHTML.replace('<details>','<details open>');
  observers[0].fire(false);
  assert.equal(count(),36);
  observers[0].fire();
  assert.equal(count(),72);
  assert.match(matches.innerHTML,/<details open>/);
  observers[0].fire();
  assert.equal(count(),72);
  click('moreRows');
  assert.equal(count(),79);
  assert.equal(observers[1].stopped,true);
  assert.doesNotMatch(matches.innerHTML,/data-act="moreRows"/);
});
test('无自动加载支持时按钮可用，选题练习覆盖未渲染的题目',()=>{
  const {run,click,count}=libraryTest(false);
  run("go('library')");
  click('moreRows');
  assert.equal(count(),72);
  click('selected','cards');
  assert.equal(run('session().source.length'),79);
  assert.ok(run("session().source.includes('c78')"));
});
test('取消收藏保留已加载范围，搜索查全库且过期滚动回调失效',()=>{
  const {run,matches,click,count,observers}=libraryTest();
  run("st.saved=all.map(x=>x.id);go('saved')");
  click('moreRows');
  click('bookmark','c69');
  assert.equal(count(),72);
  assert.doesNotMatch(matches.innerHTML,/data-val="c69"/);
  assert.match(matches.innerHTML,/共 78 题/);
  const old=observers.at(-1);
  run("filters.q='last';listRows()");
  assert.equal(old.stopped,true);
  assert.equal(count(),1);
  assert.match(matches.innerHTML,/data-val="c78"/);
  run("filters.q='';listRows()");
  old.fire();
  assert.equal(count(),36);
  const current=observers.at(-1);
  run("go('cards')");
  assert.equal(current.stopped,true);
  current.fire();
  assert.equal(count(),36);
});
