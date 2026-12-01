// 運行日報アプリの画面につないで（CDP）、「カメラで撮って行を作る」を押す（click）／撮った写真が日報に届いたかを見る（check）
const WebSocket = require('ws');
const mode = process.argv[2], port = process.argv[3] || '9224';
let passed = false; process.exitCode = 1;
const keep = setInterval(() => {}, 1000);   // 途中で黙って終わらないように
process.on('exit', () => { if (!passed) console.log('FAIL: 途中で終わった'); });
setTimeout(() => { console.log('FAIL: 時間切れ'); process.exit(8); }, 200000);
const sleep = ms => new Promise(r => setTimeout(r, ms));
(async () => {
  let pg = null;
  for (let k = 0; k < 60 && !pg; k++) {
    try { const list = await (await fetch('http://127.0.0.1:' + port + '/json')).json(); pg = list.find(x => x.type === 'page' && x.url.includes('/nippo/')); } catch (e) { }
    if (!pg) await sleep(1000);
  }
  if (!pg) { console.log('FAIL: 画面が見つからない'); process.exit(4); }
  console.log('PAGE', pg.url);
  const ws = new WebSocket(pg.webSocketDebuggerUrl); await new Promise((ok, ng) => { ws.on('open', ok); ws.on('error', ng); });
  ws.on('close', () => console.log('つなぎが切れた'));
  let id = 0; const wait = {};
  ws.on('message', m => { const d = JSON.parse(m); if (d.id && wait[d.id]) { wait[d.id](d); delete wait[d.id]; } });
  const ev = (fn, gesture) => new Promise((ok, ng) => { const i = ++id; setTimeout(() => ng(new Error('答えが無い')), 15000); wait[i] = d => { if (d.error) return ng(new Error(JSON.stringify(d.error))); const r = d.result; if (r.exceptionDetails) return ng(new Error(JSON.stringify(r.exceptionDetails).slice(0, 500))); ok(r.result.value); };
    ws.send(JSON.stringify({ id: i, method: 'Runtime.evaluate', params: { expression: '(' + fn.toString() + ')()', awaitPromise: true, returnByValue: true, userGesture: !!gesture } })); });
  const state = () => ev(() => JSON.stringify({ ready: document.readyState, photo: !!window.NippoPhoto, cam: !!document.getElementById('camBtn'), busy: (document.getElementById('busy') || {}).textContent || '', modal: !!(document.getElementById('modal') && !document.getElementById('modal').hidden) })).then(JSON.parse);
  let s = null;
  let lastErr = '';
  for (let k = 0; k < 90; k++) { try { s = await state(); if (s.ready === 'complete' && s.photo && s.cam) break; } catch (e) { lastErr = e.message; } await sleep(1000); }
  if (lastErr) console.log('ERR', lastErr);
  console.log('STATE', JSON.stringify(s));
  if (!s || !s.cam) { console.log('FAIL: 画面が開いていない'); process.exit(5); }
  if (mode === 'click') {
    if (s.busy || s.modal) { console.log('FAIL: 押す前から表示が出ている'); process.exit(6); }
    await ev(() => { document.getElementById('camBtn').click(); return 1; }, true);
    console.log('CLICKED'); passed = true; process.exitCode = 0; clearInterval(keep); ws.close(); process.exit(0);
  }
  // check：撮った写真を読み始めた（「写真を読み取っています…」か、読み取りの結果の文が出た／作り直す確認が出た）か
  for (let k = 0; k < 120; k++) {
    try { s = await state(); } catch (e) { if (k % 20 === 0) console.log('ERR', e.message); }
    if (s && (s.busy || s.modal)) { console.log('GOT', JSON.stringify(s)); console.log('PASS'); passed = true; process.exitCode = 0; clearInterval(keep); ws.close(); process.exit(0); }
    await sleep(1000);
  }
  console.log('NOTHING', JSON.stringify(s)); console.log('FAIL: 撮った写真が日報に届かなかった'); process.exit(7);
})().catch(e => { console.log('FAIL', e.message); process.exit(3); });
