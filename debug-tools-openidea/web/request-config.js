'use strict';

const requestConfig = (() => {
  const inherited = '@default';
  let global = {}, app = {}, names = [], choice = inherited, inline = '', scriptSnapshot = false;
  let version = 0, scriptVersion = 0, loading = false, recorded = false;

  const target = () => ({instance:connection?.instance});
  const selectedRows = rows => Object.fromEntries(rows.filter(([key,,on])=>on && key.trim())
    .map(([key,value])=>[key.trim(),value]));
  const methodRows = () => [...$('headers').children].map(row => {
    const [on,key,value] = row.querySelectorAll('input'); return [key.value,value.value,on.checked];
  });
  const effective = rows => Object.assign(Object.create(null),global.headers,app.headers,selectedRows(rows));
  function action(label, fn) {
    const button = make('button',label); button.type='button'; button.onclick=fn; return button;
  }
  function markHeaders() {
    const mark = $('requesttabs').querySelector('[data-tab=Header]');
    if (mark) { const n=Object.keys(effective(methodRows())).length; mark.textContent=n?'('+n+')':''; }
  }
  function headers() {
    const own = selectedRows(methodRows()), inheritedRows = [];
    for (const [scope, entries] of [['全局',global.headers],['连接',app.headers]]) {
      for (const [key,value] of Object.entries(entries||{})) {
        if (Object.hasOwn(own,key) || scope==='全局' && Object.hasOwn(app.headers||{},key)) continue;
        const row=make('div'); row.className='inheritedHeader';
        const badge=make('span',scope); badge.className='headerOrigin';
        row.append(badge,make('code',key),make('code',value),action('覆盖',()=>{addHeader(key,value);headers();}));
        inheritedRows.push(row);
      }
    }
    $('inheritedHeaders').replaceChildren(...inheritedRows);
    const scope=$('headerScope').value, shared=scope==='global'?global:app;
    $('writeHeader').disabled=scope==='connection'&&!connection;
    $('sharedHeaders').replaceChildren(...Object.entries(shared.headers||{}).map(([key,value])=>{
      const row=make('div'); row.className='sharedHeader';
      row.append(make('code',key),make('code',value),action('编辑',()=>{
        $('sharedHeaderName').value=key; $('sharedHeaderValue').value=value; $('sharedHeaderValue').focus();
      }),action('删除',()=>updateHeader(scope,key,null)));
      return row;
    }));
    markHeaders();
  }
  async function updateHeader(scope,name,value) {
    if (!name.trim()) {notice('请输入 Header 名称'); return;}
    const stamp=version;
    try {
      const config=await call('updateHeader',{...target(),scope,name,value});
      if (stamp!==version) return;
      if (scope==='connection') app=config; else global=config;
      headers(); notice();
    } catch(e) {if (stamp===version) notice(errorText(e));}
  }
  function decorate(row,key,value) {
    const badge=make('span','方法'); badge.className='headerOrigin';
    const move = make('select'); move.setAttribute('aria-label','移动请求头到其他范围');
    move.add(new Option('移动到…','')); move.add(new Option('当前连接','connection')); move.add(new Option('全局','global'));
    move.onchange=async()=>{
      const scope=move.value; move.value=''; if (!scope || !key.value.trim()) return;
      const stamp=version;
      try {
        const config=await call('updateHeader',{...target(),scope,name:key.value.trim(),value:value.value});
        if (stamp!==version) return;
        if (scope==='connection') app=config; else global=config;
        row.remove(); headers(); notice();
      } catch(e) {if (stamp===version) notice(errorText(e));}
    };
    row.prepend(badge); row.append(move);
  }

  function renderScripts() {
    const select=$('aroundChoice'), defaultName=app.defaultScript||'';
    select.replaceChildren(new Option('连接默认'+(defaultName?' · '+defaultName:''),inherited),new Option('内联脚本',''));
    for (const name of names) select.add(new Option(name.replace(/\.java$/,''),name));
    if (choice!==inherited && choice && !names.includes(choice)) select.add(new Option(choice+'（当前草稿）',choice));
    select.value=choice;
    $('defaultAround').disabled=!connection || choice===inherited || !!choice&&!names.includes(choice);
  }
  async function readScript() {
    const n=++scriptVersion, stamp=version;
    const name=choice===inherited?app.defaultScript:choice;
    loading=false;
    if (!name) {
      $('script').value=choice===''?inline:''; updateRequestMarks(); refresh(); return;
    }
    loading=true; refresh();
    try {
      const source=await call('readAroundScript',{name});
      if (n===scriptVersion && stamp===version) { $('script').value=source; scriptSnapshot=true; notice(); }
    } catch(e) {
      if (n===scriptVersion && stamp===version) {
        // Keep an existing draft editable if its original file is no longer available.
        choice=''; inline=$('script').value; renderScripts(); notice(errorText(e));
      }
    } finally {
      if (n===scriptVersion && stamp===version) { loading=false; updateRequestMarks(); refresh(); }
    }
  }
  function restore(form, fromRecord) {
    recorded=fromRecord;
    version++; scriptVersion++; loading=false; app={}; global={}; names=[];
    choice=form.scriptSource??(form.script?'':inherited); inline=choice===''?(form.script||''):'';
    scriptSnapshot=!!form.script || (choice!==inherited && typeof form.script==='string');
    renderScripts(); headers();
  }
  async function reload(reloadFiles=false) {
    const stamp=++version; scriptVersion++; loading=false;
    try {
      const [settings,scripts]=await Promise.all([call('requestSettings',target()),call('listAroundScripts')]);
      if (stamp!==version) return;
      global=settings.global||{}; app=settings.connection||{}; names=scripts;
      renderScripts(); headers();
      if (reloadFiles) recorded=false;
      if (choice!=='' && (reloadFiles || !scriptSnapshot)) await readScript();
    } catch(e) {if (stamp===version) notice(errorText(e));}
  }
  function selectTarget() {
    version++; scriptVersion++; loading=false; app={};
    if (choice===inherited) {scriptSnapshot=false; $('script').value='';}
    headers(); renderScripts();
  }
  function bind() {
    $('headers').addEventListener('input',()=>{headers();queueMicrotask(markHeaders);});
    $('headerScope').onchange=headers;
    $('writeHeader').onclick=()=>updateHeader($('headerScope').value,$('sharedHeaderName').value,$('sharedHeaderValue').value);
    $('refreshAround').onclick=()=>reload(true);
    $('aroundChoice').onchange=()=>{
      if (choice==='') inline=$('script').value;
      choice=$('aroundChoice').value; scriptSnapshot=false; recorded=false; renderScripts(); readScript();
    };
    $('script').addEventListener('input',()=>{
      scriptVersion++; loading=false; choice=''; inline=$('script').value; scriptSnapshot=true; renderScripts(); refresh();
    });
    $('defaultAround').onclick=async()=>{
      const stamp=version;
      try {
        const config=await call('setDefaultAround',{...target(),scope:'connection',name:choice});
        if(stamp===version){app=config;renderScripts();status('连接默认脚本已保存',true);}
      } catch(e){if(stamp===version)notice(errorText(e));}
    };
  }
  async function submittedScript() {
    const name=choice===inherited?app.defaultScript:choice;
    return !name || recorded ? $('script').value : await call('readAroundScript',{name});
  }
  return {bind,restore,reload,selectTarget,headers,decorate,effective,markHeaders,submittedScript,
    get choice(){return choice;},get loading(){return loading;}};
})();
