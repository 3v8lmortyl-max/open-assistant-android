// Route test: a bot walks the whole level through doors, keys, triggers and the boss to the exit (god mode, fixed steps).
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
  await p.evaluate(() => { __fs.start(); __fs.G.st.god = !location.hash.includes('mortal'); });
  const res = await p.evaluate(() => {
    const { G, AI, LV, IN } = __fs, P = G.P, CS = LV.CS, W = LV.W, H = LV.H, log = [];
    const step = h => __fs.step(h); let kills = 0;
    // BFS that treats every door as passable (doors decide for themselves)
    function field(ti) {
      const dist = new Int32Array(W * H).fill(-1), q = [ti]; dist[ti] = 0;
      const NB = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]];
      for (let h = 0; h < q.length; h++) {
        const c = q[h], cx = c % W, cz = (c / W) | 0;
        for (const [dx, dz] of NB) {
          const ax = cx + dx, az = cz + dz; if (ax < 0 || az < 0 || ax >= W || az >= H) continue;
          const a = az * W + ax; if (dist[a] >= 0 || LV.solid[a]) continue;
          if (dx && dz && (LV.solid[cz * W + ax] || LV.solid[az * W + cx] || LV.kind[cz * W + ax] === 2 || LV.kind[az * W + cx] === 2)) continue;
          if (!LV.canStep(a, c, true)) continue;
          dist[a] = dist[c] + (dx && dz ? 3 : 2); q.push(a);
        }
      }
      return dist;
    }
    function go(cx, cz, maxT = 60, label = '') {
      const tx = cx * CS, tz = cz * CS, f = field(LV.idx(tx, tz));
      let t = 0, stuck = 0, lx = P.x, lz = P.z;
      for (; t < maxT; t += 1 / 60) {
        if (!P.alive) { log.push(label + ': died'); return false; }
        const d = Math.hypot(P.x - tx, P.z - tz); if (d < 0.5) break;
        const c = LV.idx(P.x, P.z); let best = -1, bv = f[c] < 0 ? 1e9 : f[c];
        const ccx = c % W, ccz = (c / W) | 0;
        for (const [dx, dz] of [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]]) {
          const a = (ccz + dz) * W + ccx + dx; if (f[a] >= 0 && f[a] < bv && LV.canStep(c, a, true)) { if (dx && dz && (LV.solid[ccz * W + ccx + dx] || LV.solid[(ccz + dz) * W + ccx] || LV.kind[ccz * W + ccx + dx] === 2 || LV.kind[(ccz + dz) * W + ccx] === 2)) continue; best = a; bv = f[a]; }
        }
        let gx = tx, gz = tz;
        if (best >= 0 && f[c] > 0) { gx = (best % W + 0.5) * CS; gz = (((best / W) | 0) + 0.5) * CS; }
        for (const e of AI.list) if (e.alive && e.mat >= 1 && Math.hypot(e.x - P.x, e.z - P.z) < 9) { AI.damage(e, 9999, 0, 0); kills++; }
        P.yaw = Math.atan2(-(gx - P.x), -(gz - P.z)); P.pitch = 0;
        IN.S.mz = 1; IN.S.mx = 0;
        step(1 / 60);
        if (((t * 60) | 0) % 60 === 0) { if (Math.hypot(P.x - lx, P.z - lz) < 0.3) { if (++stuck > 4) { IN.S.mz = 0; log.push(`${label}: STUCK at cell ${Math.floor(P.x / CS)},${Math.floor(P.z / CS)} y=${P.y.toFixed(2)} msg=${G.st.msg && G.st.msg.text}`); return false; } } else stuck = 0; lx = P.x; lz = P.z; }
      }
      IN.S.mz = 0;
      const ok = Math.hypot(P.x - tx, P.z - tz) < 0.8;
      log.push(`${label || cx + ',' + cz}: ${ok ? 'ok' : 'TIMEOUT'} ${t.toFixed(1)}s hp=${P.hp | 0} y=${P.y.toFixed(1)}`);
      return ok;
    }
    const wait = s => { for (let t = 0; t < s; t += 1 / 60) step(1 / 60); };
    const route = [
      [36.5, 31.5, 'service corridor'], [28.5, 31.5, 'atrium'], [29.5, 22.5, 'east ramp'], [23.5, 20.5, 'gallery'], [23.5, 15.5, 'lab wing'],
      [16.2, 13.5, 'scatter gun (lab 1)'], [23.5, 13.5, 'back to wing'], [32.3, 14.5, 'red key (lab 2)'],
      [23.5, 10.5, 'before red door'], [23.5, 7.5, 'north passage'], [16, 6.5, 'west passage'], [12.5, 6.5, 'stacks'], [12.5, 2.5, 'coil rifle'],
      [7.5, 13.5, 'tunnel top'], [7.5, 22.5, 'pump hall'], [3.5, 29, 'pump control door'], [3.5, 32.6, 'gold key'],
      [12.5, 25, 'gallery ramp'], [12.6, 29, 'flare launcher'], [14.5, 29.5, 'one-way door'], [17.5, 29.5, 'back in atrium'],
      [31, 27.5, 'gold door approach'], [35.5, 27.5, 'east passage'], [38.5, 25.8, 'turn north'], [38.5, 22.5, 'antechamber'], [38.5, 15.5, 'arena'],
    ];
    for (const [x, z, l] of route) if (!go(x, z, 60, l)) return { log, ev: Object.keys(G.st.ev), keys: G.st.keys };
    wait(4); log.push('boss state after 4s: ' + AI.B.st);
    AI.hitBoss(99999, AI.B.x, AI.B.y, AI.B.z); wait(5); log.push('boss: ' + AI.B.st + ' bossDead=' + G.st.bossDead + ' arenaLocked=' + G.arenaDoor.locked);
    go(45.5, 15.5, 30, 'exit approach'); go(45.5, 19, 30, 'exit lift'); wait(1);
    log.push('bot kills: ' + kills); return { log, won: G.st.won, ev: Object.keys(G.st.ev), keys: G.st.keys, have: P.have, ammo: P.ammo, stats: G.st.stats, mode: __fs.mode };
  });
  console.log(res.log.join('\n'));
  console.log(JSON.stringify({ won: res.won, ev: res.ev, keys: res.keys, have: res.have, ammo: res.ammo, stats: res.stats }));
  console.log('errors:', errs.slice(0, 8).join('\n') || 'none');
  if (!res.won || errs.length) process.exitCode = 1;
  await b.close();
})();
