'use strict';

const routeSearch = (() => {
  let term, rows = [], selected = 0, generation, pending = false, unavailable = 0;
  const dialog = () => $('routeDialog');
  function normalized(path) {
    return path.toLowerCase().replace(/\{[^/]+?\}|(?:^|(?<=\/))\d+(?=\/|$)/g,'{}');
  }
  function matches(row, raw) {
    const match = raw.trim().match(/^(get|post|put|patch|delete|options|head|trace|any)\s+(.*)$/i);
    let search = (match ? match[2] : raw).trim();
    if (match && row.verb !== 'ANY' && row.verb !== match[1].toUpperCase()) return false;
    search = search.replace(/^(?:https?:\/\/[^/?#]+|localhost(?::\d+)?)(?=\/|$)/i,'').split(/[?#]/)[0];
    return normalized(row.route).includes(normalized(search));
  }
  function render() {
    const list = $('routeResults');
    const matching = rows.filter(row => matches(row,term)), visible = matching.slice(0,150);
    list.replaceChildren();
    selected = Math.max(0,Math.min(selected,visible.length-1));
    for (const [i,row] of visible.entries()) {
      const item = document.createElement('div');
      item.className='routeResult'; item.setAttribute('role','option'); item.id='http-route-'+i;
      item.dataset.index=row.index; item.setAttribute('aria-selected',String(i===selected));
      const method=make('b',row.verb), path=make('span',row.route), owner=make('small',row.owner+'#'+row.method);
      item.title=row.file; item.append(method,path,owner);
      item.onmousedown=e=>e.preventDefault();
      item.onclick=()=>open(row.index);
      list.append(item);
    }
    const total=matching.length;
    const active=list.children[selected];
    if(active) $('routeQuery').setAttribute('aria-activedescendant',active.id);
    else $('routeQuery').removeAttribute('aria-activedescendant');
    $('routeStatus').textContent=pending?'正在索引 Spring 接口…':!total?'没有匹配的接口':
      total>visible.length?'显示前 '+visible.length+' 条，共 '+total+' 条':total+' 个匹配接口';
    if(unavailable) $('routeStatus').textContent+=' · '+unavailable+' 个文件读取失败';
  }
  async function open(index) {
    const current=generation;
    try {
      await call('openRoute',{generation:current,index});
      if(generation===current) dialog().close();
    } catch(e) {if(generation===current) $('routeStatus').textContent=errorText(e);}
  }
  async function search() {
    const current=crypto.getRandomValues(new Uint32Array(4)).join('.');
    generation=current;term='';rows=[];selected=0;pending=true;unavailable=0;
    $('routeQuery').value=''; dialog().showModal(); $('routeQuery').focus();render();
    try {
      let batch=await call('routeIndex',{generation:current});
      while(generation===current && batch.remaining>0){
        batch=await call('routeBatch',{generation:current});
        if(generation!==current)return;
        rows.push(...batch.routes);unavailable+=batch.unavailable||0;render();
      }
      if(generation===current){
        pending=false;render();
        if(batch.limited) $('routeStatus').textContent+=' · 已达宿主索引上限';
      }
    } catch(e) {if(generation===current){pending=false;$('routeStatus').textContent=errorText(e);}}
  }
  function bind(){
    $('routeSettings').onclick=()=>call('openSettings').catch(e=>notice(errorText(e)));
    $('showRoutes').onclick=search;
    $('routeClose').onclick=()=>dialog().close();
    dialog().onclose=()=>{generation=null;};
    const input=$('routeQuery'),list=$('routeResults');
    input.oninput=()=>{term=input.value;selected=0;render();};
    input.onkeydown=e=>{
      if(!list.children.length || e.isComposing)return;
      if(e.key==='Enter'){e.preventDefault();open(+list.children[selected].dataset.index);return;}
      if(e.key!=='ArrowDown' && e.key!=='ArrowUp')return;
      e.preventDefault();
      selected=(selected+(e.key==='ArrowDown'?1:list.children.length-1))%list.children.length;
      render();list.children[selected].scrollIntoView({block:'nearest'});
    };
  }
  return {bind,matches};
})();
