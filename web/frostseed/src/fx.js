// ---------- effects: sprite particles, crystal debris, dynamic lights, ambient snow ----------
const FX = (() => {
  const parts = [], pool = [], MAXP = 850;
  const debris = [], lights = [];
  const rnd = Math.random;
  // particle: x,y,z vx,vy,vz, s0->s1 size, base colour cr,cg,cb, alpha ca (0 = additive), life, grav, drag, st (stretch), bounce
  function spawn(o) {
    if (parts.length >= MAXP) return null;
    const p = pool.pop() || {};
    p.x = o.x; p.y = o.y; p.z = o.z; p.vx = o.vx || 0; p.vy = o.vy || 0; p.vz = o.vz || 0;
    p.s0 = o.s0 === undefined ? 0.1 : o.s0; p.s1 = o.s1 === undefined ? p.s0 : o.s1; p.s = p.s0;
    p.cr = o.c[0]; p.cg = o.c[1]; p.cb = o.c[2]; p.ca = o.a || 0;
    p.life = o.life || 0.5; p.t = 0; p.grav = o.grav || 0; p.drag = o.drag || 0; p.st = o.st || 0; p.bounce = !!o.bounce; p.fp = o.fp || 1;
    p.r = p.cr; p.g = p.cg; p.b = p.cb; p.a = p.ca;
    parts.push(p); return p;
  }
  function update(dt) {
    for (let i = parts.length - 1; i >= 0; i--) {
      const p = parts[i]; p.t += dt;
      if (p.t >= p.life) { pool.push(p); parts[i] = parts[parts.length - 1]; parts.pop(); continue; }
      p.vy -= p.grav * dt;
      if (p.drag) { const d = Math.exp(-p.drag * dt); p.vx *= d; p.vy *= d; p.vz *= d; }
      p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
      if (p.bounce) { const f = LV.floorAt(p.x, p.z); if (p.y < f + 0.03 && f < 1e3) { p.y = f + 0.03; p.vy = -p.vy * 0.35; p.vx *= 0.6; p.vz *= 0.6; } }
      const k = p.t / p.life, f = 1 - Math.pow(k, p.fp);
      p.s = p.s0 + (p.s1 - p.s0) * k; p.r = p.cr * f; p.g = p.cg * f; p.b = p.cb * f; p.a = p.ca * f;
    }
    for (let i = debris.length - 1; i >= 0; i--) {
      const d = debris[i]; d.t += dt;
      if (d.t >= d.life) { debris.splice(i, 1); continue; }
      d.vy -= 14 * dt; d.x += d.vx * dt; d.y += d.vy * dt; d.z += d.vz * dt; d.a += d.sa * dt; d.b += d.sb * dt;
      const f = LV.floorAt(d.x, d.z);
      if (d.y < f + 0.05) { d.y = f + 0.05; d.vy = Math.abs(d.vy) * 0.3; d.vx *= 0.55; d.vz *= 0.55; d.sa *= 0.6; d.sb *= 0.6; }
      if (LV.blocked(LV.idx(d.x, d.z), d.y, 0, 0.1, d.x, d.z, true)) { d.vx *= -0.4; d.vz *= -0.4; d.x += d.vx * dt * 2; d.z += d.vz * dt * 2; }
    }
    for (let i = lights.length - 1; i >= 0; i--) { const l = lights[i]; l.t += dt; if (l.t >= l.life) lights.splice(i, 1); else l.i = l.i0 * Math.pow(1 - l.t / l.life, 1.5); }
  }
  // ---- presets ----
  function sparks(x, y, z, nx, ny, nz, c, n = 8, speed = 6) {
    for (let k = 0; k < n; k++) {
      const vx = nx * speed * 0.6 + (rnd() - 0.5) * speed, vy = ny * speed * 0.6 + (rnd() - 0.3) * speed, vz = nz * speed * 0.6 + (rnd() - 0.5) * speed;
      spawn({ x, y, z, vx, vy, vz, s0: 0.03, s1: 0.01, c, life: 0.25 + rnd() * 0.3, grav: 9, drag: 2, st: 0.03, bounce: true });
    }
  }
  function puff(x, y, z, c, n = 3, size = 0.35, life = 0.9, a = 0.35) {
    for (let k = 0; k < n; k++) spawn({ x: x + (rnd() - 0.5) * 0.3, y: y + (rnd() - 0.5) * 0.3, z: z + (rnd() - 0.5) * 0.3, vx: (rnd() - 0.5), vy: 0.4 + rnd() * 0.5, vz: (rnd() - 0.5), s0: size * 0.5, s1: size * 1.6, c: [c[0] * a, c[1] * a, c[2] * a], a, life: life * (0.7 + rnd() * 0.6), drag: 1.5 });
  }
  function glint(x, y, z, c, n = 10, speed = 5) { // crystal splinters
    for (let k = 0; k < n; k++) {
      const a = rnd() * TAU, e = (rnd() - 0.3) * 1.4, s = speed * (0.4 + rnd());
      spawn({ x, y, z, vx: Math.cos(a) * Math.cos(e) * s, vy: Math.sin(e) * s + 1.5, vz: Math.sin(a) * Math.cos(e) * s, s0: 0.05, s1: 0.02, c, life: 0.5 + rnd() * 0.6, grav: 10, drag: 1.2, st: 0.02, bounce: true });
    }
  }
  function light(x, y, z, c, r, i, life) { lights.push({ p: [x, y, z], c, r, i, i0: i, t: 0, life }); }
  function explosion(x, y, z, scale = 1, c = [1.4, 0.55, 0.18]) {
    for (let k = 0; k < 14 * scale; k++) { const a = rnd() * TAU, e = rnd() * 1.4 - 0.4, s = (2 + rnd() * 4) * scale;
      spawn({ x, y, z, vx: Math.cos(a) * Math.cos(e) * s, vy: Math.sin(e) * s + 1, vz: Math.sin(a) * Math.cos(e) * s, s0: 0.5 * scale, s1: 1.3 * scale, c, life: 0.35 + rnd() * 0.35, drag: 4, fp: 0.6 }); }
    spawn({ x, y, z, s0: 1.2 * scale, s1: 3.2 * scale, c: [c[0] * 1.4, c[1] * 1.4, c[2] * 1.4], life: 0.22 });
    sparks(x, y, z, 0, 1, 0, [2, 1.2, 0.5], 16 * scale, 9 * scale);
    puff(x, y + 0.3, z, [0.35, 0.33, 0.33], 6 * scale, 0.9 * scale, 1.6, 0.45);
    light(x, y + 0.3, z, [c[0], c[1] * 1.1, c[2] * 1.2], 9 * scale, 2.6, 0.55);
  }
  function addDebris(x, y, z, n, size, em, speed = 4, life = 2.2) {
    for (let k = 0; k < n; k++) {
      const a = rnd() * TAU, s = speed * (0.4 + rnd() * 0.9);
      debris.push({ x: x + (rnd() - 0.5) * size, y: y + (rnd() - 0.5) * size, z: z + (rnd() - 0.5) * size, vx: Math.cos(a) * s, vy: 2 + rnd() * speed, vz: Math.sin(a) * s,
        a: rnd() * TAU, b: rnd() * TAU, sa: (rnd() - 0.5) * 14, sb: (rnd() - 0.5) * 14, s: size * (0.35 + rnd() * 0.6), em, t: 0, life: life * (0.7 + rnd() * 0.6) });
    }
    while (debris.length > 70) debris.shift();
  }
  // ambient snow under the atrium skylight and drifting frost motes elsewhere
  const snow = [];
  function ambient(dt, cam) {
    const want = 70;
    while (snow.length < want) snow.push({ x: 0, y: -100, z: 0, vx: 0, vy: 0, vz: 0, s: 0.022, r: 0.5, g: 0.55, b: 0.6, a: 0, st: 0, ph: rnd() * TAU, life: 0 });
    for (const f of snow) {
      f.life -= dt; f.ph += dt;
      if (f.life <= 0 || f.y < LV.floorAt(f.x, f.z)) { // respawn around the camera
        const a = rnd() * TAU, d = 1.5 + rnd() * 10;
        f.x = cam[0] + Math.cos(a) * d; f.z = cam[2] + Math.sin(a) * d;
        const i = LV.idx(f.x, f.z); if (i < 0 || LV.solid[i]) { f.life = 0.2; f.y = -100; continue; }
        const c = LV.cAtI(i, f.x, f.z); f.sky = !!LV.sky[i];
        f.y = f.sky ? cam[1] + 2 + rnd() * 6 : LV.fAtI(i, f.x, f.z) + rnd() * (c - LV.fAtI(i, f.x, f.z));
        f.life = 4 + rnd() * 6; f.vy = f.sky ? -0.7 - rnd() * 0.5 : (rnd() - 0.5) * 0.1;
        const k = f.sky ? 0.55 : 0.16; f.r = k; f.g = k * 1.05; f.b = k * 1.15; f.s = f.sky ? 0.025 : 0.015;
      }
      f.x += (Math.sin(f.ph * 0.9) * 0.25) * dt; f.z += (Math.cos(f.ph * 0.7) * 0.25) * dt; f.y += f.vy * dt;
    }
    return snow;
  }
  function clear() { while (parts.length) pool.push(parts.pop()); debris.length = 0; lights.length = 0; }
  return { parts, debris, lights, spawn, update, sparks, puff, glint, light, explosion, addDebris, ambient, clear };
})();
