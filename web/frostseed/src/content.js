// ---------- level content: lights, static props, entities, triggers ----------
const CT = (() => {
  const CS = LV.CS, w = v => v * CS;
  const WARM = [1, 0.78, 0.56], COOL = [0.55, 0.78, 1], CYAN = [0.35, 0.9, 1], ORANGE = [1, 0.56, 0.22],
    MAGENTA = [1, 0.32, 0.78], RED = [1, 0.25, 0.2], WHITE = [1, 0.97, 0.92], GOLD = [1, 0.8, 0.3];
  const lights = [], props = [], signs = [];
  const prop = (mesh, mat, mtx) => props.push({ mesh, mat, mtx });
  const ceilAt = (cx, cz) => LV.ceilAt(w(cx), w(cz)), floorAt = (cx, cz) => LV.floorAt(w(cx), w(cz));

  // ---- fixtures ----
  function fixtureMesh(wd, dp) {
    const m = new Mesh();
    PR.face(m, [0, -0.04, 0], [wd / 2, 0, 0], [0, 0, dp / 2], wd, wd / 2, dp / 2, dp);
    PR.face(m, [0, 0, dp / 2], [wd / 2, 0, 0], [0, 0.04, 0], 8); PR.face(m, [0, 0, -dp / 2], [-wd / 2, 0, 0], [0, 0.04, 0], 8);
    PR.face(m, [wd / 2, 0, 0], [0, 0, -dp / 2], [0, 0.04, 0], 8); PR.face(m, [-wd / 2, 0, 0], [0, 0, dp / 2], [0, 0.04, 0], 8);
    return m;
  }
  const FIX = fixtureMesh(1.4, 0.5), SCONCE = (() => { // front face +z, mapped 0..1
    const m = new Mesh(); PR.face(m, [0, 0, 0.075], [0.3, 0, 0], [0, 0.17, 0], 0.6, 0.3, 0.17, 0.34); PR.box(0.6, 0.34, 0.1, 6, m, 0, 0, 0); return m;
  })();
  const DIRYAW = { n: 0, s: PI, w: PI / 2, e: -PI / 2 }; // yaw so the prop's +z faces away from that wall
  // ceiling lamp at cell coords; returns light
  function lamp(cx, cz, col, r, i, mat = 'light', rot = 0, drop = 0) {
    const y = ceilAt(cx, cz) - drop;
    prop(FIX, mat, M4.trs(tmpM(), w(cx), y - 0.04, w(cz), rot));
    lights.push({ p: [w(cx), y - 0.45, w(cz)], c: col, r, i });
  }
  // wall sconce: wall side n/s/e/w of the cell; (cx,cz) point along that wall
  function sconce(cx, cz, side, y, col, r, i, mat = 'light') {
    const off = 0.06, x = w(cx) + (side === 'w' ? off : side === 'e' ? -off : 0), z = w(cz) + (side === 'n' ? off : side === 's' ? -off : 0);
    const yaw = { n: PI, s: 0, w: -PI / 2, e: PI / 2 }[side];
    prop(SCONCE, mat, M4.trs(tmpM(), x, y, z, yaw));
    const d = 0.7, lx = x + (side === 'w' ? d : side === 'e' ? -d : 0), lz = z + (side === 'n' ? d : side === 's' ? -d : 0);
    lights.push({ p: [lx, y, lz], c: col, r, i });
  }
  const point = (cx, y, cz, col, r, i) => lights.push({ p: [w(cx), y, w(cz)], c: col, r, i });

  // ---- arrival + service corridor ----
  lamp(41.5, 29.5, WARM, 7, 1.25); lamp(43.5, 31.5, COOL, 7, 0.9, 'lightCool', PI / 2);
  lamp(34.5, 31.5, COOL, 5.5, 0.9, 'lightCool', PI / 2); lamp(37.5, 31.5, COOL, 5.5, 0.9, 'lightCool', PI / 2);
  // ---- atrium ----
  point(24, 10.5, 28, [0.45, 0.72, 1], 24, 1.05); point(21.5, 9, 25.5, [0.4, 0.85, 0.95], 16, 0.55); point(26.5, 9, 31.5, [0.4, 0.85, 0.95], 16, 0.55);
  for (const [cx, cz, s] of [[16, 25.5, 'w'], [16, 30.5, 'w'], [32, 24.5, 'e'], [32, 29.5, 'e'], [21.5, 34, 's'], [26.5, 34, 's']]) sconce(cx, cz, s, 3.6, WARM, 10, 1.15);
  for (const cx of [18.5, 24, 29.5]) sconce(cx, 19, 'n', 6.8, WARM, 9, 1.0);
  for (const cx of [19.5, 24, 28.5]) point(cx, 5, 33.4, [0.5, 0.75, 1], 11, 0.55); // moonlight spill from the windows
  point(24, 2.7, 29, CYAN, 9, 1.3); // the seed sculpture
  // ---- labs ----
  for (const [cx, cz] of [[22.5, 11.5], [25.5, 11.5], [22.5, 15.5], [25.5, 15.5]]) lamp(cx, cz, WHITE, 7.5, 1.05);
  lamp(16.5, 12.5, WHITE, 7, 1.05); lamp(18.5, 15.5, WHITE, 7, 1.0); point(15.4, 4.4, 14, CYAN, 4.5, 0.9);
  lamp(29.5, 12.5, WHITE, 7, 1.0); lamp(31.5, 15.5, WHITE, 7, 0.9); point(32.6, 4.6, 13.5, RED, 6, 0.9);
  lamp(30.5, 8.5, ORANGE, 6.5, 1.1);
  lamp(23.5, 7.5, COOL, 5.5, 0.9, 'lightCool'); lamp(18.5, 6.5, COOL, 6, 0.9, 'lightCool', PI / 2);
  // ---- seed stacks ----
  for (const [cx, cz] of [[3, 7], [6, 4], [6, 11.5], [9, 7], [12.5, 4], [12.5, 11.5]]) lamp(cx, cz, [0.5, 0.85, 1], 9, 0.95, 'lightCool', PI / 2, 0);
  point(2.6, 5, 12.6, RED, 5, 0.8);
  // ---- tunnel ramp ----
  for (const cz of [15.5, 18, 20.5]) { const c = LV.ceilAt(w(8), w(cz)); prop(FIX, 'lightHot', M4.trs(tmpM(), w(8), c - 0.04, w(cz), PI / 2, Math.atan(0.75 / CS * 2) * 0)); lights.push({ p: [w(8), c - 0.5, w(cz)], c: ORANGE, r: 6.5, i: 1.0 }); }
  // ---- pump hall ----
  for (const [cx, cz] of [[4, 23.5], [9, 23.5], [3.5, 28], [12, 23.5], [8, 31.5], [11, 28.5], [6, 28]]) lamp(cx, cz, ORANGE, 9, 1.05, 'lightHot');
  lamp(13, 30, ORANGE, 6, 0.9, 'lightHot'); lamp(3.5, 32.5, CYAN, 5, 1.0, 'lightCool');
  point(3.5, -1.2, 19.5, MAGENTA, 6, 1.0);
  // ---- east wing ----
  lamp(34.5, 27.5, COOL, 5, 0.9, 'lightCool', PI / 2); lamp(37.5, 27.5, COOL, 5, 0.9, 'lightCool', PI / 2);
  lamp(37.5, 19.5, MAGENTA, 7, 0.85, 'lightMag'); lamp(40.5, 23, MAGENTA, 7, 0.85, 'lightMag'); lamp(38.5, 21.5, WHITE, 6, 0.6);
  // ---- core arena ----
  for (const [cx, cz] of [[35.4, 4.5], [46.6, 4.5], [35.4, 14], [46.6, 14]]) point(cx, 1.8, cz, MAGENTA, 10, 1.1);
  point(41, 7, 9.5, [1, 0.5, 0.85], 20, 1.2);
  for (const [cx, cz] of [[37.5, 3.5], [44.5, 3.5], [37.5, 15.5], [44.5, 15.5]]) point(cx, 10, cz, [0.5, 0.7, 1], 12, 0.6);
  lamp(45, 19, WHITE, 6, 1.3);

  // ---- props ----
  const steelBox = (x, y, z, sx, sy, sz, yaw = 0, mat = 'steel') => prop(PR.box(sx, sy, sz, 1.5), mat, M4.trs(tmpM(), x, y, z, yaw));
  // lab consoles: base + tilted screen
  function console_(cx, cz, yaw) {
    const x = w(cx), z = w(cz), f = floorAt(cx, cz);
    const base = PR.box(1.4, 0.9, 0.6, 1.5); prop(base, 'steel', M4.trs(tmpM(), x, f + 0.45, z, yaw));
    const scr = new Mesh(); PR.face(scr, [0, 0, 0.045], [0.6, 0, 0], [0, 0.28, 0], 1.2, 0.6, 0.28, 0.56); PR.box(1.25, 0.6, 0.05, 4, scr);
    const m = M4.trs(tmpM(), 0, 0, 0, yaw); const t = M4.trs(tmpM(), 0, 0, 0, 0, -0.75);
    M4.mul(m, m, t); m[12] = x - Math.sin(yaw) * 0.05; m[13] = f + 1.12; m[14] = z - Math.cos(yaw) * 0.05;
    prop(scr, 'screen', m);
  }
  console_(15.6, 13.5, -PI / 2); console_(15.6, 15.5, -PI / 2); console_(32.4, 12.5, PI / 2); console_(3.5, 33.4, PI); console_(2.6, 32, -PI / 2);
  console_(22.5, 10.4, PI); console_(25.5, 10.4, PI);
  // pump hall pipes along walls
  function pipe(x0, z0, x1, z1, y, r = 0.22) {
    const L = Math.hypot(x1 - x0, z1 - z0), yaw = Math.atan2(x1 - x0, z1 - z0);
    prop(PR.cyl(r, r, L, 12, 1.5, false), 'steel', M4.trs(tmpM(), (x0 + x1) / 2, y, (z0 + z1) / 2, yaw, PI / 2));
    for (let s = 1; s < L / 2; s++) { const t = s * 2 / L; prop(PR.cyl(r + 0.08, r + 0.08, 0.14, 12, 1), 'steel', M4.trs(tmpM(), lerp(x0, x1, t), y, lerp(z0, z1, t), yaw, PI / 2)); }
  }
  pipe(w(2) + 0.35, w(22.2), w(2) + 0.35, w(29.8), 2.2); pipe(w(2) + 0.35, w(22.2), w(2) + 0.35, w(29.8), 1.4, 0.16);
  pipe(w(2.2), w(22) + 0.35, w(11.8), w(22) + 0.35, 3.4); pipe(w(6.2), w(34) - 0.35, w(13.8), w(34) - 0.35, 2.6, 0.3);
  // tanks on blocker cells
  for (const [cx, cz] of [[6, 25], [10, 25], [8, 29]]) {
    const x = w(cx + 0.5), z = w(cz + 0.5), f = -3;
    prop(PR.lathe([[0.95, 0], [0.95, 5.2], [0.8, 5.8], [0.35, 6.1], [0.2, 6.3]], 20, 2), 'steel', M4.trs(tmpM(), x, f, z));
    for (const y of [0.6, 2.4, 4.2]) prop(PR.torus(0.97, 0.06, 20, 6, 1), 'steel', M4.trs(tmpM(), x, f + y, z));
    prop(PR.cyl(0.14, 0.14, 8.5 - 6.3, 8, 1, false), 'steel', M4.trs(tmpM(), x, f + 6.3 + (8.5 - 6.3) / 2, z));
  }
  // crystal clusters (corruption)
  const crng = mulberry(4242);
  function cluster(x, y, z, n, size, mat = 'crystal', up = 1) {
    for (let k = 0; k < n; k++) {
      const s = size * (0.5 + crng() * 0.7), a = crng() * TAU, tilt = (0.2 + crng() * 0.5) * up;
      const m = PR.crystal(0.16 * s, 1.1 * s, 0.25 * s, 5 + (k & 1), 1.5, undefined, crng());
      prop(m, mat, M4.trs(tmpM(), x + Math.cos(a) * 0.35 * size, y, z + Math.sin(a) * 0.35 * size, a, up > 0 ? tilt : PI - tilt * 0.5));
    }
  }
  for (const [cx, cz, n, s] of [[35.3, 3, 5, 1.6], [46.7, 3.5, 4, 1.4], [35.3, 15.6, 5, 1.8], [46.7, 15.5, 6, 1.5], [37.6, 6.5, 3, 1.1], [43.4, 12.5, 3, 1.1], [41, 2.3, 4, 1.2], [36, 9, 4, 1.3], [46.3, 10, 4, 1.4]])
    cluster(w(cx), 0, w(cz), n, s);
  for (const [cx, cz] of [[38, 4], [44, 4], [38, 15], [44, 15], [41, 6], [41, 13]]) cluster(w(cx), 12, w(cz), 4, 2.2, 'crystal', -1);
  for (const [cx, cz, s] of [[36.3, 18.4, 0.9], [41.7, 24.6, 1.0], [8.7, 21.5, 0.8], [2.4, 18.4, 1.0], [4.6, 20.6, 0.8], [13.5, 22.4, 0.9], [2.4, 26.5, 0.9]])
    cluster(w(cx), floorAt(cx, cz), w(cz), 3, s);
  // seed sculpture on the atrium dais
  { const x = 48, z = 58, f = 1.2;
    for (let k = 0; k < 6; k++) { const a = k / 6 * TAU + 0.3; prop(PR.crystal(0.32, 2.6 + (k % 3) * 0.5, 0.4, 6, 3), 'ice', M4.trs(tmpM(), x + Math.cos(a) * 0.55, f + 0.3, z + Math.sin(a) * 0.55, a, 0.35)); }
    prop(PR.sphere(0.5, 10, 16, 1), 'glowCyan', M4.trs(tmpM(), x, f + 1.3, z));
    prop(PR.cyl(1.25, 1.4, 0.3, 24, 1.5), 'steel', M4.trs(tmpM(), x, f + 0.15, z));
    LV.circles.push({ x, z, r: 1.3, top: f + 4 });
  }
  // railings on the high side of drops
  for (const r of LV.rails) {
    const hx = (r.hi % LV.W + 0.5) * CS, hz = ((r.hi / LV.W | 0) + 0.5) * CS;
    const alongX = r.z0 === r.z1, L = Math.hypot(r.x1 - r.x0, r.z1 - r.z0);
    const ix = alongX ? 0 : Math.sign(hx - r.x0) * 0.08, iz = alongX ? Math.sign(hz - r.z0) * 0.08 : 0;
    const mx = (r.x0 + r.x1) / 2 + ix, mz = (r.z0 + r.z1) / 2 + iz;
    const yaw = alongX ? PI / 2 : 0, f0 = LV.fAtI(r.hi, r.x0 + ix, r.z0 + iz), f1 = LV.fAtI(r.hi, r.x1 + ix, r.z1 + iz), pitch = Math.atan2(f1 - f0, L) * (alongX ? -1 : -1);
    const ym = (f0 + f1) / 2;
    for (const hy of [1.0, 0.55]) prop(PR.box(0.07, 0.07, L, 1), 'steel', M4.trs(tmpM(), mx, ym + hy, mz, yaw, alongX ? Math.atan2(f1 - f0, L) * -1 : Math.atan2(f1 - f0, L) * -1));
    for (let s = 0; s < 2; s++) { const t = s / 2 + 0.25, px = lerp(r.x0, r.x1, t) + ix, pz = lerp(r.z0, r.z1, t) + iz, fy = lerp(f0, f1, t); prop(PR.box(0.06, 1.0, 0.06, 1), 'steel', M4.trs(tmpM(), px, fy + 0.5, pz)); }
    void pitch;
  }
  // window frames (atrium south)
  for (let x = 0; x < LV.W; x++) {
    const i = 34 * LV.W + x; if (LV.kind[i] !== 3) continue;
    const z = 34 * CS, yb = 0.9, yt = 8.4, h = yt - yb;
    for (const xx of [x * CS, x * CS + CS]) steelBox(xx, yb + h / 2, z, 0.18, h, 0.3);
    for (const y of [yb, yb + h / 3, yb + 2 * h / 3, yt]) steelBox(x * CS + 1, y, z, 2, 0.14, 0.26);
  }
  // ceiling beams in the atrium (open skylight frame)
  for (const cx of [21, 23, 25, 27]) steelBox(w(cx), 11.8, w(28), 0.25, 0.4, 14);
  for (const cz of [25, 28, 32]) steelBox(w(24), 11.8, w(cz), 12, 0.4, 0.25);
  // door status lamps above every door, both sides
  const DOORLAMP = { plain: 'lightCyan', red: 'lightRed', gold: 'lightGold', exit: 'lightCyan', oneway: 'lightCyan' };
  for (const d of LV.doors) {
    if (d.type === 'secret') continue;
    const x = (d.x + 0.5) * CS, z = (d.z + 0.5) * CS, y = LV.reg[d.i].f + 3.25;
    for (const s of [-1, 1]) {
      const ox = d.ew ? s * 1.02 : 0, oz = d.ew ? 0 : s * 1.02;
      prop(PR.box(d.ew ? 0.06 : 1.2, 0.12, d.ew ? 1.2 : 0.06, 1), DOORLAMP[d.type], M4.trs(tmpM(), x + ox, y, z + oz));
    }
  }
  // signs: [text, x, y, z, facing yaw]
  for (const [t, cx, y, cz, yaw] of [
    ['LAB 1', 21, 5.1, 12.4, PI / 2], ['LAB 2', 27, 5.1, 13.4, -PI / 2], ['SEED|STACKS', 22.3, 4.7, 10, 0], ['PUMP|HALL', 6.5, 6.2, 14, PI],
    ['CORE', 32, 4.4, 26.3, -PI / 2], ['EXIT', 45.5, 4.4, 17, PI], ['GERMINATION|CORE', 38.5, 3.8, 18, 0], ['LABS', 23.5, 4.3, 19, 0]]) {
    const m = new Mesh(); PR.face(m, [0, 0, 0.045], [0.65, 0, 0], [0, 0.33, 0], 1.3, 0.65, -0.33, 1.32); PR.box(1.34, 0.7, 0.05, 6, m);
    const key = 'sign:' + t; signs.push(t);
    prop(m, key, M4.trs(tmpM(), w(cx), y, w(cz), yaw + PI));
  }

  // ---- entities ----
  const ents = [];
  const E = (type, cx, cz, o = {}) => ents.push({ type, x: w(cx), z: w(cz), ...o });
  E('start', 43.5, 31.5, { yaw: PI / 2 });
  // enemies placed at load
  [['splinter', 36.5, 31.5], ['splinter', 21.5, 23.5], ['splinter', 26.5, 32.5], ['splinter', 30.5, 25.5], ['lantern', 19.5, 26.5], ['lantern', 28.5, 30.5], ['lantern', 24.5, 20],
    ['splinter', 22.5, 11.5], ['splinter', 25.5, 16.5], ['lantern', 29.5, 12.5], ['lantern', 31.5, 15.5], ['lantern', 17.5, 6.5],
    ['splinter', 3.5, 4.5], ['splinter', 8.5, 11.5], ['splinter', 12.5, 6.5], ['splinter', 5.5, 9.5], ['lantern', 6.5, 6.5], ['lantern', 11.5, 12.5],
    ['warden', 4.5, 27.5], ['warden', 11, 31.5], ['lantern', 11.5, 22.5], ['lantern', 3.5, 24.5], ['splinter', 8.5, 26.5], ['splinter', 7.5, 32.5],
    ['splinter', 35.5, 27.5], ['lantern', 37.5, 19.5], ['lantern', 40.5, 23.5], ['boss', 41, 9.5]].forEach(([t, x, z]) => E(t, x, z));
  // pickups
  [['health', 31.5, 33.5], ['health', 16.5, 33.5], ['shield', 23.3, 28.3], ['shells', 30.5, 19.5],
    ['scatter', 16.2, 13.5], ['shells', 18.5, 11.5], ['health', 18.5, 16.5],
    ['keyRed', 32.3, 14.5], ['health', 28.5, 16.5],
    ['shield', 29.5, 8.5, { secret: 1 }], ['medkit', 31.5, 8.5], ['shells', 30.5, 7.5],
    ['coil', 12.5, 2.5], ['bolts', 2.5, 12.5], ['bolts', 8.5, 2.5], ['health', 5.5, 12.5],
    ['health', 2.5, 22.5], ['bolts', 6.5, 27.5], ['shells', 13.5, 33.5], ['shield', 9.5, 33.5],
    ['flare', 12.6, 29], ['cores', 13.5, 31.5], ['keyGold', 3.5, 32.6], ['health', 2.5, 31.5],
    ['cores', 2.5, 18.5], ['medkit', 3.5, 19.5], ['shield', 4.5, 20.5],
    ['health', 36.5, 24.5], ['medkit', 41.5, 24.5], ['shield', 41.5, 18.5], ['shells', 36.5, 18.5], ['bolts', 39.3, 21.5], ['cores', 37.8, 21.5],
    ['health', 35.5, 2.5], ['health', 46.5, 2.5], ['cores', 35.5, 16.5], ['bolts', 46.5, 16.5], ['shells', 41, 2.5], ['cores', 41, 16.4]].forEach(([t, x, z, o]) => E(t, x, z, o));

  // spawn groups fired by events
  const groups = {
    lab1: [['splinter', 16.5, 11.5], ['splinter', 19.5, 16.5], ['lantern', 17.5, 15]],
    redkey: [['warden', 23.5, 11.5], ['splinter', 21.5, 16.5], ['splinter', 26.5, 10.5]],
    tunnel: [['splinter', 7.5, 21.3], ['splinter', 8.5, 21.6]],
    goldkey: [['warden', 8.5, 24.5], ['splinter', 12.5, 26.5], ['splinter', 6.5, 31.5]],
  };
  // triggers: cell rect -> event
  const triggers = [
    { r: [16, 19, 31, 33], ev: 'atrium' }, { r: [21, 10, 26, 17], ev: 'labs' }, { r: [2, 2, 13, 13], ev: 'stacks' },
    { r: [7, 14, 8, 15], ev: 'tunnel' }, { r: [2, 22, 13, 33], ev: 'pump' }, { r: [36, 18, 41, 24], ev: 'ante' },
    { r: [35, 2, 46, 15], ev: 'arena' }, { r: [44, 18, 46, 20], ev: 'exit' },
  ];
  // attract-mode camera path: [x,y,z, lookx,looky,lookz] in world units
  const tour = [
    [w(30), 2.2, w(32.5), w(22), 4, w(26)], [w(24), 6.5, w(33), w(24), 3, w(22)], [w(19.5), 5, w(20), w(28), 2, w(29)],
    [w(23.5), 4.8, w(16.5), w(23.5), 4.5, w(10)], [w(12.5), 5.2, w(12.5), w(3), 4, w(3)], [w(7.5), 5.2, w(12.5), w(7.5), 1, w(22)],
    [w(8), 1.5, w(23), w(8), -1, w(32)], [w(12.8), 2.5, w(30), w(3), -1, w(25)], [w(38.5), 2.5, w(20), w(38.5), 3, w(10)],
    [w(41), 3, w(15.5), w(41), 6, w(9.5)], [w(36.5), 6, w(4), w(41), 4, w(9.5)], [w(42), 2, w(31), w(33), 2, w(31)],
  ];
  return { lights, props, signs, ents, groups, triggers, tour, colors: { WARM, COOL, CYAN, ORANGE, MAGENTA, RED, WHITE, GOLD } };
})();
