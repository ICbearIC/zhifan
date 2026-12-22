'use strict';
// The build and the offline importer use the same parser and schema.
const Courses = (() => {
  const maxChars=2*1024*1024, maxItems=5000;
  const object=x=>x!==null&&typeof x==='object'&&!Array.isArray(x);
  const text=s=>typeof s==='string'&&s.trim().length>0;
  const safeName=s=>s!=='prototype'&&!Object.hasOwn(Object.prototype,s);
  const id=s=>text(s)&&/^[A-Za-z][A-Za-z0-9_-]{0,127}$/.test(s)&&safeName(s);
  const day=s=>typeof s==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(s)&&Number.isFinite(Date.parse(s))&&new Date(s).toISOString().slice(0,10)===s;
  const positive=n=>Number.isSafeInteger(n)&&n>0;
  const distinct=xs=>new Set(xs).size===xs.length;
  function check(ok,message,code='invalid'){
    if(!ok) throw Object.assign(new Error(message),{code});
  }
  function checkKeys(value,depth=0){
    if(value===null||typeof value!=='object')return;
    check(depth<32,'题库数据嵌套层数过多');
    for(const key of Object.keys(value)){
      check(safeName(key),'题库含有不允许的字段名');
      checkKeys(value[key],depth+1);
    }
  }
  function validateExam(d){
    const exam=d.exam;
    check(object(exam)&&day(exam.date),'考试日期请写 YYYY-MM-DD');
    exam.stars??=[];exam.plan??=[];exam.classroom??=[];
    const {stars,plan,classroom}=exam;
    check(Array.isArray(stars)&&stars.every(positive),'stars 应为文件页码数组');
    const choices=new Set(d.quiz.filter(x=>x.options.length===4).map(x=>x.id));
    const ids=new Set([...d.cards,...d.quiz].map(x=>x.id));
    check(Array.isArray(classroom)&&distinct(classroom)&&classroom.every(v=>choices.has(v)),'请检查课堂选择题号');
    check(Array.isArray(plan),'plan 应为数组');
    plan.forEach((row,i)=>{
      check(Array.isArray(row)&&[3,4].includes(row.length)&&day(row[0])&&row[0]<=exam.date&&
        (!i||plan[i-1][0]<row[0])&&text(row[1])&&text(row[2]),'计划请按截止日期排列');
      if(row.length===3)return;
      const spec=row[3];
      check(object(spec),'计划的第 4 项应为设置对象');
      if(spec.chapters!==undefined)check(Array.isArray(spec.chapters)&&spec.chapters.every(n=>positive(n)&&n<=d.topics.length),'计划中的章节号无效');
      if(spec.title!==undefined)check(text(spec.title),'阶段标题应为非空文本');
      if(spec.focus!==undefined)check(Array.isArray(spec.focus)&&spec.focus.every(v=>ids.has(v))&&distinct(spec.focus),'计划中的 focus 应为不重复且存在的题号');
    });
  }
  // A child question must keep its own context even after shuffling or exporting.
  function normalizeStem(x,name){
    if(x.stem===undefined)return;
    check(typeof x.stem==='string',name+' 的公共题干 stem 应为文本');
    const stem=x.stem.trim(),q=x.q.trim();
    if(!stem||stem===q){delete x.stem;return;}
    check(x.kind!=='cloze'||!/\{\{[^{}]+\}\}/.test(stem),name+' 的公共题干在作答前可见，请把 {{答案}} 移到小题问题中');
    x.stem=stem;
    // Only remove an exact, delimited duplicate. A shared word is not a repeated stem.
    if(q.startsWith(stem)){
      const rest=q.slice(stem.length);
      if(/[。！？：:；;]$/.test(stem)||/^[\s（(【]/.test(rest))x.q=rest.trim();
    }
  }
  const kindOf=x=>x.options?(x.options.length===2?'judge':'quiz'):x.kind||'cards';
  function questionKey(x,topic){
    const parts=[kindOf(x),topic.trim(),x.q.trim()];
    if(x.stem)parts.push(x.stem.trim()); // Keep the original IDs for independent questions.
    return JSON.stringify(parts);
  }
  function validate(d){
    check(object(d),'请导入包含课程信息和题目的 JSON 对象');
    checkKeys(d);
    check(id(d.id),'课程 id 应以字母开头，仅含字母、数字、下划线、短横线，最多 128 个字符');
    check(text(d.title),'需要课程名称 title');
    if(d.defaults!==undefined){
      check(object(d.defaults),'defaults 应为学习计划对象');
      const {goal,minutes,date}=d.defaults;
      if(goal!==undefined)check(['memory','exam','apply'].includes(goal),'请选择考前冲刺、长期记忆或解题训练');
      if(minutes!==undefined)check(Number.isInteger(minutes)&&minutes>=5&&minutes<=120,'每日时间应为 5 至 120 分钟的整数');
      if(date||goal==='exam')check(day(date||d.exam?.date),'考试目标需要有效日期，格式为 YYYY-MM-DD');
    }
    d.origin??='';d.cards??=[];d.quiz??=[];d.first??=[];
    check(typeof d.origin==='string','origin 应为文本');
    check(Array.isArray(d.topics)&&d.topics.length&&d.topics.every(text),'请填写章节列表 topics');
    check([d.cards,d.quiz,d.first].every(Array.isArray),'cards、quiz 和 first 应为数组');
    const count=d.cards.length+d.quiz.length;
    check(count&&count<=maxItems,'每份题库应包含 1 到 5,000 道题');
    const ids=new Set();
    for(const [kind,items] of [['cards',d.cards],['quiz',d.quiz]]){
      for(const [i,x] of items.entries()){
        const name=kind+' 第 '+(i+1)+' 项';
        check(object(x)&&id(x.id)&&!ids.has(x.id),name+' 缺少合法的唯一 id');
        ids.add(x.id);
        check(positive(x.ch)&&x.ch<=d.topics.length,name+' 章节号无效');
        check(text(x.q),name+' 缺题干 q');
        normalizeStem(x,name);
        x.key??=false;
        check(typeof x.key==='boolean',name+' key 只能为布尔值');
        for(const field of ['tip','ref','hint']){
          x[field]??='';check(typeof x[field]==='string',name+' '+field+' 应为文本');
        }
        for(const list of ['figureIds','imageIds'])if(x[list]!==undefined){
          check(Array.isArray(x[list])&&x[list].every(id=>(typeof id==='string'||Number.isSafeInteger(id))&&/^[A-Za-z0-9_-]{1,64}$/.test(String(id))&&safeName(String(id))),name+' 的图片编号格式不正确');
        }
        if(x.concept!==undefined)check(text(x.concept)&&safeName(x.concept),name+' concept 应为有效的考点名称');
        if(x.seconds!==undefined)check(positive(x.seconds),name+' seconds 应为正整数');
        if(x.priority!==undefined)check([1,2,3].includes(x.priority),name+' priority 应为 1、2 或 3');
        if(kind==='cards'){
          check(!x.options&&[undefined,'cards','cloze','terms','math'].includes(x.kind),name+' 卡片类型无效');
          if(x.kind==='cloze'){
            const parts=x.q.split(/\{\{([^{}]+)\}\}/g);
            check(parts.length>=3&&parts.every((p,j)=>!/[{}]/.test(p)&&(!(j%2)||text(p))),name+' 挖空处须用双花括号包住答案');
          }else check(text(x.a),name+' 请提供简答 a');
        }else{
          check(Array.isArray(x.options)&&[2,4].includes(x.options.length)&&x.options.every(text)&&distinct(x.options.map(s=>s.trim())),name+' 应有两个或四个互不重复的选项');
          check(Number.isInteger(x.answer)&&x.answer>=0&&x.answer<x.options.length,name+' 正确项 answer 超出选项范围');
          check(text(x.why),name+' 缺少解析 why');
        }
      }
    }
    check(d.first.every(v=>ids.has(v))&&distinct(d.first),'first 包含重复或不存在的题号');
    if(d.exam!==undefined)validateExam(d);
    check(JSON.stringify(d).length<=maxChars,'题库内容过长，请拆成多份再导入');
    return d;
  }

  // Stable text-import labels. Inserting rows or correcting an answer keeps existing IDs.
  function label(s){
    let n=2166136261,m=5381;
    for(let i=0;i<s.length;i++){
      n=Math.imul(n^s.charCodeAt(i),16777619);
      m=Math.imul(m,33)^s.charCodeAt(i);
    }
    return (n>>>0).toString(36)+'-'+(m>>>0).toString(36);
  }
  // Build a new course or edit an independent copy. The caller decides when to save.
  function author(previous,meta,entries){
    check(object(meta)&&text(meta.title),'请填写课程名称');
    const title=meta.title.trim(),{goal,minutes}=meta;
    check(['memory','exam','apply'].includes(goal),'请选择学习目标');
    check(Number.isInteger(minutes)&&minutes>=5&&minutes<=120,'每天可用时间应为 5 至 120 分钟的整数');
    const date=goal==='exam'?meta.date:'';
    if(goal==='exam'){
      check(day(date),'请填写有效的考试日期');
      check(meta.today===undefined||(day(meta.today)&&date>=meta.today),'请选择今天或之后的考试日期');
    }
    const rows=Array.isArray(entries)?entries:[entries];
    check(rows.length&&rows.every(object),'请至少添加一道题');
    check(rows.length<=maxItems,'单份题库最多 5,000 道题');
    const data=previous==null
      ?{id:'user-'+label(title),topics:[],cards:[],quiz:[]}
      :validate(JSON.parse(JSON.stringify(previous)));
    data.title=title;
    data.defaults={goal,date,minutes};

    const chapters=new Map(data.topics.map((t,i)=>[t.trim(),i+1]));
    const items=[...data.cards,...data.quiz],byId=new Map(items.map(x=>[x.id,x]));
    const edits=rows.filter(r=>r.id!=null&&r.id!=='').map(r=>r.id);
    const editing=new Set(edits);
    check(editing.size===edits.length,'同一道题不能重复编辑');
    check(edits.every(k=>byId.has(k)),'找不到要编辑的题目，请重新打开题库');
    const used=new Set(items.filter(x=>!editing.has(x.id)).map(x=>questionKey(x,data.topics[x.ch-1])));
    for(const [i,r] of rows.entries()){
      const prefix='第 '+(i+1)+' 题',kind=r.kind,prior=byId.get(r.id);
      check(['cards','terms','cloze','math','quiz','judge'].includes(kind),prefix+'请选择题型');
      check(!prior||kindOf(prior)===kind,prefix+'不能更换已有题目的题型');
      check(text(r.q),prefix+'请填写题干');
      check(r.topic===undefined||typeof r.topic==='string',prefix+'的章节名称应为文本');
      check(r.ref===undefined||typeof r.ref==='string',prefix+'的出处应为文本');
      check(r.key===undefined||typeof r.key==='boolean',prefix+'的重点标记无效');
      const topic=(r.topic??(prior?data.topics[prior.ch-1]:'')).trim()||'未分章';
      const parts={kind,q:r.q.trim(),stem:r.stem===undefined?prior?.stem:r.stem};
      normalizeStem(parts,prefix);
      const {q,stem}=parts;
      const sig=questionKey(parts,topic);
      check(!used.has(sig),prefix+'重复了同一章节、同一题型的题干');
      used.add(sig);
      if(!chapters.has(topic))chapters.set(topic,data.topics.push(topic));
      const choice=kind==='quiz'||kind==='judge';
      let x=prior;
      if(!x){
        // Editing the wording keeps its old ID, even if its original wording is reused later.
        const base='q-'+label(sig);
        let next=base;
        for(let n=2;byId.has(next);n++)next=base+'-'+n;
        x={id:next};
        byId.set(next,x);
        (choice?data.quiz:data.cards).push(x);
      }
      x.ch=chapters.get(topic);
      x.q=q;
      if(stem)x.stem=stem;
      else delete x.stem;
      x.key=r.key??x.key??false;
      x.ref=r.ref?.trim()??x.ref??'';
      if(choice){
        const options=kind==='judge'?(prior?.options||['正确','错误']):r.options;
        check(Array.isArray(options)&&options.length===(kind==='judge'?2:4)&&options.every(text),prefix+'请填写四个选项');
        x.options=options.map(s=>s.trim());
        check(distinct(x.options),prefix+'的选项不能相同');
        check(Number.isInteger(r.answer)&&r.answer>=0&&r.answer<x.options.length,prefix+'请选择正确答案');
        x.answer=r.answer;
        x.why=text(r.why)?r.why.trim():x.options[x.answer];
      }else{
        x.kind=kind;
        if(kind==='cloze'){
          check(/\{\{[^{}]*[^{}\s][^{}]*\}\}/.test(q),prefix+'请用 {{答案}} 标出至少一个空');
        }else{
          check(text(r.a),prefix+'请填写答案');
          x.a=r.a.trim();
        }
      }
    }
    return validate(data);
  }
  function parse(source){
    check(text(source),'请选择非空题库文件');
    check(source.length<=maxChars,'题库文件过大，请拆分后再导入');
    const raw=source.replace(/^\uFEFF/,'');
    if(/^\s*[\[{]/.test(raw)){
      let data;
      try{data=JSON.parse(raw);}
      catch{
        // Mathematical and language flashcards may start with "[" or "{" too.
        check(/^[^\r\n]*\t/.test(raw.trimStart()),'JSON 格式有误，请检查双引号、括号和逗号');
      }
      if(data!==undefined)return validate(data);
    }
    let title='';
    const cards=[],topics=[],chapters=new Map(),ids=new Set();
    for(const [i,line] of raw.split(/\r\n?|\n/).entries()){
      if(!line.trim())continue;
      if(!title&&!cards.length&&!line.includes('\t')&&/^\s*#/.test(line)){
        title=line.trim().slice(1).trim();
        check(title,'请在 # 后填写课程名称');
        continue;
      }
      const fields=line.split('\t').map(x=>x.trim());
      const [q,a,chapter]=fields,topic=chapter||'未分章';
      check([2,3].includes(fields.length)&&q&&a,'第 '+(i+1)+' 行应为问题、答案和可选章节，列之间用制表符分隔');
      if(!chapters.has(topic))chapters.set(topic,topics.push(topic));
      const id='q-'+label(topic+'\t'+q);
      check(!ids.has(id),'第 '+(i+1)+' 行在同一章重复了相同题干');
      ids.add(id);
      cards.push({id,ch:chapters.get(topic),q,a});
      check(cards.length<=maxItems,'单份题库最多 5,000 道题，请拆分后再导入');
    }
    check(cards.length,'课程名下方需要至少一道题');
    const id='txt-'+label(title?'title:'+title:'items:'+Array.from(ids).sort().join(','));
    return validate({id,title:title||'练习 · '+cards[0].q.slice(0,20),topics,cards});
  }

  // One atomic write changes the imported banks and selection. Progress lives separately.
  const key=base=>'zhifan.courses.v1.'+base.id;
  const empty=base=>({active:base.id,courses:[]});
  function read(base,storage,forWrite=false){
    let raw;
    try{raw=storage.getItem(key(base));}
    catch{
      check(!forWrite,'本地存储不可用，无法保存题库','storage');
      return empty(base);
    }
    if(raw==null)return empty(base);
    try{
      const saved=JSON.parse(raw);
      check(object(saved)&&Array.isArray(saved.courses),'题库列表格式有误');
      const ids=new Set([base.id]);
      for(const item of saved.courses){
        validate(item);
        check(!ids.has(item.id),'存在重复课程 ID');
        ids.add(item.id);
      }
      if(!ids.has(saved.active))saved.active=base.id;
      return saved;
    }catch{
      check(!forWrite,'本地题库列表损坏，已保留原始数据，请先备份','storage');
      return empty(base);
    }
  }
  function write(base,storage,saved){
    try{storage.setItem(key(base),JSON.stringify(saved));}
    catch{check(false,'题库保存失败，请检查本地存储权限和剩余空间','storage');}
  }
  function load(base,storage){
    const saved=read(base,storage);
    return saved.courses.find(d=>d.id===saved.active)||base;
  }
  function list(base,storage){
    return [base,...read(base,storage).courses].map(d=>({id:d.id,title:d.title,count:(d.cards?.length||0)+(d.quiz?.length||0)}));
  }
  function find(base,storage,id){
    if(id===base.id)return base;
    return read(base,storage,true).courses.find(x=>x.id===id)||null;
  }
  function select(base,storage,id){
    const saved=read(base,storage,true);
    const selected=id===base.id?base:saved.courses.find(d=>d.id===id);
    check(selected,'找不到所选题库','missing');
    saved.active=id;
    write(base,storage,saved);
    return selected;
  }
  function add(base,storage,data,replace=false){
    const d=validate(data);
    check(d.id!==base.id,'内置题库不能覆盖，请更换导入课程的 id','builtin');
    const saved=read(base,storage,true);
    const index=saved.courses.findIndex(x=>x.id===d.id);
    check(index===-1||replace===true,'该课程 ID 已存在，请确认是否更新题库','duplicate');
    if(index===-1)saved.courses.push(d);
    else saved.courses[index]=d;
    saved.active=d.id;
    write(base,storage,saved);
    return d;
  }
  return {validate,author,parse,load,list,find,select,add,normalizeStem,questionKey};
})();
if(typeof module!=='undefined')module.exports=Courses;
