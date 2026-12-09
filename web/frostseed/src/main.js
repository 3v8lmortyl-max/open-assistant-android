// ---------- boot, loading, main loop, menus, settings ----------
(() => {
  const $ = id => document.getElementById(id);
  const cv = $('cv'), body = document.body;
  const KEY = 'frostseed.v1';
  const DEF = { sens: 1, invert: false, bright: 1.6, music: 0.5, sfx: 0.9, quality: 'auto', fps: false, best: 0 };
  let cfg = { ...DEF };
  try { const s = JSON.parse(localStorage.getItem(KEY) || 'null'); if (s && typeof s === 'object') cfg = { ...DEF, ...s }; } catch (e) { }
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(cfg)); } catch (e) { } };
  const coarse = matchMedia('(pointer: coarse)').matches;
  let mode = 'boot', back = 'title', lastT = 0, clock = 0, dirty = true, fpsN = 0, fpsT = 0, fps = 0;
  const DR = { scale: 1, ceil: 9, ema: 16.7, t: 0, good: 0 };

  // ------------------------------------------------ screens
  const SCREENS = ['load', 'title', 'help', 'pause', 'settings', 'dead', 'won', 'err'];
  function show(name) { for (const s of SCREENS) $(s).classList.toggle('on', s === name); body.classList.toggle('play', mode === 'play' || mode === 'dead' || mode === 'pause' || mode === 'won'); body.classList.toggle('modal', mode === 'dead' || mode === 'pause' || mode === 'won'); }
  function fail(text) { mode = 'err'; $('errt').textContent = String(text).slice(0, 600); show('err'); }
  addEventListener('error', e => { if (mode !== 'err') fail((e.message || 'Error') + (e.filename ? '\n' + (e.lineno || '') : '')); });
  addEventListener('unhandledrejection', e => { if (mode !== 'err') fail(e.reason && (e.reason.stack || e.reason.message) || String(e.reason)); });
  $('reload').onclick = () => location.reload();

  // ------------------------------------------------ resolution
  function maxScale() {
    const dpr = devicePixelRatio || 1;
    const q = cfg.quality === 'low' ? 0.6 : cfg.quality === 'medium' ? 1 : cfg.quality === 'high' ? Math.min(dpr, 2) : Math.min(dpr, coarse ? 1.5 : 2);
    const px = innerWidth * innerHeight, pxCap = Math.sqrt((cfg.quality === 'high' ? 4.2e6 : 2.4e6) / Math.max(1, px));
    return Math.max(0.45, Math.min(q, pxCap));
  }
  function resize() {
    const m = maxScale(); DR.scale = Math.min(DR.scale, m, DR.ceil);
    GFX.resize(innerWidth, innerHeight, DR.scale); dirty = true;
  }
  function perf(dt) {
    DR.ema = DR.ema * 0.9 + dt * 1000 * 0.1; DR.t += dt;
    fpsN++; fpsT += dt; if (fpsT >= 0.5) { fps = Math.round(fpsN / fpsT); fpsN = 0; fpsT = 0; }
    if ((mode !== 'play' && mode !== 'title') || DR.t < 0.8) return;
    DR.t = 0;
    if (DR.ema > 21.5 && DR.scale > 0.46) { DR.ceil = Math.min(DR.ceil, DR.scale - 0.04); DR.scale = Math.max(0.45, DR.scale - 0.12); DR.good = 0; resize(); }
    else if (DR.ema < 17.8) { if (++DR.good >= 4 && DR.scale + 0.1 <= Math.min(maxScale(), DR.ceil)) { DR.scale += 0.1; DR.good = 0; resize(); } }
    else DR.good = 0;
  }
  addEventListener('resize', () => { if (mode !== 'boot') resize(); });

  // ------------------------------------------------ loading
  function setLoad(p, stage, det = '') { $('lfill').style.width = (p * 100).toFixed(1) + '%'; $('lstage').textContent = stage; $('ldet').textContent = det; }
  const TEXN = ['panel', 'ice', 'steel', 'tile', 'grate', 'concrete', 'light', 'ceiling', 'door', 'crystal', 'rack', 'screen', 'skin', 'gun', 'glow'];
  function materials() {
    const MI = GFX.matInst;
    for (const n of TEXN) MI(n, n);
    MI('ice', 'ice', [0.05, 0.11, 0.16]); MI('grateHot', 'grate', [1.1, 0.45, 0.1]); MI('crystal', 'crystal', [1.3, 0.3, 0.9]); MI('rack', 'rack', [0.25, 1.1, 0.55]); MI('screen', 'screen', [0.35, 1.25, 1.5]);
    MI('light', 'light', [2.4, 2.0, 1.6]); MI('lightCool', 'light', [1.4, 1.9, 2.4]); MI('lightHot', 'light', [2.4, 1.3, 0.5]); MI('lightMag', 'light', [2.2, 0.7, 1.8]);
    MI('lightCyan', 'light', [0.5, 2.0, 2.4]); MI('lightRed', 'light', [2.6, 0.4, 0.3]); MI('lightGold', 'light', [2.4, 1.7, 0.5]); MI('glowCyan', 'glow', [0.6, 2.2, 2.6]);
    MI('door', 'door', [0.3, 1.2, 1.5]); MI('glow', 'glow', [1, 1, 1]);
    for (const s of CT.signs) MI('sign:' + s, 'sign:' + s, [1.6, 1.9, 2.0]);
  }
  async function boot() {
    const kb = Math.round(document.documentElement.outerHTML.length / 1024);
    $('lsize').innerHTML = `This page is <b>${kb} KB</b> of code. Every texture, room, light, creature, sound and note of music is being generated right now.`;
    setLoad(0.02, 'Starting the renderer'); await nextFrame();
    try { GFX.init(cv, !coarse || (devicePixelRatio || 1) < 2.5); } catch (e) { fail(e.message + '\nThis game needs WebGL.'); return; }
    cv.addEventListener('webglcontextlost', e => { e.preventDefault(); fail('The graphics context was lost (the device reclaimed GPU memory). Reload to continue.'); });
    DR.scale = Math.min(1, maxScale()); resize();
    const total = TEXN.length + CT.signs.length; let k = 0; const t0 = performance.now();
    for (const n of TEXN) { setLoad(0.04 + 0.44 * k / total, 'Synthesizing textures', n); await nextFrame(); GFX.texture(n, TG.R[n](n.length * 977)); k++; }
    setLoad(0.04 + 0.44 * k / total, 'Painting signs'); await nextFrame();
    for (const s of CT.signs) { GFX.texture('sign:' + s, TG.sign(s)()); k++; }
    materials();
    const t1 = performance.now();
    setLoad(0.5, 'Assembling geometry'); await nextFrame();
    LG.setLights(CT.lights); const wins = LG.build(CT.props);
    let vc = 0; for (const m of LG.buckets.values()) vc += m.vc;
    const det = `${vc.toLocaleString()} vertices, ${CT.lights.length} lights`;
    setLoad(0.55, 'Baking light', det); await nextFrame();
    const chunks = await LG.bake(p => setLoad(0.55 + 0.33 * p, 'Baking light', det));
    for (const c of chunks) GFX.addWorldChunk(c); GFX.setGlass(wins);
    setLoad(0.9, 'Placing light probes'); await nextFrame();
    const probes = LG.probes();
    setLoad(0.93, 'Growing creatures'); await nextFrame();
    SC.init(probes);
    setLoad(0.97, 'Synthesizing sound and music'); await nextFrame();
    AU.generate();
    const t2 = performance.now();
    HUD.init();
    IN.init(cv, { root: body, stick: $('stick'), knob: $('knob') });
    applySettings(); fillSettings();
    G.newGame();
    setLoad(1, 'Ready');
    $('tinfo').innerHTML = `Generated in <b>${((t2 - t0) / 1000).toFixed(1)} s</b>: ${TEXN.length + CT.signs.length} textures, ${det}, ${AU.count} sounds.` + (cfg.best ? ` Best time <b>${fmt(cfg.best)}</b>.` : '');
    void t1;
    toTitle();
    requestAnimationFrame(frame);
  }

  // ------------------------------------------------ modes
  function toTitle() {
    mode = 'title'; IN.S.active = false; IN.reset(); IN.release();
    G.newGame(); FX.clear(); show('title'); AU.setMusic('title'); dirty = true;
  }
  function goFull() {
    if (!coarse) return;
    const el = document.documentElement;
    try { const f = el.requestFullscreen || el.webkitRequestFullscreen; if (f && !document.fullscreenElement) { const r = f.call(el, { navigationUI: 'hide' }); if (r && r.catch) r.catch(() => { }); } } catch (e) { }
    try { if (screen.orientation && screen.orientation.lock) screen.orientation.lock('landscape').catch(() => { }); } catch (e) { }
  }
  function startGame() {
    AU.unlock(); goFull();
    G.newGame(); HUD.reset(); FX.clear(); IN.reset();
    mode = 'play'; show(null); IN.S.active = true; IN.lockReq(); AU.setMusic('explore'); dirty = true;
  }
  function pause() {
    if (mode !== 'play') return;
    mode = 'pause'; IN.S.active = false; IN.reset(); IN.release(); show('pause'); dirty = true;
  }
  function resume() { AU.unlock(); mode = 'play'; show(null); IN.reset(); IN.S.active = true; IN.lockReq(); dirty = true; }
  function retry() { AU.unlock(); G.respawn(); HUD.reset(); mode = 'play'; show(null); IN.S.active = true; IN.lockReq(); dirty = true; }
  const TIPS = ['Strafe while you shoot: Lanterns lead their shots less than you think.', 'The scatter gun shreds Splinters up close.', 'Flares hurt you too. Keep some distance.', 'Shoot the Frost Bloom\'s homing orbs out of the air.', 'The Bloom closes up when it summons. Use that time on its children.', 'Wardens telegraph their bursts with a glowing cannon. Find cover.'];
  function toDead() { HUD.update(0, 0, cfg.fps); mode = 'dead'; IN.S.active = false; IN.release(); $('dtip').textContent = TIPS[(G.st.stats.deaths - 1) % TIPS.length]; show('dead'); }
  const fmt = s => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
  function toWon() {
    mode = 'won'; IN.S.active = false; IN.release();
    const S = G.st.stats;
    $('w-time').textContent = fmt(S.time); $('w-kills').textContent = `${S.kills}/${S.total}`; $('w-sec').textContent = `${S.secrets}/${S.totalSecrets}`;
    $('w-acc').textContent = S.shots ? Math.round(S.hits / S.shots * 100) + '%' : '—';
    const best = !cfg.best || S.time < cfg.best; if (best) { cfg.best = S.time; save(); }
    $('w-best').textContent = best ? 'New best time.' : `Best time ${fmt(cfg.best)}.`;
    show('won');
  }

  // ------------------------------------------------ loop
  function step(h) { G.update(h); AI.update(h); FX.update(h); }
  function frame(now) {
    requestAnimationFrame(frame);
    const dt = Math.min(0.05, Math.max(0.001, (now - lastT) / 1000 || 0.016)); lastT = now; clock += dt;
    perf(dt);
    if (mode === 'play') {
      IN.poll(dt);
      if (IN.S.pauseQ) { IN.S.pauseQ = false; pause(); }
      else { const n = Math.min(4, Math.max(1, Math.ceil(dt * 60 - 0.01))); for (let k = 0; k < n; k++) step(dt / n); }
      if (mode === 'play' && !G.P.alive && G.P.deadT > 1.7) toDead();
      if (mode === 'play' && G.st.won && G.st.wonT > 2.6) toWon();
    } else if (mode === 'title') { AI.update(dt, true); FX.update(dt); }
    else if (mode === 'dead' || mode === 'won') { G.P.deadT += dt; AI.update(dt, true); FX.update(dt); }
    else if (mode === 'pause' || mode === 'err' || mode === 'boot') { if (!dirty) return; }
    draw(dt);
    dirty = false;
    if (mode === 'play') HUD.update(dt, fps, cfg.fps);
  }
  let shX = 0, shY = 0;
  function draw(dt) {
    let view;
    if (mode === 'title' || mode === 'boot') view = SC.tour(clock);
    else {
      const P = G.P, e = G.eye(), a = G.st.shakeA * G.st.shakeA;
      shX = (Math.random() - 0.5) * a * 0.12; shY = (Math.random() - 0.5) * a * 0.1;
      view = { eye: [e[0], e[1] + shY * 0.5, e[2]], yaw: P.yaw + shX * 0.4, pitch: P.pitch + P.kick * 0.022 + shY * 0.4 + (P.alive ? 0 : 0.35 * sstep(0, 1, P.deadT)), player: true };
    }
    SC.render(clock, view, dt);
    AU.listen(view.eye[0], view.eye[1], view.eye[2], view.yaw);
  }

  // ------------------------------------------------ settings
  function applySettings() {
    IN.cfg.sens = cfg.sens; IN.cfg.invert = cfg.invert; SC.opt.exposure = cfg.bright;
    AU.setVol({ music: cfg.music, sfx: cfg.sfx });
    $('fps').hidden = !cfg.fps;
  }
  function fillSettings() {
    const pct = v => Math.round(v * 100) + '%';
    const bind = (id, key, fmtf, num = true) => {
      const el = $('s-' + id), out = $('o-' + id);
      if (el.type === 'checkbox') { el.checked = !!cfg[key]; el.onchange = () => { cfg[key] = el.checked; applySettings(); save(); }; return; }
      el.value = cfg[key]; if (out) out.textContent = fmtf(cfg[key]);
      el.oninput = () => { cfg[key] = num ? parseFloat(el.value) : el.value; if (out) out.textContent = fmtf(cfg[key]); applySettings(); save(); if (key === 'quality') { DR.ceil = 9; DR.scale = Math.min(1, maxScale()); resize(); } };
    };
    bind('sens', 'sens', v => v.toFixed(2)); bind('inv', 'invert'); bind('bright', 'bright', v => v.toFixed(2)); bind('music', 'music', pct); bind('sfx', 'sfx', pct);
    bind('q', 'quality', v => v, false); $('s-q').onchange = $('s-q').oninput; bind('fps', 'fps');
  }
  function open(name) { back = mode === 'pause' ? 'pause' : 'title'; show(name); }
  $('play').onclick = startGame;
  $('howto').onclick = () => open('help');
  $('tset').onclick = () => open('settings');
  $('pset').onclick = () => open('settings');
  document.querySelectorAll('[data-back]').forEach(b => b.onclick = () => show(back));
  $('resume').onclick = resume;
  $('pretry').onclick = () => { G.respawn(); resume(); };
  $('pquit').onclick = toTitle; $('dquit').onclick = toTitle; $('wquit').onclick = toTitle;
  $('retry').onclick = retry; $('again').onclick = startGame;
  addEventListener('keydown', e => {
    if (mode === 'pause' && (e.code === 'Escape' || e.code === 'KeyP') && !$('settings').classList.contains('on')) { e.preventDefault(); resume(); }
    else if (mode === 'title' && (e.code === 'Enter' || e.code === 'Space') && $('title').classList.contains('on')) { e.preventDefault(); startGame(); }
  });
  document.addEventListener('visibilitychange', () => { if (document.hidden) { if (mode === 'play') pause(); AU.suspend(); } else if (AU.ready && mode !== 'boot') AU.resume(); });
  document.addEventListener('gesturestart', e => e.preventDefault());
  body.addEventListener('pointerdown', () => { if (mode !== 'boot' && AU.ready) AU.resume(); });

  // debug / test hook
  window.__fs = { G, AI, LV, SC, GFX, IN, AU, FX, DR, cfg, get mode() { return mode; }, start: startGame, pause, resume, retry, toTitle, step };
  boot().catch(e => fail(e && (e.stack || e.message) || e));
})();
