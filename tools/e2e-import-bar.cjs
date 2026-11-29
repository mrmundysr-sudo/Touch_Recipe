// Import page: the Browse for a Recipe button, and the coded bar that shows only when something is waiting.
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch(); const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await ctx.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app); await page.waitForFunction(() => window.__app.nav.current?.name === 'hub', null, { timeout: 15000 });
  const bar = () => page.locator('[data-testid=waiting-bar]');
  await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600);
  assert.equal(await bar().isVisible(), false, 'no bar on a fresh start');
  assert.ok(await page.locator('[data-art=browse]').count() + await page.locator('[data-glow=browse]').count() > 0, 'browse target exists');
  // a saved unfinished recipe -> count bar
  await page.evaluate(async () => { const { ctx } = window.__app; await ctx.drafts.save({ id: 'd1', title: 'Half done', recipe: null, source: null }); }); await page.waitForTimeout(400);
  assert.equal(await bar().isVisible(), true); assert.match(await bar().innerText(), /1 unfinished recipe · Open/);
  // an import in progress -> waiting bar, with the saved count noted
  await page.evaluate(async () => { const m = await import('/js/engine/models.js'); const { ctx } = window.__app; ctx.importSession.draft = { recipe: m.Recipe({ title: 'T', ingredients: [m.Ingredient({ text: '1 cup flour' })] }), warnings: [], confidence: null, imageCandidates: [] }; window.__app.nav.go('hub'); });
  await page.waitForTimeout(300); await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600);
  // coming back with an import waiting re-opens its result sheet; dismissing it leaves the bar
  await page.locator('.sheet-backdrop').click({ position: { x: 20, y: 20 } }); await page.waitForTimeout(600);
  assert.match(await bar().innerText(), /Recipe waiting · Continue to Review/); assert.match(await bar().innerText(), /1 unfinished recipe saved/);
  await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/import-bar.png` });
  await bar().click(); await page.waitForTimeout(500); assert.equal(await page.evaluate(() => window.__app.nav.current?.name), 'review');
  // finish: nothing waiting, nothing saved -> no bar
  await page.evaluate(async () => { const { ctx } = window.__app; ctx.importSession.clear(); await ctx.drafts.discard('d1'); window.__app.nav.go('hub'); }); await page.waitForTimeout(300);
  await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600);
  assert.equal(await bar().isVisible(), false, 'no stale bar'); assert.deepEqual(errors, []); console.log('ok import bar'); await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
