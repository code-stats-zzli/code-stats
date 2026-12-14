/** CDP 实测：连接器弹窗 - 交互式智能探测 UI 渲染 */
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9500 + Math.floor(Math.random() * 90);
const URL = 'http://127.0.0.1:28080/omni/demo/index.html';

const browser = spawn(EDGE, [
  '--headless=new', '--disable-gpu', '--no-sandbox',
  `--remote-debugging-port=${PORT}`,
  '--user-data-dir=' + `C:/Users/HP/AppData/Local/Temp/cdp_id_${PORT}`,
  'about:blank'
], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));

async function getWsUrl() {
  for (let i = 0; i < 40; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`, { method: 'PUT' });
      if (r.ok) return (await r.json()).webSocketDebuggerUrl;
    } catch (e) {}
    await sleep(150);
  }
  throw new Error('CDP 连接失败');
}
function client(wsUrl) {
  const ws = new WebSocket(wsUrl);
  let id = 0; const pending = new Map(); const events = [];
  ws.addEventListener('message', ev => {
    const m = JSON.parse(ev.data);
    if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.reject(new Error(JSON.stringify(m.error))) : p.resolve(m.result); }
    else if (m.method) events.push(m);
  });
  return {
    ready: new Promise((res, rej) => { ws.addEventListener('open', res, { once: true }); ws.addEventListener('error', rej, { once: true }); }),
    send(method, params = {}) { return new Promise((resolve, reject) => { const myId = ++id; pending.set(myId, { resolve, reject }); ws.send(JSON.stringify({ id: myId, method, params })); }); },
    events, close() { ws.close(); }
  };
}
async function ev(c, expression) {
  const r = await c.send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true });
  if (r.exceptionDetails) return { __error: r.exceptionDetails.exception?.description || r.exceptionDetails.text };
  return r.result?.value;
}

try {
  await sleep(600);
  // 先登录拿 token
  const loginResp = await fetch('http://127.0.0.1:28080/omni/auth/api/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin123' })
  }).then(r => r.json());
  const token = loginResp.token || '';
  const c = client(await getWsUrl());
  await c.ready;
  await c.send('Runtime.enable'); await c.send('Page.enable'); await c.send('Log.enable');
  await c.send('Network.enable');
  await c.send('Network.setCookie', { name: 'omniToken', value: token, domain: '127.0.0.1', path: '/' });
  await c.send('Page.navigate', { url: URL });
  await sleep(2500);

  // 1) 打开新增弹窗（切到连接器 tab 再点新增）
  const opened = await ev(c, `(() => {
    // 尝试点击顶部“连接器”tab
    var tabs = Array.from(document.querySelectorAll('*')).filter(e => e.children.length===0 && /连接器/.test(e.textContent||''));
    var tab = tabs[0]; if (tab) tab.click();
    return { tabFound: !!tab, tabText: tab ? tab.textContent.trim() : '' };
  })()`);
  await sleep(700);
  const opened2 = await ev(c, `(() => {
    var add = document.getElementById('cnAddBtn');
    if (add) { add.click(); return { clicked:true }; }
    return { clicked:false };
  })()`);
  await sleep(700);

  // 2) 确认弹窗与勾选框存在、默认勾选
  const modalState = await ev(c, `(() => {
    var m = document.getElementById('cnAddModal');
    var cb = document.getElementById('modalInteractive');
    return { modalVisible: m && !m.hidden, cbExists: !!cb, cbChecked: cb ? cb.checked : null };
  })()`);

  // 3) 填写 WEB 字段：通过 DOM 直接设值（ 존재하는 data-field 为准）
  const fields = await ev(c, `(() => {
    var g = document.getElementById('modalFormGrid');
    var els = Array.from(g.querySelectorAll('[data-field]'));
    return els.map(e => e.getAttribute('data-field'));
  })()`);

  // 设值并触发 input/change
  const setVal = await ev(c, `(() => {
    function set(k, v){ var e=document.querySelector('#modalFormGrid [data-field="'+k+'"]'); if(e){ e.value=v; e.dispatchEvent(new Event('input',{bubbles:true})); e.dispatchEvent(new Event('change',{bubbles:true})); return true;} return false; }
    var r={};
    r.ip=set('ip','127.0.0.1');
    r.port=set('port','28080');
    r.homeUrl=set('homeUrl','http://127.0.0.1:28080/omni/login/index.html');
    // 切换授权策略为 form-cookie（若有下拉）
    var a=document.querySelector('#modalFormGrid [data-field="authStrategy"]');
    if(a){ a.value='form-cookie'; a.dispatchEvent(new Event('change',{bubbles:true})); r.auth=true; }
    return r;
  })()`);
  await sleep(400);

  // 4) 勾选交互（确保勾选），点击智能探测
  await ev(c, `(() => { var cb=document.getElementById('modalInteractive'); if(cb && !cb.checked) cb.click(); return true; })()`);
  await ev(c, `(() => { var b=document.getElementById('modalDetectBtn'); if(b) b.click(); return !!b; })()`);
  await sleep(3000);

  // 5) 读取探测结果区
  const result = await ev(c, `(() => {
    var box=document.getElementById('modalDetectView');
    if(!box) return {err:'no box'};
    var it=box.querySelector('.cn-iv');
    return {
      detectVisible: !box.hidden,
      boxHeight: box.getBoundingClientRect().height,
      hasInteractiveView: !!it,
      summary: it ? (it.querySelector('.cn-iv-sum')?.textContent||'') : '',
      confidence: it ? (it.querySelector('.cn-iv-conf')?.textContent||'') : '',
      findings: it ? Array.from(it.querySelectorAll('.cn-iv-finding')).map(f=>f.innerText.replace(/\\n/g,' | ')) : [],
      steps: it ? Array.from(it.querySelectorAll('.cn-iv-step')).map(s=>s.innerText.replace(/\\n/g,' | ')) : [],
      login: it ? (it.querySelector('.cn-iv-login')?.innerText.replace(/\\n/g,' | ')||'') : '',
      missing: it ? Array.from(it.querySelectorAll('.cn-iv-missing li')).map(li=>li.textContent) : [],
      head: (box.querySelector('.cn-detect-head')?.innerText||'')
    };
  })()`);

  const errors = c.events.filter(e => e.method === 'Runtime.exceptionThrown' || (e.method === 'Log.entryAdded' && e.params.entry.level === 'error')).map(e => e.params.exceptionDetails?.exception?.description || e.params.entry?.text).slice(0, 10);

  const shot = await c.send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: true });
  writeFileSync('D:/work/git/omni-dev/output/interactive_detect.png', Buffer.from(shot.data, 'base64'));

  console.log(JSON.stringify({ opened, opened2, modalState, fields, setVal, result, errors }, null, 2));
  c.close();
} catch (e) {
  console.error(JSON.stringify({ error: String(e) }));
  process.exitCode = 1;
} finally {
  browser.kill();
}
