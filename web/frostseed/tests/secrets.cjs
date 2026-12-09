// Secret doors: push one open, shoot the other open.
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const p = await (await b.newContext({ viewport: { width: 640, height: 360 } })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e.stack || e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(GAME);
  await p.waitForFunction(() => window.__fs && (__fs.mode === 'title' || __fs.mode === 'err'), null, { timeout: 240000 });
  await p.evaluate(() => { __fs.start(); __fs.G.st.god = true; for (const e of __fs.AI.list) e.alive = false; });
  const res = await p.evaluate(() => {
    const { G, LV, IN } = __fs, P = G.P, log = [], run = (s) => { for (let t = 0; t < s; t += 1 / 60) __fs.step(1 / 60); };
    const tp = (x, z, y, yaw) => { P.x = x * 2; P.z = z * 2; P.y = y; P.vx = P.vz = P.vy = 0; P.ground = true; P.yaw = yaw; P.pitch = 0; };
    const sd = (x, z) => LV.doors[LV.door[z * LV.W + x]];
    // 1) push the pump-hall panel
    tp(3.5, 22.6, -3, 0); IN.S.mz = 0; run(0.5);
    log.push('secret1 before push: found=' + !!sd(3, 21).found);
    IN.S.mz = 1; run(1.0); log.push('after 1s push: found=' + !!sd(3, 21).found + ' open=' + sd(3, 21).open.toFixed(2));
    run(1.5); log.push('pos z=' + (P.z / 2).toFixed(2) + ' secrets=' + G.st.stats.secrets);
    IN.S.mz = 0;
    // 2) shoot the lab-2 panel
    tp(30.5, 12.5, 3, 0); run(0.5);
    log.push('secret2 before shot: found=' + !!sd(30, 10).found);
    G.switchTo && G.switchTo(0); IN.S.fire = true; run(0.4); IN.S.fire = false; run(1.2);
    log.push('after shot: found=' + !!sd(30, 10).found + ' open=' + sd(30, 10).open.toFixed(2) + ' shots=' + G.st.stats.shots);
    IN.S.mz = 1; run(1.6); IN.S.mz = 0; run(0.3);
    log.push('pos z=' + (P.z / 2).toFixed(2) + ' secrets=' + G.st.stats.secrets + ' ev=' + Object.keys(G.st.ev).join(','));
    return log;
  });
  console.log(res.join('\n'));
  await p.screenshot({ path: 'g_secret2.png' });
  console.log('errors:', errs.slice(0, 8).join('\n') || 'none');
  if (!res.join('\n').includes('secrets=2') || errs.length) process.exitCode = 1;
  await b.close();
})();
