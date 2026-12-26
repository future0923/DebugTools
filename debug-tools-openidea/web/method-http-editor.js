'use strict';

const httpWorkbench = (() => {
  const bodyModes = ['none','form-data','x-www-form-urlencoded','json','text','xml','binary'];
  const types = {json:'application/json',text:'text/plain; charset=UTF-8',xml:'application/xml',binary:'application/octet-stream',
    'x-www-form-urlencoded':'application/x-www-form-urlencoded; charset=UTF-8'};
  const encoder = new TextEncoder();
  const maxBody = 4 * 1024 * 1024;
  const modes = ['Params','Header','Body'];
  let state, running, source, selected, reply, outputTab, pretty, bodyFormat, bound = false;

  function feedback(message='') {
    $('httpFeedback').textContent = message;
    $('httpFeedback').hidden = !message;
  }
  const row = (name='',value='') => ({name,value:String(value),on:true});
  function parts(value, raw){
    if(!Array.isArray(value))return [value && typeof value==='object' ? raw : value];
    // Split only on outer commas and retain each original number token.
    const tokens=raw?.match(/"(?:\\.|[^"\\])*"|[^\s{}\[\],:]+|[{}\[\],:]/g);
    if(!tokens)return value;
    const elements=[];
    let depth=0,first=1;
    for(let i=1;i<tokens.length;i++){
      const t=tokens[i];
      if(!depth && (t===',' || t===']')){
        if(i>first){
          const item=value[elements.length];
          elements.push(item==null || typeof item==='string' ? item : tokens.slice(first,i).join(''));
        }
        first=i+1;
      }else if(t==='{' || t==='[')depth++;
      else if(t==='}' || t===']')depth--;
    }
    return elements;
  }
  function seed(src,d,member) {
    const map = src.http, input = JSON.parse(d.paramText);
    const next = {path:[],query:[],headers:[],form:[],encoded:[],mode:'none',text:{},binary:null,
      boundary:'DebugTools'+crypto.getRandomValues(new Uint32Array(3)).join('')};
    const headers = new Map();
    function header(name,value) { headers.set(name.toLowerCase(),row(name,value)); }
    for (const binding of map.bindings) {
      const param = Object.hasOwn(input,binding.param) ? input[binding.param] : null;
      let value = param?.content ?? binding.defaultValue;
      const raw = param ? member(member(d.paramText,binding.param),'content') : undefined;
      if (typeof value === 'number') value = raw;
      if (binding.kind === 'path') next.path.push(row(binding.name,value ?? ''));
      if (binding.kind === 'query') {
        const values = parts(value,raw);
        for (const item of values.length ? values : ['']) {
          const query = row(binding.name,item ?? '');
          query.on = item != null; next.query.push(query);
        }
      }
      if (binding.kind === 'header' && value != null) header(binding.name,parts(value,raw).join(','));
      if (binding.kind === 'formData' || binding.kind === 'urlencoded') {
        const list=binding.kind==='formData' ? next.form : next.encoded;
        next.mode=binding.kind==='formData' ? 'form-data' : 'x-www-form-urlencoded';
        for(const v of parts(value,raw)){
          const entry=row(binding.name,v??'');entry.on=v!=null || !!binding.required;
          entry.fileMode=!!binding.file;
          // A path in the Java draft is not permission to read that file.
          list.push(entry);
        }
      }
      if (binding.kind === 'body') {
        const ct = map.contentType?.toLowerCase() || 'application/json';
        next.mode = ct.includes('json') ? 'json' : ct.includes('xml') ? 'xml' : 'text';
        next.text[next.mode] = next.mode === 'json' ? (raw ?? '') : String(value??'');
        next.mappedType=map.contentType;next.mappedMode=next.mode;
      }
    }
    for (const [key,value,on] of d.headers) if (on && key.trim()) header(key,value);
    next.headers = [...headers.values()];
    return next;
  }

  function labelButton(label, action) {
    const el = make('button',label); el.type='button'; el.onclick=action; return el;
  }
  function tabBar(id,names,current,change) {
    const bar=$(id); bar.replaceChildren();
    names.forEach(name=>{
      const button=labelButton(name,()=>change(name));
      button.setAttribute('aria-pressed',String(name===current)); bar.append(button);
    });
  }
  function bytesToBase64(bytes) {
    const chunks=[];
    for(let i=0;i<bytes.length;i+=16384) chunks.push(String.fromCharCode(...bytes.subarray(i,i+16384)));
    return btoa(chunks.join(''));
  }
  async function chooseFile(assign) {
    const stamp=state;
    try {
      const file=await openidea.openFile({});
      if(!file || stamp!==state)return;
      const bytes=typeof file.data==='string'?encoder.encode(file.data):new Uint8Array(file.data);
      if(bytes.length>maxBody)throw Error('所选文件超过 HTTP 请求体限额。');
      assign({name:file.name.split(/[\\/]/).at(-1),bytes});
      renderInput(); feedback();
    } catch(e){if(stamp===state)feedback(errorText(e));}
  }
  function rowsPanel(key,title,allowAdd=true) {
    const group=make('section'), heading=make('div');heading.className='http-subhead';
    heading.append(make('b',title));group.append(heading);
    const items=state[key];
    if(allowAdd)heading.append(labelButton('＋',()=>{items.push(row());renderInput();}));
    items.forEach((item,i)=>{
      const line=make('div');line.className='http-row';
      const enabled=make('input');enabled.type='checkbox';enabled.checked=item.on;enabled.setAttribute('aria-label','启用 '+(item.name||title));
      enabled.onchange=()=>{item.on=enabled.checked;preview();};line.append(enabled);
      const name=make('input'); name.value=item.name;name.placeholder='Name';name.dataset.key=title;name.readOnly=!allowAdd;
      name.setAttribute('aria-label',title+' Name'); name.oninput=()=>{item.name=name.value;preview();};line.append(name);
      if(key==='form'){
        const type=make('select');type.add(new Option('Text','text'));type.add(new Option('File','file'));type.value=item.fileMode?'file':'text';
        type.onchange=()=>{item.fileMode=type.value==='file';renderInput();};line.append(type);
      }
      if(key==='form' && item.fileMode){
        const file=labelButton(item.file?.name || '选择文件…',()=>chooseFile(v=>{item.file=v;}));file.className='http-file';line.append(file);
      } else {
        const value=make('input');value.value=item.value;value.placeholder='Value';value.dataset.value=title;
        value.setAttribute('aria-label',title+' Value');value.oninput=()=>{item.value=value.value;preview();};line.append(value);
      }
      if(allowAdd)line.append(labelButton('−',()=>{items.splice(i,1);renderInput();preview();}));
      group.append(line);
    });
    return group;
  }
  function renderInput(){
    tabBar('httpInputTabs',modes,selected,t=>{selected=t;renderInput();});
    const pane=$('httpInputPane');pane.replaceChildren();
    if(selected==='Params'){pane.append(rowsPanel('query','Query Params'),rowsPanel('path','Path Variables',false));return;}
    if(selected==='Header'){pane.append(rowsPanel('headers','Header'));return;}
    const mode=make('select');mode.setAttribute('aria-label','请求体格式');
    bodyModes.forEach(value=>mode.add(new Option(value,value)));mode.value=state.mode;
    mode.onchange=()=>{state.mode=mode.value;renderInput();preview();};
    const bar=make('div');bar.className='http-bodybar';bar.append(mode);pane.append(bar);
    if(state.mode==='form-data')pane.append(rowsPanel('form','Form Data'));
    else if(state.mode==='x-www-form-urlencoded')pane.append(rowsPanel('encoded','Form URL Encoded'));
    else if(state.mode==='binary')pane.append(labelButton(state.binary?.name || '选择二进制文件…',()=>chooseFile(v=>{state.binary=v;})));
    else if(state.mode!=='none'){
      const input=make('textarea');input.spellcheck=false;input.className='http-textbody';input.setAttribute('aria-label','HTTP 请求体');
      input.value=state.text[state.mode] || '';input.oninput=()=>{state.text[state.mode]=input.value;};pane.append(input);
    }
  }

  function defaultTarget(src){
    return {scheme:'http',host:'localhost',port:String(src.http.port??8080),contextPath:src.http.contextPath||''};
  }
  function targetFields(){
    return {scheme:$('httpScheme').value,host:$('httpHost').value.trim(),port:$('httpPortField').value.trim(),
      contextPath:$('httpContextPath').value.trim()};
  }
  function url(model,src,fields,strict=true){
    const {scheme,host,port,contextPath}=fields, ctx=contextPath.replace(/^\/+|\/+$/g,'');
    if(!host || /[\s@/?#\\]/.test(host) || (port && (!/^\d+$/.test(port) || +port<1 || +port>65535)) ||
       /[?#\\]/.test(ctx)) throw Error('请检查协议、主机、端口和上下文路径。');
    let path=src.http.path;
    for(const item of model.path){
      path=path.replace(/\{([\w.-]+)(?::(?:[^{}]|\{\d+(?:,\d*)?\})+)?\}/g,(token,key)=>{
        if(key!==item.name)return token;
        if(!item.on || !item.value || ['.','..'].includes(item.value)){if(strict)throw Error('请填写路径参数 '+key);return token;}
        return encodeURIComponent(item.value);
      });
    }
    if(strict && /[{}]/.test(path))throw Error('路径变量尚未填写完整。');
    const target=new URL(scheme+'://'+host+(port?':'+port:'')+'/'+(ctx?ctx+'/':'')+path.replace(/^\/+/, ''));
    for(const item of model.query)if(item.on && item.name.trim())target.searchParams.append(item.name,item.value);
    return target.toString();
  }
  function multipart(model){
    const chunks=[];let length=0;
    const add=value=>{
      const bytes=typeof value==='string'?encoder.encode(value):value;
      length+=bytes.length;if(length>maxBody)throw Error('表单超过 HTTP 请求体限额。');chunks.push(bytes);
    };
    const quote=s=>s.replace(/[\r\n"\\]/g,c=>'%'+c.charCodeAt(0).toString(16));
    for(const item of model.form.filter(x=>x.on&&x.name.trim())){
      let line='--'+model.boundary+'\r\nContent-Disposition: form-data; name="'+quote(item.name)+'"';
      if(item.fileMode){
        if(!item.file)throw Error('请选择 '+item.name+' 的文件。');
        add(line+'; filename="'+quote(item.file.name)+'"\r\nContent-Type: application/octet-stream\r\n\r\n');add(item.file.bytes);
      } else {add(line+'\r\n\r\n');add(item.value);}
      add('\r\n');
    }
    add('--'+model.boundary+'--\r\n');
    const data=new Uint8Array(length);let at=0;
    for(const chunk of chunks){data.set(chunk,at);at+=chunk.length;}return data;
  }
  function build(model,src,fields){
    const target={method:src.http.verb,url:url(model,src,fields),headers:[]}, headerMap=new Map();
    const mode=model.mode;
    if(mode==='binary' || mode==='form-data'){
      if(mode==='binary' && !model.binary)throw Error('请选择二进制文件。');
      target.bodyBase64=bytesToBase64(mode==='binary'?model.binary.bytes:multipart(model));
    } else if(mode==='x-www-form-urlencoded'){
      const pairs=model.encoded.filter(x=>x.on&&x.name.trim()).map(x=>[x.name,x.value]);
      target.body=new URLSearchParams(pairs).toString();
    } else if(mode!=='none') target.body=model.text[mode] ?? '';
    if(target.body!==undefined && encoder.encode(target.body).length>maxBody)throw Error('HTTP 请求体超过大小限额。');
    if(mode!=='none'){
      const ct=mode==='form-data'?'multipart/form-data; boundary='+model.boundary:mode===model.mappedMode&&model.mappedType?model.mappedType:types[mode];
      headerMap.set('content-type',['Content-Type',ct]);
    }
    for(const item of model.headers){
      if(!item.on || !item.name.trim())continue;
      const k=item.name.trim();
      if(!/^[!#$%&'*+.^_`|~\w-]+$/.test(k)||/[\r\n\0]/.test(item.value))throw Error('无效的请求头 '+k);
      if(mode==='form-data' && k.toLowerCase()==='content-type')continue;
      headerMap.set(k.toLowerCase(),[k,item.value]);
    }
    target.headers=[...headerMap.values()];return target;
  }
  function request(){ return build(state,source,targetFields()); }
  function methodCurl(src,d,member){ return curl(build(seed(src,d,member),src,defaultTarget(src))); }
  function preview(){
    if(!state)return;
    try{$('httpResolvedUrl').value=url(state,source,targetFields(),false);}catch{$('httpResolvedUrl').value='';}
  }
  const lineHeader=([k,v])=>k+': '+v;
  function documentText(req){
    if(req.bodyBase64!==undefined)throw Error('二进制请求可复制为 cURL。');
    return [req.method+' '+req.url,...req.headers.map(lineHeader),'',req.body??''].join('\n');
  }
  function curl(req){
    const sh=s=>"'"+s.replaceAll("'", "'\\''")+"'";
    const args=['curl','-X',req.method,...req.headers.flatMap(h=>['-H',sh(lineHeader(h))])];
    if(req.body!==undefined)args.push('--data-raw',sh(req.body));
    if(req.bodyBase64!==undefined)args.push('--data-binary','@-');
    args.push(sh(req.url));
    return (req.bodyBase64===undefined?'':"printf '%s' "+sh(req.bodyBase64)+' | base64 -d | ')+args.join(' ');
  }
  function table(pairs){
    const t=make('table');for(const [name,value] of pairs){const tr=make('tr');tr.append(make('td',name),make('td',value));t.append(tr);}return t;
  }
  function initialFormat(data){
    const ct=data.headers.find(([name])=>name.toLowerCase()==='content-type')?.[1]?.toLowerCase() || '';
    if(ct.includes('html'))return 'HTML';
    if(ct.includes('xml'))return 'XML';
    if(ct.includes('json') || /^\s*[\[{]/.test(data.body))return 'JSON';
    return 'Text';
  }
  function htmlPreview(raw){
    // Keep the formatting of the response while copying only static presentation nodes.
    const template=document.createElement('template');
    template.innerHTML=raw;
    const allowed=new Set('p div span main section article aside header footer h1 h2 h3 h4 h5 h6 em i strong b small code pre blockquote ul ol li table thead tbody tr th td dl dt dd br hr a'.split(' '));
    const excluded=new Set('script style template iframe svg math link meta object embed base noscript'.split(' '));
    const preview=make('article');preview.className='http-html-preview';
    let count=0;
    function copy(nodes,into){
      for(const node of nodes){
        if(++count>12000)break;
        if(node.nodeType===Node.TEXT_NODE){into.append(document.createTextNode(node.data));continue;}
        if(node.nodeType!==Node.ELEMENT_NODE || excluded.has(node.localName))continue;
        if(!allowed.has(node.localName)){copy(node.childNodes,into);continue;}
        const el=document.createElement(node.localName);copy(node.childNodes,el);into.append(el);
      }
    }
    copy(template.content.childNodes,preview);return preview;
  }
  function responseView(){
    if(!reply)return;
    $('httpAnswer').hidden=false;
    const {data,req,at}=reply;
    $('httpSummary').textContent='Status: '+data.status+'   Duration: '+data.elapsedMs+' ms   Time: '+at.toLocaleTimeString()+
      (data.sizeBytes!=null?'   Size: '+data.sizeBytes+' B':'')+(data.truncated?'   响应内容已截断':'');
    const tabs=['Body','Header','Actual Request'];tabBar('httpOutputTabs',tabs,outputTab,t=>{outputTab=t;responseView();});
    const pane=$('httpOutput');pane.replaceChildren();
    if(outputTab==='Header'){pane.append(table(data.headers));return;}
    if(outputTab==='Actual Request'){
      pane.append(make('pre',req.method+' '+req.url),table(data.requestHeaders??req.headers),make('pre',
        req.body??(req.bodyBase64===undefined?'':'二进制请求体 · '+Math.floor(req.bodyBase64.replace(/=+$/,'').length*3/4)+' B')));return;
    }
    const bar=make('div');bar.className='http-bodybar';
    for (const label of ['Pretty','Raw']){
      const b=labelButton(label,()=>{pretty=label==='Pretty';responseView();});b.setAttribute('aria-pressed',String(pretty===(label==='Pretty')));bar.append(b);
    }
    if(pretty){
      const format=make('select');format.setAttribute('aria-label','响应格式');
      for(const name of ['JSON','Text','XML','HTML'])format.add(new Option(name,name));
      format.value=bodyFormat;format.onchange=()=>{bodyFormat=format.value;responseView();};bar.append(format);
    }
    pane.append(bar);
    let text=data.body||'';
    if(pretty && bodyFormat==='HTML'){pane.append(htmlPreview(text));return;}
    if(pretty && bodyFormat==='JSON'){try{text=formatJson(text);}catch{/* Preserve invalid JSON as raw text. */}}
    pane.append(make('pre',text||'(empty)'));
  }
  function controls(){ $('httpSend').hidden=!!running;$('httpCancel').hidden=!running; }
  async function cancel(){
    const prior=running;running=null;controls();
    if(prior)prior.cancelled=true;
    if(prior?.job!=null){try{await call('cancelHttp',{id:prior.id,job:prior.job});}catch(e){if(state===prior.state)feedback(errorText(e));}}
  }
  async function send(){
    if(running || !state)return;
    const token={state,id:context.id};let req;
    try{
      req=request();feedback();reply=null;$('httpAnswer').hidden=true;running=token;controls();
      discardDisplayedResult(token.id);
      const started=await call('startHttp',{id:token.id,request:req});token.job=started.job;
      if(running!==token){await call('cancelHttp',{id:token.id,job:token.job});return;}
      while(running===token){
        const result=await call('readHttp',{id:token.id,job:token.job});
        if(running!==token)return;
        if(result.done){
          reply={req,data:result.response,at:new Date()};outputTab='Body';bodyFormat=initialFormat(result.response);pretty=true;responseView();return;
        }
        await new Promise(resolve=>setTimeout(resolve,120));
      }
    }catch(e){if(!token.cancelled && state===token.state && (!running || running===token))feedback(errorText(e));}
    finally{if(running===token){running=null;controls();}}
  }
  function reset(){
    cancel();state=null;reply=null;
    $('workspace').classList.remove('http-mode');$('httpWorkbench').hidden=true;$('httpAnswer').hidden=true;
  }
  function bind(){
    if(bound)return;bound=true;
    $('httpBack').onclick=()=>{reset();paramEditor.refresh();};
    $('httpSend').onclick=send;$('httpCancel').onclick=()=>{cancel();feedback('已取消请求。');};
    $('httpCopy').onclick=async()=>{try{await call('copyRequest',{text:curl(request())});feedback();}catch(e){feedback(errorText(e));}};
    $('httpSave').onclick=async()=>{try{await openidea.saveFile({name:source.method+'.http',data:documentText(request())});feedback();}catch(e){feedback(errorText(e));}};
    for(const id of ['httpScheme','httpHost','httpPortField','httpContextPath'])$(id).oninput=preview;
    $('rail').addEventListener('click',e=>{
      const page=e.target.closest('button[data-page]');
      if(state && page && page.dataset.page!=='methodPage')reset();
    });
    window.addEventListener('pagehide',()=>{if(running)cancel();});
    document.addEventListener('keydown',e=>{
      if(state && !$('methodPage').hidden && !$('workspace').hidden && (e.metaKey||e.ctrlKey) && e.key==='Enter'){
        e.preventDefault();e.stopImmediatePropagation();send();
      }
    },true);
  }
  function enter(src,d,member){
    bind();
    const next=seed(src,d,member),base=defaultTarget(src);
    source=src;state=next;selected='Params';reply=null;
    $('httpHost').value=base.host;$('httpPortField').value=base.port;
    $('httpScheme').value=base.scheme;$('httpContextPath').value=base.contextPath;
    $('httpVerb').textContent=src.http.verb;$('httpWorkbench').hidden=false;
    $('workspace').classList.add('http-mode');$('httpAnswer').hidden=true;feedback();controls();renderInput();preview();
  }
  return {enter,reset,methodCurl};
})();
