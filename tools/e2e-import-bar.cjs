// Bringing a recipe in: the web address first, every other way still there, and the slip that says what still waits. node tools/e2e-import-bar.cjs
const { chromium } = require('playwright'); const assert = require('assert');
const PAGE = '<html><head><title>Pasta</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Best Pasta","recipeIngredient":["1 lb spaghetti","2 tbsp olive oil"],"recipeInstructions":[{"@type":"HowToStep","text":"Boil the pasta for 9 minutes."},{"@type":"HowToStep","text":"Toss with the oil."}]}</script></head><body></body></html>';
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), url = `http://localhost:${srv.address().port}`;
  const browser = await chromium.launch(); const context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true, permissions: ['clipboard-read', 'clipboard-write'] });
  const page = await context.newPage(); const errors = [], ok = (m) => console.log('ok  -', m);
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto(url); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
  const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms) => page.waitForTimeout(ms), route = () => page.evaluate(() => window.__app.nav.current?.name), art = async (id) => { await page.locator(`button[data-art="${id}"]`).evaluate((e) => e.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 0 }))); await wait(450); };
  const copy = (t) => page.evaluate((x) => navigator.clipboard.writeText(x), t), go = async (name) => { await page.evaluate((n) => window.__app.nav.go(n), name); await wait(500); }, bar = q('waiting-bar'), drafts = () => page.evaluate(async () => (await window.__app.ctx.drafts.list()).map((d) => d.recipe.title));
  await page.evaluate((body) => { window.__pages = []; window.__app.ctx.prefs.welcomeSeen = true; document.querySelector('[data-testid=welcome-done]')?.click(); window.__app.ctx.importer.fetcher.fetchPage = async (u) => { window.__pages.push(u); return { kind: 'page', body, finalUrl: u }; }; }, PAGE);

  await go('import'); assert.equal(await bar.isVisible(), false); ok('nothing waits on a fresh start');
  assert.equal(await page.locator('.start-here text').textContent(), 'On a website? Start here'); assert.match(await page.locator('button[data-art=url]').getAttribute('aria-label'), /easiest way when the recipe is on a website/); for (const id of ['url', 'text', 'scan', 'file', 'browse', 'share']) assert.equal(await page.locator(`button[data-art="${id}"]`).count(), 1); ok('the web address is pointed out, on the page and for VoiceOver; the other five ways are all there');

  await copy('  '); await art('url'); assert.match(await q('url-import').innerText(), /Paste and bring it in/); await q('url-import').click(); await wait(200); assert.match(await page.locator('.form-error').innerText(), /Nothing is copied yet/);
  await copy('my shopping list'); await q('url-field').fill(''); await q('url-import').click(); await wait(200); assert.match(await page.locator('.form-error').innerText(), /not a web address/); await q('url-field').fill('');
  await copy('Look at this! https://example.com/pasta.'); await q('url-import').click(); await q('result-continue').waitFor(); assert.deepEqual(await page.evaluate(() => window.__pages), ['https://example.com/pasta']); assert.equal(await q('result-headline').innerText(), 'We found a recipe'); ok('one touch pastes the copied address and brings the recipe in; anything else is explained');
  await page.keyboard.press('Escape'); await wait(400); assert.match(await bar.innerText(), /Just brought in\s+Best Pasta/); await bar.click(); await wait(500); assert.equal(await route(), 'review'); await page.waitForFunction(() => document.querySelector('[data-testid=title-field]')?.value === 'Best Pasta'); ok('put away, it waits on the slip; the slip opens it');

  // the next one comes: the first is kept
  await page.evaluate(() => window.__app.nav.go('hub')); await wait(400); await go('import'); await art('text'); await q('text-field').fill('https://example.com/other'); await q('text-import').click(); await q('result-continue').waitFor(); assert.equal(await page.evaluate(() => window.__pages.at(-1)), 'https://example.com/other'); assert.match(await page.locator('.snack').innerText().catch(() => ''), /^$|kept under Unfinished/); assert.deepEqual(await drafts(), ['Best Pasta']); ok('words that are nothing but an address bring in the page; the recipe before it moved to Unfinished recipes');
  await q('result-later').click(); await wait(500); assert.equal((await drafts()).length, 2); assert.match(await bar.innerText(), /To finish\s+2 unfinished recipes/); await bar.click(); await wait(500); assert.equal(await route(), 'unfinished'); assert.equal(await q('unfinished-item').count(), 2); ok('saved for later, both are on the page of unfinished recipes');

  // a blank card
  await go('import'); await art('text'); await q('write-blank').click(); await wait(600); assert.equal(await route(), 'review'); assert.equal(await page.locator('.pp-title').innerText(), 'New recipe'); await q('title-field').fill('Aunt May’s Rolls'); await wait(600); await page.evaluate(() => window.__app.nav.go('import')); await wait(600); assert.match(await bar.innerText(), /Still being written[\s\S]*Aunt May’s Rolls/); ok('a blank card is there for writing, and what was written waits');

  // words typed and not brought in are still there
  await art('text'); await q('text-field').fill('Half a recipe'); await page.keyboard.press('Escape'); await wait(400); await art('text'); assert.equal(await q('text-field').inputValue(), 'Half a recipe'); await q('use-address').click(); await wait(500); assert.equal(await q('url-field').count(), 1); ok('typed words outlive a closed sheet; from there the web address is one tap away'); await page.keyboard.press('Escape'); await wait(300);

  // a page that is offline
  await page.evaluate(() => { window.__app.ctx.importer.fetcher.fetchPage = async () => ({ kind: 'failed', message: 'There is no connection right now.', offline: true }); }); await art('url'); await q('url-field').fill('example.com/soup'); await q('url-import').click(); await q('import-error').waitFor(); assert.match(await q('import-result').innerText(), /You seem to be offline[\s\S]*Nothing was saved/); assert.equal(await q('result-retry').count(), 1); ok('offline is said plainly, with a way to try again');
  await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/import-bar.png` });

  // very large text: a list instead of the painting
  await page.keyboard.press('Escape'); await page.evaluate(() => { window.__app.ctx.prefs.setTextSize('XLARGE'); window.__app.nav.go('hub'); }); await wait(400); await go('import'); assert.equal(await page.locator('.action-row').count(), 6); assert.match(await page.locator('.action-row').first().innerText(), /Paste a web address\s+The easiest way/); await q('art:url').click(); await wait(400); assert.equal(await q('url-field').count(), 1); ok('at very large text the six ways are a list, the web address first');
  assert.deepEqual(errors, []); console.log('import e2e passed'); await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
