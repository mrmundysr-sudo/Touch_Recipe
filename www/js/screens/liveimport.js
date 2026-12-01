// Paste Recipe URL when the page has no usable recipe data: the page opens in the in-app browser and the person selects the recipe's own
// words on the live page, colour-coded by category (rules: engine/livesel.js; page side: tools/swift/livepage.js). What they select goes
// to the same place as the blue-word review's result: the draft is made with importer.fromMarkup and handed to Recipe Rescue.
import { BrowserNative } from '../data/browser.js';
import { linesToText } from '../engine/livesel.js';
import { Routes } from '../ui/nav.js';

const hostOf = (u) => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };

/**
 * @param base the draft found while checking the page for recipe data (its details and pictures are used when the person stayed on that site), or null
 * @param ui { status(msg), done(), fail(msg) }: the import screen's own progress card
 * @returns 'opened' (Rescue is showing), 'closed' (the person left the browser without selecting) or 'empty' (nothing was selected)
 */
export async function liveImport(ctx, nav, { url = '', base = null, ui, native = new BrowserNative(), job = { cancelled: false } }) {
  const cap = await native.openLive(url);
  if (!cap) return 'closed';
  const text = linesToText(cap.lines);
  if (!text.trim()) { ui.fail('Nothing was selected, so there was nothing to make a recipe from. Try again, or use Paste or Type Recipe.'); return 'empty'; }
  ui.status('Making your recipe…');
  const sameSite = base && hostOf(cap.url) && hostOf(cap.url) === hostOf((base.recipe && base.recipe.sourceUrl) || url);
  let draft = await ctx.importer.fromMarkup(text, { kind: 'WEB', url: cap.url || url || null, pageText: text, ...(sameSite ? { base } : {}),
    markup: { live: true, lines: cap.lines.length, words: cap.count, categories: [...new Set(cap.lines.map((l) => l.cat))] } }, (m) => ui.status(m));
  if (job.cancelled) return 'closed';
  ctx.importSession.clear();
  draft = await ctx.importer.withPhotoCandidates(draft, (m) => ui.status(m));
  ctx.importSession.photos = draft.photos || null;
  const selectedPhoto = draft.photos?.candidates?.find((c) => c.id === draft.photos.selectedId);
  const sourcePhoto = selectedPhoto?.blob || draft.dishPhotoBlob;
  if (sourcePhoto) ctx.importSession.photoFile = await ctx.photos.saveBlob(sourcePhoto);
  ctx.importSession.draft = { ...draft, helpNotes: [] };
  ui.done();
  nav.go(Routes.RESCUE, {});
  return 'opened';
}
