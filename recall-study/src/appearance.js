'use strict';
// Visual preferences belong to this device, independent of the active course.
const Appearance=(()=>{
  const key='zhifan.appearance.v1';
  const themes=[
    {id:'ice',name:'清透',color:'#F5F5F7'},
    {id:'paper',name:'纸墨',color:'#F8F5EE'},
    {id:'night',name:'夜读',color:'#080809'}
  ];
  let active=themes[0],glass=true;
  try{
    const prefs=JSON.parse(localStorage.getItem(key)||'{}');
    active=themes.find(t=>t.id===prefs.theme)||active;
    glass=prefs.glass!==false;
  }catch{}
  function apply(){
    const root=document.documentElement;
    if(root){
      root.dataset.theme=active.id;
      root.dataset.glass=String(glass);
      document.querySelector('meta[name="theme-color"]')?.setAttribute('content',active.color);
    }
    window.ZhifanHost?.setAppearance?.(active.id);
  }
  function choose(act,val){
    if(act==='setTheme')active=themes.find(t=>t.id===val)||active;
    else if(act==='setGlass')glass=!glass;
    else return;
    apply();
    try{localStorage.setItem(key,JSON.stringify({theme:active.id,glass}));}
    catch{toast('已应用外观，本机暂时无法保存');}
    const main=$('main');
    for(const el of main.querySelectorAll?.('[data-act="setTheme"]')||[]){
      el.setAttribute('aria-pressed',String(active.id===el.dataset.val));
    }
    main.querySelector?.('[data-act="setGlass"]')?.setAttribute('aria-checked',String(glass));
  }
  // Use the same palette tokens as the home screen, even for unselected themes.
  function preview(t){
    return `<svg class="swatch" data-theme="${t.id}" viewBox="0 0 104 192" aria-hidden="true" focusable="false">
      <rect x="1.5" y="1.5" width="101" height="189" rx="19" fill="${t.color}" stroke="#77777c" stroke-width="2.5"/>
      <rect x="39" y="7" width="26" height="6.5" rx="3.25" fill="#101011"/>
      <text x="12" y="35" fill="var(--navy)" font-size="10" font-weight="700">今日练习</text>
      <path d="M13 42h30" fill="none" stroke="var(--quiet)" stroke-width="2" stroke-linecap="round"/>
      <g fill="none" stroke-width="3">
        <circle cx="80" cy="34" r="10" stroke="var(--track)"/>
        <circle cx="80" cy="34" r="10" stroke="var(--blue)" stroke-linecap="round" stroke-dasharray="42 63" transform="rotate(-90 80 34)"/>
      </g>
      <rect x="11" y="54" width="82" height="16" rx="8" fill="var(--blue)"/>
      <path d="M39 59.5v5l4-2.5z" fill="white"/>
      <path d="M48 62h16" stroke="white" stroke-width="2" stroke-linecap="round"/>
      <rect x="10" y="80" width="84" height="65" rx="9" fill="var(--surface)"/>
      <path d="M29 102h60m-60 21h60" stroke="var(--line)" fill="none"/>
      ${[32,24,37].map((width,i)=>`<g transform="translate(0 ${91.5+i*21})">
        <circle cx="20.5" r="3.5" fill="${i===0?'var(--blue)':'none'}" stroke="${i===0?'var(--blue)':'var(--quiet)'}"/>
        ${i===0?'<path d="m18.8 0 1.2 1.3 2.4-2.6" fill="none" stroke="white" stroke-width="1.1"/>':''}
        <path d="M30 0h${width}" stroke="var(--text)" stroke-width="2.8" stroke-linecap="round" opacity=".8"/>
        <path d="M79 0h7" stroke="var(--quiet)" stroke-width="2" stroke-linecap="round"/>
      </g>`).join('')}
      <rect x="24" y="156" width="56" height="16" rx="8" fill="var(--surface)" stroke="var(--line)"/>
      <rect x="26" y="158" width="26" height="12" rx="6" fill="var(--pale)"/>
      <path d="M35 164h8" stroke="var(--blue)" stroke-width="2.8" stroke-linecap="round"/>
      <path d="M61 164h8" stroke="var(--quiet)" stroke-width="2.8" stroke-linecap="round"/>
      <rect x="35" y="183" width="34" height="2.5" rx="1.25" fill="var(--navy)"/>
    </svg>`;
  }
  function glassNote(){
    if(!glass)return '底栏和练习按钮已使用实色。';
    if(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)return '已按系统设置减少动态效果。';
    const renderer=document.getElementById('bar')?.dataset?.renderer;
    if(renderer==='webgl2')return '滑动底栏可看到透镜放大效果。轻点练习按钮，松手时会回弹。';
    if(renderer==='css')return '底栏和练习按钮使用轻量玻璃效果。';
    return '在底栏和练习按钮上使用液态玻璃。';
  }
  function screen(){
    return `<button class="backPersonal" data-act="go" data-val="me">${icon('back',18)}我</button>
      <section class="looks"><h1>外观</h1>
      <div class="swatches" role="group" aria-label="主题">
        ${themes.map(t=>`<button data-act="setTheme" data-val="${t.id}" aria-pressed="${active.id===t.id}">
          ${preview(t)}<span>${t.name}</span>
          <span class="themeCheck" aria-hidden="true">${icon('check',15)}</span></button>`).join('')}
      </div>
      <button class="glassChoice" data-act="setGlass" role="switch" aria-checked="${glass}" aria-label="液态玻璃" aria-describedby="glassNote">
        液态玻璃<i aria-hidden="true"></i>
      </button>
      <p id="glassNote">${glassNote()}</p></section>`;
  }
  apply();
  return {choose,screen,glassNote,get name(){return active.name;}};
})();
