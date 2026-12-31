// What each import hands to the blue-word review (screens/recording.js): how its pages are made and how the blue words become a draft.
// Photos, PDFs, links, pasted text and handwriting all end the same way: the parser places the blue text, originals are kept for pictures
// and PDFs, and a link keeps its address and the page's own details.
import { RecordingNative, processSnapshots } from '../data/recording.js';
import { buildPhotoDoc, buildPdfDoc, buildTextDoc, rowsForPage, rowsForText, canvasMeasure, lettersReady, PagesFailure } from '../data/pages.js';
import { ImportFailure } from '../data/importer.js';
import { Routes } from '../ui/nav.js';

export const markupAvailable = (native = new RecordingNative()) => native.available;

const common = (ctx, native) => ({ native });

export function photoSource(ctx, files, { native = new RecordingNative() } = {}) {
  return { ...common(ctx, native), startMessage: 'Reading your photo…',
    build: (o) => buildPhotoDoc(native, files, o),
    finishDraft: (text, { model, markup, onStatus }) => ctx.importer.fromMarkup(text, { kind: 'IMAGE', originals: model.originals, markup }, onStatus) };
}
export function pdfSource(ctx, file, { native = new RecordingNative() } = {}) {
  return { ...common(ctx, native), startMessage: 'Opening the PDF…',
    build: async (o) => { const out = await buildPdfDoc(native, file, o); return out; },
    finishDraft: (text, { model, markup, onStatus }) => ctx.importer.fromMarkup(text, { kind: 'PDF', pdf: file, pageBlobs: model.pageBlobs, markup }, onStatus) };
}
/** A link, or a saved web page: the page's recipe is blue and the rest of the page's text is there to add from. */
export function webSource(ctx, getDraft, { native = new RecordingNative(), measure = null } = {}) {
  let base = null;
  return { ...common(ctx, native), startMessage: 'Getting the page…',
    build: async (o) => {
      base = await getDraft(o.onStatus);
      o.onStatus('Laying out the page…');
      const { rows, structured } = rowsForPage(base.recipe, base.source && base.source.text);
      await lettersReady(o.letters);
      const out = buildTextDoc(rows, { guess: !structured, letters: o.letters, measure: measure || canvasMeasure(o.letters) });
      return out;
    },
    finishDraft: (text, { markup, onStatus }) => ctx.importer.fromMarkup(text, { kind: 'WEB', url: (base.source && base.source.url) || base.recipe.sourceUrl || null, pageText: base.source && base.source.text, base, markup }, onStatus) };
}
export const urlSource = (ctx, url, opts) => webSource(ctx, (onStatus) => ctx.importer.fromUrl(url, onStatus), opts);
/** `card`: the photo of a handwritten card the text was typed from (by an assistant the person used); it is kept and shown beside the lines. */
export function textSource(ctx, text, { native = new RecordingNative(), measure = null, card = null } = {}) {
  return { ...common(ctx, native), startMessage: 'Laying out your text…',
    build: async ({ letters } = {}) => { await lettersReady(letters); return buildTextDoc(rowsForText(text), { guess: true, letters, measure: measure || canvasMeasure(letters) }); },
    finishDraft: (t, { markup, onStatus }) => ctx.importer.fromMarkup(t, { kind: 'TEXT', markup, ...(card ? { card } : {}) }, onStatus) };
}
/** The in-app browser's pictures of the boxed recipe: read like a recording; the page address and title travel with the draft. */
export function browserSource(ctx, cap, { native = new RecordingNative() } = {}) {
  return { ...common(ctx, native), startMessage: 'Reading the pictures…',
    build: (o) => processSnapshots(native, cap.files, o),
    finishDraft: async (text, { markup, onStatus }) => {
      const pageBlobs = [];
      for (const snap of (cap.files || []).slice(0, 6)) {
        try { const response = await fetch(native.fileUrl(snap.path)); if (response.ok) pageBlobs.push(await response.blob()); } catch { /* screenshots are optional for photo selection */ }
      }
      return ctx.importer.fromMarkup(text, { kind: 'WEB', url: cap.url || null, pageText: text, originals: pageBlobs, markup }, onStatus);
    } };
}
/** Opens the review for a source. */
export const openMarkup = (nav, source) => nav.go(Routes.RECORDING, { ...source });
export { ImportFailure, PagesFailure };
