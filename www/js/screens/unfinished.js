// Everything that was begun and not finished: a page still open in the editor, an import nobody has looked over yet, and what was put aside for
// later. Nothing here is lost until the person removes it. Then the original kept with a saved recipe: the page, the photo or the PDF it came from.
// Port of UnfinishedScreen in ui/screens/KeepingScreens.kt and of OriginalScreen in OriginalPane.kt.
import { h } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, heading, glyph, seal, count, artPiece, upper } from '../ui/parts.js';
import { say, confirmDialog } from '../ui/widgets.js';
import { zoomPicture } from '../ui/zoom.js';
import { openLink } from '../ui/shared.js';
import { recipePicture, emptyPage } from './recipeparts.js';
import { sizeText } from './backup.js';
import { momentText } from '../engine/heritage.js';
import { hasWords } from '../engine/editrows.js';
import * as R from '../engine/rescue.js';

const FROM = { WEB: 'From a website', PDF: 'From a PDF', IMAGE: 'From a photo or scan', TEXT: 'From pasted text' };
const picture = (n) => /\.(jpe?g|png|webp|heic|gif)$/i.test(n ?? '');
const pagesOf = (s) => (s.files?.length ? s.files.map((f, i) => s.cleaned?.[i] || f) : s.cleaned ?? []).filter(picture);

/** One recipe that was begun: how far it is, where it came from, and the way back into it. */
function begun(ctx, { recipe: r, state, at = null, asks = null, go, testid, page = null, onOpen, onDelete = null }) {
  const lines = r.ingredients.filter((i) => !i.header && i.text.trim()).length, steps = r.directions.filter((d) => !d.header && d.text.trim()).length, title = r.title.trim() || 'Untitled recipe';
  let look = recipePicture(ctx, r, { cls: 'thumb' });
  if (!r.photo && page) { const img = h('img', { alt: '', draggable: 'false' }); look = h('span', { class: 'thumb card' }, img); ctx.drafts.url(page).then((u) => { if (u) img.src = u; }).catch(() => {}); }
  return h('div', { class: 'torn', 'data-testid': testid }, h('button', { type: 'button', class: 'kept-row', 'data-testid': 'unfinished-continue', 'aria-label': `${go}: ${title}`, onclick: onOpen }, look,
    h('span', { class: 'words' }, h('strong', null, title), h('small', null, !(lines + steps) ? 'No ingredients or steps yet' : !steps ? `${count(lines, 'ingredient')}, no steps yet` : !lines ? `${count(steps, 'step')}, no ingredients yet` : `${count(lines, 'ingredient')}, ${count(steps, 'step')}`), [state, at].filter(Boolean).map((t) => h('small', { class: 'soft' }, t)), asks ? h('small', { class: 'asks' }, asks) : null)),
    h('div', { class: 'begun-foot' }, inkLink(go, onOpen, { icon: 'Forward' }), onDelete ? h('button', { type: 'button', class: 'line-less', 'aria-label': `Delete ${title}`, 'data-testid': 'unfinished-delete', onclick: onDelete }, glyph('Trash', 20)) : null));
}

export function unfinishedScreen(params, ctx, nav) {
  const { drafts, editor, importSession: session, repo } = ctx, page = PaperPage({ title: 'Unfinished recipes', corner: 'sage_sprig', cornerWidth: 74, testid: 'unfinished', slot: 'page_16', onBack: () => nav.backOr(Routes.IMPORT) });
  const full = () => say('It can’t be opened right now. The phone may be full. Nothing was lost.', { ms: 6500 });
  let turn = 0;
  /** An import that waits comes first on the page for new recipes, so it moves to this list before another one is opened there. */
  const room = async () => { await session.makeRoom(); return !session.draft; };
  async function carryOn(d) {
    if (d.by !== 'review' && !d.recipeId) return nav.go(Routes.RESCUE, { draftId: d.id });
    const edit = d.recipeId && repo.recipe(d.recipeId) ? d.recipeId : null;
    if ((!edit && !(await room())) || !(await editor.takeUp(d, edit))) return full();
    nav.go(Routes.REVIEW, edit ? { edit } : {});
  }
  async function draw() {
    const mine = ++turn, list = await drafts.list(); if (mine !== turn) return;
    const e = editor.open && (hasWords(editor.open.recipe) || !R.sourceIsEmpty(editor.open.source)) ? editor.open : null, waits = session.draft && !editor.isOf(session.draft) ? session.draft : null;
    if (!list.length && !e && !waits) { const el = emptyPage('Nothing is waiting', 'When you put a recipe aside before it is finished, it is kept here together with its original.', painted('Bring in a recipe', () => nav.go(Routes.IMPORT), { icon: 'Plus' })); el.dataset.testid = 'unfinished-empty'; page.show(el); return; }
    const room4 = h('p', { class: 'soft small', 'data-testid': 'originals-usage' });
    page.show(
      e ? begun(ctx, { recipe: e.recipe, state: e.editId ? 'Changes that are not saved yet' : 'Still being written', at: upper(momentText(e.savedAt)), go: 'Carry on writing', testid: 'unfinished-open', page: pagesOf(e.source)[0],
        onOpen: async () => { if (!e.editId && waits && !(await room())) return full(); nav.go(Routes.REVIEW, e.editId ? { edit: e.editId } : {}); } }) : null,
      waits ? begun(ctx, { recipe: { ...waits.recipe, photo: session.photoFile ?? waits.recipe.photo ?? null }, state: 'Just brought in, not looked over yet', go: 'Look it over', testid: 'unfinished-waiting', onOpen: () => nav.go(Routes.REVIEW, {}) }) : null,
      list.map((d) => begun(ctx, { recipe: d.recipe, state: upper([FROM[d.source?.kind], d.recipeId ? 'changes to a saved recipe' : null].filter(Boolean).join(', ')), at: upper(momentText(d.updatedAt)), asks: R.openQuestions(d) ? `${count(R.openQuestions(d), 'question')} for the family` : null, go: 'Carry on', testid: 'unfinished-item',
        page: d.source?.kind === 'IMAGE' ? pagesOf(d.source)[0] : null, onOpen: () => carryOn(d),
        onDelete: async () => confirmDialog(`Delete “${d.recipe.title.trim() || 'Untitled recipe'}”?`, `The unfinished work is removed, and so is the stored copy of its original (${sizeText(await drafts.bytesOf(d.source))}) unless a saved recipe uses it. This cannot be undone.`, 'Delete', () => drafts.discard(d.id), true) })), room4);
    drafts.bytesUsed().then((n) => { room4.textContent = n ? `The pages, photos and PDFs your recipes came from take up ${sizeText(n)} on this phone. They go only when you remove them.` : ''; }).catch(() => {});
  }
  draw(); const un = drafts.subscribe(draw); page.destroy = () => { turn++; un(); };
  return page;
}

/** The original kept with a saved recipe, so it can be compared or corrected later. */
export function originalScreen(params, ctx, nav) {
  const id = params.id, { drafts, repo } = ctx, page = PaperPage({ title: repo.recipe(id)?.title.trim() || 'The original', testid: 'original', slot: 'page_17', onBack: () => nav.backOr(Routes.DETAIL, { id }) });
  let turn = 0;
  async function draw() {
    const mine = ++turn, o = await drafts.forRecipe(id); if (mine !== turn) return;
    if (!o || R.sourceIsEmpty(o.source)) { page.setActions([]); page.show(emptyPage('No original here', 'When a recipe comes from a website, a photo or a PDF, the page it came from is kept here with it.')); return; }
    const s = o.source, pages = pagesOf(s), pdf = (s.files ?? []).find((f) => /\.pdf$/i.test(f)), lines = R.sourceLines(s), asked = o.helpNotes ?? [], size = await drafts.bytesOf(s); if (mine !== turn) return;
    page.setActions(size ? [seal('Trash', 'Remove the stored copy', () => confirmDialog('Remove the stored original?', `The copy kept on this phone (${sizeText(size)}) is deleted for good. The recipe itself, its text and its web address are kept.`, 'Remove', async () => { try { await drafts.removeFiles(id); say('The stored copy is removed'); } catch (e) { console.error(e); say('It couldn’t be removed right now. Please try again.'); } }, true), { testid: 'original-remove' })] : []);
    let at = 0; const pic = pages.length ? zoomPicture({ alt: 'The original. Two fingers make it larger.', cls: 'whole', testid: 'original-image' }) : null, where = h('span', { class: 'grow' });
    const turnTo = async (by) => { at = (at + by + pages.length) % pages.length; where.textContent = pages.length > 1 ? `Page ${at + 1} of ${pages.length}` : 'Two fingers make it larger'; pic.show(await drafts.url(pages[at]).catch(() => null)); };
    page.show(h('p', { class: 'soft small' }, `${FROM[s.kind] ?? 'Kept with the recipe'}${s.capturedAt ? `, ${momentText(s.capturedAt)}` : ''}`),
      pic ? h('div', { class: 'original' }, pic.el, h('div', { class: 'peek-bar' }, where, pages.length > 1 ? [seal('ChevronLeft', 'Page before', () => turnTo(-1)), seal('Chevron', 'Next page', () => turnTo(1))] : null)) : null,
      s.url ? inkLink('Open the page on the web', () => openLink(s.url), { icon: 'Globe', testid: 'original-link' }) : null,
      pdf ? painted('Open the PDF', async () => { const b = await drafts.file(pdf); if (b) window.open(URL.createObjectURL(b), '_blank'); }, { tone: 'paper', icon: 'Folder', cls: 'wide' }) : null,
      asked.length ? h('section', null, heading('Questions for the family'), asked.map((n) => h('div', { class: `asked${n.resolved ? ' done' : ''}` }, h('span', { class: 'words' }, n.text), h('button', { type: 'button', class: 'line-less', 'aria-label': n.resolved ? 'Ask again' : 'Answered', onclick: () => drafts.updateHelp(id, (l) => l.map((x) => (x.id === n.id ? { ...x, resolved: !x.resolved } : x))) }, glyph(n.resolved ? 'Undo' : 'Check', 22))))) : null,
      lines.length ? h('section', null, heading('The words on it'), h('div', { class: 'torn original-words' }, lines.map((l) => h('p', null, l)))) : null, h('div', { class: 'page-end' }, artPiece('leaf', '', 'width:46px')));
    if (pic) turnTo(0);
  }
  draw(); const un = drafts.subscribe(draw); page.destroy = () => { turn++; un(); };
  return page;
}
