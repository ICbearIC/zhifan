'use strict';
// Translate the short, Chinese AI response into the same bank used by every other importer.
const AIImport=(()=>{
  const courses=typeof module!=='undefined'&&module.exports?require('./courses.js'):Courses;
  const field=s=>typeof s==='string'?s.trim():'';
  const record=x=>x!==null&&typeof x==='object'&&!Array.isArray(x);
  const types=new Map([
    ['闪卡','cards'],['记忆闪卡','cards'],['名词解释','terms'],['挖空','cloze'],['填空','cloze'],
    ['计算','math'],['单选','quiz'],['选择','quiz'],['判断','judge']
  ]);
  const fail=(i,reason)=>{throw Error('第 '+i+' 题'+reason);};

  // Remove only an outer response envelope. Do not interpret arbitrary JavaScript or
  // remove characters inside JSON strings. Multiple objects must not be silently truncated.
  function unwrap(raw){
    if(typeof raw!=='string')return raw;
    const text=raw.trim();
    if((text.startsWith('{')&&text.endsWith('}'))||text.startsWith('['))return raw.replace(/^\uFEFF/,'');
    const fenced=[...text.matchAll(/^[ \t]*\x60{3}(?:json|jsonc)?[ \t]*\r?\n([\s\S]*?)^[ \t]*\x60{3}[ \t]*\r?$/gim)];
    if(fenced.length>1)throw Error('一次只导入一批，请分别复制每段 JSON。');
    if(fenced.length===1)return fenced[0][1].trim();
    const i=text.search(/\{\s*"(?:课程|题目|title|id|topics|cards|quiz|origin|defaults|images)"\s*:/);
    const j=text.lastIndexOf('}');
    if(i>=0&&j>i&&!text.slice(0,i).includes('\t'))return text.slice(i,j+1);
    return raw.replace(/^\uFEFF/,'');
  }
  function boolean(value,i,judge=false){
    if(!judge&&(value==null||value===''))return false;
    const word=String(value).trim().toLowerCase();
    if(['true','对','正确','是','√','✓','✔'].includes(word)||(!judge&&['1','重点'].includes(word)))return true;
    if(['false','错','错误','否','×','✗','✘'].includes(word)||(!judge&&['0','非重点'].includes(word)))return false;
    fail(i,judge?'的判断答案请写“正确”或“错误”。':'的重点请用 true 或 false。');
  }
  function files(value,i,name){
    if(value==null||value==='')return [];
    const list=Array.isArray(value)?value:[value];
    return [...new Set(list.map(v=>{
      const f=field(v);
      if(!/^[^\\/:*?"<>|\x00-\x1f]+\.(?:jpe?g|png|webp|gif)$/i.test(f))fail(i,'的'+name+'应为不带路径的图片文件名，如 slide_01.jpg。');
      return f;
    }))];
  }
  function choice(row,i){
    if(!Array.isArray(row.选项)||row.选项.length!==4)fail(i,'单选需要四个不同的选项。');
    const raw=row.选项.map(field);
    // Strip only a complete set of labels. In "A child" or "B 型", the first word may be content.
    const markers=raw.map(v=>/^(?:[（(]([a-dA-DＡ-Ｄａ-ｄ])[)）]|([a-dA-DＡ-Ｄａ-ｄ])(?:[.．、:：)）]|\s))\s*/.exec(v));
    const labelled=markers.every(Boolean);
    if(labelled&&markers.some((m,n)=>(m[1]||m[2]).normalize('NFKC').toUpperCase()!=='ABCD'[n]))fail(i,'的选项序号应按 A、B、C、D 排列。');
    const options=labelled?raw.map((v,n)=>v.slice(markers[n][0].length)):raw;
    if(!options.every(Boolean)||new Set(options).size!==4)fail(i,'单选需要四个不同且非空的文字选项。');
    const a=field(row.答案);
    const marker=/^[（(]?([a-dA-DＡ-Ｄａ-ｄ])(?:[)）.．、:：]\s*|\s+|$)(.*)$/.exec(a);
    const answer=marker?'ABCD'.indexOf(marker[1].normalize('NFKC').toUpperCase()):options.indexOf(a);
    if(answer<0||(marker&&marker[2]&&marker[2]!==options[answer]))fail(i,'的答案应为与选项一致的 A、B、C 或 D。');
    return {answer,options};
  }
  function translate(row,i){
    if(!record(row))fail(i,'必须是一条完整的题目对象。');
    const kind=types.get(field(row.题型).replace(/题$/,''));
    if(!kind)fail(i,'的题型须为闪卡、名词解释、挖空、计算、单选或判断。');
    const q=field(row.问题);
    if(!q)fail(i,'缺少“问题”。');
    const item={kind,q,topic:field(row.章节)||'未分章',key:boolean(row.重点,i),ref:field(row.出处)};
    const stems=[row.公共题干,row.大题题干,row.stem].filter(v=>v!==undefined);
    if(stems.length){
      if(new Set(stems).size>1)fail(i,'有多个不同的公共题干，请核对后只保留一个。');
      item.stem=stems[0];
      courses.normalizeStem(item,'第 '+i+' 题');
      if(/^(?:同上|同上题|见上题|见前题|同前题|略)[。.]?$/.test(item.stem||''))fail(i,'的公共题干请写全原文，不能省略或引用上题。');
    }
    if(kind==='quiz'||kind==='judge'){
      if(kind==='quiz')Object.assign(item,choice(row,i));
      else {item.options=['正确','错误'];item.answer=boolean(row.答案,i,true)?0:1;}
      item.why=field(row.解析);
      if(!item.why)fail(i,'缺少“解析”，请写明正确答案的依据。');
    }else if(kind==='cloze'){
      const parts=item.q.split(/\{\{([^{}]+)\}\}/g);
      if(parts.length<3||parts.some((p,n)=>/[{}]/.test(p)||(n%2&&!p.trim())))fail(i,'挖空须在问题中用 {{答案}} 标出每个空，不要使用其他花括号。');
    }else{
      item.a=typeof row.答案==='number'?String(row.答案):field(row.答案);
      if(!item.a)fail(i,'缺少“答案”。');
    }
    const extra={};
    for(const [name,key] of [['考点','concept'],['来源','sourceType'],['说明','note']]){
      if(field(row[name]))extra[key]=field(row[name]);
    }
    if(extra.concept==='prototype'||Object.hasOwn(Object.prototype,extra.concept))fail(i,'的考点名称为保留字，请换个名称。');
    for(const [name,key] of [['题图','figureFiles'],['参考图','referenceFiles']]){
      const names=files(row[name],i,name);
      if(names.length)extra[key]=names;
    }
    return {item,extra};
  }
  const answerText=x=>field(x.options?x.options[x.answer]:x.a);
  function prepare(raw,previous=null){
    if(typeof raw!=='string'||!/"(?:课程|题目)"\s*:/.test(raw))return null;
    const text=unwrap(raw);
    if(!/^\s*[\[{]/.test(text))return null;
    let input;
    try{input=JSON.parse(text);}
    catch(e){
      const pos=e.message.match(/position (\d+)/)?.[1];
      const index=pos?(text.slice(0,Number(pos)+5).match(/"题型"\s*:/g)||[]).length:0;
      throw Error('JSON 格式错误'+(index?'，请检查第 '+index+' 题附近':'')+'。请让 AI 返回一个完整对象，用英文双引号、去掉末尾逗号并正确转义换行。');
    }
    if(!record(input)||(!Object.hasOwn(input,'课程')&&!Object.hasOwn(input,'题目')))return null;
    const title=field(input.课程);
    if(!title)throw Error('缺少“课程”，请填写这套题库的课程名称。');
    if(!Array.isArray(input.题目)||!input.题目.length)throw Error('“题目”应是包含至少一道题的数组。');
    if(input.题目.length>5000)throw Error('每套题库最多 5,000 题，请按课程拆分。');
    const meta={title,goal:'memory',minutes:15};
    const rows=[],seen=new Map();
    if(previous){
      // Use the exact same label algorithm as Courses.author, without modifying previous.
      const expected=courses.author(null,meta,{kind:'cards',q:'Q',a:'A'}).id.replace(/^user-/,'ai-');
      if(previous.id!==expected||previous.title!==title)throw Error('课程没有匹配，请核对两批的“课程”名称。');
      for(const x of [...previous.cards||[],...previous.quiz||[]])seen.set(courses.questionKey(x,previous.topics[x.ch-1]),answerText(x));
    }
    input.题目.forEach((row,index)=>{
      const entry=translate(row,index+1);
      const x=entry.item,k=courses.questionKey(x,x.topic),a=answerText(x);
      if(seen.has(k)){
        if(seen.get(k)!==a)fail(index+1,'与同一章已有题目答案冲突，请核对后再导入。原题未更改。');
        return;
      }
      seen.set(k,a);
      rows.push(entry);
    });
    // Courses.author keeps the two arrays separate and appends questions in batch order.
    const existing=previous?JSON.parse(JSON.stringify(previous)):null;
    const offsets={cards:existing?.cards?.length||0,quiz:existing?.quiz?.length||0};
    const data=rows.length?courses.author(existing,meta,rows.map(e=>e.item)):existing;
    if(!existing)data.id=data.id.replace(/^user-/,'ai-');
    else if(existing.defaults)data.defaults=existing.defaults;
    else delete data.defaults;
    for(const {item,extra} of rows){
      const group=item.options?'quiz':'cards';
      Object.assign(data[group][offsets[group]++],extra);
    }
    return {data:courses.validate(data),added:rows.length,skipped:input.题目.length-rows.length,progress:field(input.进度)};
  }
  return {prepare,unwrap};
})();
if(typeof module!=='undefined')module.exports=AIImport;
