/** CDP 实测：WEB 连接器切换 CAS 策略 → 连接测试 → 六步状态机结果展示 */
import { spawn } from 'node:child_process';
const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9900 + Math.floor(Math.random() * 80);
const URL = 'http://127.0.0.1:28080/omni/demo/connector/index.html';
const browser = spawn(EDGE, ['--headless=new','--disable-gpu','--no-sandbox',
  `--remote-debugging-port=${PORT}`,'--user-data-dir='+`C:/Users/HP/AppData/Local/Temp/cdp_cas_${PORT}`,'about:blank'],{stdio:'ignore'});
const sleep = ms => new Promise(r=>setTimeout(r,ms));
async function getWs(){for(let i=0;i<40;i++){try{const r=await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`,{method:'PUT'});if(r.ok)return (await r.json()).webSocketDebuggerUrl;}catch(e){}await sleep(150);}throw new Error('cdp fail');}
function client(ws){const W=new WebSocket(ws);let id=0;const p=new Map();
  W.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.id&&p.has(m.id)){p.get(m.id)(m.result);p.delete(m.id);}});
  return {ready:new Promise((res,rej)=>{W.addEventListener('open',res,{once:true});W.addEventListener('error',rej,{once:true});}),
    send(method,params={}){return new Promise(res=>{const i=++id;p.set(i,res);W.send(JSON.stringify({id:i,method,params}));});},close(){W.close();}};}
async function ev(c,expression){const r=await c.send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)return {__error:r.exceptionDetails.exception?.description};return r.result?.value;}
try{
  await sleep(600);
  const token=(await fetch('http://127.0.0.1:28080/omni/auth/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({username:'admin',password:'admin123'})}).then(r=>r.json())).token;
  const c=client(await getWs());await c.ready;
  await c.send('Runtime.enable');await c.send('Page.enable');await c.send('Network.enable');
  await c.send('Network.setCookie',{name:'omniToken',value:token,domain:'127.0.0.1',path:'/'});
  await c.send('Page.navigate',{url:URL});await sleep(2600);
  await ev(c,`(()=>{localStorage.setItem('omni.auth.token',${JSON.stringify(token)});return 1;})()`);
  // 新增 WEB 连接器
  await ev(c,`(()=>{document.getElementById('cnAddBtn')?.click();return 1;})()`);await sleep(700);
  // 确认 CAS 策略出现在下拉
  const opts = await ev(c,`(()=>{var s=document.querySelector('#modalFormGrid [data-field="authStrategy"]');return s?Array.from(s.options).map(o=>o.value):null;})()`);
  console.log('策略下拉:', JSON.stringify(opts));
  console.log('包含 cas:', opts && opts.indexOf('cas')>=0 ? 'YES':'NO');
  // 切到 CAS 策略
  await ev(c,`(()=>{var s=document.querySelector('#modalFormGrid [data-field="authStrategy"]');if(s){s.value='cas';s.dispatchEvent(new Event('change',{bubbles:true}));}return s?s.value:null;})()`);await sleep(500);
  // 确认 CAS 字段渲染
  const fields = await ev(c,`(()=>{return Array.from(document.querySelectorAll('#modalFormGrid [data-field]')).map(e=>e.getAttribute('data-field'));})()`);
  console.log('CAS 字段:', JSON.stringify(fields));
  // 填 demo 登录地址（触发演示模式），点连接测试
  await ev(c,`(()=>{function s(k,v){var e=document.querySelector('#modalFormGrid [data-field="'+k+'"]');if(e){e.value=v;e.dispatchEvent(new Event('input',{bubbles:true}));}}s('casLoginUrl','demo');return 1;})()`);
  await ev(c,`(()=>{document.getElementById('modalTestBtn')?.click();return 1;})()`);
  await sleep(3500);
  // 读取结果
  const result = await ev(c,`(()=>{var t=document.getElementById('modalResultTitle');var x=document.getElementById('modalResultText');var box=document.getElementById('modalResult');return {title:t?t.textContent:null,cls:box?box.className:null,text:x?x.textContent:null};})()`);
  console.log('结果标题:', result.title);
  console.log('结果样式:', result.cls);
  console.log('结果正文:\n' + (result.text||'').split('\n').slice(0,14).join('\n'));
  const pass = result.title && result.title.indexOf('通过')>=0 && result.text && result.text.indexOf('六步握手')>=0;
  console.log('CAS 浏览器实测:', pass ? 'PASS':'FAIL');
  c.close();
}catch(e){console.error('ERROR', e.message);}
finally{browser.kill('SIGKILL');}
