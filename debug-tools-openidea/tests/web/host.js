// This fixture only models the OpenIDEA message boundary. It never contacts a JVM or writes an HTTP file.
(() => {
  const params = new URLSearchParams(location.search), mode = params.get('mode');
  document.documentElement.dataset.theme = params.get('theme');
  const root = '/sample', java = root+'/src/main/java/demo/', resources = root+'/src/main/resources/';
  const makeFile = (path,status) => ({path,status});
  const javaChanges = [makeFile(java+'Added.java','A'),makeFile(java+'Greeting.java','M'),makeFile(java+'Removed.java','D')];
  const resourceChanges = [makeFile(resources+'app.yaml','M'),makeFile(resources+'messages.properties','A')];
  const simple = content => ({type:'simple',content});
  const example = (name,details) => ({name:simple(name),order:{type:'json_entity',content:details}});
  const source = {
    className:'demo.Greeting',method:'hello',returnType:'java.lang.String',parameters:[{type:'String',name:'name'},{type:'Order',name:'order'}],
    examples:{simple:example(null,{}),current:example('',{lines:[{sku:''}]}),all:example('',{id:0,lines:[{sku:''}]})},
    comments:{name:'Customer name','order/content/lines/*/sku':'Item code'},
    http:{verb:'POST',path:'/orders/{name}',port:8181,contextPath:'/test',bindings:[
      {kind:'path',name:'name',param:'name',required:true},{kind:'body',name:'order',param:'order',required:true},
    ]},
  };
  const other = {className:'demo.Greeting',method:'count',parameters:[]};
  let current = 'hello', tabs = ['hello','count'], listener, op, streamPolls = 0, history = [], ports = {httpPort:22222,tcpPort:12345};
  const fixture = window.fixture = {requests:[],saved:[],closed:false,stream:false,javaChanges,resourceChanges,
    scripts:{'Before.java':'// initial project script'}};
  const globalConfig={}, connectionSettings=new Map(), targets=new Map();
  fixture.targetStates={};
  const keyOf=({httpPort,tcpPort})=>httpPort+'/'+tcpPort;
  const track=(ports,data)=>targets.set(keyOf(ports),{...ports,instance:data.instance});
  function init() {
    if (mode==='empty-workbench') return {mode:'workbench',root,empty:true,connection:ports};
    return {mode,root,id:current,path:java+'Greeting.java',files:[java+'Greeting.java'],empty:tabs.length===0,
      source:current==='hello'?source:other, connection:ports,
      tabs:tabs.map(id=>({id,name:id,class:'demo.Greeting'}))};
  }
  function handle(req) {
    switch(req.op) {
      case 'openSettings': return null;
      case 'routeIndex': return {remaining:1};
      case 'routeBatch': return {remaining:0,routes:[
        {index:0,verb:'GET',route:'/orders/{id}',owner:'OrderController',method:'find',file:'/OrderController.java'},
        {index:1,verb:'POST',route:'/orders',owner:'OrderController',method:'save',file:'/OrderController.java'}]};
      case 'openRoute': if(req.index!==0)throw new Error('wrong endpoint'); return null;
      case 'startHttp': fixture.httpRequest=req.request;fixture.httpPolls=0;return {job:'http-'+(fixture.httpJob=(fixture.httpJob||0)+1)};
      case 'readHttp':
        if(fixture.holdHttp || !fixture.httpPolls++)return {done:false};
        if(fixture.httpResponseNext){const response=fixture.httpResponseNext;fixture.httpResponseNext=null;return {done:true,response};}
        return {done:true,response:{status:201,headers:[['Content-Type','application/json'],['Set-Cookie','a=1'],['Set-Cookie','b=2']],
          body:'{"order":9223372036854775807,"received":true}',elapsedMs:16,sizeBytes:45,requestHeaders:[...fixture.httpRequest.headers,['Host','localhost:8181'],['Accept','*/*']]}};
      case 'cancelHttp': return null;
      case 'listLocalJvms':
        if (fixture.failList) { fixture.failList=false; throw new Error('test scan failed'); }
        return {processes:[{pid:41,name:'demo.OtherApp',startTime:100},{pid:42,name:'demo.OrderApp',shortName:'OrderApp',fullName:'demo.OrderApp --profile=dev',startTime:123},{pid:43,name:'demo.AgentHelper',startTime:150,attachable:false}]};
      case 'checkConnections':
        return [...targets.values()].filter(t=>req.instances.includes(t.instance)).map(t=>({...t,state:fixture.targetStates[t.instance]||'connected'}));
      case 'disconnectTarget': fixture.targetStates[req.instance]='disconnected'; return null;
      case 'forgetTargets':
        targets.delete(keyOf(req));
        if (![...targets.values()].some(t=>t.instance===req.instance)) delete fixture.targetStates[req.instance];
        return null;
      case 'openPermissions': case 'compileAndReload': return null;
      case 'recentSql':
        if (fixture.failSql) { fixture.failSql=false; throw new Error('SQL endpoint unavailable'); }
        if (req.instance !== 'jvm-42' || req.httpPort !== 23333) throw new Error('stale SQL target');
        return {records:[
          {timestamp:1710000000000,consumeTimeMillis:4,dbType:'h2',sql:'select 1'},
          {timestamp:1710000000010,consumeTimeMillis:12,dbType:'h2',invocationId:'request-73',sql:"select 'new;query'"},
        ]};
      case 'copySql': return null;
      case 'attachLocalJvm':
        if (req.pid!==42 || req.startTime!==123) throw new Error('wrong process identity');
        if (fixture.failAttach) { fixture.failAttach=false; throw new Error('请启用 java.agent 权限'); }
        const attached={application:'OrderApp',pid:42,startTime:123,jvmEntry:'demo.OrderApp',httpPort:23333,tcpPort:14444,instance:'jvm-42'};
        track(attached,attached);
        return attached;
      case 'init': return init();
      case 'listAroundScripts': return Object.keys(fixture.scripts);
      case 'readAroundScript': return fixture.scripts[req.name];
      case 'chooseParameterFile': return fixture.chosenPath ?? null;
      case 'completeClass': return ['demo.Order','demo.OrderService'].filter(name=>name.split('.').pop().toLowerCase().startsWith(req.prefix.toLowerCase()));
      case 'requestSettings': return {global:globalConfig,connection:connectionSettings.get(req.instance)||{}};
      case 'updateHeader': case 'setDefaultAround': {
        const cfg=req.scope==='global'?globalConfig:(connectionSettings.get(req.instance)||{});
        if(req.scope==='connection')connectionSettings.set(req.instance,cfg);
        if(req.op==='setDefaultAround')cfg.defaultScript=req.name;
        else {cfg.headers??={}; if(req.value===null)delete cfg.headers[req.name];else cfg.headers[req.name]=req.value;}
        return cfg;
      }
      case 'activate': current=req.tabId; if(!tabs.includes(current)) tabs.push(current); return init();
      case 'restore': {
        const entry=history.find(item=>item.id===req.tabId);
        current=entry.target; if(!tabs.includes(current)) tabs.push(current);
        return {...init(),recordedDraft:entry.draft,viewed:entry.viewed};
      }
      case 'close': tabs=tabs.filter(id=>id!==req.tabId); if(current===req.tabId) current=tabs[0]; return init();
      case 'reconnectLocalJvm':
        if (fixture.stillStopped) throw new Error('No agent listening');
        delete fixture.targetStates[req.instance];
        return {application:'Demo',pid:42,jvmEntry:'demo.OrderApp',httpPort:req.httpPort,tcpPort:req.tcpPort,instance:req.instance};
      case 'connect': case 'probe':
        if (fixture.offline && req.op==='connect') throw new Error('fixture is offline');
        if (req.op==='connect' && ['reload-dialog','invoke-dialog'].includes(mode) && req.httpPort===22222) throw new Error('test connection refused');
        ports={httpPort:req.httpPort,tcpPort:req.tcpPort};
        const otherTarget = req.httpPort===21222;
        const targetInstance = otherTarget ? 'jvm-99' : 'jvm-42';
        if (req.expectedInstance && req.expectedInstance!==targetInstance) throw new Error('stale JVM selection');
        if (req.op==='probe' && fixture.stillStopped) throw new Error('No agent listening');
        track(ports,{instance:targetInstance});
        if (req.op==='probe') delete fixture.targetStates[targetInstance];
        return {application:otherTarget?'OtherApp':'Demo',pid:otherTarget?99:42,instance:targetInstance,classes:[{classLoaderIdentity:'loader',classLoaderName:'jdk.internal.loader.ClassLoaders$AppLoader',
          methods:[{name:'hello',parameterTypes:['java.lang.String','demo.Order']},{name:'count',parameterTypes:[]}]}]};
      case 'invoke':
        if(fixture.stream) { streamPolls=0; return {job:'stream-42'}; }
        return fixture.directReply || {resultFlag:1,resultClassType:'OBJECT',printResult:'Hello',offsetPath:'result',traceOffsetPath:'trace',duration:8};
      case 'readInvocation':
        if(fixture.quietStream) return {status:null,stdout:''};
        return ++streamPolls===1 ? {status:null,stdout:'{"sequence":1,"eventType":"NEXT","data":"first"}\n'} : {status:null,stdout:''};
      case 'cancelInvocation': fixture.stream=false; return null;
      case 'releaseDisplayedResult':
        if (fixture.failRelease) {fixture.failRelease=false; throw new Error('fixture cleanup unavailable');}
        return null;
      case 'inspect':
        if(req.view==='DEBUG') return {value:{name:'result',value:'fixture',valueClassName:'demo.Result',filedOffset:req.offsetPath,leaf:false}};
        if(req.view==='TRACE') return {value:[{traceType:'METHOD',className:'demo.Greeting',methodName:'hello',
          methodSignature:'hello(String, Order): String',duration:150,children:[{traceType:'SQL',sql:"select 'a;b'\nfrom demo",duration:120}]}]};
        if(req.view==='CHILDREN') return {items:[{name:'message',value:'Hello',leaf:true,valueClassName:'String'}]};
        return {value:{message:'Hello'}};
      case 'save': case 'locate': case 'copyRequest': case 'transfer': case 'deployDiff': return null;
      case 'traceLocation': return {ticket:req.seq};
      case 'traceOpen': return null;
      case 'record': history.unshift({id:req.seq,target:current,label:'Greeting.hello',at:req.at,summary:req.summary,draft:req.draft,viewed:{}}); return {recordId:req.seq};
      case 'recordViewed': history.find(item=>item.id===req.recordId).viewed[req.kind]=req.text; return null;
      case 'history': return history;
      case 'clearHistory': history=[]; return null;
      case 'changedFiles': return req.kind==='java'?javaChanges:resourceChanges;
      case 'addFile': return java+'Extra.java';
      case 'compile': case 'reload': op=req; return {state:'QUEUED',operationId:'test-operation'};
      case 'poll':
        if(op.kind==='resource') return {state:'SUCCEEDED',result:{state:'PARTIAL_OR_FAILED',files:[
          {path:'app.yaml',written:true,sizeBytes:30},{path:'messages.properties',written:false,error:'read-only'},
        ]}};
        return {state:'SUCCEEDED',result:op.op==='compile'?{compiledClasses:['demo.Greeting','demo.Added']}:{state:'REDEFINED',classes:['demo.Greeting','demo.Added']}};
      default: throw new Error('Unexpected host operation: '+req.op);
    }
  }
  window.openidea = {
    onMessage(fn){ listener=fn; },
    postMessage(raw) {
      const req=JSON.parse(raw);fixture.requests.push(req);
      setTimeout(()=>{let response;try {response={data:handle(req)};} catch(err){response={error:err.message};}
        listener(JSON.stringify({seq:req.seq,...response}));},1);
    },
    async saveFile(file){fixture.saved.push(file);return 'test/'+file.name;},
    async openFile(options){fixture.openSqlOptions=options;const file=fixture.nextFile||fixture.sqlFile;fixture.nextFile=null;fixture.sqlFile=null;return file || null;},
    dialog:{close(){fixture.closed=true;}},
  };
})();
