'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const path=require('node:path');
const bank=require('../content/course.json');
const items=new Map([...bank.cards,...bank.quiz].map(x=>[x.id,x]));
const read=file=>fs.readFileSync(path.join(__dirname,'../src',file),'utf8');

function fixture(...ids){
  const handlers={},slots={recapSearch:{id:'recapSearch',value:''},recapResult:{value:'all'},
    notice:{classList:{add(){},remove(){}}}};
  const context=vm.createContext({BANK:structuredClone(bank),ids,setTimeout(){},clearTimeout(){},
    document:{getElementById:id=>slots[id]??={},addEventListener:(type,fn)=>handlers[type]=fn},
    localStorage:{getItem(){return null;},setItem(){}},window:{scrollTo(){}}});
  const run=src=>vm.runInContext(src,context);
  for(const [,file] of read('index.html').matchAll(/<script [^>]*src="([\w-]+\.js)"/g)){
    if(!['bank.js','photos.js'].includes(file))run(read(file));
  }
  const html=()=>slots.main.innerHTML;
  const click=(act,val)=>{handlers.click({target:{closest:()=>({dataset:{act,val}})}});return html();};
  if(ids.length)run("startReplay(ids,'重练')");
  return {run,html,click,slots};
}

function once(html,text){
  assert.equal(html.split(text).length-1,1,'只显示一次「'+text+'」');
}
function beforeQuestion(html,id){
  const {stem}=items.get(id);
  once(html,stem);
  assert.ok(html.indexOf(stem)<html.indexOf('<h3>'),id+' 应先显示题干再显示小题');
}

test('内置题干保留原题条件，不把填空、选项答案或整段参考答案抄进题干',()=>{
  const common='电池额定容量为10000mAh，工作电流为2000mA，工作电流密度为i=8mA·cm⁻²，正极为磷酸铁锂，负极为中间相碳微球，克容量305mAh/g。';
  assert.equal(items.get('g209').stem,'选择锂离子电池正极材料的要求有哪些？');
  for(const [id,part] of [['g217','（a）求正极活性物质用量'],['g218','（b）求所需正负极极片的总面积'],['g219','（c）如果正极片宽度取56mm']]){
    assert.ok(items.get(id).stem.startsWith(common+'\n'+part),id);
  }
  assert.equal(items.get('e41').stem,common);
  assert.match(items.get('j04').stem,/某 12V、60Ah 阀控式铅酸蓄电池.*充电终止电压 2.45 V/);
  const compact=s=>s.replace(/\s/g,'');
  for(const x of items.values()){
    if(!x.stem)continue;
    const answers=x.options?[x.options[x.answer]]:x.kind==='cloze'?Array.from(x.q.matchAll(/\{\{(.*?)\}\}/g),m=>m[1]):[x.a];
    for(const a of answers)assert.ok(!compact(x.stem).includes(compact(a)),x.id+' 的大题题干包含答案「'+a+'」');
  }
});

test('练习中翻面、上一题、回到当前和跳过时，题干跟随小题，重复提示不再显示',()=>{
  const {html,click}=fixture('g209','g217','j04');
  beforeQuestion(html(),'g209');
  assert.doesNotMatch(html(),/扩散速率|倍率性能|欧姆极化/);
  assert.match(click('flip'),/扩散速率/);
  beforeQuestion(html(),'g209');
  beforeQuestion(click('rate','2'),'g217');
  assert.doesNotMatch(html(),/64\.71|39\.67/);
  beforeQuestion(click('previous'),'g209');
  assert.doesNotMatch(html(),/扩散速率|10000mAh/);
  assert.match(click('pastFlip'),/扩散速率/);
  beforeQuestion(html(),'g209');
  beforeQuestion(click('forward'),'g217');
  beforeQuestion(click('flip'),'g217');
  once(html(),items.get('g217').tip);
  assert.match(html(),/64\.71/);
  beforeQuestion(click('forward'),'j04');
  assert.doesNotMatch(html(),/10000mAh|正确答案为|单位质量电池/);
  beforeQuestion(click('pick',String(items.get('j04').answer)),'j04');
  beforeQuestion(click('next'),'g217');
});

test('多种题型保留题干和独立提示，原本没有题干的题目不显示空标签',()=>{
  const {run}=fixture();
  for(const id of ['r411','math04','t14','e41','g223']){
    beforeQuestion(run("startReplay(['"+id+"'],'重练');$('main').innerHTML"),id);
  }
  assert.match(run('front(current(),{open:true})'),/EIS：各部分阻抗大小/);
  assert.doesNotMatch(run("front(lookup.get('g211'),{})"),/大题题干|0\.5/);
});

test('回顾和题库都能按只出现在题干里的文字检索，摘要保持遮挡',()=>{
  const {run,click,slots}=fixture();
  run("st.days[day()]={g217:1,g209:2};go('recap')");
  click('recapDayOpen',run('day()'));
  slots.recapSearch.value='（a）求正极活性物质用量';
  run("recapInput({target:$('recapSearch')})");
  click('level','cloze'); // math08 has the same wording in its own question.
  run("filters.q=$('recapSearch').value;listRows()");
  for(const html of [slots.recapRows.innerHTML,slots.matches.innerHTML]){
    const summary=html.split('</summary>')[0];
    assert.ok(summary.includes(items.get('g217').stem));
    assert.doesNotMatch(summary,/64\.71|39\.67/);
    assert.match(html,/64\.71/);
    assert.doesNotMatch(html,/选择锂离子电池正极材料/);
    once(html,items.get('g217').tip);
  }
});

test('外部题干在练习、题库和回顾中均按纯文本渲染',()=>{
  const {run}=fixture();
  run("const x={...lookup.get('g209'),stem:'<b>条件</b> & 2 < 3'}");
  for(const html of run("[front(x,{}),libraryRows([x]),recapRow({x,rating:2,date:day()})]")){
    assert.match(html,/&lt;b&gt;条件&lt;\/b&gt; &amp; 2 &lt; 3/);
    assert.doesNotMatch(html,/<b>条件<\/b>/);
  }
});
