// ---------- level: layout, cell queries, ray casts, path fields ----------
const LV = (() => {
  const W = 48, H = 36, CS = 2;
  const g = new Array(W * H).fill('#');
  const rect = (x0, z0, x1, z1, ch) => { for (let z = z0; z <= z1; z++) for (let x = x0; x <= x1; x++) g[z * W + x] = ch; };
  const set = (x, z, ch) => { g[z * W + x] = ch; };

  // floor (f) / ceiling (c) heights in metres, theme
  const REG = {
    a: { f: 0, c: 4, th: 'lab', name: 'Arrival lock' },
    b: { f: 0, c: 3.2, th: 'service', name: 'Service corridor' },
    c: { f: 0, c: 12, th: 'atrium', name: 'Atrium' },
    d: { f: 3, c: 12, th: 'atrium', name: 'Atrium gallery', floorMat: 'grate' },
    w: { f: 1.2, c: 12, th: 'atrium', floorMat: 'steel', riser: 'steel' },
    e: { f: 3, c: 6.5, th: 'lab', name: 'Lab wing' },
    f: { f: 3, c: 6.5, th: 'lab', name: 'Lab 1' },
    g: { f: 3, c: 6.5, th: 'lab', name: 'Lab 2' },
    p: { f: 3, c: 6.2, th: 'service', name: 'North passage' },
    h: { f: 3, c: 9, th: 'storage', name: 'Seed stacks' },
    k: { f: 7, c: 8, th: 'storage', floorMat: 'steel', riser: 'rack' },
    i: { f: -3, c: 5.5, th: 'pump', name: 'Pump hall' },
    q: { f: 0, c: 5.5, th: 'pump', name: 'Pump gallery' },
    j: { f: -3, c: 1, th: 'pump', name: 'Pump control' },
    t: { f: -3, c: 0, th: 'service', name: 'Hidden cache' },
    s: { f: 3, c: 6, th: 'service', name: 'Hidden cache' },
    u: { f: 0, c: 3.5, th: 'service', name: 'East passage' },
    l: { f: 0, c: 4.5, th: 'core', name: 'Core antechamber' },
    m: { f: 0, c: 12, th: 'core', name: 'Germination core' },
    n: { f: 0, c: 4, th: 'lab', name: 'Exit lift' },
  };
  // ---- layout ----
  rect(40, 28, 44, 32, 'a'); rect(33, 31, 38, 31, 'b'); set(32, 31, '='); set(39, 31, '=');
  rect(16, 19, 31, 33, 'c'); rect(16, 19, 31, 21, 'd');
  rect(17, 22, 18, 24, '^'); rect(29, 22, 30, 24, '^');
  rect(23, 28, 24, 29, 'w');
  for (const [x, z] of [[20, 27], [27, 27], [20, 31], [27, 31]]) set(x, z, 'o');
  for (const x of [18, 19, 20, 23, 24, 27, 28, 29]) set(x, 34, 'W');
  set(23, 18, '=');
  rect(21, 10, 26, 17, 'e'); rect(15, 11, 19, 16, 'f'); set(20, 13, '='); rect(28, 11, 32, 16, 'g'); set(27, 14, '=');
  set(23, 9, 'R'); rect(23, 6, 23, 8, 'p'); rect(15, 6, 22, 6, 'p'); set(14, 6, '=');
  rect(2, 2, 13, 13, 'h');
  for (const x of [4, 7, 10]) { rect(x, 3, x, 5, 'k'); rect(x, 8, x, 10, 'k'); }
  rect(7, 14, 8, 21, '^');
  rect(2, 22, 13, 33, 'i'); rect(2, 30, 4, 30, '#'); rect(5, 30, 5, 33, '#'); rect(2, 31, 4, 33, 'j'); set(3, 30, '=');
  rect(12, 28, 13, 31, 'q'); set(14, 29, 'q'); set(15, 29, 'O'); rect(12, 24, 13, 27, 'v');
  rect(2, 18, 4, 20, 't'); set(3, 21, 'S');
  rect(28, 7, 32, 9, 's'); set(30, 10, 'S');
  set(32, 27, 'G'); rect(33, 27, 38, 27, 'u'); set(38, 26, 'u'); set(38, 25, '=');
  rect(36, 18, 41, 24, 'l'); set(38, 17, '=');
  rect(35, 2, 46, 16, 'm');
  for (const [x, z] of [[38, 6], [43, 6], [38, 12], [43, 12]]) set(x, z, 'o');
  set(45, 17, 'X'); rect(44, 18, 46, 20, 'n');
  for (const [x, z] of [[6, 25], [10, 25], [8, 29]]) set(x, z, 'T');

  const N = W * H;
  const solid = new Uint8Array(N), reg = new Array(N).fill(null), door = new Int16Array(N).fill(-1);
  const fA = new Float32Array(N), fB = new Float32Array(N), fC = new Float32Array(N);
  const cA = new Float32Array(N), cB = new Float32Array(N), cC = new Float32Array(N);
  const sky = new Uint8Array(N), kind = new Uint8Array(N); // kind: 0 wall,1 floor,2 door,3 window,4 pillar,5 blocker (no faces)
  const DOORCH = { '=': 'plain', R: 'red', G: 'gold', X: 'exit', O: 'oneway', S: 'secret' };
  const isFloorCh = ch => !!REG[ch] || '^v<>'.includes(ch);
  const at = (x, z) => (x < 0 || z < 0 || x >= W || z >= H) ? '#' : g[z * W + x];

  for (let i = 0; i < N; i++) {
    const ch = g[i];
    if (REG[ch]) { kind[i] = 1; reg[i] = REG[ch]; fC[i] = REG[ch].f; cC[i] = REG[ch].c; }
    else if (ch === 'W') { kind[i] = 3; solid[i] = 1; }
    else if (ch === 'o') { kind[i] = 4; solid[i] = 1; }
    else if (ch === 'T') { kind[i] = 5; solid[i] = 1; }
    else if (!DOORCH[ch] && !'^v<>'.includes(ch)) { solid[i] = 1; }
  }
  // ramps: interpolate across contiguous runs; ceiling either flat (open hall) or follows the slope (tunnel)
  const DIRS = { '^': [0, -1], 'v': [0, 1], '<': [-1, 0], '>': [1, 0] };
  for (let i = 0; i < N; i++) {
    const ch = g[i]; if (!DIRS[ch]) continue;
    const x = i % W, z = (i / W) | 0, [dx, dz] = DIRS[ch];
    let k0 = 0; while (at(x - dx * (k0 + 1), z - dz * (k0 + 1)) === ch) k0++;
    let k1 = 0; while (at(x + dx * (k1 + 1), z + dz * (k1 + 1)) === ch) k1++;
    const len = k0 + k1 + 1;
    const lo = REG[at(x - dx * (k0 + 1), z - dz * (k0 + 1))], hi = REG[at(x + dx * (k1 + 1), z + dz * (k1 + 1))];
    const s = (hi.f - lo.f) / (len * CS); // rise per metre along (dx,dz)
    kind[i] = 1; reg[i] = { ...hi, ramp: true };
    // floor = C + A*(wx - x0) + B*(wz - z0); value at the cell's low-side edge = lo.f + k0*CS*s
    const base = lo.f + k0 * CS * s;
    fA[i] = dx * s; fB[i] = dz * s;
    fC[i] = base + (dx < 0 ? CS * s : 0) + (dz < 0 ? CS * s : 0);
    const tunnel = Math.max(lo.c, hi.c) - Math.min(lo.f, hi.f) > 9;
    if (tunnel) { cA[i] = fA[i]; cB[i] = fB[i]; cC[i] = fC[i] + 4.2; reg[i].c = null; }
    else { cC[i] = Math.max(lo.c, hi.c); }
  }
  // doors
  const doors = [];
  for (let i = 0; i < N; i++) {
    const ch = g[i]; if (!DOORCH[ch]) continue;
    const x = i % W, z = (i / W) | 0;
    const ew = isFloorCh(at(x - 1, z)) || isFloorCh(at(x + 1, z));
    const nb = ew ? [[x - 1, z], [x + 1, z]] : [[x, z - 1], [x, z + 1]];
    let f = -99, th = 'service';
    for (const [nx, nz] of nb) { const k = nz * W + nx; if (kind[k] === 1) { const fh = fC[k] + fA[k] * (nx < x ? CS : 0) + fB[k] * (nz < z ? CS : 0); f = Math.max(f, fh); th = reg[k].th; } }
    kind[i] = 2; door[i] = doors.length;
    reg[i] = { f, c: f + 3, th, isDoor: true }; fC[i] = f; cC[i] = f + 3;
    doors.push({ i, x, z, ew, type: DOORCH[ch], open: 0, target: 0, timer: 0, locked: false });
  }
  // skylight over the atrium centre
  for (let z = 25; z <= 31; z++) for (let x = 21; x <= 26; x++) sky[z * W + x] = 1;

  // ---------------- queries ----------------
  const idx = (wx, wz) => { const x = Math.floor(wx / CS), z = Math.floor(wz / CS); return (x < 0 || z < 0 || x >= W || z >= H) ? -1 : z * W + x; };
  function floorAt(wx, wz) {
    const i = idx(wx, wz); if (i < 0 || solid[i]) return 1e4;
    return fC[i] + fA[i] * (wx - (i % W) * CS) + fB[i] * (wz - ((i / W) | 0) * CS);
  }
  function ceilAt(wx, wz) {
    const i = idx(wx, wz); if (i < 0 || solid[i]) return -1e4;
    return cC[i] + cA[i] * (wx - (i % W) * CS) + cB[i] * (wz - ((i / W) | 0) * CS);
  }
  const fAtI = (i, wx, wz) => fC[i] + fA[i] * (wx - (i % W) * CS) + fB[i] * (wz - ((i / W) | 0) * CS);
  const cAtI = (i, wx, wz) => cC[i] + cA[i] * (wx - (i % W) * CS) + cB[i] * (wz - ((i / W) | 0) * CS);
  const doorOpen = i => door[i] < 0 || doors[door[i]].open > 0.92;

  // railing edges: between floor cells whose floors differ by > 1.2 m (the high side gets a rail)
  const rails = []; // {x0,z0,x1,z1 (world), hi cell, lo cell, y}
  for (let z = 0; z < H; z++) for (let x = 0; x < W; x++) {
    const i = z * W + x; if (kind[i] !== 1) continue;
    for (const [dx, dz] of [[1, 0], [0, 1]]) {
      const nx = x + dx, nz = z + dz; if (nx >= W || nz >= H) continue;
      const j = nz * W + nx; if (kind[j] !== 1) continue;
      const ex = (x + dx) * CS, ez = (z + dz) * CS; // shared edge start
      const ex1 = dx ? ex : ex + CS, ez1 = dz ? ez : ez + CS;
      const mx = (ex + ex1) / 2, mz = (ez + ez1) / 2;
      const fi = fAtI(i, mx, mz), fj = fAtI(j, mx, mz);
      if (reg[i] === REG.k || reg[j] === REG.k) continue;
      if (Math.abs(fi - fj) > 1.3) rails.push({ x0: ex, z0: ez, x1: ex1, z1: ez1, hi: fi > fj ? i : j, lo: fi > fj ? j : i, y: Math.max(fi, fj) });
    }
  }
  const railAt = new Map(); for (const r of rails) { railAt.set(r.hi + ',' + r.lo, r); railAt.set(r.lo + ',' + r.hi, r); }

  // can a mover with feet at y, step height st, height ht occupy cell i (testing at point px,pz)?
  function blocked(i, y, st, ht, px, pz, flyer) {
    if (i < 0 || solid[i]) return true;
    if (!doorOpen(i)) return true;
    if (flyer) return cC[i] - fC[i] < 1.2;
    const x0 = (i % W) * CS, z0 = ((i / W) | 0) * CS;
    const cx = clamp(px, x0, x0 + CS), cz = clamp(pz, z0, z0 + CS);
    const fh = fAtI(i, cx, cz);
    if (fh > y + st) return true;
    if (cAtI(i, cx, cz) - Math.max(fh, y) < ht) return true;
    return false;
  }
  const circles = []; // prop colliders {x,z,r,top}
  // circle-vs-grid collision; returns corrected [x,z]
  function collide(x, z, r, y, st, ht, flyer) {
    for (let it = 0; it < 3; it++) {
      for (const c of circles) { if (y > c.top - 0.05) continue; const dx = x - c.x, dz = z - c.z, d = Math.hypot(dx, dz), m = r + c.r; if (d < m && d > 1e-6) { x = c.x + dx / d * m; z = c.z + dz / d * m; } }
      const cx0 = Math.floor((x - r) / CS), cx1 = Math.floor((x + r) / CS), cz0 = Math.floor((z - r) / CS), cz1 = Math.floor((z + r) / CS);
      let moved = false;
      for (let cz = cz0; cz <= cz1; cz++) for (let cx = cx0; cx <= cx1; cx++) {
        const i = (cx < 0 || cz < 0 || cx >= W || cz >= H) ? -1 : cz * W + cx;
        if (!blocked(i, y, st, ht, x, z, flyer)) continue;
        const bx0 = cx * CS, bz0 = cz * CS, px = clamp(x, bx0, bx0 + CS), pz = clamp(z, bz0, bz0 + CS);
        let dx = x - px, dz = z - pz; const d = Math.hypot(dx, dz);
        if (d >= r) continue;
        if (d > 1e-6) { x = px + dx / d * r; z = pz + dz / d * r; }
        else { // centre inside: push out along the shallowest axis
          const l = x - bx0, rr = bx0 + CS - x, t = z - bz0, b = bz0 + CS - z, m = Math.min(l, rr, t, b);
          if (m === l) x = bx0 - r; else if (m === rr) x = bx0 + CS + r; else if (m === t) z = bz0 - r; else z = bz0 + CS + r;
        }
        moved = true;
      }
      // rails (only stop movers standing on the high side)
      if (!flyer) for (const rl of rails) {
        if (y < rl.y - 0.6) continue;
        const px = clamp(x, Math.min(rl.x0, rl.x1), Math.max(rl.x0, rl.x1)), pz = clamp(z, Math.min(rl.z0, rl.z1), Math.max(rl.z0, rl.z1));
        const dx = x - px, dz = z - pz, d = Math.hypot(dx, dz);
        if (d < r && d > 1e-6) { x = px + dx / d * r; z = pz + dz / d * r; moved = true; }
        else if (d <= 1e-6) { const hi = rl.hi, hx = (hi % W + 0.5) * CS, hz = (((hi / W) | 0) + 0.5) * CS; const ax = rl.x0 === rl.x1; if (ax) x = px + Math.sign(hx - px) * r; else z = pz + Math.sign(hz - pz) * r; moved = true; }
      }
      if (!moved) break;
    }
    return [x, z];
  }
  // 2.5D ray cast. mode: 0 gameplay (open doors pass), 1 bake (doors block). returns {t,n:[..],cell} or null
  const HIT = { t: 0, n: [0, 0, 0], cell: -1, floor: false, ceil: false };
  const hit = (t, nx, ny, nz, cell, fl, ce) => { HIT.t = t; HIT.n[0] = nx; HIT.n[1] = ny; HIT.n[2] = nz; HIT.cell = cell; HIT.floor = !!fl; HIT.ceil = !!ce; return HIT; };
  function ray(ox, oy, oz, dx, dy, dz, maxT, mode = 0) {
    let cx = Math.floor(ox / CS), cz = Math.floor(oz / CS);
    const sx = dx > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
    const tdx = dx !== 0 ? Math.abs(CS / dx) : 1e9, tdz = dz !== 0 ? Math.abs(CS / dz) : 1e9;
    let tmx = dx !== 0 ? ((dx > 0 ? (cx + 1) * CS - ox : ox - cx * CS) / Math.abs(dx)) : 1e9;
    let tmz = dz !== 0 ? ((dz > 0 ? (cz + 1) * CS - oz : oz - cz * CS) / Math.abs(dz)) : 1e9;
    let t = 0, axis = -1;
    for (let guard = 0; guard < 256; guard++) {
      if (cx < 0 || cz < 0 || cx >= W || cz >= H) return axis === 0 ? hit(t, -sx, 0, 0, -1) : hit(t, 0, 0, -sz, -1);
      const i = cz * W + cx;
      const blk = solid[i] || (kind[i] === 2 && (mode === 1 ? true : !doorOpen(i)));
      if (blk && !(axis < 0 && kind[i] === 2)) { if (axis < 0) return hit(0, 0, 1, 0, i); return axis === 0 ? hit(t, -sx, 0, 0, i) : hit(t, 0, 0, -sz, i); }
      const tex = Math.min(tmx, tmz, maxT);
      // entering this cell: below its floor / above its ceiling => hit a vertical step face
      if (axis >= 0) {
        const px = ox + dx * t, py = oy + dy * t, pz = oz + dz * t;
        if (py < fAtI(i, px, pz) - 1e-3 || py > cAtI(i, px, pz) + 1e-3) return axis === 0 ? hit(t, -sx, 0, 0, i) : hit(t, 0, 0, -sz, i);
      }
      // floor plane y = C + A(x-x0) + B(z-z0)
      const x0 = cx * CS, z0 = cz * CS;
      let den = dy - fA[i] * dx - fB[i] * dz;
      if (den < -1e-9) {
        const th = (fC[i] + fA[i] * (ox - x0) + fB[i] * (oz - z0) - oy) / den;
        if (th >= t - 1e-6 && th <= tex) { const l = Math.hypot(fA[i], 1, fB[i]); return hit(Math.max(th, 0), -fA[i] / l, 1 / l, -fB[i] / l, i, true); }
      }
      den = dy - cA[i] * dx - cB[i] * dz;
      if (den > 1e-9) {
        const th = (cC[i] + cA[i] * (ox - x0) + cB[i] * (oz - z0) - oy) / den;
        if (th >= t - 1e-6 && th <= tex) return hit(Math.max(th, 0), 0, -1, 0, i, false, true);
      }
      if (tex >= maxT) return null;
      if (tmx < tmz) { cx += sx; t = tmx; tmx += tdx; axis = 0; } else { cz += sz; t = tmz; tmz += tdz; axis = 1; }
    }
    return null;
  }
  // line of sight between two points (gameplay)
  function los(a, b) {
    const dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], d = Math.hypot(dx, dy, dz);
    if (d < 1e-4) return true;
    const h = ray(a[0], a[1], a[2], dx / d, dy / d, dz / d, d, 0);
    return !h || h.t >= d - 0.05;
  }
  // BFS path field toward a target cell; walker fields respect steps, rails and headroom
  function field(ti, walker) {
    const dist = new Int16Array(N).fill(-1); if (ti < 0) return dist;
    const q = new Int32Array(N); let h = 0, tl = 0; q[tl++] = ti; dist[ti] = 0;
    const NB = [[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]];
    while (h < tl) {
      const b = q[h++], bx = b % W, bz = (b / W) | 0;
      for (const [dx, dz] of NB) {
        const ax = bx + dx, az = bz + dz; if (ax < 0 || az < 0 || ax >= W || az >= H) continue;
        const a = az * W + ax; if (dist[a] >= 0 || solid[a]) continue;
        if (door[a] >= 0 && doors[door[a]].type !== 'plain' && doors[door[a]].open < 0.9) continue;
        if (dx && dz && (solid[bz * W + ax] || solid[az * W + bx])) continue;
        if (!canStep(a, b, walker)) continue;
        dist[a] = dist[b] + (dx && dz ? 3 : 2); q[tl++] = a;
      }
    }
    return dist;
  }
  function canStep(a, b, walker) { // can a mover go from cell a to neighbour b
    if (cC[b] - fC[b] < (walker ? 2.0 : 1.2) && !(cA[b] || cB[b])) return false;
    if (!walker) return true;
    const ax = (a % W + 0.5) * CS, az = (((a / W) | 0) + 0.5) * CS, bx = (b % W + 0.5) * CS, bz = (((b / W) | 0) + 0.5) * CS;
    const mx = (ax + bx) / 2, mz = (az + bz) / 2;
    const fa = fAtI(a, clamp(mx, (a % W) * CS, (a % W + 1) * CS), clamp(mz, ((a / W) | 0) * CS, ((a / W) | 0) * CS + CS));
    const fb = fAtI(b, clamp(mx, (b % W) * CS, (b % W + 1) * CS), clamp(mz, ((b / W) | 0) * CS, ((b / W) | 0) * CS + CS));
    if (fb - fa > 0.6) return false;
    if (fa - fb > 1.2) return false; // walkers do not drop off ledges
    return true;
  }
  return { W, H, CS, g, REG, solid, kind, reg, door, doors, sky, fA, fB, fC, cA, cB, cC, rails, railAt, circles, idx, floorAt, ceilAt, fAtI, cAtI, blocked, collide, ray, los, field, canStep, doorOpen, at };
})();
