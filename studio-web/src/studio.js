// Rick Stüdyo renderer (D61). Draws a StudioScene (plain data from :core) with Three.js: 3D scenes,
// diagrams and charts. Runs fully offline inside the app's web view; it never fetches anything.
// Host API: window.Studio.load(json), .theme(json), .exportPng(), .exportGlb(), .resetView(), .frame(w, h).
// Messages back to the app: post(type, data) → Android RickHost.post / desktop window.rickPost.
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';

function post(type, data) {
  const d = typeof data === 'string' ? data : JSON.stringify(data ?? null);
  try {
    if (window.RickHost && window.RickHost.post) window.RickHost.post(type, d);
    else if (window.rickPost) window.rickPost(JSON.stringify({ type, data: d }));
  } catch (e) { /* the host went away */ }
}

const theme = { accent: '#38D6FF', bg: '#06090E', text: '#E9F1F8', dim: '#A2B3C3', surface: '#101820' };
const canvas = document.getElementById('c');
const svgHost = document.getElementById('svg');
const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, preserveDrawingBuffer: true });
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(40, 1, 0.05, 500);
const controls = new OrbitControls(camera, canvas);
controls.enableDamping = true;
controls.dampingFactor = 0.08;
// The glow's buffers get 4x antialiasing too (without it every edge is jagged); WebGL 1 has none.
const composer = new EffectComposer(renderer, new THREE.WebGLRenderTarget(1, 1, { type: THREE.HalfFloatType, samples: renderer.capabilities.isWebGL2 ? 4 : 0 }));
const bloom = new UnrealBloomPass(new THREE.Vector2(256, 256), 0.6, 0.45, 0.6);
composer.addPass(new RenderPass(scene, camera));
composer.addPass(bloom);
composer.addPass(new OutputPass());

// Soft studio light reflected by every surface (generated here, nothing is loaded).
const pmrem = new THREE.PMREMGenerator(renderer);
const room = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
pmrem.dispose();
let wantGlow = false;

let root = new THREE.Group();
scene.add(root);
let lights = new THREE.Group();
scene.add(lights);
let current = null;
let movers = [];      // { obj, orbit, around, turn, label, offset }
let labelSprites = [];
let spin = 0;
let animate = true;
let dirty = true;
let frames = 0, fpsT = performance.now(), fps = 60, busy = 0, lastDrawn = 0;

controls.addEventListener('change', () => { dirty = true; });
let framing = null, touched = false;
controls.addEventListener('start', () => { touched = true; });

// Some phones' WebViews draw nothing through the glow (its half-float buffers) or nothing at all, with no
// error: the screen just stays empty. One look at a test picture tells: glow off, or the app's own sketch.
let useComposer = true, checked = false;
function renderFrame() {
  if (useComposer && wantGlow) composer.render(); else renderer.render(scene, camera);
  // Labels on top, crisp: a second pass over layer 1 only, without the background.
  if (!labelSprites.length) return;
  declutter();
  const bg = scene.background;
  scene.background = null; camera.layers.set(1); renderer.autoClear = false;
  try { renderer.render(scene, camera); } finally { renderer.autoClear = true; camera.layers.set(0); scene.background = bg; }
}
function selfTest() {
  const gl = renderer.getContext();
  const w = gl.drawingBufferWidth, h = gl.drawingBufferHeight;
  if (w < 8 || h < 8 || checked) return;
  checked = true;
  const test = new THREE.Scene();
  const cam = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 2);
  const quad = new THREE.Mesh(new THREE.PlaneGeometry(2, 2), new THREE.MeshBasicMaterial({ color: 0xff8800 }));
  quad.position.z = -1;
  test.add(quad);
  const px = new Uint8Array(4);
  const orange = () => { gl.readPixels(w >> 1, h >> 1, 1, 1, gl.RGBA, gl.UNSIGNED_BYTE, px); return px[0] > 120 && px[2] < 120; };
  let direct = false, glow = false;
  try {
    renderer.render(test, cam); direct = orange();
    const pass = composer.passes[0], keep = [pass.scene, pass.camera];
    pass.scene = test; pass.camera = cam;
    try { composer.render(); glow = orange(); } finally { [pass.scene, pass.camera] = keep; }
  } catch (e) { /* counted as not drawn */ }
  quad.geometry.dispose(); quad.material.dispose();
  if (!direct) { post('error', 'webgl-blank'); return; }
  if (!glow) { useComposer = false; post('notice', 'no-glow'); }
  dirty = true;
}
canvas.addEventListener('webglcontextlost', e => { e.preventDefault(); post('error', 'webgl-lost'); });
canvas.addEventListener('webglcontextrestored', () => { if (current) window.Studio.load(current); });

// D67: on Android the app shows the frames itself (some phones' WebViews never show WebGL on screen,
// though the page draws). Then the page draws at the size the app asks for, whatever its own layout says.
let mirror = false, mirrorW = 0, mirrorH = 0;
function view() { return mirror ? [mirrorW, mirrorH] : [window.innerWidth, window.innerHeight]; }

function resize() {
  const [w, h] = view();
  renderer.setSize(w, h, false);
  composer.setSize(w, h);
  selfTest();
  camera.aspect = w / Math.max(1, h);
  camera.updateProjectionMatrix();
  // A drawing framed for one shape of view is framed again for the new one (D68: on the phone the first
  // frame comes after loading, and a solar system framed for a square was cut off in a tall view).
  if (framing && !touched && current && current.mode === '3d') { frame3d(framing.pts, framing.target, framing.dir); controls.update(); }
  dirty = true;
  if (current && current.mode !== '3d') draw2d(current);
}
window.addEventListener('resize', resize);

function v3(a, d = 0) { return new THREE.Vector3(a?.[0] ?? d, a?.[1] ?? d, a?.[2] ?? d); }
const DEG = Math.PI / 180;

function glowTexture(color) {
  const c = document.createElement('canvas'); c.width = c.height = 128;
  const g = c.getContext('2d');
  const grd = g.createRadialGradient(64, 64, 0, 64, 64, 64);
  const col = new THREE.Color(color);
  const rgb = `${Math.round(col.r * 255)},${Math.round(col.g * 255)},${Math.round(col.b * 255)}`;
  grd.addColorStop(0, `rgba(${rgb},1)`); grd.addColorStop(0.3, `rgba(${rgb},.45)`); grd.addColorStop(1, `rgba(${rgb},0)`);
  g.fillStyle = grd; g.fillRect(0, 0, 128, 128);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
}

const LABEL_HEIGHT = 0.036; // of the view's height

// Labels that would cover one another: the nearer one stays, the others wait until there is room
// (turning the view, or zooming in). Checked on screen, every frame.
const lp = new THREE.Vector3();
function declutter() {
  root.updateMatrixWorld();
  const t = Math.tan(camera.fov * DEG / 2), placed = [];
  const items = labelSprites.map(s => { s.getWorldPosition(lp); const d = lp.distanceToSquared(camera.position); lp.project(camera); return { s, x: lp.x, y: lp.y, z: lp.z, d }; })
    .sort((a, b) => a.d - b.d);
  for (const it of items) {
    const hw = it.s.scale.x / 2 / (t * camera.aspect), hh = it.s.scale.y / 2 / t;
    const free = it.z < 1 && !placed.some(p => Math.abs(p.x - it.x) < p.hw + hw && Math.abs(p.y - it.y) < p.hh + hh);
    it.s.visible = free;
    if (free) placed.push({ x: it.x, y: it.y, hw, hh });
  }
}
function labelSprite(text, size = 28, scale = 1) {
  const c = document.createElement('canvas'); const g = c.getContext('2d');
  const font = `600 ${size}px Inter, Roboto, "Segoe UI", sans-serif`;
  g.font = font; const w = Math.ceil(g.measureText(text).width) + size;
  c.width = w; c.height = Math.ceil(size * 1.7);
  g.font = font;
  g.fillStyle = 'rgba(8,14,22,.74)'; g.beginPath(); g.roundRect(0, 0, c.width, c.height, c.height / 2); g.fill();
  g.fillStyle = '#E3F2FA'; g.textBaseline = 'middle'; g.fillText(text, size / 2, c.height / 2 + 1);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace;
  // The same size on screen however far it is (a planet's name in a whole solar system stays readable),
  // and drawn after the glow (D68: glowing labels were a blur).
  const s = new THREE.Sprite(new THREE.SpriteMaterial({ map: t, depthTest: false, transparent: true, sizeAttenuation: false, toneMapped: false }));
  const k = LABEL_HEIGHT * Math.tan(camera.fov * Math.PI / 360) * 2 * scale / c.height;
  s.scale.set(c.width * k, c.height * k, 1); s.renderOrder = 10;
  s.layers.set(1);
  return s;
}

// D64: a drawing's traced outline raised as a solid, and a photo as a relief.
const LEVELS = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz';

function outlinePath(p, path) {
  for (let i = 0; i + 1 < p.length; i += 2) i ? path.lineTo(p[i], p[i + 1]) : path.moveTo(p[i], p[i + 1]);
  return path;
}

function extrudeGeometry(o) {
  const shape = outlinePath(o.points || [], new THREE.Shape());
  for (const h of o.holes || []) shape.holes.push(outlinePath(h, new THREE.Path()));
  const depth = o.size?.[0] ?? 0.5;
  const bevel = Math.min(depth * 0.2, 0.05);
  const g = new THREE.ExtrudeGeometry(shape, { depth, bevelEnabled: true, bevelThickness: bevel, bevelSize: bevel, bevelSegments: 2, curveSegments: 4 });
  g.translate(0, 0, -depth / 2);
  return g;
}

function reliefGeometry(o) {
  const cols = o.cols, hs = o.heights || '', rows = Math.floor(hs.length / cols);
  const W = o.size?.[0] ?? 10, top = o.size?.[1] ?? 1.5;
  const D = W * (rows - 1) / Math.max(1, cols - 1);
  // Row 0 of the picture (its top) is the far edge.
  const g = new THREE.PlaneGeometry(W, D, cols - 1, rows - 1);
  g.rotateX(-Math.PI / 2);
  const pos = g.attributes.position;
  const colors = o.tints ? new Float32Array(pos.count * 3) : null;
  const c = new THREE.Color();
  // The 62 steps of the height alphabet would show as rings: two light passes of smoothing, never
  // across a cut edge (a cut cell keeps 0 and is not mixed into its neighbours).
  let lift = Array.from(hs, ch => Math.max(0, LEVELS.indexOf(ch)) / (LEVELS.length - 1));
  for (let pass = 0; pass < 2; pass++) {
    const next = lift.slice();
    for (let y = 0; y < rows; y++) for (let x = 0; x < cols; x++) {
      const i = y * cols + x;
      if (o.cut && lift[i] === 0) continue;
      let sum = 0, n = 0;
      for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) {
        const xx = x + dx, yy = y + dy;
        if (xx < 0 || yy < 0 || xx >= cols || yy >= rows) continue;
        const v = lift[yy * cols + xx];
        if (o.cut && v === 0) continue;
        sum += v; n++;
      }
      next[i] = sum / n;
    }
    lift = next;
  }
  for (let i = 0; i < pos.count; i++) {
    pos.setY(i, lift[i] * top);
    if (colors) { c.set('#' + o.tints.substr(i * 6, 6)); colors.set([c.r, c.g, c.b], i * 3); }
  }
  if (colors) g.setAttribute('color', new THREE.BufferAttribute(colors, 3));
  if (o.cut) {
    // D65: a photo's subject on its own: cells of level 0 (the background) are left out, and so are
    // the steep walls where the depth jumps, which would otherwise stretch like a rubber sheet.
    const lv = Array.from(hs, ch => Math.max(0, LEVELS.indexOf(ch)));
    const steep = (LEVELS.length - 1) * 0.3;
    const src = g.index.array, keep = [];
    for (let t = 0; t < src.length; t += 3) {
      const a = lv[src[t]], b = lv[src[t + 1]], d = lv[src[t + 2]];
      if (!a || !b || !d) continue;
      if (Math.max(a, b, d) - Math.min(a, b, d) > steep) continue;
      keep.push(src[t], src[t + 1], src[t + 2]);
    }
    // The outline follows the grid's cells, so it is a staircase: its points are pulled towards their
    // neighbours along the edge a few times, which rounds it (D68).
    const used = new Uint8Array(pos.count);
    for (const v of keep) used[v] = 1;
    const edge = [];
    for (let i = 0; i < pos.count; i++) {
      if (!used[i]) continue;
      const x = i % cols, y = (i / cols) | 0;
      let out = false;
      for (let dy = -1; dy <= 1 && !out; dy++) for (let dx = -1; dx <= 1; dx++) {
        const xx = x + dx, yy = y + dy;
        if (xx < 0 || yy < 0 || xx >= cols || yy >= rows || !used[yy * cols + xx]) { out = true; break; }
      }
      if (out) edge.push(i);
    }
    const onEdge = new Uint8Array(pos.count);
    for (const i of edge) onEdge[i] = 1;
    for (let pass = 0; pass < 4; pass++) {
      const moved = edge.map(i => {
        const x = i % cols, y = (i / cols) | 0;
        let sx = 0, sz = 0, n = 0;
        for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) {
          const xx = x + dx, yy = y + dy, j = yy * cols + xx;
          if (xx < 0 || yy < 0 || xx >= cols || yy >= rows || !onEdge[j]) continue;
          sx += pos.getX(j); sz += pos.getZ(j); n++;
        }
        return [sx / n, sz / n];
      });
      edge.forEach((i, k) => { pos.setX(i, (pos.getX(i) + moved[k][0]) / 2); pos.setZ(i, (pos.getZ(i) + moved[k][1]) / 2); });
    }
    // Only the points still in use: the view frames the subject, and an exported GLB carries no hidden cells.
    const map = new Map(), at = [], col = [];
    const index = keep.map(v => {
      if (!map.has(v)) {
        map.set(v, map.size);
        at.push(pos.getX(v), pos.getY(v), pos.getZ(v));
        if (colors) col.push(colors[v * 3], colors[v * 3 + 1], colors[v * 3 + 2]);
      }
      return map.get(v);
    });
    const cut = new THREE.BufferGeometry();
    cut.setAttribute('position', new THREE.Float32BufferAttribute(at, 3));
    if (colors) cut.setAttribute('color', new THREE.Float32BufferAttribute(col, 3));
    cut.setIndex(index);
    g.dispose();
    cut.computeVertexNormals();
    return cut;
  }
  g.computeVertexNormals();
  return g;
}

function geometry(o) {
  const s = o.size || [1];
  const a = s[0] ?? 1, b = s[1] ?? a, c = s[2] ?? a;
  switch (o.shape) {
    case 'box': return s.length >= 3 ? new THREE.BoxGeometry(a, b, c) : new THREE.BoxGeometry(a, a, a);
    case 'cylinder': return new THREE.CylinderGeometry(a, a, s[1] ?? a * 2, o.flat ? 10 : 40);
    case 'cone': return new THREE.ConeGeometry(a, s[1] ?? a * 2, o.flat ? 8 : 40);
    case 'pyramid': return new THREE.ConeGeometry(a, s[1] ?? a, 4);
    case 'capsule': return new THREE.CapsuleGeometry(a, Math.max(0.01, (s[1] ?? a * 3) - 2 * a), 8, 24);
    case 'torus': return new THREE.TorusGeometry(a, s[1] ?? a * 0.3, 24, 64);
    case 'ring': return new THREE.RingGeometry(s[1] ?? a * 0.6, a, 96);
    case 'plane': return new THREE.PlaneGeometry(a, s[1] ?? a);
    case 'gem': return new THREE.OctahedronGeometry(a, 0);
    case 'extrude': return extrudeGeometry(o);
    case 'relief': return reliefGeometry(o);
    default: return new THREE.SphereGeometry(a, o.flat ? 10 : 48, o.flat ? 8 : 32);
  }
}

// One texture shared by the six faces. Text is painted as data, never parsed as markup.
function packaging(o, label) {
  const map = new THREE.CanvasTexture(packArt(o.color, label));
  map.colorSpace = THREE.SRGBColorSpace;
  return new THREE.MeshStandardMaterial({ map, roughness: .62 });
}
let artwork = {}, imageEpoch = 0;
function fitImage(g, image, x, y, w, h, cover = false) {
  if (!image) return;
  const scale = (cover ? Math.max : Math.min)(w / image.width, h / image.height);
  const a = image.width * scale, b = image.height * scale;
  g.save(); g.beginPath(); g.rect(x,y,w,h); g.clip();
  g.drawImage(image,x+(w-a)/2,y+(h-b)/2,a,b); g.restore();
}
function packArt(color, label) {
  const c = document.createElement('canvas');
  c.width = 576; c.height = 800;
  const g = c.getContext('2d');
  g.fillStyle = color; g.fillRect(0, 0, 576, 800);
  const dark = new THREE.Color(color);
  g.fillStyle = dark.r * .21 + dark.g * .72 + dark.b * .07 > .46 ? '#152C32' : '#FFF1CF';
  g.strokeStyle = g.fillStyle; g.lineWidth = 3;
  g.strokeRect(28, 28, 520, 744);
  if (artwork.photo || artwork.logo) {
    fitImage(g, artwork.photo, 52, 58, 472, 306);
    fitImage(g, artwork.logo, 68, artwork.photo ? 650 : 90, 440, artwork.photo ? 98 : 252);
  } else {
  g.beginPath(); g.arc(288, 236, 88, 0, Math.PI * 2); g.stroke();
  for (let i = 0; i < 8; ++i) {
    g.save(); g.translate(288, 236); g.rotate(i * Math.PI / 4);
    g.beginPath(); g.ellipse(0, -37, 11, 34, 0, 0, Math.PI * 2); g.fill(); g.restore();
  }
  g.textAlign = 'center';
  }
  g.font = 'bold 86px serif'; g.fillText(label.name, 288, 469, 456);
  g.fillRect(210, 515, 156, 3);
  g.font = '38px sans-serif'; g.fillText(label.line, 288, 604, 452);
  return c;
}

// Both the contact sheet and the single PNG share one 4:5 layout.
function poster(g, label, color) {
  g.fillStyle = '#F6F0E3'; g.fillRect(0, 0, 1080, 1350);
  fitImage(g, artwork.bg, 0, 0, 1080, 1350, true);
  if (artwork.bg) { g.fillStyle = '#fff9efdc'; g.fillRect(0,0,1080,380); }
  g.fillStyle = color;
  g.beginPath(); g.arc(540, 855, 437, Math.PI, 2 * Math.PI);
  g.lineTo(977, 1350); g.lineTo(103, 1350); g.fill();
  g.fillStyle = '#F6F0E3'; g.globalAlpha = .18;
  g.fillRect(103, 418, 874, 932); g.globalAlpha = 1;
  g.fillStyle = color; g.textAlign = 'center';
  g.font = 'bold 122px serif'; g.fillText(label.name, 540, 195, 928);
  g.font = '48px sans-serif'; g.fillText(label.line, 540, 286, 920);
  g.fillRect(440, 346, 200, 4);
  g.fillStyle = '#EDD9B9'; g.fillRect(190, 1160, 700, 190);
  g.fillStyle = '#FFF9EF'; g.beginPath(); g.ellipse(540, 1160, 350, 68, 0, 0, Math.PI * 2); g.fill();
  g.fillStyle = '#29241B44'; g.beginPath(); g.ellipse(562, 1160, 238, 34, 0, 0, Math.PI * 2); g.fill();
  g.save(); g.shadowColor = '#15100855'; g.shadowBlur = 46; g.shadowOffsetX = 22;
  g.drawImage(packArt(color, label), 310, 514, 460, 640); g.restore();
}
function printPoster(colors, proof) {
  if (!current?.packagePrint || !Array.isArray(colors) || colors.length !== (proof ? 4 : 1) ||
      !colors.every(c => /^#[0-9a-f]{6}$/i.test(c))) return;
  const sheet = document.createElement('canvas');
  sheet.width = 1080; sheet.height = 1350;
  const g = sheet.getContext('2d');
  colors.forEach((color, i) => {
    g.save();
    if (proof) { g.translate(i % 2 * 540, Math.floor(i / 2) * 675); g.scale(.5, .5); }
    poster(g, current.packagePrint, color);
    g.restore();
  });
  post(proof ? 'proof' : 'png', sheet.toDataURL('image/png').split(',')[1]);
}

function material(o) {
  const color = new THREE.Color(o.color || theme.accent);
  const glow = o.glow || 0;
  const opacity = o.opacity ?? 1;
  if (glow >= 0.9) return new THREE.MeshBasicMaterial({ color, transparent: opacity < 1, opacity });
  if (o.shape === 'relief') {
    const m = new THREE.MeshStandardMaterial({ color: o.tints ? 0xffffff : color, vertexColors: !!o.tints, roughness: 0.82, metalness: 0, side: THREE.DoubleSide });
    // A photo keeps its own colours (D65): part of each cell's colour shines by itself, the light adds the shape.
    if (o.tints) m.onBeforeCompile = sh => {
      sh.fragmentShader = sh.fragmentShader.replace('#include <emissivemap_fragment>', '#include <emissivemap_fragment>\n\ttotalEmissiveRadiance += vColor.rgb * 0.45;');
    };
    return m;
  }
  // At night whatever glows a little is a lit window or lamp: warm light.
  const lit = lightMode === 'night' && glow > 0;
  return new THREE.MeshStandardMaterial({
    color, roughness: o.flat ? 0.85 : 0.5, metalness: o.metal || 0, flatShading: !!o.flat,
    emissive: lit ? new THREE.Color('#FFC46B') : color, emissiveIntensity: lit ? 2.4 : glow * 0.9, transparent: opacity < 1, opacity,
    side: (o.shape === 'ring' || o.shape === 'plane') ? THREE.DoubleSide : THREE.FrontSide,
  });
}

function radiusOf(o) {
  const s = o.size || [1];
  if (o.shape === 'extrude') { let m = 0; const p = o.points || []; for (let i = 0; i + 1 < p.length; i += 2) m = Math.max(m, Math.hypot(p[i], p[i + 1])); return m; }
  if (o.shape === 'relief') return (s[0] ?? 10) / 2;
  return o.shape === 'box' && s.length >= 3 ? Math.max(s[1], s[0]) / 2 : (s[0] ?? 1);
}

// A floor that fades out at its edge instead of ending in a hard square.
let fadeTex = null;
function fadeTexture() {
  if (fadeTex) return fadeTex;
  const c = document.createElement('canvas'); c.width = c.height = 256;
  const g = c.getContext('2d'), grd = g.createRadialGradient(128, 128, 0, 128, 128, 128);
  grd.addColorStop(0, '#fff'); grd.addColorStop(0.55, '#fff'); grd.addColorStop(1, '#000');
  g.fillStyle = grd; g.fillRect(0, 0, 256, 256);
  return (fadeTex = new THREE.CanvasTexture(c));
}

// A gentle top-to-bottom gradient behind non-space scenes.
function backdrop(bg) {
  const c = document.createElement('canvas'); c.width = 4; c.height = 256;
  const g = c.getContext('2d'), grd = g.createLinearGradient(0, 0, 0, 256);
  const top = new THREE.Color(bg).lerp(new THREE.Color('#3A5066'), 0.22), bottom = new THREE.Color(bg).multiplyScalar(0.7);
  grd.addColorStop(0, '#' + top.getHexString()); grd.addColorStop(1, '#' + bottom.getHexString());
  g.fillStyle = grd; g.fillRect(0, 0, 4, 256);
  const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; return t;
}

let lightMode = 'studio';
function build3d(sc) {
  const L = sc.light || 'studio';
  lightMode = L;
  const bg = sc.bg || (L === 'space' ? theme.bg : L === 'night' ? '#070C16' : L === 'day' ? '#0E1822' : '#0B1118');
  if (scene.background?.isTexture) scene.background.dispose();
  scene.background = L === 'space' || sc.bg ? new THREE.Color(bg) : backdrop(bg);
  scene.environment = room;
  scene.environmentIntensity = L === 'space' ? 0.12 : L === 'night' ? 0.06 : 0.3;
  wantGlow = L === 'space' || L === 'night' || (sc.objects || []).some(o => (o.glow || 0) >= 0.5);
  bloom.strength = L === 'space' ? 0.85 : L === 'night' ? 0.7 : 0.28;
  bloom.threshold = L === 'space' ? 0.5 : L === 'night' ? 0.6 : 0.85;
  bloom.radius = 0.45;

  const glowSun = (sc.objects || []).find(o => (o.glow || 0) >= 0.9 && o.shape === 'sphere' && radiusOf(o) > 0.5);
  if (L === 'space') {
    lights.add(new THREE.AmbientLight(0x6f86a6, 0.45));
    const key = glowSun ? new THREE.PointLight(0xfff1d6, 60, 0, 1.2) : new THREE.DirectionalLight(0xffffff, 2.2);
    key.position.copy(glowSun ? v3(glowSun.pos) : new THREE.Vector3(4, 6, 8));
    lights.add(key);
    const rim = new THREE.DirectionalLight(0x9d7cff, 1.0); rim.position.set(-6, -2, -4); lights.add(rim);
  } else if (L === 'night') {
    // Moonlight: dim and blue, with soft shadows; lit windows glow warm.
    lights.add(new THREE.HemisphereLight(0x5a6f9c, 0x0a0d14, 0.35));
    const moon = new THREE.DirectionalLight(0xa9c4ff, 0.9);
    moon.position.set(-6, 10, 4); moon.castShadow = true; moon.shadow.mapSize.set(2048, 2048); moon.shadow.bias = -0.0005;
    lights.add(moon);
  } else {
    lights.add(new THREE.HemisphereLight(L === 'day' ? 0xbfe3ff : 0xcfe0f0, 0x1b2430, L === 'day' ? 0.7 : 0.55));
    const sun = new THREE.DirectionalLight(0xfff0dc, L === 'day' ? 2.6 : 2.0);
    sun.position.set(6, 10, 4); sun.castShadow = true; sun.shadow.mapSize.set(2048, 2048);
    Object.assign(sun.shadow.camera, { left: -12, right: 12, top: 12, bottom: -12, near: 0.5, far: 60 });
    sun.shadow.bias = -0.0005;
    lights.add(sun);
  }

  for (const o of sc.objects || []) {
    let mesh;
    const pos = v3(o.pos);
    if (o.shape === 'stars') {
      const n = Math.min(4000, Math.round(o.size?.[0] ?? 1000)), R = o.size?.[1] ?? 60;
      const p = new Float32Array(n * 3);
      let seed = 7; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
      for (let i = 0; i < n; i++) { const v = new THREE.Vector3(rnd() - .5, rnd() - .5, rnd() - .5).normalize().multiplyScalar(R * (0.7 + rnd() * 0.5)); p.set([v.x, v.y, v.z], i * 3); }
      const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.BufferAttribute(p, 3));
      mesh = new THREE.Points(g, new THREE.PointsMaterial({ color: o.color || '#ffffff', size: R / 650, transparent: true, opacity: 0.75 }));
    } else if (o.shape === 'circle') {
      const r = o.size?.[0] ?? 1;
      const w = Math.max(0.005, r * 0.0022);
      mesh = new THREE.Mesh(new THREE.RingGeometry(r - w, r + w, 256), new THREE.MeshBasicMaterial({ color: o.color || theme.accent, transparent: true, opacity: o.opacity ?? 0.3, side: THREE.DoubleSide }));
      mesh.rotation.x = -Math.PI / 2;
      mesh.position.copy(pos);
    } else if (o.shape === 'line') {
      const g = new THREE.BufferGeometry().setFromPoints([pos, v3(o.to)]);
      mesh = new THREE.Line(g, new THREE.LineBasicMaterial({ color: o.color || theme.accent, transparent: true, opacity: o.opacity ?? 1 }));
    } else if (o.shape === 'tube') {
      const a = pos, b = v3(o.to);
      const len = a.distanceTo(b);
      mesh = new THREE.Mesh(new THREE.CylinderGeometry(o.size?.[0] ?? 0.05, o.size?.[0] ?? 0.05, Math.max(len, 0.001), 16), material(o));
      mesh.position.copy(a.clone().add(b).multiplyScalar(0.5));
      if (len > 0) mesh.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), b.clone().sub(a).normalize());
    } else if (o.shape === 'text') {
      if (sc.labels !== false && o.label) {
        const l = labelSprite(o.label, 30, (o.size?.[0] ?? 0.5) * 2.2); l.position.copy(pos); root.add(l); labelSprites.push(l);
      }
      continue;
    } else {
      const printed = sc.packagePrint && o.shape === 'box' && o.id === 'product-box';
      mesh = new THREE.Mesh(geometry(o), printed ? packaging(o, sc.packagePrint) : material(o));
      mesh.position.copy(pos);
      if (o.shape === 'plane') {
        mesh.rotation.x = -Math.PI / 2;
        if (!o.opacity && (o.id === 'zemin' || o.group === 'Zemin')) { mesh.material.alphaMap = fadeTexture(); mesh.material.transparent = true; mesh.material.depthWrite = false; }
      }
      if (o.rot) mesh.rotation.set((o.rot[0] || 0) * DEG + (o.shape === 'plane' ? -Math.PI / 2 : 0), (o.rot[1] || 0) * DEG, (o.rot[2] || 0) * DEG);
      if (o.shape === 'ring' && !o.rot) mesh.rotation.x = -Math.PI / 2;
      mesh.castShadow = L !== 'space' && o.shape !== 'plane';
      mesh.receiveShadow = L !== 'space';
      if ((o.glow || 0) >= 0.9 && o.shape === 'sphere') {
        const halo = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTexture(o.color), blending: THREE.AdditiveBlending, depthWrite: false, transparent: true, opacity: 0.85 }));
        const r = radiusOf(o) * 5.2; halo.scale.set(r, r, 1); mesh.add(halo);
      }
    }
    mesh.name = o.id || '';
    mesh.userData.guide = o.shape === 'plane' || o.shape === 'circle';
    mesh.userData.group = o.group || 'Nesneler';
    root.add(mesh);
    let label = null;
    if (sc.labels !== false && o.label) {
      label = labelSprite(o.label);
      label.position.copy(mesh.position).add(new THREE.Vector3(0, radiusOf(o) + 0.3, 0));
      root.add(label); labelSprites.push(label);
    }
    if ((o.orbit || 0) !== 0 || (o.turn || 0) !== 0) {
      movers.push({ obj: mesh, orbit: (o.orbit || 0) * DEG, around: v3(o.orbitAround), turn: (o.turn || 0) * DEG, label, lift: radiusOf(o) + 0.3 });
    }
  }

  // Camera: as given, or framed around everything; never so close that something is cut off.
  const box = new THREE.Box3();
  root.updateMatrixWorld(true);
  root.traverse(o => { if (o.isMesh && o.geometry && !o.userData.guide) { o.geometry.computeBoundingBox(); box.union(o.geometry.boundingBox.clone().applyMatrix4(o.matrixWorld)); } });
  const sphere = box.isEmpty() ? new THREE.Sphere(new THREE.Vector3(), 3) : box.getBoundingSphere(new THREE.Sphere());
  const target = sc.target ? v3(sc.target) : sphere.center.clone();
  const r = Math.max(sphere.radius + sphere.center.distanceTo(target) * 0.5, 0.5);
  if (sc.camera) camera.position.copy(v3(sc.camera));
  else camera.position.copy(target).add(new THREE.Vector3(0, r * 0.65, r * 2.4));
  // Then moved along its line of sight until the whole drawing just fits (with a margin): never cut off,
  // never a small thing in a big empty frame.
  const off = camera.position.clone().sub(target);
  if (off.lengthSq() < 1e-6) off.set(0, 0, 1);
  framing = { pts: framePoints(box, target), target: target.clone(), dir: off.normalize().clone() };
  touched = false;
  frame3d(framing.pts, framing.target, framing.dir);
  controls.target.copy(target);
  // The sun's shadow covers the drawing, however big it is.
  const sun = lights.children.find(l => l.isDirectionalLight && l.castShadow);
  if (sun) {
    const e = Math.max(4, sphere.radius * 1.3);
    Object.assign(sun.shadow.camera, { left: -e, right: e, top: e, bottom: -e, near: 0.5, far: sphere.radius * 4 + 40 });
    sun.position.copy(sphere.center).add(new THREE.Vector3(0.45, 0.75, 0.3).multiplyScalar(sphere.radius * 1.6 + 6));
    sun.target.position.copy(sphere.center); lights.add(sun.target);
    sun.shadow.camera.updateProjectionMatrix();
  }
  controls.maxDistance = r * 12 + 20;
  controls.minDistance = 0.2;
  controls.update();
  spin = (sc.spin || 0) * Math.PI * 2 / 60;
  animate = sc.animate !== false;
  turntable = sc.packagePrint && spin > 0 ? { phase: 0, at: performance.now(), playing: animate, sent: -1 } : null;
  if (turntable && artwork.bg) {
    if (scene.background?.isTexture) scene.background.dispose();
    scene.background = new THREE.Texture(artwork.bg);
    scene.background.colorSpace = THREE.SRGBColorSpace;
    scene.background.needsUpdate = true;
  }
  if (turntable) showTurn(true);
}

// The points the view must hold: the drawing's own vertices (a box's corners would leave a round
// garden small in a big empty frame) and its labels.
function framePoints(box, target) {
  const pts = [], v = new THREE.Vector3();
  root.traverse(o => {
    if (o.isSprite && o.parent === root) {
      if (!o.layers.isEnabled(1)) return;
      // A label is the same size on screen at any distance: it is kept in view by its own half size.
      const p = o.position.clone(); p.label = [o.scale.x / 2, o.scale.y / 2]; pts.push(p); return;
    }
    // Orbits count (what moves along them must stay in view); a floor does not.
    if (!o.isMesh || !o.geometry || o.geometry.type === 'PlaneGeometry') return;
    const pos = o.geometry.attributes.position, stride = Math.max(1, Math.floor(pos.count / 600));
    for (let i = 0; i < pos.count; i += stride) pts.push(v.fromBufferAttribute(pos, i).applyMatrix4(o.matrixWorld).clone());
  });
  if (!pts.length) {
    const b = box.isEmpty() ? new THREE.Box3().setFromCenterAndSize(target, new THREE.Vector3(6, 6, 6)) : box;
    for (let i = 0; i < 8; i++) pts.push(new THREE.Vector3(i & 1 ? b.max.x : b.min.x, i & 2 ? b.max.y : b.min.y, i & 4 ? b.max.z : b.min.z));
  }
  return pts;
}

function frame3d(corners, target, dir) {
  const fits = d => {
    camera.position.copy(target).addScaledVector(dir, d);
    camera.lookAt(target); camera.updateMatrixWorld(); camera.updateProjectionMatrix();
    const v = new THREE.Vector3();
    const t = Math.tan(camera.fov * DEG / 2);
    return corners.every(c => {
      v.copy(c).project(camera);
      const hx = c.label ? c.label[0] / (t * camera.aspect) : 0, hy = c.label ? c.label[1] / t : 0;
      return v.z < 1 && Math.abs(v.x) + hx < (c.label ? 0.97 : 0.86) && Math.abs(v.y) + hy < (c.label ? 0.94 : 0.8);
    });
  };
  let lo = 0.3, hi = 4;
  while (!fits(hi) && hi < 5000) hi *= 2;
  for (let i = 0; i < 24; i++) { const m = (lo + hi) / 2; if (fits(m)) hi = m; else lo = m; }
  camera.position.copy(target).addScaledVector(dir, hi);
}

function clear() {
  scene.remove(root); scene.remove(lights);
  root.traverse(o => { o.geometry?.dispose?.(); const m = o.material; (Array.isArray(m) ? m : m ? [m] : []).forEach(x => { x.map?.dispose?.(); x.dispose?.(); }); });
  root = new THREE.Group(); lights = new THREE.Group();
  scene.add(root); scene.add(lights);
  movers = []; labelSprites = [];
}

// ── 2D: diagrams and charts as SVG ──────────────────────────────────────────────────────────────
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

function draw2d(sc) {
  // Laid out on a virtual canvas and scaled to fit; on a tall phone screen a diagram is turned so
  // that it reads top to bottom.
  const [vw, vh] = view();
  const portrait = vh > vw * 1.1;
  // On a phone the virtual canvas is small, so that the text comes out at a readable size (D68: the gallery
  // showed 9 px words on a phone).
  const W = portrait ? 420 : 1000, H = portrait ? 760 : 620;
  let svg = '';
  if (sc.mode === 'diagram') {
    const nodes = sc.nodes || [];
    const pad = portrait ? 44 : 80, bh = 54;
    const at = n => {
      const x = portrait ? n.y : n.x, y = portrait ? n.x : n.y;
      return { x: pad + 30 + (x / 100) * (W - 2 * pad - 60), y: pad + (y / 100) * (H - 2 * pad) };
    };
    // Boxes as wide as the closest neighbours on the same row allow.
    let gap = 1e9;
    for (const a of nodes) for (const b of nodes) if (a !== b) { const p = at(a), q = at(b); if (Math.abs(p.y - q.y) < bh * 1.4) gap = Math.min(gap, Math.abs(p.x - q.x)); }
    const bw = Math.max(72, Math.min(220, gap - 12));
    // Words on up to three lines; narrow boxes take a smaller letter.
    const lines = (t) => {
      const max = Math.max(6, Math.floor(bw / (bw < 110 ? 7.6 : 9.5)));
      const words = String(t).split(' '), out = [];
      while (words.length && out.length < 3) {
        let a = '';
        while (words.length && (a + ' ' + words[0]).trim().length <= max) a = (a + ' ' + words.shift()).trim();
        if (!a) { const w = words.shift(); a = w.length > max ? w.slice(0, max - 1) + '…' : w; }
        out.push(a);
      }
      if (words.length) out[out.length - 1] = out[out.length - 1].slice(0, max - 1) + '…';
      return out;
    };
    const byId = Object.fromEntries(nodes.map(n => [n.id, n]));
    const edges = (sc.edges || []).map(e => {
      const a = byId[e.from], b = byId[e.to]; if (!a || !b) return '';
      const p = at(a), q = at(b);
      const dx = q.x - p.x, dy = q.y - p.y;
      const horiz = Math.abs(dx) * bh > Math.abs(dy) * bw;
      const sx = p.x + (horiz ? Math.sign(dx) * bw / 2 : 0), sy = p.y + (horiz ? 0 : Math.sign(dy) * bh / 2);
      const ex = q.x - (horiz ? Math.sign(dx) * (bw / 2 + 4) : 0), ey = q.y - (horiz ? 0 : Math.sign(dy) * (bh / 2 + 4));
      const mx = (sx + ex) / 2, my = (sy + ey) / 2;
      const d = horiz ? `M${sx} ${sy} C ${mx} ${sy} ${mx} ${ey} ${ex} ${ey}` : `M${sx} ${sy} C ${sx} ${my} ${ex} ${my} ${ex} ${ey}`;
      const t = e.text ? `<text x="${mx + (horiz ? 0 : 10)}" y="${my + (horiz ? -10 : 4)}" fill="${theme.dim}" font-size="14" text-anchor="${horiz ? 'middle' : 'start'}">${esc(e.text)}</text>` : '';
      return `<path d="${d}" stroke="${theme.accent}" stroke-width="2.2" fill="none" marker-end="url(#ar)"/>${t}`;
    }).join('');
    const boxes = nodes.map(n => {
      const p = at(n); const c = n.color || (n.main ? '#3DDC97' : null);
      const fill = c ? hexA(c, 0.14) : theme.surface, stroke = c || 'rgba(150,185,215,.32)';
      const ls = lines(n.text), fs = bw < 110 ? 12 : ls.length > 1 ? 14 : 16;
      const y0 = p.y + fs * 0.36 - (ls.length - 1) * fs * 0.6;
      return `<g><rect x="${p.x - bw / 2}" y="${p.y - bh / 2}" width="${bw}" height="${bh}" rx="13" fill="${fill}" stroke="${stroke}" stroke-width="${c ? 1.8 : 1.2}"/>` +
        `<text fill="${c || theme.text}" font-size="${fs}" font-weight="${c ? 650 : 500}" text-anchor="middle">${ls.map((l, i) => `<tspan x="${p.x}" y="${y0 + i * fs * 1.2}">${esc(l)}</tspan>`).join('')}</text></g>`;
    }).join('');
    svg = `<defs><marker id="ar" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0 0 10 5 0 10z" fill="${theme.accent}"/></marker></defs>${edges}${boxes}`;
  } else {
    const bars = sc.bars || [];
    const max = Math.max(...bars.map(b => Math.abs(b.value)), 1e-9);
    const left = portrait ? 120 : 220, right = portrait ? 78 : 130;
    const row = Math.min(portrait ? 78 : 64, (H - 150) / Math.max(1, bars.length));
    // The bars in the middle of the frame, not stuck to its top.
    const top = Math.max(50, (H - bars.length * row - (sc.source ? 50 : 0)) / 2);
    const unit = sc.unit ? ' ' + esc(sc.unit) : '';
    svg = `<defs><linearGradient id="gb" x1="0" x2="1"><stop offset="0" stop-color="${hexA(theme.accent, 0.45)}"/><stop offset="1" stop-color="${theme.accent}"/></linearGradient></defs>` +
      bars.map((b, i) => {
        const y = top + i * row, w = Math.max(6, Math.abs(b.value) / max * (W - left - right));
        const txt = (b.text || fmt(b.value)) + unit + (b.verified === false ? ' ?' : '');
        return `<text x="${left - 14}" y="${y + row * 0.56}" fill="${theme.dim}" font-size="20" text-anchor="end">${esc(b.label)}</text>` +
          `<rect x="${left}" y="${y + row * 0.16}" width="${w}" height="${row * 0.64}" rx="9" fill="url(#gb)" opacity="${b.verified === false ? 0.45 : 1}"/>` +
          `<text x="${left + w + 10}" y="${y + row * 0.58}" fill="${b.verified === false ? '#FFB547' : theme.text}" font-size="19" font-family="JetBrains Mono, monospace">${esc(txt)}</text>`;
      }).join('') +
      (sc.source ? `<text x="${left}" y="${top + bars.length * row + 40}" fill="${theme.dim}" font-size="16">Kaynak: ${esc(sc.source)}</text>` : '');
  }
  svgHost.innerHTML = `<svg xmlns="http://www.w3.org/2000/svg" width="100%" height="100%" viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMid meet" font-family="Inter, Roboto, 'Segoe UI', sans-serif" style="background:${sc.bg || theme.bg}">${svg}</svg>`;
}

function hexA(hex, a) { const c = new THREE.Color(hex); return `rgba(${Math.round(c.r * 255)},${Math.round(c.g * 255)},${Math.round(c.b * 255)},${a})`; }
function fmt(v) { return Number.isInteger(v) ? v.toLocaleString('tr-TR') : v.toLocaleString('tr-TR', { maximumFractionDigits: 2 }); }

// ── Loop ────────────────────────────────────────────────────────────────────────────────────────
// Product preview has an absolute playhead. Other scenes retain their original integration.
let turntable = null;
function showTurn(force) {
  const t = turntable;
  root.rotation.y = t.phase * t.phase * (3 - 2 * t.phase) * 2 * Math.PI;
  dirty = true;
  const permille = Math.round(t.phase * 1000);
  if (force || Math.abs(permille - t.sent) >= 15) {
    t.sent = permille;
    post('playhead', { permille, playing: t.playing });
  }
}
function advanceTurn(now) {
  const t = turntable;
  if (!t || !t.playing) return;
  t.phase = Math.min(1, t.phase + Math.max(0, now - t.at) * spin / (2000 * Math.PI));
  t.at = now;
  if (t.phase >= 1) t.playing = false;
  showTurn(!t.playing);
}
document.addEventListener('visibilitychange', () => {
  if (turntable) turntable.at = performance.now();
});
let last = performance.now();
const tmp = new THREE.Vector3();
function step() {
  const t = performance.now();
  const dt = Math.min((t - last) / 1000, 0.1);
  last = t;
  if (turntable) advanceTurn(t);
  const moving = !turntable && animate && (movers.length > 0 || spin !== 0);
  if (moving) {
    for (const m of movers) {
      if (m.orbit) { tmp.copy(m.obj.position).sub(m.around).applyAxisAngle(THREE.Object3D.DEFAULT_UP, m.orbit * dt); m.obj.position.copy(m.around).add(tmp); }
      if (m.turn) m.obj.rotation.y += m.turn * dt;
      if (m.label) m.label.position.set(m.obj.position.x, m.obj.position.y + m.lift, m.obj.position.z);
    }
    if (spin) root.rotation.y += spin * dt;
    dirty = true;
  }
  if (controls.update()) dirty = true;
}
function loop() {
  requestAnimationFrame(loop);
  if (mirror || !current || current.mode !== '3d' || document.hidden) return;
  step();
  if (!dirty) return;
  dirty = false;
  selfTest();
  renderFrame();
  // Frames per second while it moves: idle time between redraws does not count.
  const now = performance.now();
  if (now - lastDrawn < 250) { frames++; busy += now - lastDrawn; }
  lastDrawn = now;
  if (frames >= 30 && now - fpsT > 2000) { fps = Math.round(frames * 1000 / busy); frames = 0; busy = 0; fpsT = now; post('stats', { fps, objects: (current.objects || []).length }); }
}

// The diagram / chart (SVG) as pixels: for a PNG, and for the app's frames (D67).
function raster2d(w, h, done, failed) {
  const [vw, vh] = view();
  const svg = svgHost.innerHTML.replace('width="100%" height="100%"', `width="${vw}" height="${vh}"`);
  const img = new Image();
  img.onload = () => {
    const c = document.createElement('canvas'); c.width = w; c.height = h;
    const g = c.getContext('2d'); g.fillStyle = (current && current.bg) || theme.bg; g.fillRect(0, 0, w, h); g.drawImage(img, 0, 0, w, h);
    done(c);
  };
  img.onerror = failed;
  img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
}

// One frame for the app (D67): "same" when nothing changed since the last one, "" when there is
// nothing to show or it failed, else a JPEG (base64). The app asks for the next one when this one arrived,
// so a slow phone gets fewer frames, never a queue.
// The app numbers its requests and says which frame it shows (D105): the answer is posted as 'framed'
// "<request> <frame> <data>", a late answer to an older request is dropped there, and "same" is said only
// when the app really shows the last frame drawn. Otherwise a frame lost on the way (the view changed size
// while it was being made) left the drawing off the screen for good. Without a number: the old 'frame' post.
let sent = false, seq = 0;
function answer(req, data, id = 0) {
  if (req == null) post('frame', data); else post('framed', `${req} ${id} ${data}`);
}
function sendFrame(c, req) {
  const id = ++seq;
  c.toBlob(b => {
    if (!b) { answer(req, ''); return; }
    const r = new FileReader();
    r.onload = () => answer(req, String(r.result).split(',')[1] || '', id);
    r.onerror = () => answer(req, '');
    r.readAsDataURL(b);
  }, 'image/jpeg', 0.9);
}

window.Studio = {
  frame(w, h, req, have) {
    req = req == null ? null : req;
    try {
      w = Math.max(16, Math.round(w)); h = Math.max(16, Math.round(h));
      if (!mirror) { mirror = true; renderer.setPixelRatio(1); }
      if (w !== mirrorW || h !== mirrorH) { mirrorW = w; mirrorH = h; resize(); sent = false; }
      if (!current) { answer(req, ''); return; }
      if (current.mode === '3d') step();
      const shown = req == null ? sent : (seq > 0 && have === seq);
      if (!dirty && shown) { answer(req, 'same'); return; }
      dirty = false; sent = true;
      if (current.mode === '3d') { selfTest(); renderFrame(); sendFrame(canvas, req); }
      else raster2d(w, h, c => sendFrame(c, req), () => answer(req, ''));
    } catch (e) { answer(req, ''); post('error', String(e && e.message || e)); }
  },
  load(json) {
    try {
      const sc = typeof json === 'string' ? JSON.parse(json) : json;
      sc.mode = sc.mode || '3d';
      const before = sc.packagePrint ? turntable : null;
      if (!sc.packagePrint) { artwork = {}; imageEpoch++; }
      turntable = null;
      current = sc;
      clear();
      const is3d = (sc.mode || '3d') === '3d';
      canvas.style.display = is3d ? 'block' : 'none';
      svgHost.style.display = is3d ? 'none' : 'block';
      if (is3d) build3d(sc); else draw2d(sc);
      if (turntable && before) {
        turntable.phase = before.phase;
        turntable.playing = before.playing;
        showTurn(true);
      }
      dirty = true;
      post('loaded', { objects: (sc.objects || []).length, mode: sc.mode || '3d' });
    } catch (e) { post('error', String(e && e.message || e)); }
  },
  theme(json) {
    const t = typeof json === 'string' ? JSON.parse(json) : json;
    Object.assign(theme, t || {});
    document.body.style.background = theme.bg;
    if (current) this.load(current);
  },
  art(kind, data) {
    if (!turntable || !['photo','logo','bg','clear'].includes(kind)) return;
    if (kind === 'clear') { imageEpoch++; artwork = {}; this.load(current); return; }
    if (data.length > 6000000) { post('error','Resim çok büyük'); return; }
    const img = new Image(), epoch = imageEpoch;
    img.onload = () => {
      if (turntable && epoch === imageEpoch) { artwork[kind] = img; this.load(current); }
    };
    img.onerror = () => post('error','Görsel açılamadı');
    img.src = 'data:image/jpeg;base64,' + data;
  },
  clip(id, pos) {
    if (!turntable || !Number.isInteger(id) || !(pos >= 0 && pos <= 1)) return;
    const prev = root.rotation.y;
    try {
      root.rotation.y = pos * pos * (3 - 2 * pos) * Math.PI * 2;
      renderFrame();
      const dst = document.createElement('canvas');
      dst.width = 640; dst.height = 640;
      const g = dst.getContext('2d');
      g.fillStyle = current.bg || theme.bg; g.fillRect(0,0,640,640);
      fitImage(g,canvas,0,0,640,640);
      post('clip', id + ':' + dst.toDataURL('image/jpeg',.91).split(',')[1]);
    } finally { root.rotation.y = prev; dirty = true; }
  },
  poster(json) {
    try {
      const colors = JSON.parse(json);
      printPoster(colors, colors.length === 4);
    } catch (e) { post('error', String(e)); }
  },
  seek(permille, playing) {
    if (!turntable || !Number.isFinite(permille)) return;
    turntable.phase = Math.max(0, Math.min(1000, permille)) / 1000;
    turntable.at = performance.now();
    turntable.playing = !!playing;
    showTurn(true);
  },
  resetView() { if (current) this.load(current); },
  // D106: on Android the app takes the touches over the frames it shows and passes them here (the WebView
  // underneath did not get them on every phone). [fx], [fy]: a finger's move as a share of the view's height
  // (turns as OrbitControls would); [zoom] > 1 brings the drawing closer; [px], [py]: two fingers' move (pans).
  touch(fx, fy, zoom, px, py) {
    if (!current || current.mode !== '3d') return;
    const target = controls.target;
    const off = new THREE.Vector3().copy(camera.position).sub(target);
    const s = new THREE.Spherical().setFromVector3(off);
    s.theta -= 2 * Math.PI * (fx || 0);
    s.phi = Math.min(Math.max(s.phi - 2 * Math.PI * (fy || 0), Math.max(0.01, controls.minPolarAngle)), Math.min(Math.PI - 0.01, controls.maxPolarAngle));
    if (zoom > 0) s.radius = Math.min(Math.max(s.radius / zoom, controls.minDistance), controls.maxDistance);
    if (px || py) {
      // As far as the finger moved, at the distance of the target (OrbitControls' perspective pan).
      const span = 2 * s.radius * Math.tan(THREE.MathUtils.degToRad(camera.fov / 2));
      const right = new THREE.Vector3().setFromMatrixColumn(camera.matrix, 0);
      const up = new THREE.Vector3().setFromMatrixColumn(camera.matrix, 1);
      target.addScaledVector(right, -(px || 0) * span).addScaledVector(up, (py || 0) * span);
    }
    camera.position.copy(target).add(off.setFromSpherical(s));
    camera.lookAt(target);
    touched = true;
    controls.update();
    dirty = true;
  },
  exportPng() {
    try {
      if (!current || current.mode === '3d') { renderFrame(); post('png', canvas.toDataURL('image/png').split(',')[1]); return; }
      const [w, h] = view();
      raster2d(w * 2, h * 2, c => post('png', c.toDataURL('image/png').split(',')[1]), () => post('error', 'png'));
    } catch (e) { post('error', String(e)); }
  },
  exportGlb() {
    if (!current || current.mode !== '3d') { post('error', 'glb-2d'); return; }
    new GLTFExporter().parse(root, (buf) => {
      const bytes = new Uint8Array(buf); let s = '';
      for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
      post('glb', btoa(s));
    }, (e) => post('error', String(e)), { binary: true, onlyVisible: true });
  },
};

resize();
loop();
post('ready', { three: THREE.REVISION });
