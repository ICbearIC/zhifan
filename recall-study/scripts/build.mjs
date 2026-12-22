import { unlink, mkdir, readFile, writeFile, copyFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';
import { validate } from './validate.mjs';
import Media from '../src/media.js';
const root=fileURLToPath(new URL('../',import.meta.url));
const args=process.argv.slice(2);
const sourceFile=args.length&&args[0]!=='--pack'?args.shift():null;
const input=sourceFile?resolve(sourceFile):resolve(root,'content/course.json');
if(args.length&&(args[0]!=='--pack'||args.length>2))throw Error('Usage: node scripts/build.mjs [course.json] [--pack [output.json]]');
const pack=args.length?(args[1]?resolve(args[1]):resolve(root,'知返-储能题库.json')):null;
if(pack&&(!/\.json$/i.test(pack)||pack.toLowerCase()===input.toLowerCase()))throw Error('导出文件应为独立的 JSON 文件，不能覆盖源题库');
const raw=(await readFile(input,'utf8')).replace(/^\uFEFF/,'');
const {text,images}=Media.extract(raw);
const source=JSON.parse(text);
const data=validate(structuredClone(source));
const prompt=(await readFile(resolve(root,'content/知返通用制题提示词.txt'),'utf8')).trim();
const template=JSON.parse((await readFile(resolve(root,'content/题库模板.json'),'utf8')).replace(/^\uFEFF/,''));
validate(structuredClone(template));
// Inline images use complete data URLs. The original local slide set keeps its plain JPEG payloads.
const photos={...images};
if(data.photoSet==='photos'&&input===resolve(root,'content/course.json')){
  const pages=new Set(data.cards.concat(data.quiz).flatMap(x=>x.pages||[]));
  for(const n of [...pages].sort((a,b)=>a-b)){
    if(!Number.isSafeInteger(n)||n<1)throw Error('Invalid source page');
    if(Object.hasOwn(photos,n))continue;
    const path=resolve(root,'content/photos/slide_'+String(n).padStart(2,'0')+'.jpg');
    photos[n]=(await readFile(path)).toString('base64');
  }
}
// A page number can be a citation alone. Explicit figures must always be present.
for(const item of [...data.cards,...data.quiz]){
  for(const field of ['figureIds','imageIds']){
    const ids=item[field];
    if(ids===undefined)continue;
    if(!Array.isArray(ids))throw Error(item.id+' 的 '+field+' 应为图片编号数组');
    for(const id of ids){
      const [key]=Media.refs({figureIds:[id]},'question');
      if(!key||!Object.hasOwn(photos,key))throw Error(item.id+' 缺少有效图片 '+String(id));
    }
  }
}
if(pack){
  const portable={...source};
  delete portable.photoSet;
  delete portable.photos;
  portable.images=await Media.collect(data,photos);
  const output=JSON.stringify(portable);
  Media.extract(output+'\n');
  await writeFile(pack,output+'\n');
  console.log('已导出 '+pack+' · '+Object.keys(photos).length+' 张图片');
}
const target=resolve(root,'dist');
await mkdir(target,{recursive:true});
// Only the obsolete generated copy in dist, never the user's source.
await unlink(resolve(target,'meadow.png')).catch(e=>{if(e.code!=='ENOENT')throw e;});
const html=await readFile(resolve(root,'src/index.html'),'utf8');
// Use the HTML entry point as the asset manifest for both the WebView and the web.
const assets=new Set(Array.from(html.matchAll(/(?:href|src)="([\w-]+\.(?:js|css|svg|png))"/g),match=>match[1]));
for(const name of assets){
  if(name==='bank.js'||name==='photos.js')continue;
  await copyFile(resolve(root,'src',name),resolve(target,name));
}
const title=data.title.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
await writeFile(resolve(target,'index.html'),html.replaceAll('{{title}}',()=>title));
await writeFile(resolve(target,'bank.js'),'const AI_PROMPT = '+JSON.stringify(prompt)+';\nconst BANK_TEMPLATE = '+JSON.stringify(template)+';\nconst BANK = '+JSON.stringify(data,null,2)+';\n');
await writeFile(resolve(target,'photos.js'),'const CLASS_PHOTOS = '+JSON.stringify(photos)+';\n');
console.log(`已构建《${data.title}》 · ${data.topics.length} 章 · ${data.cards.length} 张记忆卡 · ${data.quiz.length} 道自测题`);
