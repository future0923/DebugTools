'use strict';

// Match ResultTabbedPane: simple values are the Java printable text, including booleans and longs.
function scalarResultJson({resultClassType, printResult}) {
  const text = resultClassType === 'NULL' ? 'Null' : resultClassType === 'VOID' ? 'Void' : printResult;
  return JSON.stringify({result:text}, null, 4);
}

function failedResult(result) {
  return result.resultFlag == null ? !!result.throwable : result.resultFlag === 0;
}

function directResultPages(result) {
  if (failedResult(result)) return ['Console','Debug'];
  const pages = ['ToString','JSON'];
  if ((result.offsetPath || ['SIMPLE','OBJECT'].includes(result.resultClassType))
       && !['VOID','NULL'].includes(result.resultClassType)) pages.push('Debug');
  if (result.traceOffsetPath) pages.push('Trace');
  return pages;
}
