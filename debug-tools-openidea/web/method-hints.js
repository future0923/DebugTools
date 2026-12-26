'use strict';

function parameterAnnotations(text, source) {
  if (!source) return [];
  const schema = source.fieldSchema || {}, annotations = [];
  const parameters = new Map(source.parameters.map(p => [p.name,p.type]));
  for (const object of methodCompletion.scan(text,schema)) {
    if (!object.object || (object.path && !object.path.includes('/'))) continue;
    if (object.envelope && object.envelope.members.find(m => m.key.name === 'type')?.value?.name !== 'json_entity') continue;
    const node = schema[object.path];
    if (node?.container === 'map') continue;
    for (const {key,value} of object.members) {
      if (!value || (value.members && value.close === text.length)) continue;
      const path = object.path ? (node?.refPath || object.path)+'/'+key.name : key.name;
      const field = schema[path];
      const type = field?.type || (!object.path && parameters.get(key.name));
      const summary = (field?.comment || source.comments?.[path] || '').split(/\r?\n/).find(s => s.trim())?.trim() || '';
      const doc = summary.length > 48 ? summary.slice(0,48).trimEnd()+'...' : summary;
      const hint = [type ? '['+type+']' : '',doc].filter(Boolean).join(' ');
      if (hint) annotations.push({end:value.end, text:'  // '+hint});
    }
  }
  return annotations;
}

function createParamEditor() {
  const input = $('params'), section = $('param'), docs = new Map();
  const mode = {name:'javascript',json:true};
  const cm = CodeMirror.fromTextArea(input,{
    mode, lineNumbers:true, indentUnit:4, tabSize:4, lineWrapping:false, inputStyle:'textarea',
    foldGutter:true, gutters:['CodeMirror-linenumbers','CodeMirror-foldgutter'],
    autoCloseBrackets:true, matchBrackets:true, screenReaderLabel:input.getAttribute('aria-label')
  });
  let activeId, marks = [], hintTimer;
  const toggle = $('togglehints');
  function clearHints() {
    clearTimeout(hintTimer);
    for (const mark of marks) mark.clear();
    marks = [];
  }
  function renderHints() {
    cm.operation(() => {
      clearHints();
      if (toggle.getAttribute('aria-pressed') !== 'true') return;
      for (const hint of parameterAnnotations(cm.getValue(),context?.source)) {
        const {line} = cm.posFromIndex(hint.end);
        const widget = make('span',hint.text);
        widget.className = 'paramHint';
        widget.setAttribute('aria-hidden','true');
        marks.push(cm.setBookmark({line,ch:cm.getLine(line).length},{widget,insertLeft:true}));
      }
    });
  }
  cm.on('renderLine',(_cm,line,element) => {
    const indent = CodeMirror.countColumn(line.text,null,cm.getOption('tabSize'));
    if (indent > 4) element.style.setProperty('--guide-width',(indent-4)+'ch');
  });
  cm.on('change',() => {
    cm.save();
    updateRequestMarks();
    clearTimeout(hintTimer);
    hintTimer = setTimeout(renderHints,100);
  });
  toggle.onclick = () => {
    toggle.setAttribute('aria-pressed',String(toggle.getAttribute('aria-pressed') !== 'true'));
    renderHints();
  };
  // Refresh after changing tabs or dragging the result splitter, once the editor is measurable.
  new ResizeObserver(() => { if (section.clientWidth && section.clientHeight) cm.refresh(); }).observe(section);
  return {
    cm,
    activate(id,reset) {
      if (id !== activeId || reset) {
        clearHints();
        if (reset || !docs.has(id)) docs.set(id,new CodeMirror.Doc('',mode));
        cm.swapDoc(docs.get(id));
        activeId = id;
      }
      cm.save();
    },
    forget(id) { docs.delete(id); },
    refresh() { if (section.clientWidth) cm.refresh(); },
    setText(text) {
      if (cm.getValue() !== text) cm.setValue(text);
      cm.save();
      renderHints();
      updateRequestMarks();
    }
  };
}
