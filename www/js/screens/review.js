// Review and save (or edit an existing recipe). One open page that scrolls as a whole, laid out like the saved-recipe page: photo, title,
// Prep/Cook/Total tiles, Servings with − and +, full-width ingredient cards and numbered step cards. Save Recipe is pinned at the bottom.
// No artwork is needed; the named slots (data-art-slot) are where optional replaceable art can go (docs/VISUAL_ASSET_SPEC.md).
import { h, mount } from '../ui/dom.js';
import { ScrollPage } from '../ui/page.js';
import { tidyAmounts } from '../engine/quantity.js';
import { Routes } from '../ui/nav.js';
import { bigButton, chip, sheet, dialog, confirmDialog, say, undoable, photoImg, EditRow, rowsEditorSheet } from '../ui/widgets.js';
import { Recipe, Ingredient, Direction, Severity, Confidence } from '../engine/models.js';
import { timerSeconds } from '../engine/durations.js';
import { pickFile } from '../ui/shared.js';
import { addCategorySheet } from './categoryparts.js';

const intOrNull = (s) => (/^\s*-?\d+\s*$/.test(s) ? parseInt(s, 10) : null);

export function reviewScreen(params, ctx, nav) {
  const editId = params.edit || null;
  let s, originalPhoto = null, saved = false;
  const rowsOf = (list) => list.map((x) => ({ id: x.id, text: x.text, header: x.header }));
  function fromRecipe(r, w, conf, cands) {
    if (editId) originalPhoto = r.photo;
    return { title: r.title, description: r.description, notes: r.notes, cuisine: r.cuisine ?? '', sourceText: r.sourceUrl ?? r.sourceName ?? '', sourceUrl: r.sourceUrl, photo: r.photo,
      ingredients: rowsOf(r.ingredients), directions: rowsOf(r.directions), prep: r.prepMinutes?.toString() ?? '', cook: r.cookMinutes?.toString() ?? '', total: r.totalMinutes?.toString() ?? '', servings: r.servings?.toString() ?? '',
      categories: new Set(r.categoryIds), rawSource: r.rawSource, warnings: w, confidence: conf, candidates: cands, candidateIndex: 0, showErrors: false, editingId: editId ? r.id : null,
      favorite: r.favorite, rating: r.rating ?? null, dirty: false, timers: new Map(r.directions.map((d) => [d.id, d.timerSeconds])), createdAt: r.createdAt };
  }
  if (editId) { const r = ctx.repo.getRecipe(editId); if (r) s = fromRecipe(r, [], null, []); }
  else if (ctx.importSession.draft) { const d = ctx.importSession.draft; s = { ...fromRecipe(d.recipe, d.warnings, d.confidence, d.imageCandidates), photo: ctx.importSession.photoFile, dirty: true }; }
  s ||= { ...fromRecipe(Recipe(), [], null, []), editingId: null };
  if (!s.ingredients.length) s.ingredients = [EditRow('')];
  if (!s.directions.length) s.directions = [EditRow('')];
  const edit = (f) => { s = { ...f(s), dirty: true }; };

  const problems = () => {
    const out = [];
    if (!s.title.trim()) out.push('Add a title.');
    if (!s.ingredients.some((i) => i.text.trim() && !i.header) && !s.directions.some((d) => d.text.trim() && !d.header)) out.push('Add at least one ingredient or direction.');
    if (s.prep.trim() && intOrNull(s.prep) == null) out.push('Prep time must be a number of minutes.');
    if (s.cook.trim() && intOrNull(s.cook) == null) out.push('Cook time must be a number of minutes.');
    if (s.total.trim() && intOrNull(s.total) == null) out.push('Total time must be a number of minutes.');
    if (s.servings.trim() && intOrNull(s.servings) == null) out.push('Servings must be a number.');
    return out;
  };
  function buildRecipe() {
    const src = s.sourceText.trim();
    const isUrl = /^https?:\/\//i.test(src);
    const url = isUrl ? src : (s.sourceUrl && s.sourceUrl.trim() && src && !isUrl && !s.sourceUrl.toLowerCase().includes(src.toLowerCase()) ? s.sourceUrl : null);
    let name = null;
    if (isUrl) { try { name = new URL(src).host.replace(/^www\./, '') || null; } catch { name = null; } } else name = src || null;
    return Recipe({ ...(s.editingId ? { id: s.editingId } : {}), title: s.title.trim(), description: s.description.trim(), notes: s.notes.trim(), photo: s.photo,
      sourceUrl: url ?? (isUrl ? src : s.sourceUrl), sourceName: name, cuisine: s.cuisine.trim() || null,
      prepMinutes: intOrNull(s.prep), cookMinutes: intOrNull(s.cook), totalMinutes: intOrNull(s.total), servings: intOrNull(s.servings),
      ingredients: s.ingredients.filter((i) => i.text.trim()).map((i) => Ingredient({ id: i.id, text: i.text.trim(), header: i.header })),
      directions: s.directions.filter((d) => d.text.trim()).map((d) => Direction({ id: d.id, text: d.text.trim(), header: d.header, timerSeconds: d.header ? null : (s.timers.get(d.id) ?? timerSeconds(d.text)) })),
      categoryIds: [...s.categories], favorite: s.favorite, rating: s.rating ?? null, rawSource: s.rawSource, createdAt: s.createdAt });
  }
  async function save(r) {
    const savedR = await ctx.repo.saveRecipe(r);
    if (originalPhoto && originalPhoto !== savedR.photo) await ctx.photos.delete(originalPhoto);
    const imp = ctx.importSession.draft; if (!editId && imp?.source && ctx.drafts) { try { await ctx.drafts.link(savedR.id, imp.source, []); } catch { /* the recipe is saved either way */ } }
    ctx.importSession.clear(); saved = true;
    nav.goPopUpTo(Routes.DETAIL, { id: savedR.id }, Routes.HUB);
    say('Saved to your collection');
  }
  async function trySave() {
    const p = problems();
    if (p.length) { s = { ...s, showErrors: true }; renderErrors(); say(p[0]); return; }
    const r = buildRecipe();
    const dup = !s.editingId ? ctx.repo.recipes().find((x) => (r.sourceUrl != null && x.sourceUrl === r.sourceUrl) || x.title.toLowerCase() === r.title.toLowerCase()) : null;
    if (dup) dialog({ title: 'You may already have this', text: `“${dup.title}” is already in your collection. Save this as a separate recipe, or keep the one you have?`, confirm: 'Save as new', cancel: 'Open existing', onConfirm: () => save(buildRecipe()), onCancel: () => nav.go(Routes.DETAIL, { id: dup.id }) });
    else save(r);
  }
  const leave = () => { if (s.dirty && !saved) confirmDialog('Leave without saving?', "Your changes to this recipe haven't been saved.", 'Discard', () => { if (!editId) ctx.importSession.clear(); nav.back(); }, true); else nav.back(); };

  const warn = (...fields) => s.warnings.filter((w) => fields.includes(w.field) && (w.severity !== Severity.INFO || ['photo', 'servings', 'times', 'source'].includes(w.field))).map((w) => w.message);
  const page = ScrollPage({ title: editId ? 'Edit recipe' : 'Review and save', slot: 'page_07', testid: 'review', onBack: leave });
  const art = { el: page.el, destroy: null, leave };

  const badge = (label, messages) => (!messages.length ? null : h('button', { type: 'button', 'aria-label': `Needs a look: ${label}`, 'data-testid': `warn:${label}`, class: 'sp-mini',
    onclick: () => dialog({ title: `Check: ${label}`, content: h('div', null, messages.map((m) => h('p', null, `• ${m}`))), confirm: 'OK', noCancel: true }) },
    h('span', { style: 'width:28px;height:28px;border-radius:50%;background:#FFE08A;border:2px solid #8A5A00;color:#5A3A00;font-weight:800;display:inline-flex;align-items:center;justify-content:center' }, '!')));

  // ---- photo, title, source ----
  const photoBox = h('div', { 'data-art-slot': 'photo' });
  function drawPhoto() {
    mount(photoBox, s.photo ? (() => { const p = photoImg(ctx.photos, s.photo, { fallback: s.title, alt: 'Recipe photo. Tap to change.', cls: 'sp-photo' }); p.setAttribute('role', 'button'); p.style.cursor = 'pointer'; p.dataset.art = 'photo'; p.addEventListener('click', photoMenu); return p; })()
      : bigButton('Add a photo', photoMenu, { primary: false, testid: 'review-photo' }), badge('photo', warn('photo')));
  }
  const title = h('input', { type: 'text', value: s.title, 'data-testid': 'title-field', 'aria-label': 'Recipe title', placeholder: 'Recipe title', autocapitalize: 'words', enterkeyhint: 'next', class: 'field',
    style: 'font-family:var(--display);font-weight:700;font-size:calc(26px * var(--ts));color:var(--ink);flex:1', oninput: (e) => { edit((x) => ({ ...x, title: e.target.value })); if (s.showErrors) renderErrors(); } });
  const source = h('input', { type: 'url', value: s.sourceText, 'data-testid': 'source-field', 'aria-label': 'Source', placeholder: 'Source (website or cookbook)', autocapitalize: 'none', enterkeyhint: 'next', class: 'field',
    oninput: (e) => edit((x) => ({ ...x, sourceText: e.target.value })) });
  function renderErrors() { const bad = s.showErrors && !s.title.trim(); title.style.borderColor = bad ? 'var(--error)' : ''; title.placeholder = bad ? 'Title needed' : 'Recipe title'; }
  const cats = h('div', { class: 'chips', 'data-testid': 'review-categories', style: 'flex-wrap:wrap;gap:6px' });
  function drawCats() {
    mount(cats, ctx.repo.categories().filter((c) => c.enabled || s.categories.has(c.id)).map((c) => chip(c.name, s.categories.has(c.id), () => { edit((x) => { const set = new Set(x.categories); set.has(c.id) ? set.delete(c.id) : set.add(c.id); return { ...x, categories: set }; }); drawCats(); })),
      bigButton('+ Category', () => addCategorySheet(ctx, s.categories, (cid, on) => { edit((x) => { const c = new Set(x.categories); on ? c.add(cid) : c.delete(cid); return { ...x, categories: c }; }); drawCats(); }), { primary: false }));
  }

  // ---- times and servings ----
  const numField = (label, key, tid) => h('label', { class: 'sp-line', style: 'flex-direction:column;align-items:center;text-align:center;min-height:0;flex:1' }, h('span', { style: 'font-size:13px;opacity:.7' }, label),
    h('input', { type: 'text', inputmode: 'numeric', 'data-testid': tid, value: s[key], 'aria-label': `${label} in minutes`, placeholder: '—', style: 'width:100%;text-align:center;border:0;background:transparent;font:inherit;font-weight:700;color:var(--ink)',
      oninput: (e) => { e.target.value = e.target.value.replace(/\D/g, '').slice(0, 4); edit((x) => ({ ...x, [key]: e.target.value })); } }), h('span', { style: 'font-size:12px;opacity:.6' }, 'min'));
  const servVal = h('strong', { 'aria-live': 'polite', 'data-testid': 'servings-value', style: 'min-width:2ch;text-align:center;font-size:22px' });
  const stepServ = (d) => { const n = Math.min(99, Math.max(1, (intOrNull(s.servings) ?? 4) + d)); edit((x) => ({ ...x, servings: String(n) })); drawServ(); };
  function drawServ() { servVal.textContent = s.servings.trim() ? s.servings : '—'; servVal.setAttribute('aria-label', `Servings: ${s.servings || 'not set'}`); }

  // ---- rows: full-width cards, text edits in place, ⋯ ▲ ▼ at the end of each ----
  function rowList(key, numbered, hint, tag) {
    const list = h('div', { class: 'sp-sec', 'data-testid': tag });
    let focusId = null, focusCaret = 0;
    const set = (rows) => { edit((x) => ({ ...x, [key]: rows })); render(); };
    const mv = (i, to) => { const r = [...s[key]]; if (to < 0 || to >= r.length) return; const [x] = r.splice(i, 1); r.splice(to, 0, x); set(r); };
    const remove = (row, i) => { const before = s[key]; set(before.length === 1 ? [EditRow('')] : before.filter((r) => r.id !== row.id)); undoable('Line deleted', () => set(before)); };
    const menu = (row, i) => sheet({ label: 'Line options', content: (close) => h('div', { style: 'display:flex;flex-direction:column;gap:8px' }, h('h2', { class: 'sheet-title' }, 'This line'),
      bigButton(row.header ? 'Make it a normal line' : 'Make it a section heading', () => { close(false); set(s[key].map((r) => (r.id === row.id ? { ...r, header: !r.header } : r))); }, { primary: false }),
      bigButton('Add a line below', () => { close(false); const nr = EditRow(''); focusId = nr.id; focusCaret = 0; const r = [...s[key]]; r.splice(i + 1, 0, nr); set(r); }, { primary: false }),
      bigButton('Delete this line', () => { close(false); remove(row, i); }, { primary: false, testid: `${tag}:delete` })) });
    function render() {
      let n = 0;
      mount(list, s[key].map((row, i) => {
        const num = row.header ? 0 : ++n;
        const ta = h('textarea', { class: 'sp-edit', rows: 1, value: row.text, placeholder: row.header ? 'Section heading' : hint, enterkeyhint: 'enter', 'data-row': String(i),
          'aria-label': (numbered ? `Step ${num}` : `Ingredient ${num}`) + (row.header ? ', section title' : ''), style: row.header ? 'font-weight:700;color:var(--forest)' : '' });
        ta.value = row.text;
        const fit = () => { ta.style.height = 'auto'; ta.style.height = `${ta.scrollHeight}px`; };
        ta.addEventListener('input', () => { fit(); s.dirty = true; s[key] = s[key].map((r) => (r.id === row.id ? { ...r, text: ta.value.replace(/\n/g, ' ') } : r)); });
        ta.addEventListener('blur', () => { if (row.header) return; const t = tidyAmounts(ta.value.trim()); if (t !== ta.value.trim()) { ta.value = t; s[key] = s[key].map((r) => (r.id === row.id ? { ...r, text: t } : r)); fit(); } });
        ta.addEventListener('keydown', (e) => {
          if (e.isComposing) return;
          const cur = s[key][i];
          if (e.key === 'Enter' && !e.shiftKey) {
            // Enter anywhere splits the line at the cursor: the rest becomes a new line below
            e.preventDefault();
            const v = ta.value, a = ta.selectionStart, b = ta.selectionEnd;
            const nr = EditRow(v.slice(b).trim()); const r = [...s[key]]; r[i] = { ...cur, text: v.slice(0, a).trim() }; r.splice(i + 1, 0, nr);
            focusId = nr.id; focusCaret = 0; set(r);
          } else if (e.key === 'Backspace' && ta.selectionStart === 0 && ta.selectionEnd === 0 && i > 0 && !cur.header && !s[key][i - 1].header) {
            // Backspace at the very start joins this line onto the one above (headings and the first line are left alone)
            e.preventDefault();
            const prev = s[key][i - 1], c = ta.value.trim(), sep = !prev.text || !c || /[\s-]$/.test(prev.text) ? '' : ' ';
            const before = s[key], r = [...before]; r[i - 1] = { ...prev, text: prev.text + sep + c }; r.splice(i, 1);
            focusId = prev.id; focusCaret = prev.text.length + sep.length; set(r); undoable('Joined with the line above', () => set(before));
          }
        });
        const mini = (label, glyph, fn, dis = false) => h('button', { type: 'button', class: 'sp-mini', 'aria-label': label, disabled: dis, onclick: fn }, glyph);
        const el = h('div', { class: 'sp-line' + (row.header ? ' header' : ''), 'data-testid': `${tag}:row:${i}`, 'data-id': row.id, style: 'align-items:center' },
          numbered && !row.header ? h('div', { style: 'width:32px;height:32px;flex:none;border-radius:50%;background:var(--forest);color:var(--cream);font-size:15px;font-weight:700;display:flex;align-items:center;justify-content:center' }, String(num)) : null,
          ta, mini(`Options for ${numbered ? 'step' : 'ingredient'} ${num || i + 1}`, '⋯', () => menu(row, i)), mini('Move up', '▲', () => mv(i, i - 1), i === 0), mini('Move down', '▼', () => mv(i, i + 1), i === s[key].length - 1));
        requestAnimationFrame(fit);
        return el;
      }));
      if (focusId) { const i = s[key].findIndex((r) => r.id === focusId); focusId = null; const t = list.querySelectorAll('textarea')[i]; t?.focus(); t?.setSelectionRange(focusCaret, focusCaret); t?.scrollIntoView({ block: 'nearest' }); focusCaret = 0; }
    }
    return { el: list, render, addRow: () => { const nr = EditRow(''); focusId = nr.id; focusCaret = 0; set([...s[key], nr]); } };
  }
  const ing = rowList('ingredients', false, 'Ingredient, e.g. 2 cups flour', 'ing-rows');
  const dir = rowList('directions', true, 'Describe this step', 'dir-rows');
  const bulk = (key, label, hint, numbered, lst) => () => rowsEditorSheet({ title: label, initial: s[key], hint, numbered, allowHeaders: true, onSave: (r) => { edit((x) => ({ ...x, [key]: key === 'ingredients' ? r.map((i) => (i.header ? i : { ...i, text: tidyAmounts(i.text) })) : r })); lst.render(); } });
  const sectionHead = (label, tag, onEdit, ...extra) => h('div', { style: 'display:flex;align-items:center;justify-content:space-between' }, h('button', { class: 'sp-h2', type: 'button', style: 'text-align:left;background:none;border:0;padding:0;min-height:44px', 'data-art': tag, onclick: onEdit }, `${label} ✎`), ...extra);

  // ---- details ----
  const txt = (label, key, extra = {}, tag = 'input', tid = null) => h('label', { style: 'display:block' }, h('span', { class: 'lbl' }, label), h(tag, { class: 'field', value: s[key] ?? '', 'aria-label': label, 'data-testid': tid, ...extra,
    oninput: (e) => edit((x) => ({ ...x, [key]: key === 'sourceUrl' ? (e.target.value || null) : e.target.value })) }));
  const infos = s.warnings.filter((w) => w.severity === Severity.INFO);

  // The picture that was imported (a photo or a PDF page), kept open above the lines while they are corrected. Tap it to make it bigger.
  const importedSource = !editId ? ctx.importSession.draft?.source : null;
  const originalName = importedSource && ctx.drafts ? (importedSource.kind === 'IMAGE' || importedSource.kind === 'TEXT' ? importedSource.files?.[0] || importedSource.cleaned?.[0] : importedSource.kind === 'PDF' ? importedSource.cleaned?.[0] : null) : null;
  const originalBox = (() => {
    if (!originalName) return null;
    let big = false;
    const img = h('img', { alt: 'The picture you imported', 'data-testid': 'original-picture', style: 'display:block;width:100%;max-height:34vh;object-fit:contain;border-radius:10px;background:#fff;border:1px solid var(--outline, #cfc4ae)' });
    const wrap = h('div', { style: 'position:sticky;top:0;z-index:5;padding:6px 0;background:var(--cream, #f6f1e4);display:none' }, img);
    img.addEventListener('click', () => { big = !big; img.style.maxHeight = big ? '75vh' : '34vh'; });
    const btn = bigButton('Show the picture I imported', async () => {
      const open = wrap.style.display === 'none';
      if (open && !img.src) { try { const u = await ctx.drafts.url(originalName); if (u) img.src = u; } catch { /* the lines can still be edited */ } }
      if (open && !img.src) { say('The original picture is not available.'); return; }
      wrap.style.display = open ? 'block' : 'none'; btn.textContent = open ? 'Hide the picture' : 'Show the picture I imported';
    }, { primary: false, testid: 'show-original' });
    return h('div', null, btn, wrap);
  })();

  mount(page.body,
    photoBox,
    originalBox,
    h('div', { style: 'display:flex;align-items:center;gap:6px' }, title, badge('title', warn('title'))),
    source, cats,
    h('div', { class: 'sheet-row', 'data-art-slot': 'times' }, numField('Prep', 'prep', 'prep-field'), numField('Cook', 'cook', 'cook-field'), numField('Total', 'total', 'total-field')),
    h('div', { class: 'sp-line', style: 'justify-content:space-between;align-items:center' }, h('strong', null, 'Servings'),
      h('div', { style: 'display:flex;align-items:center;gap:6px' }, h('button', { type: 'button', class: 'sp-mini', 'aria-label': 'Fewer servings', onclick: () => stepServ(-1) }, '−'), servVal,
        h('button', { type: 'button', class: 'sp-mini', 'aria-label': 'More servings', onclick: () => stepServ(1) }, '+'), badge('servings', warn('servings', 'times')))),
    h('section', { class: 'sp-sec', 'data-art-slot': 'ingredients' }, sectionHead('Ingredients', 'ingredients_head', bulk('ingredients', 'Ingredients', 'e.g. 1½ cups flour', false, ing), badge('ingredients', warn('ingredients'))), ing.el,
      bigButton('+ Add ingredient', () => ing.addRow(), { primary: false, testid: 'add-ingredient' })),
    h('section', { class: 'sp-sec', 'data-art-slot': 'directions' }, sectionHead('Directions', 'directions_head', bulk('directions', 'Directions', 'Describe this step', true, dir), badge('directions', warn('directions'))), dir.el,
      bigButton('+ Add step', () => dir.addRow(), { primary: false, testid: 'add-direction' })),
    h('section', { class: 'sp-sec' }, h('h2', { class: 'sp-h2' }, 'Details'), txt('Cuisine', 'cuisine'), txt('Original link', 'sourceUrl', { type: 'url' }),
      txt('Description', 'description', { style: 'min-height:90px' }, 'textarea'), txt('Notes and substitutions', 'notes', { style: 'min-height:90px' }, 'textarea', 'notes-field'),
      s.rawSource != null ? h('p', { class: 'sheet-note' }, 'The original imported text is kept with this recipe so you can fix mistakes later.') : null,
      infos.length ? h('div', null, h('h3', null, 'Import notes'), infos.map((w) => h('p', { class: 'sheet-note' }, `• ${w.message}`))) : null));
  // Save Recipe stays on screen while the page scrolls
  page.el.append(h('div', { class: 'sp-bar', style: 'position:static;padding:8px 16px calc(8px + env(safe-area-inset-bottom));flex:none;border-top:1px solid var(--outline, #cfc4ae)' }, (() => { const b = bigButton('Save Recipe', () => trySave(), { testid: 'save-recipe' }); b.dataset.art = 'save'; return b; })()));

  function photoMenu() {
    const sourcePhotos = (ctx.importSession.photos?.candidates || []).filter((c) => c.blob);
    sheet({ label: 'Recipe photo', content: (close) => h('div', { style: 'display:flex;flex-direction:column;gap:8px' }, h('h2', { class: 'sheet-title' }, 'Recipe photo'),
      ...sourcePhotos.map((c) => bigButton(`Use ${c.label.toLowerCase()}`, async () => { close(false); const n = await ctx.photos.saveBlob(c.blob); if (n) { edit((x) => ({ ...x, photo: n })); drawPhoto(); } else say("That picture couldn't be used."); }, { primary: false })),
      bigButton('Choose from photo library', async () => { close(false); const f = await pickFile({ accept: 'image/*' }); if (f) { const n = await ctx.photos.saveBlob(f); if (n) { edit((x) => ({ ...x, photo: n })); drawPhoto(); } else say("That photo couldn't be used."); } }),
      bigButton('Take a photo', async () => { close(false); const f = await pickFile({ accept: 'image/*', capture: 'environment' }); if (f) { const n = await ctx.photos.saveBlob(f); if (n) { edit((x) => ({ ...x, photo: n })); drawPhoto(); } else say("That photo couldn't be used."); } }, { primary: false }),
      s.candidates.length > 1 ? bigButton('Try another image from the page', async () => { close(false); const next = (s.candidateIndex + 1) % s.candidates.length; const file = await ctx.importer.fetchPhoto([s.candidates[next]]); if (file) { edit((x) => ({ ...x, photo: file, candidateIndex: next })); drawPhoto(); } else say("That image couldn't be downloaded."); }, { primary: false }) : null,
      s.photo ? bigButton('Remove photo', () => { close(false); edit((x) => ({ ...x, photo: null })); drawPhoto(); }, { primary: false }) : null) });
  }

  drawPhoto(); drawCats(); drawServ(); ing.render(); dir.render(); renderErrors();
  if (s.confidence != null && s.confidence !== Confidence.HIGH) setTimeout(() => say('Some parts were guessed. Look for the yellow ! marks.'), 300);
  art.destroy = ctx.repo.subscribe(() => { if (page.el.isConnected) drawCats(); });
  return art;
}
