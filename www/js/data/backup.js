// Port of core/backup/Backup.kt + data/BackupManager.kt. Same file format as the Android app (docs/BACKUP_FORMAT.md): a ZIP with data.json,
// shopping.json, photos/<file> and originals/<file>; a bare data.json is also accepted. Everything added since version 1 is optional, so files
// travel both ways between app versions and between Android and iPhone.
import { writeZip, openZip, joined } from './zip.js';
import { Recipe, Ingredient, Direction, FamilyStory, FamilyPhoto, Memory, Cookbook, Chapter, GroceryItem, normalizeRating, photoFiles, newId } from '../engine/models.js';
import { Kept, sameContent, keepingWhatOnlyIHave } from '../engine/history.js';
import { emptySource, allFiles, findings } from '../engine/rescue.js';
import { MealEntry, withId, ordered } from '../engine/meals.js';
import * as Shop from '../engine/shop/backup.js';
import { FileMaker, fromB64, toB64, saveFile, isPlainName, isPlainId, outOfSpace, oneAtATime, takeBack } from './files.js';
import { whatIsThere } from './shape.js';
export { fromB64, toB64, saveFile };

export const FORMAT = 'touch-recipe-backup', VERSION = 1;
export class BackupException extends Error {}
const td = new TextDecoder();
const NOT_OURS = 'This is not a Touch Recipe file, or it is damaged.';

const readRecipe = (r) => ({ ...Recipe(r), rating: normalizeRating(r.rating), categoryIds: r.categoryIds ?? [], ingredients: (r.ingredients ?? []).map((i) => Ingredient(i)), directions: (r.directions ?? []).map((d) => Direction(d)),
  family: r.family ? FamilyStory({ ...r.family, photos: (r.family.photos ?? []).map((p) => FamilyPhoto(p)), memories: (r.family.memories ?? []).map((m) => Memory(m)) }) : null });
const readSource = (s) => ({ ...emptySource(), ...(s ?? {}), files: s?.files ?? [], cleaned: s?.cleaned ?? [] });

/** Written in the shape both apps read: Android takes a file only when every value is of the kind it expects. */
const plainSource = (s) => ({ kind: s?.kind ?? 'NONE', url: s?.url ?? null, files: (s?.files ?? []).filter(Boolean), text: s?.text ?? '', capturedAt: Math.round(s?.capturedAt ?? 0), cleaned: (s?.cleaned ?? []).map((x) => x ?? ''), dishPhoto: s?.dishPhoto ?? null });
const plainNote = (n) => ({ id: n.id ?? newId(), target: n.target ?? 'f:notes', text: n.text ?? '', resolved: !!n.resolved, page: Math.round(n.page ?? 0), x: n.x ?? null, y: n.y ?? null });

export function decode(text) {
  let f;
  try { f = JSON.parse(text); } catch { throw new BackupException(NOT_OURS); }
  if (!f || typeof f !== 'object' || Array.isArray(f)) throw new BackupException(NOT_OURS);
  if (f.format !== FORMAT) throw new BackupException('This is not a Touch Recipe file.');
  const g = whatIsThere(f);
  if (g.version > VERSION) throw new BackupException('This backup was made by a newer version of Touch Recipe. Please update the app first.');
  return { ...g, format: FORMAT, recipes: g.recipes.map(readRecipe), mealPlan: g.mealPlan.map((m) => MealEntry(withId(m))), groceryItems: g.groceryItems.map((x) => GroceryItem(x)),
    cookbooks: g.cookbooks.map((b) => Cookbook({ ...b, chapters: (b.chapters ?? []).map((c) => Chapter(c)) })), originals: g.originals.map((o) => ({ recipeId: o.recipeId, source: readSource(o.source), helpNotes: o.helpNotes ?? [] })),
    menus: g.menus.map((m) => ({ id: newId(), items: [], createdAt: 0, ...m })),
    unfinished: g.unfinished.filter((d) => d.recipe).map((d) => ({ id: newId(), helpNotes: [], findings: [], recipeId: null, imageCandidates: [], createdAt: 0, updatedAt: 0, ...d, undo: [], redo: [], recipe: readRecipe(d.recipe), source: readSource(d.source) })) };
}
export const encode = (file) => JSON.stringify(file, null, 1);

/** Opens a backup or a shared file. Nothing in the library is touched. `broken` is said when it was cut short or damaged. -> { file, shopping, photos, originals, missing } */
export async function unpack(source, broken) {
  const head = source instanceof Uint8Array ? source.subarray(0, 4) : new Uint8Array(await source.slice(0, 4).arrayBuffer());
  if (!(head[0] === 0x50 && head[1] === 0x4B)) return { file: decode(td.decode(source instanceof Uint8Array ? source : new Uint8Array(await source.arrayBuffer()))), shopping: null, photos: new Map(), originals: new Map(), missing: 0 };
  let data = null, shopping = null; const photos = new Map(), originals = new Map();
  try {
    for (const e of await openZip(source)) {
      const [folder, name] = e.name.includes('/') ? [e.name.slice(0, e.name.indexOf('/')), e.name.slice(e.name.indexOf('/') + 1)] : ['', e.name];
      if (e.name === 'data.json') data = td.decode(await e.read());
      else if (e.name === 'shopping.json') shopping = td.decode(await e.read());
      else if (folder === 'photos' && isPlainName(name)) photos.set(name, e);
      else if (folder === 'originals' && isPlainName(name)) originals.set(name, e);
    }
  } catch (e) { throw new BackupException(broken); }
  if (data == null) throw new BackupException('This file has no recipes in it.');
  const file = decode(data), c = file.contents;
  return { file, shopping, photos, originals, missing: c ? Math.max(0, (c.photos ?? 0) - photos.size) + Math.max(0, (c.originals ?? 0) - originals.size) : 0 };
}

const typeOf = (name) => ({ pdf: 'application/pdf', png: 'image/png', webp: 'image/webp', html: 'text/html', txt: 'text/plain' }[name.split('.').pop().toLowerCase()] ?? 'image/jpeg');
/** The whole part, checked, as a Blob of the right kind. */
export const blobOf = async (name, entry) => new Blob([await entry.read()], { type: typeOf(name) });

export class BackupManager {
  constructor({ repo, photos, prefs, drafts = null, copies = null, appVersion = '1.0.0', clock = () => Date.now() }) { Object.assign(this, { repo, photos, prefs, drafts, copies, appVersion, clock }); }

  /** Everything a person made here, as the file says it; pictures and originals are named, not included. What is being written at this moment goes along as an unfinished recipe. */
  async snapshot() {
    const s = this.repo.snapshot(), linked = this.drafts ? (await this.drafts.allLinked()).filter((o) => s.recipes[o.recipeId]) : [], begun = this.drafts ? await this.drafts.begun() : [];
    return { format: FORMAT, version: VERSION, exportedAt: this.clock(), appVersion: this.appVersion, recipes: Object.values(s.recipes), categories: s.categories, mealPlan: ordered(Object.values(s.meals)),
      dayNotes: Object.entries(s.notes).map(([date, text]) => ({ date, text })), menus: s.menus, groceryItems: s.grocery, preferences: this.prefs.exportable(), cookbooks: Object.values(s.cookbooks),
      originals: linked.map((o) => ({ recipeId: o.recipeId, source: plainSource(o.source), helpNotes: (o.helpNotes ?? []).map(plainNote) })),
      unfinished: begun.map((d) => ({ id: d.id, recipe: d.recipe, source: plainSource(d.source), helpNotes: (d.helpNotes ?? []).map(plainNote), findings: findings(d), recipeId: d.recipeId ?? null, imageCandidates: d.imageCandidates ?? [], undo: [], redo: [], createdAt: d.createdAt ?? 0, updatedAt: d.updatedAt ?? 0, ...(d.by ? { by: d.by, sourceText: d.sourceText ?? '' } : {}) })) };
  }
  async shoppingJson() {
    const s = this.repo.snapshot().shop, coupons = [];
    for (const c of s.coupons) {
      const blob = await this.repo.backend.getCoupon(c.id);
      coupons.push({ ...c, image: blob ? toB64(new Uint8Array(await blob.arrayBuffer())) : '' });
    }
    return Shop.write({ list: s.list, planner: s.planner, budgetCents: s.budgetCents, coupons });
  }
  /** Writes one backup, piece by piece, to `put`. -> { recipes, photos, originals, size } */
  async writeTo(put, { files = true, onProgress = () => {} } = {}) {
    const snap = await this.snapshot(), have = async (names, here) => { const all = new Set(await here); return [...new Set(names.filter(Boolean))].filter((n) => all.has(n)); };
    const pics = files ? await have([...snap.recipes.flatMap(photoFiles), ...snap.cookbooks.map((b) => b.cover), ...snap.unfinished.flatMap((d) => photoFiles(d.recipe))], this.photos.all()) : [];
    const origs = files && this.drafts ? await have([...snap.originals, ...snap.unfinished].flatMap((o) => allFiles(o.source)), this.drafts.backend.originalNames()) : [];
    const total = pics.length + origs.length; let n = 0; const lazy = (f) => () => { onProgress(n++, total); return f(); };
    const r = await writeZip([
      { name: 'data.json', data: encode({ ...snap, contents: files ? { photos: pics.length, originals: origs.length } : null }) }, { name: 'shopping.json', data: await this.shoppingJson() },
      ...pics.map((name) => ({ name: `photos/${name}`, data: lazy(() => this.photos.blob(name)) })), ...origs.map((name) => ({ name: `originals/${name}`, data: lazy(() => this.drafts.file(name)) })),
    ], put);
    if (r.parts !== total + 2) throw new BackupException('Some pictures could not be read, so the backup was not finished. Please try again.');
    onProgress(total, total); return { recipes: snap.recipes.length, photos: pics.length, originals: origs.length, size: r.size };
  }
  /** The whole backup as a finished file, ready for the share sheet. -> { file, recipes, photos, originals } */
  async make(name, { onProgress, mime = 'application/zip' } = {}) {
    const f = new FileMaker(name, mime);
    try { const r = await this.writeTo((b) => f.write(b), { onProgress }); await f.close(); return { ...r, file: f }; }
    catch (e) { await f.discard(); throw e instanceof BackupException ? e : new BackupException(outOfSpace(e) ? "There isn’t enough free space on this iPhone to make the file." : 'The file could not be made. Please try again.'); }
  }
  /** Small backups in one piece. -> { bytes, recipes } */
  async exportZip(files = true) { const parts = []; const r = await this.writeTo(async (b) => { parts.push(b); }, { files }); return { bytes: joined(parts), recipes: r.recipes }; }
  async exportRecipesJson() {
    const file = { ...(await this.snapshot()), categories: [], mealPlan: [], dayNotes: [], menus: [], groceryItems: [], preferences: {}, cookbooks: [], originals: [], unfinished: [] };
    return { text: encode(file), recipes: file.recipes.length };
  }

  // ---- restore ----
  /** Reads and checks a backup beside the library. Nothing is changed until `restore`. */
  async open(source) {
    const u = await unpack(source, 'This backup is damaged or incomplete, so nothing was changed.');
    if (u.file.kind === 'share') throw new BackupException('This file holds recipes someone sent you, not a backup. Open it from Print & Share to add them.');
    // a damaged shopping list never stands in the way of the recipes; the list on the phone stays as it is
    let shop = null, listProblem = false; if (u.shopping != null) try { shop = Shop.read(u.shopping); } catch { listProblem = true; }
    const f = plainIds(u.file); return { ...u, file: f, shop, listProblem, preview: { recipes: f.recipes.length, cookbooks: f.cookbooks.length, meals: f.mealPlan.length, photos: u.photos.size, originals: u.originals.size, exportedAt: f.exportedAt,
      names: [...f.recipes].sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 3).map((r) => r.title.trim() || 'Untitled recipe') } };
  }
  /**
   * Brings a backup in: 'MERGE' adds what is missing and takes newer versions, keeping what they replace as earlier versions; 'REPLACE' first
   * makes a safety copy of everything that is here now. Everything that is a file is stored first, the recipes last and in one step: when anything
   * goes wrong before that, what was added is taken away again and the library is as it was, to the last file.
   */
  restore(source, mode, options) { return oneAtATime(() => this._restore(source, mode, options)); }
  async _restore(source, mode, { onProgress = () => {} } = {}) {
    const u = source.file ? source : await this.open(source), back = []; let reading = false; const read = async (name, e) => { reading = true; const b = await blobOf(name, e); reading = false; return b; }, sum = { photos: 0, originals: 0 };
    try {
      if (mode === 'REPLACE') await this.copies?.make('BEFORE_RESTORE');
      const { drafts, photos: { backend } } = this, total = u.photos.size + (drafts ? u.originals.size : 0); let done = 0;
      for (const [name, e] of u.photos) { onProgress(done++, total); if (!(await this.photos.exists(name))) { await backend.putPhoto(name, await read(name, e)); back.push(() => backend.deletePhoto(name)); sum.photos++; } }
      if (drafts) for (const [name, e] of u.originals) { onProgress(done++, total); if (!(await drafts.file(name))) { await drafts.backend.putOriginal(name, await read(name, e)); back.push(() => drafts.deleteFile(name)); sum.originals++; } }
      Object.assign(sum, await this._bringIn(u, mode, back));
    } catch (e) {
      await takeBack(back); if (e instanceof BackupException) throw e; console.error('the backup was not restored', e);
      throw new BackupException(outOfSpace(e) ? 'There isn’t enough free space on this iPhone for this backup. Your recipes were not changed.' : reading ? 'This backup is damaged, so your recipes were not changed.' : 'This backup could not be stored. There may not be enough free space on this iPhone. Your recipes were not changed.');
    }
    const f = u.file;
    // the recipes are here now, so nothing below may stop halfway and say that nothing was changed
    if (mode === 'REPLACE') try {
      await this.drafts?.replaceOriginals(f.originals); this.prefs.restore(f.preferences);
      // what is here now is exactly what is in that file, so nobody needs to be told that it is not backed up
      if (!u.own && !u.missing && f.exportedAt > 0) this.prefs.recordBackup?.(Math.min(f.exportedAt, this.clock()), f.recipes.length);
    } catch (e) { console.error('after the backup was restored', e); }
    return { recipes: f.recipes.length, categories: f.categories.length, meals: f.mealPlan.length, cookbooks: f.cookbooks.length, missing: u.missing, unread: f.unread ?? 0, listProblem: u.listProblem, ...sum };
  }
  /** The words: originals and unfinished recipes that are missing here, then the whole library in one step. How to take each away again is added to `back`. */
  async _bringIn(u, mode, back) {
    const { repo, drafts } = this, f = u.file, st = repo.snapshot(), kept = []; let added = 0, updated = 0, unchanged = 0;
    if (mode === 'REPLACE') { st.recipes = {}; st.meals = {}; st.notes = {}; st.menus = []; st.grocery = []; st.cook = {}; st.cookbooks = {}; }
    if (f.categories.length) {
      const mine = new Map(st.categories.map((c) => [c.id, c])), all = new Map(mine);
      for (const c of f.categories) all.set(c.id, mode === 'MERGE' && mine.has(c.id) ? { ...mine.get(c.id), enabled: mine.get(c.id).enabled || c.enabled } : c);
      st.categories = [...all.values()];
    }
    for (const r of f.recipes) {
      const mine = st.recipes[r.id];
      if (!mine) { st.recipes[r.id] = r; added++; } else if (mine.updatedAt >= r.updatedAt) unchanged++;
      else { const next = keepingWhatOnlyIHave(r, mine); if (!sameContent(mine, next)) kept.push(mine); st.recipes[r.id] = next; updated++; }
    }
    // Plans carry no date of their last change, so the file only adds what is not here: today's plan is never put back to an older one.
    for (const m of f.mealPlan) st.meals[m.id] ??= m;
    for (const n of f.dayNotes) if (n?.date && n.text) st.notes[n.date] ||= n.text;
    for (const m of f.menus) if (!st.menus.some((x) => x.id === m.id)) st.menus = [...st.menus, m];
    for (const b of f.cookbooks) if (!st.cookbooks[b.id] || st.cookbooks[b.id].updatedAt < b.updatedAt) st.cookbooks[b.id] = b;
    for (const g of f.groceryItems) { const i = st.grocery.findIndex((x) => x.id === g.id); if (i >= 0) st.grocery[i] = g; else st.grocery.push(g); }
    // Merging never overwrites a list that is in use.
    const keptList = !!u.shop && mode === 'MERGE' && Object.keys(st.shop.list.lines).length > 0;
    let groceries = f.groceryItems.filter((g) => !g.checked).length;
    if (u.shop && !keptList) {
      for (const c of u.shop.coupons) if (c.image) { const mine = await repo.backend.getCoupon(c.id); await repo.backend.putCoupon(c.id, new Blob([fromB64(c.image)])); back.push(() => (mine ? repo.backend.putCoupon(c.id, mine) : repo.backend.deleteCoupon(c.id))); }
      st.shop = { ...st.shop, list: u.shop.list, planner: u.shop.planner, budgetCents: u.shop.budgetCents, coupons: u.shop.coupons.map(({ image, ...c }) => c), shopped: {}, skipped: {} };
      groceries = Object.values(u.shop.list.lines).filter((l) => !l.trashed).length;
    } else if (u.shop) groceries = 0;
    await drafts?.bringIn(f.originals.filter((o) => st.recipes[o.recipeId]), f.unfinished, back);
    if (!(await repo.replaceAll(st, kept, Kept.REPLACED))) throw new Error('the library could not be stored');
    return { groceries, keptList, added, updated, unchanged };
  }
}

/** Said wherever a file is opened that holds something this app can't read. */
export const notRead = (n) => `${n} ${n === 1 ? 'thing' : 'things'} in this file could not be read, or only in part. Everything else is here.`;

/** Ids become keys and file names, so one that is not plain gets a new id everywhere it is used. The app never makes such ids itself. */
export function plainIds(f) {
  const fresh = new Map(f.recipes.filter((r) => !isPlainId(r.id)).map((r) => [r.id, newId()])); if (!fresh.size) return f;
  const of = (id) => fresh.get(id) ?? id;
  return { ...f, recipes: f.recipes.map((r) => ({ ...r, id: of(r.id), variationOf: r.variationOf ? of(r.variationOf) : r.variationOf })), mealPlan: f.mealPlan.map((m) => ({ ...m, recipeId: of(m.recipeId) })),
    originals: f.originals.map((o) => ({ ...o, recipeId: of(o.recipeId) })), cookbooks: f.cookbooks.map((b) => ({ ...b, chapters: b.chapters.map((c) => ({ ...c, recipeIds: c.recipeIds.map(of) })) })) };
}
