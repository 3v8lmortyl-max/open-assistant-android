// ---------- scene: draws world, doors, actors, pickups, effects, viewmodel; title flythrough camera ----------
const SC = (() => {
  const CS = LV.CS, GM = {};
  let probes = null;
  const M = tmpM(), MB = tmpM(), MH = tmpM(), MK = tmpM(), MT = tmpM(), MC = tmpM();
  const PRB = new Float32Array(7);
  const fogNow = [0.04, 0.06, 0.09];
  const FOGC = { lab: [0.035, 0.04, 0.05], service: [0.03, 0.035, 0.045], atrium: [0.045, 0.07, 0.1], storage: [0.025, 0.04, 0.055], pump: [0.06, 0.04, 0.025], core: [0.06, 0.025, 0.06] };
  const opt = { exposure: 1.6 };
  function init(pr) {
    probes = pr;
    const up = m => GFX.objMesh(m);
    GM.doorA = up(MD.door.a); GM.doorB = up(MD.door.b);
    GM.sp = { body: up(MD.splinter.body), blades: up(MD.splinter.blades), eye: up(MD.splinter.eye) };
    GM.ln = { core: up(MD.lantern.core), ring: up(MD.lantern.ring), spikes: up(MD.lantern.spikes) };
    GM.wd = {}; for (const k in MD.warden) GM.wd[k] = up(MD.warden[k]);
    GM.bs = {}; for (const k in MD.boss) GM.bs[k] = up(MD.boss[k]);
    GM.W = MD.W.map(w => ({ body: up(w.body), emis: up(w.emis) }));
    GM.P = {}; for (const k in MD.P) GM.P[k] = { body: up(MD.P[k].body), emis: up(MD.P[k].emis) };
    GM.shard = up(PR.crystal(0.1, 0.34, 0.2, 4, 0.5));
  }
  // light probe: bilinear over the four nearest open cells
  function probeAt(x, y, z, out, str = 0.7, lift = 0.03) {
    const W = LV.W, fx = x / CS - 0.5, fz = z / CS - 0.5, x0 = Math.floor(fx), z0 = Math.floor(fz), tx = fx - x0, tz = fz - z0;
    let r = 0, g = 0, b = 0, dx = 0, dy = 0, dz = 0, ws = 0;
    for (let k = 0; k < 4; k++) {
      const cx = x0 + (k & 1), cz = z0 + (k >> 1); if (cx < 0 || cz < 0 || cx >= W || cz >= LV.H) continue;
      const i = cz * W + cx; if (LV.kind[i] !== 1 && LV.kind[i] !== 2) continue;
      const w = ((k & 1) ? tx : 1 - tx) * ((k >> 1) ? tz : 1 - tz) + 1e-4, o = i * 6;
      r += probes[o] * w; g += probes[o + 1] * w; b += probes[o + 2] * w; dx += probes[o + 3] * w; dy += probes[o + 4] * w; dz += probes[o + 5] * w; ws += w;
    }
    if (ws > 0) { r /= ws; g /= ws; b /= ws; } else { r = g = b = 0.15; dy = 1; }
    const l = Math.hypot(dx, dy, dz) || 1;
    out[0] = r + lift; out[1] = g + lift; out[2] = b + lift * 1.2; out[3] = dx / l; out[4] = dy / l; out[5] = dz / l; out[6] = str; return out;
  }
  const scl = (c, k) => [c[0] * k, c[1] * k, c[2] * k];
  const TINT = new Float32Array(4), GT = new Float32Array([0.3, 0.3, 0.3, 0]);
  const tint = f => { TINT[0] = TINT[1] = TINT[2] = 1; TINT[3] = f; return TINT; };

  // ---------------------------------------------- doors
  const DOOREM = { plain: [0.3, 1.2, 1.5], red: [1.9, 0.3, 0.25], gold: [1.8, 1.25, 0.3], exit: [0.3, 1.7, 0.9], oneway: [0.3, 1.2, 1.5], secret: [0, 0, 0] };
  const LOCKEM = [1.9, 0.25, 0.2];
  function drawDoors() {
    for (const d of LV.doors) {
      const cx = (d.x + 0.5) * CS, cz = (d.z + 0.5) * CS, f = LV.reg[d.i].f;
      if (d.open > 0.995 || !GFX.sphereVisible(cx, f + 1.5, cz, 2.2)) continue;
      const yaw = d.ew ? 0 : PI / 2, sy = Math.sin(yaw), cy = Math.cos(yaw), off = d.open * 0.98;
      probeAt(cx, f + 1.5, cz, PRB, 0.5, 0.06);
      let mat = 'door', em = DOOREM[d.type];
      if (d.type === 'secret') mat = d.x === 3 ? 'concrete' : 'panel';
      else if (d.locked || (d.type === 'exit' && !G.st.bossDead) || (d.type === 'oneway' && !d.unlocked && G.P.x > cx) || ((d.type === 'red' || d.type === 'gold') && !G.st.keys[d.type] && false)) em = LOCKEM;
      M4.trs(M, cx + sy * off, f, cz + cy * off, yaw); GFX.drawObj(GM.doorA, mat, M, PRB, em);
      M4.trs(M, cx + sy * (-1 - off), f, cz + cy * (-1 - off), yaw); GFX.drawObj(GM.doorB, mat, M, PRB, em);
    }
  }
  // ---------------------------------------------- pickups
  const BODY = { health: 'skin', medkit: 'skin', shield: 'steel', shells: 'gun', bolts: 'gun', cores: 'gun', keyRed: 'gun', keyGold: 'gun', scatter: 'gun', coil: 'gun', flare: 'gun' };
  function drawItems(spr, t) {
    for (const it of G.items) {
      if (it.taken) continue;
      const def = MD.P[it.type]; if (!def) continue;
      const y = it.y + 0.55 + Math.sin(it.t * 2.2) * 0.08 + it.pop * 0.7;
      if (!GFX.sphereVisible(it.x, y, it.z, 0.9)) continue;
      const s = def.scale * (1 - it.pop * 0.5);
      M4.trs(M, it.x, y, it.z, it.t * 1.6, def.tilt ? PI / 2 : 0, 0, s);
      probeAt(it.x, y, it.z, PRB, 0.6, 0.08);
      GFX.drawObj(GM.P[it.type].body, BODY[it.type], M, PRB);
      GFX.drawObj(GM.P[it.type].emis, 'glow', M, PRB, scl(def.em, 0.8 + 0.3 * Math.sin(it.t * 4)), GT);
      spr.push(halo(it.x, it.y + 0.1, it.z, 0.7, def.em, 0.12));
    }
  }
  // per-frame scratch sprites
  const HP = []; let hpn = 0;
  function halo(x, y, z, s, c, k) {
    const h = HP[hpn] || (HP[hpn] = { x: 0, y: 0, z: 0, s: 0, r: 0, g: 0, b: 0, a: 0, st: 0, vx: 0, vy: 0, vz: 0 }); hpn++;
    h.x = x; h.y = y; h.z = z; h.s = s; h.r = c[0] * k; h.g = c[1] * k; h.b = c[2] * k; h.a = 0; h.st = 0; return h;
  }
  // ---------------------------------------------- enemies
  function drawEnemies(spr) {
    for (const e of AI.list) {
      if (!e.alive) continue;
      const c = AI.center(e), rad = e.type === 'warden' ? 2 : 1.2;
      if (!GFX.sphereVisible(c[0], c[1], c[2], rad)) continue;
      const s = sstep(0, 1, e.mat), fl = tint(e.flash * 0.9);
      probeAt(e.x, c[1], e.z, PRB, 0.7, 0.07);
      const em = e.d.em;
      if (e.type === 'splinter') {
        M4.trs(M, c[0], c[1], c[2], e.yaw, -e.lunge * 0.6, Math.sin(e.t * 2) * 0.1, s * 1.1);
        GFX.drawObj(GM.sp.body, 'crystal', M, PRB, em, fl);
        M4.trs(M, c[0], c[1], c[2], e.t * (e.alert ? 7 : 2) + e.id, 0, 0, s); GFX.drawObj(GM.sp.blades, 'crystal', M, PRB, em, fl);
        const sy = Math.sin(e.yaw), cy = Math.cos(e.yaw);
        M4.trs(M, c[0] - sy * 0.22 * s, c[1] + 0.12 * s, c[2] - cy * 0.22 * s, 0, 0, 0, s); GFX.drawObj(GM.sp.eye, 'glow', M, PRB, e.alert ? [2.6, 1.4, 0.4] : [0.8, 1.2, 1.6]);
      } else if (e.type === 'lantern') {
        const ch = e.charge > 0 ? 1 - e.charge / e.d.shot.charge : 0;
        M4.trs(M, c[0], c[1], c[2], e.t, 0, 0, s * (1 + ch * 0.25)); GFX.drawObj(GM.ln.core, 'glow', M, PRB, scl(em, 0.7 + ch * 1.6), fl);
        M4.trs(M, c[0], c[1], c[2], e.yaw, PI / 2 + Math.sin(e.t) * 0.4, e.t * 2, s); GFX.drawObj(GM.ln.ring, 'steel', M, PRB, null, fl);
        M4.trs(M, c[0], c[1], c[2], e.t * 0.7, e.t * 0.5, 0, s); GFX.drawObj(GM.ln.spikes, 'crystal', M, PRB, em, fl);
        spr.push(halo(c[0], c[1], c[2], 0.9 + ch * 0.6, em, 0.18 + ch * 0.25));
      } else drawWarden(e, s, fl, spr);
    }
  }
  function part(gm, mat, parent, x, y, z, yaw, pitch, roll, em, fl, s = 1) { M4.trs(MT, x, y, z, yaw, pitch, roll, s); M4.mul(MC, parent, MT); GFX.drawObj(gm, mat, MC, PRB, em, fl); return MC; }
  function drawWarden(e, s, fl, spr) {
    const W = GM.wd, em = e.d.em, ph = e.walk * 2.0, br = Math.sin(e.t * 2) * 0.02;
    M4.trs(MB, e.x, e.y, e.z, e.yaw, 0, 0, s);
    const ch = e.charge > 0 ? 1 - e.charge / e.d.shot.charge : (e.burst > 0 ? 1 : 0);
    part(W.pelvis, 'gun', MB, 0, 1.78, 0, 0, 0, 0, null, fl);
    part(W.torso, 'skin', MB, 0, 2.36 + br, 0, 0, -0.08 - e.lunge * 0.2, 0, em, fl);
    part(W.chest, 'crystal', MB, 0, 2.45 + br, -0.5, 0, -PI / 2, 0, scl(em, 1 + ch), fl);
    part(W.head, 'skin', MB, 0, 3.05 + br, -0.03, 0, 0, 0, em, fl);
    part(W.visor, 'glow', MB, 0, 3.1 + br, -0.18, 0, 0, 0, e.alert ? [2.6, 0.9, 0.3] : [0.6, 1.2, 1.6], fl);
    for (const sx of [-1, 1]) part(W.shoulder, 'steel', MB, sx * 0.66, 2.78 + br, 0, 0, 0, 0, null, fl);
    const aim = clamp(Math.atan2(G.P.y + 1.1 - (e.y + 2.5), Math.max(1, Math.hypot(G.P.x - e.x, G.P.z - e.z))), -0.6, 0.6);
    part(W.cannon, 'gun', MB, 0.74, 2.5, -0.45, 0, -PI / 2 + aim, 0, null, fl);
    part(W.muzzle, 'glow', MB, 0.74, 2.5 + Math.sin(aim) * 0.4, -0.85, 0, -PI / 2 + aim, 0, ch > 0 ? [2.6, 1.0, 0.4] : [0.6, 0.2, 0.15], fl);
    part(W.blade, 'crystal', MB, -0.76, 2.35, -0.15, 0, -2.1 + Math.sin(ph) * 0.15 + e.lunge * 1.5, 0, em, fl);
    for (const sd of [-1, 1]) {
      const p = Math.sin(ph + (sd > 0 ? 0 : PI)), th = p * 0.5, kn = Math.max(0, -Math.cos(ph + (sd > 0 ? 0 : PI))) * 0.75;
      M4.trs(MT, sd * 0.25, 1.72, 0, 0, th, 0); M4.mul(MH, MB, MT); GFX.drawObj(W.thigh, 'gun', MH, PRB, null, fl);
      M4.trs(MT, 0, -0.82, 0, 0, -kn, 0); M4.mul(MK, MH, MT); GFX.drawObj(W.shin, 'gun', MK, PRB, null, fl);
      M4.trs(MT, 0, -0.86, 0, 0, kn - th, 0); M4.mul(MC, MK, MT); GFX.drawObj(W.foot, 'gun', MC, PRB, null, fl);
    }
    if (ch > 0) { const m = [e.x + Math.cos(e.yaw) * 0.74 - Math.sin(e.yaw) * 0.85, e.y + 2.5, e.z - Math.sin(e.yaw) * 0.74 - Math.cos(e.yaw) * 0.85]; spr.push(halo(m[0], m[1], m[2], 0.35 + ch * 0.3, [1.8, 0.6, 0.25], 0.5 * ch)); }
  }
  // ---------------------------------------------- the Frost Bloom
  function drawBoss(spr, t) {
    const B = AI.B; if (B.st === 'dead') return;
    if (!GFX.sphereVisible(B.x, B.y, B.z, 5)) return;
    probeAt(B.x, 2, B.z, PRB, 0.4, 0.12);
    const hue = B.phase === 3 ? [2.2, 0.45, 0.35] : B.phase === 2 ? [2.0, 0.5, 1.4] : [1.6, 0.6, 1.8];
    const fl = tint(B.flash * 0.7), gl = 0.5 + B.glow * 1.1 + Math.sin(t * 6) * 0.1;
    M4.trs(M, B.x, B.y, B.z, B.spin, 0, 0, 1 + 0.04 * Math.sin(t * 5)); GFX.drawObj(GM.bs.core, 'glow', M, PRB, scl(hue, gl), fl);
    for (let k = 0; k < 6; k++) {
      const th = k / 6 * TAU + B.spin * 0.5, tilt = lerp(-0.38, 1.25, B.open) + Math.sin(t * 2 + k) * 0.05;
      M4.trs(M, B.x + Math.sin(th) * 0.95, B.y - 0.55, B.z + Math.cos(th) * 0.95, th, tilt, 0);
      GFX.drawObj(GM.bs.petal, 'crystal', M, PRB, scl([1.3, 0.3, 0.9], B.armor ? 1.6 : 0.9), fl);
    }
    M4.trs(M, B.x, B.y, B.z, B.ring, 0.35 * Math.sin(B.ring * 0.7), 0);
    GFX.drawObj(GM.bs.ring, 'steel', M, PRB, null, fl); GFX.drawObj(GM.bs.shards, 'crystal', M, PRB, scl(hue, 0.8), fl);
    spr.push(halo(B.x, B.y, B.z, 3.2 + B.glow * 1.5, hue, 0.08 + B.glow * 0.1));
  }
  function drawDebris() {
    for (const d of FX.debris) {
      if (!GFX.sphereVisible(d.x, d.y, d.z, 0.5)) continue;
      const f = 1 - d.t / d.life;
      M4.trs(M, d.x, d.y, d.z, d.a, d.b, 0, d.s * Math.min(1, f * 4));
      probeAt(d.x, d.y, d.z, PRB, 0.6, 0.05);
      GFX.drawObj(GM.shard, 'crystal', M, PRB, scl(d.em, f));
    }
  }
  // ---------------------------------------------- lights
  const cand = [];
  function pickLights(eye, t) {
    cand.length = 0;
    for (const l of FX.lights) cand.push(l);
    for (const p of AI.proj) cand.push(light(p.x, p.y, p.z, p.k.light, p.kind === 'flare' ? 6 : 4, p.kind === 'flare' ? 1.6 : 1.1));
    for (const e of AI.list) if (e.alive && e.type === 'lantern') { const c = AI.center(e); cand.push(light(c[0], c[1], c[2], e.d.em, 4.5, 0.5 + (e.charge > 0 ? 1 : 0))); }
    const B = AI.B; if (B.st !== 'dormant' && B.st !== 'dead') cand.push(light(B.x, B.y, B.z, B.phase === 3 ? [1.4, 0.35, 0.3] : [1.2, 0.4, 1.3], 16, 0.8 + B.glow));
    const sc = l => l.i * l.r / (1 + ((l.p[0] - eye[0]) ** 2 + (l.p[1] - eye[1]) ** 2 + (l.p[2] - eye[2]) ** 2) / (l.r * l.r));
    cand.sort((a, b) => sc(b) - sc(a));
    GFX.setLights(cand.slice(0, 4));
    lp = 0;
  }
  const LP = []; let lp = 0;
  function light(x, y, z, c, r, i) { const l = LP[lp] || (LP[lp] = { p: [0, 0, 0], c: null, r: 0, i: 0 }); lp++; l.p[0] = x; l.p[1] = y; l.p[2] = z; l.c = c; l.r = r; l.i = i; return l; }

  // ---------------------------------------------- viewmodel
  const VMO = [[0.12, -0.13, -0.3, 0.62], [0.125, -0.135, -0.31, 0.62], [0.115, -0.13, -0.29, 0.62], [0.125, -0.135, -0.3, 0.62]];
  function viewmodel(view, t) {
    const P = G.P; if (!P.alive || G.st.won) return;
    const fovVM = 1.05;
    GFX.clearDepth(); GFX.viewProj(fovVM, 0.01, 8); GFX.beginObj();
    const sp = Math.hypot(P.vx, P.vz) / 6.6, bob = P.ground ? sp : 0;
    const sw = P.wTo >= 0 ? (P.swT < 0.17 ? P.swT / 0.17 : 1 - (P.swT - 0.17) / 0.17) : 0;
    const o = VMO[P.w], k = P.kick;
    const ox = o[0] + Math.cos(P.bobT) * 0.012 * bob, oy = o[1] - Math.abs(Math.sin(P.bobT)) * 0.014 * bob - sw * 0.32 - k * 0.012 + Math.sin(t * 1.6) * 0.002, oz = o[2] + k * 0.05;
    M4.trs(MB, view.eye[0], view.eye[1], view.eye[2], view.yaw, view.pitch, 0);
    M4.trs(MT, ox, oy, oz, swayX * 0.6 + 0.03, k * 0.12 + swayY * 0.6, -sw * 0.4, o[3]); M4.mul(M, MB, MT);
    probeAt(P.x, P.y + 1.4, P.z, PRB, 0.5, 0.1);
    const w = MD.W[P.w], g = GM.W[P.w];
    GFX.drawObj(g.body, 'gun', M, PRB);
    const pulse = P.w === 2 ? 0.7 + 0.3 * Math.sin(P.spin) : 1;
    GFX.drawObj(g.emis, 'glow', M, PRB, scl(w.em, (0.6 + P.flash * 1.6) * pulse), GT);
    if (P.flash > 0.05) { // muzzle flash sprite at the barrel tip
      const m = w.muzzle, x = M[0] * m[0] + M[4] * m[1] + M[8] * m[2] + M[12], y = M[1] * m[0] + M[5] * m[1] + M[9] * m[2] + M[13], z = M[2] * m[0] + M[6] * m[1] + M[10] * m[2] + M[14];
      const L = G.WPN[P.w].light, f = P.flash;
      MZ[0] = halo(x, y, z, (0.06 + Math.random() * 0.04) * (P.w === 1 ? 1.6 : 1) * (0.5 + f), L, 0.9 * f); MZ[1] = halo(x, y, z, 0.16 * (0.5 + f), L, 0.25 * f);
      GFX.drawSprites(MZ, 2);
    }
  }
  const MZ = [null, null];
  let swayX = 0, swayY = 0, lastYaw = 0, lastPitch = 0;

  // ---------------------------------------------- title flythrough
  function tour(t) {
    const T = CT.tour, n = T.length, seg = 7.5, u = (t / seg) % n, i = Math.floor(u), f = sstep(0, 1, u - i) * 0.35 + (u - i) * 0.65;
    const p = k => T[(i + k + n) % n];
    const cr = (a, b, c, d, s) => 0.5 * ((2 * b) + (-a + c) * s + (2 * a - 5 * b + 4 * c - d) * s * s + (-a + 3 * b - 3 * c + d) * s * s * s);
    const pos = [0, 1, 2].map(q => cr(p(-1)[q], p(0)[q], p(1)[q], p(2)[q], f)), at = [3, 4, 5].map(q => cr(p(-1)[q], p(0)[q], p(1)[q], p(2)[q], f));
    // keep the camera in open space
    const fl = LV.floorAt(pos[0], pos[2]), ce = LV.ceilAt(pos[0], pos[2]); if (fl < 1e3) pos[1] = clamp(pos[1], fl + 0.6, ce - 0.4);
    const dx = at[0] - pos[0], dy = at[1] - pos[1], dz = at[2] - pos[2];
    return { eye: pos, yaw: Math.atan2(-dx, -dz), pitch: Math.atan2(dy, Math.hypot(dx, dz)) };
  }

  // ---------------------------------------------- frame
  const SPR = [];
  function render(t, view, dt) {
    const asp = GFX.st.w / GFX.st.h, fovY = clamp(2 * Math.atan(Math.tan(1.75 / 2) / asp), 1.0, 1.38);
    GFX.setCamera(view.eye, view.yaw, view.pitch, fovY, 0.05, 160);
    // view sway for the weapon
    const dyaw = angDiff(lastYaw, view.yaw), dp = view.pitch - lastPitch; lastYaw = view.yaw; lastPitch = view.pitch;
    swayX = clamp(swayX * 0.85 + dyaw * 0.9, -0.12, 0.12); swayY = clamp(swayY * 0.85 - dp * 0.9, -0.1, 0.1);
    const ci = LV.idx(view.eye[0], view.eye[2]), th = ci >= 0 && LV.reg[ci] ? LV.reg[ci].th : 'atrium', fc = FOGC[th] || FOGC.atrium;
    const hurt = view.player && !G.P.alive ? sstep(0, 1.2, G.P.deadT) : 0;
    for (let k = 0; k < 3; k++) fogNow[k] += (fc[k] - fogNow[k]) * Math.min(1, dt * 2);
    const fog = hurt ? [lerp(fogNow[0], 0.25, hurt * 0.6), fogNow[1] * (1 - hurt * 0.5), fogNow[2] * (1 - hurt * 0.5)] : fogNow;
    hpn = 0;
    pickLights(view.eye, t);
    GFX.begin(t, fog, 0.016 + hurt * 0.05, opt.exposure);
    GFX.drawWorld();
    GFX.beginObj();
    SPR.length = 0;
    drawDoors(); drawItems(SPR, t); drawEnemies(SPR); drawBoss(SPR, t); drawDebris();
    GFX.drawSky(); GFX.drawGlass();
    for (const p of FX.parts) SPR.push(p);
    for (const p of AI.proj) { SPR.push(p); SPR.push(halo(p.x, p.y, p.z, p.s * 2.6, p.k.c, 0.22)); }
    const snow = FX.ambient(dt, view.eye); for (const f of snow) SPR.push(f);
    GFX.drawSprites(SPR, SPR.length);
    if (view.player) viewmodel(view, t);
  }
  return { init, render, tour, probeAt, opt, GM };
})();
