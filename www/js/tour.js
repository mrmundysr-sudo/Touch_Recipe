// CI only: the app walks through itself in the iPhone simulator. .github/workflows/ios-check.yml puts `window.__TOUR__ = 1` and a sample kitchen into
// its own generated copy; neither is ever in the sources or in a TestFlight build. The tour checks what only a real iPhone system can show, asks
// tools/iphone/tour.sh for a picture or for a change to the phone (a file named ask.txt that disappears when it is done), and writes down what it found.
import { plugin } from './data/native.js';
import { BackupManager } from './data/backup.js';
import { BrowserNative } from './data/browser.js';
import { renderPdfPage } from './data/importer.js';
import { Routes } from './ui/nav.js';
import { tornWords } from './ui/wholewords.js';
import * as Planner from './engine/planner.js';
import { Direction, FamilyStory, Ingredient, Recipe } from './engine/models.js';
import { quick } from './engine/shop/names.js';
import { addTimer } from './engine/timer.js';

const DIR = 'DOCUMENTS', SITE = 'http://127.0.0.1:8123/recipe.html', sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** A PDF with two columns whose words lie in the file row by row across both, as many programs write them: only their places tell the columns apart. */
export function twoColumnPdf() {
  const left = ['Ingredients', '2 cups flour', '1/2 cup butter', '3 eggs', '1 cup sugar', 'Juice of 2 lemons'], right = ['Directions', '1. Heat the oven to 350 F.', '2. Press the crust into a pan.', '3. Bake for 25 minutes.'];
  const put = (t, x, y, size = 12) => `BT /F1 ${size} Tf ${x} ${y} Td (${t}) Tj ET`, rows = [put('Lemon Bars', 60, 720, 24)];
  left.forEach((t, i) => { rows.push(put(t, 60, 670 - i * 24)); if (right[i]) rows.push(put(right[i], 330, 670 - i * 24)); });
  const words = rows.join('\n'), parts = ['<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>', '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
    `<< /Length ${words.length} >>\nstream\n${words}\nendstream`, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>'];
  let out = '%PDF-1.4\n'; const at = parts.map((p, i) => { const here = out.length; out += `${i + 1} 0 obj\n${p}\nendobj\n`; return here; }), table = out.length;
  return `${out}xref\n0 6\n0000000000 65535 f \n${at.map((a) => `${String(a).padStart(10, '0')} 00000 n \n`).join('')}trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n${table}\n%%EOF\n`;
}

/** What shows only now and then, and the longest words people use: running timers, something deleted, a story beside its photo. Without them nobody would look at those places. */
export async function nowAndThen({ repo, prefs, photos }) {
  const c = Object.assign(document.createElement('canvas'), { width: 600, height: 400 }), g = c.getContext('2d'), now = Date.now(); g.fillStyle = '#8A9A7B'; g.fillRect(0, 0, 600, 400); g.fillStyle = '#E8D9B8'; g.beginPath(); g.arc(300, 210, 130, 0, 7); g.fill();
  const file = await photos.saveBlob(await new Promise((r) => c.toBlob(r, 'image/jpeg'))), crumble = Recipe({ id: 'crumble', title: 'Grandmother’s Strawberry-Rhubarb Crumble', servings: 6, prepMinutes: 25, cookMinutes: 75, favorite: true, ingredients: ['1 tbsp Worcestershire sauce', '4 cups strawberries'].map((text) => Ingredient({ text })), directions: [Direction({ text: 'Bake for 75 minutes.' })],
    family: FamilyStory({ from: 'Great-grandmother Bartholomea', since: '1938', occasion: 'Thanksgiving', place: 'Massachusetts', story: 'Every Thanksgiving.', photos: [{ file, caption: 'Massachusetts' }] }) });
  await repo.saveRecipe(crumble); await repo.saveRecipe({ ...crumble, id: 'gone' }); await repo.deleteRecipe('gone');
  prefs.saveTimers(addTimer(addTimer([], 'Worcestershire marinade', 12, now - 5000), '', 3, now - 9000)); repo.shopList().add(quick('Worcestershire sauce, unsweetened applesauce'));
}

export async function runTour({ ctx, nav }) {
  const fs = plugin('Filesystem'), at = (f) => ({ path: `tour/${f}`, directory: DIR });
  const read = async (f) => { try { return (await fs.readFile({ ...at(f), encoding: 'utf8' })).data; } catch { return ''; } }, write = (f, data) => fs.writeFile({ ...at(f), data, encoding: 'utf8', recursive: true });
  const report = async (line) => write('report.txt', `${await read('report.txt')}${line}\n`);
  /** A picture under this name; or !again, !large, !dark, !file, !end. */
  const ask = async (what) => { await write('ask.part', what); await fs.rename({ from: 'tour/ask.part', to: 'tour/ask.txt', directory: DIR, toDirectory: DIR }); for (let i = 0; i < 300 && await read('ask.txt'); i++) await sleep(120); };
  const next = async (stage, how) => { await ctx.repo.flush(); await write('stage.txt', stage); await ask(how); await sleep(60000); };   // the script closes the app and opens it again
  const must = (x, said) => { if (!x) throw new Error(said); return x; };
  const check = async (what, f, sure = true) => { try { const said = await f(); await report(`ok    ${what}${said ? `: ${said}` : ''}`); } catch (e) { console.error(e); await report(`${sure ? 'FAIL' : 'note'}  ${what}: ${e?.message ?? JSON.stringify(e)}`); } };
  const show = async (name, route, params = {}, then = null) => { try { nav.go(route, params, { root: true }); await sleep(1300); if (then) { await then(); await sleep(600); } } catch (e) { await report(`FAIL  the page ${name}: ${e.message}`); } await ask(name); };
  const down = (y) => () => { const s = [...document.querySelectorAll('.screen:last-child *')].filter((e) => e.scrollHeight > e.clientHeight + 40 && /auto|scroll/.test(getComputedStyle(e).overflowY)).sort((a, b) => b.clientHeight - a.clientHeight)[0]; if (s) s.scrollTop = y; };
  const browser = new BrowserNative(), { repo } = ctx;
  const bringIn = async () => { const bytes = new Uint8Array(await (await fetch('tour/kitchen.touchrecipe')).arrayBuffer()), s = await new BackupManager({ ...ctx, appVersion: 'tour' }).restore(bytes, 'REPLACE'); must(repo.recipeCount() === 18 && !s.missing && !s.unread, JSON.stringify(s)); return s; };   // as the page does it in a kitchen that is still empty
  const PAGES = [[Routes.HUB], [Routes.DRAWER], [Routes.COLLECTION], ...['roast', 'crumble'].flatMap((id) => [[Routes.DETAIL, { id }], [Routes.FAMILY, { id }], [Routes.COOK, { id }], [Routes.REVIEW, { edit: id }]]), [Routes.VERSIONS, { id: 'roast' }], [Routes.ORIGINAL, { id: 'roast' }],
    ...['REVIEW', 'IMPORT', 'PLANNER', 'GROCERY', 'COUPONS', 'SETTINGS', 'CATEGORIES', 'BACKUP', 'THEMES', 'HELP', 'TOOLS', 'PRINT', 'UNFINISHED', 'DELETED', 'SEND', 'LICENSES', 'PRIVACY'].map((n) => [Routes[n]])];
  /** Every page once more, for what only WebKit itself can tell. */
  const wholeWords = (where) => check(`No word is torn in the middle, ${where}`, async () => {
    const found = []; for (const [route, params] of PAGES) { nav.go(route, params ?? {}, { root: true }); await sleep(700); for (const x of tornWords(document.querySelector('.screen:last-child'))) found.push(`“${x.word}” in “${x.line}” on ${route}`); }
    must(!found.length, found.join(', ')); return `${PAGES.length} pages, ${innerWidth} points wide`;
  });

  const smallPages = async (name) => { for (const [n, route, params] of [['kitchen', Routes.HUB], ['rolodex', Routes.COLLECTION], ['recipe', Routes.DETAIL, { id: 'crumble' }], ['cook', Routes.COOK, { id: 'crumble' }], ['planner', Routes.PLANNER], ['groceries', Routes.GROCERY], ['tools', Routes.TOOLS], ['deleted', Routes.DELETED], ['review', Routes.REVIEW, { edit: 'crumble' }]]) await show(`${name}-${n}`, route, params); };

  const STAGES = {
    async first() {
      await ask('welcome'); ctx.prefs.welcomeSeen = true;
      await check('A whole kitchen comes in from a backup file', async () => {
        const s = await bringIn(); await repo.shopWeek(ctx.week.value); return `${s.recipes} recipes, ${s.photos} pictures, ${s.originals} original`;
      });
      await show('kitchen', Routes.HUB); await show('rolodex', Routes.COLLECTION); await show('recipe', Routes.DETAIL, { id: 'roast' }); await show('recipe-below', Routes.DETAIL, { id: 'roast' }, down(900)); await show('family', Routes.FAMILY, { id: 'roast' });
      await show('cook', Routes.COOK, { id: 'roast' }); await show('import', Routes.IMPORT); await show('review', Routes.REVIEW, { edit: 'roast' }); await show('planner', Routes.PLANNER); await show('groceries', Routes.GROCERY); await show('drawer', Routes.DRAWER);
      await show('backup', Routes.BACKUP); await show('settings', Routes.SETTINGS); await show('themes', Routes.THEMES); await show('tools', Routes.TOOLS); await show('print-share', Routes.PRINT); await show('help', Routes.HELP); await show('privacy', Routes.PRIVACY);
      await check('A copied web address is noticed without reading it', async () => { const n = await browser.copiedLink(); must(n !== null, 'nothing was noticed'); return `copy number ${n}`; });
      await check('A recipe is imported by its web address', async () => { const { structured, draft, failure } = await ctx.importer.probeUrl(SITE); must(structured, failure?.message ?? 'no recipe data'); must(draft.recipe.title === 'Skillet Peach Crisp' && draft.recipe.ingredients.length === 5, JSON.stringify(draft.recipe).slice(0, 200)); return draft.recipe.title; });
      await check('A page that is asked for is brought in by the browser itself', async () => { const r = await browser.openLive(SITE, { readIt: true }); must(r?.html, JSON.stringify(r)); const d = await ctx.importer.fromPage(r.html, r.url); must(d.recipe.directions.length === 3, 'the steps are missing'); return `${d.recipe.title}, ${r.html.length} characters`; });
      await check('Forgetting the visited websites takes their cookies', async () => { await browser.forgetVisits(); return 'the next start shows that no recipe went with them'; });
      await next('second', '!again');
    },
    async second() {
      await check('Everything is still there after the app was closed', async () => { must(!ctx.broughtBack, 'the database was empty, the second copy had to step in'); must(repo.recipeCount() === 18, `${repo.recipeCount()} recipes`); const p = await ctx.photos.blob('roast.jpg'); must(p?.size > 5000, 'the picture is gone'); must(repo.cookbooks().length === 1 && (await ctx.drafts.forRecipe('roast')), 'the cookbook or the card is gone'); return `${repo.recipeCount()} recipes, a picture of ${p.size} bytes`; });
      await check('A second copy lies beside the database, as files', async () => { const w = await ctx.secondCopy.write(), f = await ctx.secondCopy.find(); must(f?.recipes === 18, JSON.stringify(f)); return `${f.recipes} recipes, ${w.pictures} pictures written`; });
      await ctx.backend.startOver(); await next('third', '!again');   // as when iOS clears the web view's storage
    },
    async third() {
      await check('After iOS cleared the database the recipes come back by themselves', async () => { must(ctx.broughtBack?.recipes === 18, `brought back: ${JSON.stringify(ctx.broughtBack)}`); must(repo.recipeCount() === 18, 'recipes are missing'); const p = await ctx.photos.blob('roast.jpg'); must(p?.size > 5000, 'the picture is gone'); return `${ctx.broughtBack.recipes} recipes, ${ctx.broughtBack.pictures} pictures`; });
      await ask('brought-back'); await next('large', '!large');
    },
    async large() {
      await check('The words follow the text size of the iPhone', () => { const n = Number(getComputedStyle(document.documentElement).getPropertyValue('--ts')); must(n > 1.35, `the text is only ${n} times as large`); return `${n.toFixed(2)} times`; });
      await show('large-kitchen', Routes.HUB); await show('large-rolodex', Routes.COLLECTION); await show('large-recipe', Routes.DETAIL, { id: 'roast' }); await show('large-cook', Routes.COOK, { id: 'roast' }); await show('large-import', Routes.IMPORT); await show('large-backup', Routes.BACKUP);
      await nowAndThen(ctx); await show('large-tools', Routes.TOOLS); await wholeWords('in the largest letters');
      await next('dark', '!dark');
    },
    async dark() {
      for (const [name, route, params] of [['kitchen', Routes.HUB], ['rolodex', Routes.COLLECTION], ['recipe', Routes.DETAIL, { id: 'roast' }], ['cook', Routes.COOK, { id: 'roast' }], ['import', Routes.IMPORT], ['planner', Routes.PLANNER], ['groceries', Routes.GROCERY], ['drawer', Routes.DRAWER], ['tools', Routes.TOOLS]]) await show(`dark-${name}`, route, params);
      await wholeWords('in the usual letters');
      await check('A PDF with two columns is read in the right order', async () => {
        const d = await ctx.importer.fromPdf(new Blob([twoColumnPdf()], { type: 'application/pdf' }), () => {}), i = d.recipe.ingredients.map((x) => x.text), t = d.recipe.directions.map((x) => x.text);
        must(d.recipe.title === 'Lemon Bars' && i.length === 5 && t.length === 3 && /oven/.test(t[0]), `${d.recipe.title} // ${i.join(' | ')} // ${t.join(' | ')}`); const p = await renderPdfPage(new Blob([twoColumnPdf()], { type: 'application/pdf' }), 0); must(p?.size > 5000, 'no picture of the page');
        return `${i.length} ingredients, ${t.length} steps, and the page as a picture`;
      });
      await check('A printed page is read from a photograph', async () => {
        const c = Object.assign(document.createElement('canvas'), { width: 1200, height: 1500 }), g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, 1200, 1500); g.fillStyle = '#111';
        ['Lemon Bars', '', 'Serves 8', '', 'Ingredients', '2 cups flour', '1/2 cup butter', '3 eggs', '1 cup sugar', '', 'Directions', '1. Heat the oven to 350 F.', '2. Press the crust into a pan.', '3. Bake for 25 minutes.'].forEach((t, i) => { g.font = `${i ? 44 : 72}px Georgia`; g.fillText(t, 90, 130 + i * 92); });
        const d = await ctx.importer.fromImages([await new Promise((r) => c.toBlob(r, 'image/png'))], () => {}), said = d.recipe.ingredients.map((i) => i.text).join(' | '); must(/2 cups flour/.test(said) && d.recipe.directions.length === 3, `${said} // ${d.recipe.directions.map((x) => x.text).join(' | ')}`); return said;
      }, false);
      await ask('!file'); for (let i = 0; i < 240 && nav.current?.name !== Routes.RECEIVE; i++) await sleep(500);   // the simulator's own command has taken a minute and a half
      await sleep(1500); await check('A recipe file opened from outside comes to the receiving page', () => { must(nav.current?.name === Routes.RECEIVE, `the app shows ${nav.current?.name}`); return document.querySelector('[data-testid="receive-summary"]')?.textContent; }, false); await ask('opened-file');
      browser.open(SITE).catch(() => {}); await sleep(5000); await ask('browser-bring-it-in'); await ask('!end');
    },
    /** A phone of its own, the smallest that iOS still supports. The workflow starts the app here. */
    async small() {
      ctx.prefs.welcomeSeen = true; await bringIn(); await nowAndThen(ctx); await repo.shopWeek(ctx.week.value); await wholeWords('on the smallest iPhone'); await smallPages('small'); await next('small2', '!large');
    },
    async small2() { await wholeWords('on the smallest iPhone in the largest letters'); await smallPages('small-large'); await ask('!end'); },
  };
  await STAGES[(await read('stage.txt')).trim() || 'first']();
}
