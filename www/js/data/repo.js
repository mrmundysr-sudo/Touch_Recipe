// Port of data/Db.kt + data/Repository.kt. Room is replaced by one in-memory state object persisted through a
// pluggable backend (IndexedDB in the app, memory in tests). Every write notifies subscribers so screens re-render.
import { Recipe as MkRecipe, newId, normalizeRating } from '../engine/models.js';
import * as Cat from '../engine/categories.js';
import * as M from '../engine/meals.js';
import { addDays, fromIso } from '../engine/planner.js';
import { GroceryCore, emptyState as emptyList } from '../engine/shop/core.js';
import { emptyPlanner } from '../engine/shop/backup.js';
import * as Recipes from '../engine/shop/recipes.js';

const clone = (v) => (typeof structuredClone === 'function' ? structuredClone(v) : JSON.parse(JSON.stringify(v)));
export const emptyShop = () => ({ list: emptyList(), planner: emptyPlanner(), budgetCents: 0, coupons: [], shopped: {}, skipped: {}, showHave: false, keepAwake: false });
/** `grocery` only holds a weekly list from an earlier version (or an old backup) until it is moved to the shopping list. */
const emptyState = () => ({ recipes: {}, categories: [], meals: {}, notes: {}, menus: [], grocery: [], shop: emptyShop(), cook: {}, version: 2 });

export class MemoryBackend {
  constructor(initial = null) { this.data = initial; }
  async load() { return this.data ? clone(this.data) : null; }
  async save(state) { this.data = clone(state); }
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
  async clearCoupons() { this.couponMap.clear(); }
  async putPhoto(n, b) { this.photoMap.set(n, b); }
  async getPhoto(n) { return this.photoMap.get(n) ?? null; }
  async deletePhoto(n) { this.photoMap.delete(n); }
  async photoNames() { return [...this.photoMap.keys()]; }
}

export class Repository {
  constructor(backend = new MemoryBackend(), clock = () => Date.now()) {
    this.backend = backend; this.clock = clock; this.state = emptyState(); this.subs = new Set(); this._saving = null; this._dirty = false;
  }
  async init() {
    const loaded = await this.backend.load();
    if (loaded) this.state = this._normalize(loaded);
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
    const shop = { ...emptyShop(), ...st.shop };
    shop.list = { ...emptyList(), ...shop.list };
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
  _changed() {
    this._dirty = true;
    this.subs.forEach((f) => { try { f(); } catch (e) { console.error(e); } });
    if (!this._saving) this._saving = Promise.resolve().then(async () => { this._saving = null; if (this._dirty) { this._dirty = false; try { await this.backend.save(this.state); } catch (e) { console.error('save failed', e); } } });
  }
  async flush() { while (this._saving) await this._saving; }

  // ---- recipes ----
  recipes() { return Object.values(this.state.recipes).sort((a, b) => b.updatedAt - a.updatedAt); }
  recipe(id) { return this.state.recipes[id] ?? null; }
  getRecipe(id) { return this.recipe(id); }
  recipeCount() { return Object.keys(this.state.recipes).length; }
  async saveRecipe(r) {
    const now = this.clock();
    const existing = this.state.recipes[r.id];
    const saved = { ...r, createdAt: existing?.createdAt ?? (r.createdAt > 0 ? r.createdAt : now), updatedAt: now };
    this.state.recipes[r.id] = saved; this._changed();
    return saved;
  }
  async deleteRecipe(id) {
    const r = this.recipe(id);
    delete this.state.recipes[id];
    this._removedMeals = { id, meals: Object.values(this.state.meals).filter((m) => m.recipeId === id) };
    for (const m of this._removedMeals.meals) delete this.state.meals[m.id];
    delete this.state.cook[id]; this._changed();
    return r;
  }
  /** Undo of deleteRecipe, with its places on the meal plan. */
  async restoreRecipe(r) {
    this.state.recipes[r.id] = r;
    if (this._removedMeals?.id === r.id) { for (const m of this._removedMeals.meals) this.state.meals[m.id] = m; this._removedMeals = null; }
    this._changed();
  }
  async setRating(id, rating) { const r = this.state.recipes[id]; if (r) { r.rating = normalizeRating(rating); this._changed(); } }
  async setFavorite(id, fav) { const r = this.state.recipes[id]; if (r) { r.favorite = fav; this._changed(); } }
  async updateIngredients(id, f) { const r = this.recipe(id); if (!r) return; this.state.recipes[id] = { ...r, ingredients: f(r.ingredients) }; this._changed(); }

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
    if (c.builtIn) return { ok: false, reason: "Built-in categories can't be renamed. Turn them off instead." };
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

  /** "Delete all my recipes and data": recipes, meal plan, menus, the shopping list with its prices and coupons, and cooking progress. */
  async wipeUserData() {
    Object.assign(this.state, { recipes: {}, meals: {}, notes: {}, menus: [], grocery: [], shop: emptyShop(), cook: {} });
    await this.backend.clearCoupons?.();
    this._changed();
  }

  // ---- whole-data operations used by backup / restore ----
  snapshot() { return clone(this.state); }
  async replaceAll(state) { this.state = this._normalize(state); this.migrateEarlierList(); await this.ensureSeeded(); this._changed(); }
}
