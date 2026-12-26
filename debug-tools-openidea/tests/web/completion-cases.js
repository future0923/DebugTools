'use strict';

(() => {
  const api = typeof module === 'object' && module.exports ? require('../../web/method-completion.js') : methodCompletion;
  const source = {
    parameters:[{name:'voucher'}],
    examples:{all:{voucher:{type:'json_entity',content:{
      voucherEntryCode:'',voucherDate:'',amount:0,rows:[{code:'',quantity:0}],byId:{'':{code:'',quantity:0}},
    }}}},
    fieldSchema:{},
  };
  const add = (path,type,owner,comment='',container='value',fields=[]) => {
    source.fieldSchema[path] = {type,owner,comment,container,fields};
  };
  const fields = ['voucherEntryCode','voucherDate','amount','rows','byId'];
  add('voucher','Voucher','Controller','凭证','object',fields);
  add('voucher/content','Voucher','Controller','凭证','object',fields);
  add('voucher/content/voucherEntryCode','String','Voucher','凭证编码');
  add('voucher/content/voucherDate','LocalDate','BaseVoucher','凭证日期');
  add('voucher/content/amount','BigDecimal','Voucher','凭证金额');
  add('voucher/content/rows','List<Row>','Voucher','分录','array');
  add('voucher/content/byId','Map<String, Row>','Voucher','索引','map');
  for (const field of ['rows','byId']) {
    const path = 'voucher/content/'+field+'/*';
    add(path,'Row','Voucher','分录','object',['code','quantity']);
    add(path+'/code','String','Row','商品编码');
    add(path+'/quantity','Integer','Row','数量');
  }
  function assert(condition,message) { if (!condition) throw new Error(message); }
  const envelope = body => '{"voucher":{"type":"json_entity","content":'+body+'}}';
  function read(raw) {
    const offset = raw.indexOf('|'), text = raw.replace('|','');
    return {text, proposal:api.at(text,offset,source)};
  }
  function candidates(raw) { return read(envelope(raw)).proposal?.choices.map(o => o.name).join(','); }
  function complete(body, name, expected) {
    const {text,proposal} = read(envelope(body));
    const option = proposal?.choices.find(o => o.name === name);
    assert(option, 'missing '+name+' in '+body);
    const patch = api.edit(text,proposal,option);
    const result = text.slice(0,patch.from)+patch.text+text.slice(patch.to);
    assert(result === envelope(expected), 'bad insert for '+body+': '+result);
    JSON.parse(result);
  }
  function pureCases() {
    assert(candidates('{|}') === fields.join(','),'declaration order');
    assert(candidates('{"voucherDate":"",|,"amount":0}') === 'voucherEntryCode,rows,byId','duplicate keys on both sides of caret');
    assert(candidates('{"rows":[{"code":"A"},{|}]}') === 'code,quantity','array sibling leaked its used keys');
    assert(candidates('{"byId":{"user/key":{|}}}') === 'code,quantity','map value path');
    assert(candidates('{"byId":{|}}') === undefined,'dynamic map names must not offer DTO fields');
    assert(candidates('{"amount":2|0}') === undefined,'inside numeric value');
    assert(candidates('{"voucherDate":"ab|c"}') === undefined,'inside string value');
    assert(candidates('{"voucherDate":"", "vou|"}') === 'voucherEntryCode','quoted prefix and excluded used fields');
    assert(candidates('{vEC|}') === 'voucherEntryCode','camel case');
    assert(read('{"vou|"}').proposal.choices[0].name === 'voucher','root parameter completion');
    assert(read('{"voucher":{co|}}').proposal.choices[0].name === 'content','envelope content completion');
    const first = read(envelope('{|}')).proposal.choices[0];
    assert(first.type === 'String' && first.owner === 'Voucher' && first.comment === '凭证编码','type, owner or Javadoc lost');
    complete('{|}','amount','{"amount": 0}');
    complete('{quo|}'.replace('quo','AMO'),'amount','{"amount": 0}');
    complete('{"vou|garbage": 9223372036854775807}','voucherEntryCode','{"voucherEntryCode": 9223372036854775807}');
    complete('{"vou|}','voucherEntryCode','{"voucherEntryCode": ""}');
    complete('{"v|":}','voucherEntryCode','{"voucherEntryCode": ""}');
    complete('{| "amount":9}','voucherEntryCode','{"voucherEntryCode": "", "amount":9}');
    complete('{"amount":1  vo|}','voucherEntryCode','{"amount":1,  "voucherEntryCode": ""}');
    complete('{"v|": [1,2] "amount": 7}','voucherEntryCode','{"voucherEntryCode": [1,2], "amount": 7}');
    complete('{"rows":[{"co|}]}','code','{"rows":[{"code": ""}]}');
    complete('{"amount":1\n  vo|,}', 'voucherEntryCode','{"amount":1,\n  "voucherEntryCode": ""}');
    complete('{by|}','byId','{"byId": {}}');
    complete('{"byId":{"id":{qua|}}}','quantity','{"byId":{"id":{"quantity": 0}}}');
    const cycle = structuredClone(source);
    cycle.fieldSchema['voucher/content'].fields.push('previous');
    cycle.fieldSchema['voucher/content/previous'] = {type:'Voucher',refPath:'voucher/content',fields:cycle.fieldSchema['voucher/content'].fields};
    const recursiveDoc = envelope('{"previous":{"previous":{}}}');
    const recursive = api.at(recursiveDoc,recursiveDoc.lastIndexOf('{')+1,cycle)?.choices;
    assert(recursive?.[0].comment === '凭证编码' && recursive.at(-1).name === 'previous','self-referential DTO lookup');
    const screenshotFields = ['grantWhereaboutsMap','grantWhereaboutsSet','userIds','grantWhereaboutsStatus'];
    const dto = structuredClone(source);
    dto.fieldSchema['voucher/content'].fields = screenshotFields;
    const pattern = envelope('{u|}'), typed = pattern.indexOf('|');
    const match = api.at(pattern.replace('|',''),typed,dto)?.choices;
    assert(match?.map(o=>o.name).join(',') === 'userIds,grantWhereaboutsMap,grantWhereaboutsSet,grantWhereaboutsStatus',
      'substring lookup and prefix priority for ChangeGrantWhereaboutsDTO');
    assert(match?.every(o=>o.name[o.indices[0]].toLowerCase() === 'u'),'matched character highlighting');
    const notEntity = '{"voucher":{"content":{},"type":"bean"}}';
    assert(!api.at(notEntity,notEntity.indexOf('}'),source),'fields for a non-entity protocol');
    const enumSource = {parameters:[{name:'mode'}],fieldSchema:{'mode/content':{type:'Mode',enumValues:['DRAFT','APPROVED'],enumComments:{APPROVED:'通过'}}}};
    for (const [text,token,expected] of [
      ['{"mode":{"type":"js","content":{}}}','js','json_entity'],
      ['{"mode":{"type":"enum","content":"AP"}}','AP','APPROVED'],
      ['{"mode":{"type":"file","content":""}}','""','Choose file path…'],
    ]) {
      const cursor = text.indexOf(token)+(token === '""' ? 1 : token.length);
      const proposal = api.at(text,cursor,enumSource), option = proposal?.choices.find(o=>o.name===expected);
      assert(option && proposal.valueOnly,'missing value completion '+expected);
      if (expected==='APPROVED') assert(option.comment==='通过','enum Javadoc');
      const edit=api.edit(text,proposal,option);
      assert(JSON.parse(text.slice(0,edit.from)+edit.text+text.slice(edit.to)).mode,'valid string value insertion');
    }
    const regularMap = {parameters:[{name:'data'}],examples:{all:{data:{type:'json_entity',content:{'':{code:''}}}}},
      fieldSchema:{data:{container:'map'},'data/content':{container:'map'},'data/content/*':{fields:['code']}}};
    const mapDoc = '{"data":{"type":"json_entity","content":{"my-key":{}}}}';
    assert(api.at(mapDoc,mapDoc.lastIndexOf('{')+1,regularMap)?.choices[0].name === 'code','top level map envelope');
  }

  async function browserCases() {
    pureCases();
    for (let i=0; i<200 && (!document.querySelector('.CodeMirror') || !context?.source); i++)
      await new Promise(resolve=>setTimeout(resolve,10));
    assert(context?.source && paramEditor.cm,'method editor did not initialize');
    context.source = source;
    const cm = paramEditor.cm;
    assert(cm.getWrapperElement().getClientRects().length,'method editor is hidden');
    const key = (k,props={}) => cm.getInputField().dispatchEvent(new KeyboardEvent('keydown',
      {key:k,bubbles:true,cancelable:true,...props}));
    const tick = () => new Promise(resolve=>setTimeout(resolve,0));
    const popup = document.querySelector('#field-completion');
    async function load(body) {
      const raw = envelope(body);
      cm.setValue(raw.replace('|','')); cm.setCursor(cm.posFromIndex(raw.indexOf('|'))); cm.focus();
      await tick();
    }
    const ctrlSpace = () => key(' ',{ctrlKey:true,code:'Space'});
    await load('{|}');
    ctrlSpace();
    assert(popup && !popup.hidden && popup.children.length === fields.length,'manual Ctrl+Space suggestions');
    assert(popup.firstChild.textContent.includes('voucherEntryCode(Voucher) 凭证编码String'),'lookup metadata');
    const fieldIcon = document.documentElement.dataset.theme === 'dark' ? 'field_dark.svg' : 'field.svg';
    assert(getComputedStyle(popup.querySelector('i')).backgroundImage.includes(fieldIcon),'original field icon');
    const bounds = popup.getBoundingClientRect();
    assert(bounds.left >= 0 && bounds.right <= innerWidth+1 && bounds.top >= 0 && bounds.bottom <= innerHeight+1,
      'completion extends past editor viewport');
    key('ArrowDown'); key('Enter');
    assert(JSON.parse(cm.getValue()).voucher.content.voucherDate === '', 'ArrowDown + Enter');
    const cursor = cm.indexFromPos(cm.getCursor());
    assert(cm.getValue().slice(cursor-1,cursor+1) === '""', 'cursor inside value template');
    cm.undo();
    assert(cm.getValue() === envelope('{}'),'completion is not one undo step');
    await load('{|}');
    cm.replaceSelection('vEC','end','+input');
    await tick();
    assert(!popup.hidden && popup.children.length===1 && popup.firstChild.textContent.includes('voucherEntryCode'),'automatic suggestions while typing (hidden='+popup.hidden+', options='+popup.children.length+', focus='+cm.hasFocus()+')');
    key('Tab');
    assert(JSON.parse(cm.getValue()).voucher.content.voucherEntryCode === '', 'Tab completion');
    await load('{"rows":[{|}]}');
    ctrlSpace();key('ArrowUp');
    assert(popup.lastChild.getAttribute('aria-selected') === 'true','ArrowUp wrap');
    key('Escape');
    assert(popup.hidden,'Escape must dismiss');
    ctrlSpace();
    popup.lastChild.dispatchEvent(new MouseEvent('mousedown',{bubbles:true,cancelable:true,button:0}));
    assert(JSON.parse(cm.getValue()).voucher.content.rows[0].quantity === 0,'pointer selection');
    assert(popup.hidden,'popup after insertion');
    for (const [kind,initial,choice,result] of [['class','Ord','Order','demo.Order'],['file','','Choose file path…','/sample/订 单.txt']]) {
      fixture.chosenPath = '/sample/订 单.txt';
      const raw = JSON.stringify({voucher:{type:kind,content:initial}});
      cm.setValue(raw); cm.setCursor(cm.posFromIndex(raw.lastIndexOf('"'))); cm.focus(); await tick();
      ctrlSpace();
      for (let i=0; i<100 && popup.hidden; i++) await new Promise(r=>setTimeout(r,5));
      assert(!popup.hidden && popup.querySelector('strong').textContent===choice,'missing '+kind+' value suggestion');
      key('Enter');
      for (let i=0; i<100 && JSON.parse(cm.getValue()).voucher.content!==result; i++) await new Promise(r=>setTimeout(r,5));
      assert(JSON.parse(cm.getValue()).voucher.content===result,'wrong '+kind+' value insertion');
      cm.undo();
      assert(cm.getValue()===raw,'single undo for '+kind);
    }
    await load('{|}');
    ctrlSpace(); document.querySelector('#params').dispatchEvent(new Event('pointerdown',{bubbles:true}));
    assert(popup.hidden,'outside click dismissal');
    ctrlSpace();
    context.source = {parameters:[]};
    key('Enter');
    assert(popup.hidden && cm.getValue() === envelope('{}'),'stale completion inserted into a different method');
    return ['source DTO fields and Javadoc','quoted, bare, array and map keys','keyboard, mouse, undo and duplicate filtering'];
  }
  if (typeof module === 'object' && module.exports) { pureCases(); console.log('Field completion parser and insertion passed.'); }
  else {
    const report = result => parent.postMessage(btoa(String.fromCharCode(...new TextEncoder().encode(JSON.stringify(result)))),'*');
    browserCases().then(passed=>report({passed})).catch(error=>report({error:error.stack}));
  }
})();
