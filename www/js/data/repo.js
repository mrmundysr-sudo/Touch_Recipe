// Port of data/Db.kt + data/Repository.kt. Room is replaced by one in-memory state object persisted through a
// pluggable backend (IndexedDB in the app, memory in tests). Every write notifies subscribers so screens re-render.
//
// Nothing a person wrote is lost by a save, a delete or a restore: what was there before goes to the backend's `history`, in the same
// transaction as the library itself. A save that fails is tried again until it works, and `trouble` says so in the meantime.
import { newId, normalizeRating, photoFiles } from '../engine/models.js';
import { Kept, KEEP_VERSIONS, sameContent, keepingWhatOnlyIHave, mark } from '../engine/history.js';
import * as Cat from '../engine/categories.js';
import * as M from '../engine/meals.js';
import { addDays, fromIso } from '../engine/planner.js';
import { GroceryCore, emptyState as emptyList, placed } from '../engine/shop/core.js';
import { emptyPlanner } from '../engine/shop/backup.js';
import * as Recipes from '../engine/shop/recipes.js';

const clone = (v) => (typeof structuredClone === 'function' ? structuredClone(v) : JSON.parse(JSON.stringify(v)));
export const emptyShop = () => ({ list: emptyList(), planner: emptyPlanner(), budgetCents: 0, coupons: [], shopped: {}, skipped: {}, showHave: false, keepAwake: false });
/** `grocery` only holds a weekly list from an earlier version (or an old backup) until it is moved to the shopping list. */
const emptyState = () => ({ recipes: {}, categories: [], meals: {}, notes: {}, menus: [], grocery: [], shop: emptyShop(), cook: {}, cookbooks: {}, received: {}, version: 2 });
/** How long to wait before a failed save is tried again (ms). */
const WAITS = [1000, 3000, 10000, 30000];

export class MemoryBackend {
  constructor(initial = null) { this.data = initial; }
  async load() { return this.data ? clone(this.data) : null; }
  async save(state, kept = null) {
    this.data = clone(state);
    if (kept) { if (kept.clear) this.kept.clear(); for (const id of kept.del) this.kept.delete(id); for (const [id, k] of kept.put) this.kept.set(id, clone(k)); }
  }
  kept = new Map(); copies = new Map();
  async keptIds() { return [...this.kept.keys()]; }
  async getKept(id) { return this.kept.has(id) ? clone(this.kept.get(id)) : null; }
  async putCopy(id, text) { this.copies.set(id, text); }
  async getCopy(id) { return this.copies.get(id) ?? null; }
  async deleteCopy(id) { this.copies.delete(id); }
  async copyIds() { return [...this.copies.keys()]; }
  // drafts, originals and photos (same contract as IdbBackend)
  drafts = new Map(); originals = new Map(); photoMap = new Map();
  async putDraft(id, d) { this.drafts.set(id, clone(d)); }
  async getDraft(id) { return this.drafts.has(id) ? clone(this.drafts.get(id)) : null; }
  async deleteDraft(id) { this.drafts.delete(id); }
  async draftIds() { return [...this.drafts.keys()]; }
  async putOriginal(n, b) { this.originals.set(n, b); }
  async getOriginal(n) { return this.originals.get(n) ?? null; }
  async deleteOriginal(n) { this.originals.delete(n); }
  async originalNames() { return [...this.originals.keys()]; }
  couponMap = new Map();
  async putCoupon(n, b) { this.couponMap.set(n, b); }
  async getCoupon(n) { return this.couponMap.get(n) ?? null; }
  async deleteCoupon(n) { this.couponMap.delete(n); }
  async couponNames() { return [...this.couponMap.keys()]; }
  async clearDrafts() { this.drafts.clear(); }
  async clearOriginals() { this.originals.clear(); }
  async clearPhotos() { this.photoMap.clear(); }
  async clearCoupons() { this.couponMap.clear(); }
  async putPhoto(n, b) { this.photoMap.set(n, b); }
  async getPhoto(n) { return this.photoMap.get(n) ?? null; }
  async deletePhoto(n) { this.photoMap.delete(n); }
  async photoNames() { return [...this.photoMap.keys()]; }
}

const noOps = () => ({ put: new Map(), del: new Set(), clear: false });

export class Repository {
  constructor(backend = new MemoryBackend(), clock = () => Date.now()) {
    this.backend = backend; this.clock = clock; this.state = emptyState(); this.subs = new Set(); this._writing = null; this._dirty = false;
    this._kept = new Set(); this._ops = noOps();
    /** Set while the last change is not stored yet: { since, tries, full }. */
    this.trouble = null;
  }
  /**
   * Throws when the library cannot be read. The app must then not go on: an empty library in place of an unreadable one would be saved over it.
   * @param hold leave a database that is empty just as it is, until it is clear that no copy waits to be put back into it
   */
  async init({ hold = false } = {}) {
    const loaded = await this.backend.load();
    /** True when nothing was ever stored here: a first start, or a database that iOS has cleared. */
    this.fresh = !loaded;
    this._kept = new Set(await this.backend.keptIds());
    if (loaded) this.state = this._normalize(loaded); else if (hold) return this;
    if (this.repairIds()) this._changed();
    if (this.migrateEarlierList()) this._changed();
    await this.ensureSeeded();
    return this;
  }
  /** Repairs recipes saved without a proper id by an earlier build (stored under the key "undefined"): they get a real id, and the meal plan
   *  entries and cooking progress that pointed at them follow. Returns true when anything changed. */
  repairIds() {
    const st = this.state; let changed = false, fixedId = null;
    for (const [key, r] of Object.entries(st.recipes)) {
      if (!r || (r.id && r.id === key)) continue;
      const id = r.id && r.id !== 'undefined' ? r.id : newId();
      delete st.recipes[key]; st.recipes[id] = { ...r, id }; changed = true;
      if (key === 'undefined' || !r.id) fixedId = id;
    }
    if (fixedId) {
      for (const m of Object.values(st.meals)) if (m.recipeId === 'undefined' || (!m.recipeId && !m.title)) m.recipeId = fixedId;
      for (const [k, c] of Object.entries(st.cook)) if (k === 'undefined' || !c.recipeId) { delete st.cook[k]; st.cook[fixedId] = { ...c, recipeId: fixedId }; }
    }
    return changed;
  }
  /** Fills in anything an older saved state lacks. Meals used to be one per day, keyed by date. */
  _normalize(loaded) {
    const st = { ...emptyState(), ...loaded };
    st.meals = Object.fromEntries(Object.values(st.meals).map(M.withId).map((m) => [m.id, m]));
    st.cookbooks = Object.fromEntries((Array.isArray(st.cookbooks) ? st.cookbooks : Object.values(st.cookbooks ?? {})).filter((b) => b?.id).map((b) => [b.id, b]));
    const shop = { ...emptyShop(), ...st.shop };
    shop.list = placed({ ...emptyList(), ...shop.list });
    shop.planner = { ...emptyPlanner(), ...shop.planner };
    st.shop = shop; st.version = 2; delete st.aisles;
    return st;
  }
  /** Carries a weekly list from an earlier version into the shopping list, once. */
  migrateEarlierList() {
    if (!this.state.grocery.length) return false;
    Recipes.importLegacy(this.shopList(), this.state.grocery);
    this.state.grocery = [];
    return true;
  }
  subscribe(fn) { this.subs.add(fn); return () => this.subs.delete(fn); }
  _changed() { this._dirty = true; this._tell(); this._write(); }
  _tell() { this.subs.forEach((f) => { try { f(); } catch (e) { console.error(e); } }); }
  /** Several changes made in one go are one save. */
  _write() {
    clearTimeout(this._again);
    this._writing ??= (async () => {
      await null;
      while (this._dirty) {
        const ops = this._ops; this._dirty = false; this._ops = noOps();
        try { await this.backend.save(this.state, ops); if (this.trouble) { this.trouble = null; this._tell(); } }
        catch (e) {
          console.error('save failed', e); this._dirty = true;
          for (const [id, k] of ops.put) if (!this._ops.del.has(id) && !this._ops.clear) this._ops.put.set(id, k);
          for (const id of ops.del) this._ops.del.add(id); this._ops.clear ||= ops.clear;
          const tries = (this.trouble?.tries ?? 0) + 1;
          this.trouble = { since: this.trouble?.since ?? this.clock(), tries, full: /quota|space|disk/i.test(`${e?.name} ${e?.message}`) }; this._tell();
          this._again = setTimeout(() => this._write(), WAITS[Math.min(tries, WAITS.length) - 1]); this._again?.unref?.();
          break;
        }
      }
    })().finally(() => { this._writing = null; });
    return this._writing;
  }
  /** Waits until everything is stored. False when that did not work; it is tried again by itself. */
  async flush() { while (this._writing || (this._dirty && !this.trouble)) await this._write(); return !this._dirty; }
  /** Does [f] once everything is stored: now, or as soon as a save that failed has worked. What a recipe was made from is let go of only then. -> whether it is stored now. */
  async whenStored(f) {
    const then = async () => { try { await f(); } catch (e) { console.error('It is stored, but what it was made from is still there', e); } };   // kept twice, never lost
    if (await this.flush()) { await then(); return true; }
    const un = this.subscribe(() => { if (!this.trouble) { un(); then(); } }); return false;
  }
  /** "Try again" of the message about a change that is not stored. */
  async saveNow() { await this._write(); return this.flush(); }

  // ---- earlier versions and Recently deleted ----
  // Named so that a list needs no reading: "V|<recipe>|<when>|<id>" for an earlier version, "D|<recipe>|<when>|<id>" for a deleted recipe.
  _keep(kind, r, extra = {}) {
    const at = this.clock(), id = `${kind === Kept.DELETED ? 'D' : 'V'}|${r.id}|${String(at).padStart(15, '0')}|${newId().slice(0, 8)}`;
    this._ops.put.set(id, { id, recipeId: r.id, kind, at, title: r.title, photo: r.photo ?? null, recipe: clone(r), extra: { meals: [], ...extra } }); this._ops.del.delete(id); this._kept.add(id);
    if (kind !== Kept.DELETED) this._forget(this._keptOf('V', r.id).slice(KEEP_VERSIONS));
  }
  _keptOf(kind, recipeId) { const start = `${kind}|${recipeId}|`; return [...this._kept].filter((id) => id.startsWith(start)).sort().reverse(); }
  _forget(ids) { for (const id of ids) { this._kept.delete(id); this._ops.put.delete(id); this._ops.del.add(id); } }
  async _read(ids) { const out = []; for (const id of ids) { const k = this._ops.put.get(id) ?? await this.backend.getKept(id).catch(() => null); if (k) out.push(clone(k)); } return out; }
  _keepIfChanged(old, next, why) { if (!sameContent(old, next)) this._keep(why, old.rawSource === next.rawSource ? { ...old, rawSource: null } : old); }
  /** Earlier versions of a recipe, newest first. */
  versionCount(recipeId) { return this._keptOf('V', recipeId).length; }
  versions(recipeId) { return this._read(this._keptOf('V', recipeId)); }
  /** Recently deleted recipes, newest first. They stay until the person removes them for good. */
  deletedCount() { let n = 0; for (const id of this._kept) if (id.startsWith('D|')) n++; return n; }
  async deletedRecipes() { return (await this._read([...this._kept].filter((id) => id.startsWith('D|')))).sort((a, b) => b.at - a.at); }
  /** Makes an earlier version the current one. What is there now becomes an earlier version, so this can always be undone the same way. */
  async returnTo(keptId) {
    const [k] = await this._read([keptId]), now = k && this._kept.has(keptId) && this.recipe(k.recipeId); if (!now) return null;
    const saved = await this.saveRecipe({ ...k.recipe, id: now.id, favorite: now.favorite, rating: now.rating, categoryIds: now.categoryIds }); this._forget([keptId]); this._changed();
    return saved;
  }
  /** Brings a deleted recipe back with its places on the meal plan. If a recipe with the same id is here again, it comes back beside it, never over it. */
  async bringBack(keptId) {
    const [k] = await this._read([keptId]); if (!k || !this._kept.has(keptId)) return null;   // tapped twice, the first one has brought it back meanwhile
    const taken = !!this.recipe(k.recipeId), r = taken ? { ...k.recipe, id: newId(), title: `${k.recipe.title} (brought back)` } : { ...k.recipe, id: k.recipeId };
    this.state.recipes[r.id] = r; for (const m of k.extra?.meals ?? []) { const e = taken ? { ...m, id: newId(), recipeId: r.id } : m; this.state.meals[e.id] = e; }
    this._forget([keptId]); this._changed(); return r;
  }
  /** Removes deleted recipes for good, with their earlier versions. The caller tidies the pictures and originals afterwards. */
  async forgetDeleted(keptIds) {
    const gone = await this._read(keptIds);
    for (const k of gone) this._forget([k.id, ...(this.recipe(k.recipeId) ? [] : this._keptOf('V', k.recipeId))]);
    if (gone.length) this._changed(); return gone;
  }
  /** Every picture named by a recipe, an earlier version, a deleted recipe or a cookbook. */
  async photoNames() {
    const out = new Set(); const all = (r) => photoFiles(r).forEach((n) => out.add(n));
    Object.values(this.state.recipes).forEach(all); for (const b of Object.values(this.state.cookbooks)) if (b.cover) out.add(b.cover);
    for (const id of this._kept) { const k = this._ops.put.get(id) ?? await this.backend.getKept(id); if (k) all(k.recipe); }
    return out;
  }

  // ---- recipes ----
  recipes() { return Object.values(this.state.recipes).sort((a, b) => b.updatedAt - a.updatedAt); }
  recipe(id) { return this.state.recipes[id] ?? null; }
  getRecipe(id) { return this.recipe(id); }
  recipeCount() { return Object.keys(this.state.recipes).length; }
  /** Saves a recipe. What was stored before is kept as an earlier version whenever something a person wrote is different, so no save can lose words. */
  async saveRecipe(r, why = Kept.EDITED) {
    const now = this.clock();
    const existing = this.state.recipes[r.id];
    // the text a recipe was imported from is only ever added, never taken away by an edit
    const saved = { ...r, createdAt: existing?.createdAt ?? (r.createdAt > 0 ? r.createdAt : now), updatedAt: now, rawSource: r.rawSource ?? existing?.rawSource ?? null };
    if (existing) this._keepIfChanged(existing, saved, why);
    this.state.recipes[r.id] = saved; this._changed();
    return saved;
  }
  /** Changes the stored recipe as it is right now, never an older copy held by a screen. Null when it no longer exists. */
  async editRecipe(id, f, why = Kept.EDITED) { const r = this.recipe(id); return r ? this.saveRecipe({ ...f(clone(r)), id }, why) : null; }
  /** Moves a recipe to Recently deleted, with its places on the meal plan. */
  async deleteRecipe(id) {
    const r = this.recipe(id); if (!r) return null;
    const meals = Object.values(this.state.meals).filter((m) => m.recipeId === id);
    this._forget(this._keptOf('D', id));   // one place per recipe: the newest deletion holds everything
    this._keep(Kept.DELETED, r, { meals });
    delete this.state.recipes[id]; for (const m of meals) delete this.state.meals[m.id];
    delete this.state.cook[id]; this._changed();
    return r;
  }
  /** Undoes an addition made a moment ago. Unlike deleting, it leaves nothing in Recently deleted. */
  async takeBack(ids) { for (const id of ids) delete this.state.recipes[id]; if (ids.length) this._changed(); }
  /** Undoes a delete, with its places on the meal plan, or puts back exactly the version given (the undo of a replace). */
  async restoreRecipe(r) {
    const spent = this._keptOf('D', r.id); this.state.recipes[r.id] = r;
    for (const k of await this._read(spent.slice(0, 1))) for (const m of k.extra?.meals ?? []) this.state.meals[m.id] = m;
    // the kept copy has done its job once it is the current version again
    for (const k of await this.versions(r.id)) if (sameContent(k.recipe, r)) spent.push(k.id);
    this._forget(spent); this._changed();
  }
  /** Takes in a recipe from a backup. A newer version replaces the one here, and the replaced one is kept; an older or equal one changes nothing. */
  mergeIn(r) {
    const mine = this.state.recipes[r.id];
    if (!mine) { this.state.recipes[r.id] = r; this._changed(); return 'ADDED'; }
    if (mine.updatedAt >= r.updatedAt) return 'KEPT_MINE';
    const next = keepingWhatOnlyIHave(r, mine); this._keepIfChanged(mine, next, Kept.REPLACED);
    this.state.recipes[r.id] = next; this._changed(); return 'UPDATED';
  }
  variationsOf(id) { return this.recipes().filter((r) => r.variationOf === id); }
  async setRating(id, rating) { const r = this.state.recipes[id]; if (r) { r.rating = normalizeRating(rating); this._changed(); } }
  async setFavorite(id, fav) { const r = this.state.recipes[id]; if (r) { r.favorite = fav; this._changed(); } }
  /** Puts a recipe in a category or takes it out. */
  async setInCategory(id, categoryId, on) { const r = this.state.recipes[id]; if (r) { r.categoryIds = on ? [...new Set([...r.categoryIds, categoryId])] : r.categoryIds.filter((x) => x !== categoryId); this._changed(); } }
  /** Ticks while cooking or shopping. Keeps updatedAt: checking boxes isn't an edit. */
  async updateIngredients(id, f) { const r = this.recipe(id); if (!r) return; const next = { ...r, ingredients: f(r.ingredients) }; this._keepIfChanged(r, next, Kept.EDITED); this.state.recipes[id] = next; this._changed(); }

  /** Remembers what received recipes said when they came, to tell later whether they were changed here since. */
  async markReceived(recipes) { for (const r of recipes) this.state.received[r.id] = mark(r); if (recipes.length) this._changed(); }

  // ---- cookbooks ----
  cookbooks() { return Object.values(this.state.cookbooks).sort((a, b) => b.updatedAt - a.updatedAt); }
  cookbook(id) { return this.state.cookbooks[id] ?? null; }
  async saveCookbook(b) { const now = this.clock(), saved = { ...b, createdAt: b.createdAt > 0 ? b.createdAt : now, updatedAt: now }; this.state.cookbooks[b.id] = saved; this._changed(); return saved; }
  async deleteCookbook(id) { const b = this.cookbook(id); delete this.state.cookbooks[id]; this._changed(); return b; }

  // ---- categories ----
  categories() {
    return [...this.state.categories].sort((a, b) => (Number(b.builtIn) - Number(a.builtIn)) || (a.sortOrder - b.sortOrder) || (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));
  }
  async ensureSeeded() { if (!this.state.categories.length) { this.state.categories = Cat.seed(); this._changed(); } }
  async addCustomCategory(name) { return (await this.addCustomCategoryReturningId(name))[0]; }
  async addCustomCategoryReturningId(name) {
    const all = this.state.categories;
    const v = Cat.validateNew(name, all);
    if (!v.ok) return [v, null];
    const id = 'c_' + newId().slice(0, 8);
    const order = all.reduce((m, c) => Math.max(m, c.sortOrder), 0) + 1;
    this.state.categories.push({ id, name: v.name, group: 'Custom', builtIn: false, enabled: true, sortOrder: order }); this._changed();
    return [v, id];
  }
  async setCategoryEnabled(id, enabled) { const c = this.state.categories.find((x) => x.id === id); if (c) { c.enabled = enabled; this._changed(); } }
  async renameCategory(id, name) {
    const all = this.state.categories;
    const c = all.find((x) => x.id === id);
    if (!c) return { ok: false, reason: 'Category not found.' };
    if (c.builtIn) return { ok: false, reason: "Built-in categories can’t be renamed. Turn them off instead." };
    const v = Cat.validateRename(id, name, all);
    if (v.ok) { c.name = v.name; this._changed(); }
    return v;
  }
  async deleteCustomCategory(id) {
    const c = this.state.categories.find((x) => x.id === id);
    if (!c || c.builtIn) return 0;
    let affected = 0;
    for (const r of Object.values(this.state.recipes)) if (r.categoryIds.includes(id)) { affected++; r.categoryIds = r.categoryIds.filter((x) => x !== id); }
    this.state.categories = this.state.categories.filter((x) => x.id !== id); this._changed();
    return affected;
  }
  recipesUsingCategory(id) { return Object.values(this.state.recipes).filter((r) => r.categoryIds.includes(id)).length; }

  // ---- meal plan ----
  mealsFor(from, to) { return M.ordered(Object.values(this.state.meals).filter((m) => m.date >= from && m.date <= to)); }
  allMeals() { return M.ordered(Object.values(this.state.meals)); }
  _last(date, slot, except) { return Object.values(this.state.meals).filter((m) => m.date === date && m.slot === slot && m.id !== except).reduce((n, m) => Math.max(n, m.position), -1); }
  async addMeals(entries) {
    const added = entries.map((e) => {
      const slot = e.slot ?? 'DINNER';
      const m = M.MealEntry({ ...e, id: newId(), position: this._last(e.date, slot) + 1 });
      this.state.meals[m.id] = m;
      return m;
    });
    if (added.length) this._changed();
    return added;
  }
  async addMeal(date, recipe, servings, slot = 'DINNER') {
    return (await this.addMeals([{ date, recipeId: recipe.id, servings: servings ?? null, slot, course: M.courseOf(recipe) }]))[0];
  }
  async updateMeal(e) { this.state.meals[e.id] = e; this._changed(); }
  async removeMeals(entries) { for (const e of entries) delete this.state.meals[e.id]; this._changed(); }
  async restoreMeals(entries) { for (const e of entries) this.state.meals[e.id] = e; this._changed(); }
  async moveMeal(e, date, slot) { await this.updateMeal({ ...e, date, slot, position: this._last(date, slot, e.id) + 1 }); }
  /** Moves a dish one place up or down within its meal. */
  async reorderMeal(e, by) {
    const meal = this.mealsFor(e.date, e.date).filter((m) => m.slot === e.slot);
    const from = meal.findIndex((m) => m.id === e.id), to = from + by;
    if (from < 0 || to < 0 || to >= meal.length) return;
    meal.splice(to, 0, meal.splice(from, 1)[0]);
    meal.forEach((m, i) => { this.state.meals[m.id] = { ...m, position: i }; });
    this._changed();
  }
  /** Has this recipe on the plan for `date`: cooking it ticks it off. */
  async markCooked(recipeId, date) {
    const found = this.mealsFor(date, date).find((m) => m.recipeId === recipeId && !m.cooked && !m.leftover);
    if (found) await this.updateMeal({ ...found, cooked: true });
  }
  notes(from, to) { return Object.fromEntries(Object.entries(this.state.notes).filter(([d]) => d >= from && d <= to)); }
  async setNote(date, text) {
    const t = text.trim().slice(0, 500);
    if (t) this.state.notes[date] = t; else delete this.state.notes[date];
    this._changed();
  }
  menus() { return [...this.state.menus].sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase())); }
  async saveMenu(name, week) {
    const items = M.menuItems(week, this.mealsFor(week, addDays(week, 6)));
    if (!items.length) return false;
    const clean = name.trim().slice(0, 60) || 'My menu';
    // Saving under a name already used replaces that menu.
    const old = this.state.menus.find((m) => m.name.toLowerCase() === clean.toLowerCase());
    this.state.menus = [...this.state.menus.filter((m) => m !== old), { id: old?.id ?? newId(), name: clean, items, createdAt: this.clock() }];
    this._changed();
    return true;
  }
  async deleteMenu(id) { this.state.menus = this.state.menus.filter((m) => m.id !== id); this._changed(); }
  /** Adds a saved menu to `week`. Dishes whose recipe has been deleted are left out. */
  async applyMenu(menu, week) {
    return this.addMeals(menu.items.filter((i) => !i.recipeId || this.state.recipes[i.recipeId])
      .map((i) => ({ date: addDays(week, i.day), recipeId: i.recipeId ?? '', servings: i.servings ?? null, slot: i.slot, title: i.title ?? '', course: i.course ?? '' })));
  }
  /** Adds a copy of one week's dishes to another week, on the same weekdays. */
  async copyWeek(from, to) {
    const shift = Math.round((fromIso(to) - fromIso(from)) / 86400000);
    return this.addMeals(this.mealsFor(from, addDays(from, 6)).map((m) => ({ ...m, date: addDays(m.date, shift), cooked: false })));
  }

  // ---- shopping ----
  /** The one shopping list (with its undo history) shared by every screen. */
  shopList() {
    if (!this._core || this._core.state !== this.state.shop.list) {
      this._core = new GroceryCore(this.state.shop.list, (list) => { this.state.shop.list = list; this._changed(); });
    }
    return this._core;
  }
  get shop() { return this.state.shop; }
  /** Saves a change made directly to stores, prices, coupons or settings. */
  touchShop() { this._changed(); }
  /** Dishes planned for `week` that need shopping: recipes that aren't leftovers, on days that weren't skipped. */
  plannedMeals(week) {
    return this.mealsFor(week, addDays(week, 6)).filter((m) => !m.leftover && this.state.recipes[m.recipeId])
      .map((m) => ({ date: m.date, slot: m.slot, recipe: this.state.recipes[m.recipeId], servings: m.servings }));
  }
  /** Makes the shopping list match the week's plan. `days` (optional) chooses which days to shop for and is remembered. */
  async shopWeek(week, days = null) {
    const planned = this.plannedMeals(week);
    if (days) {
      const off = [...new Set(planned.map((m) => m.date).filter((d) => !days.has(d)))];
      if (off.length) this.state.shop.skipped[week] = off; else delete this.state.shop.skipped[week];
    }
    const skipped = new Set(this.state.shop.skipped[week] ?? []);
    const result = Recipes.syncWeek(this.shopList(), week, planned.filter((m) => !skipped.has(m.date)));
    this.state.shop.shopped[week] = M.shoppingSignature(this.mealsFor(week, addDays(week, 6)));
    this._changed();
    return result;
  }
  addToShopping(recipe, servings, only = null) { return Recipes.add(this.shopList(), recipe, servings, only); }

  // ---- cook mode ----
  cookSession(recipeId) { return this.state.cook[recipeId] ?? null; }
  activeCookSession() {
    const open = Object.values(this.state.cook).filter((s) => !s.finished).sort((a, b) => b.updatedAt - a.updatedAt);
    return open[0] ?? null;
  }
  async saveCookSession(s) { this.state.cook[s.recipeId] = { ...s, updatedAt: this.clock() }; this._changed(); }
  async clearCookSession(recipeId) { delete this.state.cook[recipeId]; this._changed(); }

  /** Whether there is anything here that somebody could miss. */
  hasAnything() { const s = this.state; return !!(Object.keys(s.recipes).length || Object.keys(s.cookbooks).length || Object.keys(s.meals).length || Object.keys(s.notes).length || s.menus.length || s.grocery.length || Object.keys(s.shop.list.lines).length); }
  /** Empties everything a person made here: recipes, earlier versions, cookbooks, meal plan, menus, the shopping list and cooking progress. */
  async wipeUserData() {
    Object.assign(this.state, { recipes: {}, meals: {}, notes: {}, menus: [], grocery: [], shop: emptyShop(), cook: {}, cookbooks: {}, received: {} });
    this._kept.clear(); this._ops = { put: new Map(), del: new Set(), clear: true };
    this._changed(); return this.flush();
  }

  // ---- whole-data operations used by backup / restore ----
  snapshot() { return clone(this.state); }
  /** Swaps the whole library in one step. `kept` are recipes whose present version should stay as an earlier one. When it cannot be stored, everything is as it was, and false. */
  async replaceAll(state, kept = [], why = Kept.REPLACED) {
    const stored = await this.flush(), before = this.state, had = new Set(this._kept), ops = this._ops;
    if (stored) this._ops = noOps();
    this.state = this._normalize(clone(state)); this.migrateEarlierList(); if (!this.state.categories.length) this.state.categories = Cat.seed();
    for (const r of kept) this._keep(why, r);
    this._changed(); if (await this.flush()) return true;
    clearTimeout(this._again); this.state = before; this._kept = had; this._ops = stored ? noOps() : ops; this._dirty = !stored; if (stored) this.trouble = null;
    this._tell(); if (!stored) this._write(); return false;
  }
}
