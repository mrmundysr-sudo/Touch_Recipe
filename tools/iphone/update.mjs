// An iPhone that has used 1.5.1 gets this version: is everything still there? This runs inside the app. It fills 1.5.1 with 1.5.1's own code, writes down
// all that is stored, and compares it after this version has opened the same store. Used in a browser by tools/e2e-update.cjs and in Apple's simulator by
// tools/iphone/update.sh, which puts it into a copy of the app. Neither this file nor its flag is ever in the sources of the app or in a build.
const nap = (ms) => new Promise((d) => setTimeout(d, ms)), ask = (r) => new Promise((yes, no) => { r.onsuccess = () => yes(r.result); r.onerror = () => no(r.error); });
/** A checksum that needs nothing from the system (53 bits are plenty for a few dozen pictures). */
const sum = (b) => { let x = 0xdeadbeef, y = 0x41c6ce57; for (const c of b) { x = Math.imul(x ^ c, 2654435761); y = Math.imul(y ^ c, 1597334677); } x = Math.imul(x ^ (x >>> 16), 2246822507) ^ Math.imul(y ^ (y >>> 13), 3266489909); y = Math.imul(y ^ (y >>> 16), 2246822507) ^ Math.imul(x ^ (x >>> 13), 3266489909); return (4294967296 * (2097151 & y) + (x >>> 0)).toString(36); };

/** All that is stored, as it lies there: the state, each file by its checksum, and the settings. */
export async function everything() {
  const db = await ask(indexedDB.open('touch-recipe')), out = { version: db.version, settings: { ...localStorage } };
  for (const s of db.objectStoreNames) {
    const keys = await ask(db.transaction(s).objectStore(s).getAllKeys()), all = await ask(db.transaction(s).objectStore(s).getAll()); out[s] = {};
    for (let i = 0; i < keys.length; i++) out[s][keys[i]] = all[i] instanceof Blob ? `${sum(new Uint8Array(await all[i].arrayBuffer()))} ${all[i].size} ${all[i].type}` : all[i];
  }
  db.close(); return JSON.parse(JSON.stringify(out));
}

/** What was there and is not there any more, or has another value. What is new may stand beside it. */
export function missing(was, now) {
  const lost = [], same = (a, b, where) => {
    if (a === null || a === undefined) { if (b !== null && b !== undefined && b !== '' && !(Array.isArray(b) && !b.length)) lost.push(`${where}: nothing → ${JSON.stringify(b)}`); } else if (typeof a !== 'object') { if (a !== b) lost.push(`${where}: ${JSON.stringify(a)} → ${JSON.stringify(b)}`); }
    else if (b === null || typeof b !== 'object') lost.push(`${where}: ${JSON.stringify(a).slice(0, 120)} → ${JSON.stringify(b)}`); else { if (Array.isArray(a) && a.length !== b.length) lost.push(`${where}: ${a.length} → ${b.length}`); for (const k of Object.keys(a)) same(a[k], b[k], `${where}.${k}`); }
  };
  same(was.kv.state, now.kv.state, 'state'); for (const s of ['photos', 'originals', 'coupons', 'drafts']) same(was[s], now[s], s);
  same(Object.fromEntries(Object.entries(was.settings).filter(([k]) => !k.startsWith('glow_'))), now.settings, 'settings');   // how often a page has lit up goes on counting
  return lost;
}
const size = (o) => Object.keys(o).length;
export const contents = (x) => { const s = x.kv.state; return `${size(s.recipes)} recipes, ${size(x.photos)} pictures, ${size(x.originals)} pages of originals, ${size(x.drafts)} unfinished or kept cards, ${size(s.meals)} meals, ${size(s.shop.list.lines)} groceries, ${size(x.coupons)} coupon`; };

/** In 1.5.1, with its own code: something of everything a person can keep. `kitchen`: the bytes of a sample kitchen, if there is one. */
export async function fill(kitchen = null) {
  const { ctx } = window.__app, { repo, photos, drafts, prefs, backend } = ctx, [M, R, N, P, { ShopStore }] = await Promise.all(['engine/models', 'engine/rescue', 'engine/shop/names', 'engine/planner', 'data/shopstore'].map((f) => import(`/js/${f}.js`)));
  document.querySelector('[data-testid=welcome-done]')?.click(); prefs.welcomeSeen = true;
  const picture = (words, color) => new Promise((done) => { const c = document.createElement('canvas'); c.width = 320; c.height = 240; const g = c.getContext('2d'); g.fillStyle = color; g.fillRect(0, 0, 320, 240); g.fillStyle = '#222'; g.font = '24px serif'; g.fillText(words, 20, 120); c.toBlob(done, 'image/jpeg', 0.9); });
  if (kitchen) { const { BackupManager } = await import('/js/data/backup.js'); await new BackupManager(ctx).restore(kitchen, 'MERGE'); }
  const own = (await repo.addCustomCategoryReturningId('Sunday at Grandma’s'))[1] ?? repo.categories().find((c) => !c.builtIn)?.id, builtIn = repo.categories().filter((c) => c.builtIn); await repo.setCategoryEnabled(builtIn[3].id, !builtIn[3].enabled);
  const lines = (l) => l.map((x) => M.Ingredient(x.startsWith('#') ? { text: x.slice(1), header: true } : { text: x })), steps = (l) => l.map((x) => M.Direction(x.startsWith('#') ? { text: x.slice(1), header: true } : { text: x, timerSeconds: /(\d+) minutes/.test(x) ? 60 * +RegExp.$1 : null }));
  for (const [i, title] of ['Plum Cake', 'Aunt Jo’s Chowder', 'Jalapeño Cornbread', 'Weeknight Ramen'].entries()) await repo.saveRecipe(M.Recipe({ id: `old${i}`, title, description: 'As it always was.', notes: i % 2 ? 'Double it for company.\nFreezes well.' : '', photo: i < 3 ? await photos.saveBlob(await picture(title, ['#caa', '#aca', '#aac'][i])) : null,
    servings: 4 + i, prepMinutes: 10 * i, cookMinutes: 35, totalMinutes: 35 + 10 * i, sourceUrl: i ? `https://example.com/${i}` : null, sourceName: i ? 'example.com' : 'Mom', cuisine: i === 3 ? 'Japanese' : null, categoryIds: [own, builtIn[i].id].filter(Boolean), favorite: i === 1, rating: i ? i + 2 : null,
    ingredients: lines(['1 1/2 cups flour', '#For the topping', '3-4 plums, halved', '½ tsp cinnamon', 'salt to taste']), directions: steps(['Heat the oven to 350°F.', '#Topping', 'Bake for 40 minutes.', 'Let it cool.']) }));
  const week = P.weekStart(P.today(), 0), day = (n) => P.addDays(week, n);
  await repo.addMeal(day(1), repo.recipe('old0'), 6, 'DINNER'); await repo.addMeal(day(2), repo.recipe('old1'), 5, 'LUNCH'); await repo.addMeals([{ date: day(3), slot: 'DINNER', title: 'Leftovers', recipeId: '', servings: 2 }]); await repo.markCooked('old0', day(1)); await repo.setNote(day(2), 'Soccer until six'); await repo.saveMenu('A good week', week);
  const shop = repo.shopList(), db = new ShopStore(repo); shop.add(N.quick('2 lbs chicken, milk, eggs, 3 apples, butter')); repo.addToShopping(repo.recipe('old0'), 8); const live = shop.live(); shop.strike(live[0].key, Date.now()); shop.staple([live[1].key]);
  const store = db.saveStore({ name: 'Corner Market', address: '12 Main St', phone: '555 0100', website: 'https://example.com', mapLocation: '' }); shop.assign(live[2].key, store, null); db.saveOffer('manual', live[2].key, { name: 'Eggs', cents: 399, basis: 'PACKAGE', storeId: store });
  db.recordReceipt('r-1', 'Corner Market', Date.now() - 864e5, [{ name: 'Eggs', cents: 399, quantity: 1 }, { name: 'Milk', cents: 289, quantity: 2 }], store); db.startTrip(); repo.shop.budgetCents = 12500;
  await backend.putCoupon('c-1', await picture('50c off', '#ffd')); repo.shop.coupons.push({ id: 'c-1', title: 'Fifty cents', terms: 'One per visit', store: 'Corner Market', item: 'eggs', expires: '2031-01-01', link: '', paper: true, activated: false, used: false }); repo.touchShop();
  const page = async (name, color) => { await backend.putOriginal(name, await picture(name, color)); return name; }, source = async (n) => ({ ...R.emptySource(), kind: 'IMAGE', files: [await page(`${n}-1.jpg`, '#eed'), await page(`${n}-2.jpg`, '#dee')], cleaned: ['', await page(`${n}-2c.jpg`, '#fff')], text: 'Plum Cake\n2 cups flour', capturedAt: 1_700_000_000_000 });
  await drafts.link('old0', await source('card'), [{ id: 'h1', target: 'title', text: 'Is this right?', resolved: false }]);
  await drafts.save(R.newDraft({ id: 'd1', recipe: M.Recipe({ title: 'Half a Pie', servings: 8, ingredients: lines(['2 cups flour', '6 plums']), directions: steps(['Mix it.']) }), source: await source('draft'), findings: ['No times were found.'] }));
  await drafts.save(R.newDraft({ id: 'd2', recipe: M.Recipe({ title: 'Only a name' }), source: { ...R.emptySource(), kind: 'TEXT', text: 'Only a name' } }));
  await repo.saveCookSession({ recipeId: 'old1', stepIndex: 2, completed: [0], timer: { durationMs: 2_400_000, endAtMs: Date.now() + 1_800_000, remainingMs: 2_400_000, state: 'RUNNING' }, timerStep: 2, finished: false });
  prefs.setTheme('DARK'); prefs.setTextSize('XLARGE'); prefs.setSundayStart(true); prefs.setKeepAwake(false); prefs.setTimerVibrate(false); prefs.sortOrder = 'TITLE'; prefs.setPlanServings(5); prefs.voiceIntroSeen = true; prefs.notifAsked = true;
  await photos.sweep(new Set(repo.recipes().map((r) => r.photo).filter(Boolean)));   // the way 1.5.1 does at every start: a newer sample kitchen has pictures it knows nothing of
  await repo.flush(); await nap(2500); await repo.flush(); return everything();   // it tidies amounts a moment after its start, too
}

/** In this version: lines that begin with "ok" or "FAIL". */
export async function check(was) {
  const { ctx, nav } = window.__app, said = [], words = () => document.querySelector('.screen:last-child').innerText.replace(/\s+/g, ' '), show = async (n, p) => { nav.go(n, p ?? {}); await nap(700); return words(); };
  const compare = async (when, ok) => { await ctx.repo.flush(); const now = await everything(), lost = missing(was, now); said.push(...(lost.length ? lost.slice(0, 20).map((l) => `FAIL ${when}: ${l}`) : [ok(now)])); };
  await nap(4000); await compare('after the first start', (now) => `ok   this version opened it (store ${was.version} → ${now.version}): every recipe, picture, page, card, meal, note, menu, grocery, price, receipt, coupon and setting is there, unchanged`);
  const look = async (name, want, params) => { const has = await show(name, params), no = want.filter((w) => !has.toLowerCase().includes(w.toLowerCase())); if (no.length) said.push(`FAIL the page "${name}" does not show: ${no.join(', ')}`); };
  await look('hub', []); await look('detail', ['Plum Cake', '3-4 plums'], { id: 'old0' }); await look('original', ['Plum Cake', '2 cups flour'], { id: 'old0' }); await look('unfinished', ['Half a Pie', 'Only a name']); await look('planner', ['Plum Cake', 'Chowder', 'Leftovers', 'Soccer until six']); await look('grocery', ['chicken', 'plums']); await look('coupons', ['Fifty cents']);
  for (const r of ctx.repo.recipes().filter((x) => x.photo)) { const url = await ctx.photos.url(r.photo), img = new Image(); img.src = url ?? ''; try { await img.decode(); } catch { said.push(`FAIL the picture of ${r.title} cannot be shown`); } }
  if (ctx.repo.activeCookSession()?.recipeId !== 'old1') said.push('FAIL the pot on the stove is gone'); const html = document.documentElement; if (html.dataset.paper !== 'dark' || ctx.prefs.textSize !== 'XLARGE') said.push(`FAIL theme or letters: ${html.dataset.paper}, ${ctx.prefs.textSize}`);
  if (said.length === 1) said.push('ok   its pages show it: the recipe and its card, both unfinished ones, the week with its note, the groceries, the coupon, every photo, the pot on the stove, the dark theme and the letters');
  const { Housekeeping } = await import('/js/data/housekeeping.js'); for (const days of [3, 6]) await new Housekeeping(ctx, () => Date.now() + days * 864e5).upkeep('later');
  await compare('days later', () => 'ok   days later, after the unused files have been tidied away twice, nothing is missing either'); return said;
}

// In the simulator nobody can call these from outside: the flag says what to do, and files in Documents/update hold what was found.
if (window.__UPDATE__) (async () => {
  const { plugin } = await import('/js/data/native.js'), fs = plugin('Filesystem'), DIR = 'DOCUMENTS', at = (f) => ({ path: `update/${f}`, directory: DIR, encoding: 'utf8' });
  const write = async (f, data) => { await fs.writeFile({ ...at('part'), data, recursive: true }); await fs.rename({ from: 'update/part', to: `update/${f}`, directory: DIR, toDirectory: DIR }); };
  let before = null; if (window.__UPDATE__ === 'fill') try { before = JSON.parse((await fs.readFile(at('before.json'))).data); } catch { /* the first start: nothing has been written yet */ }
  try {
    for (let i = 0; window.__app?.nav.current?.name !== 'hub'; i++) { if (i > 300) throw new Error(`the kitchen did not open; it is at ${window.__app?.nav.current?.name}`); await nap(200); }
    if (window.__UPDATE__ === 'check') await write('checked.txt', `${(await check(JSON.parse((await fs.readFile(at('before.json'))).data))).join('\n')}\n`);
    else if (!before) { const r = await fetch('/update-kitchen.touchrecipe'), was = await fill(r.ok ? new Uint8Array(await r.arrayBuffer()) : null); await write('before.json', JSON.stringify(was)); await write('filled.txt', `ok   1.5.1 was filled with its own code: ${contents(was)}\n`); }
    else { await nap(4000); const lost = missing(before, await everything()); await write('again.txt', `${lost.length ? lost.slice(0, 20).map((l) => `FAIL 1.5.1 itself, closed and opened again: ${l}`).join('\n') : 'ok   1.5.1 itself, closed and opened again, still has all of it'}\n`); }
  } catch (e) { await write(window.__UPDATE__ === 'check' ? 'checked.txt' : before ? 'again.txt' : 'filled.txt', `FAIL ${window.__UPDATE__}: ${e?.message ?? e} ${String(e?.stack ?? '').slice(0, 400).replace(/\n/g, ' ')}\n`); }
})();
