// Loads the workshop box's sample pages (written by WorkshopBoxSamples, a :core JVM test) in Chromium,
// with the bundled Pyodide runtime served next to them, and checks what each page reports (D90).
//
//   node tools/workshop-box-check.cjs core/build/workshop-box/samples.json build/generated/pyodide/workshop/pyodide
//
// The page is served the way the apps serve it: run.html with its CSP as a header, the runtime files
// from an allowlist, nothing else. Any request that leaves the local server fails the check.
const http = require('http');
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

//   node tools/workshop-box-check.cjs --served served.json
// checks pages someone else serves (the PC app's BoxServer, from its JVM test): [{name, nonce, url}].
const args = process.argv.slice(2);
const served = args[0] === '--served';
const [samplesFile, pyodideDir] = served ? [args[1], null] : args;
if (!samplesFile || (!served && !pyodideDir)) { console.error('usage: workshop-box-check.cjs samples.json pyodideDir | --served served.json'); process.exit(2); }
const samples = JSON.parse(fs.readFileSync(samplesFile, 'utf8'));
const allowed = ['pyodide.js', 'pyodide.mjs', 'pyodide.asm.mjs', 'pyodide.asm.wasm', 'python_stdlib.zip', 'pyodide-lock.json'];
const mime = { js: 'text/javascript', mjs: 'text/javascript', wasm: 'application/wasm', zip: 'application/zip', json: 'application/json' };

const server = http.createServer((req, res) => {
  const [, name, ...rest] = decodeURIComponent(req.url.split('?')[0]).split('/');
  const s = samples.find(x => x.name === name);
  const file = rest.join('/');
  if (s && file === 'run.html') {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'content-security-policy': s.csp });
    return res.end(s.html);
  }
  if (s && rest[0] === 'pyodide' && rest.length === 2 && allowed.includes(rest[1])) {
    const ext = rest[1].split('.').pop();
    res.writeHead(200, { 'content-type': mime[ext] || 'application/octet-stream' });
    return fs.createReadStream(path.join(pyodideDir, rest[1])).pipe(res);
  }
  res.writeHead(404); res.end();
});

const expectations = {
  'web-missing-file': m => {
    const r = report(m);
    eq(r.blocked.length, 0, 'a missing file of its own is not the program going online ' + JSON.stringify(r.blocked));
    ok(r.errors.some(e => e.includes('Dosya yüklenemedi: yardimci.js')), 'it is reported as a missing file ' + JSON.stringify(r.errors));
  },
  'web-empty-text': m => {
    const r = report(m);
    ok(r.tests.length === 1 && !r.tests[0].passed && r.tests[0].message.includes('"#mesaj" öğesinin metni boş'), 'an empty element is named ' + JSON.stringify(r.tests));
  },
  'web-dollar-element': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, '$() takes an element too ' + JSON.stringify(r.tests));
  },
  'web-let-state': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'a top-level let is reachable as window.name ' + JSON.stringify(r.tests));
  },
  'web-matcher-names': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'matcher names from other libraries work ' + JSON.stringify(r.tests));
  },
  'web-checkbox': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'setChecked sets a checkbox and fires change ' + JSON.stringify(r.tests));
  },
  'web-bare-id': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'a bare id is looked up as an id ' + JSON.stringify(r.tests));
  },
  'web-no-expect': m => {
    const r = report(m);
    ok(r.tests.length === 1 && !r.tests[0].passed && r.tests[0].message.includes('expect() eksik'), 'a matcher without expect() says so ' + JSON.stringify(r.tests));
  },
  'web-element-matchers': m => {
    const r = report(m);
    ok(r.tests.length === 4 && r.tests[0].passed, 'the matchers for elements work ' + JSON.stringify(r.tests[0]));
    ok(!r.tests[1].passed && r.tests[1].message.includes('disabled'), 'and still fail when they do not hold ' + JSON.stringify(r.tests[1]));
    ok(!r.tests[2].passed && r.tests[2].message.includes('HTML öğesi'), 'a selector instead of an element is explained ' + JSON.stringify(r.tests[2]));
    ok(!r.tests[3].passed && r.tests[3].message.includes('bulunamadı'), 'a missing element is named ' + JSON.stringify(r.tests[3]));
  },
  'web-class-answer': m => {
    const r = report(m);
    ok(r.tests.length === 6 && r.tests[0].passed, 'expect($(x).toHaveClass(c)).toBeFalsy() reads the class as true/false ' + JSON.stringify(r.tests));
    ok(!r.tests[1].passed && r.tests[1].message.includes('sınıf bulunamadı'), 'a bare toHaveClass still checks ' + JSON.stringify(r.tests[1]));
    ok(r.tests[2].passed, 'a bare toHaveClass that holds passes ' + JSON.stringify(r.tests[2]));
    ok(r.tests.length === 6 && r.tests[3].passed, '$(x).not.toHaveClass(c) answers true/false ' + JSON.stringify(r.tests[3]));
    ok(!r.tests[4].passed && r.tests[4].message.includes('sınıf var'), 'a bare not.toHaveClass checks ' + JSON.stringify(r.tests[4]));
    ok(r.tests[5].passed, 'classList.toContain(c) answers true/false and checks alone ' + JSON.stringify(r.tests[5]));
  },
  'web-val-text': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'val() reads an element with no value as its text ' + JSON.stringify(r.tests));
  },
  'web-input-text': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'text() reads what stands in an input ' + JSON.stringify(r.tests));
  },
  'web-dead-click': m => {
    const r = report(m);
    ok(r.tests.length === 3 && !r.tests[0].passed && r.tests[0].message.includes('tıklama işleyicisi yok'), 'a click nobody listens to is named ' + JSON.stringify(r.tests[0]));
    ok(!r.tests[1].message.includes('işleyicisi') && !r.tests[2].message.includes('işleyicisi'), 'a listening parent or onclick is not blamed ' + JSON.stringify(r.tests.slice(1)));
  },
  'web-off-click': m => {
    const r = report(m);
    ok(r.tests.length === 2 && !r.tests[0].passed && r.tests[0].message.includes('"#a" düğmesi o anda kapalı'), 'a click on a switched-off button is named ' + JSON.stringify(r.tests[0]));
    ok(r.tests[1].passed && !r.tests[1].message, 'and a test that expects nothing to happen passes ' + JSON.stringify(r.tests[1]));
  },
  'web-one-element': m => {
    const r = report(m);
    ok(!r.tests[0].passed && r.tests[0].message.includes("expect($$('#liste li')).toHaveLength(2)"), 'counting one element is told how to count ' + JSON.stringify(r.tests[0]));
    ok(!r.tests[1].passed && r.tests[1].message.includes("$$('#liste li')[0]"), 'and so is first() ' + JSON.stringify(r.tests[1]));
    ok(r.tests[2].passed, 'the right way passes ' + JSON.stringify(r.tests[2]));
  },
  'web-where': m => {
    const r = report(m);
    ok(r.tests[0].message.endsWith('(tests.js:4: expect(window.app.on).toBeFalsy();)'), 'a failed check names its line, also after await ' + JSON.stringify(r.tests[0]));
    ok(r.tests[1].message.endsWith('(app.js:4: this.none();)'), 'a crash inside the program names the line there ' + JSON.stringify(r.tests[1]));
  },
  'web-value-matchers': m => {
    const r = report(m);
    ok(r.tests.length === 2 && r.tests[0].passed, 'a matcher on the value itself works, and for...in and JSON are untouched ' + JSON.stringify(r.tests));
    ok(!r.tests[1].passed && r.tests[1].message.includes('uzunluk 2'), 'a matcher on the value still checks ' + JSON.stringify(r.tests[1]));
  },
  'web-missing-method': m => {
    const r = report(m);
    ok(r.tests.length === 2 && !r.tests[0].passed && r.tests[0].message.includes('render() tanımlamıyor') && r.tests[0].message.includes('draw'), 'a missing method names what the program has ' + JSON.stringify(r.tests));
    ok(!r.tests[1].passed && r.tests[1].message.includes('tek başına tanımlıyor'), 'a global function is pointed out ' + JSON.stringify(r.tests[1]));
  },
  'web-bare-call': m => {
    const r = report(m);
    ok(r.tests.length === 1 && !r.tests[0].passed && r.tests[0].message.includes('window.app.update()'), 'a bare call names window.app.update() ' + JSON.stringify(r.tests));
  },
  'web-reload-button': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'the program\'s own test passes ' + JSON.stringify(r.tests));
    ok(r.smoke && r.smoke.passed, 'buttons that reload the page are left out of the smoke check ' + JSON.stringify(r.smoke));
    ok(r.output.includes('yeniden yükleyen düğme denenmedi (tekrar)') && r.output.includes('(yeni)'), 'the skipped buttons are named ' + r.output);
  },
  'web-copy': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'copying works in a check ' + JSON.stringify(r.tests));
  },
  'web-linked-tests': m => {
    const r = report(m);
    eq(r.tests.length, 2, 'each test once although index.html links tests.js ' + JSON.stringify(r.tests));
    ok(r.tests[0].passed, 'the real test passes ' + JSON.stringify(r.tests[0]));
    ok(!r.tests[1].passed && r.tests[1].incompatible && r.tests[1].message.includes('kontrol etmedi'), 'an empty test proves nothing ' + JSON.stringify(r.tests[1]));
  },
  'web-smoke': m => {
    const r = report(m);
    ok(r.tests.length === 1 && r.tests[0].passed, 'the program\'s own test passes ' + JSON.stringify(r.tests));
    ok(r.smoke && !r.smoke.passed && r.smoke.message.includes('olmayanFonksiyon'), 'Rick\'s button check finds the broken button ' + JSON.stringify(r.smoke));
    ok(r.errors.some(e => e.includes('olmayanFonksiyon')), 'and the error is reported ' + JSON.stringify(r.errors));
  },
  'web-pass': m => {
    const r = report(m);
    eq(r.tests.length, 5, 'tests'); eq(r.tests.filter(t => t.passed).length, 5, 'passed ' + JSON.stringify(r.tests));
    eq(r.errors.length, 0, 'errors ' + JSON.stringify(r.errors)); eq(r.blocked.length, 0, 'blocked');
    ok(r.output.includes('başladı 9'), 'output ' + r.output);
  },
  'web-fail': m => {
    const r = report(m);
    ok(r.errors.some(e => e.includes('undefinedFunction')), 'runtime error caught ' + JSON.stringify(r.errors));
    eq(r.tests.length, 4, 'tests');
    ok(!r.tests[0].passed && r.tests[0].message.includes('beklenen'), 'expect message ' + r.tests[0].message);
    ok(!r.tests[1].passed && r.tests[1].message.includes('bulunamadı'), 'missing element ' + r.tests[1].message);
    ok(!r.tests[2].passed && r.tests[2].message.includes('patladı'), 'async throw ' + r.tests[2].message);
    ok(!r.tests[3].passed && r.tests[3].message.includes('Süre doldu'), 'timeout ' + r.tests[3].message);
  },
  'web-leak': m => {
    const r = report(m);
    ok(r.blocked.some(b => b.includes('example.com')), 'blocked ' + JSON.stringify(r.blocked));
    ok(r.output.includes('rtc-blocked') && r.output.includes('iframe-true'), 'WebRTC and frame windows taken out: ' + r.output);
  },
  'web-game': m => {
    const r = report(m);
    eq(r.tests.length, 4, 'tests'); eq(r.errors.length, 0, 'errors ' + JSON.stringify(r.errors));
    ok(r.tests[0].passed, 'starts ' + JSON.stringify(r.tests[0]));
    ok(!r.tests[1].passed, 'in one page the game is still running for the next test ' + JSON.stringify(r.tests[1]));
    ok(r.tests[2].passed, 'clock moved by advance(): ' + JSON.stringify(r.tests[2]));
    ok(r.tests[3].passed, 'clock runs while a test awaits: ' + JSON.stringify(r.tests[3]));
  },
  'web-game-only-1': m => {
    const r = report(m);
    eq(r.tests.length, 1, 'only one test'); eq(r.tests[0].name, 'Başlangıç durumu', 'name');
    ok(r.tests[0].passed, 'alone on a fresh page it passes ' + JSON.stringify(r.tests[0]));
  },
  'web-inactive-game': m => {
    const r = report(m);
    eq(r.tests.length, 1, 'one negative fixture');
    ok(!r.tests[0].passed && !r.tests[0].incompatible && r.tests[0].message.includes('0 > 0'), 'unchanged score really fails ' + JSON.stringify(r.tests[0]));
  },
  'web-notes-form': m => {
    const r = report(m);
    eq(r.tests.length, 2, 'two form tests');
    ok(r.tests.every(t => t.passed) && !r.errors.length && !r.blocked.length, 'actual form/notepad behavior ' + JSON.stringify(r));
  },
  'web-bad-contract': m => {
    const r = report(m);
    eq(r.tests.length, 9, 'nine fixtures');
    eq(r.tests.filter(t => !t.passed && t.incompatible).length, 8, 'bad contracts are inconclusive ' + JSON.stringify(r.tests));
    ok(r.tests[0].message.includes('NaN') && !r.tests[0].message.includes('null'), 'incorrect NaN diagnostic: ' + r.tests[0].message);
    ok(r.tests[1].message.includes('null') && r.tests[2].message.includes('undefined') && r.tests[4].message.includes('Infinity'), 'distinct number diagnostics');
    ok(r.tests[5].message.includes('toBeAnUnlistedMatcher'), 'names the unknown helper');
    ok(r.tests[8].passed && !r.errors.length && !r.testIssues.length, 'valid counter still passes');
  },
  'web-test-syntax': m => {
    const r = report(m);
    eq(r.tests.length, 0, 'no test registered after its syntax error');
    eq(r.errors.length, 0, 'syntax error belongs to tests, not the app');
    ok(r.testIssues.some(e => e.startsWith('tests.js:')), 'test source shown ' + JSON.stringify(r.testIssues));
  },
  'web-own-expect': m => {
    const r = report(m);
    eq(r.tests.length, 0, 'no Rick tests');
    ok([...r.testIssues, ...r.errors].some(e => /expect/.test(e)), 'own expect is refused: ' + JSON.stringify(r));
  },
  'web-use': m => { ok(m.some(x => x.type === 'ready'), 'ready'); ok(!m.some(x => x.type === 'report'), 'no report in use mode'); },
  'py-pass': m => {
    const r = report(m);
    eq(r.errors.length, 0, 'errors ' + JSON.stringify(r.errors));
    eq(r.tests.map(t => t.name).join('|'), 'Yüzde 20 KDV|test_on', 'names/order');
    ok(r.tests.every(t => t.passed), 'passed ' + JSON.stringify(r.tests));
    ok(r.output.includes('KDV dahil: 120.0') && r.output.includes('çğıöşü'), 'output ' + r.output);
  },
  'py-fail': m => {
    const r = report(m);
    ok(r.errors.some(e => e.includes('ZeroDivisionError') && e.includes('main.py')), 'main error ' + JSON.stringify(r.errors));
    ok(!r.errors.some(e => e.includes('/lib/python')), 'internal frames hidden');
    ok(!r.tests[0].passed && r.tests[0].message.includes('toplama yanlış'), 'assert ' + r.tests[0].message);
    ok(!r.tests[1].passed && r.tests[1].message.includes('ValueError'), 'raise ' + r.tests[1].message);
  },
  'py-syntax': m => {
    const r = report(m);
    ok(r.errors.some(e => e.includes('SyntaxError')), 'syntax ' + JSON.stringify(r.errors));
    ok(r.errors.some(e => e.startsWith('tests.py')), 'tests import ' + JSON.stringify(r.errors));
  },
  'py-use': (m, text) => { ok(m.some(x => x.type === 'ready'), 'ready'); ok(text.includes('Satır 2'), 'printed ' + text); },
};

// Rick's own button-and-key check runs after the program's tests; the fixtures below count only their own tests.
const SMOKE = 'Rick: düğmeler ve tuşlar hatasız çalışıyor';
function report(m) {
  const r = m.find(x => x.type === 'report'); if (!r) throw new Error('no report: ' + JSON.stringify(m));
  return { ...r, smoke: r.tests.find(t => t.name === SMOKE), tests: r.tests.filter(t => t.name !== SMOKE) };
}
function eq(a, b, what) { if (a !== b) throw new Error(`${what}: expected ${b}, got ${a}`); }
function ok(c, what) { if (!c) throw new Error(what); }

(async () => {
  if (!served) await new Promise(r => server.listen(0, '127.0.0.1', r));
  const base = served ? null : `http://127.0.0.1:${server.address().port}`;
  const browser = await chromium.launch();
  let failed = 0;
  for (const s of samples) {
    const page = await browser.newPage();
    const pageUrl = served ? s.url : `${base}/${s.name}/run.html`;
    const origin = new URL(pageUrl).origin;
    const outside = [];
    // A request the CSP stops still shows up as a request that failed with ERR_BLOCKED_BY_CSP: that one never left.
    const local = u => u.startsWith(origin) || u.startsWith('data:') || u.startsWith('blob:');
    page.on('requestfinished', req => { if (!local(req.url())) outside.push(req.url() + ' (finished)'); });
    page.on('requestfailed', req => { if (!local(req.url()) && !/BLOCKED_BY_CSP|blocked:csp|^csp$/i.test(req.failure()?.errorText || '')) outside.push(req.url() + ' (' + req.failure()?.errorText + ')'); });
    const t0 = Date.now();
    let messages = [];
    try {
      await page.goto(pageUrl);
      const until = Date.now() + 90000;
      while (Date.now() < until) {
        const got = await page.evaluate(() => window.__rickSent ? window.__rickSent() : []);
        messages.push(...got.map(x => JSON.parse(x)));
        if (messages.some(x => x.type === 'report' || x.type === 'unavailable' || (s.name.endsWith('-use') && x.type === 'ready'))) break;
        await page.waitForTimeout(200);
      }
      ok(messages.every(x => x.nonce === s.nonce), 'nonce');
      ok(!messages.some(x => x.type === 'unavailable'), 'box unavailable: ' + JSON.stringify(messages));
      ok(outside.length === 0, 'requests left the box: ' + outside.join(', '));
      expectations[s.name](messages, await page.evaluate(() => document.body.innerText));
      console.log(`ok   ${s.name} (${Date.now() - t0} ms)`);
    } catch (e) {
      failed++;
      console.log(`FAIL ${s.name}: ${e.message}`);
    }
    await page.close();
  }
  await browser.close();
  if (!served) server.close();
  process.exit(failed ? 1 : 0);
})();
