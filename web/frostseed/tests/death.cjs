// Death and retry flow on desktop, plus a short real-time smoke run.
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const p = await (await b.newContext({ viewport: { width: 1024, height: 576 } })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e.stack || e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(GAME);
  await p.waitForFunction(() => window.__fs && __fs.mode === 'title', null, { timeout: 240000 });
  await p.click('#play'); await p.waitForTimeout(600);
  console.log('after click Play:', await p.evaluate(() => __fs.mode + ' nolock=' + document.body.classList.contains('nolock')));
  // walk into the atrium (checkpoint), then die there
  await p.evaluate(() => { const { G, IN } = __fs, P = G.P; P.x = 30.5 * 2; P.z = 31.5 * 2; P.yaw = Math.PI / 2; for (let i = 0; i < 30; i++) __fs.step(1 / 60); G.hurt(500, P.x + 3, P.z); for (let i = 0; i < 150; i++) __fs.step(1 / 60); });
  await p.waitForTimeout(400);
  console.log('after lethal hit:', await p.evaluate(() => __fs.mode + ' alive=' + __fs.G.P.alive + ' deaths=' + __fs.G.st.stats.deaths));
  await p.screenshot({ path: 'd_dead.png' });
  await p.click('#retry'); await p.waitForTimeout(500);
  console.log('after retry:', await p.evaluate(() => { const P = __fs.G.P; return __fs.mode + ' alive=' + P.alive + ' hp=' + P.hp + ' at cell ' + (P.x / 2).toFixed(1) + ',' + (P.z / 2).toFixed(1) + ' enemies=' + __fs.AI.list.filter(e => e.alive).length; }));
  // real-time run for 4 s to see the frame pacing in this (software) renderer
  await p.keyboard.down('KeyW'); await p.waitForTimeout(4000); await p.keyboard.up('KeyW');
  console.log('realtime:', await p.evaluate(() => JSON.stringify({ mode: __fs.mode, ema: +__fs.DR.ema.toFixed(1), scale: +__fs.DR.scale.toFixed(2), draws: __fs.GFX.stats.draws, tris: __fs.GFX.stats.tris })));
  await p.screenshot({ path: 'd_after.png' });
  console.log('errors:', errs.slice(0, 8).join('\n') || 'none');
  if (errs.length) process.exitCode = 1;
  await b.close();
})();
