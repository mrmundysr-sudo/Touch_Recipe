// The page a recipe is written on: a new one, one that was just brought in, or one that is changed. One open page that scrolls as a whole, on the
// same paper as the recipe itself, with Save pinned below. What is written is on the phone a moment later (data/atwork.js), so a call, a flat
// battery or iOS closing the app costs nothing. It begins with the stored recipe and puts back only what it shows (engine/editrows.js).
// Port of ui/screens/ReviewScreen.kt.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, heading, artPiece, glyph, actionRow, seal, field } from '../ui/parts.js';
import { chip, sheet, dialog, say, undoable } from '../ui/widgets.js';
import { editableRows } from '../ui/rows.js';
import { zoomPicture } from '../ui/zoom.js';
import { pickFile, live } from '../ui/shared.js';
import { photoPrint, emptyPage } from './recipeparts.js';
import { addCategorySheet } from './categoryparts.js';
import { Recipe, Severity, Confidence, newId } from '../engine/models.js';
import { NOT_YET } from '../data/atwork.js';
import { sameContent } from '../engine/history.js';
import { formOf, intoRecipe, problems, hasWords } from '../engine/editrows.js';
import { emptySource, newDraft, openName, sourceIsEmpty } from '../engine/rescue.js';

const SHOWN = ['photo', 'servings', 'times', 'source'];
/** Writes the last words of the page that is open. */
let writing = null;
/** The pictures the words were read from: the straightened page where there is one. */
const pagesOf = (s) => (['IMAGE', 'PDF', 'TEXT'].includes(s?.kind) ? (s.files?.length ? s.files.map((f, i) => s.cleaned?.[i] || f) : s.cleaned ?? []) : []).filter((n) => /\.(jpe?g|png|webp|heic|gif)$/i.test(n ?? ''));

/** Nothing that can be changed on this page is different. The groups count here, too: for an earlier version worth keeping they don't, but whoever put a recipe into another group is asked before that is dropped. */
const unchanged = (now, base) => sameContent(now, base) && JSON.stringify([...now.categoryIds].sort()) === JSON.stringify([...(base.categoryIds ?? [])].sort());

export function reviewScreen(params, ctx, nav) {
  const editId = params.edit ?? null, { repo, editor, drafts, importSession: session } = ctx, big = document.documentElement.dataset.big === '1';
  let base, form, source = emptySource(), warnings = [], confidence = null, candidates = [], pictures = [], restored = false, dirty = false, showErrors = false, candidate = 0;
  let closed = false, typed = false, unkept = false, asked = [], timer = null, told = false, redrawChips = () => {}, unlive = () => {};
  const page = PaperPage({ title: editId ? 'Edit recipe' : 'Review and save', corner: big ? null : 'lemon_corner', cornerWidth: 128, testid: 'review', slot: 'page_07', onBack: () => leave() });
  const peek = h('div', { class: 'peek', hidden: true, 'data-testid': 'original-peek' }); page.body.before(peek);

  // ---- on the phone a moment after every change ----
  const snapshot = () => ({ editId, recipe: intoRecipe(form, base, { blankLines: true }), sourceText: form.sourceText, source, imageCandidates: candidates, helpNotes: asked });
  /** Only what was typed since the last time: another page may have put the rest with the unfinished recipes by now, and it would be there twice. `always`: whatever became of it. */
  async function flush({ always = false } = {}) {
    clearTimeout(timer); timer = null; if (closed || !dirty) return true; if (!unkept && !always) return editor.queue;
    unkept = false; const ok = await editor.save(snapshot()); if (ok) return true; unkept = true;
    if (!told) { told = true; say('What you write can’t be kept as you go right now. The phone may be full. Please save the recipe soon.', { ms: 7000 }); } return false;
  }
  const set = (change) => { form = { ...form, ...change }; dirty = typed = unkept = true; clearTimeout(timer); timer = setTimeout(flush, 400); };
  const away = () => { if (document.hidden) flush(); }, gone = () => { flush(); }; document.addEventListener('visibilitychange', away); window.addEventListener('pagehide', gone); writing = flush;

  /** `again`: begin once more with what was there before anything was typed. */
  async function load({ again = false } = {}) {
    const arrived = editId ? null : session.draft, open = again ? null : editor.find(editId);
    // the app can be closed while an import is being looked over: then both are here, and what was corrected counts
    const back = open && (!arrived || editor.isOf(arrived)) ? open : null, stored = editId ? repo.recipe(editId) : null;
    if (!back && editor.open && !(await editor.setAside())) say('The recipe you were writing before could not be put aside, so it is still open. The phone may be full.', { ms: 7000 });
    if (editId && !stored && !back) { page.show(emptyPage('This recipe is no longer in your collection.', 'If it was deleted here, it still waits under Recently deleted.')); return; }
    source = (back ?? arrived)?.source ?? emptySource(); candidates = (back ?? arrived)?.imageCandidates ?? []; warnings = arrived?.warnings ?? []; confidence = arrived?.confidence ?? null; asked = (back ?? arrived)?.helpNotes ?? [];
    if (arrived) pictures = (session.photos?.candidates ?? []).filter((c) => c.blob);
    base = stored ?? back?.recipe ?? (arrived ? { ...arrived.recipe, photo: session.photoFile ?? arrived.recipe.photo ?? null } : Recipe());
    form = back ? { ...formOf(back.recipe), sourceText: back.sourceText } : formOf(base); restored = !!back; dirty = !!(back || arrived); showErrors = false; candidate = 0;
    draw(); if (arrived && !back) flush({ always: true });
    if (!back && confidence && confidence !== Confidence.HIGH && warnings.some((w) => w.severity !== Severity.INFO)) setTimeout(() => { if (page.el.isConnected) say('Some parts were guessed. Look for the marks that say what to check.'); }, 350);
  }
  /** Goes back to how it was, and offers what was typed once more. */
  async function startOver() {
    const was = snapshot(); await editor.clear(); await load({ again: true });
    undoable('Started over', async () => { if (closed || !page.el.isConnected) return reopen(was); await editor.clear(); await editor.save(was); load(); });
  }
  /** "Undo" after this page was left. Another recipe may be open by now: it hands over its last words and waits with the unfinished ones. */
  async function reopen(was) {
    await writing?.(); if (!(await editor.setAside()) || !(await editor.save(was))) return say('It couldn’t be brought back. The phone may be full.', { ms: 7000 });
    nav.go(Routes.REVIEW, editId ? { edit: editId } : {});
  }

  // ---- saving and leaving ----
  async function save() {
    if (closed) return; closed = true; clearTimeout(timer); let r;   // tapped twice: it is being saved already
    try {
      // onto the recipe as it is now, so a memory added or an ingredient ticked meanwhile is not undone
      if (editId) r = (await repo.editRecipe(editId, (now) => intoRecipe(form, now))) ?? (await repo.saveRecipe({ ...intoRecipe(form, base), id: editId }));
      else {
        r = intoRecipe(form, base); if (repo.recipe(r.id)) r = { ...r, id: newId() };
        if (!sourceIsEmpty(source)) await drafts.link(r.id, source, asked);   // its original first: should the phone stop in between, this page still has both
        r = await repo.saveRecipe(r);
      }
    } catch (e) { console.error(e); closed = false; flush(); say('It couldn’t be saved. The phone may be full. What you wrote is still here.', { ms: 7000 }); return; }
    // the page lets go of its words once the recipe is really stored
    const brought = editId ? null : session.draft, stored = await repo.whenStored(async () => {
      if (editor.find(editId)?.recipe.id === base.id) await editor.clear();   // another recipe may be written there by now
      if (brought && session.draft === brought) await session.clear();
    });
    nav.goPopUpTo(Routes.DETAIL, { id: r.id }, Routes.HUB); if (stored) say(editId ? 'Saved' : 'Saved to your collection'); else say(NOT_YET, { ms: 7000 });
  }
  function trySave() {
    if (closed) return; const bad = problems(form); if (bad.length) { showErrors = true; draw(); page.body.scrollTo({ top: 0, behavior: 'smooth' }); say(bad[0]); return; }
    const r = intoRecipe(form, base), twin = editId ? null : repo.recipes().find((x) => (r.sourceUrl && x.sourceUrl === r.sourceUrl) || x.title.trim().toLowerCase() === r.title.toLowerCase());
    if (!twin) return save();
    dialog({ title: 'You may already have this', text: `“${twin.title}” is already in your collection. Save this as a separate recipe, or look at the one you have?`, confirm: 'Save as new', cancel: 'Open existing', onConfirm: save, onCancel: async () => { await flush(); nav.go(Routes.DETAIL, { id: twin.id }); }, dismissable: false });
  }
  function leave() {
    const now = form && intoRecipe(form, base), to = () => nav.backOr(editId ? Routes.DETAIL : Routes.IMPORT, editId ? { id: editId } : {});
    if (!form || closed || !dirty || (editId ? unchanged(now, base) : !hasWords(now) && sourceIsEmpty(source))) { closed = true; clearTimeout(timer); if (form && dirty) editor.clear(); return to(); }
    if (restored && !typed) { closed = true; to(); return say('Kept for later'); }   // looked at, nothing changed: it waits as it did
    const discard = async () => { const was = snapshot(), brought = editId ? null : session.draft, photo = session.photoFile; closed = true; clearTimeout(timer); await editor.clear(); if (brought) await session.clear(); to();
      undoable('Discarded', async () => { await writing?.(); if (brought) { await session.makeRoom(); session.photoFile = photo; session.draft = brought; } await reopen(was); }); };
    const keep = async () => { if (!(await flush({ always: true }))) { told = true; return say('It couldn’t be kept for later. The phone may be full. What you wrote is still here.', { ms: 7000 }); } closed = true; to(); say('Kept for later'); };
    dialog({ title: editId ? 'Save your changes?' : 'Leave without saving?', text: editId ? 'You changed this recipe and haven’t saved it yet.' : 'You can keep it and finish it another time. It will wait for you on the Import Recipe page.',
      confirm: editId ? 'Save' : 'Keep for later', onConfirm: editId ? trySave : keep, cancel: 'Keep writing', other: { label: 'Discard', destructive: true, testid: 'discard', onClick: discard } });
  }
  /** Goes on in Recipe Rescue with everything corrected here. Nothing joins the collection until it is saved there. */
  async function toRescue() {
    const r = intoRecipe(form, base), found = warnings.filter((w) => w.severity !== Severity.INFO).map((w) => w.message);
    let d; try { d = await drafts.add(newDraft({ id: openName(r), recipe: r, source, helpNotes: asked, findings: found, imageCandidates: candidates, createdAt: Date.now(), updatedAt: Date.now() })); } catch (e) { console.error(e); say('It couldn’t be put aside. The phone may be full. What you wrote is still here.'); return; }
    closed = true; clearTimeout(timer); await editor.clear(); await session.clear(); nav.go(Routes.RESCUE, { draftId: d.id, tab: 'original' }, { replace: true });
  }

  // ---- the page ----
  const found = (...fields) => warnings.filter((w) => fields.includes(w.field) && (w.severity !== Severity.INFO || SHOWN.includes(w.field))).map((w) => w.message);
  const badge = (label, messages) => (messages.length ? h('button', { type: 'button', class: 'to-check', 'aria-label': `Needs a look: ${label}`, 'data-testid': `warn:${label}`, onclick: () => dialog({ title: `Check: ${label}`, content: h('div', { class: 'dialog-text' }, messages.map((m) => h('p', null, m))), confirm: 'OK', noCancel: true }) }, glyph('Warn', 22)) : null);
  const grow = (t) => { t.style.height = 'auto'; t.style.height = `${t.scrollHeight}px`; };
  async function photo(input) { const n = input && (await ctx.photos.saveBlob(input)); if (n) { set({ photo: n }); drawPhoto(); } else if (input) say('That photo couldn’t be used.'); }
  const photoBox = h('div', { class: 'photo-line', 'data-art-slot': 'photo' });
  function drawPhoto() {
    const add = () => h('button', { type: 'button', class: 'photo-frame', 'data-testid': 'review-photo', 'data-art': 'photo', onclick: photoMenu }, glyph('Camera', 38), h('span', null, 'Add a photo'), big ? null : artPiece('sage_sprig'));
    mount(photoBox, form.photo ? h('div', { class: 'photo-print' }, photoPrint(ctx, form.photo, { turn: 'left', alt: `Photo of ${form.title.trim() || 'the recipe'}. Tap to change it.`, testid: 'review-photo', onclick: photoMenu })) : add(), badge('photo', found('photo')));
  }
  function photoMenu() {
    const row = (icon, label, act, tone = '') => (close) => actionRow(icon, label, null, () => { close(false); act(); }, { trailing: null, tone }), was = form.photo;
    const other = async () => { candidate = (candidate + 1) % candidates.length; const file = await ctx.importer.fetchPhoto([candidates[candidate]]).catch(() => null); if (file) { set({ photo: file }); drawPhoto(); } else say('That picture couldn’t be downloaded.'); };
    const rows = [...pictures.map((c) => row('Picture', `Use ${c.label.toLowerCase()}`, () => photo(c.blob))), row('Picture', 'Choose from your photos', async () => photo(await pickFile({ accept: 'image/*' }))), row('Camera', 'Take a photo', async () => photo(await pickFile({ accept: 'image/*', capture: 'environment' }))),
      candidates.length > 1 ? row('Globe', 'Try another picture from the page', other) : null, was ? row('Trash', 'Remove photo', () => { set({ photo: null }); drawPhoto(); undoable('Photo removed', () => { set({ photo: was }); drawPhoto(); }); }, 'danger') : null];
    sheet({ label: 'Recipe photo', content: (close) => h('div', null, h('h2', { class: 'sheet-title' }, 'Recipe photo'), rows.filter(Boolean).map((r) => r(close))) });
  }

  function drawPeek(open) {
    const pages = pagesOf(source); peek.hidden = !open || !pages.length; if (peek.hidden) { peek.replaceChildren(); return; }
    let at = 0; const pic = zoomPicture({ alt: 'The original. Two fingers make it larger.' }), where = h('span', { class: 'grow' });
    const turn = async (by) => { at = (at + by + pages.length) % pages.length; where.textContent = pages.length > 1 ? `Page ${at + 1} of ${pages.length}` : 'Two fingers make it larger'; pic.show(await drafts.url(pages[at]).catch(() => null)); };
    mount(peek, pic.el, h('div', { class: 'peek-bar' }, where, pages.length > 1 ? [seal('ChevronLeft', 'Page before', () => turn(-1)), seal('Chevron', 'Next page', () => turn(1))] : null, inkLink('Hide', () => { drawPeek(false); draw(); }))); turn(0);
  }

  function draw() {
    const isNew = !editId && confidence == null && !restored && sourceIsEmpty(source), pages = pagesOf(source), at = page.body.scrollTop, over = editId || session.draft || sourceIsEmpty(source);
    page.setTitle(editId ? 'Edit recipe' : isNew ? 'New recipe' : 'Review and save');
    const title = h('textarea', { class: `title-field${showErrors && !form.title.trim() ? ' bad' : ''}`, rows: 1, 'data-testid': 'title-field', 'aria-label': 'Recipe title', autocapitalize: 'words', enterkeyhint: 'next', placeholder: showErrors && !form.title.trim() ? 'It needs a title' : 'What’s it called?',
      oninput: () => { if (title.value.includes('\n')) title.value = title.value.replace(/\s*\n\s*/g, ' '); set({ title: title.value }); grow(title); }, onkeydown: (e) => { if (e.key === 'Enter' && !e.isComposing) { e.preventDefault(); where.querySelector('input').focus(); } } });
    title.value = form.title;
    const where = field('Where is it from?', form.sourceText, (x) => set({ sourceText: x }), { testid: 'source-field', hint: 'A website, a cookbook, a neighbor', words: true });
    const from = () => field('Whose recipe is it?', form.from, (x) => set({ from: x }), { testid: 'family-from', hint: 'Grandma Rose', words: true }), family = h('div', null, form.from.trim() ? from() : inkLink('It’s a family recipe', () => { mount(family, from()); family.querySelector('input').focus(); }, { icon: 'Quill', testid: 'family-recipe', cls: 'green' }));
    const some = (l) => l.filter((x) => x.text.trim() && !x.header).length, head = (word, key, label) => { const el = heading(`${word} (${some(form[key])})`, { action: badge(label, found(label, ...(key === 'ingredients' ? ['amounts'] : []))) }); el.count = () => { el.querySelector('h2').textContent = `${word} (${some(form[key])})`; }; return el; };
    const ingHead = head('Ingredients', 'ingredients', 'ingredients'), dirHead = head('Directions', 'directions', 'directions');
    const ing = editableRows({ rows: form.ingredients, hint: 'Ingredient, e.g. 2 cups flour', tag: 'ing-rows', onRows: (r) => { set({ ingredients: r }); ingHead.count(); } });
    const dir = editableRows({ rows: form.directions, numbered: true, hint: 'Describe this step', tag: 'dir-rows', onRows: (r) => { set({ directions: r }); dirHead.count(); } });
    const num = (label, key, testid, hint) => field(label, form[key], (x) => set({ [key]: x }), { testid, hint, numbers: true }), sum = (parseInt(form.prep, 10) || 0) + (parseInt(form.cook, 10) || 0), infos = warnings.filter((w) => w.severity === Severity.INFO && !SHOWN.includes(w.field));
    const details = heading('Details', { testid: 'review-details', action: badge('times and servings', found('servings', 'times', 'prep', 'cook', 'total')) }), cats = h('div', { class: 'chips', 'data-testid': 'review-categories' });
    const pick = (id, on) => { set({ categories: on ? [...new Set([...form.categories, id])] : form.categories.filter((x) => x !== id) }); redrawChips(); };
    redrawChips = () => { if (form) mount(cats, repo.categories().filter((c) => c.enabled || form.categories.includes(c.id)).map((c) => chip(c.name, form.categories.includes(c.id), () => pick(c.id, !form.categories.includes(c.id))))); };
    drawPhoto(); redrawChips();
    page.show(restored ? h('div', { class: 'continued', 'data-testid': 'restored' }, h('span', null, 'Here is what you were writing. Nothing was lost.'), over ? inkLink('Start over', startOver, { testid: 'start-over' }) : null, h('button', { type: 'button', class: 'line-less', 'aria-label': 'Hide this message', onclick: (e) => { restored = false; e.currentTarget.parentElement.remove(); } }, glyph('Close', 18))) : null,
      photoBox, h('div', { class: 'title-line' }, title, badge('title', found('title'))), h('div', { class: 'with-badge' }, where, badge('source', found('source'))), family,
      pages.length && peek.hidden ? painted('Show the original while I check', () => { drawPeek(true); draw(); }, { tone: 'paper', icon: 'Picture', testid: 'show-original', cls: 'wide' }) : null,
      h('section', { 'data-art-slot': 'ingredients' }, ingHead, ing.el, painted('Add an ingredient', () => ing.add(), { tone: 'paper', icon: 'Plus', testid: 'add-ingredient', art: 'add_ingredient', cls: 'wide' })),
      h('section', { 'data-art-slot': 'directions' }, dirHead, dir.el, painted('Add a step', () => dir.add(), { tone: 'paper', icon: 'Plus', testid: 'add-direction', art: 'add_direction', cls: 'wide' })),
      h('section', { 'data-art-slot': 'times' }, details, h('div', { class: 'pair' }, num('Serves', 'servings', 'servings-field', '4'), num('Prep, minutes', 'prep', 'prep-field', '15')), h('div', { class: 'pair' }, num('Cook, minutes', 'cook', 'cook-field', '30'), num('Total, minutes', 'total', 'total-field', sum ? String(sum) : '45')),
        field('Notes', form.notes, (x) => set({ notes: x }), { testid: 'notes-field', lines: 3, hint: 'Substitutions, tips, what to serve it with' }), field('A few words about it', form.description, (x) => set({ description: x }), { testid: 'description-field', lines: 2 }),
        field('Cuisine', form.cuisine, (x) => set({ cuisine: x }), { hint: 'Italian, Southern, Mexican', words: true }), field('Web address', form.sourceUrl, (x) => set({ sourceUrl: x.trim() }), { testid: 'link-field', type: 'url', hint: 'https://' })),
      heading('Categories'), cats, painted('Add a category', () => addCategorySheet(ctx, new Set(form.categories), pick), { tone: 'paper', icon: 'Plus', testid: 'add-category', art: 'add_category', cls: 'wide' }),
      !editId && !sourceIsEmpty(source) ? painted('Compare with the original (Recipe Rescue)', toRescue, { tone: 'paper', icon: 'Copies', testid: 'review-rescue', cls: 'wide' }) : null,
      infos.length ? h('section', null, h('h3', { class: 'label' }, 'About this import'), infos.map((w) => h('p', { class: 'soft small' }, w.message))) : null, h('div', { class: 'page-end' }, artPiece('parsley_left', '', 'width:74px;margin-left:-18px')));
    page.setBar(painted('Details', () => page.body.scrollTo({ top: details.offsetTop - 8, behavior: document.documentElement.dataset.reduced === '1' ? 'auto' : 'smooth' }), { tone: 'paper', icon: big ? null : 'Pencil', art: 'details', hint: 'Details: times, servings, notes and description' }), painted('Save Recipe', trySave, { icon: big ? null : 'Check', art: 'save', testid: 'save-recipe', cls: 'wider' }));
    page.body.scrollTop = at; requestAnimationFrame(() => { grow(title); document.fonts?.ready.then(() => grow(title)); });
  }

  load().then(() => { if (form && pagesOf(source).length && !form.title.trim() && !form.ingredients.some((i) => i.text.trim())) { drawPeek(true); draw(); } }).catch((e) => console.error(e));   // a card kept as a picture is what the person types from
  unlive = live(ctx, page.el, () => redrawChips());
  page.destroy = () => { unlive(); document.removeEventListener('visibilitychange', away); window.removeEventListener('pagehide', gone); flush(); if (writing === flush) writing = null; };
  return page;
}
