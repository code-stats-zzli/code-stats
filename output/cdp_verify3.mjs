/** CDP 实测三点改动：默认用户名 / 登录接口交叉验证展示 / 无凭证连接测试提示 */
import { spawn } from 'node:child_process';
import { writeFileSync } from 'node:fs';

const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9600 + Math.floor(Math.random() * 90);
const URL = 'http://127.0.0.1:28080/omni/demo/connector/index.html';

const browser = spawn(EDGE, [
  '--headless=new', '--disable-gpu', '--no-sandbox',
  `--remote-debugging-port=${PORT}`,
  '--user-data-dir=' + `C:/Users/HP/AppData/Local/Temp/cdp_v3_${PORT}`,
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
  const loginResp = await fetch('http://127.0.0.1:28080/omni/auth/api/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'admin123' })
  }).then(r => r.json());
  const token = loginResp.token || loginResp.data?.token || '';
  const c = client(await getWsUrl());
  await c.ready;
  await c.send('Runtime.enable'); await c.send('Page.enable'); await c.send('Log.enable');
  await c.send('Network.enable');
  c.events.push = function(e){ if(e.method==='Network.responseReceived' && e.params.response.status>=500) console.error('HTTP500', e.params.response.url, e.params.response.status); return Array.prototype.push.call(this,e); }.bind(c.events);
  // 用 cookie 注入登录态（服务端同时接受 cookie），避免 setExtraHTTPHeaders 污染跨域字体请求
  await c.send('Network.setCookie', { name: 'omniToken', value: token, domain: '127.0.0.1', path: '/' });
  await c.send('Page.navigate', { url: URL });
  await sleep(2800);
  // 同步写入 localStorage，供前端 Auth.apiFetch 使用
  const navState = await ev(c, `(() => { localStorage.setItem('omni.auth.token', ${JSON.stringify(token)}); localStorage.setItem('omni.auth.tokenName','omniToken'); localStorage.setItem('omni.auth.mode','token'); return {url:location.href, title:document.title, bodyLen:document.body.innerText.length, hasBtn:!!document.getElementById('cnAddBtn')}; })()`);
  console.error('NAV_STATE', JSON.stringify(navState));

  // 直接打开新增弹窗（connector 独立页）
  await ev(c, `(() => { var a=document.getElementById('cnAddBtn'); if(a){a.click();return true;} return false; })()`);
  await sleep(800);

  // ===== 验证1：默认用户名（form-cookie 策略下 username 字段非空）=====
  const defaultUser = await ev(c, `(() => {
    var u=document.querySelector('#modalFormGrid [data-field="username"]');
    var a=document.querySelector('#modalFormGrid [data-field="authStrategy"]');
    return { strategy: a?a.value:null, username: u?u.value:null };
  })()`);

  // ===== 验证2：登录接口交叉验证展示（冲突场景）=====
  await ev(c, `(() => {
    function set(k,v){var e=document.querySelector('#modalFormGrid [data-field="'+k+'"]');if(e){e.value=v;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}}
    set('ip','127.0.0.1'); set('port','28080');
    set('homeUrl','http://127.0.0.1:28080/omni/login/index.html');
    var a=document.querySelector('#modalFormGrid [data-field="authStrategy"]');
    if(a){a.value='form-cookie';a.dispatchEvent(new Event('change',{bubbles:true}));}
    return true;
  })()`);
  await sleep(300);
  // 填一个冲突的登录接口（先确保在策略字段渲染后再设值）
  await ev(c, `(() => { var e=document.querySelector('#modalFormGrid [data-field="loginUrl"]'); if(e){e.value='/wrong/login';e.dispatchEvent(new Event('input',{bubbles:true}));} return !!e; })()`);
  // 确保交互勾选
  await ev(c, `(() => { var cb=document.getElementById('modalInteractive'); if(cb&&!cb.checked)cb.click(); return cb?cb.checked:null; })()`);
  await ev(c, `(() => { var b=document.getElementById('modalDetectBtn'); if(b)b.click(); return !!b; })()`);
  await sleep(3500);
  const crossView = await ev(c, `(() => {
    var it=document.querySelector('#modalDetectView .cn-iv'); if(!it) return {err:'no iv'};
    var findings=Array.from(it.querySelectorAll('.cn-iv-finding')).map(f=>({text:f.innerText.replace(/\\n/g,' | '),src:(f.querySelector('.cn-iv-fsrc')||{}).textContent}));
    var loginFinding=findings.find(f=>/登录接口/.test(f.text)&&!/探测值/.test(f.text));
    return {
      summary:(it.querySelector('.cn-iv-sum')?.textContent||''),
      loginFinding: loginFinding||null,
      loginProbed: findings.find(f=>/探测值/.test(f.text))||null,
      conflictStep: Array.from(it.querySelectorAll('.cn-iv-step')).map(s=>s.innerText.replace(/\\n/g,' | ')).find(t=>/不一致|核对/.test(t))||null,
      missing: Array.from(it.querySelectorAll('.cn-iv-missing li')).map(li=>li.textContent).filter(t=>/不一致/.test(t))
    };
  })()`);

  // ===== 验证3：无凭证连接测试（清空密码，点连接测试）=====
  await ev(c, `(() => { var p=document.querySelector('#modalFormGrid [data-field="password"]'); if(p){p.value='';p.dispatchEvent(new Event('input',{bubbles:true}));} var u=document.querySelector('#modalFormGrid [data-field="username"]'); if(u){u.value='';u.dispatchEvent(new Event('input',{bubbles:true}));} return true; })()`);
  await ev(c, `(() => { var b=document.getElementById('modalTestBtn'); if(b)b.click(); return !!b; })()`);
  await sleep(1200);
  const noCredView = await ev(c, `(() => {
    var box=document.getElementById('modalResult'); if(!box||box.hidden) return {err:'no result'};
    return { title: document.getElementById('modalResultTitle')?.textContent,
             text: document.getElementById('modalResultText')?.textContent,
             isErr: box.className.indexOf('err')>=0 };
  })()`);

  const errors = c.events.filter(e => e.method === 'Runtime.exceptionThrown' || (e.method === 'Log.entryAdded' && e.params.entry.level === 'error')).map(e => e.params.exceptionDetails?.exception?.description || e.params.entry?.text).slice(0, 8);

  console.log(JSON.stringify({ defaultUser, crossView, noCredView, errors }, null, 2));
  c.close();
} catch (e) {
  console.error(JSON.stringify({ error: String(e) }));
  process.exitCode = 1;
} finally {
  browser.kill();
}
