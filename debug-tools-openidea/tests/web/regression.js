// Run against actual WebView assets in Chrome. Host replies are asynchronous and deterministic.
(async () => {
  const passed = [], issues = [];
  const params = new URLSearchParams(location.search);
  const el = selector => {
    const result = document.querySelector(selector);
    if (!result) throw new Error('Missing '+selector);
    return result;
  };
  const check = (condition,message) => { if (!condition) throw new Error(message); };
  const wait = async (predicate,label) => {
    for (let i=0;i<250;i++) {
      if (predicate()) return;
      await new Promise(resolve=>setTimeout(resolve,10));
    }
    throw new Error('Timed out waiting for '+label+'; '+el('#notice').textContent+' '+el('#footstate').textContent);
  };
  const click = selector => {
    const target=el(selector);
    check(target.getClientRects().length && !target.disabled,'Unavailable control '+selector);
    target.click();
  };
  const fill = (selector,text) => {
    const target=el(selector);target.value=text;
    target.dispatchEvent(new Event('input',{bubbles:true}));
  };
  const enabled = selector => !el(selector).disabled;
  const text = selector => el(selector).textContent;
  const requests = op => fixture.requests.filter(r=>r.op===op);
  const last = op => requests(op).at(-1);
  const icon = (selector,pseudo) => getComputedStyle(el(selector),pseudo).backgroundImage;

  window.addEventListener('error',event=>issues.push(event.message));
  window.addEventListener('unhandledrejection',event=>issues.push(String(event.reason)));
  async function localAttachCases(button, empty) {
    const lists = requests('listLocalJvms').length;
    fixture.failList = true;
    await wait(()=>enabled(button),'available process picker after context loads');
    const connectedPid = button === '#attachlocal' ? attached.get(selectedTarget)?.data.pid : connection?.pid;
    click(button);
    await wait(()=>text('#jvmStatus').includes('test scan failed'),'JVM scan failure');
    check(el('#jvmPermissions').hidden,'permission link shown for unrelated scan failure');
    click('#refreshJvm');
    await wait(()=>document.querySelectorAll('.jvmProcess').length===3,'available Java processes');
    const list=el('#jvmProcesses'), dialog=el('#jvmPicker');
    const key=(target,key,extra={})=>target.dispatchEvent(new KeyboardEvent('keydown',{key,bubbles:true,cancelable:true,...extra}));
    const active=()=>el('.jvmProcess[aria-selected=true]');
    check(el('#jvmTitle').textContent==='JVM Process' && text('#jvmSummary')==='3 JVM process(es) available','original JVM heading and count');
    check(active().firstChild.textContent===(connectedPid===42?'42':'41') &&
      active().lastChild.textContent===(connectedPid===42?'OrderApp':'OtherApp') && enabled('#confirmJvm'),'initial connected or attachable JVM selection');
    check(text('#jvmDetail')===(connectedPid===42?'demo.OrderApp --profile=dev':'demo.OtherApp') &&
      !requests('attachLocalJvm').length,'legacy full name or premature attachment');
    check(el('#jvmFilter').hidden && getComputedStyle(dialog,'::backdrop').backgroundColor==='rgba(0, 0, 0, 0)','popup shown with permanent search or shaded backdrop');
    const rect=dialog.getBoundingClientRect(), anchor=el(button).getBoundingClientRect();
    check(rect.width===Math.min(560,innerWidth-8) && rect.height===430 && rect.left>=4 && rect.right<=innerWidth-4,'popup dimensions');
    check(Math.abs(rect.top-Math.max(4,Math.min(anchor.bottom,innerHeight-rect.height-4)))<=1,'popup anchor');
    check(active().getBoundingClientRect().height===58 && Number(getComputedStyle(active()).fontWeight)>=600,'process row styling');
    check([...document.querySelectorAll('.jvmActions button')].map(b=>b.textContent).join('/')==='Cancel/Refresh/Attach','original button order');
    key(list,'End');check(active().firstChild.textContent==='43' && !enabled('#confirmJvm') && text('#jvmDetail')==='demo.AgentHelper','unattachable process details');
    key(list,'Enter');active().dispatchEvent(new MouseEvent('dblclick',{bubbles:true}));
    key(list,'Enter',{ctrlKey:true});
    check(!requests('invoke').length,'method shortcut ran through the process picker');
    check(!requests('attachLocalJvm').length,'unattachable process requested');
    key(list,'ArrowUp');check(text('#jvmDetail')==='demo.OrderApp --profile=dev','keyboard selection and full command');
    key(list,'O');check(!el('#jvmFilter').hidden && el('#jvmFilter').value==='O','speed search');
    fill('#jvmFilter','not-in-results');
    check(!document.querySelector('.jvmProcess') && !enabled('#confirmJvm'),'unmatched process search');
    fill('#jvmFilter','42');check(active().lastChild.textContent==='OrderApp','PID search');
    key(el('#jvmFilter'),'Escape');check(el('#jvmFilter').hidden && dialog.open,'clearing speed search');
    click('#cancelJvm');
    await wait(()=>!dialog.open,'cancelled process picker');
    check(!requests('attachLocalJvm').length,'cancelling attached a process');
    el(button).dispatchEvent(new MouseEvent('click',{detail:1,clientX:80,clientY:100,bubbles:true}));
    check(dialog.open && Math.abs(dialog.getBoundingClientRect().left-Math.max(4,Math.min(90,innerWidth-rect.width-4)))<=1 && dialog.getBoundingClientRect().top===90,'pointer anchored popup');
    dialog.dispatchEvent(new PointerEvent('pointerdown',{clientX:0,clientY:0,bubbles:true}));
    check(!dialog.open,'outside click dismissal');
    click(button);
    // Model the previous dialog's queued close event arriving while the new scan is in flight.
    dialog.dispatchEvent(new Event('close'));
    await wait(()=>document.querySelectorAll('.jvmProcess').length===3 && enabled('#refreshJvm'),'picker reopened');
    key(list,'f',{ctrlKey:true});fill('#jvmFilter','profile=dev');
    check(active().firstChild.textContent==='42','search by full command argument');
    fixture.failAttach = true;
    active().dispatchEvent(new MouseEvent('dblclick',{bubbles:true}));
    await wait(()=>text('#jvmStatus').includes('java.agent') && enabled('#confirmJvm'),'retryable double-click attach failure');
    click('#jvmPermissions'); await wait(()=>last('openPermissions'),'permission settings');
    key(el('#jvmFilter'),'Enter');
    await wait(()=>!el('#jvmPicker').open && el('#http').value==='23333','successful attach');
    check(requests('listLocalJvms').length===lists+4,'scan / refresh / reopen count');
    check(requests('attachLocalJvm').length===2 && last('attachLocalJvm').pid===42 && last('attachLocalJvm').startTime===123,'attach identity');
    check(!Object.hasOwn(last('attachLocalJvm'),'httpPort') && !Object.hasOwn(last('attachLocalJvm'),'tcpPort'),'previous target ports leaked to attachment');
    check(el('#tcp').value==='14444','assigned TCP port');
    if (empty) check(text('#targetlist').includes('OrderApp') && !el('#connectionPage').hidden,'newly attached application absent');
    else await wait(()=>enabled('#run') && last('connect').httpPort===23333,'method can run on attached JVM');
    if (button !== '#attachdeploy') {
      click(button);
      await wait(()=>document.querySelectorAll('.jvmProcess').length===3 && enabled('#confirmJvm'),'reopen attached JVM picker');
      check(active().firstChild.textContent==='42','picker should select the currently connected JVM');
      click('#cancelJvm');
    }
    passed.push('local JVM picker, cancel, refresh, retry and attach');
  }
  async function sqlCases() {
    const liveKey = '23333/14444';
    click('#rail [data-page="sqlPage"]');
    const source = el('#sqlSource');
    source.value=liveKey;source.dispatchEvent(new Event('change'));
    await wait(()=>el('#sqlRows').rows.length===2,'recent SQL');
    check(last('recentSql').instance==='jvm-42' && last('recentSql').httpPort===23333,'SQL selected JVM identity');
    check(text('#sqlRows tr:first-child').includes('12 ms') && text('#sqlRows tr:first-child').includes('new;query'),'recent SQL order and duration');
    fill('#sqlFilter','REQUEST-73');
    check(el('#sqlRows').rows.length===1,'SQL invocation filter');
    click('#sqlRows tr');click('#sqlCopy');
    await wait(()=>last('copySql')?.text==="select 'new;query'",'SQL clipboard');
    fill('#sqlFilter','not-present');
    check(!el('#sqlRows').rows.length && !enabled('#sqlCopy') && el('#sqlDetail').hidden,'filtered stale SQL');
    fill('#sqlFilter','');fixture.failSql=true;click('#sqlRefresh');
    await wait(()=>text('#sqlStatus').includes('SQL endpoint unavailable'),'SQL error');
    click('#sqlRefresh');await wait(()=>el('#sqlRows').rows.length===2,'SQL retry');
    const sample="-- 2026-12-02 10:12:13 | pg | 3ms\r\nselect 1;\r\n\r\n"+
      "-- 2026-12-02 10:12:14 | pg | 5ms\r\nselect '甲;乙'\r\nfrom demo;\r\n";
    fixture.sqlFile={name:'2026-12-02.sql',data:new TextEncoder().encode(sample)};
    click('#sqlOpen');await wait(()=>source.selectedOptions[0].text==='2026-12-02.sql','open daily SQL file');
    check(fixture.openSqlOptions.filters[0].extensions[0]==='sql' && el('#sqlRows').rows.length===2,'SQL file selection and record boundaries');
    check(!enabled('#sqlRefresh') && !enabled('#sqlCopy'),'file actions without a selection');
    click('#sqlRows tr');check(text('#sqlDetail')==="select '甲;乙'\nfrom demo;",'multiline SQL fidelity');
    click('#sqlCopy');await wait(()=>last('copySql').text==="select '甲;乙'\nfrom demo;",'copy full saved SQL');
    click('#sqlOpen');await Promise.resolve();check(source.selectedOptions[0].text==='2026-12-02.sql','cancelled SQL file');
    check(document.body.scrollWidth===innerWidth,'SQL page horizontal overflow');
    source.value=liveKey;source.dispatchEvent(new Event('change'));
    await wait(()=>el('#sqlRows').rows.length===2 && text('#sqlRows').includes('new;query'),'return to attached JVM');
    passed.push('live and saved SQL, filter, copy, retry');
  }
  async function methodCases() {
    const theme=params.get('theme');
    check(icon('#locatemethod','::before').includes('locate'+(theme==='dark'?'_dark':'')+'.svg'),'wrong Locate icon');
    check(icon('.runtriangle').includes('run'+(theme==='dark'?'_dark':'')+'.svg'),'wrong Execute icon');
    const image = new Image(); image.src=new URL('method-icons/locate.svg',location.href); await image.decode();
    check(image.naturalWidth>0,'missing original SVG');
    const attach=el('#attachmethod');
    check(!attach.textContent.trim() && attach.getAttribute('aria-label')==='本地附着' && attach.title.includes('本地附着') && attach.getBoundingClientRect().width===24,'icon-only local attachment action');
    click('#compileAndReload');
    await wait(()=>last('compileAndReload'),'native compile and reload action');
    const tab=el('#requesttabs button.active'), tabStyle=getComputedStyle(tab);
    check(parseInt(tabStyle.borderRadius)>=4 && tabStyle.backgroundColor!=='rgba(0, 0, 0, 0)' && tabStyle.boxShadow==='none','selected request tab chip');
    check(el('#transfermethod').getBoundingClientRect().right<=innerWidth,'method toolbar extends past viewport');
    check(el('#run').getBoundingClientRect().width===36,'run control width');
    check(document.body.scrollWidth===innerWidth,'horizontal overflow');
    check(getComputedStyle(el('#httpExport'),'::before').display==='none','duplicate icon slot for HTTP action');
    check(Math.abs(el('#httpExport').getBoundingClientRect().right-el('#methodtools').getBoundingClientRect().right)<=7,'HTTP action at right edge');
    const paramButton=el('#example').getBoundingClientRect();
    check(Math.abs(paramButton.width-Math.min(50,el('#paramtools').clientWidth/7))<1 && paramButton.height===30,'parameter toolbar button dimensions');
    check(getComputedStyle(el('#togglehints'),'::after').width==='22px','comment action underline');
    check(text('#requesttabs .tabmark[data-tab="Param"]')==='●','initial parameter mark');
    passed.push('original toolbar SVG and layout','Compile and Reload Modified Files action');
    if (params.get('mode')==='invoke-dialog') {
      check(el('#application').selectedOptions[0].text==='No project connection' && el('#application').title.includes('本地附着'),'disconnected application');
      check(el('#loader').selectedOptions[0].text==='Select application first' && el('#loader').disabled && el('#run').disabled,'unavailable class loader and invocation');
      check(el('#notice').hidden && el('#ports').hidden && el('#lamp').getClientRects().length===0,'unexpected disconnected-state controls');
      const application=el('#application'); application.value='ports'; application.dispatchEvent(new Event('change'));
      check(!el('#ports').hidden,'explicit manual port entry');
      application.value='ports'; application.dispatchEvent(new Event('change'));
      check(el('#ports').hidden,'close manual port entry');
    }
    await localAttachCases('#attachmethod',false);
    check(el('#signatureText').value==='Greeting#hello(String, Order): String' && !el('#signatureText').hidden,'read-only short signature');
    check(el('#signatureText').title==='demo.Greeting#hello(String, Order): String' && el('#signature').hidden,'full signature tooltip');
    const signature=el('#signatureText');
    signature.style.maxWidth='90px';
    // The single-line read-only field initially shows the return type, like the IDE field at its end caret.
    updateSignatureField();
    check(signature.scrollWidth>signature.clientWidth && signature.scrollLeft>0,'long signature must reveal its suffix');
    signature.style.removeProperty('max-width');updateSignatureField();
    check(el('#loader').selectedOptions[0].text==='AppLoader@loader' && el('#loader').title==='jdk.internal.loader.ClassLoaders$AppLoader@loader','loader presentation');
    check(el('#lamp').getBoundingClientRect().right<=el('#application').getBoundingClientRect().left,'application text overlaps connection lamp');
    check(el('#workspace footer').getBoundingClientRect().height===0 && !el('#footpath').getClientRects().length,'redundant status/path footer');
    if (params.get('mode')==='workbench') {
      const chip=el('#documents .active'), chipStyle=getComputedStyle(chip);
      check(text('#documents .active button')==='Greeting#hello' && parseInt(chipStyle.borderRadius)>=4 && chipStyle.boxShadow==='none','short document tab chip');
      check(getComputedStyle(el('#methodPage')).paddingRight==='12px','workbench right inset');
    }

    click('#currentexample');
    check(JSON.parse(el('#params').value).order.content.lines[0].sku==='','current entity sample');
    click('#allexample');
    check(JSON.parse(el('#params').value).order.content.id===0,'inherited sample fields');
    const cm = paramEditor.cm;
    const inlays = () => cm.getAllMarks().filter(mark=>mark.widgetNode?.querySelector('.paramHint'));
    check(inlays().some(m=>m.widgetNode.textContent.includes('Item code')),'nested field Javadoc');
    const rootHint = inlays().find(m=>m.widgetNode.textContent.includes('[String] Customer name'));
    check(rootHint && cm.getLine(rootHint.find().line).trim()==='},','parameter hint on the closing line');
    check(!cm.getValue().includes('Customer name'),'inlay must stay out of the request');
    cm.foldCode(CodeMirror.Pos(0,0),null,'fold');
    check(cm.getAllMarks().some(m=>m.__isFold),'fold nested parameter JSON');
    cm.foldCode(CodeMirror.Pos(0,0),null,'unfold');
    click('#togglehints');
    check(inlays().length===0,'hidden annotations');
    click('#togglehints'); click('#example');
    check(Object.keys(JSON.parse(el('#params').value).order.content).length===0,'simple entity sample');
    passed.push('three samples and parameter hints');

    click('#importparams');
    fill('#convertText','{"name":"Order 42","order":{"id":9223372036854775807}}');
    click('#applyConvert'); click('#format'); click('#exportparams');
    check(el('#convertText').value.includes('9223372036854775807'),'large integer lost on export');
    click('#paramconvert input[value="Query"]');
    check(el('#convertText').value==='name=Order+42','query encoding');
    click('#paramconvert input[value="Path"]');
    check(el('#convertText').value==='/Order%2042','path encoding'); click('#closeConvert');
    passed.push('JSON, Query and Path conversion');

    click('#requesttabs button:nth-child(2)'); click('#addheader');
    fill('#headers div:last-child input[placeholder="Header 名称"]','X-Request');
    fill('#headers div:last-child input[placeholder="值"]','web-test'); click('#webcontext');
    const headersBadge='#requesttabs .tabmark[data-tab="Header"]';
    check(text(headersBadge)==='(1)','effective header count');
    click('#headers div:last-child input[type=checkbox]');check(!text(headersBadge),'disabled header counted');
    click('#headers div:last-child input[type=checkbox]');
    el('#headerSettings').open=true;
    el('#headerScope').value='global';el('#headerScope').dispatchEvent(new Event('change'));
    fill('#sharedHeaderName','X-Shared');fill('#sharedHeaderValue','all');click('#writeHeader');
    await wait(()=>text('#inheritedHeaders').includes('全局')&&text('#inheritedHeaders').includes('all'),'global header');
    el('#headerScope').value='connection';el('#headerScope').dispatchEvent(new Event('change'));
    fill('#sharedHeaderValue','this connection');click('#writeHeader');
    await wait(()=>text('#inheritedHeaders').includes('this connection')&&!text('#inheritedHeaders').includes('全局'),'connection overrides global');
    click('#inheritedHeaders button');
    fill('#headers div:last-child input[placeholder="值"]','this call');
    check(!text('#inheritedHeaders').includes('X-Shared'),'request overrides inherited header');
    click('#requesttabs button:nth-child(3)');
    el('#aroundChoice').value='Before.java';el('#aroundChoice').dispatchEvent(new Event('change'));
    await wait(()=>el('#script').value==='// initial project script','project script selection');
    fixture.scripts['Before.java']='// updated project script';click('#refreshAround');
    await wait(()=>el('#script').value==='// updated project script','project script reload');
    click('#defaultAround');await wait(()=>last('setDefaultAround')?.name==='Before.java','connection default script');
    passed.push('header scopes and project scripts');
    click('#requesttabs button:first-child');
    click('#curlCopy');await wait(()=>last('copyRequest')?.text.includes('curl -X POST'),'copy cURL directly');
    const curl=last('copyRequest').text;
    check(curl.includes('/test/orders/Order%2042')&&curl.includes('X-Request: web-test')&&curl.includes('9223372036854775807'),'project defaults and exact cURL');
    const methodDraft=el('#params').value;
    click('#httpExport');
    check(!el('#httpWorkbench').hidden && !requests('startHttp').length && !requests('invoke').length,'conversion sent an HTTP or Java call');
    fill('#httpHost','invalid host');click('#httpSend');
    check(!requests('startHttp').length && !el('#httpFeedback').hidden,'invalid form dispatched an HTTP job');
    fill('#httpHost','localhost');
    click('#httpSave');await wait(()=>fixture.saved.length===1,'HTTP file');
    check(fixture.saved[0].name==='hello.http' && fixture.saved[0].data.startsWith('POST http://localhost:8181/test/orders/Order%2042'),'HTTP document');
    fill('#httpInputPane input[data-value="Path Variables"]','edited 12');
    click('#httpInputTabs button:nth-child(3)');fill('#httpInputPane textarea','{"total":9223372036854775807}');
    click('#httpCopy');await wait(()=>last('copyRequest')?.text.includes('/test/orders/edited%2012'),'HTTP-mode curl');
    click('#httpSend');
    await wait(()=>!el('#httpAnswer').hidden && text('#httpOutput').includes('9223372036854775807'),'HTTP response body');
    check(text('#httpSummary').includes('201') && text('#httpSummary').includes('16 ms') && !requests('invoke').length,'wrong HTTP summary or Java invocation');
    check(fixture.httpRequest.url.endsWith('/test/orders/edited%2012') && fixture.httpRequest.body==='{"total":9223372036854775807}','actual request edit or precision');
    click('#httpOutputTabs button:nth-child(2)');check(text('#httpOutput').includes('a=1') && text('#httpOutput').includes('b=2'),'duplicate response headers');
    click('#httpOutputTabs button:nth-child(3)');check(text('#httpOutput').includes('edited%2012') && text('#httpOutput').includes('localhost:8181') && text('#httpOutput').includes('9223372036854775807'),'actual request snapshot');
    function bodyMode(mode){
      const selector=el('#httpInputPane select[aria-label="请求体格式"]');
      selector.value=mode;selector.dispatchEvent(new Event('change'));
    }
    bodyMode('x-www-form-urlencoded');
    click('#httpInputPane .http-subhead button');fill('#httpInputPane input[data-key]','client');fill('#httpInputPane input[data-value]','a & b');
    fixture.httpResponseNext={status:422,elapsedMs:7,headers:[['Content-Type','text/html']],
      body:'<h2>Validation</h2><p>Missing customer</p><script>window.badResponse=true</script><img src="not-to-load.png">',sizeBytes:110};
    click('#httpSend');await wait(()=>!el('#httpAnswer').hidden && fixture.httpRequest.body==='client=a+%26+b','URL encoded request');
    check(text('#httpSummary').includes('422') && text('.http-html-preview h2')==='Validation' &&
      !document.querySelector('.http-html-preview :is(script,img,iframe)') && !window.badResponse,'static error response preview');
    click('#httpOutput .http-bodybar button:nth-child(2)');check(text('#httpOutput pre').includes('<script>'),'raw HTML altered');
    check(fixture.httpRequest.headers.some(([k,v])=>k.toLowerCase()==='content-type'&&v.startsWith('application/x-www-form-urlencoded')),'URL encoded Content-Type');
    bodyMode('binary');fixture.nextFile={name:'sample.bin',data:[0,255,128]};
    click('#httpInputPane > button');await wait(()=>text('#httpInputPane').includes('sample.bin'),'explicit binary file');
    click('#httpSend');await wait(()=>!el('#httpAnswer').hidden && fixture.httpRequest.bodyBase64==='AP+A','binary request');
    bodyMode('form-data');click('#httpInputPane .http-subhead button');
    fill('#httpInputPane input[data-key]','attachment');
    const type=el('#httpInputPane .http-row select');type.value='file';type.dispatchEvent(new Event('change'));
    fixture.nextFile={name:'small.bin',data:[0,255,128]};click('#httpInputPane .http-file');
    await wait(()=>text('#httpInputPane .http-file')==='small.bin','multipart picker');
    click('#httpSend');await wait(()=>!el('#httpAnswer').hidden && fixture.httpRequest.headers.some(([k,v])=>v.startsWith('multipart/form-data; boundary=')),'multipart request');
    const wire=atob(fixture.httpRequest.bodyBase64);
    check(wire.includes('name="attachment"; filename="small.bin"')&&wire.includes(String.fromCharCode(0,255,128)),'multipart lost filename or bytes');
    const startedBefore=requests('startHttp').length;
    fixture.holdHttp=true;click('#httpSend');await wait(()=>requests('startHttp').length===startedBefore+1,'starting cancellable HTTP');click('#httpCancel');
    await wait(()=>requests('cancelHttp').length===1,'cancel HTTP');
    fixture.holdHttp=false;click('#httpBack');
    check(el('#httpWorkbench').hidden && el('#params').value===methodDraft,'return to original method draft');
    passed.push('editable Controller HTTP, send/cancel, actual request, body, headers, cURL and export');

    click('#locatemethod'); click('#save'); click('#refreshmethod');
    await wait(()=>enabled('#run'),'reconnection');
    check(last('locate') && last('save').draft.webcontext,'locate and save');
    click('#run');
    await wait(()=>text('#footstate')==='调用完成' && enabled('#run'),'method completion');
    const invokedRequest=last('invoke');
    check(invokedRequest.headers['X-Request']==='web-test'&&invokedRequest.initializeWebContext,'Header payload');
    check(invokedRequest.headers['X-Shared']==='this call'&&invokedRequest.script==='// updated project script','runtime options');
    check(last('record')?.summary.includes('8 ms') && text('#output')==='Hello','real response display contract');
    check(last('save').draft.paramText === invokedRequest.paramText && last('record').draft.paramText===invokedRequest.paramText &&
      last('record').draft.selection.loader===invokedRequest.loader,'submitted request saved with its runtime selection');
    const request=el('#methodRequest').clientHeight, result=el('#response').clientHeight;
    check(Math.abs(request/(request+result)-.38)<.018,'request/response split');
    el('#splitter').dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowDown',bubbles:true}));
    check(el('#methodRequest').clientHeight>request && el('#splitter').getAttribute('aria-valuenow')==='43','adjust request/response share');
    click('#resulttabs button:nth-child(2)');
    await wait(()=>!!document.querySelector('#output .CodeMirror'),'JSON output');
    const resultEditor=el('#output .CodeMirror').CodeMirror;
    check(resultEditor.getOption('readOnly') && JSON.parse(resultEditor.getValue()).message==='Hello','read-only formatted JSON');
    const recorded=last('record').seq;
    await wait(()=>requests('recordViewed').some(row=>row.kind==='JSON'&&row.recordId===recorded),'viewed JSON snapshot');
    click('#resulttabs button:nth-child(3)');
    await wait(()=>!!document.querySelector('.resultnode .mi'),'Debug field icon');
    const menuAt=selector=>el(selector).dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:36,clientY:330}));
    const root=el('#output > details');
    check(!root.open && root.firstChild.textContent.includes('result = ') && !requests('inspect').some(r=>r.view==='CHILDREN'),'lazy, named Debug root');
    root.open=true;
    await wait(()=>!!root.querySelector('div.resultnode'),'first page of object fields');
    const field='#output div.resultnode';
    menuAt(field);click('.resultMenu button');
    await wait(()=>last('copyRequest')?.text==='message','debug copy name');
    el(field).dispatchEvent(new KeyboardEvent('keydown',{key:'c',metaKey:true,bubbles:true,cancelable:true}));
    await wait(()=>last('copyRequest')?.text==='Hello','debug copy value shortcut');
    click('#resulttabs button:last-child');
    await wait(()=>!!document.querySelector('.traceentry .mi-sql'),'SQL trace icon');
    const sqlNode='.traceentry:has(.mi-sql)', methodNode='.traceentry:has(.mi-method-time)';
    el(methodNode).parentElement.open=true;
    menuAt(sqlNode);click('.resultMenu button');
    check(el('.traceSqlDialog').open && el('.traceSqlDialog').textContent.includes('Sql Detail'),'SQL detail action');
    check(el('.traceSqlDialog .CodeMirror').CodeMirror.getValue()==="select 'a;b'\nfrom demo" && el('.traceSqlDialog .CodeMirror').CodeMirror.getOption('readOnly'),'SQL detail source and read-only editor');
    click('.traceSqlDialog > button');
    await wait(()=>!document.querySelector('.traceSqlDialog'),'SQL detail closed');
    el(sqlNode).dispatchEvent(new MouseEvent('dblclick',{bubbles:true,cancelable:true}));
    check(el('.traceSqlDialog').open,'SQL detail on double click');click('.traceSqlDialog > button');
    menuAt(methodNode);click('.resultMenu button');
    await wait(()=>last('traceOpen')?.ticket===last('traceLocation')?.seq && last('traceOpen'),'trace source navigation');
    check(last('traceLocation').className==='demo.Greeting' && last('traceLocation').methodSignature==='hello(String, Order): String','trace overload identity');
    const opens=requests('traceOpen').length;
    menuAt(methodNode);click('.resultMenu button');click('#resulttabs button:nth-child(2)');
    await new Promise(resolve=>setTimeout(resolve,12));
    check(requests('traceOpen').length===opens,'stale navigation on result tab change');
    const reads = requests('inspect').length;
    click('#resulttabs button:nth-child(2)');
    await wait(()=>text('#output').includes('"message"'),'previously loaded JSON result');
    click('#resulttabs button:last-child');
    await wait(()=>!!document.querySelector('.traceentry .mi-sql'),'previously loaded trace result');
    check(requests('inspect').length===reads,'switching result tabs repeated the JVM requests');
    if(params.get('mode')==='workbench') {
      const released=requests('releaseDisplayedResult').length, invoked=requests('invoke').length;
      await openContext('count');await openContext('hello');
      check(requests('releaseDisplayedResult').length===released && requests('invoke').length===invoked &&
        !!document.querySelector('.traceentry'),'ordinary method tab switching discarded or re-ran the result');
      fixture.offline=true;
      await openContext(recorded,'restore');
      check(!connection && !enabled('#run'),'offline restore unexpectedly connected');
      check(text('#footstate')==='历史结果快照' && text('#output')==='Hello','historical ToString');
      click('#resulttabs button:nth-child(2)');
      check(el('#output .CodeMirror').CodeMirror.getValue()===resultEditor.getValue() &&
        requests('inspect').length===reads && last('releaseDisplayedResult').tabId==='hello','independent JSON snapshot after live release');
      fixture.offline=false; await openContext(recorded,'restore');
    }
    fixture.directReply={resultFlag:0,throwable:'fixture failed',offsetPath:'error',traceOffsetPath:'trace'};
    click('#run');await wait(()=>enabled('#run') && text('#footstate')==='调用异常','exception');
    check([...el('#resulttabs').children].map(b=>b.textContent).join('/')==='Console/Debug' && text('#output')==='fixture failed','exception result visibility');
    fixture.directReply={resultFlag:0};
    click('#run');await wait(()=>enabled('#run') && text('#output')==='方法调用失败','error flag with no throwable or root');
    click('#resulttabs button:last-child');check(text('#output').includes('未提供'),'missing exception root');
    for(const type of ['VOID','NULL']) {
      fixture.directReply={resultFlag:1,printResult:type==='VOID'?'Void':'Null',resultClassType:type};
      click('#run');await wait(()=>enabled('#run') && text('#footstate')==='调用完成','empty return');
      check([...el('#resulttabs').children].map(b=>b.textContent).join('/')==='ToString/JSON','empty result views');
      click('#resulttabs button:last-child');
      check(JSON.parse(el('#output .CodeMirror').CodeMirror.getValue()).result===(type==='VOID'?'Void':'Null'),'empty result JSON');
    }
    fixture.directReply={resultFlag:1,printResult:'keep A',resultClassType:'OBJECT',offsetPath:'owned-a'};
    click('#run');await wait(()=>enabled('#run') && text('#output')==='keep A','live result');
    if(params.get('mode')==='workbench') {
      const count=requests('releaseDisplayedResult').length;
      await openContext('count');
      fixture.directReply={resultFlag:1,printResult:'remove B',resultClassType:'OBJECT',offsetPath:'owned-b'};
      click('#run');await wait(()=>enabled('#run') && text('#output')==='remove B','second live result');
      await openContext('hello');
      check(text('#output')==='keep A' && requests('releaseDisplayedResult').length===count,'two methods own independent results');
      await openContext('count','close');
      check(text('#output')==='keep A' && !tabState.has('count') && last('close').tabId==='count','closing the background tab discarded its sibling');
      await openContext('count'); await openContext('hello');
    }
    fixture.failRelease=true;
    fixture.directReply={resultFlag:1,printResult:'fresh',resultClassType:'OBJECT',offsetPath:'replacement'};
    click('#run');await wait(()=>enabled('#run') && text('#output')==='fresh','replacement survived a cleanup failure');
    check(!fixture.failRelease && last('releaseDisplayedResult').tabId==='hello' && !Object.hasOwn(last('releaseDisplayedResult'),'offsetPath'),'cleanup uses host-owned paths');
    fixture.directReply=null;
    check(![...el('#requesttabs').children].some(b=>b.textContent==='Stream'),'Stream config hidden for regular methods');
    context.source.streaming=true;tabRequest('Stream');
    check(!el('#streampane').hidden,'Stream config for reactive return types');
    check(aggregateData({eventType:'NEXT',event:'delta',data:'{"items":[{},{"x":9223372036854775807}]}'},'$[delta].items[1].x')==='9223372036854775807','SSE path and numeric precision');
    check(aggregateData({eventType:'COMPLETE',data:'"ignored"'},'$')==='','only aggregate NEXT events');
    tabRequest('Param');delete context.source.streaming;tabRequest('Param');
    fixture.stream=true;click('#run');
    await wait(()=>!el('#stopstream').hidden && text('#output').includes('first'),'stream event');
    click('#stopstream');
    await wait(()=>last('cancelInvocation') && enabled('#run'),'cancelled subscription');
    await streamCases({check,el,click,wait,requests,last});
    passed.push('invoke, result tabs, stream cancellation and lifecycle, SSE detail/aggregate');

    if(params.get('mode')==='workbench') {
      await sqlCases();
      click('#rail [data-page="methodPage"]');
      el('#job').value='later edit';
      click('#rail button[data-page="historyPage"]');
      await wait(()=>!!document.querySelector('#historyitems button'),'history');
      click('#historyitems button');
      await wait(()=>last('restore') && enabled('#run') && !el('#methodPage').hidden,'restore method');
      check(el('#job').value===last('record').draft.job,'later changes overrode the historical form');
      click('#documents button[title^="demo.Greeting#count"]');
      await wait(()=>el('#curlCopy').hidden && enabled('#run'),'non-controller method');
      check(el('#httpExport').hidden,'plain method exposes HTTP action');
      click('#run');await wait(()=>enabled('#run') && text('#output')==='Hello','result before switching JVM');
      const beforeSwitch=requests('releaseDisplayedResult').length;
      click('#rail button[data-page="connectionPage"]');click('#addtarget');
      fill('#probehttp','21222');fill('#probetcp','11345');click('#probeform .primary');
      await wait(()=>last('probe') && text('#targetlist').includes('21222'),'attach');
      await wait(()=>requests('releaseDisplayedResult').length===beforeSwitch+1 && el('#response').hidden,'release on JVM switch');
      const activeCard = '.targetCard:has(button[aria-current="true"])';
      check(el(activeCard+' dl').hidden && text(activeCard+' .targetmeta').includes('本地'),'collapsed local connection card');
      click(activeCard+' button');
      check(!el(activeCard+' dl').hidden && text(activeCard+' dl').includes('11345'),'expanded TCP/HTTP connection details');
      click('#rail button[data-page="methodPage"]');
      const applications = el('#application');
      check(applications.value==='21222/11345' && [...applications.options].some(o=>o.value==='23333/14444'),'both attached applications selectable');
      applications.value='23333/14444'; applications.dispatchEvent(new Event('change'));
      await wait(()=>enabled('#run') && last('connect').httpPort===23333 && last('connect').expectedInstance==='jvm-42','switch application and verify its JVM identity');
      applications.value='ports'; applications.dispatchEvent(new Event('change'));
      check(!el('#ports').hidden && el('#http').value==='23333','manual port entry');
      click('#rail button[data-page="connectionPage"]');
      const rowsBefore = el('#targetlist').childElementCount;
      fixture.targetStates['jvm-42']='stopped';
      await wait(()=>enabled('#reconnect'),'background status check complete');
      click('#reconnect');
      await wait(()=>el(activeCard+' .targetmeta').dataset.state==='stopped','exited JVM is stopped');
      check(!enabled('#detach') && !enabled('#run') && el('#targetlist').childElementCount===rowsBefore,'stopped card retained, invocation disabled');
      fixture.stillStopped=true;
      click(activeCard+' .reconnectTarget');
      await wait(()=>text('#probestatus').includes('No agent listening'),'failed reconnect visibly reported');
      check(el(activeCard+' .targetmeta').dataset.state==='stopped','failed reconnect removed stopped application');
      fixture.stillStopped=false;
      click(activeCard+' .reconnectTarget');
      await wait(()=>el(activeCard+' .targetmeta').dataset.state==='connected' && enabled('#detach'),'explicit reconnect restores application');
      const beforeDisconnect=requests('disconnectTarget').length;
      click('#detach');
      await wait(()=>requests('disconnectTarget').length===beforeDisconnect+1 && el(activeCard+' .targetmeta').dataset.state==='disconnected','disconnect keeps selected card');
      check(el('#targetlist').childElementCount===rowsBefore && !enabled('#run'),'disconnect did not remove target or leave invocation enabled');
      click('#cleartargets');
      check(el('#deleteTargetPrompt').open && text('#deleteTargetMessage').includes('Demo'),'confirm only the selected application');
      click('#deleteTargetPrompt [value=cancel]');
      check(!el('#deleteTargetPrompt').open && el('#targetlist').childElementCount===rowsBefore,'cancel delete');
      click('#cleartargets'); click('#confirmDeleteTarget');
      await wait(()=>el('#targetlist').childElementCount===rowsBefore-1,'delete selected connection only');
      check(last('forgetTargets').instance==='jvm-42' && !last('forgetTargets').all,'trash sends only the selected connection identity');
      while (el('#targetlist').childElementCount) {
        const n=el('#targetlist').childElementCount;
        click('#cleartargets'); click('#confirmDeleteTarget');
        await wait(()=>el('#targetlist').childElementCount===n-1,'delete next selected connection');
      }
      check(text('#emptytargets')==='No attached applications','empty connection state');
      await openContext('hello');await execute();
      await openContext('count');await execute();
      const activeResult=invocation, background=tabState.get('hello').invocation;
      check(!!activeResult.offsetPath && !!background?.offsetPath,'two owned results before shutdown');
      const beforeHide=requests('releaseDisplayedResult').length;
      window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted:true}));
      check(invocation===activeResult && requests('releaseDisplayedResult').length===beforeHide,'suspension disposed a live view');
      window.dispatchEvent(new PageTransitionEvent('pagehide',{persisted:false}));
      const cleaned=requests('releaseDisplayedResult').slice(beforeHide).map(req=>req.tabId).sort();
      check(!invocation && !tabState.size && !el('#output').childElementCount && cleaned.join('/')==='count/hello','view destruction did not clean both method panels');
      passed.push('history restore, live/stopped/disconnected states, reconnect and per-card deletion','offline result snapshots and per-method resource disposal');
    } else {
      click('#transfermethod');await wait(()=>fixture.closed,'move dialog to dock');
      check(last('transfer') && el('#rail').hidden,'popup transfer');
      passed.push('popup transfer');
    }
  }

  async function deploymentCases() {
    const fileRow = status => '.treeFile[data-status="'+status+'"]';
    await wait(()=>document.querySelectorAll('.treeFile').length===3 && enabled('#deployRun'),'VCS list');
    check(last('changedFiles').withStatus,'missing Git status request');
    check(el(fileRow('D')+' input').disabled,'deleted class eligible for deployment');
    check(el(fileRow('A')+' img').naturalWidth>0,'missing class icon');
    el(fileRow('D')).dispatchEvent(new MouseEvent('dblclick',{bubbles:true}));
    await wait(()=>last('deployDiff') && enabled('#deployRun'),'Git diff');
    check(last('deployDiff').path.endsWith('Removed.java'),'wrong diff target');
    click('#togglefiles');check(el('#deployRun').disabled,'empty deployment enabled');
    click('#togglefiles');click('#localcompiler');fill('#classPath','build/classes');
    click('#compile');await wait(()=>last('compile') && text('#footstate').includes('编译通过') && enabled('#deployRun'),'compile only');
    check(last('compile').compiler==='local' && last('compile').classPath==='build/classes','local compiler parameters');
    const selected=last('compile').paths;
    check(selected.length===2 && selected.every(path=>!path.endsWith('Removed.java')),'deletion sent to compiler');
    click('#remotecompiler');click('#deployRun');
    await wait(()=>last('reload') && text('#footstate').includes('热重载完成') && enabled('#deployRun'),'redefine');
    check(last('reload').compiler==='remote','remote compiler mode');
    click('#resourcefiles');
    await wait(()=>last('changedFiles').kind==='resource' && enabled('#deployRun'),'resource Git list');
    check(el('#compileroptions').hidden && el('#compile').hidden,'Java options shown for resources');
    click('#deployRun');await wait(()=>text('#output').includes('read-only')&&enabled('#deployRun'),'partial resource update');
    check(last('reload').kind==='resource' && text('#output').includes('1 / 2'),'resource update evidence');
    click('#deployClose');check(fixture.closed,'close deployment dialog');
    passed.push('Git A/M/D and diff','compile / redefine selection','partial resource writes');
  }

  let error;
  try {
    check(document.documentElement.dataset.theme===params.get('theme'),'IDE theme');
    // Some Chromium builds impose a minimum outer window width. Set the actual viewport with an iframe in the launcher.
    check(innerWidth===Number(params.get('width')),'unexpected viewport '+innerWidth);
    if(params.get('mode')==='empty-workbench') {
      await wait(()=>!el('#connectionPage').hidden && !el('#rail').hidden,'empty connection page');
      check(el('#connectiontools button:first-child').id==='attachlocal','attach is not the first connection action');
      check(el('#attachlocal img').src.endsWith('/method-icons/attach.svg') && el('#attachlocal').getAttribute('aria-label')==='本地附着','unrecognizable attach action');
      click('#rail [data-page="sqlPage"]');
      check(!enabled('#sqlRefresh') && !enabled('#sqlCopy') && enabled('#sqlOpen') && !requests('recentSql').length,'unattached SQL file access');
      click('#rail [data-page="connectionPage"]');
      click('#routeSettings'); await wait(()=>requests('openSettings').length===1,'plugin settings');
      click('#showRoutes'); await wait(()=>document.querySelectorAll('.routeResult').length===2,'Spring route indexing');
      fill('#routeQuery','get https://localhost:8443/orders/735?include=all');
      check(document.querySelectorAll('.routeResult').length===1 && text('.routeResult').includes('OrderController#find'),'HTTP verb, pasted URL and path variable');
      el('#routeQuery').dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true,cancelable:true}));
      await wait(()=>!el('#routeDialog').open && requests('openRoute').length===1,'open endpoint source');
      check(last('openRoute').index===0 && last('openRoute').generation===last('routeIndex').generation,'incorrect endpoint generation');
      passed.push('plugin settings and Spring HTTP URL navigation');
      await localAttachCases('#attachlocal',true);
      await sqlCases();
    } else {
      const mode=params.get('mode');
      if(mode==='workbench') await wait(()=>enabled('#run'),'initial connection');
      else await wait(()=>text('#footstate')==='连接失败' && (mode==='reload-dialog' || enabled('#attachmethod')),'disconnected dialog ready');
      if(mode==='reload-dialog') {
        check(text('#notice').includes('点击「本地附着」') && text('#attachdeploy')==='本地附着','reload attach guidance');
        check(document.body.scrollWidth===innerWidth && el('#attachdeploy').getBoundingClientRect().right<=innerWidth,'disconnected reload window overflow');
        await localAttachCases('#attachdeploy',false);
        check(el('#attachdeploy').hidden && !el('#ports').getClientRects().length,'reload recovery UI');
        await deploymentCases();
      } else await methodCases();
    }
    check(!issues.length,issues.join('\n'));
  } catch (failure) { error=failure.stack || String(failure); }
  const result=document.createElement('output');
  result.id='test-result';
  const bytes=new TextEncoder().encode(JSON.stringify({passed,error}));
  result.textContent=btoa(Array.from(bytes,b=>String.fromCharCode(b)).join(''));
  parent.postMessage(result.textContent,"*");
})();
