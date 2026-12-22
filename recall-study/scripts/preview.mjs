import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
const types={html:'text/html',css:'text/css',js:'text/javascript',svg:'image/svg+xml',png:'image/png'};
const port=Number(process.env.PORT||4173);
createServer(async(req,res)=>{
  try {
    const name=req.url.split('?')[0].slice(1)||'index.html';
    if(!/^[a-z0-9_-]+\.(html|css|js|svg|png)$/.test(name)) throw Error();
    const file=await readFile(new URL('../dist/'+name,import.meta.url));
    res.writeHead(200,{'Content-Type':types[name.split('.')[1]],'Cache-Control':'no-store'});
    res.end(file);
  }catch{ res.writeHead(404); res.end(); }
}).listen(port,'127.0.0.1',()=>console.log('http://127.0.0.1:'+port+'/'));
