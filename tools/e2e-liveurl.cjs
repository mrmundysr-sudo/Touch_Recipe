// Paste Recipe URL, end to end in the app (a fake native bridge): recipe data found -> the recipe is filled in and Review & Save opens;
// not found -> the live in-app browser opens on the page, and what the person selects goes to Recipe Rescue.
// Run: node tools/e2e-liveurl.cjs
const { chromium } = require('playwright'); const assert = require('assert');
const ld = '<html><head><title>Pasta</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Best Pasta","recipeIngredient":["1 lb spaghetti","2 tbsp olive oil"],"recipeInstructions":[{"@type":"HowToStep","text":"Boil pasta 9 minutes."},{"@type":"HowToStep","text":"Toss with oil."}]}</script></head><body><h1>Best Pasta</h1><p>Boil pasta 9 minutes.</p></body></html>';
const plain = '<html><head><title>Smoky Chili</title></head><body><h1>Smoky Chili</h1><p>Nobody ever wrote it down.</p></body></html>';
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await ctx.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  // the native bridge: the live browser answers with a selection; the video bridge only has to exist (it turns on the blue-word review)
  await page.addInitScript(() => {
    window.__liveCalls = [];
    window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: () => true, convertFileSrc: (u) => u, Plugins: {
      TouchRecipeBrowser: { open: async () => ({ cancelled: true }), openLive: async (o) => { window.__liveCalls.push(o.url); return window.__liveAnswer || { cancelled: true }; } },
      TouchRecipeVideo: { saveImage: async () => ({ path: '/tmp/x.jpg' }), deleteFiles: async () => ({ deleted: 0 }) } } };
  });
  await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app); await page.waitForFunction(() => window.__app.nav.current?.name === 'hub', null, { timeout: 15000 });
  await page.getByText("Let's cook").click(); await page.waitForTimeout(400);
  const setPage = (html) => page.evaluate((h) => { window.__app.ctx.importer.fetcher.fetchPage = async (u) => ({ kind: 'page', body: h, finalUrl: u }); }, html);
  const openUrlSheet = async () => { await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600); await page.evaluate(() => document.querySelector('[data-art="url"]').dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true }))); await page.waitForSelector('[data-testid=url-field]'); };
  const route = () => page.evaluate(() => window.__app.nav.current?.name);

  // 1) a page without recipe data: the live browser opens on that page, and the selection reaches Recipe Rescue
  await setPage(plain);
  await page.evaluate(() => { window.__liveAnswer = { url: 'https://example.com/chili', title: 'Smoky Chili', count: 30, lines: [
    { cat: 'title', text: 'Smoky Weeknight Chili' }, { cat: 'ingredients', text: '2 tablespoons olive oil' }, { cat: 'ingredients', text: '1 large onion, diced' },
    { cat: 'steps', text: 'Heat the oil in a large pot over medium heat and cook the onion until soft.' }] }; });
  await openUrlSheet(); await page.fill('[data-testid=url-field]', 'https://example.com/chili'); await page.locator('[data-testid=url-import]').click();
  await page.waitForFunction(() => window.__app.nav.current?.name === 'rescue', null, { timeout: 15000 });
  assert.deepStrictEqual(await page.evaluate(() => window.__liveCalls), ['https://example.com/chili'], 'the live browser opened on the pasted address');
  await page.waitForFunction(async () => (await window.__app.ctx.drafts.list()).length > 0);
  const d = await page.evaluate(async () => { const x = (await window.__app.ctx.drafts.list())[0]; return { title: x.recipe.title,   // Rescue has taken it over: it is one of the unfinished recipes now
    ing: x.recipe.ingredients.filter((i) => !i.header).length, dir: x.recipe.directions.filter((i) => !i.header).length, url: x.recipe.sourceUrl }; });
  assert.deepStrictEqual(d, { title: 'Smoky Weeknight Chili', ing: 2, dir: 1, url: 'https://example.com/chili' });
  console.log('ok  page without recipe data -> live page -> Recipe Rescue', JSON.stringify(d));
  const rescueText = await page.locator('body').innerText(); assert.ok(/Smoky Weeknight Chili/.test(rescueText), 'Rescue shows the selected title');
  assert.ok(await page.getByText('Create recipe').count() > 0, 'the existing Create recipe controls are there');

  // 2) the person closes the live browser without selecting: back on Import, nothing waiting
  await page.evaluate(() => { window.__app.ctx.importSession.clear(); window.__liveAnswer = { cancelled: true }; window.__liveCalls.length = 0; });
  await openUrlSheet(); await page.fill('[data-testid=url-field]', 'https://example.com/chili'); await page.locator('[data-testid=url-import]').click();
  await page.waitForFunction(() => window.__liveCalls.length === 1); await page.waitForTimeout(500);
  assert.strictEqual(await route(), 'import'); assert.strictEqual(await page.evaluate(() => window.__app.ctx.importSession.draft), null);
  console.log('ok  closing the live page leaves Import with nothing waiting');

  // 3) a page WITH recipe data: no word selection at all; the recipe is filled in and Review & Save opens; the live browser never opens
  await setPage(ld); await page.evaluate(() => { window.__liveCalls.length = 0; window.__app.ctx.importSession.clear(); });
  await openUrlSheet(); await page.fill('[data-testid=url-field]', 'https://example.com/pasta'); await page.locator('[data-testid=url-import]').click();
  await page.waitForFunction(() => window.__app.nav.current?.name === 'review', null, { timeout: 15000 });
  assert.strictEqual(await page.evaluate(() => window.__liveCalls.length), 0);
  const r = await page.evaluate(() => { const x = window.__app.ctx.importSession.draft.recipe; return { title: x.title, ing: x.ingredients.length, dir: x.directions.length }; });
  assert.deepStrictEqual(r, { title: 'Best Pasta', ing: 2, dir: 2 });
  await page.waitForSelector('[data-testid=title-field]'); assert.strictEqual(await page.inputValue('[data-testid=title-field]'), 'Best Pasta', 'Review & Save shows the recipe');
  console.log('ok  page with recipe data -> filled in and Review & Save, no word selection, no live browser', JSON.stringify(r));
  assert.deepStrictEqual(errors, [], 'no console errors: ' + errors.join(' | '));
  await browser.close(); srv.close(); console.log('live URL e2e passed');
})().catch((e) => { console.error(e); process.exit(1); });
