'use strict';

async function invokeTarget(fields, stillCurrent, draft, expectedStream = streamSupported(context?.source)) {
  const initial = await call('invoke', fields);
  if (!initial.job) return initial;

  const job = initial.job;
  async function releaseJob() {
    // Host checks the job id. A delayed cleanup cannot cancel the next invocation.
    try { await call('cancelInvocation',{job}); } catch { /* Already exited or superseded. */ }
  }
  if (!stillCurrent()) {await releaseJob();return initial;}
  const stop = document.getElementById('stopstream');
  let buffer = '', errors = '', result, stopping = false, cancelled = false;
  let stopRequest, duration;
  const state = createStreamState(draft);
  function readRecord(line) {
    if (!line.trim()) return;
    const record = JSON.parse(line);
    if (!record.eventType) { result = record; return; }
    appendStreamEvent(state,record);
    if (record.duration != null) duration = record.duration;
  }
  function paint() {
    stop.hidden = !!state.terminal;
    renderStream(state);
    if (duration != null) $('elapsed').textContent = duration+' ms';
  }

  async function cancel() {
    if (stopping || !stillCurrent()) return;
    stopping = true;
    stop.disabled = true;
    try {
      await call('cancelInvocation', {job});
      cancelled = true;
    } catch (error) {
      if (stillCurrent() && !state.terminal) notice(errorText(error));
      stop.disabled = false;
    } finally { stopping = false; }
  }

  const onStop = () => { stopRequest = cancel(); };
  stop.onclick = onStop;
  stop.hidden = true;
  stop.disabled = false;
  try {
    if (expectedStream) paint();
    while (stillCurrent()) {
      if (stopping) await stopRequest;
      if (cancelled) break;
      let poll;
      try { poll = await call('readInvocation', {job}); }
      catch (error) {
        if (stopping) await stopRequest;
        if (cancelled || !stillCurrent()) break;
        throw error;
      }
      if (!stillCurrent()) break;
      const count = state.events.length;
      buffer += poll.stdout || '';
      errors = (errors + (poll.stderr || '')).slice(-16384);
      const lines = buffer.split('\n');
      buffer = lines.pop();
      lines.forEach(readRecord);
      if (poll.status != null) {
        if (stopping) await stopRequest;
        if (cancelled) break;
        if (poll.status !== 0) throw new Error(errors.trim() || 'Java 助手退出，状态码 ' + poll.status);
        readRecord(buffer);
        if (!result) throw new Error('未收到完整调用结果，方法可能已执行。');
        if (!result.streamComplete) return result;
        break;
      }
      if (state.events.length !== count) paint();
      await delay(180);
    }
    if (cancelled && !state.terminal) state.terminal = 'CANCELLED';
    return {stream:true, streamState:state, duration};
  } catch (error) {
    if (stillCurrent() && !cancelled) await releaseJob();
    if(stillCurrent() && (expectedStream || state.events.length)) {
      state.terminal='ERROR';state.failure=errorText(error);
      return {stream:true,streamState:state,duration};
    }
    throw error;
  } finally {
    if (stop.onclick === onStop) { stop.onclick = null; stop.hidden = true; }
    if (!stillCurrent()) {
      releaseStreamResult({streamState:state});
      if (!cancelled) await releaseJob();
    }
  }
}

function streamSupported(source) {
  return source?.streaming === true;
}

function aggregateData(record, path) {
  if (record.eventType !== 'NEXT' || record.data == null) return '';
  const match = /^\$(?:\[((?!\d+\])[^\]]+)\])?/.exec(path);
  if (!match || (match[1] && match[1] !== (record.event || record.eventType))) return '';
  let rest = path.slice(match[0].length), raw = String(record.data).trim();
  if (!rest && record.dataClassName === 'java.lang.String' && !/^[{\[]/.test(raw)) return String(record.data);
  try {
    while (rest) {
      const token = /^(?:\.([^.[\]]+)|\[(\d+)\])/.exec(rest);
      if (!token) return '';
      if (token[1]) raw = rawProperties(raw).get(token[1]);
      else {
        if (!raw.startsWith('[')) return '';
        const array = methodCompletion.scan(raw)[0];
        const bounds = [array.start,...array.commas,array.close], index = Number(token[2]);
        if (index+1 >= bounds.length) return '';
        raw = raw.slice(bounds[index]+1,bounds[index+1]).trim();
      }
      if (raw == null) return '';
      rest = rest.slice(token[0].length);
    }
    return raw === 'null' ? '' : raw.startsWith('"') ? JSON.parse(raw) : raw;
  } catch { return ''; }
}

const streamStates = {COMPLETE:'Completed',ERROR:'Error',CANCELLED:'Cancelled'};

function streamOutcome(state) {
  return state.terminal === 'CANCELLED' ? '已取消订阅' : state.terminal === 'ERROR' ? '流式调用异常' : '调用完成';
}

function createStreamState(draft = {}) {
  const view = draft.streamDefault === 'Aggregate' ? 'Aggregate' : 'Events';
  return {events:[],selected:-1,view,path:draft.streamPath || '$',confirmed:view==='Aggregate',
    paths:new Set(['$']),terminal:null,split:45};
}

function appendStreamEvent(state,record) {
  if (state.terminal) return;
  record.receivedAt = new Date();
  state.events.push(record);
  if (record.eventType !== 'NEXT') {
    state.terminal = record.eventType;
    return;
  }
  if (state.paths.size >= 200 || !record.data) return;
  let value;
  try {value=JSON.parse(record.data);} catch {return;}
  function addPaths(item,path,depth) {
    if (depth>=8 || state.paths.size>=200 || !item || typeof item!=='object') return;
    if (Array.isArray(item)) {
      if (item.length) {
        const child=path+'[0]'; state.paths.add(child); addPaths(item[0],child,depth+1);
      }
    } else {
      for (const key of Object.keys(item)) {
        if (state.paths.size>=200) break;
        const child=path+'.'+key; state.paths.add(child); addPaths(item[key],child,depth+1);
      }
    }
  }
  addPaths(value,'$',0);
  if(state.paths.size<200) {
    const scoped='$['+(record.event || record.eventType)+']';
    state.paths.add(scoped);addPaths(value,scoped,0);
  }
}

function streamType(record) {
  return ['event','eventId','id','retry','comment'].some(k=>record[k]!=null) ? 'SSE' : record.eventType;
}

function streamPreview(record) {
  if (record.eventType==='NEXT') return record.data ?? '';
  return record.throwable || streamStates[record.eventType] || record.eventType;
}

function streamTime(date) {
  return [date.getHours(),date.getMinutes(),date.getSeconds()].map(n=>String(n).padStart(2,'0')).join(':')+
    '.'+String(date.getMilliseconds()).padStart(3,'0');
}

function streamDetail(section,state) {
  const detail=section.querySelector('.streamDetail'), splitter=section.querySelector('.streamSplitter');
  const record=state.events[state.selected];
  detail.hidden=splitter.hidden=!record;
  section.classList.toggle('withDetail',!!record);
  if (!record || detail.record===record) return;
  detail.record=record;
  section.style.setProperty('--stream-split',state.split+'%');
  const metadata=make('dl');
  const entries=[['Time',streamTime(record.receivedAt)],['Sequence',record.sequence],['Type',streamType(record)],
    ['event',record.event],['id',record.eventId ?? record.id],['retry',record.retry],['comment',record.comment],
    ['Class',record.dataClassName],['Throwable',record.throwable]];
  for (const [key,value] of entries) if(value!=null && String(value).trim()) metadata.append(make('dt',key),make('dd',value));
  const body=detail.querySelector('.streamDetailBody');
  let data=record.data ?? '';
  if(record.eventType!=='NEXT') data=streamPreview(record);
  else if (/^\s*[[{]/.test(data)) {
    try {data=formatJson(data);} catch { /* Keep unformatted data from the publisher. */ }
  }
  body.replaceChildren(metadata,make('b','Data'),make('pre',data));
  body.scrollTop=body.scrollLeft=0;
}

function streamEventPane(section,state) {
  const list=make('div'), spacer=make('div'), splitter=make('div'), detail=make('section');
  list.className='streamEvents';list.setAttribute('role','listbox');list.setAttribute('aria-label','Stream events');list.tabIndex=0;
  spacer.className='streamRows';
  list.append(spacer);section.append(list);
  splitter.className='streamSplitter';splitter.tabIndex=0;splitter.hidden=true;
  splitter.setAttribute('role','separator');splitter.setAttribute('aria-orientation','horizontal');splitter.setAttribute('aria-label','Event Detail');
  function setSplit(percent) {
    state.split=Math.max(3,Math.min(97,percent));section.style.setProperty('--stream-split',state.split+'%');
    splitter.setAttribute('aria-valuenow',String(Math.round(state.split)));
  }
  splitter.onpointerdown=e=>{e.preventDefault();splitter.setPointerCapture(e.pointerId);};
  splitter.onpointermove=e=>{
    if (!splitter.hasPointerCapture(e.pointerId)) return;
    const top=list.getBoundingClientRect().top, end=detail.getBoundingClientRect().bottom;
    if(end>top) setSplit(100*(e.clientY-top)/(end-top));
  };
  splitter.onkeydown=e=>{
    if(['ArrowUp','ArrowDown','Home','End'].includes(e.key)) {
      e.preventDefault();setSplit(e.key==='Home'?3:e.key==='End'?97:state.split+(e.key==='ArrowUp'?-5:5));
    }
  };
  setSplit(state.split);section.append(splitter);
  detail.className='streamDetail';detail.hidden=true;
  const header=make('div'),close=make('button'),body=make('div');
  header.className='streamDetailHeader';body.className='streamDetailBody';close.title='Close';close.setAttribute('aria-label','Close Event Detail');
  close.onclick=()=>{state.selected=-1;streamDetail(section,state);paintRows();list.focus();};
  header.append(make('b','Event Detail'),close);detail.append(header,body);section.append(detail);
  const height=28;
  function select(i) {
    state.selected=i;streamDetail(section,state);paintRows();
  }
  // The Swing list keeps every event and paints only visible rows. Preserve past data for new aggregate paths.
  function paintRows() {
    const first=Math.max(0,Math.floor(list.scrollTop/height)-2);
    const end=Math.min(state.events.length,first+Math.ceil(list.clientHeight/height)+6);
    const nodes=[];
    for (let i=first;i<end;i++) {
      const record=state.events[i],row=make('button'),type=streamType(record), label=make('span',type);
      label.className='streamKind '+type;
      row.setAttribute('role','option');row.setAttribute('aria-selected',String(i===state.selected));row.tabIndex=-1;
      row.append(make('b','#'+record.sequence),label);
      if(record.event) row.append(make('span',record.event));
      row.append(make('span',streamPreview(record).slice(0,180)));
      row.onclick=()=>{select(i);list.focus();};nodes.push(row);
    }
    spacer.style.paddingTop=first*height+'px';spacer.style.paddingBottom=Math.max(0,state.events.length-end)*height+'px';
    spacer.replaceChildren(...nodes);
  }
  list.onscroll=paintRows;
  list.onkeydown=e=>{
    if(!['ArrowUp','ArrowDown','Home','End'].includes(e.key)||!state.events.length) return;
    e.preventDefault();
    const i=e.key==='Home'?0:e.key==='End'?state.events.length-1:
      Math.min(state.events.length-1,Math.max(0,state.selected+(e.key==='ArrowUp'?-1:1)));
    if(i*height<list.scrollTop) list.scrollTop=i*height;
    else if((i+1)*height>list.scrollTop+list.clientHeight) list.scrollTop=(i+1)*height-list.clientHeight;
    select(i);
  };
  section.refresh = () => {
    const follow=section.count!==state.events.length;
    section.count=state.events.length;
    streamDetail(section,state);
    if(follow) {spacer.style.minHeight=(state.events.length*height)+'px';list.scrollTop=list.scrollHeight;}
    paintRows();
  };
}

function streamAggregatePane(section,state) {
  const form=make('form'),field=make('input'),suggestions=make('datalist'),label=make('label','Path'),confirm=make('button','Confirm');
  field.value=state.path; field.setAttribute('aria-label','Aggregate path');field.setAttribute('list','liveStreamPaths');
  field.spellcheck=false;suggestions.id='liveStreamPaths';label.append(field);form.append(label,suggestions,confirm);
  const result=make('pre');result.className='streamAggregateText';result.tabIndex=0;
  const hint=make('small','Use $[event].path to filter an SSE event.');hint.className='streamPathHelp';
  section.append(form,hint,result);
  form.onsubmit=e=>{
    e.preventDefault();state.path=field.value.trim() || '$';field.value=state.path;
    state.confirmed=true;section.rendered=0;result.replaceChildren();renderStream(state);
  };
  section.rendered=0;
  section.refresh=()=>{
    streamSuggestions(suggestions,state);
    result.hidden=!state.confirmed;
    if(!state.confirmed || section.rendered===state.events.length) return;
    const tail=state.events.slice(section.rendered).map(record=>aggregateData(record,state.path)).join('');
    if(tail) result.append(document.createTextNode(tail));
    section.rendered=state.events.length;result.scrollTop=result.scrollHeight;
  };
}

function streamSuggestions(list,state) {
  if(!list || (list.paths===state.paths && list.childElementCount===state.paths.size)) return;
  list.paths=state.paths;
  list.replaceChildren(...[...state.paths].sort().map(path=>new Option(path,path)));
}

function releaseStreamResult(result) {
  const state=result?.streamState;
  if(!state) return;
  state.events.length=0;state.paths.clear();state.selected=-1;
  const section=$('output').querySelector('.streamResult');
  if(section?.state===state) section.remove();
  const suggestions=$('configuredStreamPaths');
  if(suggestions?.paths===state.paths) { suggestions.replaceChildren(); suggestions.paths=null; }
}

function renderStream(state) {
  const out=$('output');
  let section=out.querySelector('.streamResult');
  if(!section || section.state!==state || section.dataset.view!==state.view) {
    tabs($('resulttabs'),['Events','Aggregate'],state.view,view=>{state.view=view;renderStream(state);});
    section=make('section');section.state=state;section.className='streamResult';section.dataset.view=state.view;
    const header=make('header'),status=make('strong'),summary=make('span');
    header.className='streamStatus';header.append(status,summary);section.append(header);
    out.replaceChildren(section);
    if(state.view==='Events') streamEventPane(section,state);
    else streamAggregatePane(section,state);
  }
  const status=section.querySelector('.streamStatus strong'),summary=section.querySelector('.streamStatus span');
  status.textContent=streamStates[state.terminal] || (state.events.length ? 'Streaming' : 'Waiting');status.className=state.terminal || 'NEXT';
  summary.textContent=state.failure || (state.view==='Events' ? state.events.length+' event(s) received' :
    state.confirmed ? 'Extract mode: data joined by '+state.path : 'Extract mode: enter a data path and confirm');
  streamSuggestions($('configuredStreamPaths'),state);section.refresh();
}
