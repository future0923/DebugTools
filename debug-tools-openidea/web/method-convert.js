'use strict';

// Keep raw JSON values so that Java longs and BigDecimals survive a conversion.
function rawProperties(text) {
  const object = JSON.parse(text);
  if (!object || Array.isArray(object) || typeof object !== 'object') throw new Error('需要一个 JSON 对象');
  const entries = new Map();
  const tokens = [...text.matchAll(/"(?:\\.|[^"\\])*"|[^\s{}\[\],:]+|[{}\[\],:]/g)];
  let i = 1;
  while (tokens[i][0] !== '}') {
    const key = JSON.parse(tokens[i][0]);
    i += 2;
    const start = tokens[i].index;
    let depth = 0;
    do {
      const t = tokens[i++][0];
      if (t === '{' || t === '[') depth++;
      if (t === '}' || t === ']') depth--;
    } while (depth);
    entries.set(key, text.slice(start, tokens[i].index).trim());
    if (tokens[i][0] === ',') i++;
  }
  return entries;
}

function convertRequest(format, importing, text, parameters) {
  const pair = (key, value) => JSON.stringify(key) + ':' + value;
  const pack = (name, value) => pair(name, '{"type":' + JSON.stringify(/^[{[]/.test(value) ? 'json_entity' : 'simple') + ',"content":' + value + '}');
  if (importing) {
    let entries;
    if (format === 'JSON') {
      text = text.trim(); JSON.parse(text);
      const isEntity = parameters.length === 1 && !parameters[0].simple;
      entries = isEntity ? [[parameters[0].name,text]] : [...rawProperties(text)];
    } else if (format === 'Query') {
      entries = [...new URLSearchParams(text.trim().replace(/^\?/,''))].map(([name,value])=>[name,JSON.stringify(value)]);
    } else {
      const simple = parameters.filter(p=>p.simple);
      const values = text.trim().replace(/^\//,'').split('/');
      if (text.trim() === '') values.length = 0;
      if (values.length !== simple.length) throw new Error('路径段数需要与简单类型参数数量一致');
      entries = simple.map((p,i)=>[p.name, JSON.stringify(decodeURIComponent(values[i]))]);
    }
    return formatJson('{' + entries.map(([key, raw]) => pack(key, raw)).join(',') + '}');
  }

  const entries = [...rawProperties(text)].map(([key, raw]) => {
    const item = rawProperties(raw);
    if (!item.has('content') || !item.has('type')) throw new Error('请检查参数 ' + key + ' 的 type 和 content');
    return {key, kind:JSON.parse(item.get('type')), value:item.get('content')};
  });
  if (format === 'JSON') {
    if (entries.length === 1 && entries[0].kind === 'json_entity') return formatJson(entries[0].value);
    const values = entries.filter(e => e.kind === 'simple' || e.kind === 'json_entity');
    return formatJson('{' + values.map(e => pair(e.key,e.value)).join(',') + '}');
  }
  const simple = entries.filter(e=>e.kind === 'simple');
  const strValue = raw => raw.startsWith('"') ? JSON.parse(raw) : raw;
  if (format === 'Path') return simple.filter(e=>e.value !== 'null').map(e=>'/'+encodeURIComponent(strValue(e.value))).join('');
  return new URLSearchParams(simple.map(e=>[e.key,e.value === 'null' ? '' : strValue(e.value)])).toString();
}

function bindParamConversion() {
  const dialog = $('paramconvert'), text = $('convertText'), error = $('convertError');
  let importing, owner, params;
  const selectedFormat = () => dialog.querySelector('input:checked').value;
  function updateExport() {
    try { text.value = convertRequest(selectedFormat(),false,$('params').value,params); error.textContent = ''; }
    catch (e) { text.value = ''; error.textContent = errorText(e); }
  }
  function open(importMode) {
    owner = epoch; importing = importMode;
    params = context.source.parameters.map((p,i) => {
      const t = methods[Number($('signature').value)]?.parameterTypes[i] || p.type;
      return {name:p.name,simple:/^(?:(?:java\.lang\.)?(?:String|Boolean|Byte|Character|Short|Integer|Long|Float|Double)|boolean|byte|char|short|int|long|float|double|java\.math\.(?:BigDecimal|BigInteger))$/.test(t)};
    });
    dialog.querySelector('input[value=JSON]').checked = true;
    $('convertTitle').textContent = importMode ? '导入参数' : '导出参数';
    $('applyConvert').textContent = importMode ? '导入' : '复制';
    text.value = ''; text.readOnly = !importMode; error.textContent = '';
    if (!importMode) updateExport();
    dialog.showModal(); text.focus();
  }
  $('importparams').onclick = () => open(true);
  $('exportparams').onclick = () => open(false);
  dialog.querySelector('fieldset').onchange = () => { if (!importing) updateExport(); };
  $('closeConvert').onclick = () => dialog.close();
  $('applyConvert').onclick = async () => {
    if (owner !== epoch) { dialog.close(); return; }
    try {
      if (importing) {
        paramEditor.setText(convertRequest(selectedFormat(),true,text.value,params));
      } else {
        if (error.textContent) return;
        await call('copyRequest',{text:text.value});
      }
      dialog.close();
    } catch (e) { error.textContent = errorText(e); }
  };
}
