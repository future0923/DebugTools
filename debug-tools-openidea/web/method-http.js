'use strict';
const methodHttp = (() => {
  // Extract the unparsed JSON token. A Java long may be wider than a JavaScript Number.
  function member(text, name) {
    const tokens = text.match(/"(?:\\.|[^"\\])*"|[^\s{}\[\],:]+|[{}\[\],:]/g) || [];
    for (let i=1;i<tokens.length && tokens[i]!=='}';) {
      const key=JSON.parse(tokens[i]); i+=2;
      const start=i; let depth=0;
      do {
        const t=tokens[i++];
        if (t==='{' || t==='[') depth++;
        else if (t==='}' || t===']') depth--;
      } while (depth && i<tokens.length);
      if (key===name) return tokens.slice(start,i).join('');
      if (tokens[i]===',') i++;
    }
  }
  function methodDraft() {
    const d = draft();
    d.headers = Object.entries(requestConfig.effective(d.headers)).map(([key,value])=>[key,value,true]);
    return d;
  }
  function show(src) {
    httpWorkbench.reset();
    for (const id of ['httpExport','curlCopy']) $(id).hidden = !src?.http;
    $('httpExport').onclick=()=>{
      try { httpWorkbench.enter(src,methodDraft(),member); }
      catch(e) {notice(errorText(e));}
    };
    $('curlCopy').onclick=async()=>{
      try { await call('copyRequest',{text:httpWorkbench.methodCurl(src,methodDraft(),member)});status('cURL 已复制',true); }
      catch(e) {notice(errorText(e));}
    };
  }
  return {show};
})();
