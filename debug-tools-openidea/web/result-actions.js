'use strict';

const resultActions = (() => {
  let menu = null, jsonEditor = null, closeSql = null;

  function clearView() {
    dismiss();
    closeSql?.();
    if (jsonEditor) {
      jsonEditor.toTextArea();
      jsonEditor = null;
    }
  }

  function json(text, truncated = false) {
    const target = $('output'), source = make('textarea');
    source.value = text;
    target.replaceChildren(source);
    jsonEditor = CodeMirror.fromTextArea(source, {mode:'application/json',readOnly:true,lineNumbers:true,
      lineWrapping:false,foldGutter:true,gutters:['CodeMirror-linenumbers','CodeMirror-foldgutter']});
    jsonEditor.getInputField().setAttribute('aria-label','JSON 结果');
    if (truncated) target.append(make('small','结果已截断'));
  }
  function dismiss() { menu?.remove(); menu = null; }
  document.addEventListener('pointerdown',event => {
    if (menu && !menu.contains(event.target)) dismiss();
  },true);
  document.addEventListener('keydown',event => {
    if (event.key === 'Escape' && menu) { event.preventDefault(); dismiss(); }
  });
  function showMenu(row,event,actions) {
    event.preventDefault(); event.stopPropagation(); dismiss();
    row.focus();
    menu = make('div'); menu.className='resultMenu'; menu.setAttribute('role','menu');
    actions.forEach(([label,run]) => {
      const item=make('button',label); item.setAttribute('role','menuitem');
      item.onclick=()=>{dismiss();row.focus();run();};
      menu.append(item);
    });
    document.body.append(menu);
    const rect=row.getBoundingClientRect();
    const x=event.clientX || rect.left, y=event.clientY || rect.bottom;
    menu.style.left=Math.max(2,Math.min(x,innerWidth-menu.offsetWidth-2))+'px';
    menu.style.top=Math.max(2,Math.min(y,innerHeight-menu.offsetHeight-2))+'px';
    menu.onkeydown = e => {
      const direction=e.key==='ArrowDown'?1:e.key==='ArrowUp'?-1:0;
      if (direction) {
        e.preventDefault();const items=[...menu.children];
        items[(items.indexOf(document.activeElement)+direction+items.length)%items.length].focus();
      } else if (e.key==='Escape') row.focus();
      else if (e.key==='Tab') dismiss();
    };
    menu.firstChild.focus();
  }

  function bind(row,actions) {
    row.tabIndex=0;
    row.oncontextmenu=e=>showMenu(row,e,actions);
    row.onkeydown=e=>{
      if(e.key==='ContextMenu' || (e.shiftKey && e.key==='F10')) showMenu(row,e,actions);
    };
  }

  function debug(row,node,version) {
    async function copy(value) {
      if(version!==responseEpoch || !row.isConnected) return;
      try {await call('copyRequest',{text:String(value ?? 'null')});}
      catch(error) {if(version===responseEpoch) notice(errorText(error));}
    }
    bind(row,[['复制名称',()=>copy(node.name)],['复制值',()=>copy(node.value)]]);
    row.addEventListener('keydown',e=>{
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase()==='c') {
        e.preventDefault();copy(node.value);
      }
    });
  }

  function sqlDetail(sql) {
    const dialog=make('dialog');dialog.className='traceSqlDialog';
    dialog.setAttribute('aria-label','Sql Detail');
    const title=make('h3','Sql Detail'), content=make('div'), ok=make('button','Ok');
    ok.className='primary';
    const source = make('textarea'); source.value = sql; content.append(source);
    let editor;
    const close = () => {
      if (editor) {editor.toTextArea();editor = null;}
      if (dialog.open) dialog.close();
      dialog.remove();
      if (closeSql === close) closeSql = null;
    };
    closeSql?.(); closeSql = close;
    ok.onclick=close;
    dialog.oncancel=e=>{e.preventDefault();close();};
    dialog.append(title,content,ok);
    dialog.onclose=close;
    document.body.append(dialog); dialog.showModal();
    editor = CodeMirror.fromTextArea(source,{mode:'text/x-sql',readOnly:true,lineNumbers:true,viewportMargin:12});
    editor.getInputField().setAttribute('aria-label','SQL');
    editor.focus();
  }

  function trace(row,node,version) {
    if(node.traceType==='SQL') {
      function show() {if(version===responseEpoch && row.isConnected) sqlDetail(node.sql || '');}
      bind(row,[['展示 SQL 详情',show]]);
      row.ondblclick=e=>{e.preventDefault();show();};
    } else {
      const current=()=>version===responseEpoch && row.getClientRects().length>0;
      bind(row,[['跳转到方法源码',async ()=>{
        if(!current()) return;
        try {
          const {ticket}=await call('traceLocation',{className:node.className,methodName:node.methodName,methodSignature:node.methodSignature});
          if(current()) await call('traceOpen',{ticket});
        } catch(error) {if(current()) notice(errorText(error));}
      }]]);
    }
  }
  return {debug,trace,dismiss,clearView,json};
})();
