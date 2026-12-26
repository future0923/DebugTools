// Node 18+, Chrome/Chromium. Run node tests/web/test.mjs or set CHROMIUM_BIN.
import { access, cp, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { constants } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, delimiter } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';

const exec = promisify(execFile);
const here = dirname(fileURLToPath(import.meta.url));

async function browserPath() {
  const paths = process.env.CHROMIUM_BIN ? [process.env.CHROMIUM_BIN] : [
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/Applications/Chromium.app/Contents/MacOS/Chromium',
    ...['chromium', 'chromium-browser', 'google-chrome', 'chrome.exe'].flatMap(name =>
      (process.env.PATH || '').split(delimiter).map(dir => join(dir,name))),
  ];
  for (const path of paths) {
    try { await access(path, constants.X_OK); return path; } catch { /* check next installed browser */ }
  }
  throw new Error('Chrome/Chromium is required. Set CHROMIUM_BIN to its executable.');
}

const chrome = await browserPath();
const temp = await mkdtemp(join(tmpdir(), 'debugtools-web-'));
try {
  const site = join(temp,'web');
  await cp(process.env.DEBUGTOOLS_TEST_WEB_ROOT || join(here,'../../web'),site,{recursive:true});
  for (const name of ['host.js','regression.js','stream-cases.js','completion-cases.js']) await cp(join(here,name),join(site,name));
  const htmlPath = join(site,'dialog.html');
  const html = await readFile(htmlPath,'utf8');
  const hostHtml = html.replace('<head>', '<head><script src="host.js"></script>');
  await writeFile(htmlPath,hostHtml.replace('</body>','<script src="stream-cases.js"></script><script src="regression.js"></script></body>'));
  await writeFile(join(site,'field-completion.html'),hostHtml.replace('</body>','<script src="completion-cases.js"></script></body>'));

  const scenarios = [
    ['workbench',395,'dark'], ['workbench',1180,'light'],
    ['field-completion',395,'dark'], ['field-completion',880,'light'], ['empty-workbench',395,'dark'], ['invoke-dialog',880,'light'], ['reload-dialog',395,'light'], ['reload-dialog',880,'dark'],
  ];
  const wrapper = join(site,'test-frame.html');
  // Keep the frame visible as each new document runs, with a fresh simulated host and the specified viewport.
  await writeFile(wrapper, `<!doctype html><meta charset="utf-8"><style>*{margin:0;border:0}</style>
    <iframe height="720"></iframe><script>
    const cases=${JSON.stringify(scenarios)}, frame=document.querySelector('iframe'); let index=0;
    function next() {
      const [mode,width,theme]=cases[index]; frame.width=width;
      const completion=mode==='field-completion';
      frame.src=(completion?'field-completion.html?':'dialog.html?')+
        new URLSearchParams({mode:completion?'invoke-dialog':mode,width,theme});
    }
    addEventListener('message',e=>{
      if(e.source!==frame.contentWindow || typeof e.data!=='string')return;
      const out=document.createElement('output');out.dataset.index=index;out.textContent=e.data;document.body.append(out);
      if(++index<cases.length)next();
    });next();</script>`);
  let stdout;
  try {
    ({stdout} = await exec(chrome, [
      '--headless=new','--disable-gpu','--disable-background-networking','--disable-sync',
      '--no-first-run','--no-default-browser-check','--disable-extensions',
      '--force-device-scale-factor=1','--hide-scrollbars',
      '--user-data-dir='+join(temp,'profile'),'--window-size=1220,780',
      '--virtual-time-budget=84000','--dump-dom',pathToFileURL(wrapper).href,
    ],{timeout:60000,maxBuffer:4*1024*1024}));
  } catch (error) {
    // On headless macOS Chrome can time out shutting down after it has already emitted the final DOM.
    if (process.platform!=='darwin' || !error.stderr?.includes('Teardown watchdog expired') || !error.stdout?.includes('</html>')) throw error;
    console.warn('Chromium printed its final DOM before the macOS shutdown watchdog fired. Checking each scenario result.');
    stdout=error.stdout;
  }
  for (const [index,[mode,width,theme]] of scenarios.entries()) {
    const encoded = new RegExp('<output data-index="'+index+'">([A-Za-z0-9+/=]+)</output>').exec(stdout)?.[1];
    if (!encoded) throw new Error(mode+' '+width+'px: browser exited without a test result');
    const result = JSON.parse(Buffer.from(encoded,'base64').toString());
    if (result.error) throw new Error(mode+' '+theme+' at '+width+'px: '+result.error);
    console.log(mode+' '+theme+' at '+width+'px: '+result.passed.join(', '));
  }
} finally { await rm(temp,{recursive:true,force:true}); }
