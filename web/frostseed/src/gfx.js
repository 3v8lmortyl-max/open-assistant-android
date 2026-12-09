// ---------- WebGL renderer ----------
const GFX = (() => {
  let gl, cv, aniso = null, maxAniso = 1;
  const P = {}, TEX = {}, MI = {};
  const st = { w: 1, h: 1, scale: 1, cssW: 1, cssH: 1 };
  let PREC = 'precision highp float;\n';
  const FS_LIT = `
uniform sampler2D uA; uniform sampler2D uN;
uniform vec3 uEye; uniform vec4 uDL[8];
uniform vec3 uFog; uniform float uFogD;
uniform vec3 uEm; uniform vec4 uTint; uniform float uExp;
varying vec3 vP; varying vec3 vN; varying vec4 vT; varying vec2 vU; varying vec4 vL; varying vec3 vD;
void main(){
  vec4 A = texture2D(uA, vU); vec4 Nt = texture2D(uN, vU);
  vec3 n = normalize(vN);
  vec3 t = normalize(vT.xyz - n * dot(n, vT.xyz) + vec3(1e-5));
  vec3 b = cross(n, t) * vT.w;
  vec3 tn = Nt.xyz * 2.0 - 1.0;
  vec3 N = normalize(t * tn.x + b * tn.y + n * tn.z);
  vec3 V = normalize(uEye - vP);
  vec3 alb = A.rgb * uTint.rgb; float sp = A.a;
  float dl = length(vD); vec3 L = dl > 0.001 ? vD / dl : n; float s = min(dl, 1.0);
  float ng = max(dot(n, L), 0.25); float nm = max(dot(N, L), 0.0);
  vec3 irr = vL.rgb;
  vec3 col = alb * irr * vL.a * mix(1.0, nm / ng, s * 0.9);
  vec3 H = normalize(L + V);
  col += irr * sp * pow(max(dot(N, H), 0.0), 36.0) * s * 0.7;
  for (int i = 0; i < 4; i++) {
    vec4 lp = uDL[i * 2]; vec4 lc = uDL[i * 2 + 1];
    vec3 d = lp.xyz - vP; float dd = dot(d, d); float r2 = lp.w * lp.w;
    if (dd < r2) {
      float at = 1.0 - dd / r2; at *= at;
      vec3 l = d * inversesqrt(dd + 1e-4);
      float nd = max(dot(N, l), 0.0);
      vec3 h = normalize(l + V);
      col += lc.rgb * at * nd * (alb + sp * pow(max(dot(N, h), 0.0), 36.0));
    }
  }
  col += uEm * Nt.a + alb * uTint.a;
  col = vec3(1.0) - exp(-col * uExp);
  float f = 1.0 - exp(-uFogD * length(uEye - vP));
  gl_FragColor = vec4(mix(col, uFog, f), 1.0);
}`;
  const VS_WORLD = `
attribute vec3 aP; attribute vec3 aN; attribute vec4 aT; attribute vec2 aU; attribute vec4 aL; attribute vec3 aD;
uniform mat4 uVP;
varying vec3 vP; varying vec3 vN; varying vec4 vT; varying vec2 vU; varying vec4 vL; varying vec3 vD;
void main(){ vP = aP; vN = aN; vT = aT; vU = aU; vL = aL; vD = aD; gl_Position = uVP * vec4(aP, 1.0); }`;
  const VS_OBJ = `
attribute vec3 aP; attribute vec3 aN; attribute vec4 aT; attribute vec2 aU;
uniform mat4 uVP; uniform mat4 uM; uniform vec3 uPC; uniform vec4 uPD;
varying vec3 vP; varying vec3 vN; varying vec4 vT; varying vec2 vU; varying vec4 vL; varying vec3 vD;
void main(){
  vec4 wp = uM * vec4(aP, 1.0); vP = wp.xyz;
  vN = normalize((uM * vec4(aN, 0.0)).xyz);
  vT = vec4(normalize((uM * vec4(aT.xyz, 0.0)).xyz + vec3(1e-5)), aT.w); vU = aU;
  float lam = max(dot(vN, uPD.xyz), 0.0);
  vL = vec4(uPC * (0.5 + 0.9 * lam * uPD.w + 0.4 * (1.0 - uPD.w)), 1.0);
  vD = uPD.xyz * uPD.w * 0.8;
  gl_Position = uVP * wp;
}`;
  const VS_SKY = `attribute vec3 aP; varying vec2 vQ; void main(){ vQ = aP.xy; gl_Position = vec4(aP.xy, 1.0, 1.0); }`;
  const FS_SKY = `
uniform vec3 uF; uniform vec3 uR; uniform vec3 uU; uniform vec2 uTan; uniform float uTime;
varying vec2 vQ;
float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
void main(){
  vec3 d = normalize(uF + uR * vQ.x * uTan.x + uU * vQ.y * uTan.y);
  float h = d.y, az = atan(d.x, d.z);
  vec3 col = mix(vec3(0.06, 0.11, 0.19), vec3(0.01, 0.02, 0.05), clamp(h * 1.4, 0.0, 1.0));
  vec2 sp = vec2(az * 70.0, h * 70.0); vec2 c = floor(sp); float r = hash(c);
  if (r > 0.982 && h > 0.06) { vec2 f = fract(sp) - 0.5; col += vec3(0.8, 0.9, 1.0) * smoothstep(0.12, 0.0, length(f)) * (0.55 + 0.45 * sin(uTime * 1.7 + r * 60.0)); }
  if (h > 0.02) {
    vec2 p = d.xz / (h + 0.1); float a = 0.0;
    for (int i = 0; i < 4; i++) {
      float fi = float(i);
      float w = sin(p.x * 0.33 + fi * 1.9 + sin(p.y * 0.45 + uTime * 0.06 + fi) * 1.7 + uTime * 0.04);
      a += smoothstep(0.6, 1.0, w) * (1.0 - fi * 0.2);
    }
    a *= smoothstep(0.02, 0.22, h) * smoothstep(1.0, 0.3, h);
    col += mix(vec3(0.15, 0.95, 0.62), vec3(0.45, 0.55, 1.0), clamp(h * 1.5, 0.0, 1.0)) * a * 0.6;
  }
  float ridge = 0.05 + 0.045 * sin(az * 3.0 + 1.0) + 0.028 * sin(az * 7.0 + 2.0) + 0.012 * sin(az * 23.0);
  if (h < ridge) { float k = clamp((ridge - h) * 5.0, 0.0, 1.0); col = mix(vec3(0.2, 0.32, 0.45), vec3(0.04, 0.07, 0.12), k); }
  gl_FragColor = vec4(col, 1.0);
}`;
  const VS_PART = `attribute vec3 aP; attribute vec2 aU; attribute vec4 aL; uniform mat4 uVP; varying vec2 vU; varying vec4 vC;
void main(){ vU = aU; vC = aL; gl_Position = uVP * vec4(aP, 1.0); }`;
  const FS_PART = `varying vec2 vU; varying vec4 vC; void main(){ float m = clamp(1.0 - dot(vU, vU), 0.0, 1.0); m *= m; gl_FragColor = vec4(vC.rgb * m, vC.a * m); }`;
  const VS_GLASS = `attribute vec3 aP; attribute vec2 aU; uniform mat4 uVP; varying vec3 vP; varying vec2 vU; void main(){ vP = aP; vU = aU; gl_Position = uVP * vec4(aP, 1.0); }`;
  const FS_GLASS = `uniform sampler2D uN; uniform vec3 uEye; varying vec3 vP; varying vec2 vU;
void main(){ vec4 n = texture2D(uN, vU * 0.5); vec3 V = normalize(uEye - vP); float fr = pow(1.0 - abs(V.z), 4.0);
  float fro = smoothstep(0.35, 0.95, n.a) * 0.35 + 0.06 + fr * 0.4; gl_FragColor = vec4(vec3(0.55, 0.75, 0.95) * fro, fro * 0.85); }`;

  function sh(type, src) {
    const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error('shader: ' + gl.getShaderInfoLog(s) + '\n' + src.split('\n').slice(0, 4).join('\n'));
    return s;
  }
  const ATTR = ['aP', 'aN', 'aT', 'aU', 'aL', 'aD'];
  function prog(vs, fs) {
    const p = gl.createProgram();
    gl.attachShader(p, sh(gl.VERTEX_SHADER, PREC + vs)); gl.attachShader(p, sh(gl.FRAGMENT_SHADER, PREC + fs));
    ATTR.forEach((a, i) => gl.bindAttribLocation(p, i, a));
    gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error('link: ' + gl.getProgramInfoLog(p));
    const u = {}, n = gl.getProgramParameter(p, gl.ACTIVE_UNIFORMS);
    for (let i = 0; i < n; i++) { const info = gl.getActiveUniform(p, i), nm = info.name.replace(/\[0\]$/, ''); u[nm] = gl.getUniformLocation(p, nm); }
    return { p, u };
  }
  function init(canvas, antialias) {
    cv = canvas;
    const o = { antialias, alpha: false, depth: true, stencil: false, powerPreference: 'high-performance', preserveDrawingBuffer: false };
    gl = cv.getContext('webgl2', o) || cv.getContext('webgl', o) || cv.getContext('experimental-webgl', o);
    if (!gl) throw new Error('WebGL is not available on this device.');
    // highp in fragment shaders?
    const hp = gl.getShaderPrecisionFormat(gl.FRAGMENT_SHADER, gl.HIGH_FLOAT);
    if (!hp || hp.precision === 0) PREC = 'precision mediump float;\n';
    aniso = gl.getExtension('EXT_texture_filter_anisotropic') || gl.getExtension('WEBKIT_EXT_texture_filter_anisotropic');
    if (aniso) maxAniso = Math.min(8, gl.getParameter(aniso.MAX_TEXTURE_MAX_ANISOTROPY_EXT));
    P.world = prog(VS_WORLD, FS_LIT); P.obj = prog(VS_OBJ, FS_LIT); P.sky = prog(VS_SKY, FS_SKY);
    P.part = prog(VS_PART, FS_PART); P.glass = prog(VS_GLASS, FS_GLASS);
    gl.enable(gl.DEPTH_TEST); gl.enable(gl.CULL_FACE); gl.cullFace(gl.BACK);
    skyBuf = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, skyBuf); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 0, 3, -1, 0, -1, 3, 0]), gl.STATIC_DRAW);
    initParticles();
    return gl;
  }
  let skyBuf;
  function texture(name, t) {
    const mk = (data, nrm) => {
      const x = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, x);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, t.n, t.n, 0, gl.RGBA, gl.UNSIGNED_BYTE, data);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.REPEAT); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.REPEAT);
      if (aniso) gl.texParameterf(gl.TEXTURE_2D, aniso.TEXTURE_MAX_ANISOTROPY_EXT, maxAniso);
      return x;
    };
    TEX[name] = { a: mk(t.alb), n: mk(t.nrm) };
  }
  function matInst(name, tex, em = [0, 0, 0]) { MI[name] = { tex, em }; }
  // static buffers
  function buffer(data, idx) {
    const vb = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, vb); gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);
    const ib = gl.createBuffer(); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ib); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, idx, gl.STATIC_DRAW);
    return { vb, ib, n: idx.length };
  }
  function objMesh(m) { // Mesh -> gpu (12 floats/vertex)
    const vc = m.vc, d = new Float32Array(vc * 12);
    for (let k = 0; k < vc; k++) {
      const o = k * 12;
      d[o] = m.p[k * 3]; d[o + 1] = m.p[k * 3 + 1]; d[o + 2] = m.p[k * 3 + 2];
      d[o + 3] = m.n[k * 3]; d[o + 4] = m.n[k * 3 + 1]; d[o + 5] = m.n[k * 3 + 2];
      d[o + 6] = m.t[k * 4]; d[o + 7] = m.t[k * 4 + 1]; d[o + 8] = m.t[k * 4 + 2]; d[o + 9] = m.t[k * 4 + 3];
      d[o + 10] = m.u[k * 2]; d[o + 11] = m.u[k * 2 + 1];
    }
    if (vc > 65535) throw new Error('mesh too large');
    return buffer(d, new Uint16Array(m.i));
  }
  const world = [];
  function addWorldChunk(c) { const b = buffer(c.data, c.idx); world.push({ ...b, mat: c.mat, mn: c.mn, mx: c.mx }); }
  let glassBuf = null;
  function setGlass(wins) {
    const d = [], ix = [];
    for (const w of wins) {
      const b = d.length / 5, L = Math.hypot(w.x1 - w.x0, w.z1 - w.z0);
      for (const [s, y] of [[0, w.yb], [1, w.yb], [1, w.yt], [0, w.yt]]) d.push(lerp(w.x0, w.x1, s), y, lerp(w.z0, w.z1, s), (w.x0 + (w.x1 - w.x0) * s) / 2 + s * L * 0, y / 2);
      ix.push(b, b + 1, b + 2, b, b + 2, b + 3);
    }
    if (d.length) glassBuf = buffer(new Float32Array(d), new Uint16Array(ix));
  }

  // ---------------- frame state ----------------
  const VP = new Float32Array(16), Pm = new Float32Array(16), Vm = new Float32Array(16), DL = new Float32Array(32);
  const cam = { eye: [0, 0, 0], f: [0, 0, -1], r: [1, 0, 0], u: [0, 1, 0], fov: 1.2, asp: 1, tanX: 1, tanY: 1 };
  const planes = [];
  let fog = [0.04, 0.06, 0.09], fogD = 0.012, time = 0, exposure = 1.6;
  function resize(cssW, cssH, scale) {
    st.cssW = cssW; st.cssH = cssH; st.scale = scale;
    const w = Math.max(1, Math.round(cssW * scale)), h = Math.max(1, Math.round(cssH * scale));
    if (cv.width !== w || cv.height !== h) { cv.width = w; cv.height = h; }
    st.w = w; st.h = h;
  }
  function setCamera(eye, yaw, pitch, fovY, near = 0.05, far = 220) {
    const b = camBasis(yaw, pitch);
    cam.eye = eye; cam.f = b.f; cam.r = b.r; cam.u = b.u; cam.fov = fovY; cam.asp = st.w / st.h;
    cam.tanY = Math.tan(fovY / 2); cam.tanX = cam.tanY * cam.asp;
    M4.persp(Pm, fovY, cam.asp, near, far); M4.view(Vm, eye, b.r, b.u, b.f); M4.mul(VP, Pm, Vm);
    // frustum planes from VP rows
    const m = VP; planes.length = 0;
    const row = k => [m[k], m[4 + k], m[8 + k], m[12 + k]];
    const r0 = row(0), r1 = row(1), r2 = row(2), r3 = row(3);
    for (const [a, s] of [[r0, 1], [r0, -1], [r1, 1], [r1, -1], [r2, 1]]) planes.push([r3[0] + s * a[0], r3[1] + s * a[1], r3[2] + s * a[2], r3[3] + s * a[3]]);
  }
  function boxVisible(mn, mx) {
    for (const p of planes) {
      const x = p[0] > 0 ? mx[0] : mn[0], y = p[1] > 0 ? mx[1] : mn[1], z = p[2] > 0 ? mx[2] : mn[2];
      if (p[0] * x + p[1] * y + p[2] * z + p[3] < 0) return false;
    }
    return true;
  }
  function sphereVisible(x, y, z, r) { for (const p of planes) { const l = Math.hypot(p[0], p[1], p[2]); if ((p[0] * x + p[1] * y + p[2] * z + p[3]) / l < -r) return false; } return true; }
  function setLights(list) { // up to 4 {p,r,c,i}
    DL.fill(0);
    for (let k = 0; k < 4 && k < list.length; k++) { const l = list[k]; DL.set([l.p[0], l.p[1], l.p[2], l.r, l.c[0] * l.i, l.c[1] * l.i, l.c[2] * l.i, 0], k * 8); }
  }
  function begin(t, fogCol, fogDen, exp = 1.6) {
    time = t; fog = fogCol; fogD = fogDen; exposure = exp;
    stats.draws = 0; stats.tris = 0;
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, st.w, st.h);
    gl.clearColor(fog[0], fog[1], fog[2], 1); gl.depthMask(true);
    gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.disable(gl.BLEND); gl.enable(gl.DEPTH_TEST); gl.depthFunc(gl.LESS); gl.enable(gl.CULL_FACE);
  }
  function common(pr) {
    gl.useProgram(pr.p);
    gl.uniformMatrix4fv(pr.u.uVP, false, VP);
    if (pr.u.uEye) gl.uniform3fv(pr.u.uEye, cam.eye);
    if (pr.u.uDL) gl.uniform4fv(pr.u.uDL, DL);
    if (pr.u.uFog) { gl.uniform3fv(pr.u.uFog, fog); gl.uniform1f(pr.u.uFogD, fogD); }
    if (pr.u.uExp) gl.uniform1f(pr.u.uExp, exposure);
    if (pr.u.uA) { gl.uniform1i(pr.u.uA, 0); gl.uniform1i(pr.u.uN, 1); }
  }
  let boundTex = null;
  function bindMat(pr, name, em, tint) {
    const mi = MI[name] || MI.steel, t = TEX[mi.tex];
    if (boundTex !== t) { gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, t.a); gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, t.n); boundTex = t; }
    gl.uniform3fv(pr.u.uEm, em || mi.em);
    gl.uniform4fv(pr.u.uTint, tint || ONE);
  }
  const ONE = new Float32Array([1, 1, 1, 0]);
  function attribs(stride, layout) { // layout: [[loc,size,offset],...]
    for (let i = 0; i < 6; i++) gl.disableVertexAttribArray(i);
    for (const [loc, size, off] of layout) { gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, size, gl.FLOAT, false, stride * 4, off * 4); }
  }
  const L_WORLD = [[0, 3, 0], [1, 3, 3], [2, 4, 6], [3, 2, 10], [4, 4, 12], [5, 3, 16]], L_OBJ = [[0, 3, 0], [1, 3, 3], [2, 4, 6], [3, 2, 10]];
  let stats = { draws: 0, tris: 0 };
  function drawWorld() {
    const pr = P.world; common(pr); boundTex = null;
    const vis = [];
    for (const c of world) if (boxVisible(c.mn, c.mx)) {
      const cx = (c.mn[0] + c.mx[0]) / 2 - cam.eye[0], cz = (c.mn[2] + c.mx[2]) / 2 - cam.eye[2];
      vis.push([cx * cx + cz * cz, c]);
    }
    vis.sort((a, b) => a[0] - b[0]);
    for (const [, c] of vis) {
      bindMat(pr, c.mat);
      gl.bindBuffer(gl.ARRAY_BUFFER, c.vb); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, c.ib);
      attribs(19, L_WORLD);
      gl.drawElements(gl.TRIANGLES, c.n, gl.UNSIGNED_SHORT, 0);
      stats.draws++; stats.tris += c.n / 3;
    }
  }
  let objPrepared = false;
  function beginObj() { common(P.obj); boundTex = null; objPrepared = true; }
  const PD = new Float32Array(4);
  function drawObj(gm, mat, M, probe, em, tint) {
    const pr = P.obj;
    bindMat(pr, mat, em, tint);
    gl.uniformMatrix4fv(pr.u.uM, false, M);
    gl.uniform3f(pr.u.uPC, probe[0], probe[1], probe[2]);
    PD[0] = probe[3]; PD[1] = probe[4]; PD[2] = probe[5]; PD[3] = probe[6] === undefined ? 0.7 : probe[6];
    gl.uniform4fv(pr.u.uPD, PD);
    gl.bindBuffer(gl.ARRAY_BUFFER, gm.vb); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gm.ib);
    attribs(12, L_OBJ);
    gl.drawElements(gl.TRIANGLES, gm.n, gl.UNSIGNED_SHORT, 0);
    stats.draws++; stats.tris += gm.n / 3;
  }
  function drawSky() {
    const pr = P.sky; gl.useProgram(pr.p);
    gl.depthFunc(gl.LEQUAL); gl.depthMask(false);
    gl.uniform3fv(pr.u.uF, cam.f); gl.uniform3fv(pr.u.uR, cam.r); gl.uniform3fv(pr.u.uU, cam.u);
    gl.uniform2f(pr.u.uTan, cam.tanX, cam.tanY); gl.uniform1f(pr.u.uTime, time);
    gl.bindBuffer(gl.ARRAY_BUFFER, skyBuf); attribs(3, [[0, 3, 0]]);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    gl.depthMask(true); gl.depthFunc(gl.LESS);
  }
  function drawGlass() {
    if (!glassBuf) return;
    const pr = P.glass; gl.useProgram(pr.p);
    gl.uniformMatrix4fv(pr.u.uVP, false, VP); gl.uniform3fv(pr.u.uEye, cam.eye); gl.uniform1i(pr.u.uN, 1);
    gl.activeTexture(gl.TEXTURE1); gl.bindTexture(gl.TEXTURE_2D, TEX.ice.n); boundTex = null;
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.depthMask(false); gl.disable(gl.CULL_FACE);
    gl.bindBuffer(gl.ARRAY_BUFFER, glassBuf.vb); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, glassBuf.ib);
    attribs(5, [[0, 3, 0], [3, 2, 3]]);
    gl.drawElements(gl.TRIANGLES, glassBuf.n, gl.UNSIGNED_SHORT, 0);
    gl.depthMask(true); gl.disable(gl.BLEND); gl.enable(gl.CULL_FACE);
  }
  // ---------------- particles ----------------
  const MAXP = 900; let pBuf, pIdx, pData;
  function initParticles() {
    pData = new Float32Array(MAXP * 4 * 9);
    pBuf = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER, pBuf); gl.bufferData(gl.ARRAY_BUFFER, pData.byteLength, gl.DYNAMIC_DRAW);
    const ix = new Uint16Array(MAXP * 6); for (let k = 0; k < MAXP; k++) ix.set([k * 4, k * 4 + 1, k * 4 + 2, k * 4, k * 4 + 2, k * 4 + 3], k * 6);
    pIdx = gl.createBuffer(); gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, pIdx); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, ix, gl.STATIC_DRAW);
  }
  // sprites: array of {x,y,z, s (size), r,g,b,a (premult), vx,vy,vz stretch}
  function drawSprites(list, n) {
    if (!n) return;
    n = Math.min(n, MAXP);
    const R = cam.r, U = cam.u, F = cam.f; let o = 0;
    for (let k = 0; k < n; k++) {
      const s = list[k]; let ax = R[0] * s.s, ay = R[1] * s.s, az = R[2] * s.s, bx = U[0] * s.s, by = U[1] * s.s, bz = U[2] * s.s;
      if (s.st) { // stretch along velocity projected on screen plane
        let vx = s.vx, vy = s.vy, vz = s.vz; const d = vx * F[0] + vy * F[1] + vz * F[2]; vx -= F[0] * d; vy -= F[1] * d; vz -= F[2] * d;
        const l = Math.hypot(vx, vy, vz);
        if (l > 1e-4) {
          const k2 = s.st / l; bx = vx * k2 + vx / l * s.s; by = vy * k2 + vy / l * s.s; bz = vz * k2 + vz / l * s.s;
          const cx = (vy * F[2] - vz * F[1]) / l, cy = (vz * F[0] - vx * F[2]) / l, cz = (vx * F[1] - vy * F[0]) / l;
          ax = cx * s.s; ay = cy * s.s; az = cz * s.s;
        }
      }
      for (const [su, sv] of [[-1, -1], [1, -1], [1, 1], [-1, 1]]) {
        pData[o++] = s.x + ax * su + bx * sv; pData[o++] = s.y + ay * su + by * sv; pData[o++] = s.z + az * su + bz * sv;
        pData[o++] = su; pData[o++] = sv; pData[o++] = s.r; pData[o++] = s.g; pData[o++] = s.b; pData[o++] = s.a;
      }
    }
    const pr = P.part; gl.useProgram(pr.p); gl.uniformMatrix4fv(pr.u.uVP, false, VP);
    gl.bindBuffer(gl.ARRAY_BUFFER, pBuf); gl.bufferSubData(gl.ARRAY_BUFFER, 0, pData.subarray(0, o));
    gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, pIdx);
    attribs(9, [[0, 3, 0], [3, 2, 3], [4, 4, 5]]);
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA); gl.depthMask(false); gl.disable(gl.CULL_FACE);
    gl.drawElements(gl.TRIANGLES, n * 6, gl.UNSIGNED_SHORT, 0);
    gl.depthMask(true); gl.disable(gl.BLEND); gl.enable(gl.CULL_FACE);
    stats.draws++;
  }
  function clearDepth() { gl.clear(gl.DEPTH_BUFFER_BIT); }
  function viewProj(fovY, near, far) { M4.persp(Pm, fovY, cam.asp, near, far); M4.mul(VP, Pm, Vm); }
  return {
    init, texture, matInst, objMesh, addWorldChunk, setGlass, resize, setCamera, setLights, begin, drawWorld, beginObj, drawObj,
    drawSky, drawGlass, drawSprites, clearDepth, viewProj, boxVisible, sphereVisible, st, cam, MI, TEX, stats, get gl() { return gl; }, world,
  };
})();
