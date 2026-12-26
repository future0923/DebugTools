'use strict';
const $ = id => document.getElementById(id);
const make = (tag, text) => Object.assign(document.createElement(tag), {textContent: text ?? ''});
const panes = {Param:'param', Header:'headerpane', Script:'scriptpane', 'XXL-JOB':'jobpane', Trace:'tracepane', Stream:'streampane'};
const draftCache = new Map();
const tabState = new Map();
const calls = new Map();
const inspectedResults = new WeakMap();
// The IDE broadcasts view messages to every project window.
const frameId = crypto.getRandomValues(new Uint32Array(4)).join('.');
let context, connection, methods = [], invocation, epoch = 0, seq = 0, busy = false;
let responseEpoch = 0;
const isDeploy = () => context?.mode === 'reload-dialog';
function call(op, fields = {}) {
  const n = frameId + '/' + ++seq;
  const savedPorts = op === 'attachLocalJvm' ? {} : {httpPort:Number($('http').value), tcpPort:Number($('tcp').value)};
  const request = {op, seq:n, id:context?.id, ...savedPorts, ...fields};
  return new Promise((resolve,reject) => {
    const timeout = setTimeout(() => {
      calls.delete(n); reject(new Error('宿主响应超时，请检查 OpenIDEA 插件日志。'));
    }, op === 'addFile' ? 600000 : 65000);
    calls.set(n, {resolve, reject, timeout});
    try { openidea.postMessage(JSON.stringify(request)); }
    catch (error) { clearTimeout(timeout); calls.delete(n); reject(error); }
  });
}
function notice(text = '') { $('notice').textContent = text; $('notice').hidden = !text; }
function status(text, feedback = false) {
  $('footstate').textContent = text;
  $('footstate').parentElement.classList.toggle('feedback',feedback);
}
function errorText(error) { return String(error?.message || error); }
function tabs(container, labels, selected, action) {
  container.replaceChildren(...labels.map(label => {
    const button = make('button',label);
    button.classList.toggle('active',label === selected);
    button.setAttribute('aria-pressed',String(label === selected));
    button.onclick = () => action(label);
    return button;
  }));
}
let requestPage = 'Param', resultPage = 'ToString';
function tabRequest(label) {
  requestPage = label;
  const labels = Object.keys(panes).filter(name => name !== 'Stream' || streamSupported(context?.source));
  if (!labels.includes(label)) requestPage = label = 'Param';
  tabs($('requesttabs'),labels,label,tabRequest);
  for (const [index,button] of [...$('requesttabs').children].entries()) {
    const name = labels[index];
    if (name === 'XXL-JOB') button.textContent = 'XxlJob';
    const mark = make('span'); mark.className = 'tabmark'; mark.dataset.tab = name;
    button.append(mark);
  }
  updateRequestMarks();
  requestConfig.markHeaders();
  for (const [key,id] of Object.entries(panes)) $(id).hidden = key !== label;
  $('paramtools').hidden = label !== 'Param';
  if (label === 'Param') paramEditor.refresh();
}
function formatJson(text) {
  JSON.parse(text);
  // Preserve numeric literals, including Java longs outside JavaScript's safe integer range.
  const tokens = text.match(/"(?:\\.|[^"\\])*"|[^\s{}\[\],:]+|[{}\[\],:]/g) || [];
  let depth = 0, result = '';
  const newline = () => '\n' + '    '.repeat(depth);
  for (let i = 0; i < tokens.length; i++) {
    const t = tokens[i];
    if (t === '{' || t === '[') {
      result += t; depth++;
      if (tokens[i+1] !== '}' && tokens[i+1] !== ']') result += newline();
    } else if (t === '}' || t === ']') {
      depth--;
      if (tokens[i-1] !== '{' && tokens[i-1] !== '[') result += newline();
      result += t;
    } else result += t === ',' ? ',' + newline() : t === ':' ? ': ' : t;
  }
  return result;
}
function javaType(type) {
  const primitive = {I:'int',B:'byte',J:'long',Z:'boolean',D:'double',F:'float',C:'char',S:'short'};
  const dims = type.match(/^\[+/)?.[0].length || 0;
  const base = type.slice(dims);
  return (dims ? primitive[base] || base.slice(1,-1) : base).replaceAll('$','.') + '[]'.repeat(dims);
}
function sample(mode = 'simple') {
  const source = context.source;
  const selected = methods[Number($('signature').value)];
  const matching = !selected || selected.parameterTypes.every((t,i) => {
    const declared = source.parameters[i].type.replace(/<.*>/g,'').replace(/\s/g,'').replace(/\.\.\.$/,'[]');
    return javaType(t) === declared || javaType(t).endsWith('.'+declared);
  });
  if (matching && source.examples?.[mode]) {
    paramEditor.setText(JSON.stringify(source.examples[mode],null,4)); return;
  }
  if (mode !== 'simple') { notice('请选择与当前源码匹配的方法签名后生成字段示例。'); return; }
  const m = methods[Number($('signature').value)];
  const params = context.source.parameters || [];
  const entries = params.map((p,i) => {
    const type = javaType(m?.parameterTypes[i] || p.type);
    const name = type.replace(/^java\.lang\./,'');
    let content, kind = 'simple';
    if (['boolean','Boolean'].includes(name)) content = false;
    else if (/^(byte|short|int|long|float|double|Byte|Short|Integer|Long|Float|Double)$/.test(name)) content = 0;
    else if (['char','Character','String'].includes(name)) content = '';
    else {kind = 'json_entity'; content = /\[\]|(?:List|Set|Collection)(?:<|$)/.test(type) ? [] : {};}
    return [p.name,{type:kind,content}];
  });
  paramEditor.setText(JSON.stringify(Object.fromEntries(entries),null,4));
}
function addHeader(name = '', value = '', enabled = true) {
  const row = make('div'), on = make('input'), key = make('input'), val = make('input'), remove = make('button');
  on.type = 'checkbox'; on.checked = enabled; on.setAttribute('aria-label','启用请求头');
  key.type = val.type = 'text'; key.placeholder = 'Header 名称'; val.placeholder = '值';
  key.value = name; val.value = value; remove.className = 'removeheader'; remove.title = '删除请求头'; remove.setAttribute('aria-label',remove.title); remove.onclick = () => {row.remove(); updateRequestMarks();requestConfig.headers();};
  row.append(on,key,val,remove); requestConfig.decorate(row,key,val); $('headers').append(row);
}
function draft() {
  return {paramText:$('params').value, streamDefault:$('streamDefault').value, streamPath:$('streamPath').value, headers:[...$('headers').children].map(row => {
    const [on,k,v] = row.querySelectorAll('input'); return [k.value,v.value,on.checked];
  }), script:$('script').value, scriptSource:requestConfig.choice, job:$('job').value, webcontext:$('webcontext').checked,
    trace:$('trace').checked, sql:$('sql').checked, mybatis:$('mybatis').checked, skip:$('skip').checked,
    depth:$('depth').value, include:$('include').value, exclude:$('exclude').value};
}
function applyDraft(d = {}, fromRecord = false) {
  if (typeof d.paramText === 'string') { paramEditor.setText(d.paramText); } else sample(context.source.examples?.all ? 'all' : 'simple');
  $('headers').replaceChildren(); (d.headers || []).forEach(row => addHeader(...row));
  if (!$('headers').children.length) addHeader();
  for (const k of ['webcontext','trace','sql','mybatis','skip']) $(k).checked = !!d[k];
  for (const k of ['script','job','include','exclude']) $(k).value = d[k] || '';
  $('depth').value = d.depth || '1';
  $('streamDefault').value = d.streamDefault === 'Aggregate' ? 'Aggregate' : 'Events';
  $('streamPath').value = d.streamPath || '$';
  updateRequestMarks();
  requestConfig.restore(d, fromRecord);
}
function refresh() {
  const ready = !!connection && !!$('loader').value;
  $('run').disabled = busy || !ready || (isDeploy() ? !deployment.selected().length : requestConfig.loading || $('signature').value === '');
  deployment.controls(busy,!$('run').disabled);
  for (const id of ['http','tcp','application','signature','save']) $(id).disabled = busy;
  $('loader').disabled = busy || !connection;
  $('ports').querySelector('button').disabled = busy;
  for (const b of $('methodtools').querySelectorAll('button')) b.disabled = busy;
  for (const button of $('rail').children) button.disabled = busy;
}
function listMethods() {
  if (!connection) $('loader').replaceChildren(new Option('Select application first',''));
  const c = connection?.classes.find(x => x.classLoaderIdentity === $('loader').value);
  const select = $('signature'); select.replaceChildren(); methods = [];
  if (!isDeploy() && context?.source) {
    const s = context.source;
    methods = (c?.methods || []).filter(m => !m.bridge && !m.synthetic && m.name === s.method && m.parameterTypes.length === s.parameters.length);
    const matches = methods.map((m,i) => m.parameterTypes.every((t,j) => {
      const declared = s.parameters[j].type.replace(/<.*>/g,'').replace(/\s/g,'').replace(/\.\.\.$/,'[]');
      return javaType(t) === declared || javaType(t).endsWith('.'+declared);
    }) ? i : -1).filter(i=>i>=0);
    const shortOwner = s.className.split(/[.$]/).pop();
    const sourceTypes = s.parameters.map(p=>p.type);
    function addOption(types, returnType, value) {
      const option = new Option(methodSignature(shortOwner,s.method,types,returnType),value);
      option.title = methodSignature(s.className,s.method,types,returnType);
      select.add(option);
    }
    addOption(sourceTypes,s.returnType,'');
    methods.forEach((m,i) => {
      const fromSource = matches.length === 1 && i === matches[0];
      addOption(fromSource ? sourceTypes : m.parameterTypes, (fromSource && s.returnType) || m.returnType, String(i));
    });
    const overloads = [...select.options].slice(1);
    const captions = overloads.map(option => option.text);
    overloads.forEach((option,i) => {
      if (captions.indexOf(captions[i]) === captions.lastIndexOf(captions[i])) return;
      // Different packages can define the same short type name. Keep these overloads distinguishable.
      const parameters = methods[i].parameterTypes.map(javaType).join(', ');
      option.text = shortOwner+'#'+s.method+'('+parameters+')'+(methods[i].returnType ? ': '+displayType(methods[i].returnType) : '');
      option.title = option.text;
    });
    if (matches.length === 1) select.value = String(matches[0]);
    if (c && !methods.length) notice(c.metadataError || (c.methodsTruncated ? '目标类的方法超过 Agent 返回的 200 个，当前签名未出现在列表中。' : '运行版本中未找到此签名，请检查源码或先热重载。'));
    else if (c && select.value === '') notice('请选择要运行的重载签名。');
  }
  updateSignatureField();
  $('loader').title = $('loader').selectedOptions[0]?.title || '';
  refresh();
}
// Switching method tabs keeps their results. Replacement, disconnect and close end ownership.
function discardDisplayedResult(id, notifyHost = true) {
  if (!id) return;
  const current = context?.id === id, stored = tabState.get(id);
  const results = new Set([stored?.invocation, current ? invocation : null].filter(Boolean));
  if (stored) stored.invocation = null;
  if (current) {
    invocation = null; responseEpoch++;
    resultActions.clearView(); $('output').replaceChildren();
    $('response').hidden = true;
  }
  let remote = false;
  for (const result of results) {
    inspectedResults.delete(result);
    releaseStreamResult(result);
    remote ||= !!(result.offsetPath || result.traceOffsetPath);
  }
  if (notifyHost && remote) {
    // The host knows the original JVM and roots. It retains failed cleanup for a later attempt.
    call('releaseDisplayedResult',{tabId:id}).catch(error => {
      if (context?.id === id) notice('上一份结果清理失败：' + errorText(error));
    });
  }
}

function discardTargetResults(targetKey) {
  const ids = new Set([...tabState.keys(),context?.id]);
  for (const id of ids) {
    const result = id === context?.id ? invocation || tabState.get(id)?.invocation : tabState.get(id)?.invocation;
    if (result && (!targetKey || result.targetKey === targetKey)) discardDisplayedResult(id);
  }
}

window.addEventListener('pagehide', event => {
  if (event.persisted) return;
  epoch++; responseEpoch++;
  discardTargetResults();
  resultActions.clearView();
  tabState.clear(); draftCache.clear();
});

async function connect(expectedInstance, opening = false) {
  if (!opening && !isDeploy()) {
    requestConfig.selectTarget();
    discardDisplayedResult(context?.id);
  }
  const stamp = epoch; busy = true; connection = null; invocation = null; responseEpoch++;
  $('response').hidden = true; $('lamp').classList.remove('on'); $('loader').replaceChildren();
  $('attachdeploy').hidden = true;
  renderApplication('正在连接本机 JVM…'); notice(); listMethods(); status('连接中');
  try {
    const data = await call('connect',expectedInstance ? {expectedInstance} : {}); if (stamp !== epoch) return;
    connection = data; $('lamp').classList.add('on');
    const httpPort = Number($('http').value), tcpPort = Number($('tcp').value);
    selectedTarget = httpPort+'/'+tcpPort;
    const previous = attached.get(selectedTarget);
    const remark = previous?.data.application === data.application ? previous.remark : '';
    rememberTarget(selectedTarget,data,httpPort,tcpPort,remark); renderApplication();
    $('loader').replaceChildren();
    const loaders = data.classes.filter(c => c.classLoaderIdentity !== 'bootstrap');
    if (loaders.length !== 1) $('loader').add(new Option(loaders.length ? 'No ClassLoader selected' : '未加载目标类',''));
    for (const c of loaders) {
      const name = c.classLoaderName || '', shortName = name.split(/[.$]/).pop();
      const option = new Option(shortName+'@'+c.classLoaderIdentity,c.classLoaderIdentity);
      option.title = name+'@'+c.classLoaderIdentity; $('loader').add(option);
    }
    $('ports').hidden = true;
    if (!loaders.length) notice('该 JVM 尚未加载 '+context.source.className+'。');
    listMethods(); status('已连接 · 127.0.0.1:'+$('http').value);
  } catch (e) {
    if (stamp !== epoch) return;
    renderApplication();
    $('attachdeploy').hidden = !isDeploy();
    const help = '点击「本地附着」选择正在运行的 Java 进程。若已加载 Agent，请核对 HTTP 和 TCP 端口。'+errorText(e);
    $('application').title = help;
    if (!opening || isDeploy()) notice(help);
    status('连接失败');
  } finally {
    if (stamp === epoch && !isDeploy()) await requestConfig.reload();
    if (stamp === epoch) {busy = false; refresh();}
  }
  if (stamp === epoch && connection && isDeploy()) await deployment.loadVcs();
}
async function openContext(tabId, action = 'activate') {
  if (context?.source && !isDeploy()) {
    draftCache.set(context.id,draft());
    tabState.set(context.id, {invocation, requestPage, resultPage, loader:$('loader').value,
      signature:methods[Number($('signature').value)]?.parameterTypes,
      instance:connection?.instance, ports:connection ? {httpPort:Number($('http').value),tcpPort:Number($('tcp').value)} : null, split:$('workspace').style.getPropertyValue('--request-share'), status:$('footstate').textContent});
  }
  const stamp = ++epoch;
  busy = true; refresh();
  try {
    const next = await call(tabId ? action:'init', tabId ? {tabId}:{});
    if (stamp !== epoch) return;
    if (next.recordedDraft) { discardDisplayedResult(next.id); draftCache.set(next.id, next.recordedDraft); tabState.delete(next.id); }
    if (next.transferredDraft) draftCache.set(next.id,next.transferredDraft);
    if (action === 'close') { discardDisplayedResult(tabId, false); draftCache.delete(tabId); tabState.delete(tabId); paramEditor.forget(tabId); }
    resultActions.clearView(); $('output').replaceChildren();
    context = next; invocation = null; connection = null; methods = []; responseEpoch++;
    $('empty').hidden = !next.empty; $('workspace').hidden = !!next.empty;
    const nav = $('documents'); nav.replaceChildren(); nav.hidden = !!next.empty || next.mode !== 'workbench';
    initWorkbench(next); methodHttp.show(next.source);
    if (next.empty) {busy = false; refresh(); void refreshTargetStates(); return;}
    for (const t of next.tabs || []) {
      const b = make('button'), icon = make('span'); icon.className = 'mi methodbadge'; icon.setAttribute('aria-hidden','true');
      const label = make('span',t.class.split(/[.$]/).pop()+'#'+t.name); label.className = 'documentName';
      b.append(icon,label);
      const meta = t.id === next.id ? next.source : t;
      b.title = Array.isArray(meta.parameters) ? methodSignature(t.class,t.name,meta.parameters.map(p=>p.type),meta.returnType) : t.class+'#'+t.name;
      const wrapper = make('div'), close = make('button');
      close.title = '关闭 '+b.title; close.setAttribute('aria-label',close.title); close.className = 'closetab';
      close.onclick = () => {if (!busy) openContext(t.id, 'close');};
      wrapper.classList.toggle('active',t.id === next.id);
      b.onclick = () => {if (!busy && t.id !== context.id) openContext(t.id);};
      wrapper.append(b,close); nav.append(wrapper);
    }
    const activeTab = nav.querySelector('.active');
    if (activeTab) {
      const item = activeTab.getBoundingClientRect(), viewport = nav.getBoundingClientRect();
      if (item.left < viewport.left) nav.scrollLeft += item.left-viewport.left;
      else if (item.right > viewport.right) nav.scrollLeft += item.right-viewport.right;
    }
    const deploy = isDeploy();
    const splitShare = tabState.get(next.id)?.split || '';
    $('workspace').style.setProperty('--request-share',splitShare);
    $('splitter').setAttribute('aria-valuenow',splitShare || '38');
    $('shell').classList.toggle('methodview', !deploy);
    $('methodtools').hidden = deploy; $('run').removeAttribute('aria-busy');
    const transfer = $('transfermethod');
    transfer.classList.toggle('dock', next.mode === 'invoke-dialog');
    transfer.title = transfer.classList.contains('dock') ? '移入工具窗口' : '弹出方法窗口';
    transfer.setAttribute('aria-label',transfer.title);
    $('workspace').classList.toggle('deployMode',deploy); $('deployActions').hidden = !deploy;
    $('request').hidden = $('signature').hidden = $('save').hidden = deploy;
    $('deploy').hidden = $('reloadtitle').hidden = !deploy; $('response').hidden = true;
    $('runlabel').textContent = deploy ? '热重载' : '运行';
    $('reloadtitle').textContent = next.source.className;
    $('footpath').textContent = next.path.slice(next.root.length+1); $('footpath').title = next.path;
    const ports = tabState.get(next.id)?.ports || next.connection;
    $('http').value = ports?.httpPort || 22222; $('tcp').value = ports?.tcpPort || 12345;
    const form = next.recordedDraft || next.transferredDraft || draftCache.get(next.id) || next.draft || {};
    if (deploy) {
      deployment.init(next);
    } else { paramEditor.activate(next.id, !!next.recordedDraft); tabRequest(tabState.get(next.id)?.requestPage || 'Param'); applyDraft(form, !!next.recordedDraft); }
    $('ports').hidden = true;
    const known = attached.get(activeTargetKey());
    if (known && ['stopped','unreachable','disconnected'].includes(targetState(known))) {
      $('lamp').classList.remove('on'); $('loader').replaceChildren();
      renderApplication(); status(targetLabels[targetState(known)]); listMethods();
      if (!deploy) await requestConfig.reload();
      if (stamp === epoch) { busy = false; refresh(); }
    } else await connect(known?.data.instance,true);
    if (stamp === epoch && next.mode === 'workbench') void refreshTargetStates();
    if (stamp !== epoch) return;
    const tab = tabState.get(next.id);
    const viewed = next.viewed || tab?.invocation?.snapshot;
    const snapshotPages = ['ToString','JSON'].filter(page => typeof viewed?.[page] === 'string');
    if (connection && tab?.invocation && !tab.invocation.snapshot && tab.instance !== connection.instance)
      discardDisplayedResult(next.id);
    const previous = tab || form.selection;
    if (connection && previous?.instance === connection.instance && !deploy) {
      if ([...$('loader').options].some(o=>o.value === previous.loader)) $('loader').value = previous.loader;
      listMethods();
      const index = methods.findIndex(m=>JSON.stringify(m.parameterTypes) === JSON.stringify(previous.signature));
      if (index >= 0) { $('signature').value = String(index); updateSignatureField(); }
      if (tab?.invocation && !snapshotPages.length) {
        invocation = previous.invocation; $('response').hidden = false;
        $('elapsed').textContent = invocation.duration == null ? '' : invocation.duration+' ms';
        status(previous.status); await resultTab(previous.resultPage);
      }
      refresh();
    }
    if (!deploy && snapshotPages.length) {
      invocation = {snapshot:viewed};
      $('response').hidden = false; $('elapsed').textContent = '';
      status('历史结果快照'); await resultTab(tab?.resultPage || snapshotPages[0]);
      refresh();
    }
  } catch (e) {
    if (stamp === epoch) {
      if (action === 'restore' && !context?.empty) showWorkbenchPage('historyPage', false);
      if (action === 'restore') $('historystatus').textContent = '无法恢复此方法：' + errorText(e);
      else { $('workspace').hidden = false; notice(errorText(e)); }
      busy = false; refresh();
    }
  }
}
function paramsForRun(d) {
  const parsed = JSON.parse(d.paramText), names = context.source.parameters.map(p=>p.name);
  if (!parsed || Array.isArray(parsed) || typeof parsed !== 'object' || Object.keys(parsed).length !== names.length)
    throw new Error('Param 需要按方法参数名填写，每个参数包含 type 和 content。');
  const kinds = methodCompletion.kinds;
  for (const name of names) {
    if (!parsed[name] || !kinds.includes(parsed[name].type) || !Object.hasOwn(parsed[name],'content'))
      throw new Error('请检查参数 '+name+' 的 type 和 content。');
  }
  if (d.trace && !$('depth').checkValidity()) throw new Error('Trace 深度应在 1 到 100 之间。');
  return {paramText:d.paramText, types:methods[Number($('signature').value)].parameterTypes,
    headers:Object.fromEntries(d.headers.filter(([key,,on])=>on && key.trim()).map(([key,value])=>[key.trim(),value])),
    initializeWebContext:d.webcontext, xxlJobParam:d.job, script:d.script,
    traceMethodDTO:{traceMethod:d.trace,traceMaxDepth:Number(d.depth)||1,traceSQL:d.sql,traceMyBatis:d.mybatis,
      traceSkipStartGetSetCheckBox:d.skip,traceBusinessPackageRegexp:d.include,traceIgnorePackageRegexp:d.exclude}};
}
function output(text, error=false) {
  const pre = make('pre',text); if (error) pre.className = 'err'; $('output').replaceChildren(pre);
}
function delay(ms) {return new Promise(resolve => setTimeout(resolve,ms));}
async function execute(checkOnly=false) {
  if ($('run').disabled) return;
  const stamp = epoch, fields = {instance:connection.instance,loader:$('loader').value};
  let id, submitted;
  try {
    if (isDeploy()) {
      fields.kind = deployment.kind();
      fields.paths = deployment.selected();
      if (fields.kind === 'java') {
        fields.compiler = $('localcompiler').checked ? 'local' : 'remote';
        fields.classPath = fields.compiler === 'local' ? $('classPath').value.trim() : '';
      }
    } else {
      submitted = draft();
      Object.assign(fields, paramsForRun(submitted));
      submitted.selection = {instance:fields.instance, loader:fields.loader, signature:fields.types};
    }
    busy = true; refresh(); notice();
    discardDisplayedResult(context.id);
    $('response').hidden = false; $('resulttabs').replaceChildren(); $('elapsed').textContent = '';
    if (!isDeploy()) {
      const declaredReturnType = methods[Number($('signature').value)].returnType;
      $('run').setAttribute('aria-busy','true');
      output('正在调用…');
      fields.script = submitted.script = await requestConfig.submittedScript();
      if (stamp !== epoch) return;
      try { await call('save', {draft:submitted}); }
      catch (error) { if (stamp === epoch) notice('请求缓存保存失败：' + errorText(error)); }
      if (stamp !== epoch) return;
      const reply = await invokeTarget(fields,() => stamp === epoch,submitted);
      if (stamp !== epoch) return;
      invocation = {...reply, declaredReturnType, instance:fields.instance, targetKey:$('http').value+'/'+$('tcp').value}; $('elapsed').textContent = reply.duration == null ? '' : reply.duration+' ms';
      const outcome = reply.stream ? streamOutcome(reply.streamState) : failedResult(reply) ? '调用异常' : '调用完成';
      try {
        const result = invocation;
        const record = await call('record', {draft:submitted, summary: outcome + (reply.duration == null ? '' : ' · ' + reply.duration + ' ms'), at: Date.now()});
        result.recordId = record?.recordId;
      } catch (error) {
        if (stamp === epoch) notice('历史记录保存失败：' + errorText(error));
      }
      if (stamp !== epoch) return;
      status(outcome); await resultTab(reply.stream ? 'Stream' : failedResult(reply) ? 'Console':'ToString');
    } else {
      const resources = fields.kind === 'resource';
      output(resources ? '正在更新资源…' : checkOnly ? '正在编译检查…' : '正在编译并热重载…');
      let r = await call(checkOnly ? 'compile':'reload',fields);
      id = r.operationId;
      while (['QUEUED','RUNNING'].includes(r.state)) {
        if (stamp !== epoch) return;
        await delay(400); r = await call('poll',{instance:fields.instance,operationId:id});
      }
      if (stamp !== epoch) return;
      if (r.state !== 'SUCCEEDED') throw new Error(r.error?.message || JSON.stringify(r.error || r));
      if (resources) {
        const files = r.result?.files;
        if (!Array.isArray(files) || !['FILES_WRITTEN','PARTIAL_OR_FAILED'].includes(r.result.state))
          throw new Error(JSON.stringify(r));
        const successful = files.filter(file => file.written).length;
        const summary = '已写入 ' + successful + ' / ' + files.length + ' 个资源文件';
        const lines = files.map(file => file.written
          ? '✓ ' + file.path + '  (' + file.sizeBytes + ' B)'
          : '✗ ' + file.path + '  ' + (file.error || '写入失败'));
        tabs($('resulttabs'), ['资源更新'], '资源更新', () => {});
        output([summary, ...lines].join('\n'), successful !== files.length);
        status(summary); return;
      }
      const names = checkOnly ? r.result?.compiledClasses : r.result?.classes;
      if (!Array.isArray(names) || (!checkOnly && r.result.state !== 'REDEFINED')) throw new Error(JSON.stringify(r));
      const title = checkOnly ? '编译通过' : '热重载完成';
      tabs($('resulttabs'),['编译输出'],'编译输出',()=>{});
      output(title+'\n'+names.join('\n')); status(title+' · '+names.length+' 个类');
    }
  } catch (e) {
    if (stamp !== epoch) return;
    $('response').hidden = false; output(errorText(e)+(id?'\n操作 ID '+id:''),true); status('执行失败');
  } finally { if (stamp === epoch) { $('run').removeAttribute('aria-busy'); busy = false; refresh();} }
}
function traceNode(node,version,expanded,path) {
  const item = make('details');
  item.open = expanded.has(path);
  item.addEventListener('toggle', () => {
    if (version !== responseEpoch || !item.isConnected) return;
    if (item.open) expanded.add(path); else expanded.delete(path);
  });
  const row = make('summary'), icon = make('span'), timing = make('span','['+(node.duration ?? 0)+'] ms');
  row.className = 'traceentry'; icon.className = 'mi ' + (node.traceType === 'SQL' ? 'mi-sql' : node.traceType === 'MYBATIS' ? 'mi-mybatis' : 'mi-method-time');
  timing.className = 'timing' + (node.duration > 100 ? ' slow' : '');
  const label = node.sql || (node.classSimpleName || node.className || '')+'#'+(node.methodSignature || node.methodName || '');
  row.append(icon,timing,label); item.append(row); resultActions.trace(row,node,version);
  (node.children || []).forEach((child,i)=>item.append(traceNode(child,version,expanded,path+'/'+i))); return item;
}
function storeViewedResult(result, kind, text) {
  if (!result.recordId || result.snapshot) return;
  result.recordedViews ??= new Set();
  if (result.recordedViews.has(kind)) return;
  result.recordedViews.add(kind);
  call('recordViewed',{recordId:result.recordId,kind,text}).catch(error => {
    result.recordedViews.delete(kind);
    if (invocation === result) notice('历史结果快照保存失败：'+errorText(error));
  });
}

function showResultJson(result,text,truncated = false) {
  resultActions.json(text,truncated);
  storeViewedResult(result,'JSON',text);
}

async function resultTab(label) {
  const r = invocation; if (!r) return;
  const version = ++responseEpoch;
  resultActions.clearView();
  if (r.stream) { resultPage = 'Stream'; renderStream(r.streamState); return; }
  const labels = r.snapshot ? ['ToString','JSON'].filter(page => typeof r.snapshot[page] === 'string') : directResultPages(r);
  resultPage = labels.includes(label) ? label : labels[0]; label = resultPage;
  tabs($('resulttabs'),labels,label,resultTab);
  if (r.snapshot) {
    if (label === 'JSON') resultActions.json(r.snapshot.JSON); else output(r.snapshot.ToString);
    return;
  }
  if (label === 'Console') {output(r.throwable || r.printResult || '方法调用失败',true); return;}
  if (label === 'ToString') {const text = r.printResult ?? ''; output(text); storeViewedResult(r,label,text); return;}
  if (!r.offsetPath && label === 'JSON') {showResultJson(r,scalarResultJson(r)); return;}
  if (!r.offsetPath && label === 'Debug' && (failedResult(r) || r.resultClassType !== 'SIMPLE')) {
    output('该响应未提供可检查的结果对象。'); return;
  }
  let pages = inspectedResults.get(r);
  if (!pages) { pages = new Map(); inspectedResults.set(r, pages); }
  const inspect = (view,path,offset=0) => {
    const key = JSON.stringify([view,path,offset]);
    if (!pages.has(key)) {
      const pending = call('inspect',{view,offset,offsetPath:path,instance:r.instance})
        .catch(error => { pages.delete(key); throw error; });
      pages.set(key, pending);
    }
    return pages.get(key);
  };
  async function children(container,path,offset=0) {
    try {
      const page = await inspect('CHILDREN',path,offset);
      if (version !== responseEpoch) return;
      for (const node of page.items) container.append(debugNode(node));
      if (page.nextOffset != null) {
        const more = make('button','加载更多'); more.onclick = () => {more.remove();children(container,path,page.nextOffset);}; container.append(more);
      }
    } catch (e) {
      if (version !== responseEpoch || !container.isConnected) return;
      const retry = make('button','重试'), message = make('pre',errorText(e));
      retry.onclick=() => {message.remove(); retry.remove(); children(container,path,offset);};
      container.append(message,retry);
    }
  }
  function debugNode(node, root = false) {
    const row = make(node.leaf ? 'div' : 'summary'), icon = make('span');
    row.className = 'resultnode'; icon.className = 'mi ' + (root || /^\d+$/.test(node.name) ? 'mi-value' : 'mi-field');
    const string = ['String','java.lang.String'].includes(node.valueClassName);
    row.append(icon,node.name+' = '+(string ? JSON.stringify(node.value) : String(node.value ?? 'null')));
    if (node.valueClassName) {
      const type = make('span',node.valueClassName); type.className = 'resulttype'; row.append(type);
    }
    resultActions.debug(row,node,version);
    if (node.leaf) return row;
    const item = make('details'); item.append(row);
    r.expandedFields ??= new Set();
    item.open = r.expandedFields.has(node.filedOffset);
    item.addEventListener('toggle',() => {
      if (!item.isConnected || version !== responseEpoch) return;
      if (item.open) r.expandedFields.add(node.filedOffset); else r.expandedFields.delete(node.filedOffset);
      if (item.open && !item.dataset.loaded) {
        item.dataset.loaded='1'; children(item,node.filedOffset);
      }
    });
    return item;
  }
  output('读取中…');
  try {
    if (label === 'Debug') {
      const node = r.offsetPath ? (await inspect('DEBUG',r.offsetPath)).value
        : {name:'result',value:r.printResult,valueClassName:r.declaredReturnType,leaf:true};
      if (version === responseEpoch) $('output').replaceChildren(debugNode(node,true));
      return;
    }
    const data = await inspect(label === 'JSON' ? 'JSON':'TRACE',label === 'JSON' ? r.offsetPath:r.traceOffsetPath);
    if (version !== responseEpoch) return;
    if (label === 'JSON') showResultJson(r,typeof data.valueText === 'string' ? formatJson(data.valueText)
      : JSON.stringify(data.value,null,2),data.truncated);
    else if (data.value?.length) {
      r.expandedTraces ??= new Set();
      $('output').replaceChildren(...data.value.map((node,i)=>traceNode(node,version,r.expandedTraces,String(i))));
    } else output('没有追踪记录');
  } catch (e) {if (version === responseEpoch) output(errorText(e),true);}
}
const paramEditor = createParamEditor();
methodCompletion.bind(paramEditor.cm, () => context?.source);
$('format').onclick = () => {try { paramEditor.setText(formatJson($('params').value)); notice(); } catch(e) {notice(errorText(e));}};
$('example').onclick = () => sample('simple');
$('currentexample').onclick = () => sample('current');
$('allexample').onclick = () => sample('all'); $('addheader').onclick = () => addHeader();
$('template').onclick = () => {if (!$('script').value.trim()) { $('script').value = aroundTemplate; $('script').dispatchEvent(new Event('input',{bubbles:true})); } else notice('脚本已有内容，清空后可插入模板。');};
$('application').onchange = () => {
  const key = $('application').value;
  if (key === 'ports') {
    renderApplication(); $('ports').hidden = !$('ports').hidden; if (!$('ports').hidden) $('http').focus(); return;
  }
  const target = attached.get(key);
  if (target && !busy && !['stopped','disconnected','unreachable'].includes(targetState(target))) {
    $('http').value = target.httpPort; $('tcp').value = target.tcpPort;
    connect(target.data.instance);
  }
};
$('ports').onsubmit = e => {e.preventDefault(); if (!busy) connect();};
for (const k of ['http','tcp']) $(k).oninput = () => {discardDisplayedResult(context?.id); connection = null; $('lamp').classList.remove('on'); renderApplication('端口已更改'); $('response').hidden=true; responseEpoch++; listMethods();};
$('loader').onchange = () => {notice(); listMethods();}; $('signature').onchange = () => {updateSignatureField(); notice(); refresh();};
$('locatemethod').onclick = async () => {try {await call('locate');} catch (e) {notice(errorText(e));}};
$('refreshmethod').onclick = () => {
  const known = attached.get(activeTargetKey());
  if (known && ['stopped','unreachable','disconnected'].includes(targetState(known))) {
    notice('请在连接页重新连接该应用。'); return;
  }
  connect(known?.data.instance);
};
$('compileAndReload').onclick = async () => {
  try { notice(); await call('compileAndReload'); }
  catch (e) {notice(errorText(e));}
};
$('copyrequest').onclick = async () => {
  try { await call('copyRequest', {text:$('params').value}); status('参数 JSON 已复制',true); }
  catch (e) {
    tabRequest('Param'); paramEditor.cm.focus(); paramEditor.cm.execCommand('selectAll');
    status('参数 JSON 已选中，按 ⌘C / Ctrl+C 复制',true);
  }
};
$('transfermethod').onclick = async () => {
  try {
    await call('transfer', {draft:draft()});
    if (context.mode === 'invoke-dialog') openidea.dialog.close();
  } catch (e) {notice(errorText(e));}
};
$('save').onclick = async () => {try {await call('save',{draft:draft()});status('请求已保存',true);} catch(e) {notice(errorText(e));}};
$('run').onclick = () => execute(); $('compile').onclick = () => execute(true);
deployment.bind(); requestConfig.bind();
document.addEventListener('keydown',e => {
  if (e.defaultPrevented || $('methodPage').hidden || document.querySelector('dialog[open]')) return;
  if ((e.metaKey || e.ctrlKey) && e.key === 'Enter') { e.preventDefault(); execute(); }
});
bindMethodLayout();
openidea.onMessage(raw => {
  const msg = JSON.parse(raw);
  if (msg.event === 'selection') {if (!context?.root || context.root === msg.root) openContext(); return;}
  const pending = calls.get(msg.seq); if (!pending) return;
  clearTimeout(pending.timeout); calls.delete(msg.seq);
  if (msg.error) pending.reject(new Error(msg.error)); else pending.resolve(msg.data);
});
bindWorkbench();
localJvmPicker.bind();
bindParamConversion();

openContext();
