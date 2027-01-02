// The page a family keeps with a recipe: whose it was, the story, old photographs, the card it was written on, and what has happened around it since.
// Nothing here is asked for when an ordinary recipe is added. Port of ui/screens/FamilyScreen.kt.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, heading, handwritten, artPiece, glyph, seal, whileBusy, field } from '../ui/parts.js';
import { sheet, say, undoable, chip } from '../ui/widgets.js';
import { pickFile, live, whenPutAway } from '../ui/shared.js';
import { photoPrint, memoryRow, originalPrint, emptyPage, byHand } from './recipeparts.js';
import { FamilyStory, FamilyPhoto, Memory, familyIsEmpty } from '../engine/models.js';
import { byLine, dayText, memoriesByDate, withStory, withMemory } from '../engine/heritage.js';
import * as Planner from '../engine/planner.js';
import { keepWords } from '../data/unsaved.js';
import { emptySource } from '../engine/rescue.js';

const choosePhoto = (title, note, onFile) => sheet({ label: title, content: (close) => h('div', null, h('h2', { class: 'sheet-title' }, title), h('p', { class: 'sheet-note' }, note), h('div', { class: 'stack' },
  painted('Take a photo', async () => { close(false); const f = await pickFile({ accept: 'image/*', capture: 'environment' }); if (f) onFile(f); }, { icon: 'Camera' }),
  painted('Choose from your photos', async () => { close(false); const f = await pickFile({ accept: 'image/*' }); if (f) onFile(f); }, { icon: 'Picture', tone: 'paper' }))) });

/** The questions someone would ask at the kitchen table. All of them can be left empty; words typed here are kept if the sheet is swiped away. */
function storySheet(id, now, onSave) {
  const words = ({ from, since, place, occasion, story }) => ({ from, since, place, occasion, story }), kept = keepWords(`story:${id}`, words(now));
  sheet({ label: 'Its story', tall: true, content: (close) => {
    const root = h('div', { class: 'sheet-col' });
    const draw = () => { const v = kept.value, set = (k) => (x) => kept.set({ ...kept.value, [k]: x });
      mount(root, h('div', { class: 'sheet-scroll' }, h('h2', { class: 'sheet-title' }, 'Its story'), kept.continued ? h('div', { class: 'continued' }, h('span', null, 'Here is what you were writing.'), inkLink('Start over', () => { kept.startOver(); draw(); })) : h('p', { class: 'sheet-note' }, 'Answer what you know, in your own words. Leave the rest empty.'),
        field('Whose recipe is it?', v.from, set('from'), { testid: 'story-from', hint: 'Grandma Rose', words: true }), field('Since when?', v.since, set('since'), { testid: 'story-since', hint: 'around 1962' }), field('When is it made?', v.occasion, set('occasion'), { testid: 'story-occasion', hint: 'Every Christmas Eve' }),
        field('Where does it come from?', v.place, set('place'), { testid: 'story-place', hint: 'Her kitchen in Galway', words: true }), field('The story', v.story, set('story'), { testid: 'story-words', lines: 6, hint: 'She never measured the flour. I stood beside her with a cup and a pencil, and this is what I caught…' })),
      h('div', { class: 'pair', style: 'padding-top:10px' }, painted('Cancel', () => { kept.done(); close(false); }, { tone: 'paper' }), painted('Save', () => { const s = kept.value; kept.done(); close(false); onSave(Object.fromEntries(Object.entries(s).map(([k, x]) => [k, x.trim()]))); }, { testid: 'story-save' }))); };
    draw(); return root;
  } });
}

/** A few words and perhaps a photo about one time it was made. */
export function memorySheet(ctx, { existing = null, onSave, onDelete = null }) {
  const today = Planner.today(), kept = keepWords(`memory:${existing?.id ?? 'new'}`, existing ?? Memory({ id: '', date: today }));
  sheet({ label: existing ? 'This memory' : 'Keep a memory', content: (close) => {
    const root = h('div'), problem = h('p', { class: 'form-error', 'aria-live': 'polite' });
    const set = (x) => { kept.set({ ...kept.value, ...x }); problem.textContent = ''; };
    async function photo(capture) { const f = await pickFile({ accept: 'image/*', capture }); if (!f) return; const n = await ctx.photos.saveBlob(f); if (n) { set({ photo: n }); draw(); } else problem.textContent = 'That photo couldn’t be used.'; }
    const date = h('input', { type: 'date', class: 'field date-field', max: today, 'aria-label': 'The day it happened', onchange: (e) => { if (e.target.value) { set({ date: e.target.value }); draw(); } } });
    function draw() { const m = kept.value, other = m.date && m.date !== today;
      mount(root, h('h2', { class: 'sheet-title' }, existing ? 'This memory' : 'Keep a memory'),
        m.photo ? h('div', { class: 'one-print' }, photoPrint(ctx, m.photo, { alt: 'Photo for this memory' }), seal('Close', 'Remove the photo', () => { set({ photo: null }); draw(); })) : h('div', { class: 'pair' }, painted('Take a photo', () => photo('environment'), { tone: 'paper', icon: 'Camera' }), painted('Your photos', () => photo(null), { tone: 'paper', icon: 'Picture' })),
        field('What happened?', m.text, (x) => set({ text: x }), { testid: 'memory-text', lines: 3, hint: 'Everyone came for Mum’s 70th. Not a crumb left.' }), h('div', { class: 'lbl' }, 'When?'),
        h('div', { class: 'chips' }, chip('Today', m.date === today, () => { set({ date: today }); draw(); }), h('span', { class: 'date-chip' }, chip(other ? dayText(m.date, today) : 'Another day', other, () => { try { date.showPicker(); } catch { date.focus(); } }, { 'data-testid': 'memory-date' }), date), chip('Nobody remembers', !m.date, () => { set({ date: '' }); draw(); })),
        field('Who remembers it?', m.by, (x) => set({ by: x }), { testid: 'memory-by', hint: 'Your name', words: true }), problem,
        h('div', { class: 'pair', style: 'margin-top:14px' }, onDelete ? painted('Remove', () => { kept.done(); close(false); onDelete(); }, { tone: 'paper', testid: 'memory-delete' }) : painted('Cancel', () => { kept.done(); close(false); }, { tone: 'paper' }),
          painted('Save', () => { const v = kept.value; if (!v.text.trim() && !v.photo) { problem.textContent = 'Write a few words or add a photo first.'; return; } kept.done(); close(false); onSave(Memory({ ...v, id: v.id || undefined, text: v.text.trim(), by: v.by.trim() })); }, { testid: 'memory-save' }))); }
    draw(); return root;
  } });
}

/** One photograph at a time on a dark table, with room underneath to write who is in it. */
function photoViewer(ctx, photos, first, { onCaption, onRemove }) {
  let at = Math.max(0, photos.findIndex((p) => p.file === first)), words = photos[at].caption, timer = null;
  const wrap = h('div', { class: 'viewer pp-light', role: 'dialog', 'aria-modal': 'true', 'aria-label': 'Family photo', 'data-testid': 'photo-viewer' });
  const keep = () => { clearTimeout(timer); const p = photos[at]; if (p && words.trim() !== p.caption) { p.caption = words.trim(); onCaption(p.file, p.caption); } };
  const stay = whenPutAway(() => keep()), close = () => { keep(); stay(); wrap.remove(); };
  const go = (d) => { keep(); at = Math.min(photos.length - 1, Math.max(0, at + d)); words = photos[at].caption; draw(); };
  let sx = null;
  function draw() { const p = photos[at], img = h('div', { class: 'viewer-photo' });
    ctx.photos.url(p.file).then((u) => { if (u) img.append(h('img', { src: u, alt: p.caption || 'Family photo', draggable: 'false' })); });
    img.addEventListener('touchstart', (e) => { sx = e.touches.length === 1 ? e.touches[0].clientX : null; }, { passive: true }); img.addEventListener('touchend', (e) => { if (sx == null) return; const d = e.changedTouches[0].clientX - sx; sx = null; if (Math.abs(d) > 60 && photos.length > 1) go(d < 0 ? 1 : -1); });
    mount(wrap, h('div', { class: 'viewer-head' }, seal('Back', 'Close the photo', close, { testid: 'viewer-close' }), h('span', null, photos.length > 1 ? `${at + 1} of ${photos.length}` : ''), photos.length > 1 ? seal('ChevronLeft', 'The photo before', () => go(-1)) : null, photos.length > 1 ? seal('Chevron', 'The next photo', () => go(1)) : null, seal('Trash', 'Remove this photo', () => { stay(); wrap.remove(); onRemove(p); }, { testid: 'viewer-remove' })),
      img, h('div', { class: 'torn viewer-words' }, field('Who is this, and when?', words, (x) => { words = x; clearTimeout(timer); timer = setTimeout(keep, 700); }, { testid: 'photo-caption', lines: 2, hint: 'Rose and Billy, Galway, 1962' }), onFridge(p.file))); }
  /** The photograph a family wants to see in its kitchen every day. */
  function onFridge(file) { const { prefs } = ctx, up = prefs.fridgePhoto && prefs.fridgePinned === file, link = inkLink(up ? 'On the fridge. Take it down' : 'Put it on the fridge', () => { prefs.fridgePinned = up ? '' : file; if (!up) prefs.setFridgePhoto(true); link.replaceWith(onFridge(file)); }, { icon: up ? 'Check' : 'Pin', testid: 'photo-fridge' }); return link; }
  draw(); document.getElementById('app').append(wrap);
}

export function familyScreen(params, ctx, nav) {
  const id = params.id, { repo } = ctx; let original = null;
  const page = PaperPage({ title: '', corner: 'blossom_corner', cornerWidth: 172, testid: 'family-page', onBack: () => nav.backOr(Routes.DETAIL, { id }) });
  page.head.querySelector('.pp-title').classList.add('hidden-title');
  const change = (f) => repo.editRecipe(id, (r) => withStory(r, f));
  const invite = (icon, title, note, onclick, testid) => h('button', { type: 'button', class: 'invite', onclick, 'data-testid': testid }, glyph(icon, 26), h('span', null, h('strong', null, title), h('small', null, note)));
  const askPhoto = () => choosePhoto('Add a family photo', 'The people, the kitchen, the table. You can write who is in it next.', async (f) => { const n = await ctx.photos.saveBlob(f); if (!n) { say('That photo couldn’t be used.'); return; } await change((s) => ({ ...s, photos: [...s.photos, FamilyPhoto({ file: n })] })); view(n); });
  const askCard = () => choosePhoto('Keep the handwritten card', 'Lay it flat in good light. The picture is stored exactly as you take it.', async (f) => {
    try { const name = await ctx.drafts.saveFile(f, /png/i.test(f.type) ? 'png' : 'jpg'), was = original?.source ?? emptySource(), source = { ...was, kind: 'IMAGE', files: [...(was.files ?? []), name], capturedAt: was.capturedAt || Date.now() };
      await ctx.drafts.link(id, source, original?.helpNotes ?? []); await load(); say('The card is kept with this recipe, exactly as you photographed it.'); } catch (e) { console.error(e); say('That picture couldn’t be kept with this recipe.'); } });
  const writeStory = () => storySheet(id, FamilyStory(repo.recipe(id)?.family), (s) => change((f) => ({ ...f, ...s })));
  const newMemory = () => memorySheet(ctx, { onSave: (m) => repo.editRecipe(id, (r) => withMemory(r, m)) });
  const editMemory = (m) => memorySheet(ctx, { existing: m, onSave: (x) => repo.editRecipe(id, (r) => withStory(r, (f) => ({ ...f, memories: f.memories.map((y) => (y.id === x.id ? x : y)) }))),
    onDelete: () => { change((f) => ({ ...f, memories: f.memories.filter((x) => x.id !== m.id) })); undoable('Memory removed', () => repo.editRecipe(id, (r) => withMemory(r, m))); } });
  const view = (name) => { const photos = FamilyStory(repo.recipe(id)?.family).photos.map((p) => ({ ...p })); if (photos.some((p) => p.file === name)) photoViewer(ctx, photos, name, {
    onCaption: (file, caption) => change((f) => ({ ...f, photos: f.photos.map((p) => (p.file === file ? { ...p, caption } : p)) })),
    onRemove: (p) => { const at = photos.findIndex((x) => x.file === p.file); change((f) => ({ ...f, photos: f.photos.filter((x) => x.file !== p.file) })); undoable('Photo removed', () => change((f) => { const l = f.photos.filter((x) => x.file !== p.file); l.splice(Math.min(at, l.length), 0, { file: p.file, caption: p.caption }); return { ...f, photos: l }; })); } }); };

  function render() {
    const r = repo.recipe(id);
    if (!r) { page.show(emptyPage('This recipe is no longer in your collection.', 'If it was deleted here, it still waits under Recently deleted.')); return; }
    const f = FamilyStory(r.family), src = original?.source, card = src?.kind === 'IMAGE' && src.files?.length ? src : null, canKeepCard = !src || !(src.files?.length || src.text?.trim()) || src.kind === 'IMAGE';
    page.el.setAttribute('aria-label', `The story of ${r.title}`);
    const head = h('header', { class: 'family-head' }, h('p', { class: 'story soft' }, 'The story of'), h('h2', { class: 'r-title' + (r.title.length > 32 ? ' long' : ''), style: 'margin-top:0' }, r.title.trim() || 'this recipe'));
    if (familyIsEmpty(f) && !card) { page.show(head, h('div', { class: 'empty-page' }, artPiece('kitchen_cat', '', 'width:230px'), h('h2', null, 'Every recipe came from someone.'), h('p', { class: 'story' }, 'Write down who taught it to you and when it’s made, while someone still remembers. Everything is optional, and it stays on this phone until you choose to share it.'),
      h('div', { class: 'stack' }, painted('Write its story', writeStory, { icon: 'Quill', testid: 'story-write' }), painted('Add a family photo', askPhoto, { icon: 'Picture', tone: 'paper', testid: 'story-photo' }), canKeepCard ? painted('Keep the handwritten card', askCard, { icon: 'Card', tone: 'paper', testid: 'story-card-add' }) : null))); return; }
    const about = [['Calendar', f.occasion], ['Pin', f.place]].filter(([, x]) => x.trim());
    page.show(head, byLine(f) ? handwritten(byHand(f), { cls: 'who' }) : null, about.length ? h('div', { class: 'about' }, about.map(([icon, x]) => h('span', { class: 'story' }, glyph(icon, 20), x))) : null,
      f.photos.length ? h('div', null, h('div', { class: 'wall' + (f.photos.length === 1 ? ' one' : ''), 'data-testid': 'photo-wall' }, f.photos.map((p, i) => photoPrint(ctx, p.file, { caption: p.caption, turn: [0, 3].includes(i % 4) ? 'left' : 'right', testid: `family-photo:${i}`, onclick: () => view(p.file) }))), h('div', { style: 'text-align:center' }, inkLink('Add another photo', askPhoto, { icon: 'Plus', testid: 'story-photo' })))
        : invite('Picture', 'Add a family photo', 'The people behind it, or the table it was served at.', askPhoto, 'story-photo'),
      f.story.trim() ? h('p', { class: 'story told' + (/^\p{L}/u.test(f.story.trim()) ? ' initial' : ''), 'data-testid': 'story-text' }, f.story.trim()) : null, painted(!f.story.trim() && !f.from.trim() ? 'Write its story' : 'Edit the story', writeStory, { tone: 'paper', icon: 'Quill', testid: 'story-write', cls: 'edit-story' }),
      card || canKeepCard ? h('section', null, heading('In their own hand', { action: card ? inkLink('Add', askCard, { icon: 'Plus', testid: 'story-card-add' }) : null }), card ? h('div', { class: 'card-shown' }, originalPrint(ctx, card, { testid: 'story-card', onclick: () => nav.go(Routes.ORIGINAL, { id }) }), h('p', { class: 'soft small' }, card.files.length > 1 ? `${card.files.length} pictures, kept exactly as photographed. Tap to look closely.` : 'Kept exactly as photographed. Tap to look closely.'))
        : invite('Card', 'Keep the handwritten card', 'Photograph the card or the page. The recipe can be typed or read later; the handwriting is kept as it is.', askCard, 'story-card-add')) : null,
      h('section', null, heading('Memories', { action: f.memories.length ? inkLink('Add', newMemory, { icon: 'Plus', testid: 'memory-add' }) : null }), f.memories.length ? memoriesByDate(f).map((m) => memoryRow(ctx, m, () => editMemory(m))) : invite('HeartFull', 'Add the first memory', 'The day it was made, who was there, what went wrong.', newMemory, 'memory-add')));
  }
  async function load() { original = await ctx.drafts.forRecipe(id).catch(() => null); render(); }
  render(); load();
  page.destroy = live(ctx, page.el, render);
  return page;
}
