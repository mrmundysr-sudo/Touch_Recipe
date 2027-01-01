// Port of data/ImportService.kt + Fetcher.kt + Ocr.kt. All import paths produce a draft; nothing is saved here.
// Network access happens only for URL imports the user asked for. Recognition runs on the device (Apple Vision) via a
// tiny native bridge; when it is missing (e.g. in a desktop browser) scanning explains that and offers Paste or Type.
import * as Text from '../engine/textparser.js';
import * as Layout from '../engine/layout.js';
import { choose, statsFromPixels } from '../engine/photopick.js';
import * as Web from '../engine/webextract.js';
import { ImportMethod, Confidence, Recipe, Severity, warn } from '../engine/models.js';
import { emptySource, pageText } from '../engine/rescue.js';
import * as Img from './imagetools.js';
import { tidyAmounts } from '../engine/quantity.js';
import { hasUnsureWords } from '../engine/assistant.js';

export class ImportFailure extends Error {
  constructor(userMessage, { retryable = false, offline = false, blocked = false, wrongAddress = false } = {}) { super(userMessage); this.userMessage = userMessage; this.retryable = retryable; this.offline = offline; this.blocked = blocked; this.wrongAddress = wrongAddress; }
}
export class OcrUnavailable extends Error {}

const UA = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1 TouchRecipe/1.0';
import { plugin, isNative } from './native.js';
const nativeHttp = () => (isNative() ? plugin('CapacitorHttp') : null);

const b64ToBlob = (b64, type = 'application/octet-stream') => { const bin = atob(b64); const a = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) a[i] = bin.charCodeAt(i); return new Blob([a], { type }); };
export const blobToB64 = (blob) => new Promise((res, rej) => { const r = new FileReader(); r.onload = () => res(String(r.result).split(',')[1] || ''); r.onerror = () => rej(r.error); r.readAsDataURL(blob); });

/** What a person reads when a web address leads nowhere. The Android app says the same (data/Fetcher.kt). */
export const WEB_WORDS = {
  noPage: 'This website has no page at that address. A letter may be missing, or the page was taken down.', noSite: 'There is no website at that address. Look for a typing mistake.',
  offline: 'This phone has no internet connection right now. Your own recipes work without one.', trouble: 'This website has trouble right now. Try again in a little while.',
  slow: 'The website took too long to answer. Try again in a moment.', declined: 'This website didn’t let the app read the page by itself.',
};
/** A website's answer that is not the page. `wrongAddress`: nothing is wrong with the phone or the website, there just is no such page. */
export function answered(status) {
  if (status === 404 || status === 410) return { kind: 'failure', message: WEB_WORDS.noPage, wrongAddress: true };
  // websites turn away what is not a browser with all kinds of answers (400, 402, 403, 406, 429, 503 ...); a real browser is what shows whether the page is there
  if ((status >= 400 && status < 500) || status === 503) return { kind: 'blocked', status, message: WEB_WORDS.declined };
  return { kind: 'failure', message: status >= 500 ? WEB_WORDS.trouble : `The website answered with an error (${status}).` };
}
/** Why nothing came back at all. iOS says it in words; `online` is what the phone knows about its own connection. */
export function unreachable(words, online = globalThis.navigator?.onLine !== false) {
  const off = { kind: 'failure', message: WEB_WORDS.offline, offline: true };
  if (!online || /offline/i.test(words)) return off;
  if (/timed? ?out/i.test(words)) return { kind: 'failure', message: WEB_WORDS.slow };
  if (/ssl|certificate|secure/i.test(words)) return { kind: 'failure', message: 'A secure connection to the site could not be made.' };
  if (/hostname|host name|could not be found|ENOTFOUND/i.test(words)) return { kind: 'failure', message: WEB_WORDS.noSite, wrongAddress: true };
  return { kind: 'failure', message: 'The page could not be loaded. Try again in a moment.' };
}

/** Plain user-directed HTTP GET. Does not log in, solve challenges or evade blocks: a blocked page is reported as blocked. */
export class HttpPageFetcher {
  async fetchPage(url) {
    try {
      const http = nativeHttp();
      let status, final = url, type = '', body;
      if (http) {
        const r = await http.get({ url, headers: { 'User-Agent': UA, Accept: 'text/html,application/xhtml+xml;q=0.9,*/*;q=0.5' }, responseType: 'text', connectTimeout: 12000, readTimeout: 15000 });
        status = r.status; final = r.url || url; type = String(r.headers?.['Content-Type'] ?? r.headers?.['content-type'] ?? '').toLowerCase(); body = typeof r.data === 'string' ? r.data : JSON.stringify(r.data ?? '');
      } else {
        const res = await fetch(url, { redirect: 'follow', headers: { Accept: 'text/html,application/xhtml+xml;q=0.9,*/*;q=0.5' } });
        status = res.status; final = res.url || url; type = (res.headers.get('content-type') || '').toLowerCase(); body = await res.text();
      }
      if (status < 200 || status > 299) return answered(status);
      if (type && !/html|xml|text|json/.test(type)) return { kind: 'failure', message: 'That link is not a web page.' };
      return { kind: 'page', body: body.slice(0, 6 * 1024 * 1024), finalUrl: final };
    } catch (e) {
      return unreachable(String(e && e.message || e));
    }
  }
  async fetchBytes(url, maxBytes = 8 * 1024 * 1024) {
    try {
      const http = nativeHttp();
      if (http) { const r = await http.get({ url, headers: { 'User-Agent': UA, Accept: 'image/*' }, responseType: 'blob' }); if (r.status < 200 || r.status > 299 || !r.data) return null; const b = b64ToBlob(r.data, 'image/jpeg'); return b.size > maxBytes ? null : b; }
      const res = await fetch(url, { redirect: 'follow' }); if (!res.ok) return null; const b = await res.blob(); return b.size > maxBytes ? null : b;
    } catch { return null; }
  }
}

/** Apple Vision text recognition through the native bridge (see tools/patch_ios.py). */
export class VisionOcr {
  get available() { return !!plugin('TouchRecipeOcr'); }
  async recognizeImage(blob) {
    const p = plugin('TouchRecipeOcr');
    if (!p) throw new OcrUnavailable("Text recognition isn’t available on this device.");
    try { return (await p.recognizeImage({ image: await blobToB64(blob) })).text || ''; } catch { throw new OcrUnavailable("Text recognition isn’t available right now."); }
  }
  /** forceOcr: skip the PDF's text layer and read the rendered pages instead (the layer can be damaged by web-font ligatures). */
  async recognizePdf(blob, { forceOcr = false } = {}) {
    const p = plugin('TouchRecipeOcr');
    if (!p) throw new OcrUnavailable("Text recognition isn’t available on this device.");
    try { const r = await p.recognizePdf({ pdf: await blobToB64(blob), maxPages: 6, forceOcr }); return { ...pdfText(r), pages: r.pages || 0 }; } catch { throw new OcrUnavailable("That PDF could not be read."); }
  }
  async extractPdfImages(blob) {
    const p = plugin('TouchRecipeOcr'); if (!p) return [];
    try { const r = await p.extractPdfImages({ pdf: await blobToB64(blob), maxPages: 6, maxImages: 12 }); return (r?.images || []).map((i) => ({ blob: b64ToBlob(i.image, 'image/jpeg'), width: i.width, height: i.height, page: i.page, hasMask: !!i.hasMask })); } catch { return []; }
  }
}

/**
 * The text of a PDF from the bridge's answer. The bridge sends the text in the order the file draws it, which on a page with
 * columns (or a table of amounts and ingredients) is not the reading order, and also the pieces of text with their positions on
 * the page (`lines`). The pieces go through the layout reader; the plain text is only the fallback, used when there are no pieces
 * or when the reader's result is missing a lot of what the page holds (it never silently loses text).
 */
export function pdfText(r) {
  const plain = r.text || '';
  if (Array.isArray(r.lines) && r.lines.length) {
    try {
      const out = Layout.readWithNotes(r.lines);
      const size = (t) => t.replace(/\s/g, '').length;
      if (out.text.trim() && size(out.text) + size(out.extra) >= size(plain) * 0.6) return { text: out.text, extra: out.extra, notes: out.notes };
    } catch { /* fall back to the plain text */ }
  }
  return { text: plain, extra: '', notes: [] };
}

/** Read dimensions and a tiny colour sample without retaining a decoded full-size bitmap. */
export async function analyzeImage(blob) {
  try {
    const bmp = await createImageBitmap(blob); const width = bmp.width, height = bmp.height; if (!width || !height) return null;
    let stats = null;
    try {
      const k = Math.min(1, 48 / Math.max(width, height)); const c = document.createElement('canvas'); c.width = Math.max(1, Math.round(width * k)); c.height = Math.max(1, Math.round(height * k));
      const g = c.getContext('2d'); g.drawImage(bmp, 0, 0, c.width, c.height); const d = g.getImageData(0, 0, c.width, c.height).data; const argb = new Array(c.width * c.height);
      for (let i = 0; i < argb.length; i++) argb[i] = (255 << 24) | (d[i * 4] << 16) | (d[i * 4 + 1] << 8) | d[i * 4 + 2];
      stats = statsFromPixels(argb);
    } catch { /* dimensions still help */ }
    bmp.close?.(); return { width, height, stats };
  } catch { return null; }
}
export function photoWarning(photos) {
  if (photos?.selectedId && photos.needsCheck) return warn('photo', 'A picture was chosen from the source. Check it or choose another.', Severity.WARNING);
  if (photos?.reason === 'only-rejected') return warn('photo', 'The source pictures looked like banners or graphics. Choose another picture or add your own.', Severity.WARNING);
  if (photos?.reason === 'none') return warn('photo', 'No picture was found in the source. You can add your own.', Severity.INFO);
  return null;
}

/** One PDF page as a picture (native), or null when the bridge is missing. */
export async function renderPdfPage(blob, page = 0) {
  const p = plugin('TouchRecipeOcr'); if (!p) return null;
  try { const r = await p.renderPdfPage({ pdf: await blobToB64(blob), page, maxEdge: 2000 }); return r.image ? b64ToBlob(r.image, 'image/jpeg') : null; } catch { return null; }
}

/** Downscales and re-encodes an image (honouring EXIF rotation) so recognition is fast and the payload small. */
export async function prepareImage(blob, maxEdge = 2200) {
  const bmp = await createImageBitmap(blob, { imageOrientation: 'from-image' });
  const scale = Math.min(1, maxEdge / Math.max(bmp.width, bmp.height));
  const c = document.createElement('canvas'); c.width = Math.round(bmp.width * scale); c.height = Math.round(bmp.height * scale);
  const ctx = c.getContext('2d'); ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, c.width, c.height); ctx.drawImage(bmp, 0, 0, c.width, c.height);
  return new Promise((r) => c.toBlob(r, 'image/jpeg', 0.9));
}

/** Apply normalized boxes (0-1) as black masks. Outside keeps the union of title/ingredients/steps/outside; inside blacks its own region. */
export async function applyMasks(blob, boxes) {
  if (!boxes || !boxes.length) return blob;
  try {
    const bmp = await createImageBitmap(blob, { imageOrientation: 'from-image' });
    const c = document.createElement('canvas');
    c.width = bmp.width;
    c.height = bmp.height;
    const ctx = c.getContext('2d');
    ctx.drawImage(bmp, 0, 0);

    const keepTypes = ['title', 'ingredients', 'steps', 'outside'];
    const keeps = boxes.filter((b) => b && keepTypes.includes(b.type) && typeof b.nx === 'number');
    const hasOutsideIntent = boxes.some((b) => b && b.type === 'outside');

    if (hasOutsideIntent && keeps.length) {
      ctx.save();
      ctx.beginPath();
      ctx.rect(0, 0, c.width, c.height);
      keeps.forEach((b) => {
        const x = Math.max(0, b.nx) * c.width;
        const y = Math.max(0, b.ny) * c.height;
        const w = Math.max(0, b.nw) * c.width;
        const h = Math.max(0, b.nh) * c.height;
        if (w > 2 && h > 2) ctx.rect(x, y, w, h);
      });
      ctx.fillStyle = '#000';
      ctx.fill('evenodd');
      ctx.restore();
    }

    boxes.filter((b) => b && b.type === 'inside').forEach((b) => {
      const x = Math.max(0, b.nx) * c.width;
      const y = Math.max(0, b.ny) * c.height;
      const w = Math.max(0, b.nw) * c.width;
      const h = Math.max(0, b.nh) * c.height;
      if (w > 2 && h > 2) {
        ctx.fillStyle = '#000';
        ctx.fillRect(x, y, w, h);
      }
    });

    return await new Promise((resolve) => c.toBlob(resolve, 'image/jpeg', 0.9));
  } catch (e) {
    console.warn('applyMasks failed, using original', e);
    return blob;
  }
}

const urlRegex = /https?:\/\/[^\s<>"']+/i;
const socialHosts = ['tiktok.com', 'instagram.com', 'facebook.com', 'fb.watch', 'fb.com'];

export class ImportService {
  constructor({ fetcher = new HttpPageFetcher(), ocr = new VisionOcr(), photos, originals = null, clock = () => Date.now() } = {}) { this.fetcher = fetcher; this.ocr = ocr; this.photos = photos; this.originals = originals; this.clock = clock; }
  /** Keeps the original of an import (the page text, pictures or PDF) so it can be looked at later; never required for the import to work. */
  /** Every import ends here: ingredient amounts are tidied (0.3333 cup -> ⅓ cup) so no screen ever shows raw decimals. */
  withSource(draft, source) {
    const r = draft.recipe;
    const tidy = r && Array.isArray(r.ingredients) ? { ...draft, recipe: { ...r, ingredients: r.ingredients.map((i) => (i.header || !i.text ? i : { ...i, text: tidyAmounts(i.text) })) } } : draft;
    return { ...tidy, source: { ...emptySource(), capturedAt: this.clock(), ...source } };
  }

  classify(text) {
    const t = text.trim();
    const m = urlRegex.exec(t);
    if (m && (t.split('\n').length <= 3 || (m.index === 0 && t.length - m[0].length < 200))) return { type: 'url', url: m[0].replace(/[.,)]+$/, '') };
    if (/^[\w.-]+\.[a-z]{2,}(\/\S*)?$/i.test(t)) return { type: 'url', url: 'https://' + t };
    return { type: 'text', text: t };
  }
  async import(input, onStatus = () => {}) {
    if (!input) throw new ImportFailure('That kind of import is not supported.');
    const t = String(input.type || '').toLowerCase();
    console.log('[importer] received type:', t, 'keys:', Object.keys(input || {}));
    switch (t) {
      case 'url': return this.fromUrl(input.url, onStatus);
      case 'page': return this.fromPage(input.html, input.url, onStatus);
      case 'text': return this.withSource(Text.parse(input.text), { kind: 'TEXT', text: input.text.slice(0, 2_000_000) });
      case 'image': return this.fromImages([input.file], onStatus);
      case 'images-markup':
      case 'imagesmarkup':
        return this.fromImages(input.files || [], onStatus, input.markup || null);
      case 'pdf': return this.fromPdf(input.file, onStatus);
      case 'file': return this.fromFile(input, onStatus);
      default:
        // Fallback: if files are present treat as plain images
        if (Array.isArray(input.files) && input.files.length) {
          console.warn('[importer] unknown type, falling back to images', t);
          return this.fromImages(input.files, onStatus, input.markup || null);
        }
        if (input.file) return this.fromImages([input.file], onStatus);
        throw new ImportFailure('That kind of import is not supported.');
    }
  }
  normalizeUrl(raw) {
    let t = raw.trim().replace(/^<+|>+$/g, '');
    if (!t || t.includes(' ')) { const m = urlRegex.exec(t); if (!m) return null; t = m[0]; }
    if (!/^https?:\/\//i.test(t)) { if (t.includes('://') || /^[^/?#]*@/.test(t)) return null; t = 'https://' + t; }
    t = t.replace(/["<>[\]{}|\\^`]|%(?![0-9A-Fa-f]{2})/g, (c) => `%${c.charCodeAt(0).toString(16).toUpperCase().padStart(2, '0')}`);   // "…?ad=a|b": a browser opens it, the phone's own loader may refuse it
    let u; try { u = new URL(t); } catch { return null; }
    if (!u.hostname || !u.hostname.includes('.')) return null;
    const typed = t.replace(/^https?:\/\//i, '').split(/[/?#:@]/)[0]; if (/^[\d.]+$/.test(typed) && typed !== u.hostname) return null;   // "3.5" is a number; a browser would make 3.0.0.5 of it
    return t;
  }
  async tiktokCaption(url) {
    try { const r = await this.fetcher.fetchPage('https://www.tiktok.com/oembed?url=' + encodeURIComponent(url)); if (r.kind !== 'page') return null; return JSON.parse(r.body).title ?? null; } catch { return null; }
  }
  async fromUrl(raw, onStatus) {
    const url = this.normalizeUrl(raw);
    if (!url) throw new ImportFailure('That doesn’t look like a web address.', { retryable: true, wrongAddress: true });
    let host = ''; try { host = new URL(url).hostname.toLowerCase(); } catch { /* ignore */ }
    const social = socialHosts.some((s) => host === s || host.endsWith('.' + s));
    onStatus(`Contacting ${host.replace(/^www\./, '')}…`);
    let caption = null;
    if (social && host.includes('tiktok')) caption = await this.tiktokCaption(url);
    const r = await this.fetcher.fetchPage(url);
    if (r.kind === 'page') {
      onStatus('Looking for recipe data…');
      let draft = Web.extract(r.body, r.finalUrl);
      if (social || (!draft.recipe.ingredients.length && !draft.recipe.directions.length)) {
        const doc = Web.parseDoc(r.body);
        const og = caption ?? ((x) => (x.length > 40 ? x : null))([doc.querySelector('meta[property="og:title"]')?.getAttribute('content'), doc.querySelector('meta[property="og:description"]')?.getAttribute('content')].filter(Boolean).join('\n'));
        if (og != null && (social || !draft.recipe.title.trim())) {
          const t = Text.parse(og, ImportMethod.SOCIAL_CAPTION, r.finalUrl);
          if (t.recipe.ingredients.length || t.recipe.directions.length || social) {
            draft = { ...t, recipe: { ...t.recipe, sourceUrl: r.finalUrl, sourceName: host.replace(/^www\./, ''), title: t.recipe.title.trim() ? t.recipe.title : draft.recipe.title },
              warnings: [warn('recipe', 'Social platforms rarely share full recipes. We used the post’s public caption; the rest may need to be typed in or pasted.', Severity.WARNING), ...t.warnings.filter((w) => w.severity !== Severity.INFO && (w.field !== 'title' || !draft.recipe.title.trim()))],
              imageCandidates: draft.imageCandidates, confidence: Confidence.LOW };
          }
        }
      }
      if (/just a moment/i.test(r.body) && !draft.recipe.ingredients.length) throw new ImportFailure('This site asked for a browser check, so the recipe couldn’t be read. Open the page in your browser, copy the recipe text, and use Paste or Type Recipe.', { blocked: true });
      return this.withPhotoCandidates(this.withSource({ ...draft, recipe: { ...draft.recipe, sourceUrl: draft.recipe.sourceUrl ?? r.finalUrl } }, { kind: 'WEB', url: r.finalUrl, text: pageText(r.body) }), onStatus);
    }
    if (r.kind === 'blocked') throw new ImportFailure(`${r.message} Open the page in your browser, copy the recipe text, and use Paste or Type Recipe — your original link will be kept if you paste it in the source field.`, { blocked: true });
    throw new ImportFailure(r.message, { retryable: true, offline: !!r.offline, wrongAddress: !!r.wrongAddress });
  }
  /** A page as the browser in the app shows it, so one that opens only for a real browser is read just as well. */
  async fromPage(html, url, onStatus = () => {}) {
    onStatus('Reading the recipe…'); const draft = Web.extract(html, url);
    return this.withPhotoCandidates(this.withSource({ ...draft, recipe: { ...draft.recipe, sourceUrl: draft.recipe.sourceUrl ?? url } }, { kind: 'WEB', url, text: pageText(html) }), onStatus);
  }
  /**
   * Paste Recipe URL, step one: does the page carry usable recipe data (schema.org JSON-LD with ingredients and directions)?
   * `draft` is whatever was found (the live page selection reuses its page details and pictures); null when the page could not be fetched,
   * in which case `failure` says why. A blocked or failed fetch is not the end: the live page can still be opened and read by the person.
   * @returns {Promise<{ structured: boolean, draft: object|null, failure?: ImportFailure }>}
   */
  async probeUrl(raw, onStatus = () => {}) {
    try {
      const draft = await this.fromUrl(raw, onStatus), r = draft.recipe;
      const structured = draft.method === ImportMethod.JSON_LD && r.ingredients.some((i) => !i.header) && r.directions.some((d) => !d.header);
      return { structured, draft };
    } catch (e) {
      if (e instanceof ImportFailure) return { structured: false, draft: null, failure: e };
      throw e;
    }
  }
  /** Downloads the first usable image candidate into private storage; returns the stored file name. */
  async fetchPhoto(candidates) {
    for (const c of candidates.slice(0, 3)) { const b = await this.fetcher.fetchBytes(c); if (b) { const n = await this.photos.saveBlob(b); if (n) return n; } }
    return null;
  }
  /** @param picked these are the words a person picked on the page, not everything that was read */
  ocrDraft(text, { picked = false } = {}) {
    if (!text.trim()) throw new ImportFailure('No text could be found. Try a sharper, well-lit photo, or use Paste or Type Recipe.', { retryable: true });
    return Text.parse(text, ImportMethod.OCR, null, null, { picked });
  }
  async webPhotos(urls) {
    if (typeof this.fetcher.fetchBytes !== 'function') return choose([]);
    const list = (urls || []).slice(0, 6), found = [];
    for (let k = 0; k < list.length; k += 3) {
      const batch = await Promise.all(list.slice(k, k + 3).map(async (url, j) => {
        const order = k + j, blob = await this.fetcher.fetchBytes(url); if (!blob) return null;
        const a = await analyzeImage(blob); return a ? { id: `web:${order}`, label: order ? `Picture ${order + 1} from the page` : "The page’s main picture", source: 'web', order, blob, ...a } : null;
      }));
      found.push(...batch.filter(Boolean));
    }
    return choose(found);
  }
  async withPhotoCandidates(draft, onStatus = () => {}) {
    if (draft.photos) return draft;
    let photos;
    if (draft.imageCandidates?.length) { onStatus('Looking at the page pictures…'); photos = await this.webPhotos(draft.imageCandidates); }
    else {
      const candidates = [];
      for (let i = 0; i < (draft.pdfImages || []).length; i++) {
        const e = draft.pdfImages[i], a = await analyzeImage(e.blob), width = a?.width || e.width, height = a?.height || e.height;
        const fullPageScan = width * height >= 1_000_000 && width / height >= 0.6 && width / height <= 0.9 && !e.hasMask;
        if (fullPageScan) { const dish = await Img.dishPhoto(e.blob); if (dish) { const d = await analyzeImage(dish.blob); if (d) candidates.push({ id: `scan:${i}`, label: 'Dish photo found on the scanned page', source: 'page', blob: dish.blob, ...d }); } continue; }
        candidates.push({ id: `pdf:${i}`, label: `Picture ${i + 1} in the PDF`, source: 'pdf', order: i, ...e, ...(a || {}) });
      }
      if (draft.dishPhotoBlob) { const a = await analyzeImage(draft.dishPhotoBlob); if (a) candidates.push({ id: 'page-dish', label: 'Dish picture cut from the page', source: 'page', blob: draft.dishPhotoBlob, ...a }); }
      photos = choose(candidates);
    }
    if (draft.dishPhotoBlob && (draft.source?.kind === 'WEB' || !photos.candidates?.some((c) => c.id === 'page-dish'))) {
      const a = await analyzeImage(draft.dishPhotoBlob);
      if (a) photos = choose([...(photos.candidates || []), { id: 'page-dish', label: 'Dish picture found in the captured page', source: 'page', blob: draft.dishPhotoBlob, ...a }]);
    }
    const warning = photoWarning(photos);
    const clean = { ...draft, photos }; delete clean.pdfImages;
    return warning ? { ...clean, warnings: [...clean.warnings, warning] } : clean;
  }
  /**
   * The recipe from the words the person left blue in the review (photos, PDFs, links, pasted text, handwriting). The parser places the
   * text; originals are kept for pictures and PDFs; a link keeps its address and the page's own details (photo candidates, times).
   * @param m { kind: 'IMAGE'|'PDF'|'WEB'|'TEXT', originals?: Blob[], pdf?: Blob, pageBlobs?: Blob[], url?, title?, pageText?, base?: draft, markup? }
   */
  async fromMarkup(text, m, onStatus = () => {}) {
    if (!String(text || '').trim()) throw new ImportFailure('Nothing is blue yet.');
    const web = m.kind === 'WEB';
    let d = Text.parse(text, web ? ImportMethod.HTML : m.kind === 'TEXT' ? ImportMethod.TEXT : ImportMethod.OCR, web ? (m.url || null) : null, null, { picked: true });
    if (web && m.base) {
      const b = m.base, empty = (v) => v == null || v === '' || (Array.isArray(v) && !v.length);
      const recipe = { ...d.recipe };
      for (const k of Object.keys(b.recipe)) if (!['title', 'ingredients', 'directions', 'notes', 'id'].includes(k) && empty(recipe[k]) && !empty(b.recipe[k])) recipe[k] = b.recipe[k];
      d = { ...d, recipe: { ...recipe, sourceUrl: b.recipe.sourceUrl ?? m.url ?? recipe.sourceUrl }, imageCandidates: b.imageCandidates || [] };
    }
    // the page's own title stands in for one that was not picked, and then none is missing
    const named = web && !d.recipe.title.trim() ? (m.base?.recipe.title?.trim() || m.title?.trim() || '') : '';
    if (named) d = { ...d, recipe: { ...d.recipe, title: named }, warnings: d.warnings.filter((w) => w.field !== 'title') };
    if (m.kind === 'TEXT') {
      let files = [];
      if (m.card && this.originals) { try { files = [await this.originals.saveFile(m.card, 'jpg')]; } catch { /* keeping the card photo is best effort */ } }
      const out = this.withSource(d, { kind: 'TEXT', files, text: text || '', ...(m.markup ? { markup: m.markup } : {}) });
      return m.card && hasUnsureWords(text) ? { ...out, warnings: [...out.warnings, warn('recipe', 'Some words are marked [?]: the assistant was unsure. Check them against your card, then delete the marks.', Severity.WARNING)] } : out;
    }
    if (web) {
      const out = this.withSource(d, { kind: 'WEB', url: m.url || null, text: m.pageText || text, ...(m.markup ? { markup: m.markup } : {}) });
      // Browser imports include screenshots of the recipe page. Try to crop its printed dish photo as an extra candidate.
      for (const page of (m.originals || []).slice(0, 6)) {
        try { out.dishPhotoBlob = await Img.dishPhoto(page)?.then((x) => x?.blob || null); } catch { out.dishPhotoBlob = null; }
        if (out.dishPhotoBlob) break;
      }
      return this.withPhotoCandidates(out, onStatus);
    }
    const kept = [], cleaned = []; let dish = null, pdfName = null;
    if (this.originals) {
      try {
        if (m.kind === 'PDF') {
          onStatus('Keeping the PDF…'); pdfName = await this.originals.saveFile(m.pdf, 'pdf').catch(() => null);
          const pages = (m.pageBlobs || []).slice(0, 6);
          const first = pages[0];
          if (first) cleaned.push(await this.originals.saveFile(first, 'jpg'));
          // The native embedded-image extractor can crash on some PDFs on iOS. Use the already-rendered pages
          // to find and crop a printed dish photo instead; this also works in the blue-word review path.
          for (let i = 0; i < pages.length && !dish; i++) {
            onStatus('Looking for a photo of the dish in the PDF…');
            dish = await Img.dishPhoto(pages[i]);
          }
        } else {
          for (let i = 0; i < (m.originals || []).length; i++) {
            const o = m.originals[i]; onStatus(`Keeping photo ${i + 1}…`);
            kept.push(await this.originals.saveFile(o, 'jpg'));
            const c = await Img.cleanedPage(o); cleaned.push(await this.originals.saveFile(c.blob, 'jpg'));
            if (!dish) { onStatus('Looking for a photo of the dish…'); dish = await Img.dishPhoto(o); }
          }
        }
      } catch { /* keeping the originals is best effort */ }
    }
    let dishFile = null; if (dish && this.originals) { try { dishFile = await this.originals.saveFile(dish.blob, 'jpg'); } catch { /* ignore */ } }
    const out = this.withSource(d, { kind: m.kind, files: m.kind === 'PDF' ? (pdfName ? [pdfName] : []) : kept, cleaned, text, dishPhoto: dishFile, ...(m.markup ? { markup: m.markup } : {}) });
    if (dish) out.dishPhotoBlob = dish.blob;
    // PDF image extraction is optional. Some PDFs contain very large or malformed embedded images that can terminate the native bridge on iOS.
    // The rendered page is already retained above, so a failed/disabled embedded-image pass must never prevent the recipe from completing.
    if (m.kind === 'PDF' && m.pdf && !m.skipEmbeddedImages) {
      onStatus('Checking for pictures inside the PDF…');
      try { out.pdfImages = await (this.ocr.extractPdfImages?.(m.pdf) || []); } catch (e) { console.warn('Embedded PDF image extraction skipped', e); out.pdfImages = []; }
    }
    return this.withPhotoCandidates(out, onStatus);
  }
  /** Pictures of a card nobody's reader can make out: the photographs themselves are kept, untouched, and the words are typed in beside them. */
  async keepPictures(files) {
    const kept = [];
    try { for (const f of files) { (await createImageBitmap(f)).close?.(); kept.push(await this.originals.saveFile(f, /png/i.test(f.type) ? 'png' : 'jpg')); } }
    catch (e) { console.error('The card could not be kept', e); for (const n of kept) await this.originals.deleteFile(n).catch(() => {}); throw new ImportFailure('That picture could not be kept. There may be too little room on this phone, or the picture can’t be opened.', { retryable: true }); }
    return { recipe: Recipe(), method: ImportMethod.MANUAL, confidence: Confidence.HIGH, warnings: [], imageCandidates: [], unplaced: [], source: { ...emptySource(), kind: 'IMAGE', files: kept, capturedAt: this.clock() } };
  }
  async fromImages(files, onStatus, markup = null) {
    if (!files || !files.length) throw new ImportFailure('No photos to read.');
    const parts = [], kept = [], cleaned = []; let dish = null;
    for (let i = 0; i < files.length; i++) {
      const file = files[i];
      if (!file || !(file instanceof Blob)) {
        console.warn('Skipping invalid file at index', i, file);
        continue;
      }
      onStatus(`Reading text from the photo${files.length > 1 ? ` ${i + 1} of ${files.length}` : ''}…`);
      let img;
      try { img = await prepareImage(file); } catch (e) {
        console.error('prepareImage failed', e);
        throw new ImportFailure('That image could not be opened.');
      }
      const boxes = markup && markup[i] && Array.isArray(markup[i].boxes) ? markup[i].boxes : null;
      if (boxes && boxes.length) {
        try { img = await applyMasks(img, boxes); } catch (e) { console.warn('mask apply failed, continuing', e); }
      }
      try {
        parts.push(await this.ocr.recognizeImage(img));
      } catch (e) {
        if (e instanceof OcrUnavailable) throw new ImportFailure((e.message || 'Text recognition failed.') + ' You can still use Paste or Type Recipe.', { retryable: true });
        console.error('OCR failed', e);
        throw new ImportFailure('Text recognition failed. You can still use Paste or Type Recipe.', { retryable: true });
      }
      if (this.originals) {
        try {
          kept.push(await this.originals.saveFile(file, 'jpg'));
          onStatus('Straightening the page…');
          const c = await Img.cleanedPage(file); cleaned.push(await this.originals.saveFile(c.blob, 'jpg'));
          if (!dish) { onStatus('Looking for a photo of the dish…'); dish = await Img.dishPhoto(file); }
        } catch { /* keeping the original is best effort */ }
      }
    }
    if (!parts.length) throw new ImportFailure('No photos could be read.');
    const d = this.ocrDraft(parts.join('\n\n'));
    let dishFile = null; if (dish && this.originals) { try { dishFile = await this.originals.saveFile(dish.blob, 'jpg'); } catch { /* ignore */ } }
    const sourceExtra = markup ? { markup } : {};
    const out = this.withSource(d, { kind: 'IMAGE', files: kept, cleaned, text: parts.join('\n\n'), dishPhoto: dishFile, ...sourceExtra });
    if (dish) out.dishPhotoBlob = dish.blob;
    return this.withPhotoCandidates(out, onStatus);
  }
  async fromPdf(file, onStatus) {
    onStatus('Opening the PDF…');
    let r;
    try { onStatus('Reading the PDF…'); r = await this.ocr.recognizePdf(file); r = await this.preferCleanText(file, r, onStatus); } catch (e) { throw new ImportFailure((e.message || 'That PDF could not be opened.') + ' You can still use Paste or Type Recipe.', { retryable: true }); }
    const read = this.ocrDraft(r.text);
    const d0 = r.notes?.length ? { ...read, warnings: [...read.warnings, ...r.notes.map((n) => warn('recipe', n, Severity.INFO))] } : read;
    let name = null; if (this.originals) { try { name = await this.originals.saveFile(file, 'pdf'); } catch { /* ignore */ } }
    let cleaned = [];
    if (this.originals) {
      try { const pg = await renderPdfPage(file, 0); if (pg) cleaned = [await this.originals.saveFile(pg, 'jpg')]; } catch { /* optional */ }
    }
    let d = this.withSource(d0, { kind: 'PDF', files: name ? [name] : [], cleaned, text: r.extra ? `${r.text}\n\n--- Another recipe on the same page ---\n\n${r.extra}` : r.text, dishPhoto: null });
    onStatus('Checking for pictures inside the PDF…'); d.pdfImages = await (this.ocr.extractPdfImages?.(file) || []);
    d = await this.withPhotoCandidates(d, onStatus);
    return r.pages >= 6 ? { ...d, warnings: [...d.warnings, warn('recipe', 'Only the first 6 pages were read.', Severity.INFO)] } : d;
  }
  async preferCleanText(file, r, onStatus) {
    if (!Text.looksGarbled(r.text)) return r;
    try {
      onStatus('Checking the text against the page picture…');
      const o = await this.ocr.recognizePdf(file, { forceOcr: true });
      if (o.text.trim().length >= r.text.trim().length * 0.6) return o;
    } catch { /* keep the text layer */ }
    return r;
  }
  async fromFile(f, onStatus) {
    const mime = f.mime || f.file.type || ''; const name = (f.file.name || '').toLowerCase();
    if (mime === 'application/pdf' || name.endsWith('.pdf')) return this.fromPdf(f.file, onStatus);
    if (mime.startsWith('image/') || /\.(jpe?g|png|heic|heif|webp)$/.test(name)) return this.fromImages([f.file], onStatus);
    if (f.file.size > 5_000_000) throw new ImportFailure('That file is too large.');
    if (mime.includes('html') || name.endsWith('.html') || name.endsWith('.htm')) { const html = await f.file.text(); return this.withSource(Web.extract(html, null), { kind: 'WEB', text: pageText(html) }); }
    if (mime.startsWith('text/') || name.endsWith('.txt') || name.endsWith('.md')) { const t = await f.file.text(); return this.withSource(Text.parse(t), { kind: 'TEXT', text: t.slice(0, 2_000_000) }); }
    throw new ImportFailure("This file type isn’t supported yet. Supported: PDF, images, text and web pages.");
  }
}
