// ---------- procedural texture generator: operator functions on float fields ----------
const TG = (() => {
  let N = 256;
  const F = (v = 0) => { const a = new Float32Array(N * N); if (v) a.fill(v); return a; };

  // tileable value noise with separate lattice counts per axis
  function vnoise(px, py, seed) {
    const r = mulberry(seed), lat = new Float32Array(px * py);
    for (let i = 0; i < lat.length; i++) lat[i] = r();
    const o = F(), sx = px / N, sy = py / N;
    const X0 = new Int32Array(N), X1 = new Int32Array(N), TX = new Float32Array(N);
    for (let x = 0; x < N; x++) { const f = x * sx, i = Math.floor(f), t = f - i; X0[x] = i % px; X1[x] = (i + 1) % px; TX[x] = t * t * (3 - 2 * t); }
    for (let y = 0; y < N; y++) {
      const f = y * sy, j = Math.floor(f), t = f - j, ty = t * t * (3 - 2 * t), r0 = (j % py) * px, r1 = ((j + 1) % py) * px;
      for (let x = 0; x < N; x++) {
        const a = lat[r0 + X0[x]], b = lat[r0 + X1[x]], c = lat[r1 + X0[x]], d = lat[r1 + X1[x]], tx = TX[x];
        o[y * N + x] = a + (b - a) * tx + (c - a) * ty + (a - b - c + d) * tx * ty;
      }
    }
    return o;
  }
  function fbm(px, py, oct, seed, gain = 0.5) {
    const o = F(); let amp = 1, tot = 0;
    for (let k = 0; k < oct; k++) {
      const n = vnoise(Math.min(px << k, N), Math.min(py << k, N), seed + k * 101);
      for (let i = 0; i < o.length; i++) o[i] += n[i] * amp;
      tot += amp; amp *= gain;
    }
    for (let i = 0; i < o.length; i++) o[i] /= tot;
    return o;
  }
  // cellular: random (jit=1) or hex lattice (hex=true). returns f1,f2 (texture units) and id
  function cells(cx, cy, seed, hex = false, jit = 1) {
    const r = mulberry(seed), P = new Float32Array(cx * cy * 2), ID = new Float32Array(cx * cy);
    for (let j = 0; j < cy; j++) for (let i = 0; i < cx; i++) {
      const k = j * cx + i;
      if (hex) { P[k * 2] = (i + 0.5 + (j & 1) * 0.5) / cx; P[k * 2 + 1] = (j + 0.5) / cy; }
      else { P[k * 2] = (i + 0.5 + (r() - 0.5) * jit) / cx; P[k * 2 + 1] = (j + 0.5 + (r() - 0.5) * jit) / cy; }
      ID[k] = r();
    }
    const f1 = F(), f2 = F(), id = F();
    for (let y = 0; y < N; y++) {
      const v = (y + 0.5) / N, cj = Math.floor(v * cy);
      for (let x = 0; x < N; x++) {
        const u = (x + 0.5) / N, ci = Math.floor(u * cx);
        let d1 = 9, d2 = 9, best = 0;
        for (let dj = -2; dj <= 2; dj++) for (let di = -2; di <= 2; di++) {
          let ii = ci + di, jj = cj + dj, ou = 0, ov = 0;
          if (ii < 0) { ii += cx; ou = -1; } else if (ii >= cx) { ii -= cx; ou = 1; }
          if (jj < 0) { jj += cy; ov = -1; } else if (jj >= cy) { jj -= cy; ov = 1; }
          const k = jj * cx + ii, dx = P[k * 2] + ou - u, dy = P[k * 2 + 1] + ov - v, d = Math.sqrt(dx * dx + dy * dy);
          if (d < d1) { d2 = d1; d1 = d; best = k; } else if (d < d2) d2 = d;
        }
        const o = y * N + x; f1[o] = d1; f2[o] = d2; id[o] = ID[best];
      }
    }
    return { f1, f2, id };
  }
  // rectangular tiles / bricks: h = bevelled height, id per tile, lu/lv local coords
  function tiles(cols, rows, gap, bevel, stagger, seed) {
    const h = F(), id = F(), lu = F(), lv = F();
    for (let y = 0; y < N; y++) {
      const v = (y + 0.5) / N * rows, rj = Math.floor(v), fv = v - rj;
      for (let x = 0; x < N; x++) {
        let u = (x + 0.5) / N * cols + (rj & 1) * stagger; const ci = Math.floor(u), fu = u - ci;
        const e = Math.min(Math.min(fu, 1 - fu) / cols, Math.min(fv, 1 - fv) / rows);
        const o = y * N + x;
        h[o] = e < gap ? 0 : Math.min(1, (e - gap) / bevel);
        id[o] = hash3(((ci % cols) + cols) % cols, rj, seed); lu[o] = fu; lv[o] = fv;
      }
    }
    return { h, id, lu, lv };
  }
  function blur(a, rad) {
    const t = F(), o = F(), w = 2 * rad + 1;
    for (let pass = 0; pass < 2; pass++) {
      const src = pass ? o : a;
      for (let y = 0; y < N; y++) { // horizontal
        let s = 0; for (let k = -rad; k <= rad; k++) s += src[y * N + ((k % N) + N) % N];
        for (let x = 0; x < N; x++) { t[y * N + x] = s / w; s += src[y * N + (x + rad + 1) % N] - src[y * N + ((x - rad) % N + N) % N]; }
      }
      for (let x = 0; x < N; x++) { // vertical
        let s = 0; for (let k = -rad; k <= rad; k++) s += t[(((k % N) + N) % N) * N + x];
        for (let y = 0; y < N; y++) { o[y * N + x] = s / w; s += t[((y + rad + 1) % N) * N + x] - t[(((y - rad) % N + N) % N) * N + x]; }
      }
    }
    return o;
  }
  const map = (a, fn) => { const o = F(); for (let i = 0; i < a.length; i++) o[i] = fn(a[i], i); return o; };
  function norm(a) { let lo = 1e9, hi = -1e9; for (const v of a) { if (v < lo) lo = v; if (v > hi) hi = v; } const s = 1 / (hi - lo || 1); return map(a, v => (v - lo) * s); }
  function warp(a, wx, wy, amt) {
    const o = F();
    for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
      const i = y * N + x, sx = ((x + Math.round((wx[i] - 0.5) * amt * N)) % N + N) % N, sy = ((y + Math.round((wy[i] - 0.5) * amt * N)) % N + N) % N;
      o[i] = a[sy * N + sx];
    }
    return o;
  }
  // stamp discs (rivets, dots) into a field: list of [u,v,r] in texture units, profile dome
  function discs(list, a = F()) {
    for (const [u, v, r] of list) {
      const rp = r * N, cxp = u * N, cyp = v * N;
      for (let y = Math.floor(cyp - rp) - 1; y <= cyp + rp + 1; y++) for (let x = Math.floor(cxp - rp) - 1; x <= cxp + rp + 1; x++) {
        const d = Math.hypot(x + 0.5 - cxp, y + 0.5 - cyp) / rp; if (d >= 1) continue;
        const i = ((y % N + N) % N) * N + ((x % N + N) % N); a[i] = Math.max(a[i], Math.sqrt(1 - d * d));
      }
    }
    return a;
  }
  // colour helpers: colours are [R,G,B] fields
  const C = (r, g, b) => [F(r), F(g), F(b)];
  function gmap(a, stops) {
    const R = F(), G = F(), B = F();
    for (let i = 0; i < a.length; i++) {
      const v = a[i]; let k = 0; while (k < stops.length - 2 && v > stops[k + 1][0]) k++;
      const s0 = stops[k], s1 = stops[k + 1], t = clamp((v - s0[0]) / (s1[0] - s0[0] || 1), 0, 1);
      R[i] = s0[1] + (s1[1] - s0[1]) * t; G[i] = s0[2] + (s1[2] - s0[2]) * t; B[i] = s0[3] + (s1[3] - s0[3]) * t;
    }
    return [R, G, B];
  }
  function mix(A, B, m) { // m: field or number
    const o = [F(), F(), F()];
    for (let c = 0; c < 3; c++) for (let i = 0; i < N * N; i++) { const t = typeof m === 'number' ? m : m[i]; o[c][i] = A[c][i] + (B[c][i] - A[c][i]) * t; }
    return o;
  }
  function mul(A, m) { for (let c = 0; c < 3; c++) for (let i = 0; i < N * N; i++) A[c][i] *= typeof m === 'number' ? m : m[i]; return A; }
  // pack: colour + spec -> albedo RGBA8, height -> normal RGBA8 with emissive in alpha
  function pack(col, spec, h, strength, emis) {
    const alb = new Uint8Array(N * N * 4), nrm = new Uint8Array(N * N * 4);
    for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
      const i = y * N + x, o = i * 4;
      alb[o] = clamp(col[0][i], 0, 1) * 255; alb[o + 1] = clamp(col[1][i], 0, 1) * 255; alb[o + 2] = clamp(col[2][i], 0, 1) * 255;
      alb[o + 3] = clamp(typeof spec === 'number' ? spec : spec[i], 0, 1) * 255;
      const dx = (h[y * N + (x + 1) % N] - h[y * N + (x + N - 1) % N]) * strength;
      const dy = (h[((y + 1) % N) * N + x] - h[((y + N - 1) % N) * N + x]) * strength;
      const l = 1 / Math.sqrt(dx * dx + dy * dy + 1);
      nrm[o] = (-dx * l * 0.5 + 0.5) * 255; nrm[o + 1] = (-dy * l * 0.5 + 0.5) * 255; nrm[o + 2] = (l * 0.5 + 0.5) * 255;
      nrm[o + 3] = emis ? clamp(typeof emis === 'number' ? emis : emis[i], 0, 1) * 255 : 0;
    }
    return { alb, nrm, n: N };
  }
  // text / glyphs through a 2D canvas -> field
  function canvasField(draw) {
    const cv = document.createElement('canvas'); cv.width = cv.height = N;
    const g = cv.getContext('2d'); g.fillStyle = '#000'; g.fillRect(0, 0, N, N); g.fillStyle = '#fff'; g.strokeStyle = '#fff';
    draw(g, N);
    const d = g.getImageData(0, 0, N, N).data, o = F();
    for (let i = 0; i < N * N; i++) o[i] = d[i * 4] / 255;
    return o;
  }

  // ------------------------ material recipes (all original) ------------------------
  const R = {};
  R.panel = s => {
    const t = tiles(2, 4, 0.004, 0.012, 0, s), dent = fbm(8, 8, 4, s + 1), grime = fbm(3, 3, 5, s + 2);
    const sc = []; for (let i = 0; i < 2; i++) for (let j = 0; j < 4; j++) for (const [a, b] of [[0.04, 0.05], [0.96, 0.05], [0.04, 0.95], [0.96, 0.95]]) sc.push([(i + a) / 2, (j + b) / 4, 0.007]);
    const scr = discs(sc);
    const h = map(t.h, (v, i) => v * 0.6 + dent[i] * 0.05 + scr[i] * 0.18 - (t.lv[i] > 0.62 && t.lv[i] < 0.66 ? 0.12 : 0));
    let col = map(t.id, v => v), base = gmap(col, [[0, 0.74, 0.78, 0.83], [1, 0.84, 0.87, 0.9]]);
    const g = map(grime, (v, i) => 1 - sstep(0.45, 0.8, v) * 0.3 - t.lv[i] * t.lv[i] * 0.12);
    mul(base, g);
    const stripe = map(t.lv, v => (v > 0.7 && v < 0.74) ? 1 : 0);
    base = mix(base, C(0.95, 0.42, 0.12), stripe);
    base = mix(C(0.12, 0.13, 0.15), base, t.h.map(v => sstep(0, 0.3, v)));
    return pack(base, map(t.h, v => 0.12 + v * 0.38), h, 4, 0);
  };
  R.ice = s => {
    const w1 = cells(5, 5, s), w2 = cells(13, 13, s + 1), cl = fbm(3, 3, 6, s + 2), wx = fbm(4, 4, 3, s + 3), wy = fbm(4, 4, 3, s + 4);
    const cr1 = warp(map(w1.f1, (v, i) => 1 - sstep(0, 0.012, w1.f2[i] - v)), wx, wy, 0.06);
    const cr2 = map(w2.f1, (v, i) => 1 - sstep(0, 0.006, w2.f2[i] - v));
    const h = map(cl, (v, i) => v * 0.5 - cr1[i] * 0.35 - cr2[i] * 0.1);
    let col = gmap(cl, [[0, 0.16, 0.34, 0.52], [0.45, 0.42, 0.64, 0.82], [0.75, 0.7, 0.86, 0.96], [1, 0.9, 0.97, 1]]);
    col = mix(col, C(0.92, 0.97, 1), map(cr1, (v, i) => v * 0.55 + cr2[i] * 0.25));
    const bub = discs(Array.from({ length: 40 }, (_, k) => [hash3(k, 1, s), hash3(k, 2, s), 0.002 + hash3(k, 3, s) * 0.004]));
    col = mix(col, C(1, 1, 1), map(bub, v => v * 0.6));
    return pack(col, 0.8, h, 3, map(cl, v => 0.25 + (1 - v) * 0.5));
  };
  R.steel = s => {
    const br = fbm(1, 64, 3, s), ribs = map(F(), (v, i) => { const y = Math.floor(i / N) / N; return sstep(0.2, 0.8, 0.5 + 0.5 * Math.sin(y * TAU * 6)); });
    const seam = map(F(), (v, i) => { const x = (i % N) / N; return Math.abs(x - 0.5) < 0.004 || x < 0.004 ? 1 : 0; });
    const riv = []; for (let k = 0; k < 8; k++) { riv.push([(k + 0.5) / 8, 0.04, 0.008], [(k + 0.5) / 8, 0.96, 0.008]); }
    const rv = discs(riv);
    const h = map(ribs, (v, i) => v * 0.35 + br[i] * 0.08 + rv[i] * 0.4 - seam[i] * 0.4);
    let col = gmap(br, [[0, 0.24, 0.27, 0.32], [1, 0.38, 0.42, 0.48]]);
    mul(col, map(seam, v => 1 - v * 0.6));
    return pack(col, map(br, v => 0.45 + v * 0.3), h, 5, 0);
  };
  R.tile = s => {
    const c = cells(7, 8, s, true), wear = fbm(4, 4, 5, s + 1), sp = fbm(32, 32, 2, s + 2);
    const e = map(c.f1, (v, i) => c.f2[i] - v);
    const top = map(e, v => sstep(0.004, 0.022, v));
    const h = map(top, (v, i) => v * 0.7 + sp[i] * 0.04 - wear[i] * 0.05);
    let col = gmap(c.id, [[0, 0.62, 0.66, 0.7], [0.8, 0.74, 0.77, 0.8], [0.86, 0.33, 0.52, 0.58], [1, 0.36, 0.56, 0.62]]);
    mul(col, map(wear, v => 0.92 + v * 0.12));
    col = mix(C(0.1, 0.11, 0.13), col, top);
    return pack(col, map(top, v => 0.06 + v * 0.42), h, 3, 0);
  };
  R.grate = s => {
    const t = tiles(4, 16, 0.0, 0.0, 0.5, s), dirt = fbm(4, 4, 4, s + 1);
    const hole = map(F(), (v, i) => { const x = (i % N) / N * 4, y = Math.floor(i / N) / N * 16, fx = x - Math.floor(x), fy = y - Math.floor(y); return (fx > 0.08 && fx < 0.92 && fy > 0.22 && fy < 0.78) ? 1 : 0; });
    const hs = blur(hole, 1);
    const h = map(hs, (v, i) => 1 - v + dirt[i] * 0.05);
    let col = gmap(dirt, [[0, 0.26, 0.27, 0.3], [1, 0.4, 0.42, 0.45]]);
    col = mix(col, C(0.02, 0.02, 0.025), hs);
    return pack(col, map(hs, v => 0.55 * (1 - v)), h, 6, hs);
  };
  R.concrete = s => {
    const b = fbm(5, 5, 6, s), pits = cells(28, 28, s + 1), streak = fbm(24, 2, 3, s + 2), st = fbm(3, 3, 4, s + 3);
    const pit = map(pits.f1, v => 1 - sstep(0.004, 0.012, v));
    const tie = discs([[0.25, 0.25, 0.012], [0.75, 0.25, 0.012], [0.25, 0.75, 0.012], [0.75, 0.75, 0.012]]);
    const seam = map(F(), (v, i) => { const y = Math.floor(i / N) / N; return (y < 0.006 || Math.abs(y - 0.5) < 0.004) ? 1 : 0; });
    const h = map(b, (v, i) => v * 0.3 - pit[i] * 0.2 - tie[i] * 0.3 - seam[i] * 0.25);
    let col = gmap(b, [[0, 0.42, 0.41, 0.4], [1, 0.62, 0.61, 0.58]]);
    mul(col, map(streak, (v, i) => 1 - sstep(0.55, 0.85, v) * 0.25 * st[i] - pit[i] * 0.3 - tie[i] * 0.5 - seam[i] * 0.3));
    return pack(col, 0.12, h, 3, 0);
  };
  R.light = s => {
    const t = tiles(1, 1, 0.06, 0.05, 0, s), g = tiles(6, 2, 0.005, 0.01, 0, s);
    const inner = map(t.h, v => sstep(0.2, 0.9, v));
    const h = map(t.h, (v, i) => v * 0.5 + g.h[i] * inner[i] * 0.1);
    const col = mix(C(0.28, 0.3, 0.33), C(1, 0.97, 0.92), inner);
    return pack(col, 0.3, h, 4, map(inner, (v, i) => v * (0.75 + 0.25 * g.h[i])));
  };
  R.ceiling = s => {
    const t = tiles(4, 4, 0.006, 0.012, 0, s), d = [];
    for (let j = 0; j < 32; j++) for (let i = 0; i < 32; i++) if ((i % 8) && (j % 8)) d.push([(i + 0.5) / 32, (j + 0.5) / 32, 0.006]);
    const dots = discs(d), sp = fbm(16, 16, 3, s + 1);
    const h = map(t.h, (v, i) => v * 0.5 - dots[i] * 0.15 + sp[i] * 0.03);
    let col = gmap(t.id, [[0, 0.6, 0.62, 0.65], [1, 0.7, 0.72, 0.75]]);
    mul(col, map(dots, v => 1 - v * 0.5));
    col = mix(C(0.15, 0.16, 0.18), col, map(t.h, v => sstep(0, 0.3, v)));
    return pack(col, 0.15, h, 3, 0);
  };
  R.door = s => {
    const t = tiles(1, 1, 0.01, 0.03, 0, s), br = fbm(2, 48, 3, s + 1);
    const f = map(F(), (v, i) => {
      const x = (i % N) / N, y = Math.floor(i / N) / N;
      const split = Math.abs(x - 0.5) < 0.006 ? 1 : 0, rib = (Math.abs(y - 0.22) < 0.02 || Math.abs(y - 0.78) < 0.02) ? 1 : 0;
      return split * 2 + rib;
    });
    const band = map(F(), (v, i) => { const x = (i % N) / N, y = Math.floor(i / N) / N; if (y < 0.44 || y > 0.56) return 0; return ((x * 10 + Math.abs(y - 0.5) * 12 + 100) % 1) < 0.5 ? 1 : 0; });
    const h = map(t.h, (v, i) => v * 0.4 + (f[i] === 1 ? 0.2 : 0) - (f[i] >= 2 ? 0.4 : 0) + br[i] * 0.05 - band[i] * 0.05);
    let col = gmap(br, [[0, 0.4, 0.42, 0.46], [1, 0.55, 0.57, 0.6]]);
    col = mix(col, C(0.9, 0.9, 0.9), band);
    const lamp = discs([[0.5, 0.1, 0.02], [0.5, 0.9, 0.02]]);
    return pack(col, 0.5, h, 4, map(band, (v, i) => Math.max(v * 0.9, lamp[i])));
  };
  R.crystal = s => {
    const c = cells(6, 6, s), c2 = cells(15, 15, s + 1);
    const h = map(c.f1, (v, i) => 1 - v * 5 - c2.f1[i] * 1.2);
    const vein = map(c.f1, (v, i) => 1 - sstep(0, 0.02, c.f2[i] - v));
    let col = gmap(c.id, [[0, 0.32, 0.06, 0.28], [1, 0.62, 0.16, 0.5]]);
    col = mix(col, C(1, 0.62, 0.86), map(c.f1, v => sstep(0.1, 0.02, v) * 0.6));
    return pack(col, 0.9, h, 2, map(vein, (v, i) => Math.max(v, sstep(0.05, 0.0, c.f1[i]) * 0.5)));
  };
  R.rack = s => {
    const col = C(0.04, 0.045, 0.05), h = F(), em = F(), sp = F(0.2);
    const caps = [[0.95, 0.5, 0.15], [0.25, 0.72, 0.82], [0.88, 0.88, 0.84], [0.7, 0.22, 0.3]];
    for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
      const i = y * N + x, u = x / N, v = y / N, sv = v * 4, sj = Math.floor(sv), fv = sv - sj;
      if (fv > 0.9) { col[0][i] = 0.34; col[1][i] = 0.37; col[2][i] = 0.41; h[i] = 0.8; sp[i] = 0.6; if (fv > 0.93 && fv < 0.97 && ((u * 16) % 1) < 0.05) { em[i] = 1; } continue; }
      const su = u * 8, si = Math.floor(su), fu = su - si, rnd = hash3(si, sj, s);
      if (rnd < 0.12 || fu < 0.1 || fu > 0.9 || fv < 0.12) continue;
      const dx = (fu - 0.5) / 0.4; h[i] = Math.sqrt(Math.max(0, 1 - dx * dx)) * 0.6; sp[i] = 0.5;
      const cap = caps[Math.floor(hash3(si, sj, s + 7) * 4)];
      const isCap = fv < 0.3, shade = 0.75 + h[i] * 0.3;
      const c = isCap ? cap : [0.7, 0.76, 0.82];
      col[0][i] = c[0] * shade; col[1][i] = c[1] * shade; col[2][i] = c[2] * shade;
      if (!isCap && Math.abs(fv - 0.6) < 0.05 && Math.abs(fu - 0.5) < 0.25) { col[0][i] *= 0.4; col[1][i] *= 0.4; col[2][i] *= 0.4; }
    }
    return pack(col, sp, h, 4, em);
  };
  R.screen = s => {
    const r = mulberry(s);
    const e = canvasField((g, n) => {
      g.globalAlpha = 0.35; g.strokeRect(6, 6, n - 12, n - 12); g.globalAlpha = 1;
      for (let k = 0; k < 9; k++) { let x = 14; const y = 18 + k * 12; while (x < n * 0.55) { const w = 4 + r() * 18; g.globalAlpha = 0.5 + r() * 0.5; g.fillRect(x, y, w, 5); x += w + 4; } }
      g.globalAlpha = 1; for (let k = 0; k < 8; k++) { const hh = 10 + r() * 70; g.fillRect(n * 0.62 + k * 11, n * 0.5 - hh, 7, hh); }
      g.lineWidth = 2; g.beginPath(); for (let x = 0; x < n - 28; x++) { const y = n * 0.78 + Math.sin(x * 0.09) * 14 * Math.sin(x * 0.013 + 1); x ? g.lineTo(14 + x, y) : g.moveTo(14, y); } g.stroke();
    });
    const scan = map(F(), (v, i) => 0.85 + 0.15 * ((Math.floor(i / N) & 1)));
    const em = map(e, (v, i) => v * scan[i]);
    return pack(C(0.03, 0.05, 0.06), 0.9, F(), 1, em);
  };
  R.skin = s => {
    const c = cells(5, 5, s), c2 = cells(7, 8, s + 1, true), n = fbm(6, 6, 3, s + 2);
    const seam = map(c.f1, (v, i) => 1 - sstep(0, 0.012, c.f2[i] - v));
    const hx = map(c2.f1, (v, i) => sstep(0.0, 0.02, c2.f2[i] - v));
    const h = map(seam, (v, i) => -v * 0.5 + hx[i] * 0.08 + n[i] * 0.05);
    let col = gmap(n, [[0, 0.78, 0.83, 0.9], [1, 0.92, 0.95, 0.98]]);
    col = mix(col, C(0.2, 0.18, 0.26), map(seam, v => v * 0.8));
    return pack(col, 0.7, h, 4, seam);
  };
  R.gun = s => {
    const br = fbm(2, 64, 3, s), kn = tiles(24, 24, 0.002, 0.004, 0.5, s + 1), wear = fbm(6, 6, 4, s + 2);
    const h = map(br, (v, i) => v * 0.1 + kn.h[i] * 0.15);
    let col = gmap(br, [[0, 0.13, 0.14, 0.16], [1, 0.22, 0.23, 0.26]]);
    col = mix(col, C(0.55, 0.56, 0.58), map(wear, v => sstep(0.68, 0.85, v) * 0.6));
    const stripe = map(F(), (v, i) => { const y = Math.floor(i / N) / N; return Math.abs(y - 0.5) < 0.035 ? 1 : 0; });
    return pack(col, 0.7, h, 3, stripe);
  };
  R.glow = s => { // energy surface for cores, bolts, boss heart
    const a = fbm(4, 4, 5, s), b = fbm(8, 8, 3, s + 1);
    const e = map(a, (v, i) => 0.55 + 0.45 * Math.sin((v * 6 + b[i] * 3) * PI));
    return pack(gmap(a, [[0, 1, 0.8, 0.95], [1, 1, 1, 1]]), 0.9, map(e, v => v * 0.2), 2, e);
  };
  function sign(text) {
    return () => {
      const e = canvasField((g, n) => {
        const parts = text.split('|'), fs = parts.length > 1 ? 0.15 : 0.22;
        g.font = `700 ${Math.round(n * fs)}px system-ui, Arial, sans-serif`; g.textAlign = 'center'; g.textBaseline = 'middle';
        parts.forEach((p, k) => g.fillText(p, n / 2, n * (0.25 + (k - (parts.length - 1) / 2) * 0.17), n * 0.88));
        g.lineWidth = n * 0.018; g.strokeRect(n * 0.03, n * 0.02, n * 0.94, n * 0.46);
      });
      return pack(C(0.05, 0.06, 0.07), 0.6, map(e, v => v * 0.15), 3, e);
    };
  }
  return { R, sign, setN: n => { N = n; }, get N() { return N; } };
})();
