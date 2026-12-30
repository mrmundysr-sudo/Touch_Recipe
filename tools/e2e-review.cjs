// The page where a recipe is looked over, written and corrected, with a real keyboard: node tools/e2e-review.cjs
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch(); const context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await context.newPage(); const errors = []; const ok = (m) => console.log('ok  -', m);
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  const start = async () => { await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 }); await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; document.querySelector('[data-testid=welcome-done]')?.click(); }); };
  await start();
  const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms) => page.waitForTimeout(ms), route = () => page.evaluate(() => window.__app.nav.current?.name);
  const rows = (tag) => page.locator(`[data-testid^="${tag}:row:"]`), ing = (n) => q(`ing-rows:row:${n}`).locator('textarea'), dir = (n) => q(`dir-rows:row:${n}`).locator('textarea');
  const caret = (t, n) => t.evaluate((x, i) => x.setSelectionRange(i, i), n), snack = () => page.locator('.snack').last();
  await page.evaluate(async () => { const m = await import('/js/engine/models.js'); const { ctx, nav } = window.__app;
    ctx.importSession.draft = { recipe: m.Recipe({ title: 'Test Soup', servings: 4, ingredients: ['0.33333334326744 cup diced pepper', '1 1/2 cups stock', '2 cloves garlic'].map((text) => m.Ingredient({ text })), directions: [m.Direction({ text: 'Chop.', image: 'chop.jpg' }), m.Direction({ text: 'Simmer for 10 minutes.', timerSeconds: 600 })] }), warnings: [], confidence: 'HIGH', method: 'JSON_LD', source: { kind: 'WEB', url: 'https://example.com/soup', files: [], text: 'x', capturedAt: 1, cleaned: [], dishPhoto: null }, imageCandidates: [], unplaced: [] };
    nav.go('review'); });
  await q('ing-rows:row:0').waitFor();
  assert.equal(await page.evaluate(() => [...document.querySelectorAll('.pp *')].filter((e) => { const o = getComputedStyle(e).overflowY; return (o === 'auto' || o === 'scroll') && !e.classList.contains('pp-body') && e.scrollHeight > e.clientHeight + 2; }).length), 0); ok('one page that scrolls, no small scrolling boxes in it');
  await page.evaluate(() => { const b = document.querySelector('.pp-body'); b.scrollTop = b.scrollHeight; }); const save = await page.locator('[data-art=save]').boundingBox(); assert.ok(save && save.y + save.height <= 844 && save.y > 400); await page.evaluate(() => { document.querySelector('.pp-body').scrollTop = 0; }); ok('Save stays in view');

  await ing(1).click(); await ing(1).fill('1 1/2 cups stock'); await q('title-field').click(); assert.equal(await ing(1).inputValue(), '1½ cups stock'); ok('an amount is tidied when the line is left');
  await ing(0).click(); await page.keyboard.press('Control+End'); await page.keyboard.press('Enter'); await wait(150); assert.equal(await rows('ing-rows').count(), 4); assert.equal(await page.evaluate(() => document.activeElement.value), ''); ok('Enter adds a line below and the cursor is in it');
  for (const b of await q('ing-rows:row:1').locator('button:visible').all()) { const x = await b.boundingBox(); assert.ok(x.height >= 44 && x.width >= 36, `a control is ${Math.round(x.width)}x${Math.round(x.height)}`); }
  await page.locator('[aria-label="Move this line down"]:visible').click(); await wait(120); assert.equal(await ing(1).inputValue(), '1½ cups stock'); await page.locator('[aria-label="Move this line up"]:visible').click(); await wait(120); assert.equal(await ing(2).inputValue(), '1½ cups stock'); ok('a line moves down and up again, and keeps the cursor');
  await page.getByLabel('Delete ingredient 2', { exact: true }).click(); await wait(150); assert.equal(await rows('ing-rows').count(), 3); assert.equal(await page.locator('.snack').count(), 0); ok('an empty line goes without a word');
  await page.getByLabel('Delete ingredient 3', { exact: true }).click(); await wait(150); assert.equal(await rows('ing-rows').count(), 2); assert.match(await snack().innerText(), /Removed ingredient 3/); await snack().locator('button').click(); await wait(150); assert.equal(await ing(2).inputValue(), '2 cloves garlic'); ok('a written line that was deleted comes back with Undo');

  await dir(1).click(); await caret(dir(1), 6); await page.keyboard.press('Enter'); await wait(150); assert.deepEqual([await dir(1).inputValue(), await dir(2).inputValue()], ['Simmer', 'for 10 minutes.']); assert.equal(await page.evaluate(() => document.activeElement.selectionStart === 0 && document.activeElement.value === 'for 10 minutes.'), true); ok('Enter in the middle of a step cuts it in two');
  await page.keyboard.press('Backspace'); await wait(150); assert.equal(await dir(1).inputValue(), 'Simmer for 10 minutes.'); assert.equal(await page.evaluate(() => document.activeElement.selectionStart), 'Simmer '.length); assert.match(await snack().innerText(), /Joined with the line above/); await snack().locator('button').click(); await wait(150); assert.equal(await rows('dir-rows').count(), 3); ok('Backspace at the start joins it again, with Undo');
  await dir(2).click(); await caret(dir(2), 0); await page.keyboard.press('Backspace'); await wait(150); await dir(0).click(); await caret(dir(0), 0); await page.keyboard.press('Backspace'); await wait(150); assert.equal(await rows('dir-rows').count(), 2); ok('nothing happens above the first line');
  await q('dir-rows:row:1').locator('.line-grip').focus(); await page.keyboard.press('ArrowUp'); await wait(150); assert.equal(await dir(0).inputValue(), 'Simmer for 10 minutes.'); await page.keyboard.press('ArrowDown'); await wait(150); assert.equal(await dir(0).inputValue(), 'Chop.'); ok('lines move with the arrow keys, too');
  await q('ing-rows:row:0').scrollIntoViewIfNeeded(); await wait(200);
  const grip = await q('ing-rows:row:0').locator('.line-grip').boundingBox(), below = await q('ing-rows:row:1').boundingBox(); await page.mouse.move(grip.x + 15, grip.y + 20); await page.mouse.down(); for (let i = 1; i <= 10; i++) await page.mouse.move(grip.x + 15, grip.y + 20 + (below.height + 8) * i / 10); await page.mouse.up(); await wait(200); assert.equal(await ing(1).inputValue(), '⅓ cup diced pepper'); ok('a line can be dragged by its handle');

  await wait(600); await start(); await page.evaluate(() => window.__app.nav.go('import')); await q('waiting-bar').waitFor(); assert.match(await q('waiting-bar').innerText(), /Still being written[\s\S]*Test Soup/); await q('waiting-bar').click(); await q('ing-rows:row:1').waitFor(); assert.equal(await ing(1).inputValue(), '⅓ cup diced pepper'); ok('after the app was closed, everything that was corrected is still there');
  await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/review-page.png` });
  await page.locator('[data-art=save]').click(); await page.waitForFunction(() => window.__app.nav.current?.name === 'detail');
  const saved = await page.evaluate(async () => { const { ctx } = window.__app, r = ctx.repo.recipes().find((x) => x.title === 'Test Soup'); return { ing: r.ingredients.map((i) => i.text), image: r.directions[0].image, timer: r.directions[1].timerSeconds, original: (await ctx.drafts.forRecipe(r.id))?.source.url, open: ctx.editor.open, waiting: ctx.importSession.draft, left: await ctx.drafts.count() }; });
  assert.deepEqual(saved, { ing: ['1½ cups stock', '⅓ cup diced pepper', '2 cloves garlic'], image: 'chop.jpg', timer: 600, original: 'https://example.com/soup', open: null, waiting: null, left: 0 }); ok('saved as corrected, with the step’s picture and the page it came from; nothing is left waiting');

  await wait(400);   // the page before it has gone
  await page.evaluate(() => { const { ctx, nav } = window.__app; nav.go('review', { edit: ctx.repo.recipes()[0].id }); }); await q('title-field').waitFor(); await wait(300); await q('title-field').fill('Better Soup'); await q('back-chip').click(); await wait(300); await page.locator('[data-testid=discard]').click(); await wait(500);
  assert.equal(await page.evaluate(() => window.__app.ctx.repo.recipes()[0].title), 'Test Soup'); assert.notEqual(await route(), 'review'); ok('a change that is thrown away changes nothing');
  assert.deepEqual(errors, []); console.log('review e2e passed'); await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
