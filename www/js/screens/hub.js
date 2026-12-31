// Port of ui/screens/HubScreens.kt: splash, Kitchen Hub (with welcome + cook chooser) and the Junk Drawer.
import { allIn, wordsOf } from '../engine/searchwords.js';
import { h, minutesLabel, mount } from '../ui/dom.js';
import { ArtPage } from '../ui/art.js';
import { Routes } from '../ui/nav.js';
import { sheet } from '../ui/widgets.js';
import { artPiece, count, glyph, handwritten, inkLink, painted, rule } from '../ui/parts.js';
import { recipePicture } from './recipeparts.js';
import { effectiveTotal, searchText } from '../engine/models.js';
import { today } from '../engine/planner.js';

export function splashScreen(params, ctx, nav) {
  let done = false;
  const go = () => { if (done) return; done = true; nav.go(Routes.HUB, {}, { root: true }); };
  const art = ArtPage(ctx.art, 'splash', { title: 'Touch Recipe', safe: [0.06, 0.36], prefs: ctx.prefs, onTarget: () => {} });
  art.el.addEventListener('click', go);
  // Prepare local data while the splash is visible, but never trap the user: a hard 1.6 s ceiling and tap-to-skip.
  (async () => {
    const min = new Promise((r) => setTimeout(r, 900));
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

export function hubScreen(params, ctx, nav) {
  const art = ArtPage(ctx.art, 'hub', {
    title: 'Kitchen Hub', safe: [0.068, 0.9], prefs: ctx.prefs,
    onTarget: (id) => {
      switch (id) {
        case 'stove': {
          const active = ctx.repo.activeCookSession();
          if (active && ctx.repo.getRecipe(active.recipeId)) nav.go(Routes.COOK, { id: active.recipeId });
          else cookChooser(ctx, nav);
          break;
        }
        case 'calendar': nav.go(Routes.PLANNER); break;
        case 'new_recipe': nav.go(Routes.IMPORT); break;
        case 'search': nav.go(Routes.COLLECTION, { search: true }); break;
        case 'grocery': nav.go(Routes.GROCERY); break;
        case 'drawer': nav.go(Routes.DRAWER); break;
        case 'rolodex': nav.go(Routes.COLLECTION); break;
      }
    },
  });
  const welcome = ctx.prefs.welcomeSeen ? null : welcomeSlip(ctx, nav);
  art.destroy = () => welcome?.close();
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
