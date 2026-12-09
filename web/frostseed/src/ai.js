// ---------- enemies, the Frost Bloom, projectiles (all original designs) ----------
const AI = (() => {
  const ET = {
    splinter: { name: 'Splinter', hp: 40, r: 0.42, hs: [[0.8, 0.55]], hover: 0.75, speed: 5.4, acc: 9, walker: true, sight: 26, melee: { range: 1.25, dmg: 8, cd: 0.85 }, mass: 0.6, pain: 0.7, debris: 7, size: 0.5, em: [1.3, 0.3, 0.9], drops: [['bolts', 0.12], ['shells', 0.1], ['health', 0.08]] },
    lantern: { name: 'Lantern', hp: 55, r: 0.55, hs: [[0, 0.72]], flyer: true, speed: 3.6, acc: 3, sight: 30, shot: { cd: [1.5, 2.6], speed: 10, kind: 'orb', charge: 0.45 }, keep: [5, 10], mass: 0.9, pain: 0.5, debris: 6, size: 0.6, em: [1.8, 0.5, 1.4], drops: [['bolts', 0.2], ['shield', 0.08]] },
    warden: { name: 'Warden', hp: 300, r: 0.72, hs: [[2.25, 0.82], [1.0, 0.6]], speed: 2.4, acc: 5, walker: true, sight: 32, shot: { cd: [1.8, 3.0], burst: 3, gap: 0.17, speed: 21, kind: 'bolt', charge: 0.5 }, melee: { range: 1.6, dmg: 20, cd: 1.3 }, keep: [3, 14], mass: 4, pain: 0.25, debris: 14, size: 0.9, em: [1.6, 0.35, 1.1], drops: [['medkit', 0.5], ['cores', 0.4], ['shells', 0.6]] },
  };
  const PK = {
    orb: { speed: 10, r: 0.32, dmg: 10, c: [1.0, 0.3, 0.75], s: 0.34, life: 5, light: [1, 0.3, 0.8], trail: 0.035 },
    bolt: { speed: 21, r: 0.22, dmg: 8, c: [1.6, 0.5, 0.25], s: 0.17, st: 0.28, life: 3, light: [1.2, 0.45, 0.2] },
    shard: { speed: 12.5, r: 0.3, dmg: 9, c: [0.45, 1.05, 1.5], s: 0.28, st: 0.22, life: 6, light: [0.4, 0.9, 1.3] },
    homing: { speed: 7.5, r: 0.45, dmg: 16, c: [1.3, 0.35, 1.5], s: 0.48, life: 7, home: 1.8, light: [1.1, 0.3, 1.3], trail: 0.04, shootable: true },
    flare: { speed: 27, r: 0.22, dmg: 110, splash: 3.6, c: [1.8, 0.7, 0.25], s: 0.3, life: 4, grav: 2.5, light: [1.6, 0.6, 0.2], trail: 0.012 },
  };
  const list = [], proj = [];
  let fW = null, fF = null, fCell = -2, fT = 0, uid = 0;
  const rnd = Math.random, rr = (a, b) => a + rnd() * (b - a);

  function spawn(type, x, z, o = {}) {
    const d = ET[type], f = LV.floorAt(x, z);
    const e = {
      id: ++uid, type, d, x, z, y: d.flyer ? f + 2.4 : f, vx: 0, vy: 0, vz: 0, yaw: o.yaw === undefined ? rnd() * TAU : o.yaw, hp: d.hp, alive: true,
      alert: !!o.alert, atk: 0.8 + rnd(), pain: 0, flash: 0, t: rnd() * 10, mat: o.spawned ? 0 : 1, home: [x, z], seen: 99, vis: false, pt: rnd() * 0.2,
      lx: x, ly: 0, lz: z, strafe: rnd() < 0.5 ? -1 : 1, strafeT: rr(1, 3), burst: 0, bt: 0, charge: 0, lunge: 0, walk: 0, gen: o.gen || '', aimY: 0,
    };
    list.push(e); return e;
  }
  function spawnFx(x, y, z) {
    FX.glint(x, y + 0.5, z, [1.4, 0.4, 1.2], 16, 3); FX.puff(x, y + 0.6, z, [0.9, 0.5, 1], 5, 0.6, 1.2, 0.4);
    FX.light(x, y + 1, z, [1.2, 0.4, 1.1], 7, 2, 0.8); AU.play('spawn', { x, y, z });
  }
  function center(e, k = 0) { const h = e.d.hs[k]; return [e.x, e.y + h[0] + (e.d.hover ? Math.sin(e.t * 3) * 0.08 : 0), e.z, h[1]]; }

  // ------------------------------------------------ perception
  function wake(e, shout) {
    if (e.alert || !e.alive) return;
    e.alert = true; e.atk = Math.max(e.atk, 0.5 + rnd() * 0.6);
    if (shout) {
      AU.play('alert', { x: e.x, y: e.y, z: e.z });
      for (const o of list) if (o !== e && o.alive && !o.alert && Math.hypot(o.x - e.x, o.z - e.z) < 9) wake(o, false);
    }
  }
  function noise(x, y, z, r) {
    for (const e of list) {
      if (!e.alive || e.alert) continue;
      const d = Math.hypot(e.x - x, e.z - z);
      if (d < r * 0.45 || (d < r && LV.los([e.x, e.y + 1, e.z], [x, y, z]))) wake(e, true);
    }
  }
  function perceive(e, P, dt) {
    e.pt -= dt; e.seen += dt;
    if (e.pt > 0) return;
    e.pt = 0.14 + rnd() * 0.1;
    e.vis = false;
    if (!P.alive) return;
    const c = center(e), px = P.x, py = P.y + 1.5, pz = P.z;
    const dx = px - c[0], dz = pz - c[2], d = Math.hypot(dx, py - c[1], dz);
    if (d > e.d.sight + (e.alert ? 12 : 0)) return;
    if (!e.alert) { const fx = -Math.sin(e.yaw), fz = -Math.cos(e.yaw), dot = (dx * fx + dz * fz) / (Math.hypot(dx, dz) || 1); if (dot < -0.25 && d > 6) return; }
    if (!LV.los([c[0], c[1], c[2]], [px, py, pz])) return;
    e.vis = true; e.seen = 0; e.lx = P.x; e.ly = P.y; e.lz = P.z;
    if (!e.alert) wake(e, true);
  }

  // ------------------------------------------------ steering
  const NB = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]];
  function fieldDir(e, f, out) {
    const c = LV.idx(e.x, e.z); if (c < 0 || !f || f[c] < 0) return false;
    if (f[c] === 0) return false;
    const W = LV.W, cx = c % W, cz = (c / W) | 0; let best = -1, bv = f[c];
    for (const [dx, dz] of NB) {
      const ax = cx + dx, az = cz + dz; if (ax < 0 || az < 0 || ax >= W || az >= LV.H) continue;
      const a = az * W + ax; if (f[a] < 0 || f[a] >= bv) continue;
      if (dx && dz && (LV.solid[cz * W + ax] || LV.solid[az * W + cx])) continue;
      if (!LV.canStep(c, a, !e.d.flyer)) continue;
      best = a; bv = f[a];
    }
    if (best < 0) return false;
    const tx = ((best % W) + 0.5) * LV.CS - e.x, tz = (((best / W) | 0) + 0.5) * LV.CS - e.z, l = Math.hypot(tx, tz) || 1;
    out[0] = tx / l; out[1] = tz / l; return true;
  }
  const DIR = [0, 0];
  function update(dt, attract) {
    const P = G.P;
    for (const e of list) { e.t += dt; e.flash = Math.max(0, e.flash - dt * 6); }
    if (attract) { for (const e of list) idleAnim(e, dt); updateProj(dt); return; }
    // refresh path fields toward the player
    fT -= dt;
    const pc = LV.idx(P.x, P.z);
    if (pc >= 0 && (pc !== fCell || fT <= 0) && !LV.solid[pc]) { fCell = pc; fT = 0.5; fW = LV.field(pc, true); fF = LV.field(pc, false); }
    for (let k = list.length - 1; k >= 0; k--) {
      const e = list[k];
      if (!e.alive) { list.splice(k, 1); continue; }
      if (e.mat < 1) { e.mat = Math.min(1, e.mat + dt * 1.5); continue; }
      perceive(e, P, dt);
      if (!e.alert) { idleAnim(e, dt); continue; }
      think(e, dt, P);
    }
    // separation
    for (let a = 0; a < list.length; a++) for (let b = a + 1; b < list.length; b++) {
      const e = list[a], o = list[b]; if (Math.abs(e.y - o.y) > 2.2) continue;
      const dx = e.x - o.x, dz = e.z - o.z, d = Math.hypot(dx, dz), m = e.d.r + o.d.r;
      if (d < m && d > 1e-4) { const p = (m - d) / d * 0.5, wa = o.d.mass / (e.d.mass + o.d.mass), wb = 1 - wa; e.x += dx * p * wa * 2; e.z += dz * p * wa * 2; o.x -= dx * p * wb * 2; o.z -= dz * p * wb * 2; }
    }
    updateProj(dt);
    bossUpdate(dt);
  }
  function idleAnim(e, dt) {
    if (e.d.walker) { const f = LV.floorAt(e.x, e.z); if (f < 1e3) e.y += (f - e.y) * Math.min(1, dt * 10); }
    e.yaw += Math.sin(e.t * 0.3 + e.id) * dt * 0.15;
  }
  function think(e, dt, P) {
    const d = e.d;
    e.atk -= dt; e.lunge = Math.max(0, e.lunge - dt * 3); e.pain = Math.max(0, e.pain - dt);
    const dx = P.x - e.x, dz = P.z - e.z, dist = Math.hypot(dx, dz) || 1e-3;
    let tx = 0, tz = 0, speed = d.speed;
    if (e.pain > 0) speed *= 0.25;
    const engaged = (e.vis || e.seen < 0.8) && P.alive;
    if (engaged) {
      if (d.keep) {
        e.strafeT -= dt; if (e.strafeT <= 0) { e.strafeT = rr(1.2, 3); e.strafe = -e.strafe; }
        const [kmin, kmax] = d.keep, rad = dist > kmax ? 1 : dist < kmin ? -0.8 : 0.1;
        tx = dx / dist * rad - dz / dist * e.strafe * 0.75; tz = dz / dist * rad + dx / dist * e.strafe * 0.75;
        if (d.walker && dist > kmax && fieldDir(e, fW, DIR)) { tx = DIR[0]; tz = DIR[1]; }
      } else { tx = dx / dist; tz = dz / dist; }
    } else if (fieldDir(e, d.flyer ? fF : fW, DIR)) { tx = DIR[0]; tz = DIR[1]; }
    else if (e.seen < 8) { const lx = e.lx - e.x, lz = e.lz - e.z, l = Math.hypot(lx, lz); if (l > 1) { tx = lx / l; tz = lz / l; } }
    if (!P.alive) { tx *= 0.2; tz *= 0.2; }
    const tl = Math.hypot(tx, tz); if (tl > 1) { tx /= tl; tz /= tl; }
    const k = 1 - Math.exp(-d.acc * dt);
    e.vx += (tx * speed - e.vx) * k; e.vz += (tz * speed - e.vz) * k;
    let nx = e.x + e.vx * dt, nz = e.z + e.vz * dt;
    const ht = d.flyer ? 0.5 : (e.type === 'warden' ? 2.6 : 1.5);
    const r = LV.collide(nx, nz, d.r, d.flyer ? e.y - 0.5 : e.y, 0.6, ht, !!d.flyer);
    e.vx = (r[0] - e.x) / dt; e.vz = (r[1] - e.z) / dt; e.x = r[0]; e.z = r[1];
    // keep off the player
    const pdx = e.x - P.x, pdz = e.z - P.z, pd = Math.hypot(pdx, pdz), pm = d.r + 0.42;
    if (pd < pm && pd > 1e-4 && Math.abs(e.y - P.y) < 2) { e.x = P.x + pdx / pd * pm; e.z = P.z + pdz / pd * pm; }
    // vertical
    const fl = LV.floorAt(e.x, e.z);
    if (d.flyer) {
      const ce = LV.ceilAt(e.x, e.z), ty = clamp(P.y + 1.9 + Math.sin(e.t * 1.3) * 0.5, fl + 1.1, ce - 0.9);
      e.y += (ty - e.y) * Math.min(1, dt * 1.6);
    } else if (fl < 1e3) {
      if (fl >= e.y - 0.05) { e.y += (fl - e.y) * Math.min(1, dt * 14); e.vy = 0; }
      else { e.vy -= 18 * dt; e.y += e.vy * dt; if (e.y < fl) { e.y = fl; e.vy = 0; } }
    }
    // facing
    const sp = Math.hypot(e.vx, e.vz);
    const want = engaged ? Math.atan2(-dx, -dz) : sp > 0.3 ? Math.atan2(-e.vx, -e.vz) : e.yaw;
    e.yaw += angDiff(e.yaw, want) * Math.min(1, dt * (e.type === 'warden' ? 4 : 8));
    e.walk += sp * dt;
    if (!P.alive || e.pain > 0) return;
    // melee
    const dy = P.y - e.y;
    if (d.melee && dist < d.melee.range + d.r + 0.4 && Math.abs(dy) < 1.9 && e.atk <= 0 && e.vis !== false && e.seen < 0.5) {
      e.atk = d.melee.cd; e.lunge = 1; e.vx += dx / dist * 3; e.vz += dz / dist * 3;
      G.hurt(d.melee.dmg, e.x, e.z); AU.play('slash', { x: e.x, y: e.y + 1, z: e.z }); return;
    }
    // ranged
    if (d.shot) {
      if (!e.charge && !e.burst && e.atk <= 0 && e.vis && dist < 34) { e.charge = d.shot.charge; }
      if (e.charge > 0) { e.charge -= dt; if (e.charge <= 0) { e.charge = 0; e.burst = d.shot.burst || 1; e.bt = 0; e.atk = rr(d.shot.cd[0], d.shot.cd[1]); } }
      if (e.burst > 0) { e.bt -= dt; if (e.bt <= 0) { fireAt(e, P); e.burst--; e.bt = d.shot.gap || 0; } }
    }
  }
  function muzzleOf(e) {
    if (e.type === 'warden') { const c = Math.cos(e.yaw), s = Math.sin(e.yaw), lx = 0.74, lz = -0.85; return [e.x + lx * c + lz * s, e.y + 2.5, e.z - lx * s + lz * c]; }
    const c = center(e); return c;
  }
  function fireAt(e, P) {
    const m = muzzleOf(e), k = PK[e.d.shot.kind];
    const lead = e.type === 'warden' ? 0.6 : 0.15, dist = Math.hypot(P.x - m[0], P.z - m[2]), tf = dist / k.speed;
    const tx = P.x + P.vx * tf * lead, ty = P.y + 1.1, tz = P.z + P.vz * tf * lead;
    let dx = tx - m[0], dy = ty - m[1], dz = tz - m[2]; const l = Math.hypot(dx, dy, dz);
    dx = dx / l + (rnd() - 0.5) * 0.05; dy = dy / l + (rnd() - 0.5) * 0.03; dz = dz / l + (rnd() - 0.5) * 0.05;
    shoot(m[0], m[1], m[2], dx, dy, dz, e.d.shot.kind, 'e');
    AU.play(e.type === 'warden' ? 'wshot' : 'eshot', { x: m[0], y: m[1], z: m[2] });
    FX.light(m[0], m[1], m[2], k.light, 4, 1.6, 0.12);
  }

  // ------------------------------------------------ damage
  function raySphere(ox, oy, oz, dx, dy, dz, cx, cy, cz, R) {
    const lx = cx - ox, ly = cy - oy, lz = cz - oz, tc = lx * dx + ly * dy + lz * dz;
    const d2 = lx * lx + ly * ly + lz * lz - tc * tc; if (d2 > R * R) return -1;
    const th = Math.sqrt(R * R - d2), t = tc - th; return t >= 0 ? t : (tc + th >= 0 ? 0 : -1);
  }
  // nearest enemy/boss/shootable projectile along a ray; returns {t, e|boss|p}
  const RH = { t: 0, e: null, boss: false, p: null };
  function rayHit(ox, oy, oz, dx, dy, dz, maxT) {
    RH.t = maxT; RH.e = null; RH.boss = false; RH.p = null;
    for (const e of list) {
      if (!e.alive || e.mat < 0.6) continue;
      for (let k = 0; k < e.d.hs.length; k++) { const c = center(e, k), t = raySphere(ox, oy, oz, dx, dy, dz, c[0], c[1], c[2], c[3]); if (t >= 0 && t < RH.t) { RH.t = t; RH.e = e; } }
    }
    if (B.st === 'fight' || B.st === 'intro') { const t = raySphere(ox, oy, oz, dx, dy, dz, B.x, B.y, B.z, 1.75); if (t >= 0 && t < RH.t) { RH.t = t; RH.e = null; RH.boss = true; } }
    for (const p of proj) if (p.k.shootable) { const t = raySphere(ox, oy, oz, dx, dy, dz, p.x, p.y, p.z, p.k.r + 0.25); if (t >= 0 && t < RH.t) { RH.t = t; RH.e = null; RH.boss = false; RH.p = p; } }
    return RH;
  }
  function damage(e, dmg, dx, dz) {
    if (!e.alive) return;
    e.hp -= dmg; e.flash = 1; e.seen = 0; e.lx = G.P.x; e.lz = G.P.z;
    if (!e.alert) wake(e, true);
    const kb = Math.min(6, dmg / e.d.mass * 0.09); e.vx += dx * kb; e.vz += dz * kb;
    if (rnd() < e.d.pain * Math.min(1, dmg / 20)) e.pain = 0.16;
    const c = center(e);
    AU.play('hit', { x: c[0], y: c[1], z: c[2], gap: 0.04 });
    if (e.hp <= 0) kill(e);
  }
  function kill(e) {
    e.alive = false;
    const c = center(e), em = e.d.em;
    FX.glint(c[0], c[1], c[2], [em[0] * 0.8, em[1] * 0.8, em[2] * 0.8], 18, 5);
    FX.addDebris(c[0], c[1], c[2], e.d.debris, e.d.size, em, 3.5 + e.d.size * 2);
    FX.puff(c[0], c[1], c[2], [0.8, 0.6, 0.9], 4, e.d.size * 1.2, 1.1, 0.35);
    FX.light(c[0], c[1], c[2], [em[0] * 0.7, em[1] * 0.7, em[2] * 0.7], 6, 2.2, 0.4);
    AU.play('shatter', { x: c[0], y: c[1], z: c[2] });
    G.onKill(e);
    for (const [it, ch] of e.d.drops) if (rnd() < ch) { G.drop(it, e.x + (rnd() - 0.5) * 0.6, e.z + (rnd() - 0.5) * 0.6); if (e.type !== 'warden') break; }
  }
  // splash damage from explosions
  function splash(x, y, z, R, dmg, selfScale = 0.35) {
    const P = G.P;
    for (const e of list.slice()) {
      if (!e.alive) continue; const c = center(e), d = Math.hypot(c[0] - x, c[1] - y, c[2] - z) - c[3] * 0.5;
      if (d < R && LV.los([x, y, z], [c[0], c[1], c[2]])) { const f = Math.pow(1 - Math.max(0, d) / R, 0.6), l = Math.hypot(c[0] - x, c[2] - z) || 1; damage(e, dmg * f, (c[0] - x) / l, (c[2] - z) / l); }
    }
    if (B.st === 'fight') { const d = Math.hypot(B.x - x, B.y - y, B.z - z) - 1.5; if (d < R) hitBoss(dmg * Math.pow(1 - Math.max(0, d) / R, 0.6), x, y, z); }
    if (P.alive) {
      const d = Math.hypot(P.x - x, P.y + 0.9 - y, P.z - z);
      if (d < R && LV.los([x, y, z], [P.x, P.y + 1.2, P.z])) {
        const f = 1 - d / R, l = Math.hypot(P.x - x, P.z - z) || 1;
        if (selfScale > 0) G.hurt(dmg * f * selfScale, x, z, true);
        P.vx += (P.x - x) / l * f * 9; P.vz += (P.z - z) / l * f * 9; P.vy += f * 5; P.ground = false;
      }
    }
  }

  // ------------------------------------------------ projectiles
  function shoot(x, y, z, dx, dy, dz, kind, own, o = {}) {
    const k = PK[kind], l = Math.hypot(dx, dy, dz) || 1, sp = o.speed || k.speed;
    const p = { x, y, z, vx: dx / l * sp, vy: dy / l * sp, vz: dz / l * sp, k, kind, own, t: 0, tr: 0, dmg: o.dmg || k.dmg, s: k.s, st: k.st || 0, r: k.c[0], g: k.c[1], b: k.c[2], a: 0 };
    proj.push(p); return p;
  }
  function impact(p, x, y, z, nx, ny, nz) {
    const k = p.k;
    if (k.splash) { FX.explosion(x + nx * 0.2, y + ny * 0.2, z + nz * 0.2, 1); AU.play('boom', { x, y, z, range: 70 }); splash(x + nx * 0.2, y + ny * 0.2, z + nz * 0.2, k.splash, p.dmg); G.shake(0.5 * Math.max(0, 1 - Math.hypot(G.P.x - x, G.P.z - z) / 14)); G.noiseAt(x, y, z, 20); return; }
    if (p.kind === 'orb' || p.kind === 'homing') { FX.puff(x, y, z, k.c, 3, 0.4, 0.6, 0.3); FX.glint(x, y, z, k.c, 6, 3); }
    else FX.sparks(x, y, z, nx, ny, nz, k.c, 7, 5);
    FX.light(x, y, z, k.light, 3.5, 1.4, 0.18);
  }
  function segSphere(ox, oy, oz, sx, sy, sz, cx, cy, cz, R) {
    const l2 = sx * sx + sy * sy + sz * sz; let t = l2 > 0 ? ((cx - ox) * sx + (cy - oy) * sy + (cz - oz) * sz) / l2 : 0; t = clamp(t, 0, 1);
    const px = ox + sx * t - cx, py = oy + sy * t - cy, pz = oz + sz * t - cz; return px * px + py * py + pz * pz <= R * R;
  }
  function updateProj(dt) {
    const P = G.P;
    for (let i = proj.length - 1; i >= 0; i--) {
      const p = proj[i], k = p.k; p.t += dt;
      if (p.t > k.life) { proj.splice(i, 1); continue; }
      if (k.home && P.alive) {
        const tx = P.x - p.x, ty = P.y + 1.1 - p.y, tz = P.z - p.z, tl = Math.hypot(tx, ty, tz) || 1, sp = Math.hypot(p.vx, p.vy, p.vz);
        const a = Math.min(1, k.home * dt); p.vx += (tx / tl * sp - p.vx) * a; p.vy += (ty / tl * sp - p.vy) * a; p.vz += (tz / tl * sp - p.vz) * a;
      }
      if (k.grav) p.vy -= k.grav * dt;
      if (k.trail) { p.tr -= dt; if (p.tr <= 0) { p.tr = k.trail; FX.spawn({ x: p.x, y: p.y, z: p.z, vx: (rnd() - 0.5) * 0.4, vy: (rnd() - 0.5) * 0.4, vz: (rnd() - 0.5) * 0.4, s0: k.s * 0.7, s1: k.s * 0.15, c: [k.c[0] * 0.6, k.c[1] * 0.6, k.c[2] * 0.6], life: 0.35 }); } }
      const sp = Math.hypot(p.vx, p.vy, p.vz), steps = Math.max(1, Math.ceil(sp * dt / 0.3)), h = dt / steps;
      let dead = false;
      for (let s = 0; s < steps && !dead; s++) {
        const sx = p.vx * h, sy = p.vy * h, sz = p.vz * h, len = sp * h;
        const w = LV.ray(p.x, p.y, p.z, p.vx / sp, p.vy / sp, p.vz / sp, len, 0);
        const wt = w ? w.t : len, wn = w ? [w.n[0], w.n[1], w.n[2]] : null, wcell = w ? w.cell : -1;
        const f = wt / len, ex = sx * f, ey = sy * f, ez = sz * f;
        if (p.own === 'e') {
          if (P.alive && (segSphere(p.x, p.y, p.z, ex, ey, ez, P.x, P.y + 0.55, P.z, k.r + 0.4) || segSphere(p.x, p.y, p.z, ex, ey, ez, P.x, P.y + 1.35, P.z, k.r + 0.4))) {
            G.hurt(p.dmg, p.x - p.vx, p.z - p.vz); impact(p, p.x, p.y, p.z, -p.vx / sp, -p.vy / sp, -p.vz / sp); dead = true; break;
          }
        } else {
          let hitE = null;
          for (const e of list) { if (!e.alive) continue; for (let q = 0; q < e.d.hs.length; q++) { const c = center(e, q); if (segSphere(p.x, p.y, p.z, ex, ey, ez, c[0], c[1], c[2], c[3] + k.r)) { hitE = e; break; } } if (hitE) break; }
          const hitB = B.st === 'fight' && segSphere(p.x, p.y, p.z, ex, ey, ez, B.x, B.y, B.z, 1.75 + k.r);
          if (hitE || hitB) {
            if (!k.splash) { if (hitE) damage(hitE, p.dmg, p.vx / sp, p.vz / sp); else hitBoss(p.dmg, p.x, p.y, p.z); }
            impact(p, p.x, p.y, p.z, -p.vx / sp, -p.vy / sp, -p.vz / sp); dead = true; break;
          }
        }
        if (w) {
          p.x += ex; p.y += ey; p.z += ez;
          if (p.own === 'p' && wcell >= 0 && LV.kind[wcell] === 2) G.shotDoor(wcell);
          impact(p, p.x, p.y, p.z, wn[0], wn[1], wn[2]); dead = true; break;
        }
        p.x += sx; p.y += sy; p.z += sz;
      }
      if (dead) proj.splice(i, 1);
    }
  }

  // ------------------------------------------------ the Frost Bloom
  const BX = 41 * LV.CS, BZ = 9.5 * LV.CS;
  const B = { st: 'dormant', hp: 2600, max: 2600, x: BX, y: 1.6, z: BZ, t: 0, open: 0, spin: 0, ring: 0, atk: 'idle', at: 0, next: 2, flash: 0, armor: false, phase: 1, ai: 0, ang: 0, glow: 0.3, fired: 0, tel: false };
  const PLAN = { 1: ['ring', 'volley', 'ring', 'volley', 'summon'], 2: ['spiral', 'volley', 'ring', 'summon', 'volley', 'spiral'], 3: ['homing', 'spiral', 'ring', 'volley', 'summon', 'homing', 'ring'] };
  const ADDS = [[36.5, 3.5], [45.5, 3.5], [36.5, 15.5], [45.5, 15.5], [41, 3], [41, 16]];
  function bossReset() {
    Object.assign(B, { st: 'dormant', hp: B.max, y: 1.6, x: BX, z: BZ, t: 0, open: 0, atk: 'idle', at: 0, next: 2, armor: false, phase: 1, ai: 0, flash: 0, glow: 0.3 });
    for (let k = list.length - 1; k >= 0; k--) if (list[k].gen === 'boss') list.splice(k, 1);
    for (let k = proj.length - 1; k >= 0; k--) if (proj[k].own === 'e') proj.splice(k, 1);
  }
  function bossStart() { if (B.st !== 'dormant') return; B.st = 'intro'; B.t = 0; AU.play('roar', { x: B.x, y: 3, z: B.z, range: 90, verb: 0.6 }); G.shake(0.6); }
  function hitBoss(dmg, x, y, z) {
    if (B.st !== 'fight') { if (B.st === 'intro') FX.sparks(x, y, z, 0, 1, 0, [0.6, 1, 1.4], 5, 4); return; }
    if (B.armor) { dmg *= 0.12; FX.sparks(x, y, z, 0, 1, 0, [0.7, 1.1, 1.5], 6, 6); AU.play('ricochet', { x, y, z, gap: 0.08 }); }
    else AU.play('hit', { x, y, z, gap: 0.05, rate: 0.6 });
    B.hp -= dmg; B.flash = 1;
    if (B.hp <= 0) { B.hp = 0; B.st = 'dying'; B.t = 0; B.atk = 'idle'; AU.play('roar', { x: B.x, y: B.y, z: B.z, range: 90, rate: 0.8 }); for (const e of list) if (e.gen === 'boss' && e.alive) kill(e); }
  }
  function ringDir(a, out) { // horizontal angle a, pitched toward the player's height
    const P = G.P, d = Math.max(3, Math.hypot(P.x - B.x, P.z - B.z)), vy = (P.y + 1.0 - B.y) / d;
    out[0] = Math.cos(a); out[1] = vy; out[2] = Math.sin(a); return out;
  }
  const RD = [0, 0, 0];
  function bShard(a, kind = 'shard', spd) { ringDir(a, RD); const l = Math.hypot(RD[0], RD[1], RD[2]); shoot(B.x + RD[0] / l * 2.2, B.y + RD[1] / l * 2.2, B.z + RD[2] / l * 2.2, RD[0], RD[1], RD[2], kind, 'e', spd ? { speed: spd } : {}); }
  function bossUpdate(dt) {
    const P = G.P;
    B.flash = Math.max(0, B.flash - dt * 5);
    if (B.st === 'dormant' || B.st === 'dead') { B.open += (0 - B.open) * Math.min(1, dt * 2); return; }
    B.t += dt;
    if (B.st === 'intro') {
      B.y = lerp(1.6, 5.5, sstep(0, 2.6, B.t)); B.open = sstep(1.2, 3, B.t); B.ring += dt * 0.6; B.glow = 0.3 + 0.7 * sstep(0, 2, B.t);
      if (B.t > 3.2) { B.st = 'fight'; B.next = 1.2; B.t = 0; }
      return;
    }
    if (B.st === 'dying') {
      B.ring += dt * 3; B.spin += dt * 2; B.open += (1.35 - B.open) * dt * 2; B.y += dt * 0.25; B.flash = 0.5 + 0.5 * Math.sin(B.t * 40);
      B.ex = (B.ex || 0) - dt;
      if (B.ex <= 0) { B.ex = 0.14; const a = rnd() * TAU, e = rnd() * PI - PI / 2; FX.explosion(B.x + Math.cos(a) * Math.cos(e) * 1.8, B.y + Math.sin(e) * 1.8, B.z + Math.sin(a) * Math.cos(e) * 1.8, 0.6, [1.2, 0.4, 1.4]); AU.play('boom', { x: B.x, y: B.y, z: B.z, range: 90, gap: 0.1, rate: 1.3 }); G.shake(0.25); }
      if (B.t > 3.4) {
        B.st = 'dead';
        FX.explosion(B.x, B.y, B.z, 2.4, [1.3, 0.6, 1.6]); FX.addDebris(B.x, B.y, B.z, 40, 1.6, [1.6, 0.5, 1.4], 9, 4); FX.glint(B.x, B.y, B.z, [1.4, 0.6, 1.6], 60, 9);
        AU.play('shatter', { x: B.x, y: B.y, z: B.z, range: 120, rate: 0.6, vary: false }); AU.play('boom', { x: B.x, y: B.y, z: B.z, range: 120, rate: 0.7 });
        G.shake(1.2); G.onBossDead();
      }
      return;
    }
    // fight
    const fr = B.hp / B.max; B.phase = fr > 0.66 ? 1 : fr > 0.33 ? 2 : 3;
    B.ring += dt * (0.5 + B.phase * 0.35); B.spin += dt * 0.15 * B.phase;
    B.x = BX + Math.sin(B.t * 0.4) * 2.2; B.z = BZ + Math.cos(B.t * 0.31) * 2.2; B.y = 5.5 + Math.sin(B.t * 1.1) * 0.4;
    B.open += ((B.armor ? 0.08 : 1) - B.open) * Math.min(1, dt * 3);
    B.glow += ((B.tel ? 1 : 0.35) - B.glow) * Math.min(1, dt * 5);
    if (!P.alive) { B.atk = 'idle'; B.tel = false; return; }
    if (B.atk === 'idle') {
      B.next -= dt;
      if (B.next <= 0) {
        const plan = PLAN[B.phase]; let a = plan[B.ai++ % plan.length];
        if (a === 'summon' && list.filter(e => e.gen === 'boss').length >= 4) a = 'volley';
        B.atk = a; B.at = 0; B.fired = 0; B.ang = Math.atan2(P.z - B.z, P.x - B.x);
        if (a === 'ring' || a === 'spiral') AU.play('charge', { x: B.x, y: B.y, z: B.z, range: 90 });
      }
      return;
    }
    B.at += dt; const at = B.at, ph = B.phase;
    if (B.atk === 'ring') {
      B.tel = at < 0.7;
      const waves = ph === 1 ? 2 : 3, n = ph === 1 ? 14 : ph === 2 ? 18 : 22;
      if (at > 0.7 + B.fired * 0.5 && B.fired < waves) { for (let k = 0; k < n; k++) bShard(B.ang + (k + B.fired * 0.5) / n * TAU); B.fired++; AU.play('burst', { x: B.x, y: B.y, z: B.z, range: 90 }); FX.light(B.x, B.y, B.z, [0.5, 1, 1.5], 12, 2.5, 0.3); }
      if (at > 0.7 + waves * 0.5 + 0.3) end(1.5 - ph * 0.25);
    } else if (B.atk === 'volley') {
      B.tel = at < 0.4;
      const n = ph === 1 ? 5 : 7;
      if (at > 0.4 + B.fired * 0.09 && B.fired < n) {
        const tx = P.x - B.x, tz = P.z - B.z, a = Math.atan2(tz, tx) + (B.fired - (n - 1) / 2) * 0.11;
        ringDir(a, RD); shoot(B.x + RD[0] * 2, B.y - 0.5, B.z + RD[2] * 2, RD[0], RD[1], RD[2], 'orb', 'e', { speed: 13 }); B.fired++; AU.play('eshot', { x: B.x, y: B.y, z: B.z, range: 90, gap: 0.05 });
      }
      if (B.fired >= n && at > 0.4 + n * 0.09 + 0.3) end(1.3 - ph * 0.2);
    } else if (B.atk === 'spiral') {
      B.tel = at < 0.6;
      if (at > 0.6 && at < 3.2) { while (B.fired < (at - 0.6) / 0.08) { B.ang += 0.37 * (ph === 3 ? -1 : 1); bShard(B.ang, 'shard', 11); if (ph === 3) bShard(B.ang + PI, 'shard', 11); B.fired++; } if (B.fired % 6 === 1) AU.play('burst', { x: B.x, y: B.y, z: B.z, range: 90, gap: 0.3, rate: 1.4 }); }
      if (at > 3.5) end(1.4);
    } else if (B.atk === 'summon') {
      B.armor = at < 2.6; B.tel = at > 0.4 && at < 1.0;
      if (at > 1.0 && !B.fired) {
        B.fired = 1; const n = ph === 1 ? 2 : 3, picks = ADDS.slice().sort(() => rnd() - 0.5);
        for (let k = 0; k < n; k++) { const [cx, cz] = picks[k]; const e = spawn('splinter', cx * LV.CS, cz * LV.CS, { alert: true, spawned: true, gen: 'boss' }); spawnFx(e.x, e.y, e.z); }
        if (ph >= 2) { const [cx, cz] = picks[n]; const e = spawn('lantern', cx * LV.CS, cz * LV.CS, { alert: true, spawned: true, gen: 'boss' }); spawnFx(e.x, e.y - 2, e.z); }
        AU.play('roar', { x: B.x, y: B.y, z: B.z, range: 90, rate: 1.25 });
      }
      if (at > 3) { B.armor = false; end(1.0); }
    } else if (B.atk === 'homing') {
      B.tel = at < 0.5;
      if (at > 0.5 + B.fired * 0.35 && B.fired < 3) { const a = B.ang + (B.fired - 1) * 0.8; ringDir(a, RD); shoot(B.x + RD[0] * 2, B.y, B.z + RD[2] * 2, RD[0], 0.4, RD[2], 'homing', 'e'); B.fired++; AU.play('eshot', { x: B.x, y: B.y, z: B.z, range: 90, rate: 0.7 }); }
      if (B.fired >= 3 && at > 1.8) end(1.6);
    }
  }
  function end(pause) { B.atk = 'idle'; B.tel = false; B.next = pause; }
  function clearAll() { list.length = 0; proj.length = 0; }
  return { ET, PK, list, proj, B, spawn, spawnFx, update, noise, rayHit, damage, kill, hitBoss, splash, shoot, impact, center, wake, bossStart, bossReset, clearAll };
})();
