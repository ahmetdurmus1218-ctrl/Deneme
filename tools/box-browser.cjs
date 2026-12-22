// A real Chromium for the Workshop measurement (tools/measure, D143): the JVM test serves a page with BoxServer, this
// opens it and hands the page's reports back. One JSON command per line in, one JSON message per line out:
//   {"cmd":"open","url":"…","token":"…"}  →  {"message":"…"} for every report of the page
//   {"cmd":"shot","url":"…","file":"…"}   →  {"shot":"file"} a picture of the program after its start button
//   {"cmd":"close"}                        →  {"closed":true}
// Every page gets a browser of its own, so a program stuck in an endless loop is ended by ending the browser.
const readline = require('readline');
const { chromium } = require('playwright');

const say = m => process.stdout.write(JSON.stringify(m) + '\n');
let browser = null, run = 0;

async function close() {
  run++;
  const b = browser;
  browser = null;
  if (b) await Promise.race([b.close().catch(() => {}), new Promise(r => setTimeout(r, 5000))]);
}

async function open({ url, token }) {
  await close();
  const mine = ++run;
  browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 390, height: 760 } });
  // Pushed at once, as the app's own windows do (a page stuck in a loop still gets its last words out), and
  // pulled as well, like DesktopBox. The runner takes each report once.
  await page.exposeFunction('rickPost', m => { if (run === mine) say({ message: String(m) }); });
  page.goto(url).catch(() => {});
  while (run === mine) {
    const got = await page.evaluate(t => (typeof window.__rickDrain === 'function' ? window.__rickDrain(t) : []), token).catch(() => []);
    if (run !== mine) return;
    for (const m of got) say({ message: m });
    await new Promise(r => setTimeout(r, 150));
  }
}

async function shot({ url, file }) {
  await close();
  browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 390, height: 760 } });
  const steps = (async () => {
    await page.goto(url);
    await page.waitForTimeout(800);
    const start = page.locator('#basla');
    if (await start.count() && await start.first().isVisible()) { await start.first().click(); await page.waitForTimeout(700); }
    await page.screenshot({ path: file, type: 'jpeg', quality: 45 });
  })();
  await Promise.race([steps, new Promise((_, no) => setTimeout(() => no(new Error('no picture in time')), 15000))])
    .then(() => say({ shot: file }), e => say({ shot: null, error: String(e.message || e).slice(0, 200) }));
  await close();
}

let queue = Promise.resolve();
readline.createInterface({ input: process.stdin }).on('line', line => {
  const c = JSON.parse(line);
  if (c.cmd === 'open') { open(c).catch(e => say({ error: String(e.message || e).slice(0, 300) })); return; }
  queue = queue.then(() => (c.cmd === 'shot' ? shot(c) : close().then(() => say({ closed: true }))));
}).on('close', () => close().then(() => process.exit(0)));
