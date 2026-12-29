// 无头浏览器冒烟检查：用 CDP 打开构建产物，模拟同意协议并切换四个 Tab，收集控制台错误。
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import { spawn } from 'node:child_process';

const DIST = path.resolve(process.argv[2] || 'dist');
const CHROME = process.argv[3] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const PORT = 4179, CDP = 9339;
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml', '.json': 'application/json' };

const server = http.createServer((req, res) => {
  const u = decodeURIComponent(req.url.split('?')[0]);
  let f = path.join(DIST, u === '/' ? 'index.html' : u);
  if (!f.startsWith(DIST) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { res.writeHead(404); res.end('nf'); return; }
  res.writeHead(200, { 'content-type': MIME[path.extname(f)] || 'application/octet-stream' });
  fs.createReadStream(f).pipe(res);
});
await new Promise((r) => server.listen(PORT, '127.0.0.1', r));

const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'campus-smoke-'));
const chrome = spawn(CHROME, ['--headless=new', '--disable-gpu', '--no-sandbox', `--remote-debugging-port=${CDP}`, `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let list;
for (let i = 0; i < 50; i++) {
  try { list = await (await fetch(`http://127.0.0.1:${CDP}/json/list`)).json(); if (list.some((t) => t.type === 'page')) break; } catch {}
  await sleep(200);
}
const page = list.find((t) => t.type === 'page');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((r) => ws.addEventListener('open', r));
let id = 0; const pending = new Map(); const errors = [];
ws.addEventListener('message', (ev) => {
  const m = JSON.parse(ev.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); }
  if (m.method === 'Runtime.exceptionThrown') errors.push('EXC: ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text));
  if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') errors.push('CONSOLE: ' + m.params.args.map((a) => a.value ?? a.description).join(' '));
});
const send = (method, params = {}) => new Promise((r) => { const i = ++id; pending.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });
const evaluate = async (expression) => (await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true })).result?.result?.value;

await send('Runtime.enable'); await send('Page.enable');
await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
await send('Page.navigate', { url: `http://127.0.0.1:${PORT}/` });
await sleep(2500);
const gateTitle = await evaluate(`document.querySelector('.legal-top h2')?.textContent || ''`);
console.log('GATE:', gateTitle);
await evaluate(`localStorage.setItem('campus_legal_accepted_version', '1.0'); location.reload(); true`);
await sleep(3000);
for (let i = 0; i < 4; i++) {
  await evaluate(`document.querySelectorAll('.tabbar button')[${i}]?.click(); true`);
  await sleep(900);
  const info = await evaluate(`({ tab: document.querySelector('.tabbar button.on')?.textContent || '', h1: document.querySelector('.page-head h1')?.textContent || '', len: (document.querySelector('.app-main')?.innerText || '').length, sample: (document.querySelector('.app-main')?.innerText || '').slice(0, 120).replace(/\\n+/g, ' | ') })`);
  console.log(`TAB${i}:`, JSON.stringify(info));
}
console.log('ERRORS:', errors.length ? errors.join('\n') : 'none');
ws.close(); chrome.kill(); server.close();
await sleep(600);
try { fs.rmSync(profile, { recursive: true, force: true }); } catch { /* Chrome 仍占用临时目录，忽略 */ }
process.exit(errors.length ? 1 : 0);
