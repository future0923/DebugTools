'use strict';

async function streamCases({check,el,click,wait,requests,last}) {
  const state=createStreamState();
  check(aggregateData({eventType:'NEXT',dataClassName:'java.lang.String',data:'  word\n'},'$')==='  word\n','plain token whitespace');
  const next=(sequence,event,text)=>({sequence,eventType:'NEXT',event,eventId:'id-'+sequence,retry:'275',comment:'test',
    dataClassName:'test.Chunk',data:JSON.stringify({payload:{chunks:[{text}]}})});
  for(let i=1;i<=224;i++) appendStreamEvent(state,next(i,i%2?'delta':'noise',String(i)+','));
  renderStream(state);
  const list=el('.streamEvents');
  check(el('.streamDetail').hidden && !list.querySelector('[aria-selected=true]'),'events must start unselected');
  check(list.scrollTop>0 && list.lastElementChild.lastElementChild.textContent.startsWith('#224'),'stream follows latest event');
  check(list.querySelectorAll('button').length<70 && state.events.length===224,'virtualized full event history');
  list.dispatchEvent(new KeyboardEvent('keydown',{key:'Home',bubbles:true,cancelable:true}));
  const detail=el('.streamDetailBody'), first=state.events[0];
  check(!el('.streamDetail').hidden && detail.textContent.includes('id-1') && detail.textContent.includes('test.Chunk') &&
    /\d\d:\d\d:\d\d\.\d{3}/.test(detail.textContent) && detail.textContent.includes('SSE'),'SSE detail metadata, received time, id and type');
  check(detail.querySelector('pre').textContent.includes('\n') && detail.querySelector('pre').textContent.includes('"1,"'),'pretty event data');
  const split=el('.streamSplitter');
  split.dispatchEvent(new KeyboardEvent('keydown',{key:'ArrowDown',bubbles:true,cancelable:true}));
  check(split.getAttribute('aria-valuenow')==='50','resizable event detail');
  appendStreamEvent(state,next(225,'delta','225,'));renderStream(state);
  check(state.events[state.selected]===first && detail.textContent.includes('id-1'),'incoming events changed selected detail');
  click('.streamDetailHeader button');
  check(state.selected===-1 && el('.streamDetail').hidden,'close details clears selection');
  click('#resulttabs button:nth-child(2)');
  const input=el('.streamResult form input');
  check(el('.streamAggregateText').hidden && textContains('.streamStatus','confirm'),'aggregate requires confirmation');
  check([...el('#liveStreamPaths').options].some(option=>option.value==='$[delta].payload.chunks[0].text'),'suggestion from observed SSE JSON');
  input.value='$[delta].payload.chunks[0].text';click('.streamResult form button');
  const expected=Array.from({length:113},(_,i)=>String(2*i+1)+',').join('');
  check(el('.streamAggregateText').textContent===expected,'aggregation lost events before the visible window');
  appendStreamEvent(state,next(226,'delta','tail'));renderStream(state);
  check(el('.streamAggregateText').textContent===expected+'tail','selected aggregate did not append');
  appendStreamEvent(state,{sequence:227,eventType:'ERROR',throwable:'synthetic error'});renderStream(state);
  appendStreamEvent(state,next(228,'delta','late'));
  check(state.events.length===227 && textContains('.streamStatus','Error') && streamOutcome(state)==='流式调用异常','terminal stream state or late NEXT');
  const fresh=createStreamState({streamDefault:'Aggregate',streamPath:'$.data'});
  appendStreamEvent(fresh,{eventType:'NEXT',sequence:1,data:'{"data":9223372036854775807}'});renderStream(fresh);
  check(el('.streamAggregateText').textContent==='9223372036854775807','default aggregate view and numeric precision');
  releaseStreamResult({streamState:state});
  check(state.events.length===0 && state.paths.size===0 && el('.streamResult').state===fresh,'released state retained old payloads or cleared new view');
  releaseStreamResult({streamState:fresh});
  check(!document.querySelector('.streamResult') && !el('#configuredStreamPaths').options.length,'disposed view retains raw events');
  // Supersede one async host call before its job id arrives.
  fixture.stream=true;
  let current=true;const cancelledBefore=requests('cancelInvocation').length;
  const stale=invokeTarget({},()=>current,{}); current=false;await stale;
  check(requests('cancelInvocation').length===cancelledBefore+1 && last('cancelInvocation').job==='stream-42','stale start did not release its job');
  fixture.stream=true; current=true;
  const active=invokeTarget({},()=>current,{});
  await wait(()=>!!document.querySelector('.streamResult .streamRows button'),'live event before switching calls');
  const old=el('.streamResult').state;
  current=false;
  const replacement=createStreamState();
  appendStreamEvent(replacement,{sequence:1,eventType:'NEXT',data:'current invocation'});renderStream(replacement);
  await active;
  check(old.events.length===0 && old.paths.size===0 && el('.streamResult').state===replacement &&
    !el('.streamResult').textContent.includes('first'),'superseded live batch altered or retained the previous stream');
  releaseStreamResult({streamState:replacement});
  fixture.stream=true;fixture.quietStream=true;
  const quiet=invokeTarget({},()=>true,{},true);
  await wait(()=>!!document.querySelector('.streamStatus') && textContains('.streamStatus','Waiting') && !el('#stopstream').hidden,'waiting for first event');
  click('#stopstream');
  const ended=await quiet;
  check(ended.streamState.terminal==='CANCELLED' && !ended.streamState.events.length && streamOutcome(ended.streamState)==='已取消订阅','cancel before first event');
  fixture.quietStream=false;releaseStreamResult(ended);
  function textContains(selector,fragment){return el(selector).textContent.includes(fragment);}
}
