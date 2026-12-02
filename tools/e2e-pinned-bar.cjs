// Developer-only check that a pinned button bar (Recipe Rescue) covers the whole bottom strip: no card may show below it, including the
// space for the phone's home indicator.   node tools/e2e-pinned-bar.cjs
const { chromium } = require('playwright');
const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0); const port = srv.address().port;
  const browser = await chromium.launch();
  const c = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await c.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
  // pretend the phone has a home-indicator inset, as an iPhone does
  await page.addStyleTag({ content: ':root { --test-inset: 34px; }' });
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForTimeout(1200);
  await page.evaluate(async () => {
    const { ctx, nav } = window.__app; const m = await import('/js/engine/models.js'); const R = await import('/js/engine/rescue.js');
    const lines = Array.from({ length: 14 }, (_, i) => `${i + 1} cup ingredient number ${i + 1}`);
    const d = await ctx.importer.import({ type: 'text', text: `Big Stew\nServes 4\nIngredients\n${lines.join('\n')}\nMethod\n${Array.from({ length: 8 }, (_, i) => `Step number ${i + 1}: stir the pot and wait a little while.`).join('\n')}` });
    ctx.importSession.draft = d; nav.go('rescue', {});
  });
  await page.waitForSelector('.sp-bar'); await page.waitForTimeout(600);
  const ok = (m) => console.log('ok  - ' + m);
  const check = async (label) => {
    const r = await page.evaluate(() => {
      const body = document.querySelector('.sp-body'), bar = document.querySelector('.sp-bar'); const bb = body.getBoundingClientRect(), br = bar.getBoundingClientRect();
      // what is on top at the bottom strip of the screen, across the full width (between the buttons too): it must be the bar, never a card
      const probe = [24, 100, 195, 290, 366].map((x) => { const e = document.elementFromPoint(x, bb.bottom - 3); return !!(e && e.closest('.sp-bar')); });
      const below = probe.filter((v) => !v).length;
      return { barBottom: br.bottom, bodyBottom: bb.bottom, below, cs: getComputedStyle(body).paddingBottom };
    });
    return { ...r, label };
  };
  for (const y of [0, 400, 900, 1e6]) {
    await page.evaluate((t) => { document.querySelector('.sp-body').scrollTop = t; }, y); await page.waitForTimeout(250);
    const r = await check(y);
    assert.ok(Math.abs(r.barBottom - r.bodyBottom) <= 1.5, `scrolled ${y}: the bar ends at ${r.barBottom}, the scroll area at ${r.bodyBottom}`);
    assert.equal(r.below, 0, `scrolled ${y}: at ${r.below} of 5 points along the bottom strip something other than the bar is showing`);
  }
  ok('at every scroll position the bar reaches the bottom edge and no card shows below it');
  await page.evaluate(() => { document.querySelector('.sp-body').scrollTop = 1e6; }); await page.waitForTimeout(250);
  const last = await page.evaluate(() => { const bar = document.querySelector('.sp-bar').getBoundingClientRect(); const items = [...document.querySelectorAll('.sp-body .sp-line')]; const l = items[items.length - 1].getBoundingClientRect(); return { lastBottom: l.bottom, barTop: bar.top }; });
  assert.ok(last.lastBottom <= last.barTop + 1, `the last card ends at ${last.lastBottom} but the bar starts at ${last.barTop}`); ok('scrolled to the end, the last card is fully above the bar');
  // the Original tab has its own pinned bar ("Send selected... / Select all")
  await page.click('[data-testid=tab-original]'); await page.waitForTimeout(500);
  const orig = await page.evaluate(() => { const body = document.querySelector('.sp-body'), bar = document.querySelector('.sp-bar'); if (!bar) return null; body.scrollTop = 1e6; return { gap: Math.abs(bar.getBoundingClientRect().bottom - body.getBoundingClientRect().bottom) }; });
  if (orig) { assert.ok(orig.gap <= 1.5, `Original tab: the bar ends ${orig.gap}px above the bottom edge`); ok('the Original tab bar reaches the bottom edge too'); } else console.log('(no bar on the Original tab for this draft)');
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/pinned-bar.png' });
  assert.deepEqual(errors, [], errors.join('\n'));
  await browser.close(); srv.close(); console.log('pinned bar e2e passed');
})().catch((e) => { console.error('FAILED', e.message || e); process.exit(1); });
