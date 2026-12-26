'use strict';

let historyRequest = 0;
const attached = new Map();
const expandedTargets = new Set();
let selectedTarget = null, targetRoot = null;
let probing = false, checkingTargets = false;
const targetLabels = {checking:'正在检查',connected:'已连接',stopped:'已停止',
  disconnected:'已断开',unreachable:'连接不可用'};
const targetState = target => target?.state || (target?.disconnected ? 'disconnected' : 'checking');
const activeTargetKey = () => $('http').value+'/'+$('tcp').value;
const targetPayload = target => ({httpPort:target.httpPort,tcpPort:target.tcpPort,instance:target.data.instance});
function rememberTarget(key, data, httpPort, tcpPort, remark = attached.get(key)?.remark) {
  const prior = attached.get(key)?.data;
  const target = {data:{...(prior?.instance === data.instance ? prior : {}),...data},httpPort,tcpPort,remark,state:'connected'};
  attached.set(key,target);
  selectedTarget = key;
}

function initWorkbench(next) {
  const docked = next.mode === 'workbench';
  $('shell').classList.toggle('docked', docked);
  $('rail').hidden = !docked;
  if (next.root !== targetRoot) { attached.clear(); expandedTargets.clear(); selectedTarget = null; targetRoot = next.root; }
  if (Object.hasOwn(next,'applications')) {
    const previous = new Map(attached); attached.clear();
    for (const app of next.applications || []) {
      const key = app.httpPort+'/'+app.tcpPort, prior = previous.get(key);
      if (prior?.data.instance === app.data.instance && Boolean(prior.disconnected) === Boolean(app.disconnected))
        app.state = prior.state;
      attached.set(key,app);
    }
    if (!attached.has(selectedTarget)) selectedTarget = null;
  }
  if (!docked) return;
  $('probehttp').value = $('http').value = next.connection?.httpPort || 22222;
  $('probetcp').value = $('tcp').value = next.connection?.tcpPort || 12345;
  showWorkbenchPage(next.empty ? 'connectionPage' : 'methodPage');
}

function renderApplication(statusText = attached.size ? 'Select application' : 'No project connection') {
  const select = $('application');
  const active = connection ? $('http').value+'/'+$('tcp').value : '';
  select.replaceChildren();
  if (!active) {
    const status = new Option(statusText,'');
    status.disabled = true;
    select.add(status);
  }
  for (const [key,target] of attached) {
    const {application,pid} = target.data;
    const title = target.remark || application?.split('.').pop() || '本机 JVM';
    const item = new Option(title+' · '+(targetState(target)==='connected' ? '本地' : targetLabels[targetState(target)])+' · PID '+pid,key);
    item.disabled = ['stopped','disconnected','unreachable'].includes(targetState(target));
    item.title = (application || title)+' · PID '+pid+' · HTTP '+target.httpPort+' · TCP '+target.tcpPort;
    select.add(item);
  }
  select.add(new Option('按端口连接…','ports'));
  select.value = active;
  select.title = select.selectedOptions[0]?.title || statusText;
}

function showWorkbenchPage(id, load = true) {
  for (const button of $('rail').querySelectorAll('button[data-page]')) {
    const page = button.dataset.page;
    $(page).hidden = page !== id;
    if (page === id) button.setAttribute('aria-current','page');
    else button.removeAttribute('aria-current');
  }
  if (id === 'historyPage' && load) loadHistory();
  if (id === 'sqlPage' && load) sqlHistory.show();
  if (id === 'connectionPage') {
    if (connection) selectedTarget ??= activeTargetKey();
    setProbeForm(false);
    renderTargets();
  }
  if (id === 'connectionPage' || id === 'methodPage') void refreshTargetStates();
}

function setProbeForm(show) {
  $('probeform').hidden = !show;
  $('addtarget').setAttribute('aria-expanded',String(show));
  if (!show) return;
  const target = attached.get(selectedTarget);
  $('probehttp').value = target?.httpPort ?? $('http').value;
  $('probetcp').value = target?.tcpPort ?? $('tcp').value;
  $('targetremark').value = target?.remark ?? '';
  $('probestatus').textContent = '';
  $('probehttp').focus();
}

function updateTargetButtons() {
  const target = attached.get(selectedTarget);
  const visible = Boolean($('targetlist').querySelector('button[aria-current=true]'));
  $('reconnect').disabled = probing || checkingTargets || !attached.size;
  $('detach').disabled = probing || !visible || targetState(target) !== 'connected';
  $('cleartargets').disabled = probing || !visible;
  $('addtarget').disabled = $('attachlocal').disabled = probing;
}

function renderTargets() {
  const filter = $('targetfilter').value.trim().toLocaleLowerCase();
  const rows = [];
  for (const [key, target] of attached) {
    const {data, httpPort, tcpPort, remark} = target;
    const app = data.application || '本机 JVM';
    const short = app.split(/[.$]/).pop() || app;
    const title = remark ? remark + ' (' + short + ')' : short;
    const state = targetState(target);
    const details = '127.0.0.1  ·  PID ' + data.pid + '  ·  HTTP ' + httpPort + '  ·  TCP ' + tcpPort;
    if (!(title + ' ' + app + ' ' + details).toLocaleLowerCase().includes(filter)) continue;
    const card = make('article'), row = make('button'), name = make('span',title), meta = make('span',targetLabels[state]+'　 本地 · PID '+data.pid);
    const metrics = make('dl'); metrics.className = 'targetMetrics';
    for (const [label,value] of [['PID',data.pid],['TCP',tcpPort],['HTTP',httpPort]]) {
      const field = make('div');
      field.append(make('dt',label),make('dd',value));
      metrics.append(field);
    }
    card.className = 'targetCard';
    name.className = 'targetname'; meta.className = 'targetmeta'; meta.dataset.state = state;
    metrics.hidden = !expandedTargets.has(key);
    row.setAttribute('aria-expanded',String(!metrics.hidden));
    row.setAttribute('aria-current',String(key === selectedTarget));
    row.title = app+' · '+details;
    row.disabled = probing;
    row.onclick = () => {
      selectedTarget = key;
      for (const header of $('targetlist').querySelectorAll('button[aria-current]')) header.setAttribute('aria-current',String(header===row));
      metrics.hidden = !metrics.hidden;
      if (metrics.hidden) expandedTargets.delete(key); else expandedTargets.add(key);
      row.setAttribute('aria-expanded',String(!metrics.hidden));
      updateTargetButtons();
    };
    row.append(name,meta); card.append(row,metrics);
    if (state !== 'connected' && state !== 'checking') {
      const reconnect = make('button','重新连接');
      reconnect.className = 'reconnectTarget';
      reconnect.disabled = probing;
      reconnect.onclick = () => reconnectTarget(key);
      card.append(reconnect);
    }
    rows.push(card);
  }
  $('targetlist').replaceChildren(...rows);
  $('emptytargets').hidden = rows.length > 0;
  $('emptytargets').textContent = attached.size ? 'No matching applications' : 'No attached applications';
  updateTargetButtons();
}

function invalidateTarget(key, label) {
  discardTargetResults(key);
  if (activeTargetKey() !== key || !connection) return;
  connection = null; responseEpoch++;
  $('loader').replaceChildren(); $('lamp').classList.remove('on');
  status(label); listMethods(); refresh();
}

async function refreshTargetStates(manual = false) {
  if (context?.mode !== 'workbench' || checkingTargets || busy || probing || !attached.size) return;
  const root = targetRoot, snapshot = new Map(attached);
  checkingTargets = true; updateTargetButtons();
  if (manual) $('probestatus').textContent = '正在刷新连接状态…';
  let changed = false;
  try {
    const states = await call('checkConnections',{instances:[...snapshot.values()].map(t=>t.data.instance)});
    if (root !== targetRoot) return;
    for (const item of states) {
      const key = item.httpPort+'/'+item.tcpPort, target = attached.get(key);
      if (!target || target !== snapshot.get(key) || item.instance !== target.data.instance ||
          !Object.hasOwn(targetLabels,item.state)) continue;
      const state = target.disconnected && item.state === 'connected' ? 'disconnected' : item.state;
      if (state !== targetState(target)) { target.state = state; changed = true; }
      if (['stopped','unreachable','disconnected'].includes(state) && !busy)
        invalidateTarget(key,targetLabels[state]);
    }
    if (manual) $('probestatus').textContent = '已刷新连接状态';
  } catch (error) {
    if (manual && root === targetRoot)
      $('probestatus').textContent = errorText(error);
  } finally {
    checkingTargets = false;
    if (root === targetRoot && changed) { renderTargets(); renderApplication(); }
    else updateTargetButtons();
  }
}

async function changeTarget(remove) {
  const key = selectedTarget, target = attached.get(key), stamp = epoch;
  if (!target || probing || busy) return;
  probing = true; renderTargets();
  try {
    await call(remove ? 'forgetTargets' : 'disconnectTarget',targetPayload(target));
    if (stamp !== epoch || attached.get(key) !== target) return;
    invalidateTarget(key, '已断开连接');
    if (remove) {
      attached.delete(key); expandedTargets.delete(key);
      selectedTarget = attached.keys().next().value ?? null;
    } else {
      target.disconnected = true; target.state = 'disconnected';
    }
    renderApplication();
    setProbeForm(false);
    $('probestatus').textContent = remove ? '已删除连接记录' : '已断开连接，应用仍在运行';
  } catch (error) {
    if (stamp === epoch) $('probestatus').textContent = errorText(error);
  } finally { probing = false; renderTargets(); }
}

async function reconnectTarget(key) {
  const target = attached.get(key);
  if (!target || probing || busy) return;
  selectedTarget = key;
  const restart = targetState(target) === 'stopped' && Boolean(target.data.jvmEntry);
  await probeTarget(target.httpPort,target.tcpPort,target.remark,target,restart);
}

async function probeTarget(httpPort, tcpPort, remark, previous, restart) {
  if (probing || busy) return;
  const stamp = epoch, key = httpPort + '/' + tcpPort;
  probing = true; renderTargets();
  for (const item of $('probeform').elements) item.disabled = true;
  $('probestatus').textContent = '正在连接…';
  let chooseJvm = false;
  try {
    const selected = previous ? targetPayload(previous) : undefined;
    const data = await call(restart ? 'reconnectLocalJvm' : 'probe',
      restart ? selected : {httpPort,tcpPort,remark:remark ?? '',expectedApplication:previous?.data.application,
        expectedInstance:previous?.data.jvmEntry ? previous.data.instance : undefined});
    if (stamp !== epoch) return;
    const newHttp = data.httpPort ?? httpPort, newTcp = data.tcpPort ?? tcpPort, newKey = newHttp+'/'+newTcp;
    if (newKey !== key) { attached.delete(key); expandedTargets.delete(key); }
    const reselect = newKey !== activeTargetKey() || data.instance !== connection?.instance;
    $('http').value = newHttp; $('tcp').value = newTcp;
    rememberTarget(newKey,data,newHttp,newTcp,remark);
    $('targetfilter').value = ''; setProbeForm(false); $('probestatus').textContent = '已连接到 PID '+data.pid;
    if (!context.empty && reselect) await connect(data.instance);
  } catch (error) {
    if (stamp === epoch) {
      $('probestatus').textContent = errorText(error);
      chooseJvm = Boolean(restart && errorText(error).includes('请选择 JVM'));
    }
  } finally {
    probing = false;
    for (const item of $('probeform').elements) item.disabled = false;
    renderTargets();
  }
  if (chooseJvm && stamp === epoch) localJvmPicker.openForReconnect(previous.data.jvmEntry);
  else if (stamp === epoch) void refreshTargetStates();
}

async function loadHistory() {
  const stamp = ++historyRequest;
  $('clearhistory').disabled = true; $('historyitems').replaceChildren();
  $('historystatus').textContent = '读取中…';
  try {
    const items = await call('history');
    if (stamp !== historyRequest) return;
    for (const entry of items) {
      const row = make('button'), title = make('div', entry.label), summary = make('div');
      title.className = 'recordtitle'; summary.className = 'recordsummary';
      const time = new Date(entry.at).toLocaleString();
      summary.textContent = time + (entry.summary ? ' · ' + entry.summary : '');
      const methodIcon = make('img');
      methodIcon.src = 'method-icons/method.svg'; methodIcon.alt = '';
      title.prepend(methodIcon);
      row.append(title, summary); row.onclick = () => { if (!busy) openContext(entry.id, 'restore'); };
      $('historyitems').append(row);
    }
    $('historystatus').textContent = items.length ? '' : '暂无调用历史';
    $('clearhistory').disabled = items.length === 0;
  } catch (error) {
    if (stamp === historyRequest) $('historystatus').textContent = errorText(error);
  }
}

function bindWorkbench() {
  routeSearch.bind();
  for (const button of $('rail').querySelectorAll('button[data-page]')) button.onclick = () => {
    if (!busy && !probing) showWorkbenchPage(button.dataset.page);
  };
  $('targetfilter').oninput = renderTargets;
  $('addtarget').onclick = () => setProbeForm($('probeform').hidden);
  $('cancelprobe').onclick = () => setProbeForm(false);
  $('detach').onclick = () => changeTarget(false);
  const prompt = $('deleteTargetPrompt');
  let deleteKey, deleteRoot;
  $('cleartargets').onclick = () => {
    const target = attached.get(selectedTarget);
    if (!target || busy || probing) return;
    deleteKey = selectedTarget; deleteRoot = targetRoot;
    prompt.returnValue = '';
    const name = target.remark || target.data.application?.split(/[.$]/).pop() || '本机 JVM';
    $('deleteTargetMessage').textContent = '删除「'+name+'」的连接记录？不会停止 Java 进程。';
    prompt.showModal();
  };
  prompt.querySelector('form').onsubmit = event => {
    event.preventDefault();
    const confirmed = event.submitter?.value === 'delete';
    prompt.close();
    if (confirmed && deleteRoot === targetRoot && deleteKey === selectedTarget)
      void changeTarget(true);
  };
  $('reconnect').onclick = () => refreshTargetStates(true);
  const checkVisibleTargets = () => {
    if (document.visibilityState !== 'hidden' && (!$('connectionPage').hidden || !$('methodPage').hidden))
      void refreshTargetStates();
  };
  window.setInterval(checkVisibleTargets, 5000);
  document.addEventListener('visibilitychange',checkVisibleTargets);
  $('probeform').onsubmit = event => {
    event.preventDefault();
    probeTarget(Number($('probehttp').value),Number($('probetcp').value),$('targetremark').value.trim());
  };
  $('refreshhistory').onclick = loadHistory;
  $('clearhistory').onclick = async () => {
    $('clearhistory').disabled = true;
    try { await call('clearHistory'); await loadHistory(); }
    catch (error) { $('historystatus').textContent = errorText(error); $('clearhistory').disabled = false; }
  };
}
