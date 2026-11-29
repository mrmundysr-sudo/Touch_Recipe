// Review & Save as one open page (phone size): nothing clipped, rows editable, Save pinned, amounts tidied, delete + undo.
const { chromium } = require('playwright'); const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0);
  const browser = await chromium.launch(); const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  const page = await ctx.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app); await page.waitForFunction(() => window.__app.nav.current?.name === 'hub', null, { timeout: 15000 });
  await page.evaluate(() => window.__app.nav.go('import')); await page.waitForTimeout(400);
  await page.evaluate(async () => { const m = await import('/js/engine/models.js'); const { ctx } = window.__app;
    ctx.importSession.draft = { recipe: m.Recipe({ title: 'Test Soup', servings: 4, ingredients: ['0.33333334326744 cup diced pepper', '1 1/2 cups stock', '2 cloves garlic'].map((t) => m.Ingredient({ text: t })), directions: ['Chop.', 'Simmer for 10 minutes.'].map((t) => m.Direction({ text: t })) }), warnings: [], confidence: null, imageCandidates: [] };
    window.__app.nav.go('review'); });
  await page.waitForTimeout(700);
  const q = (t) => page.locator(`[data-testid="${t}"]`);
  assert.equal(await q('ing-rows:row:0').count(), 1);
  // no small scrolling boxes: only the page body scrolls
  const nested = await page.evaluate(() => [...document.querySelectorAll('.sp *')].filter((e) => { const o = getComputedStyle(e).overflowY; return (o === 'auto' || o === 'scroll') && !e.classList.contains('sp-body') && e.scrollHeight > e.clientHeight + 2; }).length);
  assert.equal(nested, 0, 'nested scrollers');
  // rows do not overlap and Save stays on screen after scrolling to the bottom
  await page.evaluate(() => { const b = document.querySelector('.sp-body'); b.scrollTop = b.scrollHeight; });
  const save = await page.locator('[data-art=save]').boundingBox(); assert.ok(save && save.y + save.height <= 844 && save.y > 400, 'save pinned');
  await page.evaluate(() => { document.querySelector('.sp-body').scrollTop = 0; });
  // tidy on leaving the line
  const ta = page.locator('[data-testid="ing-rows:row:1"] textarea'); await ta.click(); await ta.fill('1 1/2 cups stock'); await page.locator('[data-testid=title-field]').click();
  assert.equal(await ta.inputValue(), '1½ cups stock');
  // Enter adds a line below; the controls are at least 44px
  await page.locator('[data-testid="ing-rows:row:0"] textarea').click(); await page.keyboard.press('Enter'); await page.waitForTimeout(200);
  assert.equal(await page.locator('[data-testid^="ing-rows:row:"]').count(), 4);
  const mini = await page.locator('[data-testid="ing-rows:row:0"] .sp-mini').first().boundingBox(); assert.ok(mini.width >= 44 && mini.height >= 44);
  // the new empty line is row 1: move it down and back up, then delete it with Undo
  await page.locator('[data-testid="ing-rows:row:1"] [aria-label="Move down"]').click(); await page.waitForTimeout(150);
  assert.equal(await page.locator('[data-testid="ing-rows:row:1"] textarea').inputValue(), '1½ cups stock');
  await page.locator('[data-testid="ing-rows:row:2"] [aria-label="Move up"]').click(); await page.waitForTimeout(150);
  await page.locator('[data-testid="ing-rows:row:1"] .sp-mini').first().click(); await page.waitForTimeout(300);
  await page.getByText('Delete this line').click(); await page.waitForTimeout(300);
  assert.equal(await page.locator('[data-testid^="ing-rows:row:"]').count(), 3); assert.ok((await page.locator('.snack').innerText()).includes('Line deleted'));
  await page.locator('.snack button').click(); await page.waitForTimeout(300); assert.equal(await page.locator('[data-testid^="ing-rows:row:"]').count(), 4);
  // Enter splits at the cursor; Backspace at the very start joins back; Undo restores
  const dir = (n) => page.locator(`[data-testid="dir-rows:row:${n}"] textarea`);
  const n0 = await page.locator('[data-testid^="dir-rows:row:"]').count();
  await dir(1).scrollIntoViewIfNeeded(); await dir(1).click(); await dir(1).evaluate((t) => t.setSelectionRange(6, 6)); await page.keyboard.press('Enter'); await page.waitForTimeout(250);
  assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), n0 + 1); assert.equal(await dir(1).inputValue(), 'Simmer'); assert.equal(await dir(2).inputValue(), 'for 10 minutes.');
  assert.equal(await page.evaluate(() => document.activeElement.selectionStart === 0 && document.activeElement.value === 'for 10 minutes.'), true);
  await page.keyboard.press('Backspace'); await page.waitForTimeout(250);
  assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), n0); assert.equal(await dir(1).inputValue(), 'Simmer for 10 minutes.');
  assert.equal(await page.evaluate(() => document.activeElement.selectionStart), 'Simmer '.length); assert.ok((await page.locator('.snack').innerText()).includes('Joined'));
  await page.locator('.snack button').click(); await page.waitForTimeout(250); assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), n0 + 1);
  await dir(2).click(); await dir(2).evaluate((t) => t.setSelectionRange(0, 0)); await page.keyboard.press('Backspace'); await page.waitForTimeout(250); assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), n0);   // join again for the save below
  await dir(0).click(); await dir(0).evaluate((t) => t.setSelectionRange(0, 0)); await page.keyboard.press('Backspace'); await page.waitForTimeout(150);
  assert.equal(await page.locator('[data-testid^="dir-rows:row:"]').count(), n0, 'first line: nothing happens');
  await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/review-page.png` });
  await page.locator('[data-art=save]').click(); await page.waitForTimeout(900);
  const saved = await page.evaluate(() => window.__app.ctx.repo.recipes().find((r) => r.title === 'Test Soup')?.ingredients.map((i) => i.text));
  assert.ok(saved && saved.includes('⅓ cup diced pepper') && saved.includes('1½ cups stock'), JSON.stringify(saved));
  assert.deepEqual(errors, []); console.log('ok review page');
  await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
