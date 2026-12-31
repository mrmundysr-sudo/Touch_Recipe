// Port of ui/screens/HubScreens.kt: splash, Kitchen Hub (with welcome + cook chooser) and the Junk Drawer.
import { BrowserNative } from '../data/browser.js';
import { counterNote, dayNo, dayOf, dishOfTheDay, fridgePicture } from '../engine/kitchen.js';
import { hasWords } from '../engine/editrows.js';
import { sourceIsEmpty } from '../engine/rescue.js';
import { allIn, wordsOf } from '../engine/searchwords.js';
import { allHave } from '../engine/shop/core.js';
import { formatMs, remaining } from '../engine/timer.js';
import { h, minutesLabel, mount } from '../ui/dom.js';
import { ArtPage } from '../ui/art.js';
import { Routes } from '../ui/nav.js';
import { live } from '../ui/shared.js';
import { say, sheet } from '../ui/widgets.js';
import { artPiece, count, glyph, handwritten, inkLink, painted, rule } from '../ui/parts.js';
import { counterSlip, kitchenDress, tellTime } from './kitchen.js';
import { recipePicture } from './recipeparts.js';
import { effectiveTotal, searchText } from '../engine/models.js';
import { toIso, today } from '../engine/planner.js';

export function splashScreen(params, ctx, nav) {
  let done = false;
  const go = () => { if (done) return; done = true; nav.go(Routes.HUB, {}, { root: true }); };
  const art = ArtPage(ctx.art, 'splash', { title: 'Touch Recipe', safe: [0.06, 0.36], prefs: ctx.prefs, onTarget: () => {} });
  art.el.addEventListener('click', go);
  // Prepare local data while the splash is visible, but never trap the user: a hard 1.6 s ceiling and tap-to-skip.
  (async () => {
    const min = new Promise((r) => setTimeout(r, ctx.prefs.welcomeSeen ? 600 : 900));   // the first time the picture says hello; after that it stays only as long as nobody notices a wait
    await Promise.race([ctx.repo.ensureSeeded(), new Promise((r) => setTimeout(r, 1600))]).catch(() => {});
    await min; go();
  })();
  return art;
}

/** The stove with nothing on it: what to cook. Tonight's dishes come first, then the favorites. */
function cookChooser(ctx, nav) {
  const all = ctx.repo.recipes(), tonight = new Set(ctx.repo.mealsFor(today(), today()).map((m) => m.recipeId)), title = h('h2', { class: 'sheet-title' }, 'What are we cooking?');
  if (!all.length) return sheet({ label: 'What are we cooking?', content: (close) => h('div', { class: 'stack' }, title, h('p', { class: 'soft' }, 'You don’t have any recipes yet. Bring one in first, then come back to the stove.'), painted('Bring in a recipe', () => { close(false); nav.go(Routes.IMPORT); })) });
  const usable = all.filter((r) => r.directions.some((d) => !d.header)).sort((a, b) => tonight.has(b.id) - tonight.has(a.id) || Number(b.favorite) - Number(a.favorite) || a.title.localeCompare(b.title));
  let find = ''; const rows = h('div', { class: 'sheet-scroll', 'data-testid': 'cook-chooser' });
  return sheet({ label: 'What are we cooking?', tall: usable.length > 4, content: (close) => {
    const draw = () => {
      const words = wordsOf(find), found = usable.filter((r) => allIn(searchText(r), words));
      mount(rows, found.map((r) => h('button', { class: 'pick-row', type: 'button', 'data-testid': `cook-pick:${r.id}`, onclick: () => { close(false); nav.go(Routes.COOK, { id: r.id }); } }, h('span', { class: 'thumb' }, recipePicture(ctx, r)),
        h('span', { class: 'words' }, tonight.has(r.id) ? handwritten('Tonight', { tag: 'span' }) : null, h('strong', null, r.title.trim() || 'Untitled recipe'), h('small', null, [minutesLabel(effectiveTotal(r)), count(r.directions.filter((d) => !d.header).length, 'step')].filter(Boolean).join(' · '))), glyph('Chevron', 20, 'dim'))),
        found.length ? null : h('p', { class: 'soft' }, find.trim() ? `Nothing here mentions “${find.trim()}”.` : 'None of your recipes have steps to follow yet.'));
    };
    draw();
    return h('div', { class: 'sheet-col' }, title, usable.length > 8 ? h('input', { class: 'field', type: 'search', 'aria-label': 'Search your recipes', placeholder: 'Title, ingredient, person…', 'data-testid': 'cook-search', oninput: (e) => { find = e.target.value; draw(); } }) : null, rows);
  } });
}

/** The first time only: what is where, and that everything stays here. Whoever comes from another phone is shown the way at once. */
function welcomeSlip(ctx, nav) {
  const line = (icon, what, does) => h('div', { class: 'welcome-line' }, h('span', { class: 'action-icon' }, glyph(icon, 23)), h('p', null, h('b', null, what), ` ${does}`));
  const done = () => { ctx.prefs.welcomeSeen = true; wrap.remove(); };
  const words = h('div', { class: 'welcome-words', 'data-testid': 'welcome-words' },
    artPiece('kitchen_cat', '', 'width:150px'), h('h2', { class: 'dialog-title' }, 'Welcome to your kitchen'), rule(),
    line('Book', 'The Rolodex', 'holds your recipes.'),
    line('Note', 'The card on the fridge', 'brings new ones in. Found one online? Just paste its web address. A photo of an old card or your own writing works too.'),
    line('PotFull', 'The stove', 'starts cooking, one step at a time.'),
    line('Lock', 'Only yours.', 'Everything stays on this phone. No account, no ads.'));
  const wrap = h('div', { class: 'dialog-wrap' }, h('div', { class: 'dialog-backdrop' }), h('div', { class: 'dialog welcome', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Welcome to your kitchen' }, words,
    painted("Let’s cook", done, { testid: 'welcome-done', cls: 'wide' }), inkLink('Bring my recipes from another phone', () => { done(); nav.go(Routes.BACKUP); }, { icon: 'Phone', testid: 'welcome-restore' })));
  document.querySelector('.overlay-host').append(wrap);
  const more = () => words.classList.toggle('below', words.scrollHeight - words.clientHeight - words.scrollTop > 4);
  words.addEventListener('scroll', more, { passive: true }); requestAnimationFrame(more);
  return { close: () => wrap.remove() };
}

/** What each thing in the kitchen is, for someone who is looking: words, and where on the artwork they stand. */
const NAMES = [['Cook', 116, 938], ['Meal plan', 456, 293], ['Add a recipe', 735, 545], ['Search', 735, 706], ['Groceries', 437, 764], ['Settings & more', 492, 852], ['My recipes', 398, 1226]];
const FRIDGE = { x: 0.776, y: 0.455, w: 0.202, h: 0.116 };
/** For how many days a slip stays away that was put away; the others say something that is not finished and stay. */
const AWAY = { BACKUP: 14, HOLIDAY: 30, MEAL: 1, MEMORY: 1 };
const country = () => { try { return new Intl.Locale(navigator.language).region ?? 'US'; } catch { return 'US'; } };

/** Home: the kitchen, with what this family's own day adds to it. */
export function hubScreen(params, ctx, nav) {
  const { repo, prefs, editor, importSession: session } = ctx, native = new BrowserNative(); let alive = true, copy = null, now = null, ticking = 0;
  const go = (id) => {
    switch (id) {
      case 'stove': { const on = repo.activeCookSession(); if (on && repo.getRecipe(on.recipeId)) nav.go(Routes.COOK, { id: on.recipeId }); else cookChooser(ctx, nav); break; }
      case 'calendar': nav.go(Routes.PLANNER); break;
      case 'new_recipe': nav.go(Routes.IMPORT); break;
      case 'search': nav.go(Routes.COLLECTION, { search: true }); break;
      case 'grocery': nav.go(Routes.GROCERY); break;
      case 'drawer': nav.go(Routes.DRAWER); break;
      case 'rolodex': nav.go(Routes.COLLECTION); break;
    }
  };
  /** What there is to show right now. A recipe left on the stove for days is not being cooked any more. */
  function look() {
    const day = today(), recipes = repo.recipes(), meals = repo.mealsFor(`${day.slice(0, 7)}-01`, `${day.slice(0, 7)}-31`), on = repo.activeCookSession(), cooking = on && Date.now() - on.updatedAt < 14 * 3_600_000 && repo.getRecipe(on.recipeId) ? on : null;
    const e = editor.open, writing = e && (hasWords(e.recipe) || !sourceIsEmpty(e.source)) ? e : null, checking = session.draft && !editor.isOf(session.draft) ? session.draft : null, backup = prefs.lastBackup.at, born = recipes.map((r) => r.createdAt).filter((at) => at > 0);
    const note = counterNote({ today: day, hour: new Date().getHours(), recipes, meals, copied: copy, cookingId: cooking?.recipeId ?? null, cookingStep: cooking?.stepIndex ?? 0, writing: writing?.recipe ?? null, checking: checking?.recipe ?? null,
      unsaved: recipes.filter((r) => r.updatedAt > backup).length, backedUp: backup > 0 ? toIso(new Date(backup)) : null, firstRecipe: born.length ? toIso(new Date(Math.min(...born))) : null, country: country(), hidden: (n) => prefs.isHidden(n.key, day) });
    let toBuy = 0; try { toBuy = repo.shopList().live().filter((l) => !l.checked && !allHave(l)).length; } catch (x) { console.error('The shopping list could not be counted', x); }
    return { day, recipes, meals, cooking, writing, note, toBuy, dish: dishOfTheDay(day, recipes, meals), print: prefs.fridgePhoto ? fridgePicture(day, recipes, prefs.fridgePinned) : null };
  }
  const art = ArtPage(ctx.art, 'hub', { title: 'Kitchen Hub', safe: [0.068, 0.9], prefs, onTarget: go, names: NAMES, namesStay: () => prefs.kitchenNames, describe: (t) => {
    if (!now) return null; const cooked = now.cooking && repo.getRecipe(now.cooking.recipeId);
    if (t.id === 'rolodex') return `${t.label}, ${count(now.recipes.length, 'recipe')}`; if (t.id === 'grocery') return now.toBuy ? `${t.label}, ${now.toBuy} to buy` : null;
    if (t.id === 'calendar') return `${t.label}, today is ${new Intl.DateTimeFormat(undefined, { weekday: 'long', month: 'long', day: 'numeric' }).format(new Date())}`; return t.id === 'stove' && cooked ? `${t.label}, cooking ${cooked.title}` : null;
  } });
  const dress = kitchenDress(ctx.photos, art.stage), slip = h('div', { class: 'waiting torn counter-slip', hidden: true }), print = h('button', { type: 'button', class: 'fridge-target', 'data-testid': 'fridge-photo', hidden: true, onclick: () => nav.go(Routes.FAMILY, { id: now.print.recipe.id }) });
  art.dress.append(dress.el); art.content.append(art.place(print, FRIDGE)); art.el.append(slip);

  const openNote = async (n) => {
    switch (n.kind) {
      case 'COOKING': return nav.go(Routes.COOK, { id: n.recipeId });
      case 'COPIED': {   // iOS asks the person once more before it hands over what was copied; their answer belongs to this very touch
        let text = null; try { text = (await navigator.clipboard.readText()) || ''; } catch { /* not allowed */ } prefs.copiedSeen = copy; copy = null; if (!alive) return null;
        if (text === null) say('The phone didn’t allow pasting. You can paste the address yourself.'); return nav.go(Routes.IMPORT, { address: text ? (await import('./import.js')).addressIn(ctx.importer, text) : null });
      }
      case 'WRITING': return nav.go(Routes.REVIEW, now.writing?.editId ? { edit: now.writing.editId } : {});
      case 'CHECKING': return nav.go(Routes.REVIEW, {});
      case 'BACKUP': return nav.go(Routes.BACKUP);
      case 'MEMORY': return nav.go(Routes.FAMILY, { id: n.recipeId });
      case 'MEAL': return n.recipeId ? nav.go(Routes.DETAIL, { id: n.recipeId }) : nav.go(Routes.PLANNER);
      default: return n.recipeId ? nav.go(Routes.DETAIL, { id: n.recipeId }) : nav.go(Routes.COLLECTION, { search: true, query: n.query });
    }
  };
  const hide = (n) => { if (n.kind === 'COPIED') { prefs.copiedSeen = copy; copy = null; } else prefs.hideNote(n.key, dayOf(dayNo(now.day) + AWAY[n.kind])); draw(); };
  /** What a cooking timer still has to run, counting while the page is open. */
  function detailOf(n) { const t = n.kind === 'COOKING' && now.cooking?.timer, left = t?.endAtMs ? remaining(t, Date.now()) : null; return [left === null ? null : left > 0 ? `${formatMs(left).replace(/^0/, '')} left` : 'The timer is done', n.detail].filter(Boolean); }
  function drawSlip() {
    const n = now.note; mount(slip, n ? counterSlip(n, detailOf(n), () => openNote(n), n.kind === 'COPIED' || AWAY[n.kind] ? () => hide(n) : null) : null); slip.hidden = !n; slip.classList.toggle('cooking', n?.kind === 'COOKING');
    const t = n?.kind === 'COOKING' && now.cooking?.timer?.endAtMs; if (t && !ticking) ticking = setInterval(() => { if (now.note?.kind === 'COOKING') tellTime(slip, now.note, detailOf(now.note)); }, 1000); else if (!t) { clearInterval(ticking); ticking = 0; }
  }
  function draw() {
    if (!alive) return; const before = now?.note ? JSON.stringify(now.note) : ''; now = look();
    dress.show({ today: now.day, sundayFirst: prefs.sundayStart, planned: new Set(now.meals.map((m) => m.date)), dish: now.dish?.photo ?? null, toBuy: now.toBuy, print: now.print, cooking: !!now.cooking });
    print.hidden = !now.print; if (now.print) print.setAttribute('aria-label', `Family photo on the fridge${now.print.caption.trim() ? `: ${now.print.caption}` : ''}, from ${now.print.recipe.title}`);
    if (slip.hidden !== !now.note || before !== (now.note ? JSON.stringify(now.note) : '')) drawSlip(); art.refreshLabels();
  }
  const lookForCopy = async () => { const n = await native.copiedLink(); if (!alive) return; const mine = n !== null && n !== prefs.copiedSeen ? n : null; if (mine !== copy) { copy = mine; draw(); } };
  const back = () => { if (!document.hidden) { draw(); lookForCopy(); } }; document.addEventListener('visibilitychange', back);
  draw(); lookForCopy(); const stop = live(ctx, art.el, draw);
  const welcome = prefs.welcomeSeen ? null : welcomeSlip(ctx, nav);
  art.destroy = () => { alive = false; stop(); clearInterval(ticking); document.removeEventListener('visibilitychange', back); dress.destroy(); welcome?.close(); };
  return art;
}

export function drawerScreen(params, ctx, nav) {
  return ArtPage(ctx.art, 'drawer', {
    title: 'Kitchen Junk Drawer', safe: [0.013, 0.84], beside: 0.075, prefs: ctx.prefs,
    onTarget: (id) => {
      const m = { settings: Routes.SETTINGS, categories: Routes.CATEGORIES, backup: Routes.BACKUP, themes: Routes.THEMES, help: Routes.HELP, tools: Routes.TOOLS, print: Routes.PRINT };
      if (id === 'back') nav.backOr(Routes.HUB); else if (m[id]) nav.go(m[id]);
    },
  });
}
