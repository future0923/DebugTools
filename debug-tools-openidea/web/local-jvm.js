'use strict';

const localJvmPicker = (() => {
  let processes = [], visible = [], selected, origin, anchor;
  let revision = 0, attaching = false;
  const fullName = item => item.fullName || item.name || '';
  function shortName(item) {
    if (item.shortName) return item.shortName;
    const main = fullName(item).trim().split(/\s+/)[0];
    return (/\.(jar|zip)$/i.test(main) ? main.split(/[\\/]/) : main.split('.')).pop() || 'Java';
  }
  const attachable = item => !!item && item.attachable !== false;

  function select(item, scroll = false) {
    selected = item;
    const list = $('jvmProcesses');
    list.removeAttribute('aria-activedescendant');
    for (const [index,row] of [...list.querySelectorAll('.jvmProcess')].entries()) {
      const active = visible[index] === selected;
      row.setAttribute('aria-selected',String(active));
      if (active) {
        list.setAttribute('aria-activedescendant',row.id);
        if (scroll) row.scrollIntoView({block:'nearest'});
      }
    }
    $('confirmJvm').disabled = attaching || !attachable(selected);
    const detail = item ? fullName(item) : '';
    $('jvmDetails').hidden = !detail;
    $('jvmDetail').textContent = $('jvmDetail').title = detail;
    $('confirmJvm').title = item?.attachable === false ? 'This JVM cannot be attached.' : '';
  }

  function render(emptyMessage = 'No running JVM process found') {
    const query = $('jvmFilter').value.trim().toLocaleLowerCase();
    visible = processes.filter(item =>
      (item.pid+' '+shortName(item)+' '+fullName(item)).toLocaleLowerCase().includes(query));
    const rows = visible.map((item,index) => {
      const row = make('div'); row.className = 'jvmProcess'; row.id = 'jvm-option-'+index;
      row.setAttribute('role','option'); row.title = fullName(item);
      row.append(make('span',String(item.pid)),make('span',shortName(item)));
      row.onclick = () => { if (!attaching) { select(item); $('jvmProcesses').focus(); } };
      row.ondblclick = event => {
        if (!attaching && event.button === 0) { select(item); attach(); }
      };
      return row;
    });
    if (!rows.length) {
      const empty = make('p',query ? 'No matching JVM processes' : emptyMessage);
      empty.className = 'jvmEmpty'; rows.push(empty);
    }
    $('jvmProcesses').replaceChildren(...rows);
    select(visible.includes(selected) ? selected : visible.find(attachable) || visible[0]);
  }

  function reportError(error) {
    const message = errorText(error);
    $('jvmStatus').textContent = message;
    $('jvmPermissions').hidden = !message.includes('java.agent');
  }

  async function scan() {
    const n = ++revision, current = () => n === revision && $('jvmPicker').open;
    const active = origin === 'connections' ? attached.get(selectedTarget)?.data : connection;
    const preferredPid = selected?.pid ?? active?.pid;
    const preferredStart = selected?.startTime ?? active?.startTime;
    selected = undefined; processes = [];
    const loading = 'Scanning JVM processes';
    render(loading); $('jvmSummary').textContent = loading;
    $('jvmStatus').textContent = ''; $('jvmPermissions').hidden = true; $('refreshJvm').disabled = true;
    try {
      const result = await call('listLocalJvms');
      if (!current()) return;
      processes = result.processes;
      selected = processes.find(item => attachable(item) && String(item.pid) === String(preferredPid)
        && (preferredStart == null || item.startTime === preferredStart));
      $('jvmSummary').textContent = processes.length ? processes.length+' JVM process(es) available' : 'Start a Java application and click Refresh';
      render();
      if (selected) select(selected, true);
    } catch (error) {
      if (current()) { $('jvmSummary').textContent = 'Could not load JVM processes'; render(); reportError(error); }
    } finally { if (current()) $('refreshJvm').disabled = false; }
  }

  async function attach() {
    if (attaching || !attachable(selected)) return;
    const target = selected, stamp = epoch;
    attaching = true; $('jvmPermissions').hidden = true;
    $('confirmJvm').disabled = $('refreshJvm').disabled = $('cancelJvm').disabled = $('jvmFilter').disabled = true;
    $('jvmStatus').textContent = '正在附着到 PID '+target.pid+'…';
    try {
      const result = await call('attachLocalJvm',{pid:target.pid,startTime:target.startTime});
      if (stamp !== epoch) { $('jvmPicker').close(); return; }
      const {httpPort,tcpPort}=result;
      $('http').value = httpPort; $('tcp').value = tcpPort;
      if (context.mode==='workbench') {
        const key = httpPort+'/'+tcpPort;
        rememberTarget(key,result,httpPort,tcpPort);
        $('targetfilter').value = ''; setProbeForm(false);
      }
      $('jvmPicker').close();
      if (!context.empty) await connect(result.instance);
      if (stamp !== epoch) return;
      if (origin==='connections') {
        showWorkbenchPage('connectionPage');
        $('probestatus').textContent=(result.reused ? '已连接到 PID ' : '已附着到 PID ')+result.pid;
      }
    } catch(error) {
      if (stamp===epoch) { attaching=false; select(target); reportError(error); }
    } finally {
      attaching=false;
      $('refreshJvm').disabled = $('cancelJvm').disabled = $('jvmFilter').disabled = false;
    }
  }

  function position() {
    const dialog = $('jvmPicker');
    if (!anchor || !dialog.open) return;
    const rect = dialog.getBoundingClientRect();
    dialog.style.left = Math.max(4,Math.min(anchor.x,innerWidth-rect.width-4))+'px';
    dialog.style.top = Math.max(4,Math.min(anchor.y,innerHeight-rect.height-4))+'px';
  }

  function open(from,event) {
    if (attaching || busy || probing) return;
    const rect = event.currentTarget.getBoundingClientRect();
    anchor = event.detail ? {x:event.clientX+10,y:event.clientY-10} : {x:rect.right,y:rect.bottom};
    origin=from; selected=undefined; processes=[];
    $('jvmFilter').value=''; $('jvmFilter').hidden=true;
    $('jvmPicker').showModal(); position(); $('jvmProcesses').focus(); scan();
  }

  function openForReconnect(name) {
    const button = $('attachlocal');
    open('connections',{currentTarget:button,detail:0});
    if ($('jvmPicker').open) {
      $('jvmFilter').hidden = false; $('jvmFilter').value = name; $('jvmFilter').focus();
    }
  }

  function navigate(event) {
    const key = event.key, filter = $('jvmFilter'), list = $('jvmProcesses');
    if (attaching || event.isComposing) return;
    if (key==='Escape') {
      event.preventDefault();
      if (!filter.hidden) { filter.value=''; filter.hidden=true; render(); list.focus(); }
      else $('jvmPicker').close();
      return;
    }
    if (event.target!==list && event.target!==filter) return;
    const find = (event.ctrlKey || event.metaKey) && key.toLowerCase()==='f';
    const type = event.target===list && key.length===1 && !event.ctrlKey && !event.metaKey && !event.altKey;
    if (find || type) {
      event.preventDefault(); filter.hidden=false; filter.focus();
      if (find) filter.select();
      else { filter.value+=key; render(); }
      return;
    }
    if (key==='Enter') { event.preventDefault(); attach(); return; }
    if (!['ArrowUp','ArrowDown','Home','End'].includes(key) || !visible.length) return;
    if (event.target===filter && (key==='Home' || key==='End')) return;
    event.preventDefault();
    const index = key==='Home' ? 0 : key==='End' ? visible.length-1 : visible.indexOf(selected)+(key==='ArrowDown' ? 1 : -1);
    select(visible[Math.max(0,Math.min(index,visible.length-1))],true);
  }

  function bind() {
    $('attachlocal').onclick=e=>open('connections',e);
    $('attachmethod').onclick=e=>open('method',e);
    $('attachdeploy').onclick=e=>open('deployment',e);
    $('jvmFilter').oninput=()=>render();
    $('refreshJvm').onclick=()=>{ $('jvmProcesses').focus(); scan(); };
    $('jvmPermissions').onclick = async () => {
      try { await call('openPermissions'); }
      catch (error) { $('jvmStatus').textContent = errorText(error); }
    };
    $('confirmJvm').onclick=attach;
    const dialog = $('jvmPicker');
    $('cancelJvm').onclick=()=>dialog.close();
    dialog.oncancel=e=>{if(attaching)e.preventDefault();};
    dialog.onkeydown=navigate;
    dialog.onpointerdown=e=>{
      if (attaching || e.target!==dialog) return;
      const r = dialog.getBoundingClientRect();
      if (e.clientX<r.left || e.clientX>r.right || e.clientY<r.top || e.clientY>r.bottom) dialog.close();
    };
    new ResizeObserver(position).observe(dialog);
    window.addEventListener('resize',position);
  }
  return {bind,openForReconnect};
})();
