// Developer-only check of the star rating at phone size: detail page stars, collection cards, the Top rated sort.   node tools/e2e-rating.cjs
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
    const { ctx } = window.__app; const m = await import('/js/engine/models.js');
    for (const [id, t, rating, at] of [['a', 'Apple Cake', null, 10], ['b', 'Banana Bread', 3, 20], ['c', 'Carrot Soup', 5, 30], ['d', 'Date Loaf', 4, 40], ['e', 'Egg Bake', 4, 50]])
      await ctx.repo.saveRecipe(m.Recipe({ id, title: t, rating, createdAt: at, servings: 4, ingredients: [m.Ingredient({ text: '1 cup flour' })], directions: [m.Direction({ text: 'Mix.' })] }));
  });
  const ok = (m) => console.log('ok  - ' + m);
  const val = () => page.getAttribute('[data-testid=rating]', 'data-value');
  await page.evaluate(() => window.__app.nav.go('detail', { id: 'a' })); await page.waitForSelector('[data-testid=rating]'); await page.waitForTimeout(300);
  assert.equal(await val(), ''); assert.equal(await page.locator('[data-testid^="rating:"].on').count(), 0); assert.equal(await page.locator('[data-testid^="rating:"]').count(), 5); ok('an unrated recipe shows five outline stars');
  assert.equal(await page.getAttribute('[data-testid=rating]', 'aria-label'), 'Rating: not rated');
  await page.click('[data-testid="rating:4"]'); await page.waitForTimeout(200); assert.equal(await val(), '4'); assert.equal(await page.locator('[data-testid^="rating:"].on').count(), 4); ok('tap 4: four filled');
  assert.equal(await page.getAttribute('[data-testid=rating]', 'aria-label'), 'Rating: 4 of 5 stars'); assert.equal(await page.getAttribute('[data-testid="rating:4"]', 'aria-pressed'), 'true');
  await page.waitForTimeout(500);   // at once, it would be the second of two quick taps
  await page.click('[data-testid="rating:4"]'); await page.waitForTimeout(200); assert.equal(await val(), ''); ok('tap 4 again: back to blank');
  await page.click('[data-testid="rating:2"]'); await page.waitForTimeout(150); assert.equal(await val(), '2'); await page.click('[data-testid="rating:5"]'); await page.waitForTimeout(150); assert.equal(await val(), '5'); await page.click('[data-testid="rating:3"]'); await page.waitForTimeout(150); assert.equal(await val(), '3'); ok('changes at any time');
  const box = await page.locator('[data-testid="rating:1"]').boundingBox(); assert.ok(box.width >= 44 && box.height >= 44, `star size ${box.width}x${box.height}`); ok('each star is at least 44 px');
  // under the title, above the Prep tiles
  const t = await page.locator('[data-testid=detail-title]').boundingBox(), st = await page.locator('[data-testid=rating]').boundingBox(); assert.ok(st.y >= t.y + t.height - 2); ok('stars sit under the title');
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/rating-detail.png' });
  assert.equal(await page.evaluate(() => window.__app.ctx.repo.recipe('a').rating), 3);
  // leave and come back: still rated
  await page.evaluate(() => window.__app.nav.go('hub', {}, { root: true })); await page.waitForTimeout(300); await page.evaluate(() => window.__app.nav.go('detail', { id: 'a' })); await page.waitForSelector('[data-testid=rating]'); assert.equal(await val(), '3'); ok('the rating is kept');
  // collection cards
  await page.evaluate(() => window.__app.nav.go('collection', {}, { root: true })); await page.waitForSelector('[data-testid^=recipe-card]'); await page.waitForTimeout(300);
  const mini = async (id) => page.locator(`[data-testid="recipe-card:${id}"] [data-testid=rating-mini]`).count();
  assert.equal(await mini('a'), 1); assert.equal(await mini('b'), 1); await page.evaluate(() => window.__app.ctx.repo.setRating('b', null)); await page.waitForTimeout(300); assert.equal(await mini('b'), 0); ok('cards show small stars only when rated');
  assert.ok((await page.getAttribute('[data-testid="recipe-card:c"]', 'aria-label')).includes('Rated 5 of 5 stars')); ok('the card is announced with its rating');
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/rating-cards.png' });
  // Top rated
  await page.click('text=Sort & filter'); await page.waitForSelector('text=Sort by');
  const chips = await page.$$eval('.chips .chip', (els) => els.map((e) => e.textContent.replace('✓ ', '').trim())); assert.ok(chips.includes('Top rated')); assert.ok(!chips.includes('Lowest rated first')); ok('the Top rated chip is in Sort by');
  await page.click('.chip:has-text("Top rated")'); await page.waitForTimeout(250);
  await page.click('text=Done'); await page.waitForTimeout(300);
  const order = await page.$$eval('[data-testid^="recipe-card:"]', (els) => els.map((e) => e.getAttribute('data-testid').split(':')[1]));
  assert.deepEqual(order, ['c', 'e', 'd', 'a', 'b'], order.join()); ok('order: 5 stars, then 4 (newest first), then 3, then unrated');
  assert.equal(await page.evaluate(() => window.__app.ctx.prefs.sortOrder), 'TOP_RATED'); ok('the sort is remembered');
  assert.deepEqual(errors, [], errors.join('\n'));
  await browser.close(); srv.close(); console.log('rating e2e passed');
})().catch((e) => { console.error('FAILED', e.message || e); process.exit(1); });
