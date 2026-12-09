// ---------- HUD: DOM overlay updated only when values change ----------
const HUD = (() => {
  const E = {}, C = {};
  const $ = id => document.getElementById(id);
  const set = (k, v, f) => { if (C[k] !== v) { C[k] = v; f(v); } };
  const op = (k, el, v) => set(k, Math.round(v * 50) / 50, x => el.style.opacity = x);
  function init() {
    for (const id of ['hpv', 'hpb', 'shv', 'shb', 'wn', 'am', 'kr', 'kg', 'obj', 'boss', 'bfill', 'banner', 'bt', 'bs', 'msg', 'hurt', 'pick', 'hm', 'dirs', 'fps', 'vit', 'slots', 'low']) E[id] = $(id);
    E.dir = []; for (let k = 0; k < 4; k++) { const d = document.createElement('i'); E.dirs.appendChild(d); E.dir.push(d); }
    E.slot = [...E.slots.querySelectorAll('button')];
  }
  function reset() { for (const k in C) delete C[k]; }
  function update(dt, fps, showFps) {
    const P = G.P, st = G.st;
    set('hp', Math.ceil(P.hp), v => { E.hpv.textContent = v; E.hpb.style.transform = `scaleX(${v / 100})`; E.vit.classList.toggle('low', v <= 25); });
    set('sh', Math.ceil(P.sh), v => { E.shv.textContent = v; E.shb.style.transform = `scaleX(${v / 100})`; E.vit.classList.toggle('noshield', v <= 0); });
    const wi = P.wTo >= 0 ? P.wTo : P.w, W = G.WPN[wi];
    set('wn', W.name, v => E.wn.textContent = v);
    set('am', W.ammo ? P.ammo[W.ammo] : -1, v => { E.am.textContent = v < 0 ? '∞' : v; E.am.classList.toggle('out', v === 0); });
    set('slots', P.have.join() + wi, () => E.slot.forEach((b, i) => { b.classList.toggle('have', P.have[i]); b.classList.toggle('cur', i === wi); }));
    set('keys', (st.keys.red ? 1 : 0) + (st.keys.gold ? 2 : 0), v => { E.kr.classList.toggle('on', !!(v & 1)); E.kg.classList.toggle('on', !!(v & 2)); });
    set('obj', st.obj, v => { E.obj.textContent = v; E.obj.classList.remove('new'); void E.obj.offsetWidth; E.obj.classList.add('new'); });
    set('boss', G.bossBar, v => E.boss.classList.toggle('on', v));
    if (G.bossBar) set('bf', Math.round(AI.B.hp / AI.B.max * 200) / 200, v => E.bfill.style.transform = `scaleX(${v})`);
    const b = st.banner;
    set('bt', b ? b.text : '', v => E.bt.textContent = v); set('bs', b ? b.sub : '', v => E.bs.textContent = v);
    op('bo', E.banner, b ? Math.min(1, b.t * 1.5, (3.2 - b.t) * 3) : 0);
    const m = st.msg;
    set('msg', m ? m.text : '', v => E.msg.textContent = v);
    op('mo', E.msg, m ? Math.min(1, m.t * 3) : 0);
    const lowPulse = P.alive && P.hp <= 25 ? 0.25 + 0.2 * Math.sin(st.t * 6) : 0;
    op('hu', E.hurt, Math.min(1, st.hurtA * 0.85 + lowPulse + (P.alive ? 0 : 0.6)));
    if (st.pickA > 0 && st.pickC) set('pc', st.pickC.join(), () => E.pick.style.background = `radial-gradient(ellipse at center, transparent 40%, rgba(${st.pickC.map(c => Math.min(255, c * 120) | 0).join()},0.5))`);
    op('pk', E.pick, st.pickA * 0.6);
    op('hm', E.hm, st.hitMark);
    const view = P.yaw + PI;
    for (let k = 0; k < 4; k++) {
      const d = st.dmgDirs[st.dmgDirs.length - 1 - k], el = E.dir[k];
      if (d) { el.style.opacity = Math.min(1, d.t * 1.5); el.style.transform = `rotate(${-angDiff(view, d.a)}rad)`; } else if (el.style.opacity !== '0') el.style.opacity = 0;
    }
    if (showFps) set('fps', fps, v => E.fps.textContent = v + ' fps');
  }
  return { init, update, reset };
})();
