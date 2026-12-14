// Draws a workshop page the way the apps show it (D90), for the gallery: the page is served with its CSP
// header next to the bundled Python runtime, opened in Chromium at the given size, and shot once the
// program says it is ready (or after a few seconds).
//
//   node tools/workshop-render.cjs page.html csp.txt out.png width height [pyodideDir]
//
// Every message the page sends is printed as "MSG <json>" (so a JVM test can use this as its box);
// out.png "-" means no picture.
const http = require('http');
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');
const [pageFile, cspFile, out, w, h, pyodideDir] = process.argv.slice(2);
const html = fs.readFileSync(pageFile, 'utf8');
const csp = fs.readFileSync(cspFile, 'utf8').trim();
const allowed = ['pyodide.js', 'pyodide.mjs', 'pyodide.asm.mjs', 'pyodide.asm.wasm', 'python_stdlib.zip', 'pyodide-lock.json'];
const mime = { js: 'text/javascript', mjs: 'text/javascript', wasm: 'application/wasm', zip: 'application/zip', json: 'application/json' };
const server = http.createServer((req, res) => {
  const p = req.url.split('?')[0];
  if (p === '/run.html') { res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'content-security-policy': csp }); return res.end(html); }
  const name = p.replace('/pyodide/', '');
  if (pyodideDir && p.startsWith('/pyodide/') && allowed.includes(name)) {
    res.writeHead(200, { 'content-type': mime[name.split('.').pop()] });
    return fs.createReadStream(path.join(pyodideDir, name)).pipe(res);
  }
  res.writeHead(404); res.end();
});
(async () => {
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: +w, height: +h } });
  await page.goto(`http://127.0.0.1:${server.address().port}/run.html`);
  const until = Date.now() + 60000;
  while (Date.now() < until) {
    const got = await page.evaluate(() => window.__rickSent ? window.__rickSent() : []);
    got.forEach(s => console.log('MSG ' + s));
    if (got.some(s => /"type":"(ready|report|unavailable)"/.test(s))) break;
    await page.waitForTimeout(150);
  }
  await page.waitForTimeout(300);
  if (out !== '-') await page.screenshot({ path: out });
  await browser.close();
  server.close();
})().catch(e => { console.error(e); process.exit(1); });
