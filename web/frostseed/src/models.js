// ---------- dynamic models (all original designs) ----------
const MD = (() => {
  const MAG = [1.6, 0.35, 1.1], CYN = [0.4, 1.4, 1.8], ORG = [1.8, 0.7, 0.2], RED_ = [1.8, 0.25, 0.2], GLD = [1.7, 1.2, 0.35];
  const T = (x, y, z, yaw, pitch, roll, s, sy, sz) => M4.trs(tmpM(), x, y, z, yaw, pitch, roll, s, sy, sz);

  // door half: passage along local x; spans z in [0,1] (shifted by caller), y in [0,3]
  function doorHalf(u0) {
    const m = new Mesh();
    PR.face(m, [0.1, 1.5, 0.5], [0, 0, -0.5], [0, 1.5, 0], 2, 2 * u0 + 0.5, 1.5, 3);
    PR.face(m, [-0.1, 1.5, 0.5], [0, 0, 0.5], [0, 1.5, 0], 2, 2 * (0.5 - u0) + 0.5, 1.5, 3);
    PR.face(m, [0, 3, 0.5], [0.1, 0, 0], [0, 0, -0.5], 8); PR.face(m, [0, 1.5, 1], [0.1, 0, 0], [0, 1.5, 0], 8); PR.face(m, [0, 1.5, 0], [-0.1, 0, 0], [0, 1.5, 0], 8);
    return m;
  }
  const door = { a: doorHalf(0), b: doorHalf(0.5) };

  // ---- enemies ----
  const splinter = (() => {
    const body = PR.crystal(0.24, 0.55, 0.55, 5, 0.8);
    const blades = new Mesh();
    for (let k = 0; k < 3; k++) blades.add(PR.crystal(0.07, 0.42, 0.12, 3, 0.6), T(Math.cos(k / 3 * TAU) * 0.48, 0, Math.sin(k / 3 * TAU) * 0.48, -k / 3 * TAU, PI / 2, 0));
    const eye = PR.sphere(0.07, 6, 8, 1);
    return { body, blades, eye };
  })();
  const lantern = (() => {
    const core = PR.sphere(0.3, 12, 16, 0.6);
    const ring = PR.torus(0.56, 0.045, 28, 6, 0.5);
    const spikes = new Mesh();
    for (const [p, r] of [[0, 0], [PI, 0], [PI / 2, 0], [PI / 2, PI / 2], [PI / 2, PI], [PI / 2, -PI / 2]]) spikes.add(PR.crystal(0.08, 0.32, 0.05, 4, 0.5), T(0, 0, 0, r, p, 0)).add(new Mesh());
    // move spikes outward: rebuild with offsets
    const sp = new Mesh();
    for (const [dx, dy, dz] of [[0, 1, 0], [0, -1, 0], [1, 0, 0], [-1, 0, 0], [0, 0, 1], [0, 0, -1]]) {
      const yaw = Math.atan2(dx, dz), pitch = dy ? (dy > 0 ? 0 : PI) : PI / 2;
      sp.add(PR.crystal(0.08, 0.34, 0.06, 4, 0.5), T(dx * 0.62, dy * 0.62, dz * 0.62, dy ? 0 : yaw, dy ? pitch : pitch, 0));
    }
    return { core, ring, spikes: sp };
  })();
  const warden = (() => {
    const torso = PR.cyl(0.48, 0.62, 1.0, 6, 0.8);
    const chest = PR.crystal(0.3, 0.5, 0.05, 6, 0.5);
    const pelvis = PR.box(0.7, 0.28, 0.45, 0.8);
    const head = PR.crystal(0.24, 0.42, 0.16, 6, 0.5);
    const visor = PR.box(0.3, 0.06, 0.06, 1);
    const thigh = PR.box(0.26, 0.82, 0.26, 0.8, new Mesh(), 0, -0.41, 0);
    const shin = PR.box(0.2, 0.86, 0.2, 0.8, new Mesh(), 0, -0.43, 0);
    const foot = PR.box(0.34, 0.12, 0.52, 0.8, new Mesh(), 0, -0.06, -0.08);
    const cannon = PR.cyl(0.13, 0.11, 0.8, 10, 0.6); const muzzle = PR.torus(0.12, 0.035, 12, 6, 0.4);
    const blade = PR.crystal(0.1, 0.9, 0.15, 4, 0.6);
    const shoulder = PR.sphere(0.2, 6, 8, 0.6);
    return { torso, chest, pelvis, head, visor, thigh, shin, foot, cannon, muzzle, blade, shoulder };
  })();
  const boss = (() => {
    const core = PR.sphere(1.45, 18, 28, 1.2);
    const petal = new Mesh(); petal.add(PR.crystal(0.62, 3.2, 0.35, 5, 1.5), T(0, 0, 0, 0, 0, 0, 1, 1, 0.45));
    const ring = PR.torus(3.1, 0.12, 48, 8, 1);
    const shards = new Mesh();
    for (let k = 0; k < 8; k++) { const a = k / 8 * TAU; shards.add(PR.crystal(0.14, 0.6, 0.6, 4, 0.6), T(Math.cos(a) * 3.1, 0, Math.sin(a) * 3.1, -a, PI / 2)); }
    return { core, petal, ring, shards };
  })();

  // ---- weapons: local space, barrel toward -z ----
  const W = [];
  { // 0 ember pistol
    const g = new Mesh(); PR.box(0.085, 0.11, 0.3, 0.3, g, 0, 0, 0); PR.box(0.07, 0.17, 0.09, 0.3, g, 0, -0.12, 0.08);
    g.add(PR.cyl(0.024, 0.024, 0.16, 10, 0.2), T(0, 0.02, -0.22, 0, PI / 2));
    const e = new Mesh(); for (const z of [-0.12, -0.05]) e.add(PR.torus(0.034, 0.011, 14, 6, 0.1), T(0, 0.02, z, 0, PI / 2));
    W.push({ name: 'Ember pistol', body: g, emis: e, em: ORG, muzzle: [0, 0.02, -0.31] });
  }
  { // 1 scatter gun
    const g = new Mesh(); PR.box(0.13, 0.12, 0.36, 0.3, g, 0, 0, 0); PR.box(0.09, 0.15, 0.2, 0.3, g, 0, -0.06, 0.24);
    for (const x of [-0.033, 0.033]) g.add(PR.cyl(0.03, 0.03, 0.42, 10, 0.2), T(x, 0.03, -0.32, 0, PI / 2));
    g.add(PR.cyl(0.042, 0.042, 0.16, 10, 0.2), T(0, -0.05, -0.25, 0, PI / 2));
    const e = new Mesh(); PR.box(0.135, 0.02, 0.2, 0.2, e, 0, 0.062, 0.0);
    W.push({ name: 'Scatter gun', body: g, emis: e, em: ORG, muzzle: [0, 0.03, -0.54] });
  }
  { // 2 coil rifle
    const g = new Mesh(); PR.box(0.09, 0.1, 0.5, 0.3, g, 0, 0, 0.02); PR.box(0.07, 0.16, 0.08, 0.3, g, 0, -0.11, 0.12);
    g.add(PR.cyl(0.02, 0.02, 0.36, 8, 0.2), T(0, 0.02, -0.38, 0, PI / 2));
    const e = new Mesh(); for (const z of [-0.3, -0.38, -0.46]) e.add(PR.torus(0.055, 0.014, 16, 6, 0.1), T(0, 0.02, z, 0, PI / 2));
    W.push({ name: 'Coil rifle', body: g, emis: e, em: CYN, muzzle: [0, 0.02, -0.58], spin: true });
  }
  { // 3 flare launcher
    const g = new Mesh(); g.add(PR.cyl(0.07, 0.07, 0.5, 14, 0.3), T(0, 0.02, -0.12, 0, PI / 2));
    g.add(PR.cyl(0.095, 0.095, 0.08, 6, 0.2), T(0, 0.02, -0.39, 0, PI / 2));
    g.add(PR.cyl(0.085, 0.085, 0.13, 12, 0.2), T(0, -0.04, 0.06, 0, 0, PI / 2)); PR.box(0.07, 0.16, 0.08, 0.3, g, 0, -0.12, 0.08);
    const e = new Mesh(); e.add(PR.torus(0.072, 0.012, 16, 6, 0.1), T(0, 0.02, -0.33, 0, PI / 2)); PR.box(0.02, 0.02, 0.3, 0.2, e, 0, 0.095, -0.1);
    W.push({ name: 'Flare launcher', body: g, emis: e, em: [1.9, 0.45, 0.25], muzzle: [0, 0.02, -0.45] });
  }

  // ---- pickups ----
  const P = {};
  { const m = new Mesh(); m.add(PR.cyl(0.16, 0.16, 0.36, 14, 0.4)); m.add(PR.sphere(0.16, 6, 14, 0.4), T(0, 0.18, 0)); m.add(PR.sphere(0.16, 6, 14, 0.4), T(0, -0.18, 0));
    const e = new Mesh(); PR.box(0.3, 0.07, 0.05, 1, e, 0, 0, 0.165); PR.box(0.07, 0.3, 0.05, 1, e, 0, 0, 0.165); PR.box(0.3, 0.07, 0.05, 1, e, 0, 0, -0.165); PR.box(0.07, 0.3, 0.05, 1, e, 0, 0, -0.165);
    P.health = { body: m, emis: e, em: [0.3, 1.6, 0.6], scale: 1 }; P.medkit = { body: m, emis: e, em: [0.3, 1.6, 0.6], scale: 1.5 }; }
  { const m = PR.cyl(0.36, 0.36, 0.08, 6, 0.5); const e = PR.cyl(0.24, 0.24, 0.1, 6, 0.4); P.shield = { body: m, emis: e, em: CYN, scale: 1, tilt: 1 }; }
  const ammo = em => { const m = PR.box(0.4, 0.22, 0.26, 0.5); const e = new Mesh(); PR.box(0.41, 0.05, 0.27, 0.5, e, 0, 0.04, 0); return { body: m, emis: e, em, scale: 1 }; };
  P.shells = ammo(ORG); P.bolts = ammo(CYN); P.cores = ammo([1.9, 0.45, 0.25]);
  const key = em => { const m = PR.box(0.36, 0.24, 0.03, 0.3); const e = new Mesh(); e.add(PR.torus(0.3, 0.02, 24, 6, 0.3), T(0, 0, 0, 0, PI / 2)); PR.box(0.2, 0.04, 0.035, 0.3, e, 0.02, 0.05, 0); return { body: m, emis: e, em, scale: 1.2 }; };
  P.keyRed = key(RED_); P.keyGold = key(GLD);
  P.scatter = { body: W[1].body, emis: W[1].emis, em: ORG, scale: 1.8, weapon: 1 };
  P.coil = { body: W[2].body, emis: W[2].emis, em: CYN, scale: 1.8, weapon: 2 };
  P.flare = { body: W[3].body, emis: W[3].emis, em: [1.9, 0.45, 0.25], scale: 1.8, weapon: 3 };

  return { door, splinter, lantern, warden, boss, W, P, EM: { MAG, CYN, ORG, RED_, GLD } };
})();
