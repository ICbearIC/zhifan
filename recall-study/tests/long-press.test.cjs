const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');

function studyPage({host=false,touch=false}={}){
  const handlers={},fields={},root={dataset:{}};
  const pointer={matches:touch,addEventListener(type,fn){this[type]=fn;}};
  const sandbox=vm.createContext({
    BANK:require('../content/example.json'),setTimeout(){},clearTimeout(){},
    localStorage:{getItem(){return null;},setItem(){}},
    window:{ZhifanHost:host?{}:undefined,scrollTo(){},
      matchMedia(q){return q.includes('pointer: coarse')?pointer:{matches:false};}},
    document:{documentElement:root,getElementById:id=>fields[id]??={},querySelector(){return null;},
      addEventListener(type,fn){handlers[type]=fn;}}
  });
  const read=file=>fs.readFileSync(path.join(__dirname,'../src',file),'utf8');
  for(const [,file] of read('index.html').matchAll(/<script [^>]*src="([\w-]+\.js)"/g)){
    if(!['bank.js','photos.js'].includes(file))vm.runInContext(read(file),sandbox);
  }
  function blocked(tag,attrs={}){
    let cancelled=false;
    const target={closest:selector=>selector.split(',').includes(tag)?target:null,...attrs};
    handlers.contextmenu({target,preventDefault(){cancelled=true;}});
    return cancelled;
  }
  return {root,pointer,blocked};
}

test('安卓应用和触屏网页禁止题面、按钮及配图长按菜单，保留输入和手动复制',()=>{
  for(const config of [{host:true},{touch:true}]){
    const {root,blocked}=studyPage(config);
    assert.ok('touchUi' in root.dataset);
    for(const tag of ['h3','p','button','svg','img'])assert.equal(blocked(tag),true,tag);
    for(const tag of ['input','textarea','select'])assert.equal(blocked(tag),false,tag);
    assert.equal(blocked('textarea',{readOnly:true,id:'fullPrompt'}),false);
    assert.equal(blocked('span',{isContentEditable:true}),false);
  }
});

test('桌面鼠标保留原生菜单，主指针类型切换时同步恢复选取',()=>{
  const {root,pointer,blocked}=studyPage();
  assert.equal(blocked('p'),false);
  pointer.matches=true;pointer.change();
  assert.equal(blocked('p'),true);
  pointer.matches=false;pointer.change();
  assert.ok(!('touchUi' in root.dataset));
  assert.equal(blocked('img'),false);
});
