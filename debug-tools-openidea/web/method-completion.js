'use strict';

// The editor's document can contain an unfinished key or a missing comma while a user is typing.
const methodCompletion = (() => {
  function tokens(text) {
    const result = [];
    const expression = /\s+|"(?:\\[^\n]|[^"\\\n])*"|[{}\[\],:]|"[^"\n,:{}\[\]]*|[^\s"{}\[\],:]+/gy;
    for (const match of text.matchAll(expression)) {
      const raw = match[0];
      if (/^\s/.test(raw)) continue;
      const quoted = raw[0] === '"';
      let name = raw;
      if (quoted) {
        try { name = JSON.parse(raw); }
        catch { name = raw.slice(1); }
      }
      result.push({kind: quoted || raw.length > 1 || !'{}[],:'.includes(raw) ? 'word' : raw,
        start:match.index, end:match.index + raw.length, name, quoted});
    }
    return result;
  }

  function scan(text, schema) {
    const items = tokens(text), stack = [], containers = [];
    for (let i=0; i<items.length; i++) {
      const token = items[i], {kind} = token, parent = stack.at(-1);
      if (kind === '}' || kind === ']') {
        if (parent && (kind === '}') === parent.object) {
          parent.close = token.start;
          parent.end = token.end;
          stack.pop();
        }
        continue;
      }
      if (kind === ',') {
        if (parent) { parent.commas.push(token.start); parent.member = null; }
        continue;
      }
      if (kind === ':') {
        if (parent?.member) parent.member.colon = token;
        continue;
      }
      const member = parent?.member;
      if (parent?.object && kind === 'word' &&
          (!member?.colon || member.value || items[i+1]?.kind === ':')) {
        parent.member = {key:token};
        parent.members.push(parent.member);
        continue;
      }
      let value = token;
      if (kind === '{' || kind === '[') {
        const parentPath = parent?.path || '';
        const inContent = parentPath.includes('/');
        const node = inContent ? schema?.[parentPath] : null;
        const part = !parent?.object || node?.container === 'map' ? '*' : member?.key.name;
        const base = node?.refPath || parentPath;
        const path = !parent ? '' : base ? base + '/' + part : part;
        const envelope = parentPath && !inContent ? parent : parent?.envelope;
        value = {object:kind === '{', path, envelope, start:token.start, end:text.length,
          open:token.end, close:text.length, members:[], commas:[]};
        containers.push(value);
        stack.push(value);
      }
      if (parent?.object && member?.colon && !member.value) member.value = value;
    }
    return containers;
  }

  function exampleAt(root, path) {
    let value = root;
    for (const name of path ? path.split('/') : []) {
      if (value == null || typeof value !== 'object') return undefined;
      value = name === '*' ? Object.values(value)[0] : Object.hasOwn(value,name) ? value[name] : undefined;
    }
    return value;
  }

  function options(source, path) {
    const schema = source.fieldSchema || {}, node = schema[path], sample = source.examples?.all;
    const root = !path, envelope = path && !path.includes('/');
    const base = (!envelope && node?.refPath) || path, object = exampleAt(sample,base);
    if (!root && !envelope && !path.split('/').includes('content')) return [];
    if (node?.container === 'map' && !envelope) return [];
    let names;
    if (root) names = source.parameters?.map(p => p.name) ?? Object.keys(sample || {});
    else if (envelope) names = Object.keys(object || {});
    else if (node) names = node.fields || [];
    else names = object && typeof object === 'object' && !Array.isArray(object) ? Object.keys(object) : [];
    return names.map(name => {
      const childPath = base ? base+'/'+name : name;
      const meta = schema[childPath] || {};
      const example = exampleAt(sample,childPath);
      let template = '""';
      if (root) template = JSON.stringify(example ?? {type:'simple',content:''});
      else if (envelope && name === 'type') template = JSON.stringify(example ?? 'simple');
      else if (meta.container === 'array' || Array.isArray(example)) template = '[]';
      else if (meta.container === 'object' || meta.container === 'map' || (example && typeof example === 'object')) template = '{}';
      else if (typeof example === 'number' || /^(?:byte|short|int|long|float|double|Byte|Short|Integer|Long|Float|Double|BigDecimal|BigInteger)$/.test(meta.type)) template = '0';
      else if (typeof example === 'boolean' || /^(?:boolean|Boolean)$/.test(meta.type)) template = 'false';
      return {name, type:meta.type || '', owner:meta.owner || '', comment:meta.comment || source.comments?.[childPath] || '', template};
    });
  }

  function matchName(name, prefix) {
    const target = name.toLowerCase(), query = prefix.toLowerCase();
    const at = target.indexOf(query);
    if (at === 0) return {rank:0, indices:Array.from({length:query.length},(_,i) => i)};
    const humps = [...name.matchAll(/^.|[A-Z]|(?<=[_\-])./gu)];
    if (humps.map(match => match[0]).join('').toLowerCase().startsWith(query))
      return {rank:1, indices:humps.slice(0,query.length).map(match => match.index)};
    if (at > 0) return {rank:2, indices:Array.from({length:query.length},(_,i) => at+i)};
    const indices = [];
    let cursor = 0;
    for (const char of query) {
      const next = target.indexOf(char,cursor);
      if (next < 0) return;
      indices.push(next);
      cursor = next+1;
    }
    return {rank:3, indices};
  }

  const kinds = ['unknown','simple','enum','json_entity','lambda','bean','request','response','file','class'];
  function valueAt(text,offset,object,source) {
    const parentType = object.members.find(m=>m.key.name === 'type')?.value?.name;
    const member = object.members.find(m => m.colon && m.colon.end <= offset &&
      (m.value ? m.value.start <= offset && offset <= m.value.end :
        !object.commas.some(pos => pos >= m.colon.end && pos < offset)));
    if (object.object && (!member || member.value?.members)) return;
    let token = member?.value;
    if (!object.object) {
      const from = (object.commas.findLast(pos => pos < offset) ?? object.start)+1;
      const to = object.commas.find(pos => pos >= offset) ?? object.close;
      const part = text.slice(from,to), raw = part.trim();
      if (/^[{[]/.test(raw)) return;
      const start = from+part.indexOf(raw);
      if (raw && (offset < start || offset > start+raw.length)) return;
      if (raw) token = {start,end:start+raw.length,quoted:raw[0]==='"'};
    }
    const start = token?.start ?? offset, end = token?.end ?? offset;
    const prefix = text.slice(start+(token?.quoted ? 1 : 0),offset).replace(/"$/,'');
    const key = member?.key.name;
    const envelope = object.path && !object.path.includes('/');
    const base = source.fieldSchema?.[object.path];
    const path = (base?.refPath || object.path)+'/'+(object.object && (envelope || base?.container !== 'map') ? key : '*');
    const meta = source.fieldSchema?.[path] || {};
    let names, action;
    if (envelope && key === 'type') names = kinds;
    else if (envelope && key !== 'content') return;
    else if ((envelope && parentType === 'file') || /^(?:java\.io\.File|(?:org\.springframework\.web\.multipart\.)?MultipartFile|File)$/.test(meta.type)) {
      action = 'file'; names = ['Choose file path…'];
    } else if ((envelope && parentType === 'class') || /^(?:java\.lang\.)?Class(?:<|$)/.test(meta.type)) {
      if (!prefix.trim()) return;
      return {choices:[],query:prefix,start,end,prefix,valueOnly:true};
    } else names = meta.enumValues || [];
    const choices = names.flatMap(name => {
      const match = matchName(name,prefix);
      if (!match && !action) return [];
      return [{name, action, type:meta.type || '',comment:meta.enumComments?.[name] || '',indices:match?.indices || []}];
    });
    if (choices.length) return {choices,start,end,prefix,valueOnly:true};
  }

  function at(text, offset, source) {
    if (!source) return;
    const containers = scan(text,source.fieldSchema);
    const object = containers.findLast(c => c.open <= offset && offset <= c.close);
    if (!object) return;
    const value = valueAt(text,offset,object,source);
    if (value) return value;
    if (!object.object) return;
    const envelope = object.envelope;
    if (envelope) {
      const type = envelope.members.find(m => m.key.name === 'type')?.value;
      if (!type?.quoted || type.name !== 'json_entity') return;
    }
    const member = object.members.find(m => m.key.start < offset && offset <= m.key.end);
    if (!member && object.members.some(m =>
      m.key.end <= offset && (m.value ? offset <= m.value.end : m.colon && offset >= m.colon.start &&
        !object.commas.some(p => p >= m.colon.end && p < offset)))) return;
    const key = member?.key;
    let prefix = key ? text.slice(key.start+(key.quoted ? 1 : 0),offset) : '';
    if (key?.quoted && prefix.endsWith('"')) prefix = prefix.slice(0,-1);
    const start = key?.start ?? offset, end = key?.end ?? offset;
    const used = new Set(object.members.filter(m => m !== member).map(m => m.key.name));
    const choices = [];
    for (const option of options(source,object.path)) {
      if (used.has(option.name)) continue;
      const match = matchName(option.name,prefix);
      if (match) choices.push({...option,...match});
    }
    choices.sort((a,b) => a.rank-b.rank);
    if (!choices.length) return;
    const previous = object.members.findLast(m => m !== member && m.key.start < start);
    const next = object.members.find(m => m !== member && m.key.start >= end);
    const hasComma = (left,right) => object.commas.some(p => left <= p && p < right);
    const after = previous?.value?.end ?? previous?.key.end;
    return {choices, start, end, colon:member?.colon, value:member?.value, prefix,
      commaBefore: previous && !hasComma(after,start) ? after : null,
      commaAfter: !!next && !hasComma(member?.value?.end ?? member?.colon?.end ?? end,next.key.start),
      nextKey: next?.key.start,
      danglingComma: !next && object.commas.find(p => p >= (member?.value?.end ?? member?.colon?.end ?? end) &&
        /^\s*$/.test(text.slice(p+1,object.close)))};
  }

  function edit(text, proposal, option) {
    const key = JSON.stringify(option.insert ?? option.name);
    if (proposal.valueOnly) return {from:proposal.start,to:proposal.end,text:key,cursor:proposal.start+key.length-1};
    const start = proposal.commaBefore ?? proposal.start;
    const leading = proposal.commaBefore == null ? '' : ',' + (text.slice(start,proposal.start) || ' ');
    let replacement = leading + key, end = proposal.end, caret = replacement.length;
    if (!proposal.value) {
      if (proposal.colon) {
        end = proposal.colon.end;
        replacement += text.slice(proposal.end,end);
      } else replacement += ':';
      replacement += ' ' + option.template;
      // Keep the caret inside a newly inserted string, array or object.
      caret = replacement.length - (/^["{\[]/.test(option.template) ? 1 : 0);
    }
    if (proposal.commaAfter || Number.isInteger(proposal.danglingComma)) {
      // Preserve existing values verbatim (including Java longs and unfinished nested data).
      const valueEnd = proposal.value?.end ?? end;
      replacement += text.slice(end,valueEnd);
      end = valueEnd;
      if (proposal.commaAfter) replacement += proposal.nextKey === end ? ', ' : ',';
      else {
        replacement += text.slice(end,proposal.danglingComma);
        end = proposal.danglingComma + 1;
      }
    }
    return {from:start, to:end, text:replacement, cursor:start + caret};
  }

  function bind(cm, getSource) {
    const popup = document.createElement('div');
    popup.className = 'field-completion';
    popup.id = 'field-completion';
    popup.hidden = true;
    popup.setAttribute('role','listbox');
    popup.setAttribute('aria-label','字段补全');
    document.body.append(popup);
    const input = cm.getInputField();
    input.setAttribute('aria-autocomplete','list');
    input.setAttribute('aria-controls',popup.id);
    let active, selected = 0, changed = false, generation = 0;
    function hide() {
      generation++;
      active = null;
      popup.hidden = true;
      input.removeAttribute('aria-activedescendant');
    }
    function select(index) {
      selected = index;
      for (const [i,row] of Array.from(popup.children).entries())
        row.setAttribute('aria-selected',String(i === index));
      const row = popup.children[index];
      input.setAttribute('aria-activedescendant',row.id);
      row.scrollIntoView({block:'nearest'});
    }
    async function show(explicit) {
      hide();
      if (cm.somethingSelected() || !cm.hasFocus()) return;
      const text = cm.getValue(), cursor = cm.indexFromPos(cm.getCursor()), source = getSource();
      const choices = at(text,cursor,source);
      if (!choices || (!explicit && !choices.prefix)) return;
      if (choices.query) {
        const request = generation;
        try {
          const names = await call('completeClass',{prefix:choices.query});
          if (request !== generation || cm.getValue() !== text || getSource() !== source || !cm.hasFocus()) return;
          choices.choices = names.map(insert => {
            const name = insert.split('.').pop();
            return {name,insert,type:insert.slice(0,-(name.length+1)),indices:matchName(name,choices.query)?.indices || []};
          });
        } catch { return; }
        if (!choices.choices.length) return;
      }
      active = {...choices, text, cursor, source};
      popup.replaceChildren();
      for (const [i,o] of choices.choices.entries()) {
        const row = document.createElement('div');
        row.id = 'field-choice-'+i;
        row.setAttribute('role','option');
        const icon = document.createElement('i');
        const name = document.createElement('strong'), details = document.createElement('span'), type = document.createElement('small');
        let after = 0;
        for (const index of o.indices) {
          name.append(o.name.slice(after,index));
          const matched = document.createElement('mark');
          matched.textContent = o.name[index];
          name.append(matched);
          after = index+1;
        }
        name.append(o.name.slice(after));
        details.textContent = [o.owner && '('+o.owner+')',o.comment].filter(Boolean).join(' ');
        type.textContent = o.type;
        row.title = [o.name,details.textContent,o.type].filter(Boolean).join(' ');
        row.append(icon,name,details,type);
        row.addEventListener('mousemove',() => { if (selected !== i) select(i); });
        row.addEventListener('mousedown',event => { if (event.button === 0) { event.preventDefault(); accept(i); } });
        popup.append(row);
      }
      popup.hidden = false;
      position();
      select(0);
    }
    function position() {
      if (!active || popup.hidden) return;
      const anchor = cm.cursorCoords(null,'window');
      const nameOffset = active.start + (cm.getValue()[active.start] === '"' ? 1 : 0);
      const prefixLeft = cm.cursorCoords(cm.posFromIndex(nameOffset),'window').left;
      const bounds = popup.getBoundingClientRect();
      // Align the first letter of the lookup item with the prefix in the editor.
      const labelInset = popup.querySelector('strong').getBoundingClientRect().left - bounds.left;
      const left = Math.max(4,Math.min(prefixLeft-labelInset,innerWidth-bounds.width-4));
      const top = anchor.bottom+bounds.height <= innerHeight-4 ? anchor.bottom : Math.max(4,anchor.top-bounds.height);
      popup.style.left = left+'px';
      popup.style.top = top+'px';
    }
    async function accept(index) {
      if (!active || getSource() !== active.source || cm.getValue() !== active.text ||
          cm.indexFromPos(cm.getCursor()) !== active.cursor) { hide(); return; }
      const proposal = active;
      let option = proposal.choices[index];
      if (option.action === 'file') {
        hide();
        const doc = cm.getDoc();
        try {
          const file = await call('chooseParameterFile');
          if (!file || doc !== cm.getDoc() || getSource() !== proposal.source || cm.getValue() !== proposal.text) return;
          option = {...option,insert:file};
        } catch (error) { notice(errorText(error)); return; }
      }
      const patch = edit(proposal.text,proposal,option);
      const start = cm.posFromIndex(patch.from), end = cm.posFromIndex(patch.to);
      hide();
      cm.operation(() => {
        cm.replaceRange(patch.text,start,end,'complete');
        cm.setCursor(cm.posFromIndex(patch.cursor));
      });
      cm.focus();
    }
    // A capture listener handles list navigation before CodeMirror's own Tab / Enter bindings.
    input.addEventListener('keydown',event => {
      if (event.isComposing) return;
      if (event.ctrlKey && !event.altKey && !event.metaKey && (event.code === 'Space' || event.key === ' ')) {
        event.preventDefault(); event.stopPropagation(); show(true); return;
      }
      if (!active || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return;
      const count = active.choices.length;
      switch (event.key) {
        case 'ArrowDown': select((selected+1)%count); break;
        case 'ArrowUp': select((selected+count-1)%count); break;
        case 'Enter': case 'Tab': accept(selected); break;
        case 'Escape': hide(); break;
        default: return;
      }
      event.preventDefault(); event.stopPropagation();
    },true);
    // CM batches changes and cursor movement in one operation. Open only after its cursor settles.
    let scheduled = false;
    const schedule = () => {
      if (scheduled) return;
      scheduled = true;
      queueMicrotask(() => {
        scheduled = false;
        if (changed) show(false);
        else hide();
        changed = false;
      });
    };
    cm.on('change',(_cm,change) => { changed = change.origin === '+input' || change.origin === '+delete'; schedule(); });
    cm.on('cursorActivity',schedule);
    cm.on('blur',hide);
    // CodeMirror scrolls the current input into view on narrow panes as well as on user scroll.
    cm.on('scroll',() => {
      if (!active) return;
      const cursor = cm.cursorCoords(null,'window'), bounds = cm.getWrapperElement().getBoundingClientRect();
      if (cursor.bottom < bounds.top || cursor.top > bounds.bottom || cursor.right < bounds.left || cursor.left > bounds.right) hide();
      else position();
    });
    window.addEventListener('resize',hide);
    document.addEventListener('pointerdown',event => { if (!popup.contains(event.target)) hide(); });
    return {hide};
  }

  return {at, edit, bind, scan, kinds};
})();
if (typeof module === 'object' && module.exports) module.exports = methodCompletion;
