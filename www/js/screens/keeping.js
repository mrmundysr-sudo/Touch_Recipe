// Earlier versions of a recipe, and recipes that were deleted. Port of ui/screens/KeepingScreens.kt. Nothing here disappears by itself.
import { h } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, glyph } from '../ui/parts.js';
import { sheet, say, undoable, confirmDialog } from '../ui/widgets.js';
import { recipeGlance, recipePicture, emptyPage } from './recipeparts.js';
import { differences, KEEP_VERSIONS } from '../engine/history.js';
import { momentText } from '../engine/heritage.js';

/** A list that is read from storage and read again whenever the library changes; an older answer never replaces a newer one. */
function reading(ctx, page, read, draw) {
  let turn = 0;
  const load = async () => { const mine = ++turn, list = await read(); if (mine === turn) draw(list); };
  load(); const stop = ctx.repo.subscribe(() => load()); page.destroy = () => { turn++; stop(); };
}

/** Every earlier version of one recipe. Going back to one keeps today's as another, so nothing here can lose anything. */
export function versionsScreen(params, ctx, nav) {
  const { repo } = ctx, id = params.id, page = PaperPage({ title: 'Earlier versions', corner: 'sage_sprig', cornerWidth: 74, testid: 'versions', onBack: () => nav.backOr(Routes.DETAIL, { id }) });
  const look = (v) => sheet({ label: 'An earlier version', tall: true, content: (close) => h('div', { class: 'sheet-col' }, h('div', { class: 'sheet-scroll' }, h('h2', { class: 'sheet-title' }, v.recipe.title.trim() || 'Untitled recipe'), h('p', { class: 'sheet-note' }, `As it was before the change ${momentText(v.at)}`), recipeGlance(ctx, v.recipe)),
    h('div', { class: 'stack', style: 'padding-top:10px' }, painted('Go back to this version', async () => { close(false); const before = repo.recipe(id); await repo.returnTo(v.id); undoable('This version is the recipe again', () => before && repo.saveRecipe(before)); }, { icon: 'History', testid: 'version-restore' }), h('p', { class: 'sheet-note' }, 'Today’s version is kept here too.'))) });
  reading(ctx, page, () => repo.versions(id), (list) => {
    const now = repo.recipe(id);
    if (!now || !list.length) { page.show(emptyPage('Nothing has changed yet', 'When this recipe is changed, the way it was is kept here.')); return; }
    page.show(h('p', { class: 'soft small' }, `“${now.title}” as it was before each change, newest first. The last ${KEEP_VERSIONS} are kept.`),
      list.map((v, i) => { const next = i === 0 ? now : list[i - 1].recipe, what = differences(v.recipe, next);
        return h('button', { type: 'button', class: 'torn', 'data-testid': `version:${i}`, onclick: () => look(v) }, h('strong', { class: 'kept-when' }, `${v.kind === 'REPLACED' ? 'Replaced' : 'Changed'} ${momentText(v.at)}`), (what.length ? what : ['Small changes']).slice(0, 5).map((x) => h('span', { class: 'kept-what' }, `· ${x}`)), h('span', { class: 'more' }, 'See how it was', glyph('Chevron', 17))); }));
  });
  return page;
}

/** Deleted recipes wait here until someone removes them on purpose. */
export function deletedScreen(params, ctx, nav) {
  const { repo } = ctx, page = PaperPage({ title: 'Recently deleted', corner: 'sage_sprig', cornerWidth: 74, testid: 'deleted-list', onBack: () => nav.backOr(Routes.DRAWER) });
  const back = async (k) => { const r = await repo.bringBack(k.id); if (r) say(`“${r.title}” is back in your collection.`, { action: 'Open', onAction: () => nav.go(Routes.DETAIL, { id: r.id }), ms: 6500 }); };
  const look = (k) => sheet({ label: k.title, tall: true, content: (close) => h('div', { class: 'sheet-col' }, h('div', { class: 'sheet-scroll' }, h('h2', { class: 'sheet-title' }, k.title.trim() || 'Untitled recipe'), recipeGlance(ctx, k.recipe)), h('div', { class: 'stack', style: 'padding-top:10px' }, painted('Bring back', () => { close(false); back(k); }, { tone: 'green', icon: 'Undo' }))) });
  const forget = (list) => confirmDialog(list.length === 1 ? `Remove “${list[0].title}” for good?` : `Remove ${list.length} recipes for good?`, list.length === 1 ? 'The recipe, its story, its photos and the original card are deleted from this phone. This can’t be undone.' : 'The recipes, their stories, their photos and the original cards are deleted from this phone. This can’t be undone.', 'Remove for good',
    async () => { await ctx.housekeeping.removeForGood(list.map((k) => k.id)); say(list.length === 1 ? 'Removed for good.' : `${list.length} recipes removed for good.`); }, true);
  reading(ctx, page, () => repo.deletedRecipes(), (list) => {
    if (!list.length) { page.show(emptyPage('Nothing here', 'A recipe you delete waits here, with its story and photos, until you remove it for good.')); return; }
    page.show(h('p', { class: 'soft small' }, 'These stay until you remove them. Nothing is deleted by itself.'),
      list.map((k) => h('div', { class: 'torn', 'data-testid': `deleted:${k.recipeId}` }, h('button', { type: 'button', class: 'kept-row', onclick: () => look(k), 'aria-label': `Look at ${k.title}` }, recipePicture(ctx, { ...k.recipe, id: k.recipeId, photo: k.photo }, { cls: 'thumb' }), h('span', { class: 'words' }, h('strong', null, k.title.trim() || 'Untitled recipe'), h('small', { class: 'soft' }, `Deleted ${momentText(k.at)}`))),
        h('div', { class: 'pair', style: 'margin-top:12px' }, painted('Bring back', () => back(k), { tone: 'green', icon: 'Undo', testid: 'bring-back', cls: 'whole-words' }), painted('Remove for good', () => forget([k]), { tone: 'paper', testid: 'remove-for-good' })))),
      list.length > 1 ? inkLink(`Remove all ${list.length} for good`, () => forget(list), { icon: 'Trash' }) : null);
  });
  return page;
}
