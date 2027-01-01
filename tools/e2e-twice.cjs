// People tap twice. Whatever is tapped twice happens once, also on a phone that takes its time to write: node tools/e2e-twice.cjs
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch(), errors = [], bad = [];
  const TEXT = 'Apple Cake\nIngredients\n2 cups flour\n3 apples\n1/2 cup sugar\nDirections\n1. Mix the flour and the sugar.\n2. Add the apples and bake for 40 minutes.';
  /** A phone of its own for each part, so that they can run side by side. */
  const phone = async () => {
    const context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 1, hasTouch: true, isMobile: true });
    const page = await context.newPage(); page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
    const q = (t) => page.locator(`[data-testid="${t}"]`), wait = (ms) => page.waitForTimeout(ms), route = () => page.evaluate(() => window.__app.nav.current?.name);
    const same = (name, was, due) => { try { assert.deepEqual(was, due); console.log('ok  -', name); } catch { bad.push(name); console.log('BAD -', name, '\n      is ', JSON.stringify(was), '\n      due', JSON.stringify(due)); } };
    /** Two taps with a finger, as quick as somebody who is used to a mouse. */
    const aim = async (what) => { const l = typeof what === 'string' ? q(what) : what; await l.scrollIntoViewIfNeeded(); await wait(250); const b = await l.boundingBox(); return [b.x + b.width / 2, b.y + b.height / 2]; };
    const twice = async (what, between = 110) => { const at = await aim(what); await page.touchscreen.tap(...at); await wait(between); await page.touchscreen.tap(...at); };
    const go = async (name, params = {}) => { await page.evaluate(([n, p]) => window.__app.nav.go(n, p), [name, params]); await wait(450); };   // the page before it has gone
    const recipes = () => page.evaluate(() => window.__app.ctx.repo.recipes().map((r) => r.title).sort()), dialogs = () => page.locator('.dialog').count(), unfinished = () => page.evaluate(() => window.__app.ctx.drafts.count());
    const bringIn = async (title = 'Apple Cake') => { await page.evaluate(async (text) => { const { ctx } = window.__app; ctx.importSession.draft = await ctx.importer.import({ type: 'text', text }); }, TEXT.replace('Apple Cake', title)); };

    await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
    await page.evaluate(() => { const { ctx } = window.__app; ctx.prefs.welcomeSeen = true; ctx.prefs.notifAsked = true; document.querySelector('[data-testid=welcome-done]')?.click(); for (const f of ['put', 'run']) { const write = ctx.backend[f]; ctx.backend[f] = async function (...a) { await new Promise((r) => setTimeout(r, 300)); return write.apply(this, a); }; } });
    const soups = async () => { await page.evaluate(async () => { const m = await import('/js/engine/models.js'), { repo } = window.__app.ctx; for (let i = 0; i < 12; i++) await repo.saveRecipe(m.Recipe({ id: `s${i}`, title: `Soup ${i}`, servings: 4, ingredients: ['2 cups broth', '3 carrots', '1 onion', '2 potatoes'].map((text, k) => m.Ingredient({ id: `s${i}-${k}`, text })), directions: ['Simmer for 20 minutes.', 'Season it.', 'Serve it hot.'].map((text) => m.Direction({ text, timerSeconds: text.includes('20') ? 1200 : null })) })); }); };
    return { context, page, q, wait, route, same, aim, twice, go, recipes, dialogs, unfinished, bringIn, soups };
  };

  const saved = async ({ page, q, wait, route, same, twice, go, recipes, dialogs, unfinished, bringIn }) => {
    await bringIn(); await go('review'); await q('ing-rows:row:0').waitFor(); await twice(page.locator('[data-art=save]')); await wait(1800);
    same('Save: one recipe, and no question whether it is there already', [await recipes(), await dialogs(), await route()], [['Apple Cake'], 0, 'detail']);
    await go('review'); await q('title-field').fill('Toast'); await page.locator('[data-testid^="ing-rows:row:"] textarea').first().fill('2 slices bread'); await twice(page.locator('[data-art=save]')); await wait(1500);
    same('Save a recipe typed by hand: one, and no question whether it is there already', [(await recipes()).filter((t) => t === 'Toast').length, await dialogs(), await route()], [1, 0, 'detail']);
    if (await dialogs()) await page.locator('.dialog button').first().click();

    const id = await page.evaluate(() => window.__app.ctx.repo.recipes().find((r) => r.title === 'Apple Cake').id); await go('detail', { id }); await q('detail-more').waitFor(); await q('detail-more').click(); await wait(300); await twice('detail-variation'); await wait(1500);
    same('Make my own version: one', [(await recipes()).filter((t) => /Apple Cake/.test(t)).length, await route()], [2, 'review']);

    await go('hub'); await bringIn('Plum Cake'); await go('review'); await q('review-rescue').waitFor(); await twice('review-rescue'); await wait(2200);
    same('on to Recipe Rescue: one unfinished recipe', [await unfinished(), await route()], [1, 'rescue']);
    await q('tab-recipe').click(); await q('rescue-create').waitFor(); await twice('rescue-create'); await wait(2200); if (await dialogs()) await page.locator('[data-testid=dialog-confirm]').click(); await wait(600);
    same('Save in Recipe Rescue: one recipe, nothing unfinished left', [(await recipes()).filter((t) => t === 'Plum Cake').length, await unfinished(), await route()], [1, 0, 'detail']);

    await go('hub'); await go('import', { startImport: { type: 'text', text: TEXT.replace('Apple Cake', 'Pear Cake') } }); await q('result-later').waitFor(); await wait(400); await twice('result-later'); await wait(1800);
    same('Save for later: one unfinished recipe', await unfinished(), 1);

    await go('planner'); await q('planner').waitFor(); await wait(300); await page.locator('[data-testid^="add:"]').first().click(); await wait(500); await twice('quick:Leftovers'); await wait(900);
    same('a dish on the plan: one', await page.evaluate(() => Object.values(window.__app.ctx.repo.state.meals).length), 1);

    await go('tools'); await q('tool-timer').waitFor(); await wait(300); await twice(page.getByRole('button', { name: '10 min', exact: true })); await wait(500);
    same('a kitchen timer: one, and it runs', await page.evaluate(() => window.__app.ctx.prefs.timers.map((t) => [t.totalMs, t.endAtMs != null])), [[600000, true]]);

    await go('cook', { id }); await q('cook-next').waitFor(); await wait(300); while (!(await q('clock-face').count())) { await q('cook-next').click(); await wait(300); }
    await twice('timer-button'); await wait(300); same('the timer in Cook Mode runs', (await q('timer-label').innerText()).trim(), 'Pause timer');
    await wait(800); await q('timer-button').click(); await wait(300); same('and a tap a second later pauses it', /start|resume|go on/i.test((await q('timer-label').innerText()).trim()), true);
  };

  const opened = async ({ page, q, wait, route, same, twice, go, recipes, soups }) => {
    // What has just opened, or moved up, under the finger takes no tap yet. In a kitchen with enough recipes the second tap always lands on something.
    await soups();
    const kitchen = () => page.evaluate(() => JSON.stringify(window.__app.ctx.repo.recipes().map((r) => [r.id, r.rating, r.favorite, r.servings, r.ingredients.map((i) => [i.text, i.checked]), r.directions.length]))), still = await kitchen();
    await go('hub'); await go('collection'); const cards = await page.locator('[data-testid^="recipe-card:"]').evaluateAll((all) => all.map((e) => e.dataset.testid)), seen = []; for (const card of cards.slice(0, 6)) { await twice(card); await wait(700); seen.push(await route()); await go('collection'); }
    same('opening a recipe changes nothing in it', [seen, (await kitchen()) === still], [Array(6).fill('detail'), true]);
    for (const [sheet, rows] of [['edit-ingredients', 4], ['edit-directions', 3]]) { await go('detail', { id: 's3' }); await twice(sheet); await wait(600); same(`${sheet}: the sheet is open, with every row`, await page.locator('.sheet textarea').count(), rows); await page.locator('.sheet-backdrop').last().click({ position: { x: 20, y: 20 } }); await wait(400); }
    await go('review', { edit: 's3' }); await wait(400); const rows = () => page.locator('[data-testid^="ing-rows:row:"]').count(), had = await rows(); await twice(page.getByRole('button', { name: 'Delete ingredient 2' })); await wait(400); same('a row of the recipe that is deleted: one', had - (await rows()), 1); await go('hub'); await wait(300);
    await page.evaluate(async () => { await window.__app.ctx.repo.deleteRecipe('s10'); await window.__app.ctx.repo.deleteRecipe('s11'); }); await go('deleted'); await twice(q('bring-back').first()); await wait(900); same('a deleted recipe that is brought back: one', [(await recipes()).filter((t) => /Soup 1[01]/.test(t)).length, await q('bring-back').count()], [1, 1]);
    await page.evaluate(async () => { const N = await import('/js/engine/shop/names.js'); window.__app.ctx.repo.shopList().add(N.quick('flour, milk, eggs, butter')); }); await go('grocery'); const ticked = () => page.evaluate(() => window.__app.ctx.repo.shopList().live().filter((l) => l.checked).map((l) => l.label));
    const first = (await page.locator('[data-testid^="check:"]').first().getAttribute('data-testid')); await twice(first); await wait(300); same('a grocery that is ticked off: this one, and it stays in its place for a moment', [(await ticked()).length, `check:${(await ticked())[0]}`, await page.locator('[data-testid^="check:"]').first().getAttribute('data-testid')], [1, first, first]);
    await wait(1300); same('then it goes into the cart', [await page.getByText('In the cart · 1').count(), (await page.locator('[data-testid^="check:"]').last().getAttribute('data-testid'))], [1, first]);
    for (const m of ['1 min', '15 min', '60 min']) { await page.evaluate(() => window.__app.ctx.prefs.saveTimers([])); await go('tools'); await twice(page.getByRole('button', { name: m, exact: true })); await wait(400); same(`a kitchen timer of ${m}`, await page.evaluate(() => window.__app.ctx.prefs.timers.map((t) => [t.totalMs / 60000, t.endAtMs != null])), [[parseInt(m, 10), true]]); await go('hub'); }
    await go('settings'); await twice('wipe'); await wait(900); same('“Delete everything” asks, and waits for the answer', [(await recipes()).length > 10, await q('wipe-go').count()], [true, 1]); await page.locator('.sheet-backdrop').last().click({ position: { x: 20, y: 20 } }); await wait(400);
  };

  const meant = async ({ context, page, q, wait, route, same, aim, twice, go, dialogs, soups }) => {
    await soups();
    // children tap four times
    await go('settings'); const many = await aim('wipe'); for (let i = 0; i < 4; i++) { await page.touchscreen.tap(...many); await wait(190); } await wait(500);
    same('“Delete everything”, tapped four times, still asks', await page.evaluate(() => [window.__app.ctx.repo.recipes().length > 5, document.querySelectorAll('[data-testid=wipe-go]').length]), [true, 1]); await page.locator('.sheet-backdrop').last().click({ position: { x: 20, y: 20 } }); await wait(400);
    await go('drawer'); await go('backup'); await twice('back-chip'); await wait(700); same('Back: one page', await route(), 'drawer');
    await go('collection'); await twice('sort-filter'); await wait(600); same('“Sort and filter” is open', await page.locator('.sheet').count(), 1); await page.locator('.sheet-backdrop').last().click({ position: { x: 20, y: 20 } }); await wait(400);
    // nor does it take the first one back
    await go('help'); await twice(page.locator('[data-testid="help:3"] button')); await wait(400); same('an answer stays open', await page.locator('[data-testid="help:3"] button').getAttribute('aria-expanded'), 'true');
    await go('detail', { id: 's4' }); await twice('ingredient:s4-1'); await wait(300); same('a tick stays', await page.evaluate(() => window.__app.ctx.repo.recipe('s4').ingredients.map((i) => i.checked)), [false, true, false, false]);
    await page.evaluate(() => window.__app.ctx.prefs.saveTimers([])); await go('tools'); await page.getByRole('button', { name: '20 min', exact: true }).click(); await wait(900); await twice(page.getByRole('button', { name: 'Pause', exact: true })); await wait(300); same('a timer that is paused stays so', await page.evaluate(() => window.__app.ctx.prefs.timers.map((t) => t.endAtMs)), [null]);
    // what is meant to be tapped again and again still can be
    await go('detail', { id: 's3' }); const more = page.locator('[data-art=serv_inc]'); await twice(more); await wait(300); same('two more servings', (await q('servings-value').innerText()).trim(), '6');
    await go('cook', { id: 's3' }); await twice('cook-next'); await wait(400); same('two steps on', (await q('step-number').innerText()).trim(), '3'); await go('hub');

    // a finger that slides is not tapping: the tap after a flick is a first one, and a page that has just opened can be scrolled at once
    const hand = await context.newCDPSession(page), touch = (type, ...at) => hand.send('Input.dispatchTouchEvent', { type, touchPoints: at.length ? [{ x: at[0], y: at[1] }] : [] });
    const slide = async (x, y, dx, dy) => { await touch('touchStart', x, y); for (let i = 1; i <= 6; i++) await touch('touchMove', x + (dx * i) / 6, y + (dy * i) / 6); await touch('touchEnd'); };
    await page.evaluate(async () => { const { createPicker } = await import('/js/engine/catpicker.js'), kinds = ['Title', 'Notes', 'Steps']; let i = 0; const p = window.__picker = createPicker({ categoryOf: (k) => ({ id: k, label: kinds[k], color: '#333' }), onStep: (d) => p.set(i = (i + d + 3) % 3), onAccept: () => { window.__picked = kinds[i]; } }); document.body.append(p.el); p.show(0); });
    const label = await aim(page.getByRole('button', { name: /Tap to accept/ })), [lx, ly] = label; await page.mouse.move(lx, ly); await page.mouse.down(); await page.mouse.move(lx - 60, ly, { steps: 6 }); await page.mouse.up(); await wait(60); await page.mouse.click(lx, ly); await wait(100);   // a mouse: Chromium makes no click of a finger's tap that soon after a flick
    same('a label that is flicked on and tapped at once is accepted', await page.evaluate(() => { window.__picker.el.remove(); return window.__picked; }), 'Notes');
    await go('detail', { id: 's5' }); const scrolled = () => page.evaluate(() => Math.max(...[...document.querySelectorAll('.pp-body, .page-scroll, main, body *')].map((e) => e.scrollTop))), before = await scrolled(), tick = await aim('ingredient:s5-1'), there = await scrolled(); await page.touchscreen.tap(...tick); await wait(100); await slide(...tick, 0, -180); await wait(400);
    same('ticked, and scrolled on at once', [await page.evaluate(() => window.__app.ctx.repo.recipe('s5').ingredients.map((i) => i.checked)), (await scrolled()) > there + 60], [[false, true, false, false], true]);

    // a phone that asks first whether the app may ring: the second tap is not an answer to a question nobody has read
    await page.evaluate(async () => { const { notifier } = await import('/js/data/notify.js'); notifier.shouldExplain = async () => true; window.__app.ctx.prefs.notifAsked = false; }); await go('cook', { id: 's4' }); await twice('timer-button'); await wait(500);
    same('the question before the first timer stays until it is answered', [await dialogs(), await page.evaluate(() => !!window.__app.ctx.prefs.notifAsked)], [1, false]);
  };

  await Promise.all([saved, opened, meant].map(async (part) => part(await phone())));
  assert.deepEqual(errors, []); await browser.close(); srv.close(); assert.deepEqual(bad, []); console.log('twice e2e passed');
})().catch((e) => { console.error(String(e.stack ?? e).slice(0, 1500)); process.exit(1); });
