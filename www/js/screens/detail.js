// The recipe page: one continuous sheet under the photograph. Port of ui/screens/DetailScreen.kt.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, seal, painted, inkLink, heading, sheetOf, numberSeal, paperBox, artPiece, actionRow, glyph, excerpt, facts as factLine } from '../ui/parts.js';
import { sheet, say, undoable, confirmDialog, starRating, photoImg } from '../ui/widgets.js';
import { rowsSheet } from '../ui/rows.js';
import { recipeText, shareText, openLink, pickFile, groceryAddSheet, dayPickerSheet, live } from '../ui/shared.js';
import { facts, stepWords, boldAmount, memoryRow, originalPrint, photoPrint, emptyPage, byHand } from './recipeparts.js';
import { memorySheet } from './family.js';
import { familyIsEmpty } from '../engine/models.js';
import { editedIngredients, editedSteps, rowsOf } from '../engine/editrows.js';
import { byLine, withMemory, memoriesByDate, asVariation } from '../engine/heritage.js';
import * as Q from '../engine/quantity.js';
import * as Planner from '../engine/planner.js';
import { MealSlot } from '../engine/meals.js';

const ORIGINAL = { IMAGE: 'The original photo or scan is kept with this recipe.', PDF: 'The original PDF is kept with this recipe.', WEB: 'A copy of the original page is kept with this recipe.' };

export function detailScreen(params, ctx, nav) {
  const id = params.id, { repo } = ctx;
  const session = () => { const s = repo.cookSession(id); return s && !s.finished && (s.stepIndex > 0 || s.completed?.length) ? s : null; };
  // the servings being cooked right now are the ones to show
  const st = (params.__vm ||= { servings: repo.cookSession(id)?.finished === false ? repo.cookSession(id).servings ?? null : null });
  const recipe = () => repo.recipe(id);
  let original = null, quiet = false, hero = { name: null, el: null };
  const page = PaperPage({ title: '', floating: true, testid: 'detail', slot: 'page_11', onBack: () => nav.backOr(Routes.COLLECTION) });
  const factor = (r) => Q.factor(r.servings, st.servings);
  const shown = (r, i) => (i.header ? i.text : Q.tidyAmounts(Q.scale(i.text, factor(r))));

  page.body.addEventListener('scroll', () => { const r = recipe(); page.el.classList.toggle('past', !!r && page.body.scrollTop > (r.photo ? (hero.el?.offsetHeight ?? 260) - 70 : 90)); }, { passive: true });

  const step = (d) => { const r = recipe(); st.servings = Math.min(99, Math.max(1, (st.servings ?? r?.servings ?? 4) + d)); render(); };
  const setPhoto = (name) => repo.editRecipe(id, (r) => ({ ...r, photo: name }));
  async function takePhoto(capture) { const f = await pickFile({ accept: 'image/*', capture }); if (!f) return; const n = await ctx.photos.saveBlob(f); if (n) setPhoto(n); else say('That photo couldn’t be used.'); }
  function photoMenu() {
    const r = recipe();
    sheet({ label: 'Recipe photo', content: (close) => h('div', null, h('h2', { class: 'sheet-title' }, 'Recipe photo'),
      actionRow('Picture', 'Choose from your photos', null, () => { close(false); takePhoto(null); }, { trailing: null }),
      actionRow('Camera', 'Take a photo', null, () => { close(false); takePhoto('environment'); }, { trailing: null }),
      r.photo ? actionRow('Trash', 'Remove photo', null, () => { close(false); const was = r.photo; setPhoto(null); undoable('Photo removed', () => setPhoto(was)); }, { trailing: null, tone: 'danger' }) : null) });
  }

  function editIngredients() {
    const r = recipe();
    rowsSheet({ key: `ingredients:${id}`, title: 'Ingredients', rows: rowsOf(r.ingredients), hint: 'Ingredient, e.g. 2 cups flour', note: factor(r) !== 1 ? `These are the amounts for ${r.servings} servings, as the recipe is written.` : null,
      onSave: (rows) => repo.editRecipe(id, (now) => ({ ...now, ingredients: editedIngredients(now.ingredients, rows) })) });
  }
  function editSteps() {
    const r = recipe();
    rowsSheet({ key: `steps:${id}`, title: 'Directions', rows: rowsOf(r.directions), hint: 'Describe this step', numbered: true, onSave: (rows) => repo.editRecipe(id, (now) => ({ ...now, directions: editedSteps(now.directions, rows) })) });
  }

  function startCooking(r) { if (!r.directions.some((d) => !d.header)) say('Add directions first, then Cook Mode can guide you.'); else nav.go(Routes.COOK, { id: r.id, servings: st.servings ?? (session() ? null : r.servings) }); }
  function toList(r) { if (!r.ingredients.some((i) => !i.header)) say('This recipe has no ingredients yet.'); else groceryAddSheet(ctx, r, st.servings, () => nav.go(Routes.GROCERY)); }
  const addMemory = () => memorySheet(ctx, { onSave: (m) => { repo.editRecipe(id, (r) => withMemory(r, m)); say('Memory kept with this recipe.'); } });

  function menu(r) {
    const earlier = repo.versionCount(r.id);
    sheet({ label: 'More options', content: (close) => { const go = (f) => () => { close(false); f(); };
      return h('div', null, h('h2', { class: 'sheet-title' }, r.title.trim() || 'Recipe'),
        actionRow('Pencil', 'Edit details', 'Title, times, servings, categories and notes', go(() => nav.go(Routes.REVIEW, { edit: r.id }))),
        actionRow('People', familyIsEmpty(r.family) ? 'Add the family story' : 'Family story', 'Who it came from, old photos, memories', go(() => nav.go(Routes.FAMILY, { id: r.id })), { testid: 'detail-family' }),
        actionRow('Calendar', 'Add to meal plan', null, go(() => dayPickerSheet(`Add “${r.title}” to which day?`, async (date, slot) => { await repo.addMeal(date, r, ctx.prefs.planServings || (st.servings ?? r.servings), slot); say(`Planned for ${MealSlot[slot].toLowerCase()} on ${Planner.dayLabel(date)}, ${Planner.dateLabel(date)}.`); }))),
        actionRow('Gift', 'Send to family', 'The whole recipe, ready to open in Touch Recipe', go(() => nav.go(Routes.SEND, { ids: [r.id] })), { testid: 'detail-send' }),
        actionRow('Share', 'Share as text', 'Print it or save it as a PDF from the share sheet', go(() => shareText(r.title, recipeText(r, st.servings)))),
        actionRow('Copies', 'Make my own version', 'Change a copy; this one stays as it is', go(async () => { const v = asVariation(r); await repo.saveRecipe(v); nav.go(Routes.REVIEW, { edit: v.id }); }), { testid: 'detail-variation' }),
        earlier ? actionRow('History', `Earlier versions (${earlier})`, 'Every change is kept and can be undone', go(() => nav.go(Routes.VERSIONS, { id: r.id })), { testid: 'detail-versions' }) : null,
        actionRow('Trash', 'Delete recipe', null, go(() => remove(r)), { testid: 'delete-recipe', tone: 'danger', trailing: null })); } });
  }
  function remove(r) {
    confirmDialog('Delete this recipe?', `“${r.title}” moves to Recently deleted, with its story, photos and original. You can bring it back whenever you like.`, 'Delete', async () => {
      const removed = await repo.deleteRecipe(r.id); nav.backOr(Routes.COLLECTION); if (removed) undoable(`Deleted “${removed.title}”`, () => repo.restoreRecipe(removed)); }, true);
  }

  function top(r) {
    if (!r.photo) return h('div', { class: 'no-photo' }, artPiece('lemon_corner', 'pp-corner', 'width:122px'), h('div', { class: 'hero-room' }), inkLink('Add a photo', photoMenu, { icon: 'Camera', testid: 'detail-photo' }));
    if (hero.name !== r.photo) hero = { name: r.photo, el: h('button', { type: 'button', class: 'hero', 'aria-label': `Photo of ${r.title}`, 'data-art': 'photo', 'data-testid': 'detail-photo', onclick: photoMenu }, photoImg(ctx.photos, r.photo, { fallback: '' })) };
    return hero.el;
  }

  /** What is said about the dish. Websites like to tell a long story first: then its beginning is enough, so the recipe itself stays in sight. */
  function introduction(text) {
    const whole = () => h('p', { class: 'story', 'data-testid': 'introduction' }, text); if (st.told) return whole();
    const more = inkLink('Read more', () => { st.told = true; box.replaceWith(whole()); }, { testid: 'introduction-more' }); more.hidden = true;
    const box = h('div', { class: 'introduction' }, excerpt(text, 'story', { upTo: 7, onCut: (cut) => { more.hidden = !cut; }, testid: 'introduction' }), more);
    return box;
  }

  function story(r) {
    const f = r.family; if (!f || !(f.story.trim() || f.photos.length || f.place.trim() || f.occasion.trim())) return null;
    const about = [f.occasion, f.place].map((x) => x.trim()).filter(Boolean), tale = f.story.trim();
    return h('button', { type: 'button', class: 'torn story-card', 'data-testid': 'story-card', 'aria-label': ['The story behind it', tale, ...about].filter(Boolean).join('. '), onclick: () => nav.go(Routes.FAMILY, { id: r.id }) },
      h('span', { class: 'words' }, h('h3', null, 'The story behind it'), tale ? excerpt(tale, 'story') : null, about.length ? h('span', { class: 'hand' }, factLine(about)) : null, h('span', { class: 'more' }, f.story.length > 180 ? 'Read the story' : 'Open', glyph('Chevron', 17))),
      f.photos[0] ? photoPrint(ctx, f.photos[0].file, { turn: 'right', alt: f.photos[0].caption || 'Family photo' }) : null);
  }

  function ingredient(r, i) {
    if (i.header) return h('div', { class: 'sub-head', role: 'heading', 'aria-level': '3' }, i.text);
    const words = shown(r, i);
    const row = h('div', { class: 'ing', role: 'checkbox', tabindex: '0', 'aria-checked': String(i.checked), 'aria-label': words, 'data-testid': `ingredient:${i.id}` }, paperBox(i.checked), h('span', { class: 'words' }, boldAmount(words)));
    // ticked in place: the page isn't drawn again under the person's finger
    const tick = () => { const on = row.getAttribute('aria-checked') !== 'true'; row.setAttribute('aria-checked', String(on)); row.firstElementChild.classList.toggle('on', on); quiet = true; repo.updateIngredients(id, (l) => l.map((x) => (x.id === i.id ? { ...x, checked: on } : x))); quiet = false; };
    row.addEventListener('click', tick); row.addEventListener('keydown', (e) => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); tick(); } });
    return row;
  }

  function render() {
    if (quiet) return;
    const r = recipe();
    if (!r) { page.setTitle('Recipe'); page.setActions(); page.setBar(); page.show(h('div', { class: 'hero-room' }), emptyPage('This recipe is no longer in your collection.', 'If it was deleted here, it still waits under Recently deleted.', painted('Recently deleted', () => nav.go(Routes.DELETED), { tone: 'paper', icon: 'History' }))); return; }
    page.setTitle(r.title.trim() || 'Recipe');
    page.setActions(seal('More', 'More options', () => menu(recipe()), { testid: 'detail-more' }),
      seal(r.favorite ? 'HeartFull' : 'Heart', r.favorite ? 'Remove from favorites' : 'Add to favorites', () => repo.setFavorite(r.id, !recipe().favorite), { art: 'favorite', testid: `heart-glyph:${r.favorite ? 'on' : 'off'}`, cls: 'accent', pressed: r.favorite }));
    const cats = repo.categories(), names = r.categoryIds.map((c) => cats.find((x) => x.id === c)?.name).filter(Boolean), servings = st.servings ?? r.servings, cooking = session();
    const parent = r.variationOf ? repo.recipe(r.variationOf) : null, family = familyIsEmpty(r.family) ? null : r.family, memories = memoriesByDate(family), src = r.sourceName ?? r.sourceUrl;
    const root = r.variationOf ?? r.id, others = repo.recipes().filter((x) => x.id !== r.id && (x.id === root || x.variationOf === root));
    const source = original?.source && (original.source.files?.length || original.source.text?.trim()) ? original.source : null, card = source?.kind === 'IMAGE' && source.files?.length ? source : null, asked = (original?.helpNotes ?? []).filter((n) => !n.resolved);
    let n = 0;
    page.show(top(r),
      h('h2', { class: 'r-title' + (r.title.length > 32 ? ' long' : ''), 'data-testid': 'detail-title' }, r.title.trim() || 'Untitled recipe'),
      byLine(family) ? h('button', { type: 'button', class: 'hand', 'data-testid': 'family-line', 'aria-label': `${byLine(family)}. Opens the family page`, onclick: () => nav.go(Routes.FAMILY, { id: r.id }) }, byHand(family)) : null,
      r.variationOf ? h('div', null, inkLink(`A version of ${parent?.title ?? r.variationOfTitle ?? 'another recipe'}`, () => { if (parent) nav.go(Routes.DETAIL, { id: parent.id }); else say('That recipe isn’t on this phone.'); }, { icon: 'Copies', cls: 'quiet' })) : null,
      r.description.trim() ? introduction(r.description.trim()) : null, names.length ? h('div', { class: 'soft small', style: 'font-weight:600;margin:6px 0' }, factLine(names)) : null,
      starRating({ value: r.rating, onChange: (v) => repo.setRating(r.id, v) }), facts(r),
      asked.length ? sheetOf([h('h3', { style: 'font-size:calc(18px * var(--ts))' }, `Still to check (${asked.length})`), asked.map((q) => h('button', { type: 'button', class: 'ing', role: 'checkbox', 'aria-checked': 'false', style: 'background:none;border-left:0;border-right:0;border-top:0;text-align:left;font:inherit;color:inherit', onclick: async () => { await ctx.drafts.updateHelp(r.id, (l) => l.map((x) => (x.id === q.id ? { ...x, resolved: true } : x))); await loadOriginal(); } }, paperBox(false), h('span', { class: 'words' }, q.text))), h('p', { class: 'soft small' }, 'Tick a question when it has been answered.')], { cls: 'apricot', testid: 'detail-questions' }) : null,
      story(r),
      h('div', { class: 'servings' }, h('div', { class: 'servings-words' }, h('h2', null, 'Servings'), h('small', null, r.servings != null && factor(r) !== 1 ? `The recipe makes ${r.servings}` : 'Adjust for your table')),
        h('div', { class: 'torn lifted stepper-slip' }, seal('Minus', 'Fewer servings', () => step(-1), { art: 'serv_dec', cls: 'accent' }), h('b', { 'aria-live': 'polite', 'aria-label': `Servings: ${servings ?? 'not set'}`, 'data-testid': 'servings-value' }, servings != null ? String(servings) : '–'), seal('Plus', 'More servings', () => step(1), { art: 'serv_inc', cls: 'accent' }))),
      h('section', { 'data-art-slot': 'ingredients', 'data-testid': 'ingredient-list' }, heading('Ingredients', { action: inkLink('Edit', editIngredients, { icon: 'Pencil', testid: 'edit-ingredients' }) }), r.ingredients.length ? r.ingredients.map((i) => ingredient(r, i)) : h('p', { class: 'soft' }, 'No ingredients yet. Tap Edit to add some.')),
      h('section', { 'data-art-slot': 'directions', 'data-testid': 'direction-list' }, heading('Directions', { action: inkLink('Edit', editSteps, { icon: 'Pencil', testid: 'edit-directions' }) }),
        r.directions.length ? r.directions.map((d) => (d.header ? h('div', { class: 'sub-head', role: 'heading', 'aria-level': '3' }, d.text) : h('div', { class: 'step', 'data-testid': `direction:${d.id}` }, numberSeal(++n), h('div', { class: 'words' }, stepWords(d.text), d.image ? photoImg(ctx.photos, d.image, { fallback: '', alt: `Picture for step ${n}`, cls: 'step-photo' }) : null)))) : h('p', { class: 'soft' }, 'No directions yet. Tap Edit to add some.')),
      r.notes.trim() ? sheetOf([h('div', { class: 'heading', style: 'min-height:0;margin:0' }, glyph('Quill', 23), h('h3', null, 'Notes')), h('p', { class: 'story', 'data-testid': 'detail-notes' }, r.notes)], { cls: 'apricot' }) : null,
      memories.length ? h('section', null, heading('Memories', { action: inkLink('Add', addMemory, { icon: 'Plus', testid: 'add-memory' }) }), memories.slice(0, 2).map((m) => memoryRow(ctx, m)), memories.length > 2 ? inkLink(`See all ${memories.length} memories`, () => nav.go(Routes.FAMILY, { id: r.id }), { icon: 'Book' }) : null)
        : actionRow('HeartFull', 'Made this one?', 'Keep a photo or a few words about the day.', addMemory, { testid: 'add-memory', tone: 'warm', trailing: 'Plus' }),
      source ? h('section', null, heading(card ? 'The original card' : 'The original'), h('div', { class: 'original-row' }, card ? originalPrint(ctx, card) : null, h('div', null, h('p', null, ORIGINAL[source.kind] ?? 'The original text is kept with this recipe.'), inkLink('View the original', () => nav.go(Routes.ORIGINAL, { id: r.id }), { icon: card ? 'Card' : 'Note', testid: 'view-original' })))) : null,
      others.length ? h('section', null, heading('Other versions'), others.map((v) => h('div', null, inkLink(v.title.trim() || 'Untitled recipe', () => nav.go(Routes.DETAIL, { id: v.id }), { icon: 'Copies' })))) : null,
      h('div', { class: 'page-end' }, src ? h(r.sourceUrl ? 'button' : 'div', { type: r.sourceUrl ? 'button' : null, class: 'hand', onclick: r.sourceUrl ? () => { if (!openLink(r.sourceUrl)) say('The link couldn’t be opened.'); } : null }, `Source: ${src.replace(/^https?:\/\/(www\.)?/, '').replace(/\/$/, '')}`) : h('span'), artPiece('rosemary', '', 'width:84px')));
    const cardButton = (art, cls, picture, title, note, onclick) => h('button', { type: 'button', class: `action-card ${cls}`, 'data-art': art, 'data-testid': `act-${art}`, onclick }, artPiece(picture), h('span', null, title, note ? h('small', null, note) : null));
    page.setBar(cardButton('cook', 'sage', 'dutch_oven', cooking ? 'Keep cooking' : 'Cook Mode', cooking ? `Step ${cooking.stepIndex + 1}` : null, () => startCooking(recipe())), cardButton('grocery', 'apricot', 'grocery_bag', 'Add to Grocery List', null, () => toList(recipe())));
  }
  async function loadOriginal() { original = await ctx.drafts?.forRecipe(id).catch(() => null); if (page.el.isConnected || original) render(); }
  render(); loadOriginal();
  page.destroy = live(ctx, page.el, render);
  return page;
}
