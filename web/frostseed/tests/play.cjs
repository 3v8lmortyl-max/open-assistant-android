// Smoke test for the built game: load, title, start, play a little, screenshots, state dump.
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium, devices } = require('playwright');
const OUT = OUTDIR;
(async () => {
  const mobile = process.argv.includes('--mobile');
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist', '--autoplay-policy=no-user-gesture-required'] });
  const ctxOpts = mobile ? { ...devices['Pixel 7'], viewport: { width: 915, height: 412 }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 } : { viewport: { width: 1280, height: 720 } };
  const ctx = await b.newContext(ctxOpts);
  const p = await ctx.newPage();
  const errs = [], logs = [];
  p.on('console', m => { if (m.type() === 'error' || m.type() === 'warning') errs.push(m.type() + ': ' + m.text()); else logs.push(m.text()); });
  p.on('pageerror', e => errs.push('pageerror: ' + (e.stack || e)));
  const t0 = Date.now();
  await p.goto(GAME);
  await p.waitForFunction(() => window.__fs && (window.__fs.mode === 'title' || window.__fs.mode === 'err'), null, { timeout: 240000 });
  console.log('loaded in', ((Date.now() - t0) / 1000).toFixed(1), 's, mode', await p.evaluate(() => __fs.mode));
  console.log(await p.evaluate(() => document.getElementById('tinfo').textContent + ' | ' + (document.getElementById('errt').textContent || '')));
  await p.waitForTimeout(1500);
  await p.screenshot({ path: OUT + '/g_title.png' });
  const script = process.argv.find(a => a.startsWith('--script='));
  await p.evaluate(() => __fs.start());
  await p.waitForTimeout(500);
  if (script) {
    const steps = JSON.parse(script.slice(9));
    for (const s of steps) {
      if (s.eval) console.log('eval:', JSON.stringify(await p.evaluate(s.eval)));
      if (s.keys) { for (const k of s.keys) await p.keyboard.down(k); await p.waitForTimeout(s.ms || 500); for (const k of s.keys) await p.keyboard.up(k); }
      if (s.wait) await p.waitForTimeout(s.wait);
      if (s.shot) await p.screenshot({ path: OUT + '/' + s.shot + '.png' });
    }
  } else {
    await p.screenshot({ path: OUT + '/g_start.png' });
    await p.keyboard.down('KeyW'); await p.waitForTimeout(1500); await p.keyboard.up('KeyW');
    await p.screenshot({ path: OUT + '/g_walk.png' });
  }
  console.log('state:', JSON.stringify(await p.evaluate(() => { const P = __fs.G.P; return { mode: __fs.mode, x: +P.x.toFixed(2), y: +P.y.toFixed(2), z: +P.z.toFixed(2), hp: P.hp, alive: P.alive, enemies: __fs.AI.list.length, scale: __fs.DR.scale, ema: +__fs.DR.ema.toFixed(1), draws: __fs.GFX.stats.draws }; })));
  console.log('errors:', errs.slice(0, 12).join('\n') || 'none');
  await b.close();
})();
