// The Rolodex: every recipe as a row to scan. Port of ui/screens/CollectionScreen.kt.
import { h, minutesLabel, mount } from '../ui/dom.js';
import { ArtPage, ROLODEX, dp, sp } from '../ui/art.js';
import { Routes } from '../ui/nav.js';
import { backChip, chip, sheet, starsMini } from '../ui/widgets.js';
import { count, glyph, handwritten, inkLink, painted } from '../ui/parts.js';
import { filter, Sort } from '../engine/search.js';
import { effectiveTotal, familyIsEmpty, searchText } from '../engine/models.js';
import { fromLine } from '../engine/heritage.js';
import { emptyPage, recipePicture } from './recipeparts.js';
import { addCategorySheet } from './categoryparts.js';
import { live } from '../ui/shared.js';

const SORT_KEYS = Object.keys(Sort);

/** One recipe: its photograph (or a painting from the kitchen), its name, whose it is, and the few facts one chooses by. */
export function recipeCard(ctx, r, cats, onOpen, onHold = null) {
  const names = r.categoryIds.map((id) => cats.find((c) => c.id === id)?.name).filter(Boolean), title = r.title.trim() || 'Untitled recipe', from = fromLine(r.family), time = minutesLabel(effectiveTotal(r));
  const said = [title, from, time, r.servings == null ? null : `Serves ${r.servings}`, r.rating ? `Rated ${r.rating} of 5 stars` : null, names.join(', '), r.favorite ? 'Favorite' : null].filter(Boolean).join('. ');
  const heart = h('button', { class: 'fav', type: 'button', 'data-testid': `favorite:${r.id}`, 'aria-pressed': String(r.favorite), 'aria-label': r.favorite ? 'Favorite, on' : 'Favorite, off',
    onclick: (e) => { e.stopPropagation(); ctx.repo.setFavorite(r.id, !r.favorite); } }, glyph(r.favorite ? 'HeartFull' : 'Heart', 25));
  let hold = null, held = false; const letGo = () => { clearTimeout(hold); hold = null; };
  return h('div', { class: 'rcard', role: 'button', tabindex: '0', 'data-testid': `recipe-card:${r.id}`, 'aria-label': said,
    onclick: () => { if (held) { held = false; return; } onOpen(); }, onkeydown: (e) => { if (e.target === e.currentTarget && (e.key === 'Enter' || e.key === ' ')) { e.preventDefault(); onOpen(); } },
    ontouchstart: () => { held = false; if (onHold) hold = setTimeout(() => { held = true; onHold(); }, 520); }, ontouchend: letGo, ontouchmove: letGo, ontouchcancel: letGo, oncontextmenu: (e) => { if (onHold) e.preventDefault(); } },
    recipePicture(ctx, r),
    h('div', { class: 'info' }, h('div', { class: 't' }, title), from ? handwritten(from, { cls: 'from' }) : null,
      h('div', { class: 'm' }, time ? h('span', null, glyph('Clock', 16), time) : null, r.servings == null ? null : h('span', null, glyph('People', 16), String(r.servings)), starsMini(r.rating))),
    heart);
}

/** The categories of one recipe, straight from its card. */
export function categoriesSheet(ctx, id) {
  const chosen = new Set(ctx.repo.recipe(id)?.categoryIds ?? []);
  return addCategorySheet(ctx, chosen, (cat, on) => { if (on) chosen.add(cat); else chosen.delete(cat); return ctx.repo.setInCategory(id, cat, on); });
}

export function collectionScreen(params, ctx, nav) {
  const st = (params.__vm ||= { query: '', category: null, favoritesOnly: false, familyOnly: false, sort: SORT_KEYS.includes(ctx.prefs.sortOrder) ? ctx.prefs.sortOrder : 'RECENT', searchOpen: !!params.search, top: 0 });
  const only = (what = {}) => { Object.assign(st, { category: null, favoritesOnly: false, familyOnly: false }, what); rerender(); };
  const setSort = (s) => { st.sort = s; ctx.prefs.sortOrder = s; rerender(); };
  const tabLabels = h('div'), list = h('div', { class: 'scroll-y ia', 'data-testid': 'recipe-list', style: 'flex:1;min-height:0;-webkit-mask-image:linear-gradient(#000 calc(100% - 18px),transparent);mask-image:linear-gradient(#000 calc(100% - 18px),transparent)', onscroll: () => { st.top = list.scrollTop; } }), searchBox = h('div');
  const countText = h('div', { class: 'soft', style: 'flex:1', 'aria-live': 'polite' }), order = h('div');

  const art = ArtPage(ctx.art, 'collection', {
    title: 'Recipe Collection', prefs: ctx.prefs, tall: ROLODEX, edge: 0.029, picture: 'art/pieces/rolodex_blank.webp', inert: ['tab0', 'tab1', 'tab2', 'tab3', 'tab4'],
    onTarget: (id) => {
      switch (id) {
        case 'search': st.searchOpen = !st.searchOpen; if (!st.searchOpen && st.query) { st.query = ''; renderList(); } drawSearch(true); break;
        case 'new_recipe': nav.go(Routes.IMPORT); break;
      }
    },
  });
  const { content, page, place } = art;
  const back = backChip(() => nav.backOr(Routes.HUB)); Object.assign(back.style, { position: 'absolute', right: '12px', top: `calc(var(--top) + ${dp(14)})`, pointerEvents: 'auto' });
  const countRow = h('div', { class: 'row-line', style: 'padding:2px 0' }, countText, order);
  const panel = h('div', { class: 'ia shelf', style: `border-radius:${dp(18)};padding:${dp(10)} ${dp(12)}` }, searchBox, countRow, list);
  place(panel, page.region('list'));
  content.append(back, tabLabels, panel);

  function drawSearch(focus) {
    mount(searchBox);
    if (!st.searchOpen) return;
    const clear = h('button', { class: 'text-btn', type: 'button', hidden: !st.query, onclick: () => { st.query = ''; input.value = ''; clear.hidden = true; renderList(); input.focus(); } }, 'Clear');
    const input = h('input', { class: 'field', type: 'search', 'data-testid': 'search-field', 'aria-label': 'Search your recipes', placeholder: 'Title, ingredient, person, place…', value: st.query, enterkeyhint: 'search',
      oninput: (e) => { st.query = e.target.value; clear.hidden = !st.query; renderList(); }, onkeydown: (e) => { if (e.key === 'Enter') input.blur(); } });
    mount(searchBox, h('div', { class: 'row-line' }, input, clear));
    if (focus) input.focus();
  }
  function openFilters() {
    sheet({ label: 'Sort and filter', content: (close) => {
      const body = h('div'), narrow = () => st.category == null && !st.favoritesOnly && !st.familyOnly, pick = (what) => { only(what); draw(); };
      const draw = () => mount(body,
        h('h2', { class: 'sheet-title' }, 'Sort and filter'),
        h('h3', null, 'Sort by'), h('div', { class: 'chips' }, SORT_KEYS.map((k) => chip(Sort[k], st.sort === k, () => { setSort(k); draw(); }))),
        h('h3', null, 'Show'),
        h('div', { class: 'chips' }, chip('All', narrow(), () => pick()), chip('Favorites only', st.favoritesOnly, () => pick({ favoritesOnly: !st.favoritesOnly })), hasFamily() || st.familyOnly ? chip('Family recipes', st.familyOnly, () => pick({ familyOnly: !st.familyOnly })) : null),
        h('h3', null, 'Category'),
        h('div', { class: 'chips' }, ctx.repo.categories().filter((c) => c.enabled).map((c) => chip(c.name, st.category === c.id, () => pick({ category: st.category === c.id ? null : c.id })))),
        h('div', { class: 'stack', style: 'margin-top:16px' }, painted('Done', () => close(), { icon: 'Check', testid: 'filters-done' }), inkLink('Manage categories', () => { close(false); nav.go(Routes.CATEGORIES); }, { icon: 'Folder' })));
      draw(); return body; } });
  }
  const hasFamily = () => ctx.repo.recipes().some((r) => !familyIsEmpty(r.family));
  // Scrolling tab strip laid over the blank artwork tabs: All, Favorites, Family, then the categories in use (most used first), then ⋯ for sort & filter.
  const fullPage = ctx.art.page('collection');
  const tabFirst = fullPage.targets.find((t) => t.id === 'tab0').hit;
  const tabLast = fullPage.targets.find((t) => t.id === 'tab4').hit;
  const tabWindow = { x: tabFirst.x - 0.009, y: 0.0705, w: tabLast.x + tabLast.w - tabFirst.x, h: 0.048 };
  function renderTabs() {
    const used = new Map(); ctx.repo.recipes().flatMap((r) => r.categoryIds).forEach((id) => used.set(id, (used.get(id) || 0) + 1));
    const tabCats = ctx.repo.categories().filter((c) => c.enabled && (used.get(c.id) || c.id === st.category)).sort((a, b) => (used.get(b.id) || 0) - (used.get(a.id) || 0));
    const prev = tabLabels.querySelector('.cat-tabs'), keep = prev ? prev.scrollLeft : 0;
    const tab = (label, active, onclick, big) => h('button', { type: 'button', class: 'cat-tab' + (active ? ' on' : ''), role: big ? null : 'tab', 'aria-selected': big ? null : String(active), 'aria-label': big ? 'Sort and filter' : `${label} recipes`,
      style: `font-size:${sp(big ? 30 : 19)};min-width:${dp(big ? 64 : 110)};padding:0 ${dp(18)}`, onclick },
      h('span', null, label), active ? h('i', { style: `margin-top:${dp(3)};height:${dp(4)};width:${dp(34)};background:var(--tomato)` }) : null);
    const strip = h('div', { class: 'cat-tabs', role: 'tablist', 'aria-label': 'Recipe categories', 'data-testid': 'category-tabs', style: `border-radius:${dp(16)} ${dp(16)} 0 0` },
      tab('All', st.category == null && !st.favoritesOnly && !st.familyOnly, () => only()),
      tab('Favorites', st.favoritesOnly, () => only({ favoritesOnly: !st.favoritesOnly })),
      hasFamily() || st.familyOnly ? tab('Family', st.familyOnly, () => only({ familyOnly: !st.familyOnly })) : null,
      tabCats.map((c) => tab(c.name, st.category === c.id, () => only({ category: st.category === c.id ? null : c.id }))),
      tab('⋯', false, () => openFilters(), true));
    place(strip, tabWindow);
    mount(tabLabels, strip);
    strip.scrollLeft = keep;
  }
  /** Looked for and not found because it was deleted: then this is the place to say so. */
  async function amongDeleted(query) {
    const words = query.trim().toLowerCase().split(/\s+/).filter(Boolean); if (!words.length) return;
    const hits = (await ctx.repo.deletedRecipes()).filter((k) => { const all = searchText(k.recipe); return words.every((w) => all.includes(w)); });
    const page = list.querySelector('.empty-page'); if (!hits.length || !page || st.query !== query || page.querySelector('[data-testid=open-deleted]')) return;
    page.append(inkLink(hits.length === 1 ? `“${hits[0].recipe.title.trim() || 'Untitled recipe'}” is among the recently deleted` : `${hits.length} recently deleted recipes match`, () => nav.go(Routes.DELETED), { icon: 'Trash', testid: 'open-deleted' }));
  }
  function renderList() {
    const cats = ctx.repo.categories(), all = ctx.repo.recipes(), visible = filter(all, cats, st.query, st.category, st.favoritesOnly, st.sort, st.familyOnly), narrowed = st.query.trim() || st.category || st.favoritesOnly || st.familyOnly, gone = ctx.repo.deletedCount();
    countText.textContent = [count(visible.length, 'recipe'), st.favoritesOnly ? 'favorites' : null, st.familyOnly ? 'family' : null, st.category ? cats.find((c) => c.id === st.category)?.name : null].filter(Boolean).join(' · ');
    mount(order, inkLink(st.sort === 'RECENT' ? 'Sort & filter' : Sort[st.sort], () => openFilters(), { icon: 'Filter', testid: 'sort-filter' }));
    countRow.hidden = !all.length;
    const deleted = gone && !narrowed ? inkLink(`Recently deleted (${gone})`, () => nav.go(Routes.DELETED), { icon: 'Trash', testid: 'open-deleted', cls: 'soft' }) : null;
    const nothing = (...parts) => h('div', { class: 'empty', 'data-testid': 'empty-state' }, emptyPage(...parts));
    // where an empty shelf leads first: the web address, the easiest way for most recipes; the other ways are one tap further, on the same page
    if (!all.length) mount(list, nothing('Your Rolodex is ready', 'Found a recipe online? Paste its web address and it writes itself down, photo and all. A photo of an old card, a PDF or your own words work too.',
      painted('Add the first recipe', () => nav.go(Routes.IMPORT), { icon: 'Plus', testid: 'first-recipe' }), inkLink('Bring my recipes from another phone', () => nav.go(Routes.BACKUP), { icon: 'Phone', testid: 'from-another' }), deleted));
    else if (!visible.length) { mount(list, nothing('No recipes match', st.query.trim() ? `Nothing here mentions “${st.query.trim()}”.` : 'No recipe is filed here yet.', painted('Show all recipes', () => { st.query = ''; drawSearch(false); only(); }, { tone: 'green' }))); if (gone) amongDeleted(st.query); }
    else mount(list, visible.map((r) => recipeCard(ctx, r, cats, () => nav.go(Routes.DETAIL, { id: r.id }), () => categoriesSheet(ctx, r.id))), h('div', { class: 'shelf-end' }, deleted));
    list.scrollTop = st.top;
  }
  function rerender() { st.top = 0; renderTabs(); renderList(); }
  drawSearch(st.searchOpen); renderTabs(); renderList(); requestAnimationFrame(() => { list.scrollTop = st.top; });
  const un = live(ctx, art.el, () => { renderTabs(); renderList(); });
  art.destroy = un;
  return art;
}
