/**
 * 通用 CDP 验证脚本（Node 22 原生 WebSocket，无需 playwright 包）
 * 用法:
 *   node cdp_verify.mjs <url> [--wait=ms] [--eval=<js>] [--shot=<path>]
 *
 * 输出: JSON { title, textLen, htmlLen, consoleErrors, consoleLogs, evalResult, keyElements }
 */
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const args = process.argv.slice(2);
const url = args.find(a => !a.startsWith('--')) || 'http://127.0.0.1:28081/omni/face/index.html';
const waitArg = args.find(a => a.startsWith('--wait='));
const evalArg = args.find(a => a.startsWith('--eval='));
const shotArg = args.find(a => a.startsWith('--shot='));
const waitMs = waitArg ? parseInt(waitArg.slice(7), 10) : 2500;
const evalJs = evalArg ? evalArg.slice(7) : null;
const shotPath = shotArg ? shotArg.slice(6) : null;

const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9333 + Math.floor(Math.random() * 100);

const browser = spawn(EDGE, [
  '--headless=new', '--disable-gpu', '--no-sandbox',
  `--remote-debugging-port=${PORT}`,
  '--user-data-dir=' + `C:/Users/HP/AppData/Local/Temp/cdp_${PORT}`,
  'about:blank'
], { stdio: 'ignore' });

const sleep = ms => new Promise(r => setTimeout(r, ms));

async function getWsUrl() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' });
      if (r.ok) {
        const t = await r.json();
        return t.webSocketDebuggerUrl;
      }
    } catch (e) { /* retry */ }
    await sleep(150);
  }
  throw new Error('无法连接 CDP');
}

function cdpClient(wsUrl) {
  const ws = new WebSocket(wsUrl);
  let id = 0;
  const pending = new Map();
  const events = [];
  ws.addEventListener('message', ev => {
    const msg = JSON.parse(ev.data);
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id);
      pending.delete(msg.id);
      if (msg.error) reject(new Error(JSON.stringify(msg.error)));
      else resolve(msg.result);
    } else if (msg.method) {
      events.push(msg);
    }
  });
  const ready = new Promise((res, rej) => {
    ws.addEventListener('open', res, { once: true });
    ws.addEventListener('error', rej, { once: true });
  });
  return {
    ready,
    send(method, params = {}) {
      return new Promise((resolve, reject) => {
        const myId = ++id;
        pending.set(myId, { resolve, reject });
        ws.send(JSON.stringify({ id: myId, method, params }));
      });
    },
    events,
    close() { ws.close(); }
  };
}

try {
  await sleep(600);
  const wsUrl = await getWsUrl();
  const c = cdpClient(wsUrl);
  await c.ready;
  await c.send('Runtime.enable');
  await c.send('Page.enable');
  await c.send('Log.enable');
  await c.send('Page.navigate', { url });
  await sleep(waitMs);

  const errors = [];
  const logs = [];
  for (const e of c.events) {
    if (e.method === 'Runtime.exceptionThrown') {
      errors.push(e.params.exceptionDetails?.text + ' ' + (e.params.exceptionDetails?.exception?.description || ''));
    }
    if (e.method === 'Log.entryAdded' && e.params.entry.level === 'error') {
      errors.push(e.params.entry.text);
    }
    if (e.method === 'Runtime.consoleAPICalled') {
      const text = (e.params.args || []).map(a => a.value ?? a.description ?? '').join(' ');
      if (e.params.type === 'error') errors.push(text);
      else logs.push(text);
    }
  }

  let evalResult = null;
  if (evalJs) {
    const r = await c.send('Runtime.evaluate', { expression: evalJs, returnByValue: true, awaitPromise: true });
    evalResult = r.result?.value ?? r.result?.description ?? null;
  }

  const bodyInfo = await c.send('Runtime.evaluate', {
    expression: `JSON.stringify({title:document.title, textLen:(document.body.innerText||'').length, htmlLen:document.documentElement.outerHTML.length})`,
    returnByValue: true
  });
  const info = JSON.parse(bodyInfo.result.value || '{}');

  if (shotPath) {
    const shot = await c.send('Page.captureScreenshot', { format: 'png' });
    writeFileSync(shotPath, Buffer.from(shot.data, 'base64'));
  }

  console.log(JSON.stringify({
    url, ...info,
    consoleErrors: errors.slice(0, 20),
    consoleLogs: logs.slice(0, 10),
    evalResult
  }, null, 2));
  c.close();
} catch (e) {
  console.error(JSON.stringify({ error: String(e) }));
  process.exitCode = 1;
} finally {
  browser.kill();
}
