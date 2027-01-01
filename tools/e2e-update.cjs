// An iPhone that has used 1.5.1 gets this version: is everything still there? 1.5.1 is filled with its own code, then this version opens the same store.
//   NODE_PATH=$(npm root -g) node tools/e2e-update.cjs        (it takes 1.5.1 out of the repository's history; OLD=<folder> takes it from there)
// KITCHEN=<file.touchrecipe> fills it with a sample kitchen as well (python3 tools/device/kitchen.py kitchen.touchrecipe).
// What is filled in and how it is judged stands in tools/iphone/update.mjs; tools/iphone/update.sh does the same in Apple's simulator.
const { chromium } = require('playwright'); const assert = require('node:assert/strict'), fs = require('fs'), os = require('os'), path = require('path'), { execFileSync } = require('child_process');
const ROOT = path.resolve(__dirname, '..'), V151 = 'd0f9d5a', INSIDE = fs.readFileSync(path.join(__dirname, 'iphone/update.mjs'), 'utf8');
const old = () => {
  if (process.env.OLD) return path.resolve(process.env.OLD);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'tr151-')), tar = path.join(dir, 'old.tar');
  try { execFileSync('git', ['-C', ROOT, 'archive', '-o', tar, V151, 'www', 'tools/serve.mjs'], { stdio: 'pipe' }); } catch { return null; }
  execFileSync('tar', ['-xf', tar, '-C', dir]); return dir;
};
(async () => {
  const before = old(); if (!before) { console.log(`skipped: ${V151} is not in this copy of the repository`); return; }
  const browser = await chromium.launch(), phone = await browser.newContext({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true, reducedMotion: 'reduce' }); let port = 0;
  const start = async (root) => {
    const { serve } = await import(path.join(root, 'tools/serve.mjs')), srv = await serve(port), page = await phone.newPage(), faults = []; port = srv.address().port; page.on('pageerror', (e) => faults.push(String(e))); page.on('console', (m) => m.type() === 'error' && !/Failed to load resource/.test(m.text()) && faults.push(m.text()));
    await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 30000 });
    await page.evaluate((code) => import(URL.createObjectURL(new Blob([code], { type: 'text/javascript' }))).then((m) => { window.__update = m; }), INSIDE.replaceAll("import('/js/", `import('http://localhost:${port}/js/`).replaceAll('import(`/js/', `import(\`http://localhost:${port}/js/`));
    return { page, faults, end: async () => { await page.close(); await new Promise((d) => { srv.close(d); srv.closeAllConnections?.(); }); } };
  };
  const one = await start(before), kitchen = process.env.KITCHEN ? fs.readFileSync(process.env.KITCHEN).toString('base64') : null;
  const was = await one.page.evaluate((k) => window.__update.fill(k && Uint8Array.from(atob(k), (x) => x.charCodeAt(0))), kitchen); assert.deepEqual(one.faults, []); console.log('ok   1.5.1 was filled with its own code:', await one.page.evaluate((w) => window.__update.contents(w), was)); await one.end();
  const two = await start(ROOT), said = await two.page.evaluate((w) => window.__update.check(w), was); console.log(said.join('\n')); assert.deepEqual(said.filter((l) => !l.startsWith('ok')), []); assert.equal(said.length, 3); assert.deepEqual(two.faults, []); await two.end();
  const three = await start(ROOT); await three.page.waitForTimeout(1500); assert.deepEqual(await three.page.evaluate(async (w) => window.__update.missing(w, await window.__update.everything()), was), []); console.log('ok   and nothing at the next start'); assert.deepEqual(three.faults, []); await three.end();
  await browser.close(); console.log('update e2e passed');
})().catch((e) => { console.error(String(e?.stack ?? e).slice(0, 3000)); process.exit(1); });
