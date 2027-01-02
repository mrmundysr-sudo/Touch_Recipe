// Developer-only end-to-end check of Recipe Rescue, Unfinished Recipes and the kept Original in a phone-size Chromium.  node tools/e2e-rescue.cjs
const { chromium } = require('playwright');
const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0); const port = srv.address().port;
  const browser = await chromium.launch();
  const c = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await c.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
  const ok = (m) => console.log('ok  -', m);
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForTimeout(1500);
  const route = () => page.evaluate(() => window.__app.nav.current.name);
  const tid = (id) => page.locator(`[data-testid="${id}"]`);
  const sheetSend = async (label) => { await page.locator('.sheet .big-btn, .sheet button', { hasText: label }).first().click(); await page.waitForTimeout(250); };

  // a damaged import: text import keeps the original, then Recipe Rescue
  await page.evaluate(async () => {
    const { ctx, nav } = window.__app;
    const d = await ctx.importer.import({ type: 'text', text: 'Gran\'s Pancakes\nServes 4\nIngredients\n2 cups flour\n1 tbsp sugar\nA pinch of salt\nMethod\nMix the dry things together.\nAdd milk and whisk until smooth.\nCook on a hot pan until golden.' });
    ctx.importSession.draft = d; nav.go('import', {});
  });
  await page.waitForTimeout(800);
  await page.evaluate(() => window.__app.nav.go('rescue', {})); await page.waitForTimeout(900);
  assert.equal(await route(), 'rescue');
  assert.ok(await tid('ing-line').count() >= 3, 'ingredients shown'); ok('rescue opens with the imported lines');

  // delete a line, then undo
  const before = await tid('ing-line').count();
  await tid('ing-line').first().locator('[data-testid=line-menu]').click(); await page.waitForTimeout(250); await sheetSend('Delete line');
  assert.equal(await tid('ing-line').count(), before - 1); ok('delete line');
  await tid('rescue-undo').click(); await page.waitForTimeout(250);
  assert.equal(await tid('ing-line').count(), before); ok('undo restores it');

  // original tab: send text to ingredients
  await tid('tab-original').click(); await page.waitForTimeout(250);
  const n = await tid('orig-line').count(); assert.ok(n >= 5, 'original text lines');
  await tid('orig-line').nth(3).locator('.sp-text').click(); await page.waitForTimeout(150);
  await tid('send-selected').click(); await page.waitForTimeout(250); await sheetSend('Steps');
  await tid('tab-recipe').click(); await page.waitForTimeout(250);
  assert.ok(await tid('dir-line').count() >= 4, 'sent line became a step'); ok('send original line to Steps');

  // smart paste preview
  await tid('rescue-add').click(); await page.waitForTimeout(250); await tid('smart-paste').click(); await page.waitForTimeout(250);
  await tid('ask-field').fill('Ingredients\n1 egg\n1 cup milk\nDirections\nBeat the egg into the milk.'); await tid('ask-ok').click(); await page.waitForTimeout(300);
  await page.locator('.dialog button', { hasText: 'Add' }).last().click(); await page.waitForTimeout(300);
  assert.ok((await tid('ing-line').count()) >= before + 2); ok('smart paste adds lines after a preview');

  // leave and find it under Unfinished recipes
  await page.locator('[data-testid="back-chip"]').first().click(); await page.waitForTimeout(700);
  await page.evaluate(() => window.__app.nav.go('unfinished', {})); await page.waitForTimeout(700);
  assert.equal(await tid('unfinished-item').count(), 1); ok('draft waits under Unfinished recipes');
  await tid('unfinished-continue').click(); await page.waitForTimeout(900);
  assert.equal(await route(), 'rescue'); ok('continue reopens the draft');

  // create the recipe; the original stays with it
  await tid('rescue-create').click(); await page.waitForTimeout(900);
  assert.equal(await route(), 'detail'); ok('create recipe -> detail');
  const kept = await page.evaluate(async () => { const { ctx, nav } = window.__app; const id = nav.current.params.id; const o = await ctx.drafts.forRecipe(id); return o && o.source.kind; });
  assert.equal(kept, 'TEXT'); ok('original kept with the recipe');
  assert.equal(await page.evaluate(() => window.__app.ctx.drafts.count()), 0);
  await page.evaluate(() => window.__app.nav.go('original', { id: window.__app.nav.current.params.id })); await page.waitForTimeout(700);
  const words = await tid('original').innerText(); assert.ok(words.includes('2 cups flour') && words.includes('Cook on a hot pan until golden.')); ok('original viewer shows the kept text');
  // the stored copy of a card that is only a picture is really removed when that is asked for, and the one of a scan keeps its text
  const keep = (id, text) => page.evaluate(async ([id, text]) => { const { ctx, nav } = window.__app, c = document.createElement('canvas'); c.width = 600; c.height = 400; c.getContext('2d').fillRect(0, 0, 600, 400);
    const file = await ctx.drafts.saveFile(await new Promise((r) => c.toBlob(r, 'image/jpeg')), 'jpg'), recipe = await ctx.repo.saveRecipe({ ...ctx.repo.recipes()[0], id, title: id }); await ctx.drafts.link(recipe.id, { kind: 'IMAGE', url: null, files: [file], cleaned: [], text, dishPhoto: null }, []); nav.go('original', { id }); return file; }, [id, text]);
  for (const [id, text, left] of [['card', '', 'No original here'], ['scan', '2 cups flour', '2 cups flour']]) {
    const file = await keep(id, text); await tid('original-image').last().waitFor(); await page.waitForTimeout(500); await tid('original-remove').last().click(); await page.locator('.dialog button', { hasText: 'Remove' }).click(); await page.locator('.snack', { hasText: 'The stored copy is removed' }).waitFor(); await page.waitForTimeout(400);
    assert.ok((await tid('original').last().innerText()).includes(left)); assert.equal(await page.evaluate((n) => window.__app.ctx.drafts.file(n), file) ?? null, null); assert.equal(await tid('original-remove').count(), 0);
  }
  ok('the stored copy of an original is really removed, and its text stays');
  await page.screenshot({ path: process.env.SHOTS ? process.env.SHOTS + '/original.png' : '/dev/null' }).catch(() => {});

  // the page for cutting out a photo, on the smallest iPhone. The picture was as wide as the page there, so the two lower corners lay below the edge, where no finger could take them
  const c2 = await browser.newContext({ viewport: { width: 375, height: 667 }, hasTouch: true, isMobile: true }); const small = await c2.newPage(); const touch = await c2.newCDPSession(small);
  small.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); small.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await small.goto(`http://localhost:${port}/`); await small.waitForFunction(() => window.__app, null, { timeout: 15000 }); await small.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await small.waitForTimeout(1200);
  const at = (id) => small.locator(`[data-testid="${id}"]`), middle = async (id) => { const b = await at(id).boundingBox(); return [b.x + b.width / 2, b.y + b.height / 2]; };
  const finger = async ([x, y], [x2, y2]) => {
    const send = (type, px, py) => touch.send('Input.dispatchTouchEvent', { type, touchPoints: type === 'touchEnd' ? [] : [{ x: px, y: py }] });
    await send('touchStart', x, y); for (let i = 1; i <= 8; i++) { await send('touchMove', x + (x2 - x) * i / 8, y + (y2 - y) * i / 8); await small.waitForTimeout(16); } await send('touchEnd'); await small.waitForTimeout(500);
  };
  const inReach = () => small.evaluate(() => ['tl', 'tr', 'br', 'bl'].filter((k) => { const e = document.querySelector(`[data-testid=crop-${k}]`), b = e.getBoundingClientRect(); return document.elementFromPoint((b.left + b.right) / 2, (b.top + b.bottom) / 2) === e; }).join(' '));
  await small.evaluate(async () => {
    const { ctx, nav } = window.__app; const R = await import('/js/engine/rescue.js'), { Recipe } = await import('/js/engine/models.js');
    window.__picture = (w, t) => { const cv = document.createElement('canvas'); cv.width = w; cv.height = t; const g = cv.getContext('2d'); g.fillStyle = '#f4ead6'; g.fillRect(0, 0, w, t); return new Promise((done) => cv.toBlob(done, 'image/jpeg')); };
    const name = await ctx.drafts.saveFile(await window.__picture(1200, 1600), 'jpg');
    const d = await ctx.drafts.save(R.newDraft({ recipe: Recipe({ title: 'Gran’s Pancakes' }), source: { ...R.emptySource(), kind: 'IMAGE', files: [name], text: 'Gran’s Pancakes' } })); nav.go('rescue', { draftId: d.id });
  });
  await at('rescue-photo').click(); await small.waitForTimeout(300); await small.locator('.sheet button', { hasText: 'Cut a photo out of the original' }).click(); await small.waitForTimeout(700);
  assert.equal(await inReach(), 'tl tr br bl', 'every corner can be taken'); if (process.env.SHOTS) await small.screenshot({ path: process.env.SHOTS + '/crop.png' });
  const says = () => at('crop-tl').getAttribute('aria-valuetext'), first = await says(); await at('crop-tl').focus(); await small.keyboard.press('ArrowRight'); const then = await says(); await small.keyboard.press('ArrowLeft'); assert.ok(first !== then && await says() === first, `${first} → ${then}`); ok('a corner is named, and moves with the arrow keys');
  const stage = await small.locator('.crop-stage').boundingBox(), on = (x, y) => [stage.x + stage.width * x, stage.y + stage.height * y];
  await finger(await middle('crop-br'), on(0.6, 0.7)); await finger(await middle('crop-bl'), on(0.2, 0.7));
  await at('crop-auto').click(); await small.waitForFunction(() => document.querySelector('[data-testid=crop-note]').textContent.startsWith('No photo could be told apart'));
  await at('crop-keep').click(); await small.waitForTimeout(900);
  const cut = await small.evaluate(async () => { const { ctx } = window.__app; const d = (await ctx.drafts.list())[0]; const i = await createImageBitmap(await (await fetch(await ctx.photos.url(d.recipe.photo))).blob()); return i.width / i.height; });
  assert.ok(Math.abs(cut - (0.4 * 1200) / (0.6 * 1600)) < 0.03, `the part that was marked became the picture (${cut})`); ok('on a small iPhone every corner can be pulled, and the marked part becomes the picture');
  await small.evaluate(async () => { const make = URL.createObjectURL, drop = URL.revokeObjectURL; window.__held = new Set(); URL.createObjectURL = (b) => { const u = make.call(URL, b); window.__held.add(u); return u; }; URL.revokeObjectURL = (u) => { window.__held.delete(u); drop.call(URL, u); }; (await import('/js/screens/crop.js')).cropSheet(await window.__picture(1000, 3600), { title: 'A very long page', onDone() {} }); }); await small.waitForTimeout(700);
  assert.equal(await inReach(), 'tl tr'); const room = await at('crop-room').boundingBox(); await finger([room.x + room.width / 2, room.y + room.height * 0.8], [room.x + room.width / 2, room.y + room.height * 0.1]);
  assert.equal(await inReach(), 'br bl', 'a very long page is scrolled with a finger on the picture'); ok('a very long page is scrolled to its lower corners');
  await small.locator('.sheet button', { hasText: 'Cancel' }).click(); await small.waitForTimeout(500); assert.equal(await small.evaluate(() => window.__held.size), 0); ok('a cut that is given up lets go of its picture');

  assert.deepEqual(errors, [], 'no console errors: ' + errors.join('\n'));
  await browser.close(); srv.close(); console.log('rescue e2e passed');
})().catch((e) => { console.error('FAILED', e); process.exit(1); });
