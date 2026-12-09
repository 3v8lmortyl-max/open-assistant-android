// ---------- mesh building: primitives, level geometry, baked lighting ----------
class Mesh {
  constructor() { this.p = []; this.n = []; this.t = []; this.u = []; this.i = []; }
  get vc() { return this.p.length / 3; }
  v(px, py, pz, nx, ny, nz, u, v, tx, ty, tz, tw) { this.p.push(px, py, pz); this.n.push(nx, ny, nz); this.u.push(u, v); this.t.push(tx, ty, tz, tw); return this.vc - 1; }
  tri(a, b, c) { this.i.push(a, b, c); }
  // append another mesh transformed by column-major matrix m (uniform scale assumed)
  add(o, m) {
    const base = this.vc;
    for (let k = 0; k < o.vc; k++) {
      const x = o.p[k * 3], y = o.p[k * 3 + 1], z = o.p[k * 3 + 2];
      const nx = o.n[k * 3], ny = o.n[k * 3 + 1], nz = o.n[k * 3 + 2];
      const tx = o.t[k * 4], ty = o.t[k * 4 + 1], tz = o.t[k * 4 + 2];
      let px = x, py = y, pz = z, qx = nx, qy = ny, qz = nz, rx = tx, ry = ty, rz = tz;
      if (m) {
        px = m[0] * x + m[4] * y + m[8] * z + m[12]; py = m[1] * x + m[5] * y + m[9] * z + m[13]; pz = m[2] * x + m[6] * y + m[10] * z + m[14];
        qx = m[0] * nx + m[4] * ny + m[8] * nz; qy = m[1] * nx + m[5] * ny + m[9] * nz; qz = m[2] * nx + m[6] * ny + m[10] * nz;
        rx = m[0] * tx + m[4] * ty + m[8] * tz; ry = m[1] * tx + m[5] * ty + m[9] * tz; rz = m[2] * tx + m[6] * ty + m[10] * tz;
        const l = 1 / (Math.hypot(qx, qy, qz) || 1), lt = 1 / (Math.hypot(rx, ry, rz) || 1);
        qx *= l; qy *= l; qz *= l; rx *= lt; ry *= lt; rz *= lt;
      }
      this.v(px, py, pz, qx, qy, qz, o.u[k * 2], o.u[k * 2 + 1], rx, ry, rz, o.t[k * 4 + 3]);
    }
    for (const ix of o.i) this.i.push(ix + base);
    return this;
  }
}

const PR = (() => {
  // quad face: centre c, half axes ax (u dir) and ay (up dir); normal = ax x ay
  function face(m, c, ax, ay, ts, ou = 0, ov = 0, tsv = ts) {
    const la = Math.hypot(...ax), lb = Math.hypot(...ay);
    const n = [ax[1] * ay[2] - ax[2] * ay[1], ax[2] * ay[0] - ax[0] * ay[2], ax[0] * ay[1] - ax[1] * ay[0]], ln = Math.hypot(...n);
    const T = [ax[0] / la, ax[1] / la, ax[2] / la];
    const b = m.vc;
    for (const [su, sv] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) {
      m.v(c[0] + ax[0] * su + ay[0] * sv, c[1] + ax[1] * su + ay[1] * sv, c[2] + ax[2] * su + ay[2] * sv,
        n[0] / ln, n[1] / ln, n[2] / ln, (su * la + ou) / ts, -(sv * lb + ov) / tsv, T[0], T[1], T[2], -1);
    }
    m.tri(b, b + 1, b + 2); m.tri(b, b + 2, b + 3);
  }
  function box(w, h, d, ts = 1, m = new Mesh(), cx = 0, cy = 0, cz = 0) {
    const x = w / 2, y = h / 2, z = d / 2;
    face(m, [cx, cy, cz + z], [x, 0, 0], [0, y, 0], ts);
    face(m, [cx, cy, cz - z], [-x, 0, 0], [0, y, 0], ts);
    face(m, [cx + x, cy, cz], [0, 0, -z], [0, y, 0], ts);
    face(m, [cx - x, cy, cz], [0, 0, z], [0, y, 0], ts);
    face(m, [cx, cy + y, cz], [x, 0, 0], [0, 0, -z], ts);
    face(m, [cx, cy - y, cz], [x, 0, 0], [0, 0, z], ts);
    return m;
  }
  // frustum along y, centred; r0 bottom, r1 top
  function cyl(r0, r1, h, seg, ts = 1, caps = true, m = new Mesh()) {
    const b = m.vc, sl = (r0 - r1) / h, ln = Math.hypot(1, sl), ar = (r0 + r1) / 2;
    for (let k = 0; k <= seg; k++) {
      const a = k / seg * TAU, s = Math.sin(a), c = Math.cos(a);
      m.v(r0 * s, -h / 2, r0 * c, s / ln, sl / ln, c / ln, a * ar / ts, h / 2 / ts, c, 0, -s, -1);
      m.v(r1 * s, h / 2, r1 * c, s / ln, sl / ln, c / ln, a * ar / ts, -h / 2 / ts, c, 0, -s, -1);
    }
    for (let k = 0; k < seg; k++) { const i = b + k * 2; m.tri(i, i + 2, i + 3); m.tri(i, i + 3, i + 1); }
    if (caps) for (const top of [1, 0]) {
      const y = top ? h / 2 : -h / 2, r = top ? r1 : r0; if (r <= 0) continue;
      const c0 = m.v(0, y, 0, 0, top ? 1 : -1, 0, 0, 0, 1, 0, 0, top ? -1 : 1);
      for (let k = 0; k <= seg; k++) { const a = k / seg * TAU; m.v(r * Math.sin(a), y, r * Math.cos(a), 0, top ? 1 : -1, 0, r * Math.sin(a) / ts, r * Math.cos(a) / ts, 1, 0, 0, top ? -1 : 1); }
      for (let k = 0; k < seg; k++) top ? m.tri(c0, c0 + 1 + k, c0 + 2 + k) : m.tri(c0, c0 + 2 + k, c0 + 1 + k);
    }
    return m;
  }
  function sphere(r, rings, seg, ts = 1, m = new Mesh(), sy = 1) {
    const b = m.vc;
    for (let i = 0; i <= rings; i++) {
      const th = i / rings * PI, st = Math.sin(th), ct = Math.cos(th);
      for (let k = 0; k <= seg; k++) {
        const a = k / seg * TAU, s = Math.sin(a), c = Math.cos(a);
        m.v(r * st * s, r * ct * sy, r * st * c, st * s, ct, st * c, a * r / ts, th * r / ts, c, 0, -s, -1);
      }
    }
    for (let i = 0; i < rings; i++) for (let k = 0; k < seg; k++) {
      const a = b + i * (seg + 1) + k, c = a + seg + 1;
      m.tri(a, c, c + 1); m.tri(a, c + 1, a + 1);
    }
    return m;
  }
  // flat triangle with planar uv
  function ftri(m, A, B, C, ts = 1) {
    const e1 = [B[0] - A[0], B[1] - A[1], B[2] - A[2]], e2 = [C[0] - A[0], C[1] - A[1], C[2] - A[2]];
    let n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]];
    const ln = Math.hypot(...n) || 1; n = n.map(v => v / ln);
    const le = Math.hypot(...e1) || 1, T = e1.map(v => v / le);
    const Bv = [n[1] * T[2] - n[2] * T[1], n[2] * T[0] - n[0] * T[2], n[0] * T[1] - n[1] * T[0]];
    const uv = P => { const d = [P[0] - A[0], P[1] - A[1], P[2] - A[2]]; return [(d[0] * T[0] + d[1] * T[1] + d[2] * T[2]) / ts, (d[0] * Bv[0] + d[1] * Bv[1] + d[2] * Bv[2]) / ts]; };
    const b = m.vc;
    for (const P of [A, B, C]) { const [u, v] = uv(P); m.v(P[0], P[1], P[2], n[0], n[1], n[2], u, v, T[0], T[1], T[2], 1); }
    m.tri(b, b + 1, b + 2);
  }
  // crystal bipyramid along y
  function crystal(r, up, down, sides, ts = 1, m = new Mesh(), twist = 0) {
    const ring = []; for (let k = 0; k < sides; k++) { const a = k / sides * TAU + twist; ring.push([Math.sin(a) * r, 0, Math.cos(a) * r]); }
    const top = [0, up, 0], bot = [0, -down, 0];
    for (let k = 0; k < sides; k++) { const a = ring[k], b = ring[(k + 1) % sides]; ftri(m, a, b, top, ts); if (down > 0) ftri(m, b, a, bot, ts); }
    return m;
  }
  function torus(R, r, seg, sides, ts = 1, m = new Mesh()) {
    const b = m.vc;
    for (let i = 0; i <= seg; i++) {
      const a = i / seg * TAU, ca = Math.cos(a), sa = Math.sin(a);
      for (let j = 0; j <= sides; j++) {
        const t = j / sides * TAU, ct = Math.cos(t), st = Math.sin(t);
        m.v((R + r * ct) * ca, r * st, (R + r * ct) * sa, ct * ca, st, ct * sa, a * R / ts, t * r / ts, -sa, 0, ca, 1);
      }
    }
    for (let i = 0; i < seg; i++) for (let j = 0; j < sides; j++) {
      const a = b + i * (sides + 1) + j, c = a + sides + 1;
      m.tri(a, a + 1, c + 1); m.tri(a, c + 1, c);
    }
    return m;
  }
  // lathe: profile [[r,y],...] bottom->top around y
  function lathe(prof, seg, ts = 1, m = new Mesh()) {
    const b = m.vc;
    for (let i = 0; i < prof.length; i++) {
      const p0 = prof[Math.max(0, i - 1)], p1 = prof[Math.min(prof.length - 1, i + 1)];
      const dr = p1[0] - p0[0], dy = p1[1] - p0[1], l = Math.hypot(dr, dy) || 1, nr = dy / l, ny = -dr / l;
      for (let k = 0; k <= seg; k++) {
        const a = k / seg * TAU, s = Math.sin(a), c = Math.cos(a);
        m.v(prof[i][0] * s, prof[i][1], prof[i][0] * c, nr * s, ny, nr * c, a * 0.5 / ts, -prof[i][1] / ts, c, 0, -s, -1);
      }
    }
    for (let i = 0; i < prof.length - 1; i++) for (let k = 0; k < seg; k++) {
      const a = b + i * (seg + 1) + k, c = a + seg + 1;
      m.tri(a, a + 1, c + 1); m.tri(a, c + 1, c);
    }
    return m;
  }
  return { face, box, cyl, sphere, ftri, crystal, torus, lathe };
})();

// ---------------- level geometry ----------------
const THEMES = {
  lab: { floor: 'tile', wall: 'panel', ceil: 'ceiling', trim: 'steel', riser: 'steel', amb: [0.11, 0.12, 0.14] },
  service: { floor: 'grate', wall: 'steel', ceil: 'steel', trim: 'steel', riser: 'steel', amb: [0.07, 0.08, 0.1] },
  atrium: { floor: 'tile', wall: 'ice', ceil: 'steel', trim: 'steel', riser: 'panel', amb: [0.1, 0.14, 0.2] },
  storage: { floor: 'grate', wall: 'steel', ceil: 'steel', trim: 'steel', riser: 'rack', amb: [0.08, 0.1, 0.13] },
  pump: { floor: 'concrete', wall: 'concrete', ceil: 'concrete', trim: 'steel', riser: 'concrete', amb: [0.12, 0.1, 0.085], hot: true },
  core: { floor: 'ice', wall: 'crystal', ceil: 'ice', trim: 'steel', riser: 'crystal', amb: [0.11, 0.06, 0.12] },
};

const LG = (() => {
  const { W, H, CS } = LV;
  const CH = 8; // chunk size in cells
  // world vertex: pos3 nrm3 tan4 uv2 lit4 dir3 = 19 floats
  const buckets = new Map(); // key mat|chunk -> Mesh
  const glass = new Mesh();
  function bucket(mat, x, z) {
    const k = mat + '|' + Math.floor(x / (CS * CH)) + ',' + Math.floor(z / (CS * CH));
    let b = buckets.get(k); if (!b) { b = new Mesh(); b.mat = mat; buckets.set(k, b); } return b;
  }
  // bilinear quad patch with corners P00 (s0,t0) P10 (s1,t0) P01 (s0,t1) P11 (s1,t1); nu x nv subdivisions
  function patch(mat, P00, P10, P01, P11, nu, nv, uvf, T, tw) {
    const cx = (P00[0] + P11[0]) / 2, cz = (P00[2] + P11[2]) / 2, m = bucket(mat, cx, cz), b = m.vc;
    // normal from diagonals
    const d1 = [P11[0] - P00[0], P11[1] - P00[1], P11[2] - P00[2]], d2 = [P10[0] - P01[0], P10[1] - P01[1], P10[2] - P01[2]];
    let n = [d2[1] * d1[2] - d2[2] * d1[1], d2[2] * d1[0] - d2[0] * d1[2], d2[0] * d1[1] - d2[1] * d1[0]];
    const ln = Math.hypot(...n) || 1; n = n.map(v => v / ln);
    for (let j = 0; j <= nv; j++) for (let i = 0; i <= nu; i++) {
      const s = i / nu, t = j / nv, P = [0, 1, 2].map(k => (P00[k] * (1 - s) + P10[k] * s) * (1 - t) + (P01[k] * (1 - s) + P11[k] * s) * t);
      const [u, v] = uvf(P);
      m.v(P[0], P[1], P[2], n[0], n[1], n[2], u, v, T[0], T[1], T[2], tw);
    }
    for (let j = 0; j < nv; j++) for (let i = 0; i < nu; i++) {
      const a = b + j * (nu + 1) + i, c = a + nu + 1;
      m.tri(a, a + 1, c + 1); m.tri(a, c + 1, c);
    }
  }
  const MATSCALE = { panel: 2, ice: 4, steel: 1.5, tile: 2.5, grate: 1, grateHot: 1, concrete: 3, ceiling: 2, crystal: 3, rack: 2, light: 1, lightCool: 1, screen: 1, door: 1, gun: 1 };
  const matOf = (r, slot) => { const th = THEMES[r.th]; let m = (slot === 'floor' && r.floorMat) || (slot === 'riser' && r.riser) || th[slot]; if (m === 'grate' && th.hot) m = 'grateHot'; return m; };

  // vertical face along a cell edge, from line (yb0->yb1) to (yt0->yt1). (x0,z0)->(x1,z1) runs left->right seen from the room.
  function vface(mat, x0, z0, x1, z1, yb0, yb1, yt0, yt1) {
    if (yt0 - yb0 < 0.01 && yt1 - yb1 < 0.01) return;
    const ts = MATSCALE[mat] || 2, dx = x1 - x0, dz = z1 - z0, L = Math.hypot(dx, dz), T = [dx / L, 0, dz / L];
    const uvf = P => [(P[0] * T[0] + P[2] * T[2]) / ts, -P[1] / ts];
    const nu = Math.max(1, Math.round(L / 0.67)), nv = Math.max(1, Math.round(Math.max(yt0 - yb0, yt1 - yb1) / 1.0));
    patch(mat, [x0, yb0, z0], [x1, yb1, z1], [x0, yt0, z0], [x1, yt1, z1], nu, nv, uvf, T, -1);
  }
  // wall with trim bands
  function wallBands(r, x0, z0, x1, z1, f0, f1, c0, c1, window) {
    const wall = matOf(r, 'wall'), trim = matOf(r, 'trim');
    const hmin = Math.min(c0 - f0, c1 - f1);
    const sk = hmin > 1.5 ? 0.35 : 0, top = hmin > 2.5 ? 0.3 : 0;
    if (sk) vface(trim, x0, z0, x1, z1, f0, f1, f0 + sk, f1 + sk);
    if (window) {
      const wb = Math.max(f0, f1) + 0.9, wt = Math.min(Math.min(c0, c1) - 1.2, wb + 7.5);
      vface(wall, x0, z0, x1, z1, f0 + sk, f1 + sk, wb, wb);
      vface(wall, x0, z0, x1, z1, wt, wt, c0 - top, c1 - top);
      window.push({ x0, z0, x1, z1, yb: wb, yt: wt });
    } else vface(wall, x0, z0, x1, z1, f0 + sk, f1 + sk, c0 - top, c1 - top);
    if (top) vface(trim, x0, z0, x1, z1, c0 - top, c1 - top, c0, c1);
  }
  function hface(mat, i, up) { // floor (up) or ceiling patch for cell i
    const x = (i % W) * CS, z = ((i / W) | 0) * CS, ts = MATSCALE[mat] || 2;
    const yf = (px, pz) => up ? LV.fAtI(i, px, pz) : LV.cAtI(i, px, pz);
    const uvf = P => [P[0] / ts, P[2] / ts];
    // floor: corners so that normal points up: P00=(x,z+CS) P10=(x+CS,z+CS) P01=(x,z) P11=(x+CS,z)
    if (up) patch(mat, [x, yf(x, z + CS), z + CS], [x + CS, yf(x + CS, z + CS), z + CS], [x, yf(x, z), z], [x + CS, yf(x + CS, z), z], 3, 3, uvf, [1, 0, 0], -1);
    else patch(mat, [x, yf(x, z), z], [x + CS, yf(x + CS, z), z], [x, yf(x, z + CS), z + CS], [x + CS, yf(x + CS, z + CS), z + CS], 3, 3, uvf, [1, 0, 0], 1);
  }

  function build(props) {
    const windows = [];
    for (let i = 0; i < W * H; i++) {
      const k = LV.kind[i]; if (k !== 1 && k !== 2) continue;
      const r = LV.reg[i], x = (i % W) * CS, z = ((i / W) | 0) * CS;
      hface(k === 2 ? 'steel' : matOf(r, 'floor'), i, true);
      if (!LV.sky[i]) hface(k === 2 ? 'steel' : matOf(r, 'ceil'), i, false);
      // edges: [neighbour dx,dz, edge start (left seen from inside), edge end]
      const E = [
        [0, -1, [x + CS, z], [x, z]],          // north edge, seen from inside looking north: left=x? (viewer faces -z, right=+x) -> start at x, end at x+CS
        [0, 1, [x, z + CS], [x + CS, z + CS]],
        [-1, 0, [x, z], [x, z + CS]],
        [1, 0, [x + CS, z + CS], [x + CS, z]],
      ];
      for (const [dx, dz, A0, A1] of E) {
        // orient so that the face normal points into this cell: viewer inside looks toward the edge; left->right
        let P0 = A0, P1 = A1;
        if (dz === -1) { P0 = [x, z]; P1 = [x + CS, z]; }
        if (dz === 1) { P0 = [x + CS, z + CS]; P1 = [x, z + CS]; }
        if (dx === -1) { P0 = [x, z + CS]; P1 = [x, z]; }
        if (dx === 1) { P0 = [x + CS, z]; P1 = [x + CS, z + CS]; }
        const nx = (i % W) + dx, nz = ((i / W) | 0) + dz, j = (nx < 0 || nz < 0 || nx >= W || nz >= H) ? -1 : nz * W + nx;
        const f0 = LV.fAtI(i, P0[0], P0[1]), f1 = LV.fAtI(i, P1[0], P1[1]), c0 = LV.cAtI(i, P0[0], P0[1]), c1 = LV.cAtI(i, P1[0], P1[1]);
        const nk = j < 0 ? 0 : LV.kind[j];
        if (j < 0 || LV.solid[j]) {
          if (k === 2) { vface('steel', P0[0], P0[1], P1[0], P1[1], f0, f1, c0, c1); continue; }
          wallBands(r, P0[0], P0[1], P1[0], P1[1], f0, f1, c0, c1, nk === 3 ? windows : null);
          continue;
        }
        // neighbour is open: risers and ceiling steps
        const g0 = LV.fAtI(j, P0[0], P0[1]), g1 = LV.fAtI(j, P1[0], P1[1]);
        if (g0 > f0 + 0.01 || g1 > f1 + 0.01) {
          const rr = LV.reg[j]; const mat = nk === 2 ? 'steel' : matOf(rr, 'riser');
          vface(mat, P0[0], P0[1], P1[0], P1[1], f0, f1, Math.max(g0, f0), Math.max(g1, f1));
        }
        const h0 = LV.cAtI(j, P0[0], P0[1]), h1 = LV.cAtI(j, P1[0], P1[1]);
        if ((h0 < c0 - 0.01 || h1 < c1 - 0.01) && !(LV.sky[i] && LV.sky[j])) {
          vface(k === 2 ? 'steel' : matOf(r, 'wall'), P0[0], P0[1], P1[0], P1[1], Math.min(h0, c0), Math.min(h1, c1), c0, c1);
        }
      }
    }
    // static props merged into the world
    for (const p of props) { const m = bucket(p.mat, p.mtx[12], p.mtx[14]); m.add(p.mesh, p.mtx); }
    return windows;
  }

  // ---------------- lighting bake ----------------
  let lights = [], lightGrid = [];
  function setLights(L) {
    lights = L; lightGrid = Array.from({ length: W * H }, () => []);
    L.forEach((l, li) => {
      const x0 = Math.floor((l.p[0] - l.r) / CS), x1 = Math.floor((l.p[0] + l.r) / CS), z0 = Math.floor((l.p[2] - l.r) / CS), z1 = Math.floor((l.p[2] + l.r) / CS);
      for (let z = Math.max(0, z0); z <= Math.min(H - 1, z1); z++) for (let x = Math.max(0, x0); x <= Math.min(W - 1, x1); x++) lightGrid[z * W + x].push(li);
    });
  }
  const NUDGE = [[-0.03, -0.03], [0.03, -0.03], [-0.03, 0.03], [0.03, 0.03], [-0.03, 0], [0.03, 0], [0, -0.03], [0, 0.03]];
  const AODIR = []; { const r = mulberry(77); for (let k = 0; k < 8; k++) { const a = r() * TAU, c = Math.sqrt(r()) * 0.9 + 0.1; AODIR.push([Math.cos(a) * Math.sqrt(1 - c * c), c, Math.sin(a) * Math.sqrt(1 - c * c)]); } }
  // irradiance at point p with normal n (n null => probe, no lambert). returns [r,g,b,ao,dx,dy,dz]
  function shade(p, n, out, soft = 2) {
    let ox = p[0] + (n ? n[0] * 0.06 : 0), oy = p[1] + (n ? n[1] * 0.06 : 0), oz = p[2] + (n ? n[2] * 0.06 : 0);
    // vertices on cell boundaries: move the ray origin into the open cell this surface belongs to
    const oi = LV.idx(ox, oz);
    if (oi < 0 || LV.solid[oi] || LV.fAtI(oi, ox, oz) > oy + 0.02 || LV.cAtI(oi, ox, oz) < oy - 0.02) {
      for (const [ex, ez] of NUDGE) {
        const j = LV.idx(ox + ex, oz + ez);
        if (j >= 0 && !LV.solid[j] && LV.fAtI(j, ox + ex, oz + ez) <= oy + 0.02 && LV.cAtI(j, ox + ex, oz + ez) >= oy - 0.02) { ox += ex; oz += ez; break; }
      }
    }
    const ci = LV.idx(n ? ox + n[0] * 0.3 : ox, n ? oz + n[2] * 0.3 : oz);
    const reg = ci >= 0 ? LV.reg[ci] : null, amb = reg ? THEMES[reg.th].amb : [0.08, 0.08, 0.1];
    let R = 0, G = 0, B = 0, dx = 0, dy = 0, dz = 0, wsum = 0;
    const list = ci >= 0 ? lightGrid[ci] : [];
    for (const li of list) {
      const l = lights[li];
      let vis = 0, lx = 0, ly = 0, lz = 0, dist = 0;
      for (let s = 0; s < soft; s++) {
        const jx = soft > 1 ? (s === 0 ? -0.22 : 0.22) : 0;
        const tx = l.p[0] + jx, ty = l.p[1] + (s ? 0.1 : -0.1), tz = l.p[2] - jx;
        const vx = tx - ox, vy = ty - oy, vz = tz - oz, d = Math.hypot(vx, vy, vz);
        if (s === 0) { dist = d; lx = vx / d; ly = vy / d; lz = vz / d; }
        if (d > l.r) continue;
        const h = LV.ray(ox, oy, oz, vx / d, vy / d, vz / d, d - 0.08, 1);
        if (!h) vis += 1;
      }
      if (!vis || dist > l.r) continue;
      vis /= soft;
      const att = Math.pow(1 - (dist / l.r) ** 2, 2) * l.i * vis;
      const lam = n ? Math.max(0, n[0] * lx + n[1] * ly + n[2] * lz) : 1;
      if (lam <= 0 || att <= 0) continue;
      const e = att * lam;
      R += l.c[0] * e; G += l.c[1] * e; B += l.c[2] * e;
      const lum = e * (l.c[0] + l.c[1] + l.c[2]);
      dx += lx * lum; dy += ly * lum; dz += lz * lum; wsum += lum;
    }
    let ao = 1;
    if (n) { // short ambient occlusion rays in the hemisphere
      const t = Math.abs(n[1]) < 0.9 ? [0, 1, 0] : [1, 0, 0];
      const u = [n[1] * t[2] - n[2] * t[1], n[2] * t[0] - n[0] * t[2], n[0] * t[1] - n[1] * t[0]], lu = Math.hypot(...u);
      u[0] /= lu; u[1] /= lu; u[2] /= lu;
      const v = [n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]];
      let hit = 0;
      for (const d of AODIR) {
        const rx = u[0] * d[0] + n[0] * d[1] + v[0] * d[2], ry = u[1] * d[0] + n[1] * d[1] + v[1] * d[2], rz = u[2] * d[0] + n[2] * d[1] + v[2] * d[2];
        const h = LV.ray(ox, oy, oz, rx, ry, rz, 1.4, 1);
        if (h) hit += 1 - h.t / 1.4;
      }
      ao = 1 - 0.75 * hit / AODIR.length;
    }
    const a = n ? 0.55 + 0.45 * Math.max(0, n[1]) : 0.8; // sky-ish ambient from above
    out[0] = R + amb[0] * a; out[1] = G + amb[1] * a; out[2] = B + amb[2] * a; out[3] = ao;
    const ws = wsum > 0 ? 1 / wsum : 0;
    out[4] = dx * ws; out[5] = dy * ws; out[6] = dz * ws;
    // directional strength: fraction of light that is direct vs ambient
    const dl = Math.hypot(out[4], out[5], out[6]), direct = (R + G + B) / (R + G + B + (amb[0] + amb[1] + amb[2]) * a + 1e-5);
    if (dl > 0) { out[4] *= direct; out[5] *= direct; out[6] *= direct; }
    return out;
  }
  // bake all buckets incrementally; yields progress
  async function bake(onProgress) {
    const out = [];
    const list = [...buckets.values()];
    let total = 0, done = 0; for (const m of list) total += m.vc;
    const tmp = new Float32Array(7);
    let last = performance.now();
    for (const m of list) {
      const vc = m.vc, buf = new Float32Array(vc * 19);
      for (let k = 0; k < vc; k++) {
        const p = [m.p[k * 3], m.p[k * 3 + 1], m.p[k * 3 + 2]], n = [m.n[k * 3], m.n[k * 3 + 1], m.n[k * 3 + 2]];
        shade(p, n, tmp);
        const o = k * 19;
        buf[o] = p[0]; buf[o + 1] = p[1]; buf[o + 2] = p[2]; buf[o + 3] = n[0]; buf[o + 4] = n[1]; buf[o + 5] = n[2];
        buf[o + 6] = m.t[k * 4]; buf[o + 7] = m.t[k * 4 + 1]; buf[o + 8] = m.t[k * 4 + 2]; buf[o + 9] = m.t[k * 4 + 3];
        buf[o + 10] = m.u[k * 2]; buf[o + 11] = m.u[k * 2 + 1];
        for (let q = 0; q < 7; q++) buf[o + 12 + q] = tmp[q];
        if (++done % 512 === 0 && performance.now() - last > 30) { onProgress(done / total); await nextFrame(); last = performance.now(); }
      }
      // bounds
      let mn = [1e9, 1e9, 1e9], mx = [-1e9, -1e9, -1e9];
      for (let k = 0; k < vc; k++) for (let q = 0; q < 3; q++) { const v = m.p[k * 3 + q]; if (v < mn[q]) mn[q] = v; if (v > mx[q]) mx[q] = v; }
      out.push({ mat: m.mat, data: buf, idx: new Uint16Array(m.i), mn, mx });
    }
    return out;
  }
  // light probes per cell at chest height
  function probes() {
    const P = new Float32Array(W * H * 6), tmp = new Float32Array(7);
    for (let i = 0; i < W * H; i++) {
      if (LV.kind[i] !== 1 && LV.kind[i] !== 2) continue;
      const x = (i % W + 0.5) * CS, z = (((i / W) | 0) + 0.5) * CS, y = LV.fAtI(i, x, z) + 1.3;
      shade([x, y, z], null, tmp, 1);
      P[i * 6] = tmp[0] * 0.7; P[i * 6 + 1] = tmp[1] * 0.7; P[i * 6 + 2] = tmp[2] * 0.7;
      const l = Math.hypot(tmp[4], tmp[5], tmp[6]) || 1;
      P[i * 6 + 3] = tmp[4] / l; P[i * 6 + 4] = tmp[5] / l; P[i * 6 + 5] = tmp[6] / l;
    }
    return P;
  }
  return { build, bake, probes, setLights, shade, buckets, glass, MATSCALE };
})();
