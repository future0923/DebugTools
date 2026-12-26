'use strict';

const sqlHistory = (() => {
  const files = new Map();
  const pageSize = 100;
  let source = '', project, pending = 0, fileNumber = 0, visibleCount = pageSize;
  let rows = [], selected = null, bound = false, status = '', omitted = 0;

  function fileRows(contents) {
    const text = contents.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n');
    const header = /^-- (\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}) \| ([^\n]*?) \| (\d+)ms[ \t]*$/gm;
    const matches = Array.from(text.matchAll(header));
    const result = [];
    function add(sql, timestamp, dbType, duration) {
      if (sql.trim()) result.push({sql:sql.trim(), timestamp, dbType, consumeTimeMillis:duration});
    }
    add(text.slice(0, matches[0]?.index ?? text.length));
    matches.forEach((item, i) => {
      add(text.slice(item.index + item[0].length, matches[i+1]?.index ?? text.length), item[1], item[2], Number(item[3]));
    });
    return result.reverse();
  }

  function dateLabel(time) {
    return typeof time === 'number' ? new Date(time).toLocaleString() : (time || '');
  }

  function render() {
    const term = $('sqlFilter').value.trim().toLocaleLowerCase();
    const matches = rows.filter(item => !term || [item.sql, item.dbType, item.applicationName, item.invocationId,
      dateLabel(item.timestamp), item.consumeTimeMillis].some(value => String(value ?? '').toLocaleLowerCase().includes(term)));
    const visible = matches.slice(0, visibleCount);
    if (!visible.includes(selected)) selected = null;
    function select(row, record) {
      $('sqlRows').querySelector('[aria-current=true]')?.removeAttribute('aria-current');
      row.setAttribute('aria-current','true');
      selected = record;
      $('sqlDetail').textContent = record.sql;
      $('sqlDetail').hidden = false;
      $('sqlCopy').disabled = false;
    }
    $('sqlRows').replaceChildren(...visible.map(item => {
      const row = document.createElement('tr');
      row.tabIndex = 0;
      if (item === selected) row.setAttribute('aria-current','true');
      const time = dateLabel(item.timestamp);
      const duration = item.consumeTimeMillis == null ? '' : item.consumeTimeMillis + ' ms';
      for (const value of [time, duration, item.sql]) {
        const cell = row.insertCell();
        cell.textContent = value;
        cell.title = value;
      }
      row.onclick = () => select(row,item);
      row.onkeydown = event => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          select(row,item);
        }
      };
      return row;
    }));
    $('sqlDetail').hidden = !selected;
    $('sqlDetail').textContent = selected?.sql || '';
    $('sqlCopy').disabled = !selected;
    $('sqlMore').hidden = matches.length <= visibleCount;
    const count = matches.length ? visible.length+' / '+matches.length+' 条记录' : '没有匹配的 SQL 记录';
    $('sqlStatus').textContent = status || (count + (omitted ? ' · 较早的 '+omitted+' 条记录超过消息大小上限' : ''));
  }

  function sources(preferred) {
    const dropdown = $('sqlSource');
    dropdown.replaceChildren();
    for (const [key,target] of attached) {
      const label = target.remark || target.data.application || '本机 JVM';
      dropdown.add(new Option(label+' · PID '+target.data.pid, key));
    }
    for (const [key,file] of files) dropdown.add(new Option(file.name,key));
    if (!dropdown.length) dropdown.add(new Option('No attached applications',''));
    const pick = [preferred, selectedTarget].find(key => key != null && (attached.has(key) || files.has(key)));
    dropdown.value = pick ?? dropdown.options[0].value;
    dropdown.disabled = !dropdown.value;
  }

  async function load() {
    const request = ++pending;
    source = $('sqlSource').value;
    const target = attached.get(source), file = files.get(source);
    rows = [];
    omitted = 0;
    selected = null;
    visibleCount = pageSize;
    $('sqlRefresh').disabled = !target;
    if (file) {
      rows = file.rows;
      status = rows.length ? '' : '这个文件没有 SQL 记录';
    } else {
      status = target ? '正在读取…' : '连接记录 SQL 的 JVM，或打开 SQL 历史文件。';
    }
    render();
    if (!target) return;
    try {
      const data = await call('recentSql', {instance:target.data.instance,httpPort:target.httpPort,tcpPort:target.tcpPort});
      if (request !== pending) return;
      rows = data.records.slice().reverse();
      omitted = data.omitted || 0;
      status = rows.length ? '' : '该 JVM 暂无 SQL 记录。Agent 开启 SQL 记录后，已执行的 JDBC 语句会出现在这里。';
    } catch (error) {
      if (request !== pending) return;
      status = '读取 SQL 历史失败。'+errorText(error);
    }
    render();
  }

  async function openFile() {
    const root = project;
    try {
      const file = await openidea.openFile({filters:[{name:'SQL',extensions:['sql']}]});
      if (!file || project !== root || targetRoot !== root) return;
      const data = typeof file.data === 'string' ? file.data : new TextDecoder().decode(new Uint8Array(file.data));
      const key = 'file/'+ ++fileNumber;
      files.set(key,{name:file.name,rows:fileRows(data)});
      sources(key);
      $('sqlFilter').value = '';
      await load();
    } catch (error) {
      if (project === root) $('sqlStatus').textContent = '打开 SQL 文件失败。'+errorText(error);
    }
  }

  function show() {
    if (!bound) {
      $('sqlSource').onchange = load;
      $('sqlRefresh').onclick = load;
      $('sqlOpen').onclick = openFile;
      $('sqlFilter').oninput = () => { visibleCount = pageSize; render(); };
      $('sqlMore').onclick = () => { visibleCount += pageSize; render(); };
      $('sqlCopy').onclick = async () => {
        if (!selected) return;
        const statement = selected;
        try {
          await call('copySql',{text:statement.sql});
          if (selected === statement) $('sqlStatus').textContent = 'SQL 已复制';
        } catch (error) {
          if (selected === statement) $('sqlStatus').textContent = errorText(error);
        }
      };
      bound = true;
    }
    if (project !== targetRoot) {
      project = targetRoot;
      files.clear();
      source = '';
      $('sqlFilter').value = '';
    }
    sources(source);
    return load();
  }
  return {show};
})();
