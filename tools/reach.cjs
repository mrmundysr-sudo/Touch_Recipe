// Every page and every sheet of the iPhone app on a small iPhone: can each control be brought under a finger, is it large enough, are its words cut off, and is any word anywhere torn apart?
// It lists what a person should look at, so it is a tool for looking and not a test:
//   python3 tools/device/kitchen.py kitchen.touchrecipe
//   KITCHEN=kitchen.touchrecipe W=320 H=568 NODE_PATH=$(npm root -g) node tools/reach.cjs 1.2 planner grocery     (letters 1.2 are the usual ones, 1.7 the largest; without pages: all)
const { chromium } = require('playwright'); const fs = require('fs');
const SIZE = Number(process.argv[2] || 1), ONLY = process.argv.slice(3), W = Number(process.env.W || 375), H = Number(process.env.H || 667);
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0), browser = await chromium.launch(), kitchen = fs.readFileSync(process.env.KITCHEN).toString('base64'); let looked = 0; const found = [];
  const phone = async () => {
    const c = await browser.newContext({ viewport: { width: W, height: H }, hasTouch: true, isMobile: true, reducedMotion: 'reduce' }); await c.addInitScript(require('./largetext.cjs'), SIZE / 1.2); const page = await c.newPage(); page.on('dialog', (d) => d.dismiss().catch(() => {})); page.on('filechooser', () => {});
    await page.goto(`http://localhost:${srv.address().port}/`); await page.waitForFunction(() => window.__app?.nav.current?.name === 'hub', null, { timeout: 20000 });
    await page.evaluate(async (b64) => {
      const { ctx } = window.__app; ctx.prefs.welcomeSeen = true; ctx.prefs.notifAsked = true; document.querySelector('[data-testid=welcome-done]')?.click();
      const { backupManager } = await import('/js/screens/backup.js').then((m) => m.backupManager ? m : import('/js/data/safekeeping.js')).catch(() => ({})); const { BackupManager } = await import('/js/data/backup.js');
      const bm = backupManager ? backupManager(ctx) : new BackupManager(ctx); const bytes = Uint8Array.from(atob(b64), (x) => x.charCodeAt(0)); await bm.restore(new Blob([bytes]), 'MERGE');
      const N = await import('/js/engine/shop/names.js'); ctx.repo.shopList().add(N.quick('flour, milk, eggs, butter, apples'));
      const R = await import('/js/engine/rescue.js'), { Recipe } = await import('/js/engine/models.js'); await ctx.drafts.save(R.newDraft({ id: 'draft1', recipe: Recipe({ title: 'Plum Cake', servings: 8, ingredients: ['2 cups flour', '6 plums'], directions: ['Mix it.', 'Bake for 40 minutes.'] }), source: { ...R.emptySource(), kind: 'TEXT', text: 'Plum Cake\n2 cups flour\n6 plums\nMix it.' } }));
      // what shows only now and then: running timers, something deleted, and long words where there is little room
      const T = await import('/js/engine/timer.js'), { FamilyStory, Ingredient, Direction } = await import('/js/engine/models.js'), now = Date.now(); let timers = T.addTimer([], 'Worcestershire marinade', 12, now - 5000); timers = T.addTimer(timers, '', 3, now - 9000); ctx.prefs.saveTimers(timers);
      const crumble = Recipe({ id: 'crumble', title: 'Grandmother’s Strawberry-Rhubarb Crumble', servings: 6, prepMinutes: 25, cookMinutes: 75, ingredients: ['1 tbsp Worcestershire sauce', '4 cups strawberries'].map((text) => Ingredient({ text })), directions: [Direction({ text: 'Bake for 75 minutes.' })], favorite: true }); await ctx.repo.saveRecipe(crumble); await ctx.repo.saveRecipe(Recipe({ ...crumble, id: 'gone' })); await ctx.repo.deleteRecipe('gone');
      const photo = ctx.repo.recipes().find((r) => r.family?.photos?.length)?.family.photos[0]; await ctx.repo.editRecipe('crumble', (r) => ({ ...r, family: FamilyStory({ from: 'Great-grandmother Bartholomea', since: '1938', occasion: 'Thanksgiving', place: 'Massachusetts', story: 'Every Thanksgiving.', photos: photo ? [photo] : [] }) })); ctx.repo.shopList().add(N.quick('Worcestershire sauce, unsweetened applesauce'));
    }, kitchen); return page;
  };
  // what can be pressed now, in the uppermost layer
  const look = (page) => page.evaluate(async () => {
    const top = document.querySelector('.overlay-host')?.lastElementChild, root = top && top.querySelector('button, [role=button], input, textarea') ? top : document.querySelector('.screen:last-child') ?? document.body, out = [], nap = (ms) => new Promise((d) => setTimeout(d, ms));
    const all = [...root.querySelectorAll('button, a[href], input, textarea, select, [role=button], [role=checkbox], [role=radio], [role=switch], [role=tab], [role=slider], [data-art]')].filter((e) => { const s = getComputedStyle(e); return e.getClientRects().length && s.visibility !== 'hidden' && s.pointerEvents !== 'none' && !e.disabled && e.type !== 'file' && !e.closest('[aria-hidden=true]'); });
    for (const e of all) {
      e.scrollIntoView({ block: 'center', inline: 'center' }); await nap(12); const b = e.getBoundingClientRect(), x = (b.left + b.right) / 2, y = (b.top + b.bottom) / 2, t = document.elementFromPoint(Math.min(innerWidth - 1, Math.max(0, x)), Math.min(innerHeight - 1, Math.max(0, y)));
      const name = (e.getAttribute('aria-label') || e.textContent || e.placeholder || e.dataset.testid || e.dataset.art || e.tagName).trim().replace(/\s+/g, ' ').slice(0, 42), id = e.dataset.testid || e.dataset.art || '';
      const hit = !!t && (t === e || e.contains(t) || t.contains(e) && t.closest('button, label, [role=button]') || e.closest('label')?.contains(t)); const why = [];
      if (!hit) why.push(`under ${t ? (t.dataset?.testid || t.className || t.tagName).toString().slice(0, 30) : 'nothing'}`); if (b.left < -1 || b.right > innerWidth + 1) why.push(`over the side ${Math.round(b.left)}..${Math.round(b.right)}`);
      const lab = e.closest('label')?.getBoundingClientRect(), mine = (px, py) => { const q = document.elementFromPoint(px, py); return !!q && (q === e || e.contains(q) || !!e.closest('label')?.contains(q)); }, span = (dx, dy) => { let n = 0; for (const s of [1, -1]) for (let i = 1; i < 30 && mine(x + dx * i * s, y + dy * i * s); i++) n++; return n + 1; }, w = Math.max(b.width, lab?.width ?? 0, span(1, 0)), hh = Math.max(b.height, lab?.height ?? 0, span(0, 1)); if (hit && (w < 40 || hh < 40)) why.push(`small ${Math.round(w)}x${Math.round(hh)}`);
      if (e.scrollWidth > e.clientWidth + 2 && getComputedStyle(e).overflowX === 'hidden' && !['INPUT', 'TEXTAREA'].includes(e.tagName)) why.push(`words cut off ${e.scrollWidth}>${e.clientWidth}`);
      if (b.bottom < 0 || b.top > innerHeight) why.push(`off the screen ${Math.round(b.top)}..${Math.round(b.bottom)}`); out.push({ id, name, why });
    }
    const words = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), torn = new Set();
    while (words.nextNode()) { const t = words.currentNode, e = t.parentElement; if (!t.data.trim() || !e.getClientRects().length || e.closest('svg, script, style, textarea, select')) continue;
      for (const m of t.data.matchAll(/[\p{L}\p{N}’']{2,}/gu)) { const r = document.createRange(), goesOn = (from) => { r.setStart(t, from); r.setEnd(t, m.index + m[0].length); const at = [...r.getClientRects()].filter((b) => b.width > 0); return at.length > 1 && at[at.length - 1].top - at[0].top > at[0].height / 2; }; if (goesOn(m.index) && goesOn(m.index + 1) /* not a large first letter */) torn.add(`${m[0]}|${e.closest('[data-testid]')?.dataset.testid || ''}|${e.className || e.tagName}|${t.data.trim().slice(0, 42)}`); } }
    for (const x of torn) { const [word, id, , text] = x.split('|'); out.push({ id, name: text, why: [`“${word}” is torn apart`], words: true }); } return out;
  });
  const PAGES = [['hub'], ['drawer'], ['collection'], ['detail', { id: 'roast' }], ['detail', { id: 'pancakes' }], ['detail', { id: 'crumble' }], ['cook', { id: 'roast' }], ['cook', { id: 'crumble' }], ['import'], ['review'], ['review', { edit: 'roast' }], ['planner'], ['grocery'], ['coupons'], ['settings'], ['categories'], ['backup'], ['themes'], ['help'], ['tools'], ['print'], ['rescue', { draftId: 'draft1' }], ['unfinished'], ['original', { id: 'roast' }], ['family', { id: 'roast' }], ['family', { id: 'crumble' }], ['versions', { id: 'roast' }], ['deleted'], ['send'], ['receive'], ['licenses'], ['privacy']].filter(([n]) => !ONLY.length || ONLY.includes(n));
  const NEVER = /wipe-go|Delete everything now/;
  const report = (where, list) => { looked += list.filter((x) => !x.words).length; for (const x of list) if (x.why.length) found.push(`${where}: ${x.id ? '#' + x.id + ' ' : ''}“${x.name}” ${x.why.join(', ')}`); };
  const work = async () => {
    const page = await phone();
    for (let next; (next = PAGES.shift());) {
      const [name, params] = next, where = name + (params ? ' ' + Object.values(params).join(' ') : ''), open = async () => { await page.evaluate(([n, p]) => { document.querySelector('.overlay-host')?.replaceChildren(); document.querySelectorAll('.viewer').forEach((v) => v.remove()); window.__app.nav.go(n, p ?? {}); }, [name, params]); await page.waitForTimeout(420); };
      try {
        await open(); const first = await look(page); report(where, first); const seen = new Set();
        for (const x of first) {
          if (x.words) continue; const key = (x.id || x.name).replace(/[:\d].*$/, ''); if (seen.has(key) || NEVER.test(x.id + x.name) || /back-chip/.test(x.id)) continue; seen.add(key);
          const hit = await page.evaluate(([id, nm]) => { const e = [...document.querySelectorAll('.screen:last-child *')].find((q) => (q.dataset?.testid === id || q.dataset?.art === id) && id) ?? [...document.querySelectorAll('.screen:last-child button, .screen:last-child [role=button]')].find((q) => (q.getAttribute('aria-label') || q.textContent).trim().replace(/\s+/g, ' ').slice(0, 42) === nm); if (!e || ['INPUT', 'TEXTAREA', 'A', 'SELECT'].includes(e.tagName)) return false; e.scrollIntoView({ block: 'center' }); e.click(); return true; }, [x.id, x.name]);
          if (!hit) continue; await page.waitForTimeout(330); const up = await page.evaluate(() => !!document.querySelector('.overlay-host .sheet, .overlay-host .dialog, .overlay-host .menu'));
          if (up) report(`${where} → ${x.id || x.name}`, await look(page)); const still = await page.evaluate(() => document.querySelector('.viewer') ? '' : window.__app.nav.current.name); if (up || still !== name) await open();
        }
      } catch (e) { found.push(`${where}: could not be looked at: ${String(e).slice(0, 160)}`); }
    }
  };
  const t0 = Date.now(); await Promise.all([work(), work(), work(), work()]); console.log(`${looked} controls looked at on ${W}x${H}, text ${SIZE}, ${Math.round((Date.now() - t0) / 1000)} s, ${found.length} to look at`); console.log(found.join('\n')); await browser.close(); srv.close();
})().catch((e) => { console.error(e); process.exit(1); });
