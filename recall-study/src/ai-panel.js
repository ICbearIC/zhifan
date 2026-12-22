'use strict';
// Keep the prompt and user files local. AI generation happens in the tool the learner chooses.
let activeBatch=null;
function bankInput(){
  return '<input id="bankFile" type="file" hidden accept=".json,.txt,.tsv,application/json,text/plain">';
}
function repairPrompt(){
  const error=$('bankError')?.textContent||'请核对上一次的格式。';
  return '请修正上一批知返题库。导入器提示“'+error.slice(0,230)+'”。沿用上一条指令的中文字段，保持课程名和原资料含义。逐题检查答案、选项和解析。一题多问时每个小题都要附原文“公共题干”和完整条件，不能写“同上”，缺页时标记待核。挖空只在“问题”中使用 {{答案}}。如果输出被截断，先减少本批题量。只返回这一批完整且能被 JSON.parse 读取的一个 JSON 对象，不附加解释。';
}
async function copyStudyText(text){
  const status=$('copyStatus');
  status.textContent='';
  let ok=false;
  try{
    if(typeof window.ZhifanHost?.copyStudyText==='function'){
      window.ZhifanHost.copyStudyText(text);
      return;
    }
    if(window.navigator?.clipboard?.writeText){
      await window.navigator.clipboard.writeText(text);ok=true;
    }
  }catch{}
  if(!ok){
    const area=document.createElement('textarea');
    area.value=text;area.readOnly=true;
    area.setAttribute('aria-label','待复制的指令');
    area.style.cssText='position:fixed;left:0;top:0;width:1px;height:1px;opacity:0';
    $('dialog').appendChild(area);
    area.focus();area.select();
    try{ok=document.execCommand('copy');}catch{}
    if(ok)area.remove();
    else{
      area.style.cssText='';area.rows=5;
      status.textContent='未能自动复制，请长按下方已选文字并复制。';
      status.appendChild(area);area.select();return;
    }
  }
  status.textContent=text===AI_PROMPT?'已复制，去 AI 对话中粘贴并附上资料。':'已复制修正指令，发回刚才的 AI 对话即可。';
}
function aiPaste(value='',error=''){
  activeBatch=null;
  modal('导入 AI 结果',`<p>粘贴 AI 返回的整段内容，或选择它生成的 JSON 文件。每次导入一批，同名课程会自动追加新题。</p>
    <textarea id="aiResponse" rows="6" aria-label="AI 返回的完整题库" spellcheck="false" placeholder="在这里粘贴 AI 的完整回复，包括 JSON 代码块">${esc(value)}</textarea>
    <div class="actions bankActions"><button class="primary" data-act="reviewBatch">检查并预览</button><button class="secondary" data-act="readBank">导入文件</button></div>
    ${bankInput()}<p role="alert" id="bankError">${esc(error)}</p>
    <button class="small-link" id="fixPrompt" data-act="copyRepair" ${error?'':'hidden'}>复制修正指令</button>
    <div role="status" id="copyStatus"></div>
    <div class="bankTools"><button data-act="copyPrompt">${icon('copy',16)}复制制题提示词</button><button data-act="courses">返回我的题库</button></div>`,'wide aiDialog');
}
function showBatchImages(input){
  if(!activeBatch)return;
  const names=new Set(Array.from(input.files||[],f=>f.name.normalize('NFC').trim().toLowerCase()));
  const missing=activeBatch.missing.filter(s=>!names.has(s.normalize('NFC').trim().toLowerCase()));
  $('batchMatches').textContent=missing.length?'待配图 '+missing.length+' 张 · '+missing.slice(0,5).join('、')+(missing.length>5?' 等':'')+'。可先导入文字，之后在卡库补图。':'本批所需图片已匹配。';
}
async function reviewBatch(raw,fromFile=false){
  try{
    if(!raw.trim())throw Error('请先粘贴 AI 返回的完整 JSON 或选择题库文件。');
    if(raw.length>48*1024*1024)throw Error('文件超过 48 MiB，请分批导入。');
    let batch=AIImport.prepare(raw);
    if(!batch){
      const plain=AIImport.unwrap(raw);
      if(!/^\s*\{/.test(plain)&&!plain.includes('\t'))throw Error('未找到题库。请复制包含“课程”和“题目”的完整 JSON。');
      return importBank(plain);
    }
    const previous=Courses.find(BANK,localStorage,batch.data.id);
    if(previous===BANK)throw Error('和内置题库同名，请让 AI 更换课程名后再导入。');
    if(previous)batch=AIImport.prepare(raw,previous);
    const {data,added,skipped,progress}=batch;
    const missing=(await AIPictures.bind(data)).missing;
    if(!$('dialog').open)return;
    const fresh=[...data.cards.slice(previous?.cards.length||0),...data.quiz.slice(previous?.quiz.length||0)];
    const counts=Object.entries(Planner.labels).map(([k,t])=>[t,fresh.filter(x=>Planner.kind(x)===k).length]).filter(([,n])=>n);
    const summary=counts.map(([t,n])=>t+' '+n).join(' · ');
    activeBatch={...batch,raw,missing,previous,fromFile};
    modal('确认导入',`<section class="batchSummary"><span>${previous?'追加到已有题库':'新题库'}</span><h3>${esc(data.title)}</h3>
      <p>新增 <b>${added}</b> 题 · 重复跳过 ${skipped} 题 · 导入后共 ${data.cards.length+data.quiz.length} 题</p>
      ${summary?`<p>${esc(summary)}</p>`:''}</section>
      ${progress?`<p class="batchProgress">AI 整理进度 · ${esc(progress)}</p>`:''}
      ${fresh.length?`<details class="batchCheck"><summary>抽查新题和答案（前 ${Math.min(3,fresh.length)} 题）</summary>${fresh.slice(0,3).map(x=>`<div><small>${esc(data.topics[x.ch-1])} · ${esc(x.ref||'未注明出处')}</small>${x.stem?`<p>${esc(x.stem)}</p>`:''}<b>${esc(x.q)}</b>${x.kind==='cloze'?'':`<p>${esc(x.options?x.options[x.answer]:x.a)}</p>`}${x.note?`<p>${esc(x.note)}</p>`:''}</div>`).join('')}</details>`:''}
      ${missing.length?`<div class="attachBatch"><label>按文件名批量配图（可选）<input id="batchImages" type="file" accept="image/png,image/jpeg,image/webp,image/gif" multiple></label><p id="batchMatches"></p></div>`:''}
      <p>${previous?'保留已练题目、学习记录、图片和计划。':'默认每天 15 分钟，导入后到“调整计划”设置考试日期或训练目标。'}</p>
      <p role="alert" id="bankError"></p>
      <div class="actions bankActions"><button class="secondary" data-act="backBatch">返回检查</button><button class="primary" id="commitBatch" data-act="confirmBatch">${added||missing.length?'确认导入':'打开已有题库'}</button></div>`,'wide aiDialog');
    if(missing.length)showBatchImages($('batchImages'));
  }catch(e){
    if(fromFile)aiPaste(raw.length<=200000?raw:'',e.message||'无法读取这份题库。');
    else {bankError(e);if($('fixPrompt'))$('fixPrompt').hidden=false;}
  }
}
async function confirmBatch(){
  const current=activeBatch,button=$('commitBatch');
  if(!current||!button||button.disabled)return;
  button.disabled=true;
  try{
    const attachments=$('batchImages')?.files||[];
    const {data,images}=await AIPictures.bind(current.data,attachments);
    if(current.progress)data.aiProgress=current.progress;
    const latest=Courses.find(BANK,localStorage,data.id);
    if(JSON.stringify(latest)!==JSON.stringify(current.previous))throw Error('这门课刚刚发生了变化，请返回并重新预览。');
    if(Object.keys(images).length){
      const used=await Media.collect(data,images);
      if(new Blob([JSON.stringify({...data,images:used})]).size>48*1024*1024)throw Error('题库连图超过 48 MiB，请压缩图片再试。');
    }
    if($('commitBatch')!==button||!$('dialog').open)return;
    Courses.validate(data);
    if(Object.keys(images).length)await Media.save(data.id,images);
    if($('commitBatch')!==button||!$('dialog').open)return;
    Courses.add(BANK,localStorage,data,!!current.previous);
    if(current.previous&&current.added)refreshBankProgress(data.id);
    activeBatch=null;window.location.reload();
  }catch(e){bankError(e);}
  finally{button.disabled=false;}
}
