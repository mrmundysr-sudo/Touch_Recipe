// Browser end-to-end check of the live-page word selection (tools/swift/livepage.js + www/js/engine/livesel.js) on a recipe-like page.
// Run: node tools/e2e-livepage.cjs     (needs the `playwright` package and a Chromium; neither is a project dependency)
const path = require('path');
const { chromium } = require('playwright');
const { bundle } = require('./livebundle.cjs');
let failed = 0;
const ok = (c, m) => { if (c) console.log('  ok  ', m); else { failed++; console.log('  FAIL', m); } };

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 430, height: 800 }, hasTouch: true, isMobile: true, deviceScaleFactor: 2 });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', (e) => errors.push(String(e))); page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()); });
  await page.goto('file://' + path.resolve(__dirname, '../tests/fixtures/live-recipe.html'));
  await page.addScriptTag({ content: bundle() });
  const L = (fn) => page.evaluate(`(${fn})()`);
  const cats = () => page.evaluate(() => { const o = {}; for (const [id, c] of window.__trLive.state.cats) { const w = window.__trLive.words.find((x) => x.id === id); o[w.text + '@' + w.order] = c; } return o; });
  const catCount = (name) => page.evaluate((n) => [...window.__trLive.state.cats.values()].filter((c) => c === n).length, name);
  // client rectangle of the first word of a block (by its text) at the current scroll
  const rectOf = (text, nth = 0) => page.evaluate(([t, n]) => { const ws = window.__trLive.words.filter((w) => w.text === t); const w = ws[n]; return { x: w.x - scrollX, y: w.y - scrollY, w: w.w, h: w.h }; }, [text, nth]);
  const mouseDrag = async (a, b, steps = 12) => { await page.mouse.move(a.x, a.y); await page.mouse.down(); await page.mouse.move(b.x, b.y, { steps }); await page.mouse.up(); };
  const label = () => page.evaluate(() => { const p = document.querySelector('[aria-label="What is the boxed text?"]'); return p.style.display === 'none' ? null : p.children[1].textContent; });
  const blockBox = async (firstWord, lastWord, lastNth = 0) => { const a = await rectOf(firstWord), b = await rectOf(lastWord, lastNth); return { from: { x: a.x - 6, y: a.y - 4 }, to: { x: b.x + b.w + 6, y: b.y + b.h + 4 } }; };

  console.log('live page words');
  const total = await L(() => window.__trLive.words.length);
  ok(total > 90, `found the page's words (${total})`);
  ok(!(await L(() => window.__trLive.words.some((w) => w.text === 'STICKY'))), 'words in a fixed banner are left out');
  ok(await L(() => !window.__trLive.words.some((w) => /^(UNSEEN|FOLDED|CUTAWAY|OFFSIDE|tab|tip)$/.test(w.text))), 'words nobody can see (for screen readers, folded away) are left out');
  ok(await L(() => ['diced', 'minced', 'beans'].every((t) => window.__trLive.words.some((w) => w.text === t))), '…and their visible neighbours stay');
  ok(await L(() => document.documentElement.style.touchAction === 'pan-y'), 'touch-action is pan-y (vertical drags scroll the page)');

  console.log('box tool: ingredients');
  await L(() => window.__trLive.setBox(true));
  ok(await L(() => window.__trLive.boxMode), 'box tool turns on');
  ok(await L(() => document.documentElement.style.touchAction === 'none'), 'page does not scroll while the box tool is on');
  let a = await rectOf('2', 0);   // "2 tablespoons olive oil" starts the list
  const lastIng = await rectOf('kidney', 0), beans = await rectOf('beans', 0);
  await page.mouse.move(a.x - 6, a.y - 4); await page.mouse.down(); await page.mouse.move(beans.x + beans.w + 8, beans.y + beans.h + 4, { steps: 10 });
  ok((await L(() => document.querySelectorAll('[data-tr-live] > div').length)) > 3, 'words highlight while the box is still being sized');
  await page.mouse.up();
  ok(!(await L(() => window.__trLive.boxMode)), 'releasing ends the box tool');
  ok((await label()) === 'Ingredients', `the guess is shown first: ${await label()}`);
  ok((await catCount('ingredients')) >= 20, `box words take the guessed category (${await catCount('ingredients')})`);
  ok((await L(() => window.__trLive.actions.length)) === 1, 'the box is one history step');

  console.log('picker loops in both directions');
  const pick = await page.evaluate(() => { const r = document.querySelector('[aria-label="What is the boxed text?"]').children[1].getBoundingClientRect(); return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; });
  await mouseDrag(pick, { x: pick.x - 60, y: pick.y }, 6);                    // swipe left: next
  ok((await label()) === 'Steps', `swipe left goes forward: ${await label()}`);
  ok((await catCount('steps')) >= 20 && (await catCount('ingredients')) === 0, 'the box words change colour with the label');
  await mouseDrag(pick, { x: pick.x - 60, y: pick.y }, 6); ok((await label()) === 'Title', `…and loops past the end: ${await label()}`);
  await mouseDrag(pick, { x: pick.x + 60, y: pick.y }, 6); ok((await label()) === 'Steps', `swipe right goes back: ${await label()}`);
  await mouseDrag(pick, { x: pick.x + 60, y: pick.y }, 6);
  ok((await label()) === 'Ingredients', `back again: ${await label()}`);
  ok((await L(() => window.__trLive.actions.length)) === 1 + 4, 'every category change is its own history step');
  await page.mouse.click(pick.x, pick.y);
  ok((await label()) === null, 'tapping the label accepts it and the picker goes away');
  ok((await L(() => window.__trLive.state.active)) === 'ingredients', 'the chosen category is the active one');

  console.log('horizontal swipes use the active category');
  const intro = await rectOf('This', 0), fam = await rectOf('family', 0);
  const n0 = await L(() => window.__trLive.state.cats.size);
  await mouseDrag({ x: intro.x + 2, y: intro.y + intro.h / 2 }, { x: fam.x + fam.w, y: intro.y + intro.h / 2 }, 14);
  const added = (await L(() => window.__trLive.state.cats.size)) - n0;
  ok(added >= 5, `swipe right adds the words it touches (${added})`);
  ok((await cats())['This@' + (await L(() => window.__trLive.words.find((w) => w.text === 'This').order))] === 'ingredients', 'they take the active category');
  await mouseDrag({ x: fam.x + fam.w, y: intro.y + intro.h / 2 }, { x: intro.x + 2, y: intro.y + intro.h / 2 }, 14);
  ok((await L(() => window.__trLive.state.cats.size)) === n0, 'swipe left takes them away again');

  console.log('a new box starts a new category, newest wins on overlap');
  const hadIng = await catCount('ingredients');
  await L(() => window.__trLive.setBox(true));
  const g = await rectOf('1', 0), garlic = await rectOf('garlic,', 0);   // lines 2 and 3 of the list
  await mouseDrag({ x: g.x - 6, y: g.y - 4 }, { x: garlic.x + garlic.w + 6, y: garlic.y + garlic.h + 4 }, 10);
  const guess2 = await label();
  ok(guess2 !== null, `a new box brings up its own picker (${guess2})`);
  await page.evaluate(() => window.__trLive.pickCategory(1)); await page.evaluate(() => window.__trLive.pickCategory(1));
  const second = await L(() => window.__trLive.state.active);
  ok((await catCount(second)) >= 5 && (await catCount('ingredients')) < hadIng, `words in both boxes belong to the newer box (${second}); older words outside it stay ingredients (${await catCount('ingredients')})`);
  await page.evaluate(() => window.__trLive.accept());

  console.log('undo / redo through the whole history');
  const total2 = await L(() => window.__trLive.actions.length);
  const snaps = [];
  for (let i = 0; i < total2; i++) { snaps.push(await L(() => window.__trLive.state.cats.size)); await L(() => window.__trLive.undo()); }
  ok((await L(() => window.__trLive.state.cats.size)) === 0 && (await L(() => window.__trLive.actions.length)) === 0, `undo goes back to the very beginning (${total2} steps)`);
  ok((await L(() => window.__trLive.redoCount)) === total2, 'every step waits in redo');
  for (let i = 0; i < total2; i++) await L(() => window.__trLive.redo());
  ok((await L(() => window.__trLive.actions.length)) === total2 && (await L(() => window.__trLive.state.cats.size)) === snaps[0], 'redo returns to the latest step with the same words');
  await L(() => window.__trLive.undo()); await L(() => window.__trLive.setBox(true)); await page.mouse.move(5, 5);
  ok(true, 'undo then new work is allowed');
  await L(() => window.__trLive.setBox(false));

  console.log('scrolling');
  const y0 = await L(() => scrollY);
  const cdp = await ctx.newCDPSession(page);
  const touch = async (pts) => { await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [pts[0]] }); for (const p of pts.slice(1)) await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [p] }); await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); };
  const seq = (x0, y0_, x1, y1, n = 12) => Array.from({ length: n + 1 }, (_, i) => ({ x: x0 + (x1 - x0) * i / n, y: y0_ + (y1 - y0_) * i / n }));
  await touch(seq(215, 600, 215, 200));
  await page.waitForTimeout(400);
  ok((await L(() => scrollY)) > y0 + 100, `a vertical finger drag scrolls the page (${y0} → ${await L(() => scrollY)})`);
  // highlights stay on their words after scrolling
  const align = await page.evaluate(() => { const L = window.__trLive; const id = [...L.state.cats.keys()][0]; const w = L.words.find((x) => x.id === id); const layer = document.querySelector('[data-tr-live]'); const d = layer.firstElementChild.getBoundingClientRect(); return { dy: Math.abs(d.top - (w.y - scrollY)), ok: !!layer.firstElementChild }; });
  ok(align.ok && align.dy < 40, 'the colour overlay scrolls with the page');
  const rest = async () => { for (let y = -1, now; ; y = now) { now = await L(() => scrollY); if (now === y) return y; await page.waitForTimeout(150); } };   // a flick rolls on for a while, longer on a busy computer
  await rest(); await page.evaluate(() => window.scrollTo(0, 0));
  // a finger swipe sideways marks words (touch-action pan-y lets it through)
  const t = await rectOf('Prep', 0), tm = await rectOf('minutes', 0);
  const before = await L(() => window.__trLive.state.cats.size), yBefore = await rest();
  await touch(seq(t.x + 2, t.y + t.h / 2, tm.x + tm.w, t.y + t.h / 2, 14));
  await page.waitForTimeout(100);
  ok((await L(() => window.__trLive.state.cats.size)) > before, 'a sideways finger swipe selects words');
  ok((await rest()) === yBefore, 'and did not scroll the page');

  console.log('result');
  const res = await L(() => window.__trLive.result());
  ok(res.lines.length > 0 && res.title === 'Test Chili' && /live-recipe/.test(res.url), `result lines (${res.lines.length}) with the page title and address`);

  // the question both apps put to the open page (app/src/main/assets/hasrecipe.js): a complete recipe in its data, or not
  const ask = require('fs').readFileSync(path.resolve(__dirname, '../app/src/main/assets/hasrecipe.js'), 'utf8'), says = async (html) => { await page.setContent(html); return page.evaluate(ask); };
  const ld = (s) => `<html><head><script type="application/ld+json">${s}</script></head><body>Hi</body></html>`, both = '"name":"Soup","recipeIngredient":["1 onion"],"recipeInstructions":[{"@type":"HowToStep","text":"Chop."}]';
  const yes = [ld(`{"@context":"https://schema.org","@type":"Recipe",${both}}`), ld(`{"@graph":[{"@type":"WebPage"},{"@type" : ["Thing", "Recipe"],${both}}]}`), ld('[\n{"@type":\n"https://schema.org/Recipe","ingredients": [ "1 onion" ],"recipeInstructions":"Chop."}]'),
    '<div itemscope itemtype="http://schema.org/Recipe"><h1 itemprop="name">Soup</h1><p itemprop="recipeIngredient">1 onion</p><p itemprop="recipeInstructions">Chop.</p></div>'];
  const no = ['All about recipes', ld('{"@type":"Article","about":"Recipe"}'), ld(`{"@type":"RecipeCollectionPage",${both}}`), ld('not even json'), ld('{"@type":"Recipe","name":"Soup"}'), ld('{"@type":"Recipe","recipeIngredient":["1 onion"],"recipeInstructions":[]}'),
    ld('{"@type":"Recipe","recipeIngredient":[ ],"recipeInstructions":"Chop."}'), '<div itemscope itemtype="http://schema.org/Recipe"><h1 itemprop="name">Soup</h1></div>'];
  for (const [i, h] of yes.entries()) ok((await says(h)) === 'yes', `page ${i} carries a complete recipe`); for (const [i, h] of no.entries()) ok((await says(h)) === '', `page ${i} does not`);
  const door = '<html><head><title>Einen Moment</title></head><body><h1>kitchen.example</h1><p>Performing security verification</p><script>(function(){window._cf_chl_opt = {cvId: "3"};}());</script></body></html>';
  ok((await says(door)) === 'wait', 'a website that is still making sure that a person is reading'); ok((await says(door.replace('<p>', `<p>${'A long page about soup. '.repeat(90)}`))) === '', 'but not a whole page that only carries such a script');
  ok((await says('<html><head><script src="data:text/javascript,0//cdn-cgi/challenge-platform/scripts/jsd/main.js"></script></head><body>All about soup</body></html>')) === '', 'nor a page that is merely watched');
  ok(errors.length === 0, 'no page errors' + (errors.length ? ': ' + errors.join(' | ') : ''));
  await browser.close();
  console.log(failed ? `\n${failed} FAILED` : '\nall passed'); process.exit(failed ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
