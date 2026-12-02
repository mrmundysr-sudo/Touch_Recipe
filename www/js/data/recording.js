// Screen-recording import, app side: talks to the native bridge (tools/patch_ios.py), chooses the frames, reads each one twice
// (as it is, and contrast-enhanced), merges the reads, joins the frames and makes the first guess at where the recipe is.
// Everything stays on the device. The native bridge is injectable so the whole flow runs in tests.
import { plugin, cap } from './native.js';
import { mergeReads, splitWords } from '../engine/readmerge.js';
import { selectFrames } from '../engine/frameselect.js';
import { buildDocument } from '../engine/framejoin.js';
import { guessRecipe } from '../engine/recipeguess.js';

export class RecordingCancelled extends Error { constructor() { super('cancelled'); this.name = 'RecordingCancelled'; } }
export class RecordingFailure extends Error { constructor(message) { super(message); this.name = 'RecordingFailure'; this.userMessage = message; } }

/** The native side of the import. `video` is the injected plugin in tests, the Capacitor plugin in the app. */
export class RecordingNative {
  constructor(video = null) { this._video = video; }
  get video() { return this._video || plugin('TouchRecipeVideo'); }
  get available() { return !!this.video; }
  async pickVideo() { const r = await this.video.pickVideo(); return r && !r.cancelled && r.path ? r.path : null; }
  async extract(path, opts = {}) { return this.video.extractCandidates({ path, ...opts }); }
  async recognize(path, variant, opts = {}) { return this.video.recognizeFile({ path, variant, ...opts }); }
  /** The phone's own dictionary: [{ bad, guesses }] for each word, in order. Nothing leaves the phone. */
  async spell(words) { const r = await this.video.spellCheck({ words }); return (r && r.items) || []; }
  /** Writes a picture the app already has (base64) to a temporary file; returns its path. */
  async saveImage(b64, ext = 'jpg') { const r = await this.video.saveImage({ image: b64, ext }); return r && r.path ? r.path : null; }
  async cleanup(paths) { const p = (paths || []).filter(Boolean); if (!p.length) return 0; try { return (await this.video.deleteFiles({ paths: p })).deleted || 0; } catch { return 0; } }
  /** A URL the web view can show for a temporary file. */
  fileUrl(path) { try { const c = cap(); return c && c.convertFileSrc ? c.convertFileSrc('file://' + path) : path; } catch { return path; } }
}

const box = (o) => ({ x: o.x, y: o.y, w: o.w, h: o.h });
/**
 * The bridge answers with flat x/y/w/h; the engine wants { box }. A line's words must account for every word of its text: if the reader
 * returned fewer (a word it could not place), the words are laid out again from the text so nothing can be missing from the review.
 */
export function normalizeRead(r) {
  const lines = (r.lines || []).map((l) => {
    const text = l.text || '';
    const tokens = text.split(/\s+/).filter(Boolean);
    let words = (l.words || []).map((w) => ({ text: w.text, box: box(w), ...(w.est ? { est: true } : {}) }));
    let rebuilt = false;
    if (words.length !== tokens.length || words.some((w, i) => w.text !== tokens[i])) { words = splitWords({ text, box: box(l) }).map((w) => ({ ...w, est: true })); rebuilt = true; }
    return { text, conf: l.conf, box: box(l), words, ...(Array.isArray(l.alts) && l.alts.length ? { alts: l.alts } : {}), ...(rebuilt ? { rebuilt: true } : {}), ...(l.split ? { split: l.split, tallText: l.tallText || '' } : {}) };
  });
  return { width: r.width, height: r.height, bytes: r.bytes || 0, lines };
}

/** How much trustworthy text a read found: each line counts its length times the reader's confidence. */
export const readScore = (read) => (read.lines || []).reduce((n, l) => n + (l.text || '').replace(/\s/g, '').length * (l.conf ?? 0.5), 0);

/**
 * The second read of a picture for the merge: the contrast-enhanced copy, or the evened-out copy (uneven light and pale ruled lines removed,
 * which helps photos of handwritten cards) when that one found more trustworthy text. A failed evened-out read is simply not used.
 */
export async function readSecond(native, path) {
  const [clahe, flat] = await Promise.all([native.recognize(path, 'clahe'), native.recognize(path, 'flat').catch(() => null)]);
  if (flat && readScore(normalizeRead(flat)) > readScore(normalizeRead(clahe)) * 1.05) return flat;
  return clahe;
}

/**
 * @returns {{ doc, frames, stats, temp }} doc is ready for the review screen; temp lists every temporary file to delete afterwards
 */
export async function processRecording(native, videoPath, { onStatus = () => {}, isCancelled = () => false, maxFrames = 60 } = {}) {
  const check = () => { if (isCancelled()) throw new RecordingCancelled(); };
  onStatus('Finding the pages in your recording…');
  let ex;
  try { ex = await native.extract(videoPath); } catch (e) { throw new RecordingFailure("That recording couldn't be read. Try recording again, or import screenshots instead."); }
  check();
  const cands = (ex.frames || []).map((f) => ({ ...f }));
  if (!cands.length) throw new RecordingFailure('No pictures could be taken from that recording.');
  const chosen = selectFrames(cands, { maxFrames });
  const keep = new Set(chosen.map((c) => c.file));
  const temp = { video: videoPath, dir: ex.dir || null, files: cands.map((c) => c.file) };
  await native.cleanup(cands.filter((c) => !keep.has(c.file)).map((c) => c.file));
  const frames = [], readLog = [];
  let doc, guess;
  try {
    for (let i = 0; i < chosen.length; i++) {
      check();
      const c = chosen[i];
      onStatus(`Reading page ${i + 1} of ${chosen.length}…`);
      let rawRead, claheRead;
      try { [rawRead, claheRead] = await Promise.all([native.recognize(c.file, 'raw'), native.recognize(c.file, 'clahe')]); } catch (e) { throw new RecordingFailure("Text recognition isn't available right now. You can still use Paste or Type Recipe."); }
      readLog.push({ frame: c.id, raw: true, clahe: true });
      const raw = normalizeRead(rawRead), clahe = normalizeRead(claheRead);
      const merged = mergeReads(raw, clahe);
      frames.push({ id: `f${i}`, t: c.t, file: c.file, uri: native.fileUrl(c.file), width: c.w || raw.width, height: c.h || raw.height, gapBefore: !!c.gapBefore, lines: merged.lines, mergeStats: merged.stats, reads: { raw, clahe } });
    }
    check();
    onStatus('Joining the pages and comparing the two reads…');
    doc = buildDocument(frames);
    guess = guessRecipe(doc);
  } catch (e) {
    // a failed or cancelled import leaves nothing behind
    await native.cleanup([...temp.files, temp.video]);
    throw e;
  }
  const stats = { candidates: cands.length, chosen: chosen.length, bothReadsEveryFrame: readLog.length === chosen.length && readLog.every((r) => r.raw && r.clahe), guess, seams: doc.seams.map((s) => s.method), mergeTotals: frames.reduce((a, f) => { for (const k of Object.keys(f.mergeStats)) a[k] = (a[k] || 0) + f.mergeStats[k]; return a; }, {}) };
  return { doc, frames, stats, temp };
}

/**
 * The in-app browser's pictures of the boxed part of a page, taken top to bottom with some overlap, read and joined like the stills of a
 * recording. `snaps` is [{ path, width, height }] in page order. Nothing is selected or dropped: every picture is part of the box.
 * @returns {{ doc, frames, stats, temp }} the same shape as processRecording
 */
export async function processSnapshots(native, snaps, { onStatus = () => {}, isCancelled = () => false } = {}) {
  const check = () => { if (isCancelled()) throw new RecordingCancelled(); };
  const list = (snaps || []).filter((x) => x && x.path);
  if (!list.length) throw new RecordingFailure('No pictures were taken of that page.');
  const temp = { video: null, dir: null, files: list.map((x) => x.path) };
  const frames = [];
  let doc, guess;
  try {
    for (let i = 0; i < list.length; i++) {
      check();
      onStatus(`Reading picture ${i + 1} of ${list.length}…`);
      let rawRead, claheRead;
      try { [rawRead, claheRead] = await Promise.all([native.recognize(list[i].path, 'raw'), readSecond(native, list[i].path)]); } catch (e) { throw new RecordingFailure("Text recognition isn't available right now. You can still use Paste or Type Recipe."); }
      const raw = normalizeRead(rawRead), clahe = normalizeRead(claheRead);
      const merged = mergeReads(raw, clahe);
      frames.push({ id: `f${i}`, t: i, file: list[i].path, uri: native.fileUrl(list[i].path), width: list[i].width || raw.width, height: list[i].height || raw.height, gapBefore: false, lines: merged.lines, mergeStats: merged.stats, reads: { raw, clahe } });
    }
    check();
    onStatus('Joining the pictures…');
    doc = buildDocument(frames);
    guess = guessRecipe(doc);
  } catch (e) { await native.cleanup(temp.files); throw e; }
  const stats = { candidates: list.length, chosen: list.length, bothReadsEveryFrame: true, guess, seams: doc.seams.map((x) => x.method), mergeTotals: {} };
  return { doc, frames, stats, temp };
}

/** Everything the evaluation needs, as plain JSON: both reads of every frame. Exported only when the person asks. */
export function evaluationBundle(frames, truthText = null) {
  return { version: 1, truth: truthText, frames: frames.map((f) => ({ id: f.id, t: f.t, width: f.width, height: f.height, raw: f.reads.raw, clahe: f.reads.clahe, merged: f.lines.map((l) => ({ text: l.text, source: l.source, flag: l.flag ? l.flag.type : null })) })) };
}
