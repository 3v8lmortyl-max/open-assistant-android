const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium, devices } = require('playwright');
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  for (const [w, h, name] of [[412, 915, 'm_portrait'], [915, 412, 'm_land2']]) {
    const ctx = await b.newContext({ ...devices['Pixel 7'], viewport: { width: w, height: h }, isMobile: true, hasTouch: true, deviceScaleFactor: 1 });
    const p = await ctx.newPage(); const errs = []; p.on('pageerror', e => errs.push(String(e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
    await p.goto(GAME);
    await p.waitForFunction(() => window.__fs && __fs.mode === 'title', null, { timeout: 240000 });
    await p.evaluate(() => { __fs.start(); });
    await p.waitForTimeout(700); await p.screenshot({ path: name + '.png' });
    console.log(name, await p.evaluate(() => { const c = document.getElementById('cv'); return __fs.mode + ' canvas ' + c.width + 'x' + c.height + ' css ' + c.clientWidth + 'x' + c.clientHeight + ' rot=' + getComputedStyle(document.getElementById('rot')).display; }), errs.join(' | ') || 'no errors');
    await ctx.close();
  }
  await b.close();
})();
