// ---------- input: keyboard + mouse (pointer lock or drag), touch twin-stick, gamepad ----------
const IN = (() => {
  const S = { mx: 0, mz: 0, fire: false, jumpQ: false, jumpHeld: false, wnext: 0, wslot: -1, pauseQ: false, touch: false, pad: false, locked: false, noLock: false, active: false };
  const cfg = { sens: 1, invert: false };
  const keys = new Set();
  let lookX = 0, lookY = 0, cv = null, el = {}, mouseFire = false, dragId = null, dragX = 0, dragY = 0;
  const roles = new Map(); // pointerId -> {role, x, y, ox, oy}
  const stick = { id: null, ox: 0, oy: 0, x: 0, y: 0 };
  const R = 58;

  const MOVE = { KeyW: [0, 1], ArrowUp: [0, 1], KeyS: [0, -1], ArrowDown: [0, -1], KeyA: [-1, 0], KeyD: [1, 0] };
  function onKey(e, down) {
    if (!S.active) return;
    const c = e.code;
    if (down) {
      if (e.repeat && c !== 'Space') return;
      keys.add(c);
      if (c === 'Space') { if (!e.repeat) S.jumpQ = true; S.jumpHeld = true; }
      if (c >= 'Digit1' && c <= 'Digit4') S.wslot = +c[5] - 1;
      if (c === 'KeyE' || c === 'PageDown') S.wnext = 1; if (c === 'KeyQ' || c === 'PageUp') S.wnext = -1;
      if (c === 'KeyP' || c === 'Escape') S.pauseQ = true;
      if (c === 'KeyF' || c === 'ControlLeft' || c === 'Enter') mouseFire = true;
    } else {
      keys.delete(c);
      if (c === 'Space') S.jumpHeld = false;
      if (c === 'KeyF' || c === 'ControlLeft' || c === 'Enter') mouseFire = false;
    }
    if (c === 'Space' || c.startsWith('Arrow')) e.preventDefault();
  }
  function setTouch(on) {
    if (S.touch === on) return;
    S.touch = on; document.body.classList.toggle('touch', on);
  }
  // ---- mouse ----
  function lockReq() {
    if (S.noLock || S.touch || !cv.requestPointerLock) return;
    try { const r = cv.requestPointerLock(); if (r && r.catch) r.catch(() => { S.noLock = true; document.body.classList.add('nolock'); }); } catch (e) { S.noLock = true; document.body.classList.add('nolock'); }
  }
  function onLockChange() {
    const was = S.locked; S.locked = document.pointerLockElement === cv;
    if (was && !S.locked && S.active) S.pauseQ = true; // Esc released the mouse
  }
  // ---- pointer (mouse + touch) ----
  function down(e) {
    if (!S.active) return;
    if (e.pointerType === 'mouse') {
      setTouch(false);
      if (e.target !== cv) return;
      if (!S.locked && !S.noLock) { lockReq(); if (e.button === 0) mouseFire = true; return; }
      if (e.button === 0) mouseFire = true;
      if (!S.locked) { dragId = e.pointerId; dragX = e.clientX; dragY = e.clientY; try { cv.setPointerCapture(e.pointerId); } catch (x) { } }
      return;
    }
    setTouch(true);
    e.preventDefault();
    const t = e.target.closest ? e.target.closest('[data-b]') : null, b = t ? t.dataset.b : null;
    let role;
    if (b === 'fire') role = 'fire';
    else if (b === 'jump') { role = 'look'; S.jumpQ = true; S.jumpHeld = true; roles.set(e.pointerId, { role: 'jump', x: e.clientX, y: e.clientY }); flash(t); return; }
    else if (b === 'swap') { S.wnext = 1; flash(t); return; }
    else if (b === 'pause') { S.pauseQ = true; return; }
    else if (b && b.startsWith('w')) { S.wslot = +b[1]; return; }
    else if (e.clientX < innerWidth * 0.42 && stick.id === null) role = 'stick';
    else role = 'look';
    if (role === 'stick') {
      stick.id = e.pointerId; stick.ox = e.clientX; stick.oy = e.clientY; stick.x = 0; stick.y = 0;
      el.stick.style.transform = `translate(${e.clientX - R}px,${e.clientY - R}px)`; el.stick.classList.add('on'); el.knob.style.transform = 'translate(0,0)';
    }
    if (role === 'fire') { t.classList.add('on'); fireTap = true; }
    roles.set(e.pointerId, { role, x: e.clientX, y: e.clientY, t });
    try { e.target.setPointerCapture && e.target.setPointerCapture(e.pointerId); } catch (x) { }
  }
  function flash(t) { if (!t) return; t.classList.add('on'); setTimeout(() => t.classList.remove('on'), 140); }
  function move(e) {
    if (!S.active) return;
    if (e.pointerType === 'mouse') {
      if (S.locked) { lookX += e.movementX * 0.0022 * cfg.sens; lookY += e.movementY * 0.0022 * cfg.sens; }
      else if (dragId === e.pointerId) { lookX += (e.clientX - dragX) * 0.0045 * cfg.sens; lookY += (e.clientY - dragY) * 0.0045 * cfg.sens; dragX = e.clientX; dragY = e.clientY; }
      return;
    }
    const r = roles.get(e.pointerId); if (!r) return;
    e.preventDefault();
    if (r.role === 'stick') {
      let dx = e.clientX - stick.ox, dy = e.clientY - stick.oy; const d = Math.hypot(dx, dy);
      if (d > R) { // drag the base along so the thumb never loses the stick
        const k = (d - R) / d; stick.ox += dx * k; stick.oy += dy * k; dx = e.clientX - stick.ox; dy = e.clientY - stick.oy;
        el.stick.style.transform = `translate(${stick.ox - R}px,${stick.oy - R}px)`;
      }
      stick.x = dx / R; stick.y = dy / R;
      el.knob.style.transform = `translate(${dx}px,${dy}px)`;
    } else {
      const dx = e.clientX - r.x, dy = e.clientY - r.y; r.x = e.clientX; r.y = e.clientY;
      const k = 0.0058 * cfg.sens, acc = 1 + Math.min(Math.hypot(dx, dy) / 40, 1) * 0.6;
      lookX += dx * k * acc; lookY += dy * k * acc;
    }
  }
  function up(e) {
    if (e.pointerType === 'mouse') {
      if (e.button === 0) mouseFire = false;
      if (dragId === e.pointerId) dragId = null;
      return;
    }
    const r = roles.get(e.pointerId); if (!r) return;
    roles.delete(e.pointerId);
    if (r.role === 'stick') { stick.id = null; stick.x = stick.y = 0; el.stick.classList.remove('on'); }
    if (r.role === 'fire' && r.t) r.t.classList.remove('on');
    if (r.role === 'jump') S.jumpHeld = false;
  }
  function wheel(e) { if (!S.active) return; S.wnext = e.deltaY > 0 ? 1 : -1; e.preventDefault(); }

  // ---- per-frame poll: merges keyboard, touch and gamepad ----
  let padPrev = [], fireTap = false;
  function poll(dt) {
    let mx = 0, mz = 0;
    for (const c of keys) { const m = MOVE[c]; if (m) { mx += m[0]; mz += m[1]; } }
    if (keys.has('ArrowLeft')) lookX -= 2.4 * dt * cfg.sens; if (keys.has('ArrowRight')) lookX += 2.4 * dt * cfg.sens;
    let fire = mouseFire;
    if (stick.id !== null) { const l = Math.hypot(stick.x, stick.y), k = l < 0.12 ? 0 : Math.min(1, (l - 0.12) / 0.8) / l; mx += stick.x * k; mz -= stick.y * k; }
    for (const r of roles.values()) if (r.role === 'fire') fire = true;
    if (fireTap) { fire = true; fireTap = false; } // a tap shorter than a frame still fires once
    // gamepad
    const pads = navigator.getGamepads ? navigator.getGamepads() : [];
    for (const p of pads) {
      if (!p || !p.connected) continue;
      const ax = i => { const v = p.axes[i] || 0; return Math.abs(v) < 0.15 ? 0 : (v - Math.sign(v) * 0.15) / 0.85; };
      const bt = i => p.buttons[i] && (p.buttons[i].pressed || p.buttons[i].value > 0.4);
      const lx = ax(0), ly = ax(1), rx = ax(2), ry = ax(3);
      if (lx || ly || rx || ry || p.buttons.some(b => b.pressed)) { S.pad = true; setTouch(false); }
      mx += lx; mz -= ly;
      lookX += Math.sign(rx) * rx * rx * 3.0 * dt * cfg.sens; lookY += Math.sign(ry) * ry * ry * 2.2 * dt * cfg.sens;
      if (bt(7) || bt(6)) fire = true;
      const edge = i => bt(i) && !padPrev[i];
      if (edge(0)) { S.jumpQ = true; } S.jumpHeld = S.jumpHeld || bt(0);
      if (edge(5) || edge(3)) S.wnext = 1; if (edge(4) || edge(2)) S.wnext = -1;
      if (edge(9)) S.pauseQ = true;
      padPrev = p.buttons.map((b, i) => bt(i));
      break;
    }
    const l = Math.hypot(mx, mz); if (l > 1) { mx /= l; mz /= l; }
    S.mx = mx; S.mz = mz; S.fire = fire;
  }
  function look() { const r = [lookX, lookY * (cfg.invert ? -1 : 1)]; lookX = lookY = 0; return r; }
  function reset() {
    keys.clear(); roles.clear(); mouseFire = false; dragId = null; lookX = lookY = 0;
    stick.id = null; stick.x = stick.y = 0; if (el.stick) el.stick.classList.remove('on');
    S.mx = S.mz = 0; S.fire = false; S.jumpQ = S.jumpHeld = false; S.wnext = 0; S.wslot = -1; S.pauseQ = false;
    document.querySelectorAll('[data-b].on').forEach(n => n.classList.remove('on'));
  }
  function init(canvas, elements) {
    cv = canvas; el = elements;
    addEventListener('keydown', e => onKey(e, true)); addEventListener('keyup', e => onKey(e, false));
    addEventListener('blur', () => { keys.clear(); mouseFire = false; });
    const root = el.root;
    root.addEventListener('pointerdown', down, { passive: false }); addEventListener('pointermove', move, { passive: false });
    addEventListener('pointerup', up); addEventListener('pointercancel', up);
    cv.addEventListener('wheel', wheel, { passive: false });
    cv.addEventListener('contextmenu', e => e.preventDefault());
    document.addEventListener('pointerlockchange', onLockChange);
    document.addEventListener('pointerlockerror', () => { S.noLock = true; document.body.classList.add('nolock'); });
    if (matchMedia('(pointer: coarse)').matches || 'ontouchstart' in window && !matchMedia('(pointer: fine)').matches) setTouch(true);
  }
  function release() { if (document.pointerLockElement && document.exitPointerLock) document.exitPointerLock(); }
  return { S, cfg, init, poll, look, reset, lockReq, release, setTouch };
})();
