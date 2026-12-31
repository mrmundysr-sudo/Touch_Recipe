// Port of data/Housekeeping.kt. Knows which files are still needed. Removing files is always the last step, and only ever of files nothing refers to.
import { photoFiles } from '../engine/models.js';
import { allFiles } from '../engine/rescue.js';
import { forgetAllWords, unsavedPhotos } from './unsaved.js';

const DAY = 24 * 3600 * 1000, ORIGINAL = 'original/';
export class Housekeeping {
  constructor(ctx, clock = () => Date.now()) { this.c = ctx; this.clock = clock; }
  /** Every picture used by a recipe, an earlier version, a deleted recipe, a cookbook, an unfinished recipe, an open import, a memory still being written, or a safety copy. */
  async photosInUse() {
    const { repo, drafts, copies, importSession: s } = this.c, out = await repo.photoNames(), add = (r) => r && photoFiles(r).forEach((n) => out.add(n));
    for (const d of await drafts.list({ all: true })) [d.recipe, ...(d.undo ?? []), ...(d.redo ?? [])].forEach(add);
    add(s?.draft?.recipe); [s?.photoFile, s?.draft?.suggestedPhoto].filter(Boolean).forEach((n) => out.add(n));
    for (const n of [...(await copies.photosNeeded()), ...unsavedPhotos()]) out.add(n);
    return out;
  }
  /** Kept originals in use: those of recipes that are here or in Recently deleted, and of unfinished recipes. */
  async originalsInUse() { const out = new Set(), { drafts } = this.c; for (const o of [...(await drafts.allLinked()), ...(await drafts.list({ all: true }))]) allFiles(o.source).forEach((n) => out.add(n)); return out; }

  /** After the app has started, quietly: a safety copy after an update and at the start of a day, and a tidy of pictures nothing has used for two days. */
  async upkeep(version = '') {
    const { repo, prefs, copies, photos } = this.c, now = this.clock(); if (repo.trouble) return;
    if (version && prefs.lastVersion !== version) { if (repo.hasAnything()) await copies.make('AFTER_UPDATE'); prefs.lastVersion = version; prefs.dailyCopyAt = now; }
    else if (now - prefs.dailyCopyAt > DAY && repo.hasAnything()) { await copies.make('DAILY'); prefs.dailyCopyAt = now; }
    if (now - prefs.tidiedAt < 2 * DAY) return;
    const used = await this.photosInUse(), kept = await this.originalsInUse(), before = new Set(prefs.idlePhotos), { drafts } = this.c;
    // files of imports that were thrown away, too; a file must have been idle at the last tidy already
    const idle = [...(await photos.all()).filter((n) => !used.has(n)), ...(await drafts.backend.originalNames()).filter((n) => !kept.has(n)).map((n) => ORIGINAL + n)];
    for (const n of idle) if (before.has(n)) await (n.startsWith(ORIGINAL) ? drafts.deleteFile(n.slice(ORIGINAL.length)) : photos.delete(n));
    prefs.idlePhotos = idle.filter((n) => !before.has(n)); prefs.tidiedAt = now;
  }
  /** "Remove for good" in Recently deleted: the recipes, their earlier versions, their pictures and their originals. */
  async removeForGood(keptIds) {
    const { repo, drafts, photos } = this.c, gone = await repo.forgetDeleted(keptIds); await repo.flush(); const used = await this.photosInUse();
    for (const n of new Set(gone.flatMap((k) => photoFiles(k.recipe)))) if (!used.has(n)) await photos.delete(n);
    for (const k of gone) if (!repo.recipe(k.recipeId)) await drafts.unlink(k.recipeId);
  }
  /** "Delete everything". With `keepCopy` a safety copy is made first, and the pictures it needs stay with it. Without it, nothing the person made is left. */
  async eraseEverything(keepCopy) {
    const { repo, drafts, photos, copies, prefs, backend, importSession, editor, secondCopy } = this.c, copy = keepCopy ? await copies.make('BEFORE_DELETE_ALL') : null;
    await repo.wipeUserData(); forgetAllWords(); prefs.saveTimers([]); await importSession?.clear(); await editor?.clear(); prefs.forgetBackup();
    if (!copy) { await copies.eraseAll(); await backend.clearDrafts(); await backend.clearOriginals(); await backend.clearPhotos(); await backend.clearCoupons(); photos.forgetUrls(); drafts.forgetUrls(); prefs.idlePhotos = []; }
    drafts._changed(); await secondCopy?.write({ empty: !copy }); await this.c.browser?.forgetVisits(); return copy;
  }
}
