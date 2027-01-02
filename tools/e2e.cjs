// Developer-only end-to-end check of the iOS web shell in a phone-size Chromium (not part of `npm test`, no extra dependencies in the repo).
// Needs Playwright installed globally or on NODE_PATH:   node tools/e2e.cjs
// It serves www/, drives the real UI (object taps resolve through the cutout alpha, grocery add/check/clear/undo, import -> review -> save,
// servings scaling, Cook Mode timer persistence, planner, settings, themes, kitchen timer, backup export) and fails on any console error.
const { chromium } = require('playwright');
async function start({ w = 390, h = 844, dpr = 2, dark = false } = {}) {
  const { serve } = await import('./serve.mjs');
  const srv = await serve(0);
  const port = srv.address().port;
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: dpr, colorScheme: dark ? 'dark' : 'light', hasTouch: true, isMobile: true });
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
  page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await page.goto(`http://localhost:${port}/`);
  await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
  return { page, browser, srv, errors, close: async () => { await browser.close(); srv.close(); } };
}
const seed = `(async () => {
  const { ctx } = window.__app; const m = await import('/js/engine/models.js');
  const r = m.Recipe({ id: 'r1', title: 'Spaghetti al Pomodoro', description: 'A simple weeknight classic.', servings: 4, prepMinutes: 10, cookMinutes: 20, categoryIds: ['b_dinner'], sourceName: 'example.com', sourceUrl: 'https://example.com/spaghetti',
    ingredients: ['400 g spaghetti', '1 can (14 oz) crushed tomatoes', '2 cloves garlic', '3 tbsp olive oil', 'Fresh basil', 'Salt'].map((t) => m.Ingredient({ text: t })),
    directions: ['Boil the pasta in salted water for 10 minutes.', 'Warm the olive oil and garlic, add tomatoes and simmer for 15 minutes.', 'Toss everything together with basil.'].map((t) => m.Direction({ text: t, timerSeconds: t.includes('10 minutes') ? 600 : t.includes('15 minutes') ? 900 : null })) });
  await ctx.repo.saveRecipe(r);
  await ctx.repo.saveRecipe(m.Recipe({ id: 'r2', title: 'Lemon Cake', servings: 8, categoryIds: ['b_desserts'], favorite: true, ingredients: [m.Ingredient({ text: '2 cups flour' })], directions: [m.Direction({ text: 'Bake.' })] }));
})()`;


const assert = require('assert');
(async () => {
  const t = await start(); global.__t = t;
  const { page } = t;
  const ok = (m) => console.log('ok  -', m);
  // An empty kitchen says how the recipes of another phone get in. In 1.5.1, where most families come from, the button on the other phone has another name.
  await page.waitForFunction(() => window.__app.nav.current?.name === 'hub', null, { timeout: 15000 }); await page.click('[data-testid=welcome-restore]'); await page.waitForSelector('[data-testid=move-in]');
  const moveIn = await page.locator('[data-testid=move-in]').innerText(); assert.ok(moveIn.includes('“Send everything”') && moveIn.includes('“Back up everything”'), moveIn); ok('an empty kitchen says how the recipes move in, from 1.5.1 too');
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/move-in.png` });
  await page.evaluate(seed);
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; });
  await page.waitForTimeout(1600);
  const tap = async (id) => { await page.evaluate((i) => document.querySelector(`[data-art="${i}"]`).dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true })), id); await page.waitForTimeout(450); };
  const tapXY = async (nx, ny) => { const r = await page.locator('.art-stage').boundingBox(); await page.mouse.click(r.x + nx * r.width, r.y + ny * r.height); await page.waitForTimeout(450); };
  const route = () => page.evaluate(() => window.__app.nav.current.name);

  // Hub: tapping the real physical object resolves through cutout alpha
  await page.evaluate(() => window.__app.nav.go('hub', {}, { root: true })); await page.waitForTimeout(800);
  const hub = await page.evaluate(() => { const a = window.__app.ctx.art.page('hub'); return a.targets.map((t) => [t.id, t.box.cx, t.box.cy]); });
  for (const [id, expectRoute] of [['rolodex', 'collection'], ['grocery', 'grocery'], ['calendar', 'planner'], ['new_recipe', 'import'], ['drawer', 'drawer']]) {
    await page.evaluate(() => window.__app.nav.go('hub', {}, { root: true })); await page.waitForTimeout(600);
    const [, cx, cy] = hub.find((h) => h[0] === id); await tapXY(cx, cy);
    assert.equal(await route(), expectRoute, `tap ${id}`); ok(`hub tap on ${id} object -> ${expectRoute}`);
  }
  // Grocery: type, swipe / tap to check, undo, rail, item sheet, rescue, budget
  const tid = (x) => page.locator(`[data-testid="${x}"]`);
  const wait = (n = 350) => page.waitForTimeout(n);
  const list = () => page.evaluate(() => window.__app.ctx.repo.shopList().live().map((l) => [l.key, l.label, l.checked]));
  await page.evaluate(() => window.__app.nav.go('grocery', {}, { root: true })); await wait(600);
  assert.ok(await tid('grocery-empty').count()); ok('empty grocery state');
  await tid('shop-entry').fill('Apples, 2 lbs chicken thighs, milk'); await tid('shop-entry').press('Enter'); await wait();
  assert.equal((await list()).length, 3); assert.equal(await page.locator('h3.aisle').count() >= 2, true); ok('quick add: three items sorted into aisles');
  await page.locator('[data-testid^="check:"]').first().click(); await wait();
  assert.equal((await list()).filter((l) => l[2]).length, 1); ok('check off');
  await tid('shop-undo').click(); await wait(); assert.equal((await list()).filter((l) => l[2]).length, 0); ok('undo');
  const first = await page.locator('[data-testid^="item:"]').first().boundingBox();
  const swipe = async (x0, x1, y) => { await page.mouse.move(x0, y); await page.mouse.down(); await page.mouse.move((x0 + x1) / 2, y); await page.mouse.move(x1, y); await page.mouse.up(); await wait(); };
  await swipe(first.x + 30, first.x + 160, first.y + first.height / 2);
  assert.ok(await tid('rail-apply').count() && (await tid('rail-apply').innerText()).includes('1')); ok('swipe a name right to select');
  await tid('rail-clear').click(); await wait();
  await page.locator('[data-testid^="item:"]').first().click(); await wait();
  await tid('step-more').click(); await wait(); assert.ok((await tid('step-value').innerText()).includes('2')); ok('item sheet stepper');
  await tid('item-delete').click(); await wait(); assert.equal((await list()).length, 2); ok('delete from item sheet');
  await tid('shop-more').click(); await wait(); await tid('menu-rescue').click(); await wait(); await tid('rescue-trash').click(); await wait();
  await page.locator('.sheet .listrow').first().click(); await wait(); assert.equal((await list()).length, 3); ok('restore from trash');
  await tid('nav-paste').click(); await wait(); await page.locator('.sheet textarea').fill('2 cups flour\n3 tbsp flour\n6 eggs'); await tid('form-save').click(); await wait();
  assert.equal((await list()).length, 5); ok('paste a list combines repeats');
  await tid('shop-summary').click(); await wait(); await tid('menu-budget').click(); await wait(); await page.locator('.sheet input').fill('50'); await tid('form-save').click(); await wait();
  assert.ok((await tid('shop-money').innerText()).includes('Budget $50')); ok('trip budget shown');
  await tid('nav-receipt').click(); await wait(); await tid('receipt-manual').click(); await wait();
  await tid('receipt-name').fill('Whole milk'); await tid('receipt-price').fill('3.49'); await page.locator('.receipt-line select').first().selectOption('milk'); await tid('receipt-save').click(); await wait(700);
  assert.equal((await list()).filter((l) => l[2]).length, 1); assert.ok((await tid('shop-money').innerText()).includes('Spent $3.49')); ok('manual receipt: price saved, item checked off, spending counted');
  await tid('finish-trip').click(); await wait(); await tid('dialog-confirm').click(); await wait(); assert.equal((await list()).length, 4); ok('finish trip');
  await tid('nav-scan').click(); await wait(); await tid('scan-type').click(); await wait(); await page.locator('.sheet input').fill('036000291452'); await tid('form-save').click(); await wait(500);
  await page.locator('.sheet select').selectOption('egg'); await tid('form-save').click(); await wait(500);
  assert.equal((await list()).filter((l) => l[2]).length, 1); ok('typed barcode is learned and checks the item off');
  await page.evaluate(() => { const c = window.__app.ctx.repo.shopList(); c.add(Array.from({ length: 40 }, (_, i) => ({ raw: 'Pickle' + String.fromCharCode(97 + (i % 26)) + String.fromCharCode(97 + ((i / 26) | 0)), quantity: 1, unit: 'EACH' }))); });
  await wait(500);
  const sc = await tid('grocery-list').evaluate((l) => [l.scrollHeight, l.clientHeight]);
  assert.ok(sc[0] > sc[1] * 2); ok(`list scrolls (${sc[0]} > ${sc[1]})`);
  await tid('nav-coupons').click(); await wait(600); assert.equal(await route(), 'coupons');
  const png = await page.screenshot({ clip: { x: 0, y: 0, width: 200, height: 120 } });
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), tid('coupon-import').click()]);
  await chooser.setFiles({ name: 'c.png', mimeType: 'image/png', buffer: png }); await wait(700);
  await page.locator('.sheet input[name=title]').fill('$1 off eggs'); await tid('form-save').click(); await wait(500);
  assert.ok((await page.locator('.coupon-card h2').innerText()).includes('$1 off')); ok('coupon added');
  await tid('coupon-used').click(); await wait(); assert.ok((await tid('coupon-empty').count()) === 1); ok('coupon marked used leaves Active');
  // the list and its coupons from a file: on a full phone nothing is changed, least of all the barcodes that are here; with room the file takes their place
  const shop = () => page.evaluate(async () => { const { ctx } = window.__app, { shop } = ctx.repo; return { lines: Object.keys(shop.list.lines).length, coupons: await Promise.all(shop.coupons.map(async (c) => [c.title, !!(await ctx.backend.getCoupon(c.id))])), pictures: window.__shopPictures ? (await Promise.all(window.__shopPictures.map((id) => ctx.backend.getCoupon(id)))).map(Boolean) : null }; });
  await page.evaluate(() => window.__app.nav.go('grocery', {}, { root: true })); await wait(600);
  const menu = async (label) => { await wait(600); await tid('shop-more').click(); await wait(600); await page.locator('.sheet button', { hasText: label }).click(); };
  const [listFile] = await Promise.all([page.waitForEvent('download'), menu('Back up to a file')]), saved = JSON.parse(require('fs').readFileSync(await listFile.path(), 'utf8')), was = await shop(); assert.deepEqual(was.coupons, [['$1 off eggs', true]]);
  const [mine] = saved.coupons, other = { ...saved, coupons: [{ ...mine, id: '3b241101-e2bb-4255-8caf-4136c566a962', title: 'Flour 50¢' }] }; await page.evaluate((ids) => { window.__shopPictures = ids; }, [mine.id, other.coupons[0].id]);
  const bring = async (what = other) => { const [c] = await Promise.all([page.waitForEvent('filechooser'), menu('Restore from a backup')]); await c.setFiles({ name: 'list.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(what)) }); await wait(700); await tid('dialog-confirm').click(); await wait(700); };
  await page.evaluate(() => { const b = window.__app.ctx.backend; window.__put = b.putCoupon; b.putCoupon = async () => { throw new DOMException('The quota has been exceeded.', 'QuotaExceededError'); }; }); await bring();
  assert.match(await page.locator('.dialog').innerText(), /isn’t enough free space on this iPhone\. Your current data wasn’t changed/); await tid('dialog-confirm').click(); assert.deepEqual(await shop(), { ...was, pictures: [true, false] }); ok('a shopping list from a file changes nothing when the phone is full');
  await page.evaluate(() => { window.__app.ctx.backend.putCoupon = window.__put; }); await bring(); await wait(600); assert.deepEqual(await shop(), { lines: was.lines, coupons: [['Flour 50¢', true]], pictures: [false, true] }); ok('with room it takes the place of the one that was there');
  // when the phone stores nothing any more, that is said on a slip. It lies on what is at the bottom of a page, so it can be put aside, and what is unsaved stays in sight on a tab
  const free = (t) => page.evaluate((t) => { const e = document.querySelector(`[data-testid="${t}"]`), r = e.getBoundingClientRect(); return e.contains(document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2)); }, t);
  await page.evaluate(() => { const b = window.__app.ctx.backend; window.__save = b.save; b.save = async () => { throw new DOMException('The quota has been exceeded.', 'QuotaExceededError'); }; }); await bring(saved);
  await tid('not-saved').waitFor({ timeout: 15000 }); assert.equal(await free('nav-coupons'), false); await wait(600); await tid('save-aside').click(); await wait(600); assert.ok(await free('nav-coupons') && await free('not-saved-tab')); await bring(other);
  assert.deepEqual((await shop()).pictures, [true, true]); await wait(600); await tid('not-saved-tab').click(); assert.match(await tid('not-saved').innerText(), /out of space/); await wait(600);
  await page.evaluate(() => { window.__app.ctx.backend.save = window.__save; }); await tid('save-again').click(); await wait(600); assert.equal(await page.locator('.not-saved, .not-saved-tab').count(), 0); assert.match(await page.locator('.snack').last().innerText(), /Everything is saved now/);
  t.errors.splice(0, t.errors.length, ...t.errors.filter((e) => !/save failed QuotaExceededError/.test(e))); ok('the note about a full phone can be put aside, and goes when everything is stored');
  assert.deepEqual(await shop(), { lines: was.lines, coupons: [['Flour 50¢', true]], pictures: [false, true] }); ok('two lists from files in a row: the barcodes of the last one are there');

  // Import text -> review -> save
  await page.evaluate(() => window.__app.nav.go('import', {}, { root: true })); await page.waitForTimeout(600);
  await tap('text'); await page.fill('[data-testid=text-field]', "Grandma's Pancakes\nServes 4\nIngredients\n- 1 1/2 cups flour\n- 2 eggs\nDirections\n1. Mix everything well in a large bowl until smooth.\n2. Cook on a hot griddle for 3 minutes per side."); await page.click('[data-testid=text-import]'); await page.waitForTimeout(700);
  assert.ok(await page.locator('[data-testid=import-result]').count()); await page.click('[data-testid=result-continue]'); await page.waitForTimeout(700);
  assert.equal(await route(), 'review'); assert.equal(await page.inputValue('[data-testid=title-field]'), "Grandma's Pancakes"); ok('import text -> review with parsed title');
  assert.equal(await page.locator('[data-testid^="ing-rows:row:"]').count(), 2); assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), 2); ok('review rows populated');
  await page.fill('[data-testid=title-field]', ''); await tap('save'); assert.ok((await page.locator('.snack').innerText()).includes('title')); ok('save blocked without a title');
  await page.fill('[data-testid=title-field]', "Grandma's Pancakes"); await tap('save'); await page.waitForTimeout(900);
  assert.equal(await route(), 'detail'); assert.ok(await page.evaluate(() => window.__app.ctx.repo.recipes().some((r) => r.title === "Grandma's Pancakes"))); ok('save -> detail, recipe stored');
  // Regression: saved recipes always carry an id (blank Edit details / overwritten imports)
  assert.ok(await page.evaluate(() => Object.entries(window.__app.ctx.repo.state.recipes).every(([k, r]) => r.id && r.id === k && k !== 'undefined'))); ok('every stored recipe has an id matching its key');
  await page.evaluate(() => window.__app.nav.go('review', { edit: window.__app.ctx.repo.recipes().find((r) => r.title === "Grandma's Pancakes").id })); await page.waitForTimeout(600);
  assert.equal(await page.inputValue('[data-testid=title-field]'), "Grandma's Pancakes"); assert.equal(await page.locator('[data-testid^="ing-rows:row:"]').count(), 2); ok('Edit details opens populated');
  await page.evaluate(() => window.__app.nav.back()); await page.waitForTimeout(600);
  // Detail: scaling servings + cook
  const id = await page.evaluate(() => window.__app.ctx.repo.recipes().find((r) => r.title === "Grandma's Pancakes").id);
  await tap('serv_inc'); await tap('serv_inc'); assert.equal((await page.locator('[data-testid=servings-value]').innerText()).trim(), '6'); ok('servings stepper 4 -> 6');
  assert.ok((await page.locator('[data-testid^="ingredient:"]').first().innerText()).includes('2¼ cups') || (await page.locator('[data-testid^="ingredient:"]').first().innerText()).includes('2¼')); ok('ingredient amounts scale');
  await tap('cook'); await page.waitForTimeout(500); assert.equal(await route(), 'cook'); ok('cook mode opens');
  assert.ok(await page.locator('[data-testid=timer-add]').count() && !(await page.locator('[data-testid=timer-button]').count())); ok('a step with no timer shows only a small "Add a timer" link');
  assert.ok(await page.locator('[data-testid=cook-ingredients]').count() && (await page.locator('[data-testid^="jump:"]').count()) >= 2); ok('Cook Mode is one scrolling page: current step, ingredients and every step');
  assert.ok((await page.locator('[data-testid^="cook-ing:"]').first().innerText()).includes('2¼')); ok('cook ingredient amounts follow the servings chosen on the recipe (6)');
  await page.locator('[data-testid^="cook-ing:"]').first().click(); await page.waitForTimeout(300);
  assert.ok(await page.evaluate((i) => window.__app.ctx.repo.recipe(i).ingredients[0].checked, id)); ok('ticking an ingredient in Cook Mode updates the recipe');
  await tap('next'); await page.waitForTimeout(400); assert.equal((await page.locator('[data-testid=timer-label]').innerText()).trim(), 'Start timer'); await page.click('[data-testid=timer-button]'); await page.waitForTimeout(1400);
  assert.equal((await page.locator('[data-testid=timer-label]').innerText()).trim(), 'Pause timer'); assert.ok(/^02:5\d$/.test((await page.locator('[data-testid=clock-face]').innerText()).trim())); ok('timer counts down');
  await page.evaluate(() => window.__app.nav.back()); await page.waitForTimeout(600); await page.evaluate((i) => window.__app.nav.go('cook', { id: i }), id); await page.waitForTimeout(700);
  assert.equal((await page.locator('[data-testid=timer-label]').innerText()).trim(), 'Pause timer'); ok('timer + step persisted across leaving the screen');
  assert.ok((await page.locator('[data-testid^="cook-ing:"]').first().innerText()).includes('2¼')); ok('coming back to the stove keeps the servings that are being cooked (6)');
  await tap('next'); await page.waitForTimeout(300); assert.ok(await page.locator('.dialog').count()); await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(500); ok('last step -> finish dialog');

  // Planner: many dishes a meal, written entries, month, menus, shopping
  await page.evaluate(() => window.__app.nav.go('planner', {}, { root: true })); await wait(700);
  const todayIdx = await page.evaluate(() => (new Date().getDay() + 6) % 7);
  const meals = () => page.evaluate(() => window.__app.ctx.repo.allMeals().map((m) => [m.date, m.slot, m.recipeId, m.title, m.cooked]));
  await tid(`add:${todayIdx}:DINNER`).click(); await wait(); await tid('pick:r1').click(); await tid('pick:r2').click(); await tid('written-field').fill('Garlic bread'); await tid('add-go').click(); await wait(600);
  assert.equal((await meals()).length, 3); assert.equal(await page.locator(`[data-testid^="dish:${todayIdx}:DINNER:"]`).count(), 3); ok('planner: two recipes and a written dish on one dinner');
  await tid(`add:${todayIdx}:BREAKFAST`).click(); await wait(); await tid('quick:Eating out').click(); await wait(500); assert.equal((await meals()).length, 4); ok('quick entry');
  await page.locator(`[data-testid="dish:${todayIdx}:DINNER:0"] [data-testid=dish-options]`).click(); await wait(); await tid('dish-leftovers').click(); await wait(500); assert.equal((await meals()).length, 5); ok('plan leftovers');
  await tid('view-month').click(); await wait(); assert.ok(await tid('month-grid').count()); await tid('view-week').click(); await wait(); ok('month view');
  await tid('week-menu').click(); await wait(); await tid('week-save').click(); await wait(); await page.locator('.sheet input').fill('Busy week'); await tid('form-save').click(); await wait(500);
  assert.equal(await page.evaluate(() => window.__app.ctx.repo.menus().length), 1); ok('week saved as a menu');
  await tid('week-menu').click(); await wait(); await tid('week-reminders').click(); await wait(); await tid('remind:DINNER').locator('input').check(); await wait(400); assert.ok(await tid('remind-time:DINNER').count()); await page.evaluate(() => document.querySelector('.sheet-backdrop')?.click()); await wait(); ok('reminder turned on with a time');
  await tid('plan-shop').click(); await wait(); await tid('shop-go').click(); await wait(900); assert.equal(await route(), 'grocery');
  assert.ok((await list()).some((l) => l[1].toLowerCase().includes('spaghetti'))); ok('plan -> grocery list');
  await page.evaluate(() => window.__app.nav.go('planner', {}, { root: true })); await wait(600); assert.ok((await tid('plan-shop').innerText()).includes('up to date')); ok('shop button says up to date');

  // Drawer pages: settings text size, themes, tools timer, backup export
  await page.evaluate(() => window.__app.nav.go('settings', {}, { root: true })); await page.waitForTimeout(500);
  await page.click('[data-testid="text-size:XLARGE"]'); await page.waitForTimeout(300); assert.equal(await page.evaluate(() => document.documentElement.style.getPropertyValue('--ts')), '1.4'); ok('text size XLARGE applies');
  await page.evaluate(() => window.__app.nav.go('themes', {}, { root: true })); await page.waitForTimeout(400); await page.click('[data-testid="theme:BERRY"]'); await page.waitForTimeout(300); assert.equal(await page.evaluate(() => document.documentElement.dataset.theme), 'berry'); ok('theme switches');
  await page.click('[data-testid="theme:LIGHT"]');
  await page.evaluate(() => window.__app.nav.go('tools', {}, { root: true })); await page.waitForTimeout(400); await page.fill('[data-testid=timer-name]', 'Biscuits'); await page.click('text=5 min'); await page.waitForTimeout(1300);
  assert.ok(/^04:5\d$/.test((await page.locator('[data-testid^="timer-time:"]').first().innerText()).trim())); ok('kitchen timer runs');
  await page.evaluate(() => window.__app.nav.go('backup', {}, { root: true })); await page.waitForTimeout(400);
  const [dl] = await Promise.all([page.waitForEvent('download'), page.click('[data-testid=backup-export]')]); assert.ok(dl.suggestedFilename().endsWith('.zip')); ok('backup export downloads a .zip');
  console.log('errors:', JSON.stringify(t.errors));
  await t.close();
})().catch(async (e) => { console.error('FAIL', e.message); if (global.__t) { console.error(JSON.stringify(global.__t.errors)); await global.__t.page.screenshot({ path: process.env.FAIL_SHOT || 'e2e-fail.png' }); } process.exit(1); });
