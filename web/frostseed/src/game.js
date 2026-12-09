// ---------- game rules: player, weapons, doors, pickups, triggers, checkpoints ----------
const G = (() => {
  const CS = LV.CS;
  const WPN = [
    { name: 'Ember pistol', ammo: null, rate: 0.3, dmg: 15, pellets: 1, spread: 0.006, sfx: 'pistol', kick: 0.35, noise: 16, tracer: [1.6, 0.7, 0.25], light: [1.4, 0.6, 0.2] },
    { name: 'Scatter gun', ammo: 'shells', rate: 0.82, dmg: 9, pellets: 8, spread: 0.075, sfx: 'scatter', kick: 1, noise: 24, tracer: [1.5, 0.8, 0.3], light: [1.5, 0.7, 0.25] },
    { name: 'Coil rifle', ammo: 'bolts', rate: 0.085, dmg: 9, pellets: 1, spread: 0.014, sfx: 'coil', kick: 0.16, noise: 18, tracer: [0.4, 1.3, 1.7], light: [0.4, 1.1, 1.5] },
    { name: 'Flare launcher', ammo: 'cores', rate: 0.95, dmg: 110, proj: 'flare', sfx: 'flare', kick: 0.9, noise: 20, light: [1.6, 0.6, 0.2] },
  ];
  const MAXA = { shells: 50, bolts: 250, cores: 20 };
  const P = { x: 0, y: 0, z: 0, vx: 0, vy: 0, vz: 0, yaw: 0, pitch: 0, hp: 100, sh: 0, alive: true, ground: true, eyeOff: 0, bobT: 0, w: 0, wTo: -1, swT: 0, cd: 0, kick: 0, flash: 0, have: [true, false, false, false], ammo: { shells: 0, bolts: 0, cores: 0 }, coyote: 0, jumpBuf: 0, deadT: 0, lastHurt: 0, spin: 0, stepPh: 0 };
  const st = { t: 0, keys: { red: false, gold: false }, ev: {}, cp: null, stats: null, msg: null, banner: null, obj: '', shakeA: 0, hurtA: 0, pickA: 0, hitMark: 0, dmgDirs: [], won: false, bossDead: false, combat: 0, god: false };
  const items = [];
  const CPS = { start: [43.5, 31.5, PI / 2], atrium: [30.5, 31.5, PI / 2], labs: [23.5, 17.2, 0], stacks: [12.5, 6.5, PI / 2], pump: [8, 22.8, PI], ante: [38.5, 23.2, 0] };
  const TRIG = [...CT.triggers, { r: [2, 18, 4, 20], ev: 'secret1' }, { r: [28, 7, 32, 9], ev: 'secret2' }];
  let arenaDoor = null;

  // ------------------------------------------------ setup
  function newGame() {
    AI.clearAll(); FX.clear(); items.length = 0;
    for (const d of LV.doors) { d.open = 0; d.target = 0; d.locked = false; d.found = false; d.unlocked = false; d.timer = 0; d.push = 0; d.msgT = 0; }
    arenaDoor = LV.doors.find(d => d.x === 38 && d.z === 17);
    let total = 0;
    for (const e of CT.ents) {
      if (e.type === 'start') continue;
      if (AI.ET[e.type]) { AI.spawn(e.type, e.x, e.z); total++; }
      else if (e.type !== 'boss') addItem(e.type, e.x, e.z, { secret: !!e.secret });
    }
    for (const g in CT.groups) total += CT.groups[g].length;
    AI.bossReset();
    Object.assign(P, { vx: 0, vy: 0, vz: 0, pitch: 0, hp: 100, sh: 0, alive: true, ground: true, eyeOff: 0, w: 0, wTo: -1, swT: 0, cd: 0, kick: 0, flash: 0, have: [true, false, false, false], ammo: { shells: 0, bolts: 0, cores: 0 }, deadT: 0 });
    place(CPS.start);
    Object.assign(st, { t: 0, keys: { red: false, gold: false }, ev: {}, msg: null, banner: null, obj: '', shakeA: 0, hurtA: 0, pickA: 0, hitMark: 0, dmgDirs: [], won: false, bossDead: false, combat: 0 });
    st.stats = { kills: 0, total, secrets: 0, totalSecrets: 2, shots: 0, hits: 0, time: 0, deaths: 0 };
    checkpoint('start', true);
    objective('Get through the service corridor into the atrium');
    banner('ARRIVAL LOCK', 'Frostseed Vault, sublevel 2');
  }
  function place(c) { P.x = c[0] * CS; P.z = c[1] * CS; P.yaw = c[2]; P.y = LV.floorAt(P.x, P.z); P.pitch = 0; P.vx = P.vy = P.vz = 0; P.ground = true; }
  function addItem(type, x, z, o = {}) { items.push({ type, x, z, y: LV.floorAt(x, z), t: Math.random() * 10, taken: false, pop: o.drop ? 1 : 0, ...o }); }
  function drop(type, x, z) { const i = LV.idx(x, z); if (i < 0 || LV.solid[i]) return; addItem(type, x, z, { drop: true }); }

  // ------------------------------------------------ messages
  function msg(text, dur = 2.2) { st.msg = { text, t: dur, d: dur }; }
  function banner(text, sub = '') { st.banner = { text, sub, t: 3.2 }; }
  function objective(t) { st.obj = t; st.objT = 4; }
  function checkpoint(name, quiet) {
    const c = CPS[name]; st.cp = { name, c, hp: Math.max(P.hp, 50), sh: P.sh };
    if (!quiet) msg('Checkpoint', 1.6);
  }

  // ------------------------------------------------ items
  function ammo(k, n) { const was = P.ammo[k]; P.ammo[k] = Math.min(MAXA[k], P.ammo[k] + n); return '+' + (P.ammo[k] - was) + ' ' + k; }
  function weapon(i, k, n) {
    let s = ammo(k, n);
    if (!P.have[i]) { P.have[i] = true; switchTo(i, true); s = WPN[i].name; }
    return s;
  }
  const IT = {
    health: { can: () => P.hp < 100, give: () => { P.hp = Math.min(100, P.hp + 20); return '+20 health'; }, sfx: 'health', c: [0.3, 1.6, 0.6] },
    medkit: { can: () => P.hp < 100, give: () => { P.hp = Math.min(100, P.hp + 50); return '+50 health'; }, sfx: 'health', c: [0.3, 1.6, 0.6] },
    shield: { can: () => P.sh < 100, give: () => { P.sh = Math.min(100, P.sh + 50); return '+50 shield'; }, sfx: 'pickup', c: [0.4, 1.4, 1.8] },
    shells: { can: () => P.ammo.shells < MAXA.shells, give: () => ammo('shells', 8), sfx: 'pickup', c: [1.8, 0.7, 0.2] },
    bolts: { can: () => P.ammo.bolts < MAXA.bolts, give: () => ammo('bolts', 40), sfx: 'pickup', c: [0.4, 1.4, 1.8] },
    cores: { can: () => P.ammo.cores < MAXA.cores, give: () => ammo('cores', 3), sfx: 'pickup', c: [1.9, 0.45, 0.25] },
    keyRed: { can: () => true, give: () => { st.keys.red = true; event('redkey'); return 'Red keycard'; }, sfx: 'key', c: [1.8, 0.25, 0.2] },
    keyGold: { can: () => true, give: () => { st.keys.gold = true; event('goldkey'); return 'Gold keycard'; }, sfx: 'key', c: [1.7, 1.2, 0.35] },
    scatter: { can: () => !P.have[1] || P.ammo.shells < MAXA.shells, give: () => { const s = weapon(1, 'shells', 12); event('scatter'); return s; }, sfx: 'weapon', c: [1.8, 0.7, 0.2] },
    coil: { can: () => !P.have[2] || P.ammo.bolts < MAXA.bolts, give: () => weapon(2, 'bolts', 80), sfx: 'weapon', c: [0.4, 1.4, 1.8] },
    flare: { can: () => !P.have[3] || P.ammo.cores < MAXA.cores, give: () => weapon(3, 'cores', 5), sfx: 'weapon', c: [1.9, 0.45, 0.25] },
  };
  function pickups(dt) {
    for (const it of items) {
      if (it.taken) continue;
      it.t += dt; if (it.pop > 0) it.pop = Math.max(0, it.pop - dt * 2);
      if (!P.alive) continue;
      const dx = P.x - it.x, dz = P.z - it.z;
      if (dx * dx + dz * dz > 1.2 || Math.abs(P.y - it.y) > 1.6) continue;
      const d = IT[it.type]; if (!d || !d.can()) continue;
      it.taken = true; const s = d.give();
      msg(s, 1.8); AU.play(d.sfx, { vol: 0.9, verb: 0.1 }); st.pickA = 1; st.pickC = d.c;
    }
  }

  // ------------------------------------------------ doors
  function enemyNear(cx, cz, f) { for (const e of AI.list) if (e.alive && e.alert && Math.abs(e.y - f) < 3.5 && Math.hypot(e.x - cx, e.z - cz) < 2.7) return true; return false; }
  function occupied(cx, cz) {
    if (P.alive && Math.abs(P.x - cx) < 1.45 && Math.abs(P.z - cz) < 1.45) return true;
    for (const e of AI.list) if (e.alive && Math.abs(e.x - cx) < 1.3 && Math.abs(e.z - cz) < 1.3) return true;
    return false;
  }
  function locked(d, text) { if (d.msgT <= 0) { msg(text, 2); AU.play('locked', { x: (d.x + 0.5) * CS, y: P.y + 1.5, z: (d.z + 0.5) * CS }); d.msgT = 2.2; } }
  function doors(dt) {
    const S = IN.S, sy = Math.sin(P.yaw), cy = Math.cos(P.yaw), ix = -sy * S.mz + cy * S.mx, iz = -cy * S.mz - sy * S.mx;
    for (const d of LV.doors) {
      d.msgT -= dt;
      const cx = (d.x + 0.5) * CS, cz = (d.z + 0.5) * CS, f = LV.reg[d.i].f;
      const pd = Math.hypot(P.x - cx, P.z - cz), near = P.alive && pd < 3.4 && Math.abs(P.y - f) < 2.6;
      let want = false;
      if (d.type === 'plain') want = near || enemyNear(cx, cz, f);
      else if (d.type === 'red' || d.type === 'gold') { const k = st.keys[d.type]; want = near && k || (k && enemyNear(cx, cz, f)); if (near && !k && pd < 2.7) locked(d, `This door needs the ${d.type} keycard`); }
      else if (d.type === 'oneway') {
        if (d.unlocked) want = near || enemyNear(cx, cz, f);
        else if (near && P.x < cx) { d.unlocked = true; want = true; }
        else if (near && pd < 2.7) locked(d, 'Sealed from the other side');
      } else if (d.type === 'exit') { want = near && st.bossDead; if (near && !st.bossDead && pd < 2.7) locked(d, 'The lift has no power while the core is active'); }
      else if (d.type === 'secret') {
        if (!d.found && pd < 2.1 && Math.abs(P.y - f) < 1.5) { const l = Math.hypot(ix, iz), tx = (cx - P.x) / (pd || 1), tz = (cz - P.z) / (pd || 1); d.push = l > 0.5 && (ix * tx + iz * tz) / l > 0.6 ? d.push + dt : Math.max(0, d.push - dt); if (d.push > 0.35) reveal(d); }
        want = d.found;
      }
      if (d.locked) want = false;
      if (want) d.timer = 1.4; else if (d.timer > 0) { d.timer -= dt; want = !d.locked; }
      if (!want && d.open > 0.02 && occupied(cx, cz)) want = true;
      const target = want ? 1 : 0;
      if (target !== d.target) { d.target = target; AU.play('door', { x: cx, y: f + 1.5, z: cz, gap: 0.01 }); }
      d.open = clamp(d.open + clamp(target - d.open, -dt * 1.7, dt * 2.6), 0, 1);
    }
  }
  function reveal(d) { if (d.found) return; d.found = true; d.timer = 9999; }
  function shotDoor(cell) { const k = LV.door[cell]; if (k >= 0 && LV.doors[k].type === 'secret') reveal(LV.doors[k]); }

  // ------------------------------------------------ events
  function spawnGroup(name) {
    for (const [t, cx, cz] of CT.groups[name] || []) { const e = AI.spawn(t, cx * CS, cz * CS, { alert: true, spawned: true }); AI.spawnFx(e.x, t === 'lantern' ? e.y - 2 : e.y, e.z); }
  }
  function event(ev) {
    if (st.ev[ev]) return; st.ev[ev] = true;
    switch (ev) {
      case 'atrium': banner('ATRIUM', 'The vault\'s heart, frozen over'); objective('Search the lab wing north of the gallery'); checkpoint('atrium'); break;
      case 'labs': banner('LAB WING', 'Germination research'); checkpoint('labs'); break;
      case 'scatter': spawnGroup('lab1'); break;
      case 'redkey': spawnGroup('redkey'); objective('Open the red door at the north end of the lab wing'); break;
      case 'stacks': banner('SEED STACKS', 'Ten thousand frozen samples'); objective('Find a way down from the seed stacks'); checkpoint('stacks'); break;
      case 'tunnel': spawnGroup('tunnel'); break;
      case 'pump': banner('PUMP HALL', 'Coolant control'); objective('Find the gold keycard in the pump hall'); checkpoint('pump'); break;
      case 'goldkey': spawnGroup('goldkey'); objective('Take the gold keycard to the gold door, east side of the atrium'); break;
      case 'ante': banner('CORE ANTECHAMBER'); objective('Destroy whatever is growing in the core'); checkpoint('ante'); break;
      case 'secret1': case 'secret2': st.stats.secrets++; msg('Secret found', 2.5); AU.play('secret', { vol: 0.8, vary: false }); break;
    }
  }
  function triggers() {
    const cx = Math.floor(P.x / CS), cz = Math.floor(P.z / CS);
    for (const tr of TRIG) {
      const [x0, z0, x1, z1] = tr.r; if (cx < x0 || cx > x1 || cz < z0 || cz > z1) continue;
      if (tr.ev === 'arena') { if (AI.B.st === 'dormant' && !st.bossDead && P.alive) { arenaDoor.locked = true; AI.bossStart(); banner('GERMINATION CORE', 'Something has taken root'); bossBar = true; } continue; }
      if (tr.ev === 'exit') { if (st.bossDead && !st.won) win(); continue; }
      event(tr.ev);
    }
  }
  let bossBar = false;
  function onKill(e) { if (e.gen !== 'boss') st.stats.kills++; }
  function onBossDead() {
    st.bossDead = true; arenaDoor.locked = false; bossBar = false;
    objective('Reach the exit lift (south-east corner)'); msg('The Frost Bloom is shattered', 4); AU.setMusic('calm');
    for (const e of AI.list) if (e.alive && e.gen === 'boss') AI.kill(e);
  }
  function win() { st.won = true; st.wonT = 0; AU.setMusic('calm'); AU.play('secret', { vol: 1, vary: false }); }

  // ------------------------------------------------ combat
  function hurt(dmg, sx, sz, self) {
    if (!P.alive || st.god || st.won) return;
    let a = 0; if (P.sh > 0) { a = Math.min(P.sh, dmg * 0.6); P.sh -= a; }
    P.hp -= dmg - a;
    st.hurtA = Math.min(1, st.hurtA + 0.3 + dmg * 0.02); shake(0.12 + dmg * 0.012);
    if (!self) st.dmgDirs.push({ a: Math.atan2(sx - P.x, sz - P.z), t: 1 });
    if (st.t - P.lastHurt > 0.22) { AU.play('hurt', { vol: 0.8, verb: 0.05 }); P.lastHurt = st.t; }
    if (P.hp <= 0) { P.hp = 0; P.alive = false; P.deadT = 0; st.stats.deaths++; AU.setMusic('calm'); IN.reset(); }
  }
  function shake(a) { st.shakeA = Math.min(1.2, Math.max(st.shakeA, a)); }
  function noiseAt(x, y, z, r) { AI.noise(x, y, z, r); }
  function eye() { return [P.x, P.y + 1.62 + P.eyeOff + (P.alive ? 0 : -1.25 * sstep(0, 0.8, P.deadT)), P.z]; }
  function switchTo(i, quiet) { if (!P.have[i] || (i === P.w && P.wTo < 0)) return; P.wTo = i; P.swT = 0; if (!quiet) AU.play('switch', { vol: 0.6 }); }
  function cycle(dir) { for (let k = 1; k <= 4; k++) { const i = ((P.wTo >= 0 ? P.wTo : P.w) + dir * k + 8) % 4; if (P.have[i]) { switchTo(i); return; } } }
  function hasAmmo(i) { const W = WPN[i]; return P.have[i] && (!W.ammo || P.ammo[W.ammo] > 0); }
  function autoSwitch() { for (const i of [2, 1, 0]) if (hasAmmo(i)) { switchTo(i); return; } }
  const AIMV = [0, 0, 0];
  function aimAssist(o, f) {
    if (!(IN.S.touch || IN.S.pad)) return f;
    let best = 0.065, tgt = null;
    const test = (x, y, z) => { const dx = x - o[0], dy = y - o[1], dz = z - o[2], d = Math.hypot(dx, dy, dz); if (d > 45 || d < 0.5) return; const a = Math.acos(clamp((dx * f[0] + dy * f[1] + dz * f[2]) / d, -1, 1)); if (a < best && LV.los(o, [x, y, z])) { best = a; tgt = [dx / d, dy / d, dz / d]; } };
    for (const e of AI.list) if (e.alive && e.mat >= 1) { const c = AI.center(e); test(c[0], c[1], c[2]); }
    if (AI.B.st === 'fight') test(AI.B.x, AI.B.y, AI.B.z);
    if (!tgt) return f;
    for (let k = 0; k < 3; k++) AIMV[k] = f[k] + (tgt[k] - f[k]) * 0.8;
    const l = Math.hypot(AIMV[0], AIMV[1], AIMV[2]); AIMV[0] /= l; AIMV[1] /= l; AIMV[2] /= l; return AIMV;
  }
  function fire() {
    const W = WPN[P.w];
    if (P.cd > 0 || P.wTo >= 0) return;
    if (W.ammo && P.ammo[W.ammo] <= 0) { AU.play('click', { gap: 0.25 }); P.cd = 0.35; autoSwitch(); return; }
    if (W.ammo) P.ammo[W.ammo]--;
    P.cd = W.rate; P.kick = Math.min(1.6, P.kick + W.kick); P.flash = 1;
    st.stats.shots++;
    const o = eye(), b = camBasis(P.yaw, P.pitch), f0 = aimAssist(o, b.f);
    const m = [o[0] + b.r[0] * 0.15 - b.u[0] * 0.1 + f0[0] * 0.55, o[1] + b.r[1] * 0.15 - b.u[1] * 0.1 + f0[1] * 0.55, o[2] + b.r[2] * 0.15 - b.u[2] * 0.1 + f0[2] * 0.55];
    AU.play(W.sfx, { vol: 0.85, verb: 0.3 });
    FX.light(m[0], m[1], m[2], W.light, 7, 2.2, 0.07);
    AI.noise(o[0], o[1], o[2], W.noise);
    if (W.proj) {
      const h = LV.ray(o[0], o[1], o[2], f0[0], f0[1], f0[2], 80, 0), t = Math.min(h ? h.t : 80, AI.rayHit(o[0], o[1], o[2], f0[0], f0[1], f0[2], 80).t);
      const ax = o[0] + f0[0] * t, ay = o[1] + f0[1] * t, az = o[2] + f0[2] * t;
      let dx = ax - m[0], dy = ay - m[1], dz = az - m[2]; if (t < 1.5) { dx = f0[0]; dy = f0[1]; dz = f0[2]; }
      // launch from the eye if the muzzle would start inside a wall
      const sp = LV.ray(o[0], o[1], o[2], m[0] - o[0], m[1] - o[1], m[2] - o[2], 1, 0) ? o : m;
      AI.shoot(sp[0], sp[1], sp[2], dx, dy + 0.02 * Math.hypot(dx, dz), dz, W.proj, 'p');
      return;
    }
    let hitAny = false;
    for (let k = 0; k < W.pellets; k++) {
      let a = Math.random() * TAU, r = Math.sqrt(Math.random()) * W.spread * (P.ground ? 1 : 1.6);
      const d = [f0[0] + (b.r[0] * Math.cos(a) + b.u[0] * Math.sin(a)) * r, f0[1] + (b.r[1] * Math.cos(a) + b.u[1] * Math.sin(a)) * r, f0[2] + (b.r[2] * Math.cos(a) + b.u[2] * Math.sin(a)) * r];
      const l = Math.hypot(d[0], d[1], d[2]); d[0] /= l; d[1] /= l; d[2] /= l;
      const h = LV.ray(o[0], o[1], o[2], d[0], d[1], d[2], 160, 0);
      const wt = h ? h.t : 160, wn = h ? [h.n[0], h.n[1], h.n[2]] : [0, 1, 0], wc = h ? h.cell : -1;
      const rh = AI.rayHit(o[0], o[1], o[2], d[0], d[1], d[2], wt);
      const t = rh.t, hx = o[0] + d[0] * t, hy = o[1] + d[1] * t, hz = o[2] + d[2] * t;
      if (rh.e) { AI.damage(rh.e, W.dmg, d[0], d[2]); hitAny = true; FX.glint(hx, hy, hz, rh.e.d.em, 3, 3); }
      else if (rh.boss) { AI.hitBoss(W.dmg, hx, hy, hz); hitAny = true; }
      else if (rh.p) { const i = AI.proj.indexOf(rh.p); if (i >= 0) { AI.impact(rh.p, rh.p.x, rh.p.y, rh.p.z, 0, 1, 0); AI.proj.splice(i, 1); } hitAny = true; }
      else if (h) {
        FX.sparks(hx + wn[0] * 0.03, hy + wn[1] * 0.03, hz + wn[2] * 0.03, wn[0], wn[1], wn[2], W.tracer, P.w === 1 ? 2 : 5, 4);
        FX.puff(hx + wn[0] * 0.1, hy + wn[1] * 0.1, hz + wn[2] * 0.1, [0.6, 0.62, 0.66], 1, 0.15, 0.6, 0.3);
        if (wc >= 0 && LV.kind[wc] === 2) shotDoor(wc);
      }
      // tracer
      const dist = Math.hypot(hx - m[0], hy - m[1], hz - m[2]);
      if (dist > 1 && (P.w !== 1 || k < 3)) { const tx = (hx - m[0]) / dist, ty = (hy - m[1]) / dist, tz = (hz - m[2]) / dist; FX.spawn({ x: m[0] + tx * 0.4, y: m[1] + ty * 0.4, z: m[2] + tz * 0.4, vx: tx * 150, vy: ty * 150, vz: tz * 150, s0: 0.022, s1: 0.016, c: W.tracer, life: Math.min(0.1, (dist - 0.5) / 150), st: 1.1 }); }
    }
    if (hitAny) { st.stats.hits++; st.hitMark = 1; }
  }

  // ------------------------------------------------ per-frame update
  function update(dt) {
    st.t += dt; if (!st.won) st.stats.time += dt;
    st.shakeA = Math.max(0, st.shakeA - dt * 1.8); st.hurtA = Math.max(0, st.hurtA - dt * 1.2); st.pickA = Math.max(0, st.pickA - dt * 3); st.hitMark = Math.max(0, st.hitMark - dt * 5);
    for (let i = st.dmgDirs.length - 1; i >= 0; i--) { st.dmgDirs[i].t -= dt * 1.2; if (st.dmgDirs[i].t <= 0) st.dmgDirs.splice(i, 1); }
    if (st.msg) { st.msg.t -= dt; if (st.msg.t <= 0) st.msg = null; }
    if (st.banner) { st.banner.t -= dt; if (st.banner.t <= 0) st.banner = null; }
    if (st.objT > 0) st.objT -= dt;
    const S = IN.S;
    // look
    const [lx, ly] = IN.look();
    if (P.alive && !st.won) { P.yaw -= lx; P.pitch = clamp(P.pitch - ly, -1.45, 1.45); }
    if (P.alive && !st.won) move(dt); else { P.deadT += dt; P.vx *= 0.9; P.vz *= 0.9; }
    // weapons
    P.cd -= dt; P.kick = Math.max(0, P.kick - dt * 5); P.flash = Math.max(0, P.flash - dt * 14);
    if (P.wTo >= 0) { P.swT += dt; if (P.swT > 0.17 && P.w !== P.wTo) P.w = P.wTo; if (P.swT > 0.34) { P.wTo = -1; P.swT = 0; } }
    if (S.wslot >= 0) { if (P.have[S.wslot]) switchTo(S.wslot); else msg('Weapon not found yet', 1.2); S.wslot = -1; }
    if (S.wnext) { cycle(S.wnext); S.wnext = 0; }
    if (P.alive && !st.won && S.fire) fire();
    if (P.w === 2) P.spin += dt * (S.fire && P.alive ? 18 : 4);
    pickups(dt); doors(dt); if (P.alive) triggers();
    // music intensity
    let hot = false;
    for (const e of AI.list) if (e.alive && e.alert && e.seen < 4 && Math.hypot(e.x - P.x, e.z - P.z) < 30) { hot = true; break; }
    st.combat = hot ? 5 : st.combat - dt;
    if (P.alive && !st.won) AU.setMusic(AI.B.st === 'intro' || AI.B.st === 'fight' || AI.B.st === 'dying' ? 'boss' : st.combat > 0 ? 'combat' : 'explore');
    if (st.won) st.wonT += dt;
    if (P.y < -30) respawn();
  }
  function move(dt) {
    const S = IN.S, sy = Math.sin(P.yaw), cy = Math.cos(P.yaw);
    const wx = -sy * S.mz + cy * S.mx, wz = -cy * S.mz - sy * S.mx, SPEED = 6.6;
    const k = 1 - Math.exp(-(P.ground ? 12 : 1.6) * dt);
    P.vx += (wx * SPEED - P.vx) * k; P.vz += (wz * SPEED - P.vz) * k;
    P.coyote = P.ground ? 0.12 : P.coyote - dt;
    if (S.jumpQ) { P.jumpBuf = 0.15; S.jumpQ = false; } else P.jumpBuf -= dt;
    if (P.jumpBuf > 0 && P.coyote > 0) { P.vy = 6.4; P.ground = false; P.coyote = 0; P.jumpBuf = 0; AU.play('jump', { vol: 0.5 }); }
    const ox = P.x, oz = P.z;
    const r = LV.collide(P.x + P.vx * dt, P.z + P.vz * dt, 0.38, P.y, P.ground ? 0.62 : 0.35, 1.75, false);
    P.x = r[0]; P.z = r[1];
    // push out of enemies
    for (const e of AI.list) { if (!e.alive || Math.abs(e.y - P.y) > 2) continue; const dx = P.x - e.x, dz = P.z - e.z, d = Math.hypot(dx, dz), m = e.d.r + 0.4; if (d < m && d > 1e-4) { P.x = e.x + dx / d * m; P.z = e.z + dz / d * m; } }
    const r2 = LV.collide(P.x, P.z, 0.38, P.y, 0.62, 1.75, false); P.x = r2[0]; P.z = r2[1];
    const mvx = (P.x - ox) / dt, mvz = (P.z - oz) / dt;
    if (Math.abs(mvx) < Math.abs(P.vx)) P.vx = mvx; if (Math.abs(mvz) < Math.abs(P.vz)) P.vz = mvz;
    const fl = LV.floorAt(P.x, P.z), ce = LV.ceilAt(P.x, P.z);
    if (P.ground) {
      const d = fl - P.y;
      if (d > 0 && d <= 0.65) { P.eyeOff -= d; P.y = fl; }
      else if (d <= 0 && d > -0.5) P.y = fl;
      else if (d <= -0.5) { P.ground = false; P.vy = 0; }
    }
    if (!P.ground) {
      P.vy -= 18 * dt; P.y += P.vy * dt;
      if (P.y + 1.75 > ce && P.vy > 0) { P.y = ce - 1.75; P.vy = 0; }
      if (P.y <= fl) { const imp = -P.vy; P.y = fl; P.vy = 0; P.ground = true; if (imp > 4) { AU.play('land', { vol: Math.min(1, imp / 10) }); P.eyeOff -= Math.min(0.3, imp * 0.03); } }
    }
    P.eyeOff += (0 - P.eyeOff) * Math.min(1, dt * 10);
    const sp = Math.hypot(P.vx, P.vz);
    if (P.ground && sp > 0.8) {
      P.bobT += dt * sp * 1.5;
      const ph = Math.floor(P.bobT / PI); if (ph !== P.stepPh) { P.stepPh = ph; AU.play('step', { vol: 0.22 + sp * 0.02, verb: 0.05 }); }
    }
  }
  function respawn() {
    const c = st.cp;
    place(c.c); P.alive = true; P.hp = Math.max(60, c.hp); P.sh = Math.max(P.sh, c.sh); P.deadT = 0; P.wTo = -1; P.cd = 0.3; P.eyeOff = 0;
    if (P.have[1]) P.ammo.shells = Math.max(P.ammo.shells, 10); if (P.have[2]) P.ammo.bolts = Math.max(P.ammo.bolts, 60); if (P.have[3]) P.ammo.cores = Math.max(P.ammo.cores, 3);
    for (const e of AI.list) {
      if (!e.alive || e.gen === 'boss') continue;
      e.x = e.home[0]; e.z = e.home[1]; const f = LV.floorAt(e.x, e.z); e.y = e.d.flyer ? f + 2.4 : f;
      e.hp = e.d.hp; e.alert = false; e.vx = e.vz = e.vy = 0; e.charge = 0; e.burst = 0; e.seen = 99; e.vis = false; e.atk = 1.5; e.pain = 0;
    }
    AI.proj.length = 0;
    if (AI.B.st !== 'dead') { AI.bossReset(); arenaDoor.locked = false; bossBar = false; }
    FX.clear(); st.shakeA = 0; st.hurtA = 0; st.dmgDirs.length = 0; st.combat = 0;
    msg('Back at the checkpoint', 2); IN.reset();
  }
  return {
    WPN, MAXA, P, st, items, IT, newGame, update, hurt, shake, noiseAt, eye, drop, onKill, onBossDead, shotDoor, respawn, switchTo, msg, banner,
    get bossBar() { return bossBar; }, get arenaDoor() { return arenaDoor; },
  };
})();
