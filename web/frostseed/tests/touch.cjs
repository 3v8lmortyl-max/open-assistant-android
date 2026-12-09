// Mobile emulation: real touch input through CDP (stick, look drag, fire, pause), screenshots of the touch HUD.
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium, devices } = require('playwright');
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const ctx = await b.newContext({ ...devices['Pixel 7'], viewport: { width: 915, height: 412 }, screen: { width: 915, height: 412 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 });
  const p = await ctx.newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e.stack || e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(GAME);
  await p.waitForFunction(() => window.__fs && (__fs.mode === 'title' || __fs.mode === 'err'), null, { timeout: 240000 });
  await p.waitForTimeout(600); await p.screenshot({ path: 'm_title.png' });
  const rect = sel => p.evaluate(s => { const r = document.querySelector(s).getBoundingClientRect(); return { x: r.x + r.width / 2, y: r.y + r.height / 2, w: r.width, h: r.height }; }, sel);
  const pl = await rect('#play'); await p.touchscreen.tap(pl.x, pl.y); await p.waitForTimeout(900);
  console.log('after Play tap:', await p.evaluate(() => __fs.mode + ' body=' + document.body.className + ' touch=' + __fs.IN.S.touch));
  await p.evaluate(() => { __fs.G.st.god = true; for (const e of __fs.AI.list) e.alive = false; });
  await p.screenshot({ path: 'm_play.png' });
  const cdp = await ctx.newCDPSession(p);
  const T = (type, pts) => cdp.send('Input.dispatchTouchEvent', { type, touchPoints: pts.map(([x, y, id]) => ({ x, y, id, radiusX: 8, radiusY: 8, force: 1 })) });
  const st0 = await p.evaluate(() => ({ x: __fs.G.P.x, z: __fs.G.P.z, yaw: __fs.G.P.yaw }));
  // left thumb: press and push up (forward); right thumb: drag right (turn)
  await T('touchStart', [[150, 300, 1]]);
  await T('touchMove', [[150, 250, 1]]); await T('touchMove', [[150, 220, 1]]);
  await p.waitForTimeout(300);
  await p.screenshot({ path: 'm_stick.png' });
  const mid = await p.evaluate(() => ({ mx: __fs.IN.S.mx, mz: __fs.IN.S.mz, stickOn: document.getElementById('stick').classList.contains('on') }));
  await p.evaluate(() => { for (let i = 0; i < 90; i++) __fs.step(1 / 60); });
  await T('touchStart', [[150, 220, 1], [640, 200, 2]]);
  for (let k = 1; k <= 6; k++) await T('touchMove', [[150, 220, 1], [640 + k * 20, 200, 2]]);
  await p.evaluate(() => __fs.step(1 / 60));
  await T('touchEnd', [[150, 220, 1]]); await T('touchEnd', []);
  await p.evaluate(() => { for (let i = 0; i < 20; i++) __fs.step(1 / 60); });
  const st1 = await p.evaluate(() => ({ x: __fs.G.P.x, z: __fs.G.P.z, yaw: __fs.G.P.yaw, mx: __fs.IN.S.mx, mz: __fs.IN.S.mz }));
  console.log('stick input mid-drag:', JSON.stringify(mid));
  console.log('moved', Math.hypot(st1.x - st0.x, st1.z - st0.z).toFixed(2), 'm; yaw change', (st1.yaw - st0.yaw).toFixed(3), 'rad; input after release', st1.mx, st1.mz);
  // quick fire tap (shorter than a frame) and a held fire press
  const bf = await rect('#bf'); const s0 = await p.evaluate(() => __fs.G.st.stats.shots);
  await T('touchStart', [[bf.x, bf.y, 3]]); await T('touchEnd', []);
  await p.evaluate(() => { for (let i = 0; i < 3; i++) __fs.step(1 / 60); });
  const s1 = await p.evaluate(() => __fs.G.st.stats.shots);
  await T('touchStart', [[bf.x, bf.y, 3]]); await p.evaluate(() => { for (let i = 0; i < 60; i++) __fs.step(1 / 60); }); await T('touchEnd', []);
  await p.evaluate(() => { for (let i = 0; i < 3; i++) __fs.step(1 / 60); });
  const s2 = await p.evaluate(() => __fs.G.st.stats.shots);
  console.log('shots: tap', s1 - s0, '| held 1s', s2 - s1);
  // jump
  const bj = await rect('#bj'); const y0 = await p.evaluate(() => __fs.G.P.y);
  await T('touchStart', [[bj.x, bj.y, 4]]); await p.evaluate(() => { for (let i = 0; i < 12; i++) __fs.step(1 / 60); }); const y1 = await p.evaluate(() => __fs.G.P.y); await T('touchEnd', []);
  console.log('jump height after 0.2s', (y1 - y0).toFixed(2));
  // pause and resume with taps
  const bp = await rect('#bp'); await p.touchscreen.tap(bp.x, bp.y); await p.waitForTimeout(400);
  console.log('after pause tap:', await p.evaluate(() => __fs.mode));
  await p.screenshot({ path: 'm_pause.png' });
  const rs = await rect('#resume'); await p.touchscreen.tap(rs.x, rs.y); await p.waitForTimeout(400);
  console.log('after resume tap:', await p.evaluate(() => __fs.mode));
  console.log('errors:', errs.slice(0, 8).join('\n') || 'none');
  if (errs.length) process.exitCode = 1;
  await b.close();
})();
