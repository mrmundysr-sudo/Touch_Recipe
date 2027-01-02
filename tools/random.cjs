// Random taps, typing, scrolling and going back through the whole iPhone app, as when a child has got hold of the phone. Now and then the phone closes the app in the middle of it.
// Nothing may throw an error, no page may be empty, and after each such end, and after the app has tidied up as if days had passed, everything has to be as it was: every recipe is there or under Recently deleted, where its words have changed an
// earlier version has the old ones, and no picture is missing. The same number does nearly the same each time (timing plays a part), so it is a tool for looking and not a test:
//   python3 tools/device/kitchen.py kitchen.touchrecipe
//   KITCHEN=kitchen.touchrecipe NODE_PATH=$(npm root -g) node tools/random.cjs 60 1 2 3     (a minute each, three at a time; what it did last stands below each finding)
//   CLOSE=0.06 in front of it closes the app more often: six times in a hundred steps instead of one or two; AT=review stays on one page, here the editor, and types a lot (AT=rescue: Recipe Rescue)
// The same for Android is tools/device/random_taps.py.
const { chromium } = require('playwright'); const fs = require('fs');
const SECONDS = Number(process.argv[2] || 60), CLOSE = Number(process.env.CLOSE || 0.015), AT = process.env.AT, SEEDS = (process.argv.length > 3 ? process.argv.slice(3) : ['1', '2', '3']).map(Number), PHONES = [[393, 852, 1.2], [375, 667, 1.2], [320, 568, 1.7], [430, 932, 1.2]];
const PAGES = ['hub', 'drawer', 'collection', 'import', 'review', 'planner', 'grocery', 'coupons', 'settings', 'categories', 'backup', 'themes', 'help', 'tools', 'print', 'unfinished', 'deleted', 'send'];
const TYPED = ['2 cups flour', 'Grandma’s Kuchen', '1/2', '0', '-3', '99999', '', ' ', '🍋 lemon', 'https://example.com/soup', 'Worcestershire sauce', '<b>x</b>', '1 1/2 hours', '12:30', 'a'.repeat(140)];
const numbers = (s) => () => { s = (s + 0x6D2B79F5) | 0; let t = Math.imul(s ^ (s >>> 15), 1 | s); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };

(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), browser = await chromium.launch(), kitchen = fs.readFileSync(process.env.KITCHEN).toString('base64'); let trouble = 0;
  const run = async (seed, n) => {
    const r = numbers(seed), pick = (l) => l[Math.floor(r() * l.length)], [W, H, letters] = PHONES[n % PHONES.length], c = await browser.newContext({ viewport: { width: W, height: H }, hasTouch: true, isMobile: true, reducedMotion: 'reduce', serviceWorkers: 'block' });
    await c.route((u) => u.hostname !== 'localhost', (x) => x.abort());          // nothing leaves this computer, also not from a second window
    await c.addInitScript(require('./largetext.cjs'), letters / 1.2); const page = await c.newPage(); c.on('page', (p) => p.close().catch(() => {})); const did = [], found = [], note = (what) => { if (!found.some((f) => f.what === what)) found.push({ what, after: did.slice(-9).join(' > ') }); };
    page.on('dialog', (d) => d.dismiss().catch(() => {})); page.on('filechooser', () => {}); page.on('pageerror', (e) => note(`error: ${e.stack?.split('\n').slice(0, 3).join(' | ') ?? e}`));
    page.on('console', (m) => { if (m.type() === 'error' && !/Failed to load resource|ERR_|net::|CORS/.test(m.text())) note(`console: ${m.text().slice(0, 300)}`); });
    const there = () => page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 30000 });
    await page.goto(`http://localhost:${srv.address().port}/`); await there();
    await page.evaluate(async (b64) => {
      const { ctx } = window.__app; ctx.prefs.notifAsked = true; document.querySelector('[data-testid=welcome-done]')?.click(); const { BackupManager } = await import('/js/data/backup.js');
      await new BackupManager(ctx).restore(new Blob([Uint8Array.from(atob(b64), (x) => x.charCodeAt(0))]), 'MERGE'); await (await import('/js/tour.js')).nowAndThen(ctx);
    }, kitchen);
    const first = await page.evaluate(() => window.__app.ctx.repo.recipes().map((x) => ({ id: x.id, title: x.title, words: JSON.stringify([x.title, x.ingredients.map((i) => i.text), x.directions.map((d) => d.text)]) })));

    const go = async () => {                                     // a page straight away: half of the time one on which recipes are changed
      const q = r(), to = AT ? AT : q < 0.25 ? 'detail' : q < 0.45 ? 'review' : q < 0.55 ? 'family' : q < 0.65 ? 'rescue' : pick(PAGES), id = pick(first).id; did.push(`go ${to} ${id}`);
      await page.evaluate(async ([to, id]) => { const { ctx, nav } = window.__app, d = to === 'rescue' && (await ctx.drafts.list())[0]; if (to === 'rescue' && !d && !ctx.repo.recipe(id)) return nav.go('collection');
        document.querySelector('.overlay-host')?.replaceChildren(); document.querySelectorAll('.viewer').forEach((v) => v.remove()); if (['detail', 'family'].includes(to) && !ctx.repo.recipe(id)) return nav.go('collection'); 
        if (to === 'rescue') { const { newDraft } = await import('/js/engine/rescue.js'); return nav.go(to, { tab: 'recipe', draftId: (d || await ctx.drafts.add(newDraft({ id: `half${Date.now()}`, recipe: { ...ctx.repo.recipe(id), id: `new${Date.now()}` } }))).id }); }
        nav.go(to, to === 'review' && ctx.repo.recipe(id) ? { edit: id } : { id }); }, [to, id]);
    };
    const tap = async () => {                                    // something in the uppermost layer; one time in five a button that ends something: save, done, delete, bring back
      const x = await page.evaluate(([a, b, c, d]) => {
        const top = [...document.querySelectorAll('.viewer, .overlay-host > *')].filter((e) => e.getClientRects().length && e.querySelector('button, input, textarea, [role=button]')).pop(), root = top ?? document.querySelector('.screen:last-child') ?? document.body;
        const all = [...root.querySelectorAll('button, input, textarea, select, [role=button], [role=checkbox], [role=radio], [role=switch], [role=tab], [data-art], [data-testid$=-body]')].filter((e) => { const s = getComputedStyle(e); return e.getClientRects().length && s.visibility !== 'hidden' && s.pointerEvents !== 'none' && !e.disabled && e.type !== 'file'; }); if (!all.length) return null;
        const ends = all.filter((e) => /save|done|-go$|delete|confirm|bring|restore|version/i.test(e.dataset.testid ?? '') && !/wipe/.test(e.dataset.testid)), fields = d ? all.filter((e) => e.tagName === 'TEXTAREA' || e.type === 'text' || /-body$/.test(e.dataset.testid ?? '')) : [], from = fields.length && b > 0.4 ? fields : ends.length && b < (d ? 0.04 : 0.2) ? ends : all, e = from[Math.floor((from === ends ? c : a) * from.length)];
        e.scrollIntoView({ block: 'center', inline: 'center' }); const at = e.getBoundingClientRect(); return { x: (at.left + at.right) / 2, y: (at.top + at.bottom) / 2, name: (e.dataset.testid || e.dataset.art || e.getAttribute('aria-label') || e.textContent || e.tagName).trim().slice(0, 40), field: ['INPUT', 'TEXTAREA'].includes(e.tagName) || /-body$/.test(e.dataset.testid ?? '') && !['checkbox', 'radio', 'range'].includes(e.type) };
      }, [r(), r(), r(), !!AT]);
      if (!x) return go(); if (/wipe-go|Delete everything now/.test(x.name) && r() < 0.9) return;
      const at = [Math.min(W - 1, Math.max(1, x.x)), Math.min(H - 1, Math.max(1, x.y))], twice = r() < 0.12; did.push(`${twice ? 'two taps on' : 'tap'} ${x.name}`); await page.touchscreen.tap(...at); if (twice) { await page.waitForTimeout(90); await page.touchscreen.tap(...at); }
      if (x.field) { const words = pick(TYPED); did.push(`type “${words.slice(0, 24)}”`); await page.keyboard.insertText(words); if (r() < 0.3) await page.keyboard.press('Enter'); }
    };
    const back = () => { did.push('back'); return page.evaluate(() => { const b = [...document.querySelectorAll('.screen:last-child [data-testid=back-chip], .screen:last-child .back')].pop(); if (b) b.click(); else window.__app.nav.back?.(); }); };
    const scroll = async () => { const d = Math.round((r() - 0.4) * 900); did.push(`scroll ${d}`); await page.mouse.move(W / 2, H / 2); await page.mouse.wheel(0, d); };
    const wrong = () => page.evaluate(() => {
      const s = document.querySelector('.screen:last-child'), name = window.__app.nav.current?.name; if (!s) return 'no page at all'; if (!s.innerText.trim() && !s.querySelector('img, canvas, svg, video')) return `an empty page: ${name}`;
      const m = name === 'licenses' || document.querySelector('.overlay-host .licence, .overlay-host pre') ? null : document.body.innerText.match(/.{0,40}(?:\bundefined\b|\bNaN\b|\[object |Infinity).{0,40}/); return m ? `words on ${name}: ${m[0]}` : null;
    });
    const differ = (a, b, when) => { for (const k of new Set([...Object.keys(a), ...Object.keys(b)])) { const x = JSON.stringify(a[k]) ?? '', y = JSON.stringify(b[k]) ?? ''; if (x === y) continue; let i = 0; while (x[i] === y[i]) i++; note(`${when} ${k} is different: …${x.slice(Math.max(0, i - 40), i + 70)} → …${y.slice(Math.max(0, i - 40), i + 70)}`); } };
    const sees = () => page.evaluate(() => { const { repo, prefs, editor, importSession } = window.__app.ctx, e = editor.open; return { ...repo.snapshot(), timers: prefs.timers.map((t) => t.id).sort(), 'the open recipe': e && { for: e.editId, recipe: e.recipe, source: e.sourceText }, 'what was brought in': importSession.draft?.recipe ?? null }; });
    const unkept = () => page.evaluate(async () => {             // what stands in the editor and is nowhere on the phone
      const { ctx, nav } = window.__app, edit = nav.current?.params?.edit ?? null, kept = JSON.stringify([ctx.editor.open, edit && ctx.repo.recipe(edit), ctx.importSession.draft?.recipe, await ctx.drafts.list({ all: true })]), words = [...document.querySelectorAll('.screen:last-child [data-testid=review] textarea, .screen:last-child [data-testid=rescue] textarea')].map((e) => e.value.trim()).filter(Boolean);
      return { of: words.length, lost: words.filter((w) => !kept.includes(JSON.stringify(w).slice(1, -1))) };
    });
    const written = async () => { await page.waitForTimeout(80); await page.evaluate(() => window.__app.ctx.editor.queue); };
    const closed = async () => {                                 // the phone closes the app, without a word and whatever it is doing
      closings++; did.push('the phone closes the app');
      await page.evaluate(() => { Object.defineProperty(document, 'hidden', { configurable: true, get: () => true }); document.dispatchEvent(new Event('visibilitychange')); });   // it is put away first, as on a real phone, and has a moment to write
      await written();
      const a = await sees(), words = await unkept(); for (const w of words.lost) note(`what stands in the editor is not kept: ${w.slice(0, 80)}`); compared += words.of; await page.waitForTimeout(60); await page.reload(); await there(); await page.waitForTimeout(300); const b = await sees();
      if (!a['the open recipe'] && b['the open recipe']) { const twice = await page.evaluate(async () => { const { ctx } = window.__app, e = ctx.editor.open; return (await ctx.drafts.list()).some((d) => d.recipe.id === e.recipe.id); }); if (twice) b['the open recipe'] = null; }   // closed between two writes: it is there twice then, and never lost
      differ(a, b, 'after the phone closed the app');
    };
    let steps = 0, closings = 0, compared = 0; const end = Date.now() + SECONDS * 1000;
    while (Date.now() < end) {
      steps++; const k = r(), began = Date.now();
      try { await (k < 0.08 ? go() : k < 0.15 ? back() : k < 0.22 ? scroll() : k < 0.22 + CLOSE ? closed() : tap()); await page.waitForTimeout(40 + Math.floor(r() * 160)); const w = await wrong(); if (w) note(w); } catch (e) { note(`stuck: ${String(e).slice(0, 180)}`); if (page.isClosed()) return; }
      if (Date.now() - began > 4000) note(`one step took ${Date.now() - began} ms`);
    }

    // what the app holds now, and once more after it has tidied up three times and was started again
    const holds = () => page.evaluate(async (first) => {
      const { ctx } = window.__app, { repo, prefs } = ctx, stored = await repo.flush(), { photoFiles } = await import('/js/engine/models.js'), have = new Set(await ctx.photos.all()), all = repo.snapshot(), gone = await repo.deletedRecipes(), words = (x) => JSON.stringify([x.title, x.ingredients.map((i) => i.text), x.directions.map((d) => d.text)]), lost = []; let changed = 0;
      if (!stored) lost.push('not everything is stored'); for (const x of [...Object.values(all.recipes), ...gone.map((d) => d.recipe)]) for (const f of photoFiles(x)) if (!have.has(f)) lost.push(`a picture of “${x.title}” is missing: ${f}`);
      for (const f of first) { const now = repo.recipe(f.id), kept = gone.filter((d) => d.recipeId === f.id); if (now && words(now) === f.words) continue; changed++; if (!now && !kept.length) lost.push(`“${f.title}” is gone`); else if (![...(await repo.versions(f.id)), ...kept].some((v) => words(v.recipe) === f.words)) lost.push(`the words of “${f.title}” have changed, and no earlier version has the old ones`); }
      return { lost, changed, all: { ...all, deleted: gone.map((d) => d.recipeId).sort(), unfinished: (await ctx.drafts.list({ all: true })).map((d) => `${d.id} ${JSON.stringify(d.recipe)}`).sort(), timers: prefs.timers.map((t) => t.id).sort() } };
    }, first);
    await page.waitForTimeout(500); await written();             // the last words were typed a moment ago, and are written down half a second later
    const forGood = did.some((d) => /wipe-go|for good|forget/i.test(d)), now = await holds(); if (!forGood) now.lost.forEach(note);
    await page.evaluate(async () => { const { Housekeeping } = await import('/js/data/housekeeping.js'); let t = Date.now(); const h = new Housekeeping(window.__app.ctx, () => t); for (let i = 0; i < 3; i++) { t += 3 * 86400000; await h.upkeep('random'); } });
    await page.waitForTimeout(700); await page.reload(); await there(); await page.waitForTimeout(600); const then = await holds(); if (!forGood) then.lost.forEach((x) => note(`after the restart: ${x}`));
    differ(now.all, then.all, 'after the restart');
    trouble += found.length; console.log([`${seed}: ${W}x${H}, letters ${letters}, ${steps} steps, closed ${closings} times (${compared} entries of an open editor compared); ${Object.keys(now.all.recipes).length} recipes, ${now.changed} of them changed or deleted, ${now.all.unfinished.length} unfinished${forGood ? ', something was removed for good' : ''}; ${found.length} found`, ...found.map((f) => `  ${f.what}\n      after: ${f.after}`)].join('\n')); await c.close();
  };
  for (let i = 0; i < SEEDS.length; i += 3) await Promise.all(SEEDS.slice(i, i + 3).map((s, n) => run(s, i + n))); await browser.close(); srv.close(); process.exit(trouble ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
