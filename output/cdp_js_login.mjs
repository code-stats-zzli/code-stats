/** CDP 实测：登录接口 JS 探测 + 交叉验证 前端展示 */
import { spawn } from 'node:child_process';
const EDGE = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const PORT = 9800 + Math.floor(Math.random() * 90);
const URL = 'http://127.0.0.1:28080/omni/demo/connector/index.html';
const browser = spawn(EDGE, ['--headless=new', '--disable-gpu', '--no-sandbox',
  `--remote-debugging-port=${PORT}`, '--user-data-dir=' + `C:/Users/HP/AppData/Local/Temp/cdp_jsl_${PORT}`, 'about:blank'], { stdio: 'ignore' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function getWs() { for (let i=0;i<40;i++){ try{ const r=await fetch(`http://127.0.0.1:${PORT}/json/new?about:blank`,{method:'PUT'}); if(r.ok) return (await r.json()).webSocketDebuggerUrl; }catch(e){} await sleep(150);} throw new Error('cdp fail'); }
function client(ws){ const W=new WebSocket(ws); let id=0; const p=new Map(); const evs=[];
  W.addEventListener('message',e=>{const m=JSON.parse(e.data); if(m.id&&p.has(m.id)){p.get(m.id)(m.result);p.delete(m.id);} else if(m.method) evs.push(m);});
  return { ready:new Promise((res,rej)=>{W.addEventListener('open',res,{once:true});W.addEventListener('error',rej,{once:true});}),
    send(method,params={}){return new Promise(res=>{const i=++id;p.set(i,res);W.send(JSON.stringify({id:i,method,params}));});}, evs, close(){W.close();} };
}
async function ev(c,expression){ const r=await c.send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true}); if(r.exceptionDetails) return {__error:r.exceptionDetails.exception?.description}; return r.result?.value; }
try {
  await sleep(600);
  const token=(await fetch('http://127.0.0.1:28080/omni/auth/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({username:'admin',password:'admin123'})}).then(r=>r.json())).token;
  const c=client(await getWs()); await c.ready;
  await c.send('Runtime.enable'); await c.send('Page.enable'); await c.send('Network.enable');
  await c.send('Network.setCookie',{name:'omniToken',value:token,domain:'127.0.0.1',path:'/'});
  await c.send('Page.navigate',{url:URL}); await sleep(2600);
  await ev(c,`(()=>{localStorage.setItem('omni.auth.token',${JSON.stringify(token)});return 1;})()`);
  await ev(c,`(()=>{document.getElementById('cnAddBtn')?.click();return 1;})()`); await sleep(700);
  // 不填 loginUrl，只填首页/主机/端口，纯靠探测
  await ev(c,`(()=>{function s(k,v){var e=document.querySelector('#modalFormGrid [data-field="'+k+'"]');if(e){e.value=v;e.dispatchEvent(new Event('input',{bubbles:true}));}}s('ip','127.0.0.1');s('port','28080');s('homeUrl','http://127.0.0.1:28080/omni/login/index.html');return 1;})()`);
  await ev(c,`(()=>{var cb=document.getElementById('modalInteractive');if(cb&&!cb.checked)cb.click();document.getElementById('modalDetectBtn')?.click();return 1;})()`);
  await sleep(4000);
  const r = await ev(c,`(()=>{var it=document.querySelector('#modalDetectView .cn-iv');if(!it)return {err:'no iv'};
    var fs=Array.from(it.querySelectorAll('.cn-iv-finding')).map(f=>f.innerText.replace(/\\n/g,' | '));
    return {summary:(it.querySelector('.cn-iv-sum')?.textContent||''), loginFinding:fs.find(t=>/^登录接口 \\|/.test(t))||fs.find(t=>/登录接口 \\|/.test(t))||null,
      jsStep: Array.from(it.querySelectorAll('.cn-iv-step')).map(s=>s.innerText.replace(/\\n/g,' | ')).find(t=>/页面 JS 真实交互/.test(t))||null,
      allFindings: fs};})()`);
  console.log(JSON.stringify(r,null,2));
  c.close();
} catch(e){ console.error(JSON.stringify({error:String(e)})); process.exitCode=1; }
finally { browser.kill(); }
