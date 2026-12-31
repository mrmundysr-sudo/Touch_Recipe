// The review screen (photos, PDFs, pasted text, recordings, files) with categories: the app's guess arrives sorted and coloured, the box
// tool + floating picker give a group of words a category, later swipes use the latest category, undo/redo walk the whole history, and the
// result reaches Recipe Rescue with the right fields. Pasted text is used because it needs no text-recognition bridge.
// Run: node tools/e2e-reviewcats.cjs
const { chromium } = require('playwright'); const assert = require('assert');
const TEXT = ['Smoky Weeknight Chili', 'Prep Time: 15 minutes Cook Time: 45 minutes', 'Ingredients', '2 tablespoons olive oil', '1 large onion, diced', '3 cloves garlic, minced',
  'Directions', '1. Heat the oil in a large pot over medium heat and cook the onion until soft.', '2. Add the garlic and cook one minute more.', 'Notes', 'Keeps four days in the fridge.', '', 'Blue folder on the shelf.'].join('\n');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await ctx.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.addInitScript(() => { window.Capacitor = { isNativePlatform: () => true, isPluginAvailable: () => true, convertFileSrc: (u) => u, Plugins: { TouchRecipeVideo: { saveImage: async () => ({ path: '/tmp/x.jpg' }), deleteFiles: async () => ({ deleted: 0 }) } } }; });
  await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 15000 });
  await page.getByText("Let’s cook").click(); await page.waitForTimeout(400);
  await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600);
  await page.evaluate(() => document.querySelector('[data-art="text"]').dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true })));
  await page.waitForSelector('[data-testid=text-field]'); await page.fill('[data-testid=text-field]', TEXT); await page.locator('[data-testid=text-import]').click();
  await page.waitForSelector('[data-testid=rec-doc] .rec-w'); await page.waitForTimeout(500);

  const runs = () => page.evaluate(() => [...document.querySelectorAll('.rec-run')].map((r) => r.dataset.cat));
  const catOf = (text) => page.evaluate((t) => { const w = [...document.querySelectorAll('.rec-w')].find((x) => x.textContent === t); return w ? (w.className.match(/(?:^|\s)c-(\w+)/) || [])[1] || null : undefined; }, text);
  const box = async (text, nth = 0) => (await page.locator('.rec-w', { hasText: new RegExp('^' + text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '$') }).nth(nth).boundingBox());
  const drag = async (a, b, steps = 14) => { await page.mouse.move(a.x, a.y); await page.mouse.down(); await page.mouse.move(b.x, b.y, { steps }); await page.mouse.up(); await page.waitForTimeout(150); };
  const pickerLabel = () => page.evaluate(() => { const p = document.querySelector('[data-testid=rec-picker]'); return p.style.display === 'none' ? null : p.children[1].textContent; });
  const undoCount = async () => { let n = 0; while (!(await page.locator('[data-testid=rec-undo]').isDisabled())) { await page.locator('[data-testid=rec-undo]').click(); await page.waitForTimeout(80); n++; } return n; };

  console.log('the guess arrives sorted into categories');
  const first = await runs();
  for (const c of ['title', 'time', 'ingredients', 'steps', 'notes']) assert.ok(first.includes(c), `a ${c} bubble is drawn (${[...new Set(first)]})`);
  assert.strictEqual(await catOf('Smoky'), 'title'); assert.strictEqual(await catOf('olive'), 'ingredients'); assert.strictEqual(await catOf('Heat'), 'steps'); assert.strictEqual(await catOf('Keeps'), 'notes', 'what stands under Notes is a note'); assert.strictEqual(await catOf('Blue'), null, 'a line that belongs to nothing starts plain');
  console.log('ok  title, time, ingredients, steps and notes each get their own colour');
  const colours = await page.evaluate(() => [...new Set([...document.querySelectorAll('.rec-run')].map((r) => r.style.background))]); assert.strictEqual(colours.length, 5);

  console.log('the box tool gives a plain line a category');
  const k1 = await box('Blue'), k2 = await box('shelf.');
  await page.locator('[data-testid=rec-box]').click();
  const b1 = await box('Blue'), b2 = await box('shelf.');
  await page.mouse.move(b1.x - 6, b1.y - 5); await page.mouse.down(); await page.mouse.move(b2.x + b2.width + 6, b2.y + b2.height + 5, { steps: 10 });
  assert.ok((await page.evaluate(() => document.querySelectorAll('.rec-run').length)) >= 1);
  await page.mouse.up(); await page.waitForTimeout(200);
  assert.strictEqual(await page.locator('[data-testid=rec-box]').getAttribute('aria-pressed'), 'false', 'releasing ends the box tool');
  const guess = await pickerLabel(); assert.ok(guess, 'the picker shows after the box');
  assert.ok(await catOf('Blue'), 'the boxed words took the guessed category straight away');
  console.log('ok  box -> guess shown first:', guess);

  console.log('the picker loops both ways, one history step each');
  const lab = await page.locator('[data-testid=rec-picker]').evaluate((p) => { const r = p.children[1].getBoundingClientRect(); return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; });
  const seen = [guess];
  for (let i = 0; i < 5; i++) { await drag(lab, { x: lab.x - 60, y: lab.y }, 6); seen.push(await pickerLabel()); }
  assert.strictEqual(seen[5], seen[0], `five steps forward loop back to ${seen[0]} (${seen})`);
  await drag(lab, { x: lab.x + 60, y: lab.y }, 6); const back = await pickerLabel(); assert.notStrictEqual(back, seen[0]);
  const label2cat = { Title: 'title', Notes: 'notes', Time: 'time', Ingredients: 'ingredients', Steps: 'steps' };
  assert.strictEqual(await catOf('Blue'), label2cat[back], 'the words follow the label');
  console.log('ok  picker loops forward and back:', seen.join(' > '), '| back to', back);
  await page.mouse.click(lab.x, lab.y); assert.strictEqual(await pickerLabel(), null, 'tapping the label accepts it');

  console.log('the latest category is the active one for swipes');
  await drag({ x: k1.x - 4, y: k1.y + k1.height / 2 }, { x: k2.x + k2.width + 4, y: k2.y + k2.height / 2 });   // already that category: no change
  const o1 = await box('olive'), o2 = await box('oil');   // take "olive oil" out, then swipe it back in
  await drag({ x: o2.x + o2.width - 2, y: o2.y + o2.height / 2 }, { x: o1.x + 2, y: o1.y + o1.height / 2 });
  assert.strictEqual(await catOf('olive'), null);
  await drag({ x: o1.x + 2, y: o1.y + o1.height / 2 }, { x: o2.x + o2.width - 2, y: o2.y + o2.height / 2 });
  assert.strictEqual(await catOf('olive'), label2cat[back], 'a swipe to the right adds words in the category chosen last');
  console.log('ok  swipe adds in the latest category:', back);

  console.log('undo / redo through the whole history');
  const steps = await undoCount();
  assert.ok(steps >= 9, `many steps undone (${steps})`);
  assert.deepStrictEqual(await runs(), first, 'undo returns to exactly what the app first guessed');
  for (let i = 0; i < steps; i++) { await page.locator('[data-testid=rec-redo]').click(); await page.waitForTimeout(60); }
  assert.strictEqual(await page.locator('[data-testid=rec-redo]').isDisabled(), true, 'redo goes forward to the latest step');
  assert.strictEqual(await catOf('olive'), label2cat[back]);
  console.log(`ok  ${steps} steps back to the beginning and forward again`);

  console.log('finish: the categories reach Recipe Rescue');
  await page.locator('[data-testid=rec-scroll]').evaluate((e) => { e.scrollTop = e.scrollHeight; }); await page.waitForTimeout(300);
  await page.locator('[data-testid=rec-check]').click();
  await page.waitForFunction(() => window.__app.nav.current?.name === 'rescue', null, { timeout: 15000 });
  await page.waitForFunction(async () => (await window.__app.ctx.drafts.list()).length > 0);
  const d = await page.evaluate(async () => { const x = (await window.__app.ctx.drafts.list())[0].recipe; return { title: x.title, prep: x.prepMinutes, cook: x.cookMinutes, ing: x.ingredients.filter((i) => !i.header).length, dir: x.directions.filter((i) => !i.header).length, dirs: x.directions.filter((i) => !i.header).map((i) => i.text), notes: x.notes }; });
  assert.strictEqual(d.title, 'Smoky Weeknight Chili'); assert.strictEqual(d.prep, 15); assert.strictEqual(d.cook, 45); assert.strictEqual(d.ing, 3);   // "2 tablespoons", the onion, the garlic (the olive oil was moved to Steps by the test)
  assert.strictEqual(d.dir, 4); assert.ok(d.dirs.some((t) => /Blue folder on the shelf/.test(t)) && d.dirs.some((t) => /^olive oil$/.test(t)), 'the words the test moved to Steps are steps: ' + JSON.stringify(d.dirs));
  console.log('ok  Rescue has title, prep 15, cook 45, 3 ingredients, the 4 steps the person chose', JSON.stringify(d.dirs));

  console.log('two recipes in one text: the first is coloured, and a note says so by name');
  await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(600);
  await page.evaluate(() => document.querySelector('[data-art="text"]').dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true })));
  await page.waitForSelector('[data-testid=text-field]'); await page.fill('[data-testid=text-field]', ['Tomato Soup', 'Serves 4', 'Ingredients', '2 cups stock', '3 tomatoes', 'Directions', 'Simmer everything for 20 minutes.', '', 'Garlic Bread', 'Serves 6', 'Ingredients', '1 loaf bread', '4 cloves garlic', 'Directions', 'Bake at 400 for 10 minutes.'].join('\n')); await page.locator('[data-testid=text-import]').click();
  await page.waitForSelector('[data-testid=rec-doc] .rec-w'); await page.waitForTimeout(500);
  const note = await page.locator('[data-testid=snack]').innerText(); assert.ok(note.includes('There seem to be 2 recipes here. The first one, “Tomato Soup”, is colored.'), note);
  assert.strictEqual(await catOf('Tomato'), 'title'); assert.strictEqual(await catOf('stock'), 'ingredients'); assert.strictEqual(await catOf('Garlic'), null); assert.strictEqual(await catOf('cloves'), null);
  if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/two-recipes.png` });
  console.log('ok ', note.replace(/\n/g, ' | '));
  const isColoured = async (name) => { const o1 = name === 'Tomato' ? 'Garlic' : 'Tomato'; assert.strictEqual(await catOf(name), 'title'); assert.strictEqual(await catOf(o1), null); assert.strictEqual(await catOf(name === 'Tomato' ? 'stock' : 'cloves'), 'ingredients'); assert.strictEqual(await catOf(name === 'Tomato' ? 'cloves' : 'stock'), null); };
  await page.getByRole('button', { name: 'Use the other one' }).click(); await page.waitForTimeout(300); await isColoured('Garlic');
  assert.ok((await page.locator('[data-testid=snack]').innerText()).includes('“Garlic Bread” is colored now.')); if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/two-recipes-other.png` });
  await page.locator('[data-testid=rec-undo]').click(); await page.waitForTimeout(200); await isColoured('Tomato'); await page.locator('[data-testid=rec-redo]').click(); await page.waitForTimeout(200); await isColoured('Garlic');
  await page.locator('[data-testid=rec-more]').click(); await page.locator('[data-testid=rec-more-other]').click(); await page.waitForTimeout(600); await isColoured('Tomato');
  await page.locator('[data-testid=rec-more]').click(); await page.locator('[data-testid=rec-more-other]').click(); await page.waitForTimeout(600); await isColoured('Garlic');
  const had = await page.evaluate(async () => (await window.__app.ctx.drafts.list()).length);
  await page.locator('[data-testid=rec-scroll]').evaluate((e) => { e.scrollTop = e.scrollHeight; }); await page.waitForTimeout(300); await page.locator('[data-testid=rec-check]').click();
  await page.waitForFunction(() => window.__app.nav.current?.name === 'rescue', null, { timeout: 15000 }); await page.waitForTimeout(500);
  const g = await page.evaluate(async () => (await window.__app.ctx.drafts.list()).map((x) => ({ title: x.recipe.title, servings: x.recipe.servings, ing: x.recipe.ingredients.filter((i) => !i.header).map((i) => i.text), dir: x.recipe.directions.filter((i) => !i.header).map((i) => i.text) })).find((x) => x.title === 'Garlic Bread'));
  assert.deepStrictEqual(g, { title: 'Garlic Bread', servings: 6, ing: ['1 loaf bread', '4 cloves garlic'], dir: ['Bake at 400 for 10 minutes.'] }, `${had} drafts before`);
  console.log('ok  one tap colours the other recipe instead; undo, redo and the menu do it too; it becomes the recipe:', JSON.stringify(g));
  assert.deepStrictEqual(errors, [], 'no console errors: ' + errors.join(' | '));
  await browser.close(); srv.close(); console.log('review categories e2e passed');
})().catch((e) => { console.error(e); process.exit(1); });
