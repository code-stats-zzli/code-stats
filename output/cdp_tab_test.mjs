/**
 * 在真实 face/index.html 中点击指定 tab 并验证渲染
 * 用法: node cdp_tab_test.mjs <tabId> [--wait=ms] [--probe=<js>]
 */
import { spawn } from 'node:child_process';

const args = process.argv.slice(2);
const tabId = args.find(a => !a.startsWith('--')) || 'code';
const waitArg = args.find(a => a.startsWith('--wait='));
const probeArg = args.find(a => a.startsWith('--probe='));
const waitMs = waitArg ? parseInt(waitArg.slice(7), 10) : 3000;
const probeJs = probeArg ? probeArg.slice(8) : null;

const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9400 + Math.floor(Math.random() * 100);
const browser = spawn(EDGE, [
  '--headless=new', '--disable-gpu', '--no-sandbox',
  `--remote-debugging-port=${PORT}`,
  '--user-data-dir=' + `C:/Users/HP/AppData/Local/Temp/cdptab_${PORT}`,
  'about:blank'
], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function cdp() {
  let wsUrl;
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' });
      if (r.ok) { wsUrl = (await r.json()).webSocketDebuggerUrl; break; }
    } catch (e) {}
    await sleep(150);
  }
  if (!wsUrl) throw new Error('CDP 连接失败');
  const ws = new WebSocket(wsUrl);
  let id = 0; const pending = new Map(); const events = [];
  ws.addEventListener('message', ev => {
    const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.reject(new Error(JSON.stringify(m.error))) : p.resolve(m.result); }
    else if (m.method) events.push(m);
  });
  await new Promise((res, rej) => { ws.addEventListener('open', res, { once: true }); ws.addEventListener('error', rej, { once: true }); });
  return {
    events,
    send(method, params = {}) { return new Promise((resolve, reject) => { const myId = ++id; pending.set(myId, { resolve, reject }); ws.send(JSON.stringify({ id: myId, method, params })); }); },
    close() { ws.close(); }
  };
}

try {
  await sleep(600);
  const c = await cdp();
  await c.send('Runtime.enable'); await c.send('Page.enable'); await c.send('Log.enable');
  await c.send('Page.navigate', { url: 'http://127.0.0.1:28081/omni/face/index.html' });
  await sleep(2500);
  // 点击指定 tab
  const clickResult = await c.send('Runtime.evaluate', {
    expression: `(function(){var btns=document.querySelectorAll('.face-tab');var t=[].find.call(btns,function(b){return b.getAttribute('key')==='${tabId}';});if(!t)return 'TAB_NOT_FOUND';t.click();return 'CLICKED';})()`,
    returnByValue: true
  });
  await sleep(waitMs);
  const errors = [];
  for (const e of c.events) {
    if (e.method === 'Runtime.exceptionThrown') errors.push(e.params.exceptionDetails?.text + ' ' + (e.params.exceptionDetails?.exception?.description || ''));
    if (e.method === 'Log.entryAdded' && e.params.entry.level === 'error' && !e.params.entry.text.includes('favicon')) errors.push(e.params.entry.text);
    if (e.method === 'Runtime.consoleAPICalled' && e.params.type === 'error') errors.push((e.params.args || []).map(a => a.value ?? a.description ?? '').join(' '));
  }
  const hostInfo = await c.send('Runtime.evaluate', {
    expression: `(function(){var h=document.querySelector('#face-host');return JSON.stringify({tab:'${tabId}',click:'${clickResult.result.value}',hostLen:h?h.innerHTML.length:0,text:h?h.innerText.slice(0,180):''});})()`,
    returnByValue: true
  });
  let probe = null;
  if (probeJs) {
    const r = await c.send('Runtime.evaluate', { expression: probeJs, returnByValue: true, awaitPromise: true });
    probe = r.result?.value ?? r.result?.description ?? null;
  }
  console.log(JSON.stringify({ ...JSON.parse(hostInfo.result.value || '{}'), errors: errors.slice(0, 8), probe }, null, 2));
  c.close();
} catch (e) {
  console.error(JSON.stringify({ error: String(e) }));
  process.exitCode = 1;
} finally { browser.kill(); }
