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

  // another group is a change like any other: it is never dropped without a question
  await page.evaluate(() => { const { ctx, nav } = window.__app; nav.go('review', { edit: ctx.repo.recipes()[0].id }); }); await q('review-categories').waitFor(); await wait(300);
  const group = q('review-categories').locator('button').first(), named = (await group.innerText()).trim(); await group.click(); await wait(150); await q('back-chip').click(); await page.locator('.dialog-title', { hasText: 'Save your changes?' }).waitFor(); await q('dialog-confirm').click(); await page.waitForFunction(() => window.__app.nav.current?.name === 'detail');
  assert.deepEqual(await page.evaluate(() => { const { repo } = window.__app.ctx; return repo.recipes()[0].categoryIds.map((id) => repo.categories().find((c) => c.id === id).name); }), [named]); await wait(400);
  await page.evaluate(() => { const { ctx, nav } = window.__app; nav.go('review', { edit: ctx.repo.recipes()[0].id }); }); await q('review-categories').waitFor(); await wait(300); await group.click(); await wait(700); await group.click(); await wait(150); await q('back-chip').click(); await page.waitForFunction(() => window.__app.nav.current?.name !== 'review'); assert.equal(await page.locator('.dialog').count(), 0); ok('whoever changes only the group is asked before leaving; whoever changed it back is not');

  // a full phone: it is said, nothing is called kept that is not, and the words stay on the page
  await wait(400); await page.evaluate(() => { window.__app.ctx.drafts.backend.putDraft = async () => { throw new DOMException('No room', 'QuotaExceededError'); }; window.__app.nav.go('review'); }); await q('title-field').waitFor(); await wait(300);
  await q('title-field').fill('Full Phone Pie'); await wait(700); assert.match(await snack().innerText(), /can’t be kept as you go/);
  await q('back-chip').click(); await q('dialog-confirm').click(); await wait(300); assert.match(await snack().innerText(), /couldn’t be kept for later/); assert.deepEqual([await route(), await q('title-field').inputValue()], ['review', 'Full Phone Pie']);
  await page.evaluate(() => { delete window.__app.ctx.drafts.backend.putDraft; }); await q('back-chip').click(); await q('dialog-confirm').click(); await page.waitForFunction(() => window.__app.nav.current?.name !== 'review'); await wait(200); assert.match(await snack().innerText(), /Kept for later/);
  assert.equal(await page.evaluate(() => window.__app.ctx.editor.open?.recipe.title), 'Full Phone Pie'); await page.evaluate(() => window.__app.ctx.editor.clear()); await wait(400); ok('on a full phone it says so, and nothing is called kept that is not');

  // "Undo" when another recipe was begun meanwhile: that one waits with the unfinished recipes, once, and nothing is said about a full phone
  const both = () => page.evaluate(async () => { const { ctx } = window.__app; return [ctx.editor.open?.recipe.title ?? null, [...document.querySelectorAll('[data-testid=title-field]')].pop()?.value, ...(await ctx.drafts.list()).map((d) => d.recipe.title)]; }), undo = async () => { await page.locator('.snack button', { hasText: 'Undo' }).last().click(); await wait(700); };
  const begin = async (title) => { await page.evaluate(() => window.__app.nav.go('review', {})); await wait(350); await q('title-field').last().fill(title); }, tidy = () => page.evaluate(async () => { const { ctx, nav } = window.__app; for (const d of await ctx.drafts.list()) await ctx.drafts.discard(d.id); await ctx.editor.clear(); nav.go('import'); });
  for (const pause of [600, 20]) {
    await begin('Apple Cake'); await wait(600); await q('back-chip').last().click(); await wait(250); await page.locator('[data-testid=discard]').click(); await wait(300); await begin('Pear Tart'); await wait(pause); await undo();
    assert.deepEqual(await both(), ['Apple Cake', 'Apple Cake', 'Pear Tart'], `${pause} ms after the last letter`); assert.equal(await page.locator('.snack', { hasText: 'full' }).count(), 0);
    if (pause === 600) { await tidy(); await wait(400); }
  }
  ok('Undo brings a discarded recipe back, and the one that was begun meanwhile is kept, too');
  await start(); assert.deepEqual((await both()).filter(Boolean), ['Apple Cake', 'Pear Tart'], 'after the app was closed'); await page.evaluate(() => window.__app.nav.go('review', {})); await q('restored').waitFor(); await wait(300); await q('start-over').click(); await wait(300); assert.equal(await q('title-field').inputValue(), '');
  await q('back-chip').click(); await wait(350); await begin('Plum Jam'); await undo(); assert.deepEqual((await both()).sort(), ['Apple Cake', 'Apple Cake', 'Pear Tart', 'Plum Jam']); await tidy(); await wait(400); ok('the same after “Start over”, when its page was left');

  // "1/2 teaspoon" that lost the line of its fraction on the way: the words stay, and a mark says what they may mean
  await page.evaluate(async () => { const { parse } = await import('/js/engine/textparser.js'), { ctx, nav } = window.__app; ctx.importSession.draft = parse('Salted Butter Cookies\nIngredients\n2 cups flour\n12 teaspoon fine sea salt\nDirections\nMix everything and bake for 10 minutes.', 'OCR'); nav.go('review'); });
  await q('warn:ingredients').waitFor(); assert.equal(await ing(1).inputValue(), '12 teaspoon fine sea salt'); assert.equal(await q('warn:directions').count(), 0); await wait(500); if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/review-lost-line.png` });
  await q('warn:ingredients').click(); await page.locator('.dialog-text').waitFor(); await wait(300); assert.equal(await page.locator('.dialog-text').innerText(), '“12 teaspoon fine sea salt” may mean ½ teaspoon. Compare with the original.'); if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/review-lost-line-said.png` }); ok('an amount that lost the line of its fraction is marked, and nothing is changed by itself');
  assert.deepEqual(errors, []);

  // a recipe is saved on a phone without room: it is not called saved, what was written stays until it is stored, and then only that goes, not what was begun after it
  await q('dialog-confirm').click(); await wait(300);
  await page.evaluate(() => { const { repo } = window.__app.ctx; repo.backend.save = async () => { throw new DOMException('No room', 'QuotaExceededError'); }; }); await wait(600);
  const title = await q('title-field').inputValue(); await q('save-recipe').click(); await page.locator('.snack', { hasText: 'not stored on this phone yet' }).waitFor({ timeout: 6000 }); assert.equal(await route(), 'detail');
  assert.equal(await page.evaluate(() => window.__app.ctx.editor.open?.recipe.title), title); ok('a recipe that is not stored yet is not called saved, and what was written stays');
  await page.evaluate(async () => { const { ctx } = window.__app, { newId } = await import('/js/engine/models.js'); await ctx.editor.clear(); await ctx.editor.save({ editId: null, recipe: { ...ctx.repo.recipes()[0], id: newId(), title: 'Begun after it' }, sourceText: '', source: ctx.importSession.draft.source, imageCandidates: [], helpNotes: [] }); delete ctx.repo.backend.save; });
  await page.waitForFunction(() => !window.__app.ctx.repo.trouble, null, { timeout: 8000 }); await wait(300);   // it tries again by itself
  assert.deepEqual(await page.evaluate(() => { const { editor, importSession, repo } = window.__app.ctx; return [editor.open?.recipe.title, !!importSession.draft, repo.trouble]; }), ['Begun after it', false, null]); assert.ok(await page.evaluate((t) => window.__app.ctx.repo.recipes().some((r) => r.title === t), title)); ok('with room again it is stored, and what was begun meanwhile is still there');
  assert.ok(errors.length && errors.every((e) => /No room|save failed/.test(e)), 'only the faults made on purpose: ' + errors.join('\n'));
  console.log('review e2e passed'); await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
