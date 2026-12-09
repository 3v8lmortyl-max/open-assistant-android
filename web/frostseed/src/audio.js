// ---------- audio: procedural sound effects + generative score (Web Audio) ----------
const AU = (() => {
  const SR = 22050;
  const raw = {};                 // name -> Float32Array, synthesized at load
  let ctx = null, master, comp, sfxBus, musBus, verb, verbIn, bufs = {}, noiseBuf = null, ready = false;
  const vol = { master: 0.85, sfx: 0.9, music: 0.5 };
  const L = { x: 0, y: 0, z: 0, yaw: 0 };
  const voices = [], last = {};

  // ------------------------------------------------ offline synthesis helpers
  const rng = mulberry(9001);
  const noise = () => rng() * 2 - 1;
  const sat = x => Math.tanh(x);
  const env = (t, a, d) => (t < a ? t / a : Math.exp(-(t - a) * d));
  const lp = k => { let y = 0; return x => (y += k * (x - y)); };
  const hp = k => { let y = 0, px = 0; return x => { y = k * (y + x - px); px = x; return y; }; };
  function osc(type = 'sin') {
    let ph = 0;
    return f => {
      ph += f / SR; ph -= Math.floor(ph);
      return type === 'sin' ? Math.sin(ph * TAU) : type === 'tri' ? 1 - 4 * Math.abs(ph - 0.5) : type === 'sqr' ? (ph < 0.5 ? 1 : -1) : ph * 2 - 1;
    };
  }
  function def(name, dur, mk) {
    const fn = mk(), n = Math.ceil(dur * SR), o = new Float32Array(n); let pk = 1e-6;
    for (let i = 0; i < n; i++) { const v = fn(i / SR, i); o[i] = v; const a = Math.abs(v); if (a > pk) pk = a; }
    const g = 0.92 / pk, fade = Math.min(n, 220);
    for (let i = 0; i < n; i++) o[i] *= g * (i > n - fade ? (n - i) / fade : 1);
    raw[name] = o;
  }
  function generate() {
    def('pistol', 0.32, () => { const o = osc('saw'), o2 = osc('sin'), f = lp(0.3), f2 = lp(0.08);
      return t => { const e = env(t, 0.002, 18), fr = 140 + 900 * Math.exp(-t * 40); return sat(1.5 * (f(o(fr)) * e * 0.7 + o2(fr * 0.5) * e * 0.6 + f2(noise()) * Math.exp(-t * 35) * 0.9)); }; });
    def('scatter', 0.75, () => { const f = lp(0.25), f2 = lp(0.04), o = osc('sin');
      return t => { const e = env(t, 0.003, 7); return sat(2 * (f(noise()) * Math.exp(-t * 14) * 0.9 + f2(noise()) * e * 1.4 + o(55 + 90 * Math.exp(-t * 25)) * Math.exp(-t * 9) * 0.9)); }; });
    def('coil', 0.16, () => { const a = osc('sqr'), b = osc('sin'), h = hp(0.6);
      return t => { const fr = 2200 - 1400 * t / 0.16; return (a(fr) * b(fr * 1.51) * 0.6 + h(noise()) * 0.3) * env(t, 0.001, 30); }; });
    def('flare', 0.6, () => { const o = osc('sin'), f = lp(0.05), g = lp(0.2);
      return t => sat(o(70 + 160 * Math.exp(-t * 18)) * env(t, 0.004, 6) * 1.2 + g(f(noise()) * 4) * env(t, 0.05, 4) * 0.6); });
    def('boom', 1.6, () => { const f = lp(0.12), f2 = lp(0.02), o = osc('sin');
      return t => { const e = env(t, 0.004, 3.2); return sat(1.8 * (f(noise()) * Math.exp(-t * 9) + f2(noise()) * e * 3 + o(38 + 30 * Math.exp(-t * 6)) * e * 0.8)); }; });
    def('hit', 0.22, () => { const a = osc('sin'), b = osc('sin'), c = osc('sin'), h = hp(0.5);
      return t => (a(2350) * 0.5 + b(3610) * 0.35 + c(5280) * 0.2) * Math.exp(-t * 28) + h(noise()) * Math.exp(-t * 80) * 0.5; });
    def('shatter', 1.1, () => {
      const pings = []; for (let k = 0; k < 14; k++) pings.push({ t0: rng() * 0.35 * (k / 14), f: 1800 + rng() * 4200, a: 0.3 + rng() * 0.5, d: 12 + rng() * 20 });
      const f = hp(0.7), g = lp(0.1);
      return t => { let s = 0; for (const p of pings) { if (t < p.t0) continue; const tt = t - p.t0; s += Math.sin(TAU * p.f * tt) * p.a * Math.exp(-tt * p.d); }
        return s * 0.5 + f(noise()) * Math.exp(-t * 10) * 0.5 + g(noise()) * Math.exp(-t * 5) * 0.6; }; });
    def('hurt', 0.35, () => { const o = osc('saw'), f = lp(0.08), s = osc('sin');
      return t => { const e = env(t, 0.003, 10); return sat(f(o(90 + 30 * Math.sin(t * 60))) * e * 2 + s(60) * e); }; });
    def('pickup', 0.3, () => { const o = osc('tri'); return t => o(t < 0.08 ? 1046 : 1568) * env(t, 0.003, 9) * 0.7; });
    def('health', 0.5, () => { const o = osc('sin'), o2 = osc('sin'); return t => { const k = Math.min(1, t * 5); return (o(660 + 660 * k) * 0.5 + o2(1320 + 1320 * k) * 0.25) * env(t, 0.01, 6); }; });
    def('key', 0.9, () => { const n = [1175, 1480, 1760];
      return t => { let s = 0; n.forEach((f, k) => { const tt = t - k * 0.09; if (tt > 0) s += Math.sin(TAU * f * tt) * Math.exp(-tt * 5) * 0.35 + Math.sin(TAU * f * 2.01 * tt) * Math.exp(-tt * 9) * 0.12; }); return s; }; });
    def('weapon', 0.7, () => { const o = osc('saw'), f = lp(0.15), h = hp(0.5);
      return t => f(o(200 + 900 * Math.min(1, t * 2.5))) * env(t, 0.05, 4) * 0.5 + h(noise()) * Math.exp(-t * 40) * 0.8; });
    def('door', 0.9, () => { const o = osc('saw'), f = lp(0.04), h = hp(0.85), g = lp(0.3);
      return t => { const e = t < 0.7 ? Math.min(1, t * 12) : Math.max(0, 1 - (t - 0.7) * 5);
        return f(o(70 + 20 * Math.sin(t * 9))) * e * 0.8 + g(h(noise())) * e * 0.35 * Math.exp(-t * 2) + (t > 0.68 && t < 0.74 ? noise() * 0.4 * (1 - (t - 0.68) / 0.06) : 0); }; });
    def('locked', 0.34, () => { const a = osc('sqr'), b = osc('sqr'), f = lp(0.2); return t => f(a(118) * 0.5 + b(124) * 0.5) * Math.min(1, t * 200) * (t < 0.3 ? 1 : Math.max(0, 1 - (t - 0.3) * 30)) * 0.5; });
    def('step', 0.09, () => { const f = lp(0.15); return t => f(noise()) * env(t, 0.002, 45); });
    def('land', 0.18, () => { const f = lp(0.08), o = osc('sin'); return t => (f(noise()) * 1.2 + o(70) * 0.6) * env(t, 0.002, 22); });
    def('jump', 0.14, () => { const f = lp(0.2); return t => f(noise()) * env(t, 0.01, 25) * 0.5; });
    def('eshot', 0.45, () => { const o = osc('sin'), m = osc('sin'); return t => o(420 + 260 * Math.exp(-t * 8) + 60 * m(28)) * env(t, 0.005, 7) * 0.7; });
    def('wshot', 0.35, () => { const o = osc('sqr'), f = lp(0.18), s = osc('sin'); return t => sat(f(o(180 - 120 * t)) * env(t, 0.002, 12) * 1.2 + s(90) * env(t, 0.002, 14)); });
    def('slash', 0.3, () => { let y1 = 0, y2 = 0;
      return t => { const fc = 3000 - 2400 * t / 0.3, f = 2 * Math.sin(PI * fc / SR), x = noise(), h = x - y2 - 0.25 * y1; y1 += f * h; y2 += f * y1; return y1 * env(t, 0.03, 10) * 0.8; }; });
    def('roar', 2.2, () => { const c = osc('saw'), m = osc('sin'), f = lp(0.06), s = osc('sin');
      return t => { const e = env(t, 0.25, 1.6), fr = 55 + 15 * Math.sin(t * 3); return sat(f(c(fr + 40 * m(fr * 1.5))) * e * 2.5 + s(fr / 2) * e * 0.8); }; });
    def('burst', 0.7, () => { const a = osc('tri'), h = hp(0.7); return t => (a(900 + 1800 * Math.exp(-t * 6)) * 0.3 + h(noise()) * 0.5) * env(t, 0.005, 6); });
    def('click', 0.05, () => t => (t < 0.004 ? noise() : 0) * 0.8);
    def('secret', 1.4, () => { const fs = [880, 1109, 1319, 1661, 1760, 2217];
      return t => { let s = 0; fs.forEach((f, k) => { const tt = t - k * 0.07; if (tt > 0) s += Math.sin(TAU * f * tt) * Math.exp(-tt * 3.5) * 0.18; }); return s; }; });
    def('alert', 0.5, () => { const o = osc('sin'), o2 = osc('sin'); return t => (o(780 + 400 * Math.sin(t * 22)) * 0.4 + o2(1560) * 0.15) * env(t, 0.02, 7); });
    def('switch', 0.13, () => { const h = hp(0.4); return t => h(noise()) * (env(t, 0.001, 40) * 0.7 + (t > 0.05 ? env(t - 0.05, 0.001, 50) * 0.5 : 0)); });
    def('charge', 1.3, () => { const o = osc('saw'), f = lp(0.1); return t => f(o(80 + 500 * t * t)) * Math.min(1, t * 3) * (t > 1.2 ? Math.max(0, 1 - (t - 1.2) * 10) : 1) * 0.6; });
    def('spawn', 0.9, () => { const o = osc('sin'), h = hp(0.8); return t => (o(300 + 1200 * t) * 0.3 * Math.sin(t * 80) + h(noise()) * 0.25) * env(t, 0.3, 6); });
    def('ricochet', 0.25, () => { const o = osc('sin'); return t => o(3200 - 2000 * t * 4) * env(t, 0.002, 18) * 0.5; });
  }

  // ------------------------------------------------ context + routing (created on a user gesture)
  function unlock() {
    try {
      if (!ctx) {
        const AC = window.AudioContext || window.webkitAudioContext; if (!AC) return false;
        ctx = new AC();
        comp = ctx.createDynamicsCompressor(); comp.threshold.value = -12; comp.ratio.value = 6; comp.attack.value = 0.003; comp.release.value = 0.2;
        master = ctx.createGain(); master.connect(comp); comp.connect(ctx.destination);
        sfxBus = ctx.createGain(); sfxBus.connect(master);
        musBus = ctx.createGain(); musBus.connect(master);
        // generated impulse response: a frozen hall
        const len = Math.floor(ctx.sampleRate * 2.4), ir = ctx.createBuffer(2, len, ctx.sampleRate);
        for (let c = 0; c < 2; c++) { const d = ir.getChannelData(c); let y = 0; for (let i = 0; i < len; i++) { y += 0.35 * (noise() - y); d[i] = y * Math.pow(1 - i / len, 2.6) * (i < 300 ? i / 300 : 1); } }
        verb = ctx.createConvolver(); verb.buffer = ir; verbIn = ctx.createGain(); verbIn.gain.value = 0.6; verbIn.connect(verb); verb.connect(master);
        for (const k in raw) { const b = ctx.createBuffer(1, raw[k].length, SR); b.getChannelData(0).set(raw[k]); bufs[k] = b; }
        noiseBuf = ctx.createBuffer(1, ctx.sampleRate, ctx.sampleRate); { const d = noiseBuf.getChannelData(0); for (let i = 0; i < d.length; i++) d[i] = noise(); }
        buildMusic(); applyVol(); ready = true;
      }
      if (ctx.state !== 'running') ctx.resume().catch(() => {});
    } catch (e) { ready = false; }
    return ready;
  }
  function applyVol() {
    if (!ctx) return; const t = ctx.currentTime;
    master.gain.setTargetAtTime(vol.master, t, 0.05); sfxBus.gain.setTargetAtTime(vol.sfx, t, 0.05); musBus.gain.setTargetAtTime(vol.music, t, 0.05);
  }
  function setVol(o) { Object.assign(vol, o); applyVol(); }
  function listen(x, y, z, yaw) { L.x = x; L.y = y; L.z = z; L.yaw = yaw; }

  // play a sound; o: {x,y,z} for positional, vol, rate, verb
  function play(name, o = {}) {
    if (!ready || ctx.state !== 'running' || !bufs[name]) return;
    const now = ctx.currentTime;
    if (last[name] !== undefined && now - last[name] < (o.gap || 0.03)) return;
    let g = o.vol === undefined ? 1 : o.vol, pan = 0;
    if (o.x !== undefined) {
      const dx = o.x - L.x, dy = (o.y || 0) - L.y, dz = o.z - L.z, d = Math.hypot(dx, dy, dz);
      const att = Math.max(0, 1 - d / (o.range || 48)); g *= att * att / (1 + d * 0.06);
      if (g < 0.015) return;
      // listener right vector: (cos yaw, 0, -sin yaw)
      pan = d > 0.3 ? clamp((dx * Math.cos(L.yaw) - dz * Math.sin(L.yaw)) / d, -1, 1) * 0.75 : 0;
    }
    last[name] = now;
    while (voices.length > 26) { const v = voices.shift(); try { v.s.stop(); } catch (e) { } }
    const s = ctx.createBufferSource(); s.buffer = bufs[name];
    s.playbackRate.value = (o.rate || 1) * (o.vary === false ? 1 : 0.95 + Math.random() * 0.1);
    const gn = ctx.createGain(); gn.gain.value = g;
    let out = gn;
    if (ctx.createStereoPanner && pan) { const p = ctx.createStereoPanner(); p.pan.value = pan; gn.connect(p); out = p; }
    s.connect(gn); out.connect(sfxBus);
    const send = o.verb === undefined ? 0.25 : o.verb;
    if (send > 0) { const vs = ctx.createGain(); vs.gain.value = send; out.connect(vs); vs.connect(verbIn); }
    s.start(now);
    const v = { s, t: now }; voices.push(v);
    s.onended = () => { const i = voices.indexOf(v); if (i >= 0) voices.splice(i, 1); };
  }

  // ------------------------------------------------ generative score
  // D minor colour with a raised-7th turnaround; four chords, two bars each
  const CHORDS = [
    { b: 38, n: [50, 57, 60, 64, 65] }, { b: 34, n: [46, 53, 57, 62, 64] },
    { b: 31, n: [43, 50, 58, 62, 65] }, { b: 33, n: [45, 52, 55, 61, 64] },
  ];
  const mtof = m => 440 * Math.pow(2, (m - 69) / 12);
  let lay = null, mode = 'off', step = 0, nextT = 0, timer = 0, cycle = 0, arpSeed = 1;
  const BPM = 100, S16 = 60 / BPM / 4;
  const MIX = {
    off: { pad: 0, arp: 0, bass: 0, drum: 0, lead: 0 },
    title: { pad: 0.9, arp: 0.45, bass: 0.25, drum: 0, lead: 0 },
    explore: { pad: 0.8, arp: 0.5, bass: 0.35, drum: 0.12, lead: 0 },
    combat: { pad: 0.6, arp: 0.8, bass: 0.9, drum: 0.85, lead: 0.4 },
    boss: { pad: 0.55, arp: 0.9, bass: 1, drum: 1, lead: 0.85 },
    calm: { pad: 0.9, arp: 0.25, bass: 0.2, drum: 0, lead: 0 },
  };
  function buildMusic() {
    lay = {};
    for (const k of ['pad', 'arp', 'bass', 'drum', 'lead']) { const g = ctx.createGain(); g.gain.value = 0; g.connect(musBus); lay[k] = g; }
    // pad filter with slow sweep
    lay.padF = ctx.createBiquadFilter(); lay.padF.type = 'lowpass'; lay.padF.frequency.value = 900; lay.padF.Q.value = 2; lay.padF.connect(lay.pad);
    const lfo = ctx.createOscillator(), lg = ctx.createGain(); lfo.frequency.value = 0.05; lg.gain.value = 500; lfo.connect(lg); lg.connect(lay.padF.frequency); lfo.start();
    // arp: filtered, with a dotted-eighth echo
    lay.arpF = ctx.createBiquadFilter(); lay.arpF.type = 'lowpass'; lay.arpF.frequency.value = 2200; lay.arpF.connect(lay.arp);
    const dl = ctx.createDelay(1), fb = ctx.createGain(), wet = ctx.createGain(); dl.delayTime.value = S16 * 3; fb.gain.value = 0.38; wet.gain.value = 0.5;
    lay.arpF.connect(dl); dl.connect(fb); fb.connect(dl); dl.connect(wet); wet.connect(lay.arp);
    lay.bassF = ctx.createBiquadFilter(); lay.bassF.type = 'lowpass'; lay.bassF.frequency.value = 420; lay.bassF.Q.value = 4; lay.bassF.connect(lay.bass);
    const ms = ctx.createGain(); ms.gain.value = 0.45; lay.pad.connect(ms); lay.arp.connect(ms); lay.lead.connect(ms); ms.connect(verbIn);
  }
  function setMusic(m) {
    if (!ctx || !lay || m === mode) return;
    mode = m; const mx = MIX[m] || MIX.off, t = ctx.currentTime;
    for (const k in mx) lay[k].gain.setTargetAtTime(mx[k], t, m === 'boss' || m === 'combat' ? 0.6 : 1.8);
    if (!timer && m !== 'off') { step = 0; nextT = ctx.currentTime + 0.1; timer = setInterval(tick, 40); }
  }
  function tone(t, f, dur, type, g, dest, a = 0.01, r = 0.08, det = 0) {
    const o = ctx.createOscillator(); o.type = type; o.frequency.value = f; if (det) o.detune.value = det;
    const e = ctx.createGain(); e.gain.setValueAtTime(0, t); e.gain.linearRampToValueAtTime(g, t + a); e.gain.setTargetAtTime(0, t + Math.max(a, dur), r);
    o.connect(e); e.connect(dest); o.start(t); o.stop(t + dur + r * 6 + a);
    return o;
  }
  function hit(t, hpf, dur, g) {
    const s = ctx.createBufferSource(); s.buffer = noiseBuf; s.playbackRate.value = 0.7 + Math.random() * 0.6;
    const f = ctx.createBiquadFilter(); f.type = 'highpass'; f.frequency.value = hpf;
    const e = ctx.createGain(); e.gain.setValueAtTime(g, t); e.gain.exponentialRampToValueAtTime(0.001, t + dur);
    s.connect(f); f.connect(e); e.connect(lay.drum); s.start(t, Math.random() * 0.5); s.stop(t + dur + 0.02);
  }
  function kick(t, g) {
    const o = ctx.createOscillator(), e = ctx.createGain();
    o.frequency.setValueAtTime(150, t); o.frequency.exponentialRampToValueAtTime(42, t + 0.13);
    e.gain.setValueAtTime(g, t); e.gain.exponentialRampToValueAtTime(0.001, t + 0.35);
    o.connect(e); e.connect(lay.drum); o.start(t); o.stop(t + 0.4);
  }
  const KICK = { combat: [1, 0, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 0, 0, 0, 0], boss: [1, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0] };
  const LEADR = [1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 0, 1, 0, 0, 0];
  function tick() {
    if (!ctx || ctx.state !== 'running') return;
    if (mode === 'off') { clearInterval(timer); timer = 0; return; }
    while (nextT < ctx.currentTime + 0.15) { sched(nextT, step); nextT += S16; step++; }
  }
  function sched(t, s) {
    const bar = Math.floor(s / 16), st = s % 16, ci = Math.floor(bar / 2) % 4, ch = CHORDS[ci];
    if (bar % 8 === 0 && st === 0) { cycle++; arpSeed = (cycle * 7919) % 97; }
    const hot = mode === 'combat' || mode === 'boss';
    // pad: new chord every two bars
    if (st === 0 && bar % 2 === 0) for (const m of ch.n) for (const d of [-7, 7]) tone(t, mtof(m), S16 * 32 - 0.3, 'sawtooth', 0.045, lay.padF, 1.2, 0.9, d);
    // arpeggio over two octaves, pattern shifts each cycle
    const tones = [...ch.n.slice(1), ...ch.n.slice(1).map(m => m + 12)];
    const pat = [0, 2, 4, 1, 3, 5, 2, 7, 6, 4, 3, 1, 5, 2, 7, 3];
    const k = (pat[(st + arpSeed) % 16] + (bar & 1) * 2) % tones.length;
    if (hot || st % 2 === 0) tone(t, mtof(tones[k] + 12 * (mode === 'boss' && st % 4 === 3 ? 1 : 0)), S16 * 0.9, st % 4 === 0 ? 'square' : 'triangle', st % 4 === 0 ? 0.11 : 0.07, lay.arpF, 0.004, 0.06);
    // bass
    if (hot) { if (st % 2 === 0) tone(t, mtof(ch.b + (st % 8 === 6 ? 12 : 0)), S16 * 1.6, 'sawtooth', 0.22, lay.bassF, 0.005, 0.05); }
    else if (st === 0 || st === 10) tone(t, mtof(ch.b), S16 * 6, 'sine', 0.3, lay.bassF, 0.05, 0.3);
    // drums
    const kp = KICK[mode] || (st === 0 ? [1] : null);
    if (kp && kp[st]) kick(t, 0.9);
    if (hot && (st === 4 || st === 12)) { hit(t, 1400, 0.18, 0.5); tone(t, 185, 0.05, 'triangle', 0.25, lay.drum, 0.001, 0.03); }
    if (hot ? (mode === 'boss' || st % 2 === 0) : st % 4 === 2) hit(t, 7000, st % 4 === 2 ? 0.07 : 0.035, st % 4 === 2 ? 0.22 : 0.12);
    // lead motif built from chord tones
    if (LEADR[st] && bar % 4 >= 2) { const m = ch.n[(st * 3 + bar + arpSeed) % ch.n.length] + 12; tone(t, mtof(m), S16 * 2.5, 'sawtooth', 0.06, lay.lead, 0.01, 0.12, (st & 1) ? 6 : -6); }
  }
  function suspend() { if (ctx && ctx.state === 'running') ctx.suspend().catch(() => {}); }
  function resume() { if (ctx && ctx.state !== 'running') ctx.resume().catch(() => {}); }
  return { generate, unlock, play, setMusic, setVol, vol, listen, suspend, resume, get ready() { return ready; }, get mode() { return mode; }, get count() { return Object.keys(raw).length; } };
})();
