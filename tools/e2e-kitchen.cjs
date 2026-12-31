// The kitchen, the first page: what a family's own day adds to it, and that every part of it leads somewhere. Run: node tools/e2e-kitchen.cjs
const { chromium } = require('playwright'); const fs = require('fs'), assert = require('assert'); const SHOTS = process.env.SHOTS;
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), browser = await chromium.launch(), errors = [];
  async function kitchen(w, h, more = {}) {
    const tag = `${w}x${h}${more.dark ? ' dark' : ''}${more.size ? ` ${more.size}` : ''}`, ok = (m) => console.log(`ok  - ${tag}: ${m}`);
    const c = await browser.newContext({ viewport: { width: w, height: h }, hasTouch: true, isMobile: true, colorScheme: more.dark ? 'dark' : 'light', permissions: ['clipboard-read', 'clipboard-write'] }), page = await c.newPage();
    page.on('pageerror', (e) => errors.push(`${tag}: ${e.message}`)); page.on('console', (m) => { if (m.type() === 'error' && !/example\.com/.test(m.location()?.url ?? '')) errors.push(`${tag}: ${m.text()}`); });
    await page.addInitScript(() => { window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: () => true, convertFileSrc: (u) => u, Plugins: { TouchRecipeBrowser: { copiedLink: async () => ({ link: !!window.__copied, change: window.__copied || 3 }) } } }; });
    await page.route(/^https:\/\/([a-z]+\.)?example(\.com)?\//, (r) => r.fulfill({ status: 404, body: '' }));   // invented addresses never leave this machine
    await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
    const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms) => page.waitForTimeout(ms), route = () => page.evaluate(() => window.__app.nav.current?.name), run = (f, a) => page.evaluate(f, a), shot = async (n) => { if (SHOTS) { fs.mkdirSync(SHOTS, { recursive: true }); await page.screenshot({ path: `${SHOTS}/kitchen-${tag.replace(/ /g, '-')}-${n}.png` }); } };
    const home = async () => { await run(() => window.__app.nav.go('hub', {}, { root: true })); await wait(500); }, says = async (t) => (await q('counter-note').getAttribute('aria-label')) === null ? '' : (await q('counter-note').getAttribute('aria-label')).includes(t), label = (id) => page.locator(`[data-art="${id}"]`).getAttribute('aria-label');
    if (more.size) await run((s) => window.__app.ctx.prefs.setTextSize(s), more.size); await run(() => { window.__app.ctx.prefs.welcomeSeen = true; document.querySelector('.scrim')?.remove(); });

    // a new kitchen: the painting, nothing invented
    await home(); assert.deepEqual([await q('counter-note').count(), await q('bag-tag').count(), await q('steam').count(), await q('fridge-photo').isVisible()], [0, 0, 0, false]); assert.equal(await page.locator('.wall-calendar .today').count(), 1); ok('an empty kitchen shows today on the wall and nothing else');

    await run(async () => { const { ctx } = window.__app, m = await import('/js/engine/models.js'), { today } = await import('/js/engine/planner.js'), { MealEntry } = await import('/js/engine/meals.js');
      const pic = async (color) => { const c = document.createElement('canvas'); c.width = 90; c.height = 60; const g = c.getContext('2d'); g.fillStyle = color; g.fillRect(0, 0, 90, 60); return ctx.photos.saveBlob(await new Promise((r) => c.toBlob(r, 'image/jpeg'))); }, old = Date.now() - 86_400_000 * 40;
      const pie = await pic('#c33'), rose = await pic('#963'), yard = await pic('#693');
      await ctx.repo.saveRecipe(m.Recipe({ id: 'pie', title: 'Apple Pie', servings: 8, photo: pie, prepMinutes: 40, cookMinutes: 50, createdAt: old, ingredients: [m.Ingredient({ text: '6 tart apples' }), m.Ingredient({ text: '2 cups flour' })], directions: [m.Direction({ text: 'Peel the apples.' }), m.Direction({ text: 'Bake for 50 minutes.' })],
        family: { from: 'Grandma Rose', since: '1962', place: '', occasion: '', story: '', photos: [{ file: rose, caption: 'Rose’s kitchen' }, { file: yard, caption: '' }], memories: [] } }));
      for (const slot of ['BREAKFAST', 'LUNCH', 'DINNER']) await ctx.repo.addMeals([MealEntry({ date: today(), recipeId: 'pie', slot, id: `m-${slot}` })]); await ctx.repo.flush(); });
    await home(); await page.waitForSelector('.front-card img'); await page.waitForSelector('.fridge-print img');
    assert.ok(await says('Apple Pie') && await says('Takes 1 hr 30 min')); assert.match(await label('rolodex'), /1 recipe$/); assert.match(await label('calendar'), /today is /); assert.match(await q('fridge-photo').getAttribute('aria-label'), /from Apple Pie$/); await shot('meal'); ok('tonight’s dish is on the slip, its picture on the front card, a family photo on the fridge');
    const box = await q('counter-note').boundingBox(); assert.ok(box.x >= 0 && box.x + box.width <= w && box.y + box.height <= h, `the slip is on the page: ${JSON.stringify(box)}`);
    await q('counter-note').click(); await wait(400); assert.equal(await route(), 'detail'); await home(); await q('counter-note-hide').click(); await wait(200); const later = await q('counter-note').count(); if (later) assert.ok(!(await says(await run(() => (new Date().getHours() < 10 ? 'For breakfast' : new Date().getHours() < 14 ? 'For lunch' : 'Tonight')))));
    await run(() => location.reload()); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 }); await wait(500); assert.equal(await q('counter-note').count(), later); ok('the slip leads to the recipe; put away, it stays away, also after the app was closed');

    // the shopping bag counts what is still to be bought
    await run(async () => { const { ctx } = window.__app; await ctx.repo.shopWeek(ctx.week.value); }); await wait(300); assert.equal((await q('bag-tag').locator('b').innerText()).trim(), '2'); assert.match(await label('grocery'), /2 to buy$/); ok('the tag on the bag counts, without leaving the page');

    // the fridge: another photograph every day, or the one that was put there
    await q('fridge-photo').click(); await wait(500); assert.equal(await route(), 'family'); await page.locator('.print').nth(1).click(); await q('photo-fridge').click(); assert.match(await q('photo-fridge').innerText(), /Take it down/); await q('viewer-close').click(); await home();
    const pinned = await run(() => { const p = window.__app.ctx.prefs; return [p.fridgePinned, window.__app.ctx.repo.recipe('pie').family.photos[1].file]; }); assert.equal(pinned[0], pinned[1]); assert.match(await q('fridge-photo').getAttribute('aria-label'), /1962, from Apple Pie$/); ok('a photo put on the fridge stays there');
    await run(() => window.__app.ctx.prefs.setFridgePhoto(false)); await home(); assert.equal(await q('fridge-photo').isVisible(), false); assert.equal(await page.locator('.fridge-print').count(), 0); ok('and can be switched off');

    // something on the stove comes first
    await run(async () => { const { ctx } = window.__app; await ctx.repo.saveCookSession({ recipeId: 'pie', stepIndex: 1, completed: [], timer: { totalMs: 3_000_000, remainingMs: 3_000_000, endAtMs: Date.now() + 2_400_000 }, timerStep: 1, servings: null, finished: false }); }); await wait(300);
    assert.ok(await says('On the stove: Apple Pie')); assert.equal(await q('steam').count(), 1); assert.match(await label('stove'), /cooking Apple Pie$/); const clock = () => q('counter-note').locator('.soft').innerText(), first = await clock(); assert.match(first, /^(40:00|39:5\d) left/); await wait(2200); assert.notEqual(await clock(), first); await shot('cooking'); assert.equal(await q('counter-note-hide').count(), 0); ok('while something cooks the pot steams and the time counts down');
    await q('counter-note').click(); await wait(500); assert.equal(await route(), 'cook'); await home();
    await run(async () => { const { ctx } = window.__app, s = ctx.repo.activeCookSession(), now = Date.now; Date.now = () => now() - 15 * 3_600_000; await ctx.repo.saveCookSession(s); Date.now = now; }); await home(); assert.equal(await q('steam').count(), 0); ok('what was left on the stove yesterday is not cooking any more');

    // a copied web address: noticed, read only when touched
    await run(() => { window.__copied = 77; document.dispatchEvent(new Event('visibilitychange')); }); await wait(300); assert.ok(await says('You copied a web address')); await run(() => navigator.clipboard.writeText('https://example.com/pie')); await q('counter-note').click(); await page.waitForFunction(() => window.__app.nav.current?.name === 'import'); await wait(500);
    assert.equal(await run(() => window.__app.ctx.prefs.copiedSeen), 77); await home(); assert.ok(!(await q('counter-note').count()) || !(await says('You copied'))); ok('a copied address is offered once and goes to the import page');

    // a touch on nothing: a person looking for something to touch
    const tags = page.locator('.art-names'); assert.equal(await tags.evaluate((e) => getComputedStyle(e).opacity), '0'); const bare = await page.locator('.art-stage').boundingBox(); await page.touchscreen.tap(bare.x + bare.width * 0.34, bare.y + bare.height * 0.075); await wait(700); assert.equal(await tags.evaluate((e) => getComputedStyle(e).opacity), '1');
    const over = await run(() => { const at = [...document.querySelectorAll('.name-tag')].map((e) => [e.textContent, e.getBoundingClientRect()]), hits = []; for (const [n, a] of at) { if (a.left < 0 || a.right > innerWidth) hits.push(`${n} leaves the page`); for (const [m, b] of at) if (n < m && a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom) hits.push(`${n} and ${m}`); } return hits; }); assert.deepEqual(over, []); await shot('names');
    await page.waitForFunction(() => getComputedStyle(document.querySelector('.art-names')).opacity === '0', null, { timeout: 9000 }); await run(() => window.__app.ctx.prefs.setKitchenNames(true)); await home(); assert.equal(await page.locator('.art-names').evaluate((e) => getComputedStyle(e).opacity), '1'); ok('a touch on nothing names everything for a moment; the setting keeps the tags');
    await c.close();
  }
  await Promise.all([kitchen(393, 852), kitchen(320, 568, { size: 'XLARGE' }), kitchen(430, 932, { dark: true }), kitchen(1024, 1366)]); assert.deepEqual(errors, []); await browser.close(); srv.close(); console.log('kitchen e2e passed');
})().catch((e) => { console.error(e); process.exit(1); });
