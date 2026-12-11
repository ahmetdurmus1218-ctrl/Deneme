// Studio quality gallery (D68). Renders every scene written by StudioGalleryTest exactly the way the phone
// shows it (window.Studio.frame, the app's own frames, D67), checks each picture, compares it with the
// approved picture and writes a gallery for review:
//
//   node tools/studio-gallery.cjs <scenes dir> <out dir> [--approve id,id|all] [--check]
//
// Checks per picture: no page error; not blank; the drawing fills the frame; the phone's frame matches a
// direct render; and the picture is the approved one (or it waits for approval). --check exits 1 on a failed
// check and 2 when a picture changed and was not approved yet (a release waits for both). --approve records
// the current pictures (only ones that pass the checks) as approved, after the owner said yes to the gallery.
'use strict';
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { chromium } = require('playwright');

const ROOT = path.resolve(__dirname, '..');
const PAGE = 'file://' + path.join(ROOT, 'assets/studio/studio.html');
const APPROVED = path.join(ROOT, 'tools/studio-gallery/approved');
const W = 540, H = 960;          // a phone's Studio canvas, portrait
const SMALL_W = 54, SMALL_H = 96; // the size pictures are compared at

const args = process.argv.slice(2);
const [scenesDir, outDir] = args.filter(a => !a.startsWith('--') && !(args[args.indexOf(a) - 1] || '').startsWith('--approve'));
const approveArg = args.includes('--approve') ? (args[args.indexOf('--approve') + 1] || 'all') : null;
const check = args.includes('--check');
if (!scenesDir || !outDir) { console.error('usage: node tools/studio-gallery.cjs <scenes dir> <out dir> [--approve ids|all] [--check]'); process.exit(64); }

const LIMITS = {
  minCoverage: 0.03,   // share of the frame that is drawing, not background
  minCoverage2d: 0.01, // the same for a diagram or chart
  minExtent: 0.40,     // the drawing spans at least this much of the frame's width or height
  maxParity: 14,       // mean grey difference between the phone frame and a direct render (0..255)
  maxChange: 4,        // mean grey difference from the approved picture that still counts as "the same"
};

function sha256(b) { return crypto.createHash('sha256').update(b).digest('hex'); }

// In the browser: picture statistics on a canvas (no image libraries needed here).
const ANALYSE = `
async function load(src) { const i = new Image(); i.src = src; await i.decode(); return i; }
function pixels(img, w, h) { const c = document.createElement('canvas'); c.width = w; c.height = h; const g = c.getContext('2d'); g.drawImage(img, 0, 0, w, h); return g.getImageData(0, 0, w, h).data; }
window.analyse = async (src) => {
  const img = await load(src);
  const w = img.width, h = img.height, d = pixels(img, w, h);
  // Background reference per row: the outer columns (the backdrop is a vertical gradient).
  let n = 0, minX = w, minY = h, maxX = -1, maxY = -1;
  for (let y = 0; y < h; y++) {
    let r = 0, g = 0, b = 0, k = 0;
    for (const x of [0, 1, 2, w - 3, w - 2, w - 1]) { const i = (y * w + x) * 4; r += d[i]; g += d[i + 1]; b += d[i + 2]; k++; }
    r /= k; g /= k; b /= k;
    for (let x = 0; x < w; x++) {
      const i = (y * w + x) * 4;
      if (Math.abs(d[i] - r) + Math.abs(d[i + 1] - g) + Math.abs(d[i + 2] - b) > 48) { n++; if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y; }
    }
  }
  return { w, h, coverage: n / (w * h), extentW: maxX < 0 ? 0 : (maxX - minX + 1) / w, extentH: maxY < 0 ? 0 : (maxY - minY + 1) / h };
};
window.grey = async (src, w, h) => { const d = pixels(await load(src), w, h); const out = []; for (let i = 0; i < d.length; i += 4) out.push(Math.round(0.3 * d[i] + 0.59 * d[i + 1] + 0.11 * d[i + 2])); return out; };
`;

function meanDiff(a, b) { let s = 0; for (let i = 0; i < a.length; i++) s += Math.abs(a[i] - b[i]); return s / a.length; }
const dataUrl = (file) => `data:image/${file.endsWith('.png') ? 'png' : 'jpeg'};base64,` + fs.readFileSync(file).toString('base64');

(async () => {
  const index = JSON.parse(fs.readFileSync(path.join(scenesDir, 'index.json'), 'utf8'));
  fs.mkdirSync(outDir, { recursive: true });
  const approvedList = fs.existsSync(path.join(APPROVED, 'approved.json')) ? JSON.parse(fs.readFileSync(path.join(APPROVED, 'approved.json'), 'utf8')) : {};
  const browser = await chromium.launch({ args: ['--use-gl=swiftshader', '--enable-webgl', '--ignore-gpu-blocklist'] });

  // The phone's way: a tiny page asked for frames at the canvas size (its own layout does not matter).
  const phone = await browser.newPage({ viewport: { width: 64, height: 64 } });
  const errors = [];
  phone.on('pageerror', e => errors.push(String(e)));
  await phone.addInitScript(() => { window.posts = []; window.RickHost = { post: (t, d) => window.posts.push([t, d]) }; });
  await phone.goto(PAGE);
  await phone.waitForFunction(() => !!window.Studio);
  // The desktop's way: the page draws into its own window.
  const desk = await browser.newPage({ viewport: { width: W, height: H } });
  desk.on('pageerror', e => errors.push(String(e)));
  await desk.addInitScript(() => { window.posts = []; window.RickHost = { post: (t, d) => window.posts.push([t, d]) }; });
  await desk.goto(PAGE);
  await desk.waitForFunction(() => !!window.Studio);
  const tool = await browser.newPage();
  await tool.setContent('<html><body></body></html>');
  await tool.addScriptTag({ content: ANALYSE });

  const results = [];
  for (const e of index) {
    const scene = JSON.parse(fs.readFileSync(path.join(scenesDir, e.id + '.json'), 'utf8'));
    // Still pictures: the same frame every run (orbits and spin stopped where they start).
    scene.animate = false; scene.spin = 0;
    const json = JSON.stringify(scene);
    errors.length = 0;
    const res = { ...e, checks: {}, problems: [] };

    await phone.evaluate(j => { window.posts = []; window.Studio.load(j); }, json);
    let frame = '';
    for (let tries = 0; tries < 3 && !frame; tries++) {
      await phone.evaluate(([w, h]) => { window.posts = []; window.Studio.frame(w, h); }, [W, H]);
      await phone.waitForFunction(() => window.posts.some(p => p[0] === 'frame'), null, { timeout: 15000 });
      const posts = await phone.evaluate(() => window.posts);
      for (const [t, d] of posts) if (t === 'error') errors.push('page: ' + d);
      frame = (posts.find(p => p[0] === 'frame') || [])[1] || '';
      if (frame === 'same') frame = '';
    }
    const file = path.join(outDir, e.id + '.jpg');
    if (!frame) { res.problems.push('sayfa kare vermedi'); fs.rmSync(file, { force: true }); }
    else fs.writeFileSync(file, Buffer.from(frame, 'base64'));

    await desk.evaluate(j => { window.posts = []; window.Studio.load(j); }, json);
    await desk.waitForTimeout(500);
    const deskFile = path.join(outDir, e.id + '-masaustu.png');
    await desk.screenshot({ path: deskFile });
    const deskPosts = await desk.evaluate(() => window.posts);
    for (const [t, d] of deskPosts) if (t === 'error') errors.push('page: ' + d);

    if (errors.length) res.problems.push('hata: ' + errors.join(' | ').slice(0, 300));
    if (frame) {
      const a = await tool.evaluate(src => window.analyse(src), dataUrl(file));
      res.checks.coverage = +a.coverage.toFixed(3);
      res.checks.extent = +Math.max(a.extentW, a.extentH).toFixed(2);
      // Diagrams and charts are lines and text on a plain page: far less of the frame is "drawing".
      const minCoverage = scene.mode && scene.mode !== '3d' ? LIMITS.minCoverage2d : LIMITS.minCoverage;
      if (a.coverage < minCoverage) res.problems.push(`boş görünüyor (çizim %${(a.coverage * 100).toFixed(1)})`);
      else if (Math.max(a.extentW, a.extentH) < LIMITS.minExtent) res.problems.push(`çizim çok küçük (%${Math.round(Math.max(a.extentW, a.extentH) * 100)})`);
      const g1 = await tool.evaluate(([s, w, h]) => window.grey(s, w, h), [dataUrl(file), SMALL_W, SMALL_H]);
      const g2 = await tool.evaluate(([s, w, h]) => window.grey(s, w, h), [dataUrl(deskFile), SMALL_W, SMALL_H]);
      res.checks.parity = +meanDiff(g1, g2).toFixed(1);
      if (res.checks.parity > LIMITS.maxParity) res.problems.push(`telefon karesi masaüstünden farklı (${res.checks.parity})`);
      const ok = path.join(APPROVED, e.id + '.jpg');
      if (fs.existsSync(ok)) {
        const g0 = await tool.evaluate(([s, w, h]) => window.grey(s, w, h), [dataUrl(ok), SMALL_W, SMALL_H]);
        res.checks.change = +meanDiff(g0, g1).toFixed(1);
        res.state = res.checks.change <= LIMITS.maxChange ? 'onaylı' : 'değişti';
      } else res.state = 'yeni';
    }
    res.pass = res.problems.length === 0;
    results.push(res);
    console.log(`${res.pass ? 'OK  ' : 'FAIL'} ${e.id.padEnd(18)} ${(res.state || '-').padEnd(8)} ${JSON.stringify(res.checks)} ${res.problems.join('; ')}`);
  }

  // Approval: only after the owner looked at the gallery and said yes.
  if (approveArg) {
    const ids = approveArg === 'all' ? results.map(r => r.id) : approveArg.split(',');
    fs.mkdirSync(APPROVED, { recursive: true });
    for (const r of results) {
      if (!ids.includes(r.id)) continue;
      if (!r.pass) { console.log(`not approved (checks fail): ${r.id}`); continue; }
      const src = path.join(outDir, r.id + '.jpg');
      fs.copyFileSync(src, path.join(APPROVED, r.id + '.jpg'));
      approvedList[r.id] = { sha256: sha256(fs.readFileSync(src)), approved: new Date().toISOString().slice(0, 10), title: r.title };
      r.state = 'onaylı';
    }
    fs.writeFileSync(path.join(APPROVED, 'approved.json'), JSON.stringify(approvedList, null, 2) + '\n');
  }

  // The gallery: one page to look at, and the same as one picture to send.
  const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
  const badge = r => !r.pass ? '<b class="bad">✗ KONTROL</b>' : r.state === 'onaylı' ? '<b class="ok">✓ onaylı</b>' : r.state === 'değişti' ? '<b class="new">● değişti, onay bekliyor</b>' : '<b class="new">● yeni, onay bekliyor</b>';
  const cards = results.map(r => `<div class="card"><img src="${esc(r.id)}.jpg"><div class="t">${esc(r.title)}</div><div class="s">${esc(r.request)} · ${esc(r.how)}</div><div>${badge(r)}</div>${r.problems.length ? `<div class="p">${esc(r.problems.join('; '))}</div>` : ''}</div>`).join('');
  const failed = results.filter(r => !r.pass).length, waiting = results.filter(r => r.pass && r.state !== 'onaylı').length;
  const html = `<!DOCTYPE html><html lang="tr"><meta charset="utf-8"><title>Rick Stüdyo galerisi</title><style>
body{margin:0;padding:20px;background:#0b1118;color:#e9f1f8;font:14px system-ui,sans-serif}h1{margin:0 0 4px;font-size:20px}.sum{color:#a2b3c3;margin-bottom:16px}
.grid{display:grid;grid-template-columns:repeat(6,232px);gap:14px}.card{background:#101820;border:1px solid #243140;border-radius:12px;padding:8px}
.card img{width:216px;height:384px;object-fit:cover;border-radius:8px;display:block;background:#000}.t{font-weight:600;margin-top:6px}.s{color:#a2b3c3;font-size:11px;margin:2px 0 4px;min-height:28px}
.ok{color:#3ddc97}.bad{color:#ff5c6c}.new{color:#ffb547}.p{color:#ff9aa5;font-size:11px;margin-top:3px}</style>
<h1>Rick Stüdyo galerisi</h1><div class="sum">${results.length} çizim · ${failed} kontrolden geçmedi · ${waiting} onay bekliyor · ${new Date().toISOString().slice(0, 16).replace('T', ' ')}</div><div class="grid">${cards}</div></html>`;
  fs.writeFileSync(path.join(outDir, 'gallery.html'), html);
  fs.writeFileSync(path.join(outDir, 'report.json'), JSON.stringify(results, null, 2));
  const sheet = await browser.newPage({ viewport: { width: 1540, height: 900 } });
  await sheet.goto('file://' + path.resolve(outDir, 'gallery.html'));
  await sheet.waitForTimeout(300);
  await sheet.screenshot({ path: path.join(outDir, 'gallery.png'), fullPage: true });
  await browser.close();

  console.log(`\n${results.length} pictures · ${failed} failed checks · ${waiting} waiting for approval → ${path.join(outDir, 'gallery.html')}`);
  if (check && failed) process.exit(1);
  if (check && waiting) process.exit(2);
})().catch(e => { console.error(e); process.exit(1); });
