// From the project checkout: node recall-study/native/tests/travel-parity.cjs [--golden] [--write-golden]
'use strict';
const fs = require('node:fs'), path = require('node:path'), vm = require('node:vm');
const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');

const root = path.resolve(__dirname, '../..');
const goldenPath = path.join(__dirname, 'travel-golden.json');
const enginePath = path.join(root, 'src', 'glass-engine.js');
const lensPath = path.join(root, 'src', 'nav-lens.js');
const args = new Set(process.argv.slice(2));
const hasLegacySrc = fs.existsSync(enginePath) && fs.existsSync(lensPath);
const useGolden = args.has('--golden') || !hasLegacySrc;
const writeGolden = args.has('--write-golden');

function generateFromLegacySrc() {
  const source = name => fs.readFileSync(path.join(root, 'src', name + '.js'), 'utf8');
  const engine = vm.runInNewContext(source('glass-engine') + '\nStudyGlassEngine', {window:{},document:{}});

  // The actual 1.7.1 adapter drives both springs. Only DOM measurement and GPU output
  // are stubbed. A 230px bar has two 110px cells with centres at 60 and 170px.
  function fixture() {
    const canvas = {setAttribute(){},getContext:()=>({})};
    const document = {createElement:()=>canvas,createRange:()=>({selectNodeContents(){},getBoundingClientRect:()=>({})})};
    const mount = vm.runInNewContext(source('nav-lens') + '\nmountNavLens', {
      document, StudyGlassEngine:engine, getComputedStyle:()=>({getPropertyValue:()=>''})
    });
    const button = {lastChild:{},getBoundingClientRect:()=>({width:110,height:55}),
      querySelector:()=>({children:[],getBoundingClientRect:()=>({})})};
    const bar = {dataset:{active:'practice'},appendChild(){},querySelectorAll:()=>[button,button],
      getBoundingClientRect:()=>({left:0,top:720,width:230,height:65})};
    let view;
    const handle = mount(bar, {add:v=>view=v,resolveColor:()=>[1,1,1],wake(){}});
    return {view, handle, select(side){bar.dataset.active=side?'me':'practice';handle.select();}};
  }

  const frames = [], summary = [];
  for (const hz of [60,90,120]) {
    const {view, handle, select} = fixture();
    const tick = (target, held=false) => {
      const moving = view.step(1/hz,false);
      const lens = view.lens();
      const x = lens ? lens.cx + lens.left - 60 : target*110;
      // Invert the real adapter's height formula (press overshoot stays below its clamp).
      const lift = lens ? (lens.hy*2/55 - 1)/.35 : 0;
      frames.push({hz,target:target*110,held,x,lift,moving});
      return x;
    };
    function settle(side) {
      select(side);
      let t95;
      for (let i=1;i<=hz;i++) {
        const x = tick(side);
        if (Math.abs(x/110-side)<=.05 && !t95) t95=i;
        if (!view.lens()) return [t95,i].map(n=>(n*1000/hz).toFixed(2));
      }
      assert.fail('Reference did not settle in one second');
    }
    const tap = settle(1);
    assert.deepEqual(settle(0),tap);
    select(1);
    for (let i=0;i<hz/15;i++) tick(1);
    select(0);
    assert.ok(tick(0)<frames.at(-2).x);
    const reverse = settle(1);
    handle.press();
    for (let i=0;i<hz/5;i++) tick(1,true);
    for (const target of [.78,.35,.57,.12]) {
      handle.drag(target);
      for (let i=0;i<hz/15;i++) tick(target,true);
    }
    handle.release();
    const release = settle(0);
    summary.push({hz,tap,reverse,release});
  }
  return {summary, frames};
}

let frames, summary, mode;
if (useGolden) {
  assert.ok(fs.existsSync(goldenPath), 'Missing travel-golden.json: ' + goldenPath);
  const golden = JSON.parse(fs.readFileSync(goldenPath, 'utf8'));
  frames = golden.frames;
  summary = golden.summary;
  mode = 'golden';
} else {
  const live = generateFromLegacySrc();
  frames = live.frames;
  summary = live.summary;
  if (writeGolden) {
    fs.writeFileSync(goldenPath, JSON.stringify(live, null, 2) + '\n', 'utf8');
    console.log('Wrote golden baseline: ' + goldenPath + ' (' + frames.length + ' frames)');
    mode = 'live+write-golden';
  } else if (fs.existsSync(goldenPath)) {
    const golden = JSON.parse(fs.readFileSync(goldenPath, 'utf8'));
    assert.equal(golden.frames.length, frames.length, 'Golden frame count mismatch');
    for (let i = 0; i < frames.length; i++) {
      assert.deepEqual(frames[i], golden.frames[i], 'Live JS differs from golden at frame ' + i);
    }
    mode = 'live+golden';
  } else {
    mode = 'live';
  }
}

const dir = fs.mkdtempSync(path.join(__dirname,'.travel-'));
try {
  execFileSync('javac',['-encoding','UTF-8','-d',dir,
    path.join(root,'native/app/src/main/java/cn/zhifan/nativeapp/Spring.java'),
    path.join(__dirname,'TravelProbe.java')]);
  const input = frames.map(f=>[f.hz,f.target,+f.held].join(' ')).join('\n');
  const rows = execFileSync('java',['-cp',dir,'cn.zhifan.nativeapp.TravelProbe'], {input,encoding:'utf8'}).trim().split(/\r?\n/);
  assert.equal(rows.length,frames.length);
  let dx=0,dl=0;
  frames.forEach((f,i)=>{
    const [x,lift,moving] = rows[i].split(' ').map(Number);
    dx=Math.max(dx,Math.abs(f.x-x));
    dl=Math.max(dl,Math.abs(f.lift-lift));
    assert.ok(dx<1e-9 && dl<1e-10 && moving===+f.moving,
      'frame '+i+' reference '+JSON.stringify(f)+' Java '+rows[i]);
  });
  console.log('Simulated 95% / settled ms, relative to each final target change (' + mode + '):');
  for (const {hz,tap,reverse,release} of summary)
    console.log(hz+' Hz: tap '+tap.join('/')+', double reversal '+reverse.join('/')+', drag release '+release.join('/'));
  console.log(frames.length+' frames. Max |position error| '+dx+' px, |lift error| '+dl+'.');
} finally { fs.rmSync(dir,{recursive:true,force:true}); }
