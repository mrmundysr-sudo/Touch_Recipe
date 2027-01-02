// What the person is in the middle of: a recipe that was brought in and not looked over yet, and a recipe being written or changed. Both are on
// the phone a moment after every change, so a phone call, a flat battery or iOS closing the app never costs a recipe. There is one of each; when
// another begins, the one before it moves to Unfinished recipes instead of being dropped. They lie beside the unfinished recipes, so the second
// copy and a backup have them, too. Port of ImportSession (AppContainer.kt) and data/EditorStore.kt.
import { Recipe, Severity, warn } from '../engine/models.js';
import { hasWords } from '../engine/editrows.js';
import { draftFromImport, emptySource, newDraft, openName, sourceIsEmpty } from '../engine/rescue.js';
import { NOW } from './drafts.js';

class Kept {
  constructor(drafts, name, clock) { this.drafts = drafts; this.id = NOW + name; this.clock = clock; this.queue = Promise.resolve(true); }
  /** One after the other, so what was written last is what stays. -> false when the phone could not keep it. */
  _then(work) { return (this.queue = this.queue.then(work).then(() => true, (e) => { console.warn('What is being worked on could not be kept', e); return false; })); }
}
const address = (u) => (u ?? '').trim().replace(/^https?:\/\/(www\.)?/i, '').replace(/\/+$/, '').toLowerCase();

/** The recipe being written or changed: { editId, recipe, sourceText, source, imageCandidates, helpNotes, savedAt }. `editId` is null for a new one. */
export class EditorStore extends Kept {
  constructor(drafts, clock = () => Date.now()) { super(drafts, 'edit', clock); this.open = null; }
  async load() { const d = await this.drafts.get(this.id); if (d) this.open = { editId: d.recipeId ?? null, recipe: Recipe(d.recipe), sourceText: d.sourceText ?? '', source: d.source ?? emptySource(), imageCandidates: d.imageCandidates ?? [], helpNotes: d.helpNotes ?? [], savedAt: d.updatedAt }; }
  _unfinished(e) { return { ...newDraft({ id: openName(e.recipe), recipe: e.recipe, source: e.source, recipeId: e.editId, imageCandidates: e.imageCandidates, helpNotes: e.helpNotes ?? [], createdAt: e.savedAt, updatedAt: e.savedAt }), by: 'review', sourceText: e.sourceText }; }
  _keep() { const d = this._unfinished(this.open); return this._then(() => this.drafts.put({ ...d, id: this.id, key: d.id })); }
  /** -> false when it could not be kept: the phone is full, or another recipe that is still open could not be put aside. It is never written over that one. */
  async save(e) {
    if (!hasWords(e.recipe) && sourceIsEmpty(e.source)) return this.queue;
    while (this.open && (this.open.editId !== e.editId || this.open.recipe.id !== e.recipe.id)) if (!(await this.setAside())) return false;
    this.open = { ...e, savedAt: this.clock() }; return this._keep();
  }
  /** What was being written for this recipe (null: a new one), or null when there is nothing. */
  find(editId = null) { return this.open && this.open.editId === editId ? this.open : null; }
  /** Whether the recipe that is open is the one that was brought in as `draft`, being looked over. */
  isOf(draft) { return !!draft && !!this.open && !this.open.editId && this.open.recipe.id === draft.recipe.id; }
  /** Saved or discarded: there is nothing to come back to. */
  clear() { this.open = null; return this._then(() => this.drafts.drop(this.id)); }
  /** Another recipe is about to be written: the one before it is kept with the unfinished recipes. -> false when it could not be stored there; then it stays open. */
  setAside() { return this._then(async () => { const e = this.open; if (!e) return; await this.drafts.add(this._unfinished(e)); this.open = null; await this.drafts.drop(this.id); }); }
  /** One of the unfinished recipes is written on again, as a change to `editId` or as a new recipe. -> false when there was no room for that. */
  async takeUp(d, editId = null) {
    if (!(await this.setAside())) return false;
    this.open = { editId, recipe: Recipe(d.recipe), sourceText: d.sourceText ?? d.recipe.sourceName ?? d.recipe.sourceUrl ?? '', source: d.source ?? emptySource(), imageCandidates: d.imageCandidates ?? [], helpNotes: d.helpNotes ?? [], savedAt: this.clock() };
    if (!(await this._keep())) { this.open = null; return false; }
    await this.drafts.discard(d.id, { keepFiles: true }); return true;
  }
}

/** A recipe that was brought in and waits to be looked over. Setting `draft` puts it on the phone; its picture is named first, in `photoFile`. */
export class ImportSession extends Kept {
  constructor(drafts, editor, clock = () => Date.now()) { super(drafts, 'import', clock); this.editor = editor; this._draft = null; this.photoFile = null; this.photos = null; }
  get draft() { return this._draft; }
  set draft(d) {
    this._draft = d; if (!d) return; const { method, confidence, warnings, unplaced } = d, at = this.clock(), u = draftFromImport(d, this.photoFile);
    this._then(() => this.drafts.put({ ...u, id: this.id, key: u.id, createdAt: at, updatedAt: at, arrived: { method, confidence, warnings, unplaced } }));
  }
  /** After the app was closed with a recipe still waiting. */
  async load() { const d = await this.drafts.get(this.id); if (!d?.arrived) return; this._draft = { recipe: Recipe(d.recipe), source: d.source, helpNotes: d.helpNotes, imageCandidates: d.imageCandidates, ...d.arrived }; this.photoFile = d.recipe.photo ?? null; }
  /** Saved, or thrown away. */
  clear() { this._draft = this.photoFile = this.photos = null; return this._then(() => this.drafts.drop(this.id)); }
  /** Moves it to the unfinished recipes, once, however often it is asked for. -> the unfinished recipe, or null when it could not be stored; then it still waits here. */
  setAside() { return (this._moving ??= this._setAside().finally(() => { this._moving = null; })); }
  async _setAside() { const d = this._draft; if (!d) return null; let u = null; await this._then(async () => { u = await this.drafts.add(draftFromImport(d, this.photoFile)); }); if (u) await this.clear(); return u; }
  /** Another recipe is on its way: the one that waits is kept with the unfinished recipes. The same page read once more replaces it. -> its title when it was put aside */
  async makeRoom(url = null) {
    const d = this._draft; if (!d) return null; const title = d.recipe.title.trim() || 'The recipe you brought in before';
    if (this.editor.isOf(d)) { if (!(await this.editor.setAside())) return null; await this.clear(); return title; }   // already being looked over: what was corrected is what is kept
    if ((url && address(url) === address(d.source?.url)) || (!hasWords(d.recipe) && sourceIsEmpty(d.source))) { await this.clear(); return null; }
    return (await this.setAside()) ? title : null;
  }
  /**
   * A recipe that was just read takes its place here, with its picture; the one that still waited is put aside first.
   * -> { draft, moved: the title of the one put aside, or null }, or null when that one could not be put aside: then it still waits, and nothing was replaced.
   */
  async receive(draft, photoStore, url = null) {
    const moved = await this.makeRoom(url ?? draft.source?.url ?? null); if (this._draft) return null;
    const blob = draft.photos?.candidates?.find((c) => c.id === draft.photos.selectedId)?.blob || draft.dishPhotoBlob || null, file = blob ? await photoStore.saveBlob(blob).catch(() => null) : null;
    const d = blob && !file ? { ...draft, warnings: [...draft.warnings, warn('photo', 'The picture from the source couldn’t be saved. You can choose another or add your own.', Severity.WARNING)] } : draft;
    this.photos = draft.photos || null; this.photoFile = file; this.draft = d; return { draft: d, moved };
  }
}
/** Said when [receive] had no room. */
export const NO_ROOM = 'The recipe you brought in before still waits and couldn’t be put aside, so this one was not taken. The phone may be full. Nothing was lost.';
/** A recipe that was saved on a phone without room. What it was made from is kept until it is stored. */
export const NOT_YET = 'It’s in your collection, but not stored on this phone yet. The phone may be full. Please leave the app open.';
