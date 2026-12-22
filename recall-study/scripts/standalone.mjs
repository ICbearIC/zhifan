// Run after build.mjs. Embed only the static assets from the current dist.
import {readFile,writeFile} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';
const root=fileURLToPath(new URL('../',import.meta.url));
const read=name=>readFile(resolve(root,'dist',name),'utf8');
const data=async(name,type)=>'data:image/'+type+';base64,'+(await readFile(resolve(root,'dist',name))).toString('base64');
let html=await read('index.html');
const logo=await data('logo.svg','svg+xml');
html=html.replaceAll('logo.svg',logo);
const scripts=Array.from(html.matchAll(/<script defer src="([\w-]+\.js)"><\/script>/g),m=>m[1]);
for(const [,name] of html.matchAll(/<link rel="stylesheet" href="([\w-]+\.css)">/g)){
  const css=await read(name);
  html=html.replace(`<link rel="stylesheet" href="${name}">`,()=>'<style>'+css+'</style>');
}
html=html.replace(/<script defer src="[^"]+"><\/script>/g,'');
const blocks=[];
for(const name of scripts){
  const code=(await read(name)).replaceAll('logo.svg',logo).replace(/<\/script/gi,'<\\/script');
  blocks.push('<script>'+code+'</script>');
}
html=html.replace('</body>',()=>blocks.join('\n')+'\n</body>');
const file=process.argv[2]?resolve(process.argv[2]):resolve(root,'study.html');
await writeFile(file,html);
console.log('已生成 '+file);
