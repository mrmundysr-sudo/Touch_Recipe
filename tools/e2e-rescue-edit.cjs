// Developer-only end-to-end check of editing inside a Recipe Rescue line: tap puts the cursor where you tapped, typing and deleting work,
// Enter splits the line at the cursor, and Undo steps back.  node tools/e2e-rescue-edit.cjs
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
  const tid = (id) => page.locator(`[data-testid="${id}"]`);
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForFunction(() => window.__app.nav.current && window.__app.nav.current.name === 'hub', null, { timeout: 20000 }); await page.waitForTimeout(500);
  await page.evaluate(async () => {
    const { ctx, nav } = window.__app;
    ctx.importSession.draft = await ctx.importer.import({ type: 'text', text: "Pancakes\nIngredients\n2 cups flour\nMethod\nMix the flour and sugar. Add milk and whisk until smooth.\nCook on a hot pan." });
    nav.go('import', {});
  });
  await page.waitForTimeout(800);
  await page.evaluate(() => window.__app.nav.go('rescue', {}));
  await page.waitForSelector('[data-testid="dir-line"]'); await page.waitForTimeout(500);
  const steps = () => page.evaluate(() => [...document.querySelectorAll('[data-testid="dir-line"]')].map((l) => (l.querySelector('textarea') ? l.querySelector('textarea').value : l.querySelector('.sp-linetext').textContent)));
  const n0 = (await steps()).length;
  const body = tid('dir-body').first(); await body.evaluate((el) => el.scrollIntoView({ block: 'center' })); await page.waitForTimeout(150); const box = await body.boundingBox(); console.log('box', JSON.stringify(box), await page.evaluate(() => { const l=[...document.querySelectorAll('[data-testid=dir-line]')]; return l.length + ' lines, route ' + window.__app.nav.current.name; })); await page.screenshot({ path: '/tmp/e2e-edit/pre.png' });

  // tapping inside the text puts the cursor there (not at the start, not at the end)
  await page.mouse.click(box.x + box.width * 0.5, box.y + 8); await page.waitForTimeout(200);
  const ta = tid('dir-edit'); assert.equal(await ta.count(), 1, 'an editor opens in the line');
  const pos = await ta.evaluate((t) => [t.selectionStart, t.value.length]);
  assert.ok(pos[0] > 2 && pos[0] < pos[1] - 2, `cursor lands where tapped (${pos})`); ok('tap puts the cursor where you tapped');
  assert.equal(await ta.evaluate((t) => document.activeElement === t), true); ok('the editor has the keyboard');

  // type and delete at the cursor, then tap away: it is saved in place and one undo reverts it
  const firstBefore = (await steps())[0];
  await page.keyboard.type('XY'); await page.keyboard.press('Backspace');
  await tid('rescue-add').focus(); await page.waitForTimeout(200);
  const after = (await steps())[0]; assert.ok(after.includes('X') && !after.includes('XY') && after.length === firstBefore.length + 1, 'typed one letter net: ' + after); ok('typing and deleting at the cursor');
  assert.equal(await tid('dir-edit').count(), 0, 'editor closed after leaving the line');
  assert.equal(await tid('rescue-undo').isEnabled(), true); ok('the edit can be undone');
  await tid('rescue-undo').click(); await page.waitForTimeout(200); assert.equal((await steps())[0], firstBefore); ok('undo restores the text');

  // Enter splits at the cursor
  const b2 = await tid('dir-body').first().boundingBox();
  await page.mouse.click(b2.x + b2.width * 0.5, b2.y + 8); await page.waitForTimeout(200);
  const full = await tid('dir-edit').inputValue(); const at = await tid('dir-edit').evaluate((t) => t.selectionStart);
  await page.keyboard.press('Enter'); await page.waitForTimeout(250);
  const s1 = await steps(); assert.equal(s1.length, n0 + 1, 'one more step'); 
  assert.equal(s1[0], full.slice(0, at).trim()); assert.equal(s1[1], full.slice(at).trim()); ok('Enter makes a new step from all the text below the cursor');
  assert.equal(await page.evaluate(() => { const a = document.activeElement; return a && a.tagName === 'TEXTAREA' && a.selectionStart === 0 && a.closest('[data-testid=dir-line]') === document.querySelectorAll('[data-testid=dir-line]')[1]; }), true); ok('the cursor moves to the start of the new step');
  await page.screenshot({ path: process.env.SHOTS ? process.env.SHOTS + '/split.png' : '/dev/null' }).catch(() => {});
  await page.keyboard.type('Then '); await tid('rescue-add').focus(); await page.waitForTimeout(200);
  assert.ok((await steps())[1].startsWith('Then ')); ok('typing continues in the new step');
  await tid('rescue-undo').click(); await tid('rescue-undo').click(); await page.waitForTimeout(250);
  assert.deepEqual(await steps(), [firstBefore, ...(await steps()).slice(1)]); assert.equal((await steps()).length, n0); ok('undo twice puts the step back together');

  // Enter at the end makes an empty step; leaving it empty removes it
  const b3 = await tid('dir-body').nth(n0 - 1).boundingBox(); await page.mouse.click(b3.x + b3.width - 2, b3.y + 8); await page.waitForTimeout(200);
  await page.keyboard.press('End'); await page.keyboard.press('Enter'); await page.waitForTimeout(250);
  assert.equal((await steps()).length, n0 + 1); await tid('rescue-add').focus(); await page.waitForTimeout(250);
  assert.equal((await steps()).length, n0); ok('an empty new step that is left empty goes away');

  // Backspace at the very start joins the step onto the one above; Undo splits it again
  const two = await steps(); const n1 = two.length;
  const b4 = await tid('dir-body').nth(1).boundingBox(); await page.mouse.click(b4.x + 6, b4.y + 8); await page.waitForTimeout(200);
  await tid('dir-edit').evaluate((t) => t.setSelectionRange(0, 0)); await page.keyboard.press('Backspace'); await page.waitForTimeout(300);
  const j = await steps(); assert.equal(j.length, n1 - 1, 'one step fewer'); assert.equal(j[0], (two[0] + ' ' + two[1]).trim()); ok('Backspace at the start joins the step above');
  assert.equal(await page.evaluate((len) => { const a = document.activeElement; return a && a.tagName === 'TEXTAREA' && a.selectionStart === len; }, two[0].length + 1), true); ok('the cursor sits at the join');
  assert.ok((await page.locator('.snack').innerText()).includes('Joined with the line above')); await page.keyboard.press('Escape'); await page.waitForTimeout(150);
  await tid('rescue-undo').click(); await page.waitForTimeout(250); assert.deepEqual(await steps(), two); ok('one Undo splits it again');
  // Backspace at the start of the first step does nothing
  const b5 = await tid('dir-body').first().boundingBox(); await page.mouse.click(b5.x + 6, b5.y + 8); await page.waitForTimeout(200);
  await tid('dir-edit').evaluate((t) => t.setSelectionRange(0, 0)); await page.keyboard.press('Backspace'); await page.waitForTimeout(200);
  assert.equal(await tid('dir-edit').count(), 1, 'still editing'); assert.equal((await steps()).length, n1); await page.keyboard.press('Escape'); ok('Backspace on the first step does nothing');

  // the line menu is still there
  await tid('dir-line').first().locator('[data-testid=line-menu]').click(); await page.waitForTimeout(250);
  assert.ok(await page.locator('.sheet').getByText('Delete line').count() > 0); ok('the ⋯ button still opens the line menu');

  // the message with Undo follows the finger: a nudge brings it back, a flick takes it away, and the line stays deleted
  await page.locator('.sheet').getByText('Delete line').click(); await page.waitForTimeout(400);
  const slip = tid('snack'); assert.ok((await slip.innerText()).includes('Line deleted')); const left = await steps(); assert.equal(left.length, n1 - 1);
  const pull = async (dx, dy) => { const b = await slip.boundingBox(); await page.mouse.move(b.x + 40, b.y + b.height / 2); await page.mouse.down(); await page.mouse.move(b.x + 40 + dx, b.y + b.height / 2 + dy, { steps: 6 }); await page.mouse.up(); await page.waitForTimeout(120); };
  await pull(20, -6); assert.equal(await slip.count(), 1, 'a nudge leaves the message');
  await pull(0, -44); assert.equal(await slip.count(), 0, 'a flick takes the message away'); assert.deepEqual(await steps(), left); ok('a flick takes a message away and changes nothing else');
  await tid('rescue-undo').click(); await page.waitForTimeout(250); assert.equal((await steps()).length, n1); ok('Undo at the top still brings the line back');
  // what is typed while the draft is being written stays, on the page and in the draft: the first writing is held until the second change is made
  await page.evaluate(() => { const d = window.__app.ctx.drafts, save = d.save; d.save = async (x) => { d.save = save; const done = await save.call(d, x); await new Promise((r) => { window.__writeOn = r; }); return done; }; });
  const write = async (n, words) => { const b = await tid('dir-body').nth(n).boundingBox(); await page.mouse.click(b.x + 6, b.y + 8); await page.waitForTimeout(100); await page.keyboard.press('Home'); await page.keyboard.type(words); };
  await write(0, 'First. '); await tid('rescue-add').focus(); await page.waitForFunction(() => window.__writeOn);
  await write(1, 'Second. '); await page.evaluate(() => { document.querySelector('[data-testid="rescue-add"]').focus(); window.__writeOn(); }); await page.waitForTimeout(1000);
  const both = await steps(); assert.ok(both[0].startsWith('First. ') && both[1].startsWith('Second. '), 'both are on the page: ' + both);
  const kept = await page.evaluate(async () => (await window.__app.ctx.drafts.list())[0].recipe.directions.map((d) => d.text)); assert.deepEqual(kept, both, 'and in the draft'); ok('what is typed while the draft is being written is kept');
  await tid('rescue-undo').click(); await page.waitForTimeout(250); const one = await steps(); assert.ok(one[0].startsWith('First. ') && !one[1].startsWith('Second. '), 'one Undo takes back the last change only: ' + one); ok('and one Undo takes back that change only');
  // a full phone: it is said, and leaving asks, instead of costing the last change or not answering at all
  await page.waitForTimeout(700); await page.evaluate(() => { window.__app.ctx.drafts.backend.putDraft = async () => { throw new DOMException('No room', 'QuotaExceededError'); }; });
  await write(1, 'Third. '); await tid('rescue-add').focus(); await page.waitForTimeout(800); assert.match(await page.locator('.snack').last().innerText(), /can’t be kept as you go/);
  const where = () => page.evaluate(() => window.__app.nav.current.name), ask = page.locator('.dialog-title', { hasText: 'This can’t be kept right now' });
  await tid('back-chip').click(); await ask.waitFor(); await page.locator('.dialog button', { hasText: 'Stay here' }).click(); await page.waitForTimeout(300); assert.equal(await where(), 'rescue'); assert.ok((await steps())[1].startsWith('Third. '), 'the words are still on the page');
  await page.evaluate(() => { delete window.__app.ctx.drafts.backend.putDraft; }); await page.waitForTimeout(400); await tid('back-chip').click(); await page.waitForFunction(() => window.__app.nav.current.name !== 'rescue'); assert.equal(await ask.count(), 0);
  assert.ok((await page.evaluate(async () => (await window.__app.ctx.drafts.list())[0].recipe.directions[1].text)).startsWith('Third. ')); ok('on a full phone leaving asks; once there is room again the change is kept');
  assert.deepEqual(errors, [], 'no console errors: ' + errors.join('\n'));
  await browser.close(); srv.close(); console.log('rescue edit e2e passed');
})().catch((e) => { console.error('FAILED', e); process.exit(1); });
