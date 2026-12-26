'use strict';

const deployment = (() => {
  const choices = new Map(), initial = new Map(), manual = new Set();
  const changed = {java:new Map(), resource:new Map()}, loaded = new Set(), collapsed = new Set();
  const kind = () => $('resourcefiles').checked ? 'resource' : 'java';
  const fileKind = path => path.endsWith('.java') ? 'java' : path.includes('/src/main/resources/') ? 'resource' : null;
  let selectedRow, groupChecks = [];
  function paths() {
    return [...choices.keys()].filter(path => fileKind(path) === kind() &&
      ($('changedfiles').checked || manual.has(path) || initial.has(path)));
  }
  const eligible = path => changed[kind()].get(path) !== 'D';
  function selected() { return paths().filter(path => eligible(path) && choices.get(path)); }
  function controls(locked, runnable) {
    if (!isDeploy()) return;
    const files = paths(), checked = selected();
    for (const el of document.querySelectorAll('#deploy input,#deploy button,#deployActions button')) el.disabled = locked || el.dataset.unavailable === 'true';
    $('deployRun').disabled = $('compile').disabled = !runnable;
    $('togglefiles').disabled = $('cleardeploy').disabled = $('expanddeploy').disabled = $('collapsedeploy').disabled = locked || !files.length;
    $('removedeploy').disabled = locked || !files.includes(selectedRow);
    const available = files.filter(eligible).length;
    $('togglefiles').disabled = locked || !available;
    $('togglefiles').textContent = available && available === checked.length ? '取消全选' : '全选';
    $('deployCount').textContent = '已勾选 ' + checked.length + ' / ' + files.length + ' 个文件';
  }
  function syncChecks() {
    for (const [box, files] of groupChecks) {
      const count = files.filter(path => choices.get(path)).length;
      box.checked = files.length > 0 && count === files.length;
      box.indeterminate = count > 0 && count < files.length;
    }
    refresh();
  }
  function tick(paths, name) {
    const files = paths.filter(eligible);
    const box = make('input'); box.type = 'checkbox'; box.setAttribute('aria-label', '勾选 ' + name);
    box.dataset.unavailable = String(!files.length);
    box.onchange = () => { for (const path of files) choices.set(path, box.checked); syncChecks(); };
    groupChecks.push([box, files]); return box;
  }
  function group(parent, name, key, files, level) {
    const block = make('div'), row = make('div'), button = make('button'), branch = make('div');
    row.className = 'treeRow treeGroup'; row.style.setProperty('--level',level);
    button.className = 'twisty'; button.setAttribute('aria-label', '展开或折叠 '+name);
    function toggle(open) {
      if (open) collapsed.delete(key); else collapsed.add(key);
      branch.hidden = !open; button.setAttribute('aria-expanded',String(open));
    }
    toggle(!collapsed.has(key)); button.onclick = () => toggle(branch.hidden);
    const icon = make('img'); icon.className = 'deployIcon'; icon.src = 'deploy-folder.svg'; icon.alt = '';
    const title = make('span',name); title.className = 'treeName'; title.title = name;
    row.append(button,tick(files,name),icon,title,make('small',files.length+' 个文件'));
    row.ondblclick = e => { if (!e.target.closest('input,button')) toggle(branch.hidden); };
    block.dataset.group = key;
    branch.className = 'treeChildren';
    block.append(row,branch); parent.append(block); return branch;
  }
  async function showDiff(path) {
    if (busy || !$('changedfiles').checked || !changed[kind()].has(path)) return;
    const stamp = epoch;
    busy = true; refresh();
    try {
      await call('deployDiff',{path});
    } catch (error) {
      if (stamp === epoch) notice(errorText(error));
    } finally { if (stamp === epoch) { busy = false; refresh(); } }
  }
  function file(parent,path) {
    const row = make('div'), label = path.slice(path.lastIndexOf('/')+1);
    row.className = 'treeRow treeFile'; row.style.setProperty('--level',2);
    row.dataset.path = path; row.tabIndex = 0; row.title = path;
    const icon = make('img'); icon.src = 'deploy-class.svg'; icon.alt = ''; icon.className = 'deployIcon';
    const name = make('span',label); name.className = 'treeName';
    const status = changed[kind()].get(path) || 'M';
    row.dataset.status = status;
    const badge = make('i',status); badge.className = 'fileStatus';
    badge.title = {A:'新增',M:'修改',D:'已删除，无法部署'}[status];
    row.append(tick([path],label),icon,badge,name);
    row.ondblclick = e => { if (!e.target.closest('input')) showDiff(path); };
    row.onclick = row.onfocusin = () => {
      selectedRow = path;
      for (const item of $('files').querySelectorAll('.treeFile')) item.classList.toggle('selected',item.dataset.path === path);
      controls(busy,!$('run').disabled);
    };
    row.onkeydown = e => {
      if (e.target !== row || busy) return;
      if (e.key === 'Enter') { e.preventDefault(); showDiff(path); }
      if (e.key === ' ' && eligible(path)) { e.preventDefault(); choices.set(path,!choices.get(path)); syncChecks(); }
    };
    row.classList.toggle('selected',path === selectedRow);
    parent.append(row);
  }
  function render() {
    const groups = new Map(), files = paths().sort((a,b)=>a.localeCompare(b));
    for (const path of files) {
      const segments = path.slice(context.root.length+1).split('/');
      const src = segments.indexOf('src');
      const module = (src < 0 ? [] : segments.slice(0,src)).join('/');
      const dir = segments.slice(Math.max(0,src),-1).join('/') || '.';
      if (!groups.has(module)) groups.set(module,new Map());
      const dirs = groups.get(module);
      if (!dirs.has(dir)) dirs.set(dir,[]);
      dirs.get(dir).push(path);
    }
    groupChecks = []; $('files').replaceChildren();
    for (const [module,dirs] of groups) {
      const moduleName = (module || context.root).split('/').pop();
      const rootKey = 'module:'+module;
      const node = group($('files'),moduleName,rootKey,[...dirs.values()].flat(),0);
      if (module) node.previousElementSibling.append(make('small',module));
      for (const [dir,items] of dirs) {
        const children = group(node,dir,rootKey+'/'+dir,items,1);
        items.forEach(path=>file(children,path));
      }
    }
    $('nofiles').hidden = files.length > 0;
    const resources = kind() === 'resource';
    $('compileroptions').hidden = $('compile').hidden = resources;
    $('classPathField').hidden = !$('localcompiler').checked;
    $('deployRun').textContent = resources ? '更新资源' : '部署';
    syncChecks();
  }
  function clearKind() {
    for (const path of choices.keys()) if (fileKind(path) === kind()) choices.delete(path);
    selectedRow = undefined; render();
  }
  function reset() {
    clearKind();
    for (const path of manual) if (fileKind(path) === kind()) manual.delete(path);
    for (const [path,checked] of initial) if (fileKind(path) === kind()) choices.set(path,checked);
    changed[kind()].clear(); loaded.delete(kind());
    collapsed.clear(); render(); loadVcs();
  }
  async function add(op) {
    if (busy) return;
    const stamp = epoch, type = kind(); busy = true; refresh();
    try {
      const reply = await call(op,op === 'changedFiles' ? {kind:type,withStatus:true} : {kind:type});
      if (stamp !== epoch) return;
      const items = Array.isArray(reply) ? reply : reply ? [reply] : [];
      for (const item of items) {
        const path = typeof item === 'string' ? item : item.path;
        if (fileKind(path) !== type) continue;
        const status = ['A','D','M'].includes(item.status) ? item.status : 'M';
        if (op === 'changedFiles') changed[type].set(path,status); else manual.add(path);
        choices.set(path,status !== 'D');
      }
      if (op === 'changedFiles') loaded.add(type);
      render();
    } catch (error) {
      if (stamp === epoch) {
        if (op === 'changedFiles') $('changedfiles').checked = false;
        notice(errorText(error)); render();
      }
    } finally { if (stamp === epoch) {busy = false; refresh();} }
  }
  function loadVcs() { if ($('changedfiles').checked && !loaded.has(kind())) return add('changedFiles'); }
  function init(next) {
    choices.clear(); initial.clear(); manual.clear(); changed.java.clear(); changed.resource.clear(); loaded.clear(); collapsed.clear();
    selectedRow = undefined;
    for (const path of next.files) { initial.set(path,path === next.path); choices.set(path,path === next.path); }
    $('javafiles').checked = $('remotecompiler').checked = $('changedfiles').checked = true;
    $('classPath').value = ''; render();
  }
  function bind() {
    $('addfile').onclick = () => add('addFile');
    $('changedfiles').onchange = () => { render(); loadVcs(); };
    for (const id of ['javafiles','resourcefiles','remotecompiler','localcompiler']) $(id).onchange = () => {
      $('response').hidden = true; notice(); selectedRow = undefined; render(); loadVcs();
    };
    $('togglefiles').onclick = () => {
      const files = paths().filter(eligible), check = files.some(path=>!choices.get(path));
      for (const path of files) choices.set(path,check);
      syncChecks();
    };
    $('removedeploy').onclick = () => { choices.delete(selectedRow); selectedRow = undefined; render(); };
    $('cleardeploy').onclick = clearKind; $('resetdeploy').onclick = reset;
    for (const [id,open] of [['expanddeploy',true],['collapsedeploy',false]]) $(id).onclick = () => {
      for (const node of $('files').querySelectorAll('[data-group]')) {
        if (open) collapsed.delete(node.dataset.group); else collapsed.add(node.dataset.group);
        node.lastElementChild.hidden = !open;
        node.firstElementChild.firstElementChild.setAttribute('aria-expanded',String(open));
      }
    };
    $('deployRun').onclick = () => execute(); $('deployClose').onclick = () => openidea.dialog.close();
  }
  return {kind,selected,controls,init,loadVcs,bind};
})();
