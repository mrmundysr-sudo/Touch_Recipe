// The smallest iPhones: everything on a page has its room, and what is tapped stays under the finger: node tools/e2e-small.cjs
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), browser = await chromium.launch(), errors = [];
  const phone = async (width, height, letters, name) => {
    const c = await browser.newContext({ viewport: { width, height }, hasTouch: true, isMobile: true, reducedMotion: 'reduce' }), page = await c.newPage();
    page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
    await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
    await page.evaluate(async (letters) => {
      const { ctx } = window.__app, { Recipe, Ingredient, Direction } = await import('/js/engine/models.js'); ctx.prefs.welcomeSeen = true; ctx.prefs.notifAsked = true; document.querySelector('[data-testid=welcome-done]')?.click();
      for (let i = 0; i < 20; i++) await ctx.repo.saveRecipe(Recipe({ id: `s${i}`, title: `Grandmother’s Soup ${String.fromCharCode(65 + i)}`, servings: 4, ingredients: [Ingredient({ text: '1 onion' })], directions: [Direction({ text: 'Cook it.' })] }));
      document.documentElement.style.setProperty('--ts', letters); document.documentElement.dataset.big = letters > 1.3 ? '1' : '0';
    }, letters);
    const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms = 350) => page.waitForTimeout(ms), ok = (what) => console.log('ok  -', `${name}: ${what}`), go = async (to, params = {}) => { await page.evaluate(([n, p]) => window.__app.nav.go(n, p), [to, params]); await wait(450); };
    const top = async (l) => Math.round((await l.boundingBox()).y);
    /** Brings it to the middle of the page, clear of what is pinned at its edges. */
    const reach = async (l) => { await l.evaluate((e) => e.scrollIntoView({ block: 'center' })); await wait(150); };
    /** Taps what lies at that place, whatever it is. */
    const tap = async (l) => { await reach(l); const b = await l.boundingBox(); await page.touchscreen.tap(b.x + b.width / 2, b.y + b.height / 2); await wait(); };
    /** Words torn apart in the middle, cut off at the edge or standing on another word. Only the line that stays at the top of a recipe may end in three dots. */
    const spoiled = () => page.evaluate(() => {
      const out = [], spots = [], all = [...document.querySelectorAll('button, h1, h2, .t, .fact b')].filter((e) => e.getClientRects().length && !e.closest('.floating .pp-head, .leave'));
      for (const e of all) { const w = document.createTreeWalker(e, NodeFilter.SHOW_TEXT); let t;
        while ((t = w.nextNode())) for (const m of t.data.matchAll(/[\p{L}\p{N}’']+/gu)) { const g = document.createRange(); g.setStart(t, m.index); g.setEnd(t, m.index + m[0].length); const at = [...g.getClientRects()].filter((r) => r.width > 0); if (new Set(at.map((r) => Math.round(r.top))).size > 1) out.push(`${m[0]} is torn`); if (e.matches('.fact b')) spots.push([e, at[0], m[0]]); }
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

    // help: an answer above closed when another question was opened, and the question slid away from under the finger
    await go('help'); for (const i of [8, 4]) { const line = q(`help:${i}`).locator('button'); await reach(line); await wait(700); const at = await top(line);   // not so soon after the other tap that it counts as its second one
      await tap(line); assert.equal(await line.getAttribute('aria-expanded'), 'true'); assert.ok(Math.abs(await top(line) - at) < 2, `question ${i} moved by ${await top(line) - at}`); }
    assert.equal(await q('help:0').locator('button').getAttribute('aria-expanded'), 'true'); ok('a question that is tapped stays under the finger, and no other answer closes'); await c.close();
  };
  await Promise.all([phone(320, 568, 1.2, 'enlarged display'), phone(375, 667, 1.7, 'largest letters')]);
  assert.deepEqual(errors, [], 'no console errors: ' + errors.join('\n')); await browser.close(); srv.close(); console.log('small e2e passed');
})().catch((e) => { console.error('FAILED', e); process.exit(1); });
