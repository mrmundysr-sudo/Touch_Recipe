// Port of data/SafetyCopies.kt: copies of the whole library made by the app itself just before something big happens, so one tap can bring it
// back. They stay on this phone and hold the words, plans and lists, which original belongs to which recipe, and the unfinished recipes; pictures
// and originals stay where they are, and the clean-up keeps every one a copy needs.
import { photoFiles } from '../engine/models.js';
import { allFiles } from '../engine/rescue.js';
import { oneAtATime, takeBack } from './files.js';

export const SAFETY = { BEFORE_RESTORE: 'Before a backup replaced your recipes', BEFORE_DELETE_ALL: 'Before everything was deleted', AFTER_UPDATE: 'When the app was updated', DAILY: 'At the start of the day' };
const KEEP = 5, KEEP_DAILY = 3;

export class SafetyCopies {
  constructor({ repo, prefs, drafts, clock = () => Date.now() }) { Object.assign(this, { repo, prefs, drafts, backend: repo.backend, clock }); }
  /** Null when there is nothing to protect yet. Throws when the copy cannot be stored: what was to follow must then not happen. */
  async make(reason) {
    const unfinished = await this.drafts.begun(); if (!this.repo.hasAnything() && !unfinished.length) return null;
    const originals = (await this.drafts.allLinked()).map(({ recipeId, source, helpNotes }) => ({ recipeId, source, helpNotes }));
    const at = this.clock(), recipes = this.repo.recipeCount(), id = `${String(at).padStart(15, '0')}-${reason}-${recipes}`;
    await this.backend.putCopy(id, JSON.stringify({ at, state: this.repo.state, preferences: this.prefs.exportable(), originals, unfinished }));
    const all = await this.all(); for (const [daily, keep] of [[true, KEEP_DAILY], [false, KEEP]]) for (const c of all.filter((x) => (x.reason === 'DAILY') === daily).slice(keep)) await this.backend.deleteCopy(c.id);
    return { id, at, reason, recipes };
  }
  /** Newest first. */
  async all() {
    return (await this.backend.copyIds()).map((id) => { const m = /^(\d+)-([A-Z_]+)-(\d+)$/.exec(id); return m && SAFETY[m[2]] ? { id, at: Number(m[1]), reason: m[2], recipes: Number(m[3]) } : null; }).filter(Boolean).sort((a, b) => b.at - a.at || (a.id < b.id ? 1 : -1));
  }
  async _open(id) { const t = await this.backend.getCopy(id); return t ? { originals: [], unfinished: [], ...JSON.parse(t) } : null; }
  /** Brings the library back as it was then. What is here now is kept as a safety copy too, so this can be undone the same way. All of it, or none. */
  restore(id) { return oneAtATime(() => this._restore(id)); }
  async _restore(id) {
    const c = await this._open(id), back = []; if (!c) return null;
    await this.make('BEFORE_RESTORE');
    try { await this.drafts.bringIn(c.originals, c.unfinished, back); if (!(await this.repo.replaceAll(c.state))) throw new Error('not stored'); } catch (e) { await takeBack(back); throw e; }
    try { await this.drafts.replaceOriginals(c.originals); this.prefs.restore(c.preferences ?? {}); } catch (e) { console.error('after the copy was brought back', e); }   // the recipes are here now
    return { recipes: this.repo.recipeCount() };
  }
  /** The files the copies still need, by name. -> { photos, originals } */
  async needed() {
    const photos = new Set(), originals = new Set();
    for (const { id } of await this.all()) {
      const c = await this._open(id); if (!c) continue; const { recipes = {}, cookbooks = {} } = c.state;
      for (const r of [...Object.values(recipes), ...c.unfinished.map((d) => d.recipe)]) photoFiles(r).forEach((n) => photos.add(n));
      for (const b of Object.values(cookbooks)) if (b.cover) photos.add(b.cover);
      for (const o of [...c.originals, ...c.unfinished]) allFiles(o.source).forEach((n) => originals.add(n));
    }
    return { photos, originals };
  }
  async eraseAll() { for (const id of await this.backend.copyIds()) await this.backend.deleteCopy(id); }
}
