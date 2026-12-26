'use strict';

function displayType(type) {
  return javaType(type).replace(/(?:\b[a-z_][\w$]*\.)+(?=[A-Z_$])/g,'');
}

function methodSignature(owner, name, parameters, returnType) {
  const result = returnType ? ': '+displayType(returnType) : '';
  return owner+'#'+name+'('+parameters.map(displayType).join(', ')+')'+result;
}

function updateSignatureField() {
  const menu = $('signature'), field = $('signatureText'), option = menu.selectedOptions[0];
  const needsSelection = methods.length > 1 || (methods.length === 1 && menu.value === '');
  menu.hidden = isDeploy() || !needsSelection;
  field.hidden = isDeploy() || needsSelection;
  field.value = option?.text || '';
  if (!field.hidden && document.activeElement !== field) field.scrollLeft = field.scrollWidth;
  field.title = menu.title = option?.title || '';
}

function updateRequestMarks() {
  const marks = {Param:$('params').value.trim(), Script:$('script').value.trim(),
    'XXL-JOB':$('job').value.trim(), Trace:$('trace').checked, Stream:$('streamDefault').value === 'Aggregate' || $('streamPath').value !== '$'};
  for (const mark of $('requesttabs').querySelectorAll('.tabmark')) {
    const name = mark.dataset.tab;
    if (name !== 'Header') mark.textContent = marks[name] ? '●' : '';
  }
  requestConfig.markHeaders();
}

function bindMethodLayout() {
  const signature = $('signatureText');
  new ResizeObserver(() => {
    if (!signature.hidden && document.activeElement !== signature) signature.scrollLeft = signature.scrollWidth;
  }).observe(signature);
  $('panes').addEventListener('input', e => {if (e.target.id !== 'params') updateRequestMarks();});
  const split = $('splitter');
  function setShare(percent) {
    const share = Math.max(5, Math.min(95, Math.round(percent)));
    $('workspace').style.setProperty('--request-share',String(share));
    split.setAttribute('aria-valuenow',String(share));
  }
  split.onpointerdown = e => { if (e.button === 0) split.setPointerCapture(e.pointerId); };
  split.onpointermove = e => {
    if (!split.hasPointerCapture(e.pointerId)) return;
    const bottom = $('response').getBoundingClientRect().bottom;
    if (isDeploy()) $('response').style.setProperty('--result-height',Math.max(68,bottom-e.clientY)+'px');
    else {
      const top = $('methodRequest').getBoundingClientRect().top;
      setShare((e.clientY-top)/(bottom-top)*100);
    }
  };
  split.onkeydown = e => {
    if (isDeploy() || !['ArrowUp','ArrowDown'].includes(e.key)) return;
    e.preventDefault();
    setShare(Number(split.getAttribute('aria-valuenow'))+(e.key==='ArrowUp' ? -5 : 5));
  };
}
