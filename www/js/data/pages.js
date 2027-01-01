// Pages for the blue-word review: everything that is not a screen recording (photos, PDFs, links, pasted text, handwriting) becomes
// a document of pages in the same shape the recording review uses, so one screen and one set of rules (engine/recstate.js) serve every
// import. Photos and PDF pages are read twice on the device (as they are, and contrast-enhanced), exactly like recording stills.
// Links and pasted text are laid out as text pages here (no reading needed: the words and their boxes are known).
// Separate pictures never overlap, so the pages are joined only by the text stitch, never by matching lines.
import { mergeReads, voteLines } from '../engine/readmerge.js';
import { columnOrder, reordered } from '../engine/columns.js';
import { spellFixLines, pageWordSet } from '../engine/spellfix.js';
import { guessRecipe } from '../engine/recipeguess.js';
import { recipeLines } from '../engine/textparser.js';
import { normalizeRead } from './recording.js';

export class PagesFailure extends Error { constructor(message) { super(message); this.name = 'PagesFailure'; this.userMessage = message; } }
export class PagesCancelled extends Error { constructor() { super('cancelled'); this.name = 'PagesCancelled'; } }

/** A document of independent pages: like buildDocument, but no seam is ever found by comparing lines. */
export function plainDocument(frames) {
  const fs = frames.map((f, fi) => ({
    ...f, id: f.id || `f${fi}`, t: f.t ?? fi, uri: f.uri ?? null, gapBefore: true,
    lines: f.lines.map((l, li) => ({ ...l, words: l.words.map((w) => ({ text: w.text, box: { ...w.box } })), id: `${f.id || `f${fi}`}.${li}` })),
  }));
  const seams = [];
  for (let i = 0; i + 1 < fs.length; i++) seams.push({ from: i, to: i + 1, method: 'none', overlap: null, gap: true });
  return { frames: fs, seams, noOverlap: true };
}

/** The first guess for pictures: the recipe-looking lines are blue. A page with nothing recognizable starts with nothing blue. */
export function guessPages(doc) { return guessRecipe(doc); }

/** A pasted text with so many lines is a whole web page, or a long recipe under headings of its own. With a list so near the top it is the recipe alone. */
const PAGE = 50, TOP = 12;
/**
 * The first guess for pasted text. A line that takes several rows is judged as the one line it is; its place is that of a plain page of 26 rows
 * of 46 letters, so the answer doesn't depend on how large the letters are.
 */
function guessText(doc, pick = 0) {
  const lines = []; let of = null, rows = 0;
  for (const f of doc.frames) for (const l of f.lines) {
    const had = lines[lines.length - 1];
    if (had && l.of === of) { had.text += ` ${l.text}`; had.rows.push(l); continue; }
    if (had) rows += Math.ceil(had.text.length / 46);
    if (had && l.of > of + 1) lines.push({ text: '', page: had.page, box: had.box, rows: [] });   // an empty line stood here
    lines.push({ text: l.text, page: Math.floor(rows / 26), box: { ...l.box, y: 0.05 + (rows % 26) * 0.034, h: 0.026 }, rows: [l] }); of = l.of;
  }
  const pages = [...new Set(lines.map((l) => l.page))].map((n) => ({ lines: lines.filter((l) => l.page === n) }));
  let g = guessRecipe({ frames: pages, noOverlap: true }, { written: true, pick });
  // a whole web page: the parser knows what stands around a recipe, and which of several lists is the one with the steps below it
  const page = !pick && lines.filter((l) => l.text).length >= PAGE ? recipeLines(lines.map((l) => l.text).join('\n')) : null;
  if (page) {
    const top = lines.slice(0, page.rows[0]).flatMap((l, i) => (l.bubbled ? [i] : []));   // what the guess found above the list: right when the text begins with the recipe
    const rows = [...(page.rows[0] <= TOP && top.length ? top : page.name >= 0 ? [page.name] : []), ...page.rows];
    lines.forEach((l) => { l.bubbled = false; }); for (const i of rows) lines[i].bubbled = true;
    g = { first: rows[0], last: rows[rows.length - 1], count: rows.length, recipes: 1, starts: [{ index: rows[0], title: lines[rows[0]].text }] };
  }
  for (const l of lines) for (const r of l.rows) r.bubbled = !!l.bubbled;
  return g;
}

/** The lines of another recipe on the pages (0 is the first, which the guess colors), by their ids. The pages stay as they are. */
export function linesOfRecipe(doc, pick) {
  const all = doc.frames.flatMap((f) => f.lines), was = all.map((l) => l.bubbled);
  if (all.every((l) => l.of != null)) guessText(doc, pick); else guessRecipe(doc, { pick });
  const ids = all.filter((l) => l.bubbled).map((l) => l.id); all.forEach((l, i) => { l.bubbled = was[i]; }); return ids;
}

// ------------------------------------------------------------------------------------------------------------ pictures
async function defaults() {
  const m = await import('./importer.js');
  return { prepare: m.prepareImage, toB64: m.blobToB64, renderPdfPage: m.renderPdfPage };
}

/** Reads one picture four ways, merges the first two and takes a per-line vote over all four. `blob` is what is shown and read (already upright and sized). */
async function readPicture(native, blob, i, { toB64, label, keep, extraViews = true }) {
  let path;
  try { path = (await native.saveImage(await toB64(blob), 'jpg')) || null; } catch { path = null; }
  if (!path) throw new PagesFailure("That picture couldn’t be opened.");
  keep.push(path);
  // four views of the same picture, read at once: as it is, contrast-enhanced, padded, and enlarged and padded. The first two are required; the
  // others only add votes, so a failure there is ignored.
  const optional = (v) => Promise.resolve().then(() => native.recognize(path, v)).then((r) => (r && Array.isArray(r.lines) ? normalizeRead(r) : null)).catch(() => null);
  let rawRead, claheRead, pad, up2pad;
  try { [rawRead, claheRead, pad, up2pad] = await Promise.all([native.recognize(path, 'raw'), native.recognize(path, 'clahe'), extraViews ? optional('pad') : null, extraViews ? optional('up2pad') : null]); } catch { throw new PagesFailure("Text recognition isn’t available right now. You can still use Paste or Type Recipe."); }
  const raw = normalizeRead(rawRead), clahe = normalizeRead(claheRead);
  const merged = mergeReads(raw, clahe);
  const allReads = [raw, clahe, pad, up2pad].filter(Boolean);
  const voted = voteLines(merged.lines, allReads);
  // words that are not words and have exactly one look-alike fix (the phone's own dictionary); any failure leaves the lines as they are
  let lines = voted.lines, spelled = [];
  if (typeof native.spell === 'function') { try { const r = await spellFixLines(lines, (ws) => native.spell(ws), pageWordSet(allReads)); lines = r.lines; spelled = r.fixes; } catch { /* no dictionary: no repair */ } }
  // two columns of ingredients are read left column first, then right
  const ordered = columnOrder(lines); const columns = reordered(lines, ordered); lines = ordered;
  return { id: `f${i}`, t: i, file: path, uri: native.fileUrl(path), width: raw.width, height: raw.height, gapBefore: true, lines, mergeStats: { ...merged.stats, voteReads: voted.stats.reads, voteReplaced: voted.stats.replaced, voteAdded: voted.stats.added, spelled, columns }, reads: { raw, clahe, ...(pad ? { pad } : {}), ...(up2pad ? { up2pad } : {}) }, label };
}

/**
 * @param pictures [{ blob, original? }] blob is what gets read; original is the file to keep (defaults to blob)
 * @returns {{ doc, frames, temp, stats, originals }}
 */
export async function buildPictureDoc(native, pictures, { onStatus = () => {}, isCancelled = () => false, deps = null, label = 'photo' } = {}) {
  const { toB64 } = deps || await defaults();
  const keep = [], frames = [];
  const check = () => { if (isCancelled()) throw new PagesCancelled(); };
  try {
    for (let i = 0; i < pictures.length; i++) {
      check();
      onStatus(pictures.length > 1 ? `Reading ${label} ${i + 1} of ${pictures.length}…` : `Reading the ${label}…`);
      frames.push(await readPicture(native, pictures[i].blob, i, { toB64, label, keep, extraViews: pictures.length <= 4 }));   // a long PDF is read two ways only, to keep the import quick
    }
    check();
    const doc = plainDocument(frames); const guess = guessPages(doc);
    return { doc, frames: doc.frames, temp: { files: keep, video: null, dir: null }, stats: { chosen: frames.length, guess }, originals: pictures.map((p) => p.original || p.blob) };
  } catch (e) { await native.cleanup(keep); throw e; }
}

/** Photos the person took or chose: each is turned upright and sized, then read. */
export async function buildPhotoDoc(native, files, opts = {}) {
  const d = opts.deps || await defaults();
  const pictures = [];
  for (const f of files) {
    if (!(f instanceof Blob)) continue;
    try { pictures.push({ blob: await d.prepare(f), original: f }); } catch { throw new PagesFailure('That image could not be opened.'); }
  }
  if (!pictures.length) throw new PagesFailure('No photos to read.');
  return buildPictureDoc(native, pictures, { ...opts, deps: d, label: 'photo' });
}

/** A PDF: every page (up to maxPages) drawn as a picture and read. */
export async function buildPdfDoc(native, pdf, { maxPages = 12, ...opts } = {}) {
  const d = opts.deps || await defaults();
  const pictures = [];
  for (let i = 0; i < maxPages; i++) {
    if (opts.isCancelled && opts.isCancelled()) throw new PagesCancelled();
    (opts.onStatus || (() => {}))(`Opening page ${i + 1} of the PDF…`);
    const b = await d.renderPdfPage(pdf, i);
    if (!b) break;
    pictures.push({ blob: b, original: b });
  }
  if (!pictures.length) throw new PagesFailure('That PDF could not be opened. You can still use Paste or Type Recipe.');
  const out = await buildPictureDoc(native, pictures, { ...opts, deps: d, label: 'page' });
  return { ...out, pdf, pageBlobs: pictures.map((p) => p.blob), capped: pictures.length >= maxPages };
}

// ------------------------------------------------------------------------------------------------------------ text pages
/** The letters of a text page when nobody says otherwise, in thousandths of the page's width. */
export const LETTERS = 46;
const face = (letters) => `${letters}px "Source Sans 3", -apple-system, system-ui, sans-serif`;
/**
 * Lays rows of text out as pages. `rows` is [{ text, blue? }] (an empty text is a gap). Long rows wrap into several lines, which remember
 * which row they are part of (`of`): together they are still one ingredient or one step.
 * @param measure (text) => width in the same units as `width` (the canvas measures; tests pass a fixed-width function)
 */
export function layoutTextPages(rows, { measure, width = 1000, pad = 48, letters = LETTERS, lineH = Math.round(letters * 1.62), perPage = 26 } = {}) {
  const inner = width - pad * 2;
  const vis = []; // visual lines: { text, words:[{text,x,w}], blue, gap }
  for (const [of, r] of rows.entries()) {
    const text = String(r.text || '').replace(/\s+/g, ' ').trim();
    if (!text) { vis.push({ gap: true }); continue; }
    let cur = [];
    const flush = () => { if (!cur.length) return; vis.push({ text: cur.map((w) => w.text).join(' '), words: cur, blue: !!r.blue, of }); cur = []; };
    let x = 0;
    for (const t of text.split(' ')) {
      const w = Math.min(inner, measure(t)), sp = measure(' ');
      if (cur.length && x + w > inner) { flush(); x = 0; }
      cur.push({ text: t, x, w }); x += w + sp;
    }
    flush();
  }
  const pages = []; let page = null, y = 0, n = 0;
  const open = () => { page = { width, letters, lines: [], height: 0 }; pages.push(page); y = pad; n = 0; };
  for (const v of vis) {
    if (!page || n >= perPage) { if (v.gap) continue; open(); }
    if (v.gap) { y += lineH * 0.5; continue; }
    page.lines.push({ y, ...v }); y += lineH; n++;
  }
  for (const p of pages) {
    const last = p.lines[p.lines.length - 1];
    p.height = Math.max(width * 0.5, (last ? last.y + lineH : pad) + pad);
    p.lines = p.lines.map((l) => {
      const box = { x: (pad + l.words[0].x) / width, y: l.y / p.height, w: (l.words[l.words.length - 1].x + l.words[l.words.length - 1].w - l.words[0].x) / width, h: (lineH * 0.8) / p.height };
      return { text: l.text, of: l.of, conf: 1, box, blue: l.blue, source: 'text', agreed: true, alt: null, flag: null, words: l.words.map((w) => ({ text: w.text, box: { x: (pad + w.x) / width, y: box.y, w: w.w / width, h: box.h } })) };
    });
  }
  return pages;
}

/** Draws one laid-out text page; returns a data URL the review shows as the page picture. Browser only. */
export function renderTextPage(page, { font = face(page.letters || LETTERS) } = {}) {
  const c = document.createElement('canvas'); c.width = page.width; c.height = Math.round(page.height);
  const g = c.getContext('2d'); g.fillStyle = '#fffdf8'; g.fillRect(0, 0, c.width, c.height);
  g.font = font; g.fillStyle = '#2b2b2b'; g.textBaseline = 'alphabetic';
  for (const l of page.lines) for (const w of l.words) g.fillText(w.text, w.box.x * page.width, (l.box.y + l.box.h * 0.742) * page.height, w.box.w * page.width);
  return c.toDataURL('image/jpeg', 0.88);
}
/** Waits until the page's own letters are there (a word measured in other letters would not fit its place), but never long. */
export const lettersReady = async (letters = LETTERS) => { try { await Promise.race([document.fonts.load(face(letters)), new Promise((r) => setTimeout(r, 1500))]); } catch { /* the phone's own letters do it too */ } };
export const canvasMeasure = (letters = LETTERS, font = face(letters)) => { const g = document.createElement('canvas').getContext('2d'); g.font = font; return (t) => g.measureText(t).width; };

/**
 * Text (a link's recipe, pasted or typed text) as a document of pages.
 * @param rows [{ text, blue? }]; when `guess` is true the app's recipe guess decides what is blue, otherwise `blue` does
 */
export function buildTextDoc(rows, { guess = true, measure, render = renderTextPage, maxPages = 40, letters = LETTERS } = {}) {
  const pages = layoutTextPages(rows, { measure, letters }).slice(0, maxPages);
  if (!pages.length) throw new PagesFailure('There was no text to show.');
  const frames = pages.map((p, i) => ({ id: `f${i}`, t: i, file: null, uri: render(p), width: p.width, height: Math.round(p.height), letters, measure, gapBefore: true,
    lines: p.lines.map((l) => ({ text: l.text, of: l.of, conf: 1, box: l.box, words: l.words, source: 'text', agreed: true, alt: null, flag: null, bubbled: !!l.blue })), reads: null, mergeStats: {} }));
  const doc = plainDocument(frames);
  let g = null;
  if (guess) {
    g = guessText(doc);
    if (!g.count) for (const f of doc.frames) for (const l of f.lines) l.bubbled = true; // nothing looked like a recipe: start with it all
  }
  return { doc, frames: doc.frames, temp: { files: [], video: null, dir: null }, stats: { chosen: frames.length, guess: g }, originals: [] };
}

/** The rows for a link: what the page's recipe data says is blue, then the rest of the page's text plain so words can be added. */
export function rowsForPage(recipe, pageTextStr, { maxExtra = 160 } = {}) {
  const rows = [];
  const has = (recipe.ingredients || []).length || (recipe.directions || []).length;
  if (has) {
    if ((recipe.title || '').trim()) rows.push({ text: recipe.title.trim(), blue: true });
    const sect = (name, items) => { if (!items.length) return; rows.push({ text: name, blue: true }); for (const it of items) rows.push({ text: it.text, blue: true }); };
    sect('Ingredients', recipe.ingredients || []); sect('Directions', recipe.directions || []);
    if ((recipe.notes || '').trim()) { rows.push({ text: 'Notes', blue: true }); for (const n of recipe.notes.split(/\n+/)) rows.push({ text: n, blue: true }); }
    rows.push({ text: '' });
    rows.push({ text: 'More from the page', blue: false });
  }
  const seen = new Set(rows.map((r) => r.text.toLowerCase()));
  let extra = 0;
  for (const l of String(pageTextStr || '').split('\n')) {
    const t = l.trim(); if (!t || seen.has(t.toLowerCase())) continue;
    if (extra++ >= maxExtra) break;
    rows.push({ text: t, blue: false });
  }
  return { rows, structured: !!has };
}
export const rowsForText = (text) => String(text || '').split('\n').map((t) => ({ text: t.trim(), blue: false }));
