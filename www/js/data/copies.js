// Port of data/SafetyCopies.kt: copies of the whole library made by the app itself just before something big happens, so one tap can bring it
// back. They stay on this phone and hold the words, plans and lists; pictures stay where they are, and the clean-up keeps every one a copy needs.
import { photoFiles } from '../engine/models.js';

export const SAFETY = { BEFORE_RESTORE: 'Before a backup replaced your recipes', BEFORE_DELETE_ALL: 'Before everything was deleted', AFTER_UPDATE: 'When the app was updated', DAILY: 'At the start of the day' };
const KEEP = 5, KEEP_DAILY = 3;

export class SafetyCopies {
  constructor({ repo, prefs, clock = () => Date.now() }) { Object.assign(this, { repo, prefs, backend: repo.backend, clock }); }
  /** Null when there is nothing to protect yet. Throws when the copy cannot be stored: what was to follow must then not happen. */
  async make(reason) {
    if (!this.repo.hasAnything()) return null;
    const at = this.clock(), recipes = this.repo.recipeCount(), id = `${String(at).padStart(15, '0')}-${reason}-${recipes}`;
    await this.backend.putCopy(id, JSON.stringify({ at, state: this.repo.state, preferences: this.prefs.exportable() }));
    const all = await this.all(); for (const [daily, keep] of [[true, KEEP_DAILY], [false, KEEP]]) for (const c of all.filter((x) => (x.reason === 'DAILY') === daily).slice(keep)) await this.backend.deleteCopy(c.id);
    return { id, at, reason, recipes };
  }
  /** Newest first. */
  async all() {
    return (await this.backend.copyIds()).map((id) => { const m = /^(\d+)-([A-Z_]+)-(\d+)$/.exec(id); return m && SAFETY[m[2]] ? { id, at: Number(m[1]), reason: m[2], recipes: Number(m[3]) } : null; }).filter(Boolean).sort((a, b) => b.at - a.at || (a.id < b.id ? 1 : -1));
  }
  async _open(id) { const t = await this.backend.getCopy(id); return t ? JSON.parse(t) : null; }
  /** Brings the library back as it was then. What is here now is kept as a safety copy too, so this can be undone the same way. */
  async restore(id) {
    const c = await this._open(id); if (!c) return null;
    await this.make('BEFORE_RESTORE'); if (!(await this.repo.replaceAll(c.state))) throw new Error('not stored');
    this.prefs.restore(c.preferences ?? {}); return { recipes: this.repo.recipeCount() };
  }
  /** The picture names the copies still need. */
  async photosNeeded() {
    const out = new Set();
    for (const { id } of await this.all()) { const s = (await this._open(id))?.state; for (const r of Object.values(s?.recipes ?? {})) photoFiles(r).forEach((n) => out.add(n)); for (const b of Object.values(s?.cookbooks ?? {})) if (b.cover) out.add(b.cover); }
    return out;
  }
  async eraseAll() { for (const id of await this.backend.copyIds()) await this.backend.deleteCopy(id); }
}
