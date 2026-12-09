// Boss fight visual check: enter arena, screenshot intro, phases, death, win screen.
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const GAME = pathToFileURL(path.join(__dirname, '..', 'index.html')).href; // the built single-file game
const OUTDIR = path.join(__dirname, 'out'); fs.mkdirSync(OUTDIR, { recursive: true }); process.chdir(OUTDIR); // screenshots land in tests/out
const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const p = await (await b.newContext({ viewport: { width: 800, height: 450 } })).newPage();
  const errs = []; p.on('pageerror', e => errs.push(String(e.stack || e))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
  await p.goto(GAME);
  await p.waitForFunction(() => window.__fs && (__fs.mode === 'title' || __fs.mode === 'err'), null, { timeout: 240000 });
  await p.evaluate(() => {
    __fs.start(); const { G, AI } = __fs, P = G.P; G.st.god = true;
    for (const e of AI.list) e.alive = false;
    G.st.keys.red = G.st.keys.gold = true; P.have = [true, true, true, true]; P.ammo = { shells: 40, bolts: 200, cores: 12 };
    P.x = 38.5 * 2; P.z = 20 * 2; P.y = 0; P.ground = true; P.yaw = 0; P.pitch = 0;
    window.__run = (s, aim) => { for (let t = 0; t < s; t += 1 / 60) { if (aim) { const B = AI.B; P.yaw = Math.atan2(-(B.x - P.x), -(B.z - P.z)); P.pitch = Math.atan2(B.y + 1 - (P.y + 1.6), Math.hypot(B.x - P.x, B.z - P.z)); } __fs.step(1 / 60); } };
    __fs.IN.S.mz = 1; __run(1.6); __fs.IN.S.mz = 0; __run(0.2);
  });
  const shot = async (n, s, aim, extra) => { await p.evaluate(([s, aim, extra]) => { if (extra) eval(extra); __run(s, aim); }, [s, aim, extra]); await p.screenshot({ path: n }); const st = await p.evaluate(() => { const B = __fs.AI.B; return `${B.st} hp=${B.hp | 0} phase=${B.phase} adds=${__fs.AI.list.filter(e => e.alive).length} proj=${__fs.AI.proj.length} P=(${(__fs.G.P.x / 2).toFixed(1)},${(__fs.G.P.z / 2).toFixed(1)}) mode=${__fs.mode} draws=${__fs.GFX.stats.draws}`; }); console.log(n, st); };
  await shot('b1_enter.png', 0.5, false);
  await shot('b2_intro.png', 1.5, true);
  await shot('b3_fight.png', 3.0, true);
  await shot('b4_firing.png', 0.6, true, "__fs.IN.S.fire = true; __fs.G.switchTo(2)");
  await shot('b5_phase2.png', 3.5, true, "__fs.IN.S.fire = false; __fs.AI.B.hp = __fs.AI.B.max * 0.6");
  await shot('b6_phase3.png', 4.0, true, "__fs.AI.B.hp = __fs.AI.B.max * 0.3");
  await shot('b7_dying.png', 1.2, true, "__fs.AI.hitBoss(99999, __fs.AI.B.x, __fs.AI.B.y, __fs.AI.B.z)");
  await shot('b8_dead.png', 4.0, false);
  await shot('b9_won.png', 0.1, false, "__fs.G.P.x = 45.5*2; __fs.G.P.z = 16*2; __fs.IN.S.mz = 1; __fs.G.P.yaw = Math.PI; __run(3); __fs.IN.S.mz = 0; __run(2.5)");
  console.log('errors:', errs.slice(0, 8).join('\n') || 'none');
  if (errs.length) process.exitCode = 1;
  await b.close();
})();
