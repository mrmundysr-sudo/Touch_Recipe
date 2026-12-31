// Paste Recipe URL when the page has no usable recipe data: the page opens in the in-app browser and the person selects the recipe's own
// words on the live page, colour-coded by category (rules: engine/livesel.js; page side: tools/swift/livepage.js). What they select goes
// to the same place as the blue-word review's result: the draft is made with importer.fromMarkup and handed to Recipe Rescue.
import { BrowserNative } from '../data/browser.js';
import { linesToText } from '../engine/livesel.js';
import { Routes } from '../ui/nav.js';
import { NO_ROOM } from '../data/atwork.js';

const hostOf = (u) => { try { return new URL(u).hostname.replace(/^www\./, ''); } catch { return ''; } };

/**
 * @param base the draft found while checking the page for recipe data (its details and pictures are used when the person stayed on that site), or null
 * @param ui { status(msg), done(moved), fail(msg), whole(page) }: the import screen's own progress card; `whole` takes a page that was brought in as it is
 * @param ask what the browser should offer (see BrowserNative.openLive)
 * @returns 'opened' (Rescue is showing), 'closed' (the person left the browser without selecting) or 'empty' (nothing was selected)
 */
export async function liveImport(ctx, nav, { url = '', base = null, ui, native = new BrowserNative(), job = { cancelled: false }, ask = {} }) {
  const cap = await native.openLive(url, ask);
  if (!cap) return 'closed';
  if (cap.html) { await ui.whole(cap); return 'opened'; }
  const text = linesToText(cap.lines);
  if (!text.trim()) { ui.fail('Nothing was selected, so there was nothing to make a recipe from. Try again, or use Paste or Type Recipe.'); return 'empty'; }
  ui.status('Making your recipe…');
  const sameSite = base && hostOf(cap.url) && hostOf(cap.url) === hostOf((base.recipe && base.recipe.sourceUrl) || url);
  let draft = await ctx.importer.fromMarkup(text, { kind: 'WEB', url: cap.url || url || null, title: cap.title, pageText: text, ...(sameSite ? { base } : {}),
    markup: { live: true, lines: cap.lines.length, words: cap.count, categories: [...new Set(cap.lines.map((l) => l.cat))] } }, (m) => ui.status(m));
  if (job.cancelled) return 'closed';
  draft = await ctx.importer.withPhotoCandidates(draft, (m) => ui.status(m));
  if (job.cancelled) return 'closed';
  const got = await ctx.importSession.receive({ ...draft, helpNotes: [] }, ctx.photos, cap.url || url);
  if (!got) { ui.fail(NO_ROOM); return 'full'; }
  ui.done(got.moved);
  nav.go(Routes.RESCUE, {});
  return 'opened';
}
