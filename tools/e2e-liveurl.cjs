// Paste Recipe URL, end to end in the app (a fake native bridge): recipe data found -> the recipe is filled in and Review & Save opens;
// not found -> the live in-app browser opens on the page, and what the person selects goes to Recipe Rescue.
// Run: node tools/e2e-liveurl.cjs
const { chromium } = require('playwright'); const assert = require('assert');
const ld = '<html><head><title>Pasta</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Best Pasta","recipeIngredient":["1 lb spaghetti","2 tbsp olive oil"],"recipeInstructions":[{"@type":"HowToStep","text":"Boil pasta 9 minutes."},{"@type":"HowToStep","text":"Toss with oil."}]}</script></head><body><h1>Best Pasta</h1><p>Boil pasta 9 minutes.</p></body></html>';
const plain = '<html><head><title>Smoky Chili</title></head><body><h1>Smoky Chili</h1><p>Nobody ever wrote it down.</p></body></html>';
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await ctx.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  // the native bridge: the live browser answers with a selection; the video bridge only has to exist (it turns on the blue-word review)
  await page.addInitScript(() => {
    window.__liveCalls = []; window.__asks = [];
    window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: () => true, convertFileSrc: (u) => u, Plugins: {
      TouchRecipeBrowser: { open: async () => window.__openAnswer || { cancelled: true }, copiedLink: async () => ({ link: !!window.__copied, change: window.__copied || 3 }),
        openLive: async (o) => { window.__liveCalls.push(o.url); window.__asks.push(o); const a = window.__liveAnswer; return (Array.isArray(a) ? a.shift() : a) || { cancelled: true }; } },
      TouchRecipeVideo: { saveImage: async () => ({ path: '/tmp/x.jpg' }), deleteFiles: async () => ({ deleted: 0 }) } } };
  });
  await page.route(/^https:\/\/([a-z]+\.)?example(\.com)?\//, (r) => r.fulfill({ status: 404, body: '' }));   // invented addresses never leave this machine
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

  // 4) a site that turns the plain request away opens in the browser here, and is brought in by itself as soon as it shows a complete recipe
  const whole = { html: ld.replace('Best Pasta"', 'Shy Pasta"'), url: 'https://shy.example/pasta', title: 'Pasta' }, idle = () => page.evaluate(() => { window.__liveCalls.length = 0; window.__asks.length = 0; window.__app.ctx.importSession.clear(); });
  await idle(); await page.evaluate((w) => { window.__app.ctx.importer.fetcher.fetchPage = async () => ({ kind: 'blocked', message: 'This site turned us away.' }); window.__liveAnswer = w; }, whole);
  await openUrlSheet(); await page.fill('[data-testid=url-field]', 'https://shy.example/pasta'); await page.locator('[data-testid=url-import]').click();
  await page.waitForFunction(() => window.__app.nav.current?.name === 'review' && document.querySelector('[data-testid=title-field]')?.value === 'Shy Pasta', null, { timeout: 15000 });
  assert.deepStrictEqual(await page.evaluate(() => window.__asks.map((a) => [a.url, a.whole, a.readIt, a.note])), [['https://shy.example/pasta', true, true, '']]);
  const shy = await page.evaluate(() => { const d = window.__app.ctx.importSession.draft; return [d.recipe.sourceUrl, d.source.kind, d.source.url, /Boil pasta/.test(d.source.text)]; }); assert.deepStrictEqual(shy, ['https://shy.example/pasta', 'WEB', 'https://shy.example/pasta', true]);
  console.log('ok  a page that opens only for a real browser is read from the browser here, and keeps its address and words');

  // 5) only half of the recipe is in the page's data: the words are picked on the page, and what the data had is not lost
  await idle(); await page.evaluate((w) => { window.__liveAnswer = [{ ...w, html: w.html.replace(/"recipeInstructions".*?\]/, '"image":"x.jpg"').replace('Boil pasta 9 minutes.</p>', '</p>') }, { url: w.url, title: 'Pasta', count: 8, lines: [{ cat: 'title', text: 'Shy Pasta' }, { cat: 'ingredients', text: '1 lb spaghetti' }, { cat: 'steps', text: 'Boil pasta 9 minutes.' }] }]; }, whole);
  await openUrlSheet(); await page.fill('[data-testid=url-field]', 'https://shy.example/pasta'); await page.locator('[data-testid=url-import]').click(); await page.waitForFunction(() => window.__app.nav.current?.name === 'rescue', null, { timeout: 15000 });
  const asks = await page.evaluate(() => window.__asks.map((a) => [a.whole, a.readIt, a.note])); assert.strictEqual(asks.length, 2); assert.deepStrictEqual(asks[1].slice(0, 2), [false, false]); assert.match(asks[1][2], /Only part of the recipe is in the page’s data/);
  console.log('ok  half a recipe in the data -> the page again, this time to pick the words');

  // 6) Browse for a recipe: "Bring it in" on any page that carries one
  await idle(); await page.evaluate((w) => { window.__openAnswer = { ...w, html: w.html.replace('Shy Pasta"', 'Found Pasta"') }; }, whole); await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(500); await page.evaluate(() => document.querySelector('[data-art="browse"]').dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true })));
  await page.waitForFunction(() => window.__app.nav.current?.name === 'review' && document.querySelector('[data-testid=title-field]')?.value === 'Found Pasta', null, { timeout: 15000 }); console.log('ok  a recipe found while browsing comes in with one tap');

  // 7) an address copied in Safari is offered as soon as the page is there; the words are read only after the tap; it is offered once
  await idle(); await setPage(ld); await page.evaluate(async () => { window.__copied = 7; await navigator.clipboard.writeText('Try this! https://example.com/pasta'); window.__read = 0; const real = navigator.clipboard.readText.bind(navigator.clipboard); navigator.clipboard.readText = () => { window.__read++; return real(); }; window.__app.nav.go('import'); });
  await page.waitForTimeout(400); const bar = page.locator('[data-testid=copied-bar]'); await bar.waitFor(); await page.waitForTimeout(400); assert.match(await bar.innerText(), /You copied a web address\s+Bring in its recipe\?/); assert.strictEqual(await page.evaluate(() => window.__read), 0); await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/copied.png` });
  await page.locator('[data-testid=copied-go]').click(); await page.waitForFunction(() => window.__app.nav.current?.name === 'review' && document.querySelector('[data-testid=title-field]')?.value === 'Best Pasta', null, { timeout: 15000 });
  await idle(); await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600); assert.strictEqual(await bar.isVisible(), false); await page.evaluate(() => { window.__copied = 8; document.dispatchEvent(new Event('visibilitychange')); }); await bar.waitFor(); await page.locator('[data-testid=copied-away]').click(); await page.waitForTimeout(200); assert.strictEqual(await bar.isVisible(), false); assert.strictEqual(await page.evaluate(() => window.__read), 1);
  console.log('ok  a copied address is offered once, read only after the tap, and can be put away');
  assert.deepStrictEqual(errors.filter((e) => !/status of 404/.test(e)), [], 'no console errors: ' + errors.join(' | '));
  await browser.close(); srv.close(); console.log('live URL e2e passed');
})().catch((e) => { console.error(e); process.exit(1); });
