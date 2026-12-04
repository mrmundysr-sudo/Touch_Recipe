// Developer-only check of the Cook Mode split screen at phone sizes: two equal halves under the title bar, nothing overlapping, the step shown as
// large as it fits (44 down to 22 at Normal text, scaled by the Text size setting), a long step scrolling, and the whole recipe below.
//   NODE_PATH=$(npm root -g) node tools/e2e-cook-layout.cjs
const { chromium } = require('playwright');
const assert = require('assert');
const words = (n) => Array.from({ length: n }, (_, i) => ['stir', 'the', 'sauce', 'gently', 'until', 'smooth', 'and', 'glossy'][i % 8] + (i % 17 === 16 ? ',' : '')).join(' ') + '.';
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0); const port = srv.address().port;
  const browser = await chromium.launch(); const errors = []; let fails = 0;
  const check = (ok, msg) => { if (ok) console.log('ok  - ' + msg); else { fails++; console.log('FAIL - ' + msg); } };
  for (const [w, h] of [[390, 844], [320, 568], [430, 932]]) {
    const c = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
    const page = await c.newPage();
    page.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
    await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
    await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForFunction(() => window.__app.nav.current && window.__app.nav.current.name === 'hub', null, { timeout: 20000 });
    await page.evaluate(async ([short, mid, long]) => {
      const { ctx, nav } = window.__app; const m = await import('/js/engine/models.js');
      await ctx.repo.saveRecipe(m.Recipe({ id: 'r1', title: 'Quick No-Knead Rolls', servings: 12, prepMinutes: 5, cookMinutes: 20, notes: 'Best the same day.',
        ingredients: ['3/4 cup hot water', '2 tablespoons sugar', '1/2 cup canned milk', '3 1/2 cups flour', '1 teaspoon salt', '2 packages yeast', '1 egg', '2 tablespoons butter', '1 cup warm milk', 'Pinch of nutmeg'].map((t) => m.Ingredient({ text: t })),
        directions: [short, mid, long, 'Bake 20 minutes at 375°F until golden.'].map((t) => m.Direction({ text: t })) }));
      nav.go('cook', { id: 'r1' });
    }, ['Serve warm.', words(14), words(200)]);
    await page.waitForSelector('[data-testid=cook-card]'); await page.waitForTimeout(500);
    const R = (sel) => page.evaluate((s) => { const e = document.querySelector(s); if (!e) return null; const b = e.getBoundingClientRect(); return { top: b.top, bottom: b.bottom, h: b.height, left: b.left, right: b.right }; }, sel);
    const info = () => page.evaluate(() => { const sc = document.querySelector('[data-testid=step-scroll]'); return { size: +sc.dataset.size, over: sc.dataset.overflow === 'true', sh: sc.scrollHeight, ch: sc.clientHeight, ts: parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--ts')) }; });
    const tag = `${w}x${h}`;
    // geometry: equal halves, controls inside the top half, the recipe list inside the bottom half
    const top = await R('.cook-top'), bot = await R('.cook-bottom'), ctl = await R('.cook-controls'), stp = await R('[data-testid=step-scroll]'), ing = await R('[data-testid=cook-ingredients]');
    check(Math.abs(top.h - bot.h) <= 1.01, `${tag}: the two halves are equal (${top.h.toFixed(1)} and ${bot.h.toFixed(1)} px)`);
    check(stp.bottom <= ctl.top + 1 && ctl.bottom <= top.bottom + 1, `${tag}: the step text ends above the controls, and the controls stay inside the top half`);
    check(ing.top >= bot.top - 1, `${tag}: the ingredients are in the bottom half`);
    const nextBtn = await R('[data-testid=cook-next]'), prevBtn = await R('[data-testid=cook-prev]');
    check(nextBtn.bottom <= top.bottom + 1 && prevBtn.bottom <= top.bottom + 1, `${tag}: Previous / Next are pinned inside the top half`);
    // a one-line step is at the largest size
    let i = await info(); const lim = { min: Math.round(22 * i.ts), max: Math.round(44 * i.ts) };
    const biggerFits = async () => page.evaluate(() => { const sc = document.querySelector('[data-testid=step-scroll]'); const cur = +sc.dataset.size; sc.style.fontSize = `${cur + 1}px`; const o = sc.scrollHeight <= sc.clientHeight + 1; sc.style.fontSize = `${cur}px`; return o; });
    check(!i.over && (i.size === lim.max || !(await biggerFits())), `${tag}: "Serve warm." is the largest size that fits (${i.size} px; the limit is ${lim.max})`);
    if (h >= 800) check(i.size === lim.max, `${tag}: on a tall phone a one-line step reaches the largest size (${i.size} px)`);
    // about 60 words: between the limits and no scrolling
    await page.click('[data-testid=cook-next]'); await page.waitForFunction(() => document.querySelector('[data-testid=step-number]').textContent === '2'); await page.waitForTimeout(300);
    i = await info(); check(i.size >= lim.min && i.size <= lim.max && !i.over, `${tag}: a 14-word step is ${i.size} px and needs no scrolling`);
    // largest that fits: the next size up overflows
    const nextUp = await page.evaluate(() => { const sc = document.querySelector('[data-testid=step-scroll]'); const cur = +sc.dataset.size; sc.style.fontSize = `${cur + 1}px`; const o = sc.scrollHeight > sc.clientHeight + 1; sc.style.fontSize = `${cur}px`; return o; });
    check(i.size === lim.max || nextUp, `${tag}: the chosen size is the largest that fits (${i.size + 1} px would overflow)`);
    // about 200 words: smallest size, scrolls, last line reachable
    await page.click('[data-testid=cook-next]'); await page.waitForFunction(() => document.querySelector('[data-testid=step-number]').textContent === '3'); await page.waitForTimeout(300);
    i = await info(); check(i.size === lim.min && i.over, `${tag}: a 200-word step stays at the smallest size (${i.size} px) and scrolls`);
    const reach = await page.evaluate(() => { const sc = document.querySelector('[data-testid=step-scroll]'); sc.scrollTop = sc.scrollHeight; const r = sc.querySelector('[data-testid=step-text]').getBoundingClientRect(), b = sc.getBoundingClientRect(); return r.bottom <= b.bottom + 4; });
    check(reach, `${tag}: the last line of a long step can be scrolled into view`);
    check(await page.evaluate(() => getComputedStyle(document.querySelector('.cook-scrollbar')).display !== 'none'), `${tag}: a scroll bar shows while the step scrolls`);
    // Text size scales both limits
    for (const ts of [1, 1.4]) {
      await page.evaluate((v) => document.documentElement.style.setProperty('--ts', String(v)), ts);
      await page.click('[data-testid=cook-prev]'); await page.waitForTimeout(250); await page.click('[data-testid=cook-prev]'); await page.waitForTimeout(350);
      i = await info(); const l = { min: Math.round(22 * ts), max: Math.round(44 * ts) };
      check(i.size <= l.max && i.size >= l.min && (i.size === l.max || !(await biggerFits())), `${tag}: Text size x${ts}: the short step is ${i.size} px (largest that fits, limit ${l.max})`);
      await page.click('[data-testid=cook-next]'); await page.click('[data-testid=cook-next]'); await page.waitForTimeout(350);
      i = await info(); check(i.size === l.min && i.over, `${tag}: Text size x${ts}: the long step is at ${i.size} px (smallest ${l.min}) and scrolls`);
    }
    await page.evaluate(() => document.documentElement.style.setProperty('--ts', '1.2'));
    // the whole recipe is below, scrolls on its own and tapping a step jumps to it
    const lst = await page.evaluate(() => { const b = document.querySelector('.cook-bottom'); const before = document.querySelector('.cook-top').getBoundingClientRect().top; b.scrollTop = 99999; return { scrolls: b.scrollHeight > b.clientHeight, topMoved: Math.abs(document.querySelector('.cook-top').getBoundingClientRect().top - before) > 0.5, ings: document.querySelectorAll('[data-testid^="cook-ing:"]').length, steps: document.querySelectorAll('[data-testid^="jump:"]').length, notes: !!document.querySelector('[data-testid=cook-notes]'), facts: document.querySelector('.cook-facts')?.textContent }; });
    check(lst.scrolls && !lst.topMoved, `${tag}: the recipe list scrolls on its own and the top half stays put`);
    check(lst.ings === 10 && lst.steps === 4 && lst.notes && /Prep 5 min/.test(lst.facts), `${tag}: every ingredient (${lst.ings}) and step (${lst.steps}), the notes and the times are in the list`);
    await page.evaluate(() => document.querySelector('[data-testid="jump:1"]').click()); await page.waitForTimeout(300);
    check(await page.evaluate(() => document.querySelector('[data-testid=step-number]').textContent) === '2', `${tag}: tapping a step in the list jumps to it`);
    await page.screenshot({ path: `${process.env.SHOTS || '/tmp'}/cook-split-${w}x${h}.png` });
    await c.close();
  }
  check(errors.length === 0, 'no console errors' + (errors.length ? ': ' + errors.join(' | ') : ''));
  await browser.close(); srv.close();
  if (fails) { console.error(`cook layout e2e: ${fails} check(s) failed`); process.exit(1); }
  console.log('cook layout e2e passed');
})().catch((e) => { console.error('FAILED', e.message || e); process.exit(1); });
