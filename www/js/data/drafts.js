// Port of data/DraftStore.kt: unfinished recipes (Recipe Rescue drafts) and the kept originals. Private, on-device only.
// A draft stays until the user turns it into a recipe or discards it; the original files it was made from are kept with it
// and, once a recipe is saved from the draft, with that recipe (until the user removes them).
import { newId } from '../engine/models.js';
import { emptySource, allFiles } from '../engine/rescue.js';
import { isPlainId } from './files.js';

/** What is being worked on at this moment lies beside the unfinished recipes under these names (data/atwork.js). */
export const NOW = 'now:';
const linkOf = (recipeId, source, helpNotes = []) => ({ id: 'link:' + recipeId, recipeId, source, helpNotes });

export class DraftStore {
  constructor(backend, clock = () => Date.now()) { this.backend = backend; this.clock = clock; this.subs = new Set(); this.urls = new Map(); this.asked = Promise.resolve(); }
  subscribe(f) { this.subs.add(f); return () => this.subs.delete(f); }
  _changed() { this.subs.forEach((f) => { try { f(); } catch (e) { console.error(e); } }); }

  async save(draft) {
    const now = this.clock();
    const d = { ...draft, createdAt: draft.createdAt || now, updatedAt: now };
    await this.backend.putDraft(d.id, d); this._changed(); return d;
  }
  async get(id) { return this.backend.getDraft(id); }
  /** As it is, with its own name and times. */
  async put(d) { await this.backend.putDraft(d.id, d); this._changed(); }
  /** It goes from the list, and its files stay: a recipe has them now. */
  async drop(id) { await this.backend.deleteDraft(id); this._changed(); }
  /** Under its own name, or a new one when something else has that already. */
  async add(d) { const now = this.clock(), x = { ...d, createdAt: d.createdAt || now, updatedAt: d.updatedAt || now }; if (await this.backend.getDraft(d.id)) x.id = newId(); await this.put(x); return x; }
  /** Unfinished recipes, newest first. `all` includes what is being worked on at this moment. */
  async list({ all = false } = {}) {
    const out = [];
    for (const id of await this.backend.draftIds()) { if (String(id).startsWith('link:') || (!all && String(id).startsWith(NOW))) continue; const d = await this.backend.getDraft(id); if (d) out.push(d); }
    return out.sort((a, b) => b.updatedAt - a.updatedAt);
  }
  async count() { return (await this.list()).length; }
  /** Everything that was begun, each recipe once and under its own name: of an import that is being looked over, the corrected one. */
  async begun() {
    const names = new Set(), all = await this.list({ all: true });
    return all.sort((a, b) => (a.by ? 0 : 1) - (b.by ? 0 : 1)).map(({ key, arrived, ...d }) => ({ ...d, id: key ?? d.id, undo: [], redo: [] })).filter((d) => !names.has(d.id) && names.add(d.id));
  }
  /** Brings in what a backup has and this phone lacks: originals of recipes, and unfinished ones. How to take each away again is added to `back`. */
  async bringIn(originals, unfinished, back) {
    const put = async (id, d) => { await this.backend.putDraft(id, d); back.push(async () => { await this.backend.deleteDraft(id); this._changed(); }); };
    const open = new Set((await this.list({ all: true })).map((d) => d.key).filter(Boolean));   // still being written here: it is not added a second time
    for (const o of originals) if (isPlainId(o.recipeId) && !(await this.forRecipe(o.recipeId))) await put(`link:${o.recipeId}`, linkOf(o.recipeId, o.source, o.helpNotes));
    for (const d of unfinished) { const id = isPlainId(d.id) ? d.id : newId(); if (!open.has(id) && !(await this.get(id))) await put(id, { ...d, id }); }
    this._changed();
  }
  /** "Replace": where a recipe has another original here, the one from the backup takes its place. */
  async replaceOriginals(originals) {
    for (const o of originals) { const mine = await this.forRecipe(o.recipeId), said = (x) => JSON.stringify([x.source, x.helpNotes ?? []]); if (mine && said(mine) !== said(o)) await this.link(o.recipeId, o.source, o.helpNotes); }
  }
  /** Removes the draft; its original files go too unless a saved recipe, or something else that was begun, still needs them. */
  async discard(id, { keepFiles = false } = {}) {
    const d = await this.backend.getDraft(id); if (!d) return;
    await this.backend.deleteDraft(id);
    if (!keepFiles) await this.deleteSourceFiles(d.source);
    this._changed();
  }
  // ---- original kept with a saved recipe: { recipeId, source, helpNotes }, stored under "link:<recipeId>"
  async forRecipe(recipeId) { return this.backend.getDraft('link:' + recipeId); }
  async link(recipeId, source, helpNotes = []) { await this.backend.putDraft('link:' + recipeId, linkOf(recipeId, source, helpNotes)); this._changed(); }
  /** One after the other: of two questions that are ticked quickly, both are answered. */
  updateHelp(recipeId, f) {
    const change = async () => { const o = await this.forRecipe(recipeId); if (o) await this.link(recipeId, o.source, f(o.helpNotes || [])); };
    return (this.asked = this.asked.then(change, change));
  }
  /** Removes the kept original of a recipe (and its files) when the user asks, or when the recipe is deleted. */
  async unlink(recipeId) { const o = await this.forRecipe(recipeId); if (!o) return; await this.backend.deleteDraft('link:' + recipeId); await this.deleteSourceFiles(o.source); this._changed(); }
  /** The files are removed; the text, the address and the questions stay. On a phone without room, where this is wanted most, the note about it cannot be written
   *  first. Then the files go first and make room for it, and the old note, with the text in it, stays until the new one is there. */
  async removeFiles(recipeId) {
    const o = await this.forRecipe(recipeId); if (!o) return; let noted = true;
    const note = () => this.link(recipeId, { ...o.source, files: [], cleaned: [], dishPhoto: null }, o.helpNotes || []);
    try { await note(); } catch (e) { noted = false; console.warn('No room to note that the files go, so they go first', e); }
    await this.deleteSourceFiles(o.source, 'link:' + recipeId); if (!noted) await note();
  }
  async allLinked() { const out = []; for (const id of await this.backend.draftIds()) if (String(id).startsWith('link:')) { const d = await this.backend.getDraft(id); if (d) out.push(d); } return out; }
  /** Disk used by kept originals, in bytes. */
  async bytesUsed() { let n = 0; for (const name of await this.backend.originalNames()) n += (await this.backend.getOriginal(name))?.size || 0; return n; }
  async bytesOf(source) { let n = 0; for (const name of allFiles(source || emptySource())) n += (await this.backend.getOriginal(name))?.size || 0; return n; }

  // ---- kept original files (page pictures, PDFs, cleaned copies, the dish photo)
  async saveFile(blob, ext = 'bin') { const name = `${newId()}.${ext}`; await this.backend.putOriginal(name, blob); return name; }
  async file(name) { return name ? this.backend.getOriginal(name) : null; }
  async url(name) {
    if (!name) return null; if (this.urls.has(name)) return this.urls.get(name);
    const b = await this.backend.getOriginal(name); if (!b) return null;
    const u = URL.createObjectURL(b); this.urls.set(name, u); return u;
  }
  async deleteFile(name) { if (!name) return; await this.backend.deleteOriginal(name); const u = this.urls.get(name); if (u) { URL.revokeObjectURL(u); this.urls.delete(name); } }
  forgetUrls() { for (const u of this.urls.values()) URL.revokeObjectURL(u); this.urls.clear(); }
  /** Only those that nothing here refers to any more. `but`: what lets go of them and may still name them. */
  async deleteSourceFiles(source, but = null) {
    const gone = new Set(allFiles(source || emptySource())); if (!gone.size) return;
    for (const id of await this.backend.draftIds()) if (id !== but) for (const f of allFiles((await this.backend.getDraft(id))?.source || emptySource())) gone.delete(f);
    for (const f of gone) await this.deleteFile(f);
  }
}
