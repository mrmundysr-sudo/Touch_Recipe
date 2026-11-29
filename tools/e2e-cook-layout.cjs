// Developer-only check that Cook Mode never overlaps itself at phone size: the step card holds its own contents, and the ingredients and
// the step list start below it.  node tools/e2e-cook-layout.cjs
const { chromium } = require('playwright');
const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0); const port = srv.address().port;
  const browser = await chromium.launch();
  const c = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await c.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForFunction(() => window.__app.nav.current && window.__app.nav.current.name === 'hub', null, { timeout: 20000 });
  await page.evaluate(async () => {
    const { ctx, nav } = window.__app; const m = await import('/js/engine/models.js');
    await ctx.repo.saveRecipe(m.Recipe({ id: 'r1', title: 'Quick No-Knead Rolls', servings: 12, prepMinutes: 5, cookMinutes: 20,
      ingredients: ['3/4 cup hot water', '2 tablespoons sugar', '1/2 cup canned milk', '3 1/2 cups flour', '1 teaspoon salt', '2 packages yeast'].map((t) => m.Ingredient({ text: t })),
      directions: ['Dissolve yeast in water and milk. Add sugar, 1 1/2 cups flour, and salt; mix until well mixed', 'Add 2 cups flour, mix well. Let set 5 minutes. Shape into rolls and let raise until double', 'Bake at 350° for 15-20 minutes'].map((t) => m.Direction({ text: t })) }));
    nav.go('detail', { id: 'r1' });
  });
  await page.waitForTimeout(600);
  await page.evaluate(() => window.__app.nav.go('cook', { id: 'r1' })); await page.waitForSelector('[data-testid=cook-card]'); await page.waitForTimeout(500);
  const r = await page.evaluate(() => {
    const R = (el) => { const b = el.getBoundingClientRect(); return { top: b.top, bottom: b.bottom, left: b.left, right: b.right, h: b.height }; };
    const card = document.querySelector('[data-testid=cook-card]'), cr = R(card);
    const kids = [...card.children].map(R);
    const ing = R(document.querySelector('[data-testid=cook-ingredients]')), steps = R(document.querySelector('[data-testid=step-list]'));
    const rows = [...document.querySelectorAll('[data-testid^="cook-ing:"]')].map(R);
    return { card: cr, kids, ing, steps, rows, scroller: R(document.querySelector('.sp-body')) };
  });
  const bad = [];
  r.kids.forEach((k, i) => { if (k.bottom > r.card.bottom + 1 || k.top < r.card.top - 1) bad.push(`card child ${i} sticks out of the card (${Math.round(k.top)}-${Math.round(k.bottom)} vs ${Math.round(r.card.top)}-${Math.round(r.card.bottom)})`); });
  if (r.ing.top < r.card.bottom - 1) bad.push(`ingredients start (${Math.round(r.ing.top)}) above the end of the step card (${Math.round(r.card.bottom)})`);
  if (r.steps.top < r.ing.bottom - 1) bad.push('the step list overlaps the ingredients');
  r.rows.forEach((row, i) => { if (i && row.top < r.rows[i - 1].bottom - 1) bad.push(`ingredient ${i + 1} overlaps the one above`); });
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/cook-layout.png' });
  assert.deepEqual(bad, [], bad.join('\n')); console.log('ok  - Cook Mode: nothing overlaps at 390 px (card ' + Math.round(r.card.h) + ' px high)');
  assert.deepEqual(errors, [], errors.join('\n'));
  await browser.close(); srv.close(); console.log('cook layout e2e passed');
})().catch((e) => { console.error('FAILED', e.message || e); process.exit(1); });
