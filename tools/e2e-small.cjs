// The smallest iPhones: everything on a page has its room, and what is tapped stays under the finger: node tools/e2e-small.cjs
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), browser = await chromium.launch(), errors = [];
  const phone = async (width, height, letters, name) => {
    const c = await browser.newContext({ viewport: { width, height }, hasTouch: true, isMobile: true, reducedMotion: 'reduce' }); await c.addInitScript(require('./largetext.cjs'), letters / 1.2); const page = await c.newPage();
    page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
    await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
    await page.evaluate(async () => {
      const { ctx } = window.__app, { Recipe, Ingredient, Direction } = await import('/js/engine/models.js'); ctx.prefs.welcomeSeen = true; ctx.prefs.notifAsked = true; document.querySelector('[data-testid=welcome-done]')?.click();
      for (let i = 0; i < 20; i++) await ctx.repo.saveRecipe(Recipe({ id: `s${i}`, title: `Grandmother’s Soup ${String.fromCharCode(65 + i)}`, servings: 4, ingredients: [Ingredient({ text: '1 onion' })], directions: [Direction({ text: 'Cook it.' })] }));
    }); assert.equal(await page.evaluate(() => Number(document.documentElement.style.getPropertyValue('--ts')).toFixed(1)), letters.toFixed(1));
    const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms = 350) => page.waitForTimeout(ms), ok = (what) => console.log('ok  -', `${name}: ${what}`), go = async (to, params = {}) => { await page.evaluate(([n, p]) => window.__app.nav.go(n, p), [to, params]); await wait(450); };
    const top = async (l) => Math.round((await l.boundingBox()).y);
    /** Brings it to the middle of the page, clear of what is pinned at its edges. */
    const reach = async (l) => { await l.evaluate((e) => e.scrollIntoView({ block: 'center' })); await wait(150); };
    /** Taps what lies at that place, whatever it is. */
    const tap = async (l) => { await reach(l); const b = await l.boundingBox(); await page.touchscreen.tap(b.x + b.width / 2, b.y + b.height / 2); await wait(); };
    /** Words torn apart in the middle, cut off at the edge or standing on another word. */
    const spoiled = () => page.evaluate(() => {
      const out = [], spots = [], all = [...document.querySelectorAll('button, h1, h2, h3, strong, .t, .hand, .clamp, .item-name, .fact b')].filter((e) => e.getClientRects().length && !e.closest('.leave, [aria-hidden=true]'));
      for (const e of all) { const w = document.createTreeWalker(e, NodeFilter.SHOW_TEXT); let t;
        while ((t = w.nextNode())) for (const m of t.data.matchAll(/[\p{L}\p{N}’']+/gu)) { const g = document.createRange(); g.setStart(t, m.index); g.setEnd(t, m.index + m[0].length); const at = [...g.getClientRects()].filter((r) => r.width > 0); if (at.length > 1 && at[at.length - 1].top - at[0].top > at[0].height / 2 && !(m.index === 0 && e.closest('.story'))) out.push(`${m[0]} is torn`); if (e.matches('.fact b')) spots.push([e, at[0], m[0]]); }
        if (getComputedStyle(e).overflowX === 'hidden' && e.scrollWidth > e.clientWidth + 2) out.push(`${e.textContent.trim().slice(0, 24)} is cut off`); }
      for (const [a, x, s] of spots) for (const [b, y, u] of spots) if (a !== b && x.left < y.left && x.right > y.left + 1 && Math.abs(x.top - y.top) < 4) out.push(`${s} stands on ${u}`);
      return out; });
    /** Words that are wider than what they stand on. */
    const cutOff = () => page.evaluate(() => [...document.querySelectorAll('.chip')].filter((e) => e.getClientRects().length && e.scrollWidth > e.clientWidth + 1).map((e) => e.textContent));

    // the planner: what stands above the recipes filled the sheet, no room was left for them, and no dish could be picked
    await go('planner'); await tap(page.locator('[data-testid^="add:"]').first()); await q('picker-list').waitFor();
    const far = q('pick:s15'); await reach(far); await wait(); const was = await top(far); await tap(far);
    assert.equal(await far.getAttribute('aria-checked'), 'true', 'a dish far down the list can be picked'); assert.ok(Math.abs(await top(far) - was) < 2, 'and the list stays where it is');
    await tap(q('pick:s16')); await tap(q('add-go')); await wait(500); assert.deepEqual(await page.evaluate(() => window.__app.ctx.repo.mealsFor('2000-01-01', '2100-01-01').map((m) => m.recipeId).sort()), ['s15', 's16']); ok('dishes far down the list are picked, and the list stays where it is');
    await tap(page.locator('[data-testid^="add:"]').nth(1)); await q('picker-search').fill('soup c'); await wait();
    const search = await q('picker-search').boundingBox(), found = await q('pick:s2').boundingBox(); assert.ok(found.y - (search.y + search.height) < 130 && found.y + 40 < height - 90, `what was found stands right below the search (${Math.round(found.y - search.y - search.height)} lower)`); ok('what was found stands right below the search');
    await page.evaluate(() => document.querySelector('.overlay-host')?.replaceChildren());

    // a long name takes a second row
    await go('categories'); assert.deepEqual(await cutOff(), []); await go('detail', { id: 's1' }); await page.evaluate(async () => { (await import('/js/screens/categoryparts.js')).addCategorySheet(window.__app.ctx, new Set(), () => {}); }); await wait(500); assert.deepEqual(await cutOff(), []); ok('no category’s name is cut off');
    await page.evaluate(() => document.querySelector('.overlay-host')?.replaceChildren());

    // a long name on every page that shows it: whole words, each in its own place
    await page.evaluate(async () => { const { Recipe, Ingredient, Direction } = await import('/js/engine/models.js'); await window.__app.ctx.repo.saveRecipe(Recipe({ id: 'long', title: 'Grandmother’s Strawberry-Rhubarb Crumble', servings: 6, prepMinutes: 25, cookMinutes: 75, favorite: true, ingredients: [Ingredient({ text: '4 cups strawberries' })], directions: [Direction({ text: 'Bake for 45 minutes.' })] })); });
    for (const [to, params] of [['collection'], ['detail', { id: 'long' }], ['review', { edit: 'long' }], ['cook', { id: 'long' }], ['categories'], ['planner'], ['grocery'], ['backup']]) { await go(to, params); assert.deepEqual(await spoiled(), [], `${to}: whole words`); } ok('a long name, its times and the buttons beside them: whole words, each in its own place');

    // what shows only now and then, and has little room: a timer that runs, something deleted, a story beside its photo
    await page.evaluate(async () => { const { ctx } = window.__app, T = await import('/js/engine/timer.js'), { FamilyStory } = await import('/js/engine/models.js'), N = await import('/js/engine/shop/names.js'), now = Date.now(), cv = document.createElement('canvas'); cv.width = 60; cv.height = 40;
      ctx.prefs.saveTimers(T.addTimer(T.addTimer([], 'Worcestershire marinade', 12, now - 5000), '', 3, now - 9000)); const old = ctx.repo.recipes().find((r) => r.id === 'long'); await ctx.repo.saveRecipe({ ...old, id: 'gone' }); await ctx.repo.deleteRecipe('gone'); const photo = await ctx.photos.saveBlob(await new Promise((r) => cv.toBlob(r, 'image/jpeg')));
      await ctx.repo.editRecipe('long', (r) => ({ ...r, family: FamilyStory({ from: 'Great-grandmother Bartholomea', since: '1938', occasion: 'Thanksgiving', place: 'Massachusetts', story: 'Every Thanksgiving.', photos: [{ file: photo, caption: 'Massachusetts' }] }) })); ctx.repo.shopList().add(N.quick('Worcestershire sauce, unsweetened applesauce')); });
    for (const [to, params] of [['tools'], ['deleted'], ['detail', { id: 'long' }], ['family', { id: 'long' }], ['grocery'], ['collection'], ['send'], ['versions', { id: 'long' }]]) { await go(to, params); assert.deepEqual(await spoiled(), [], `${to}: whole words`); }
    await go('tools'); const pause = await page.locator('.timer-row .paint').first().boundingBox(), more = await page.locator('.timer-row .paint').nth(1).boundingBox(); assert.ok(pause.height < 60 && Math.abs(pause.y - more.y) < 1 && pause.width > 88, `“Pause” and “+1 min” in one line each, side by side: ${JSON.stringify([pause, more])}`); for (const s of await page.locator('.timer-seals button').all()) { const b = await s.boundingBox(); assert.ok(b.x >= 0 && b.x + b.width <= width, 'the seals are on the page'); } ok('running timers, something deleted and a story beside its photo: whole words, and every button has its room');
    // the small title over a recipe ends after a whole word, and VoiceOver reads all of it
    await go('detail', { id: 'long' }); await page.evaluate(() => { document.querySelector('.screen:last-child .pp-body').scrollTop = 700; }); await wait(300); const bar = await page.evaluate(() => { const e = document.querySelector('.screen:last-child .pp-title'); return [e.textContent, e.getAttribute('aria-label'), e.scrollHeight < e.clientHeight * 1.5]; });
    assert.ok(/^Grandmother’s( Strawberry-Rhubarb)?…$/.test(bar[0]) && bar[2], JSON.stringify(bar)); assert.equal(bar[1], 'Grandmother’s Strawberry-Rhubarb Crumble'); ok('the title in the bar ends after a whole word');
    // a name without end, such as a web address, stays large and goes on in the next line; the whole name of a recipe stands on its card
    await page.evaluate(async () => { const { ctx } = window.__app, old = ctx.repo.recipes().find((r) => r.id === 'long'); await ctx.repo.saveRecipe({ ...old, id: 'address', family: null, title: 'https://www.grandmasfavoriterecipes.example/recipes/2026/12/strawberry-rhubarb-crumble' }); }); await go('detail', { id: 'address' });
    const address = await page.evaluate(() => { const e = [...document.querySelectorAll('.screen:last-child h2')].find((x) => x.textContent.startsWith('https')), s = getComputedStyle(e); return [parseFloat(s.fontSize), e.style.fontSize, e.getBoundingClientRect().height, e.scrollWidth <= e.clientWidth + 1]; }); assert.ok(address[1] === '' && address[2] > 2 * address[0] && address[3], `a web address as a name: ${JSON.stringify(address)}`);
    await go('collection'); const whole = await page.evaluate(() => { const e = document.querySelector('.screen:last-child [data-testid="recipe-card:long"] .t'); return [e.textContent, e.clientHeight, e.scrollHeight, parseFloat(getComputedStyle(e).lineHeight)]; }); assert.ok(whole[0] === 'Grandmother’s Strawberry-Rhubarb Crumble' && whole[2] < whole[1] + whole[3] / 2, `the whole name on its card: ${JSON.stringify(whole)}`); ok('a name without end stays large, and a long name stands whole on its card');
    // the letters become larger while a page is open
    if (letters === 1.2) { await go('categories'); await page.evaluate(() => window.__app.ctx.prefs.setTextSize('XLARGE')); await wait(200); assert.deepEqual(await spoiled(), [], 'whole words after the letters have become larger'); const size = () => page.evaluate(() => parseFloat(getComputedStyle(document.querySelector('.screen:last-child .pp-title')).fontSize)), large = await size(); await page.evaluate(() => window.__app.ctx.prefs.setTextSize('NORMAL')); await wait(200); const small = await size(); await page.evaluate(() => window.__app.ctx.prefs.setTextSize('LARGE')); await wait(200); assert.deepEqual(await spoiled(), []); assert.ok(small <= large, `${small} ${large}`); ok('larger letters on an open page: still whole words'); }

    // help: an answer above closed when another question was opened, and the question slid away from under the finger
    await go('help'); for (const i of [8, 4]) { const line = q(`help:${i}`).locator('button'); await reach(line); await wait(700); const at = await top(line);   // not so soon after the other tap that it counts as its second one
      await tap(line); assert.equal(await line.getAttribute('aria-expanded'), 'true'); assert.ok(Math.abs(await top(line) - at) < 2, `question ${i} moved by ${await top(line) - at}`); }
    assert.equal(await q('help:0').locator('button').getAttribute('aria-expanded'), 'true'); ok('a question that is tapped stays under the finger, and no other answer closes');

    // the slip in the kitchen and the bar on the import page: a long name ends after a whole word, none is cut off at the edge, and VoiceOver hears all of it
    const LONG = 'Grandmother’s Strawberry-Rhubarb Crumble with Vanilla Sauce and Almonds', slip = (at) => page.evaluate((at) => { const e = document.querySelector(at), s = e.querySelector('strong'); return [s.textContent, e.getAttribute('aria-label'), s.scrollWidth <= s.clientWidth + 1]; }, at);
    await page.evaluate(async (title) => { const { ctx } = window.__app, old = ctx.repo.recipes().find((r) => r.id === 'long'); await ctx.repo.saveRecipe({ ...old, id: 'longer', title }); ctx.importSession.draft = await ctx.importer.import({ type: 'text', text: `${title}\nServes 4\nIngredients\n2 cups flour\n1 egg\nDirections\n1. Mix it.\n2. Bake for 20 minutes.` }); }, LONG);
    await go('cook', { id: 'longer' }); await go('hub'); await wait(300); const pot = await slip('[data-testid=counter-note]'); await go('import'); await wait(300); const bar2 = await slip('[data-testid=waiting-bar]');
    for (const x of [pot, bar2]) assert.ok(/^Grandmother’s( Strawberry(-Rhubarb( Crumble( with( Vanilla( Sauce)?)?)?)?)?)?…$/.test(x[0]) && x[1].includes(LONG) && x[2], JSON.stringify(x)); assert.deepEqual(await spoiled(), []); ok('a long name on a slip of paper ends after a whole word'); await c.close();
  };
  await Promise.all([phone(320, 568, 1.2, 'enlarged display'), phone(375, 667, 1.7, 'largest letters'), phone(320, 568, 1.7, 'both')]);
  assert.deepEqual(errors, [], 'no console errors: ' + errors.join('\n')); await browser.close(); srv.close(); console.log('small e2e passed');
})().catch((e) => { console.error('FAILED', e); process.exit(1); });
