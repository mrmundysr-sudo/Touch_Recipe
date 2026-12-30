// IndexedDB backend: the library as one record, and separate stores for pictures, originals, unfinished recipes, earlier versions and safety copies.
// Everything stays on this phone. The library and its earlier versions are written in one transaction: either both are stored or neither is.
const DB = 'touch-recipe', VERSION = 4, STORES = ['kv', 'photos', 'drafts', 'originals', 'coupons', 'history', 'copies'];

function open() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB, VERSION);
    req.onupgradeneeded = () => { for (const n of STORES) if (!req.result.objectStoreNames.contains(n)) req.result.createObjectStore(n); };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
    req.onblocked = () => reject(new Error('The library is open somewhere else.'));
  });
}
/** Errors that trying again on a fresh connection cannot help. */
const FINAL = new Set(['QuotaExceededError', 'ConstraintError', 'DataCloneError', 'DataError', 'VersionError']);

export class IdbBackend {
  constructor() { this.dbp = null; }
  async db() {
    if (!this.dbp) {
      const p = open(); this.dbp = p;
      p.then((db) => { const gone = () => { if (this.dbp === p) this.dbp = null; }; db.onclose = gone; db.onversionchange = () => { db.close(); gone(); }; }, () => { if (this.dbp === p) this.dbp = null; });
    }
    return this.dbp;
  }
  /** Runs `work(store…)` in one transaction and waits until it is really on disk. iOS sometimes drops the connection while the app sleeps; then it is opened again. */
  async run(stores, mode, work) {
    for (let again = true; ; again = false) {
      try {
        const db = await this.db();
        return await new Promise((resolve, reject) => {
          const tx = db.transaction(stores, mode, mode === 'readwrite' ? { durability: 'strict' } : undefined); let req = null;
          tx.oncomplete = () => resolve(req?.result);
          tx.onabort = tx.onerror = () => reject(tx.error ?? req?.error ?? new Error('Nothing was stored.'));
          req = work(...stores.map((n) => tx.objectStore(n)));
        });
      } catch (e) {
        if (!again || FINAL.has(e?.name)) throw e;
        const old = this.dbp; this.dbp = null; try { (await old)?.close(); } catch { /* it was gone already */ }
      }
    }
  }
  get(store, key) { return this.run([store], 'readonly', (s) => s.get(key)).then((v) => v ?? null); }
  put(store, key, value) { return this.run([store], 'readwrite', (s) => s.put(value, key)); }
  del(store, key) { return this.run([store], 'readwrite', (s) => s.delete(key)); }
  keys(store) { return this.run([store], 'readonly', (s) => s.getAllKeys()).then((l) => l.map(String)); }
  clear(store) { return this.run([store], 'readwrite', (s) => s.clear()); }

  /** Removes a database that cannot be opened, so it can be filled again from the second copy. Only ever after the person asked for that. */
  async startOver() {
    try { (await this.dbp)?.close(); } catch { /* it never opened */ } this.dbp = null;
    await new Promise((resolve, reject) => { const r = indexedDB.deleteDatabase(DB); r.onsuccess = () => resolve(); r.onerror = () => reject(r.error); r.onblocked = () => reject(new Error('The library is open somewhere else.')); });
  }

  // ---- the library
  async raw() { const v = await this.get('kv', 'state'); return v == null || typeof v === 'string' ? v : JSON.stringify(v); }
  async load() { const v = await this.get('kv', 'state'); return typeof v === 'string' ? JSON.parse(v) : v; }
  /** `kept` = { put: Map(id -> earlier version), del: Set(id), clear } goes in with the library. */
  async save(state, kept = null) {
    const text = JSON.stringify(state);
    if (!kept || (!kept.put.size && !kept.del.size && !kept.clear)) return this.put('kv', 'state', text);
    return this.run(['kv', 'history'], 'readwrite', (kv, h) => { if (kept.clear) h.clear(); for (const id of kept.del) h.delete(id); for (const [id, k] of kept.put) h.put(JSON.stringify(k), id); return kv.put(text, 'state'); });
  }
  keptIds() { return this.keys('history'); }
  async getKept(id) { const v = await this.get('history', id); return typeof v === 'string' ? JSON.parse(v) : v; }

  // ---- safety copies (text)
  putCopy(id, text) { return this.put('copies', id, text); }
  getCopy(id) { return this.get('copies', id); }
  deleteCopy(id) { return this.del('copies', id); }
  copyIds() { return this.keys('copies'); }

  putCoupon(id, blob) { return this.put('coupons', id, blob); }
  getCoupon(id) { return this.get('coupons', id); }
  deleteCoupon(id) { return this.del('coupons', id); }
  clearCoupons() { return this.clear('coupons'); }
  couponNames() { return this.keys('coupons'); }
  putPhoto(name, blob) { return this.put('photos', name, blob); }
  getPhoto(name) { return this.get('photos', name); }
  deletePhoto(name) { return this.del('photos', name); }
  photoNames() { return this.keys('photos'); }
  clearPhotos() { return this.clear('photos'); }
  // Unfinished recipes (drafts) and the kept originals live in their own stores, so clean-up of unused recipe photos never touches them.
  putDraft(id, d) { return this.put('drafts', id, JSON.parse(JSON.stringify(d))); }
  getDraft(id) { return this.get('drafts', id); }
  deleteDraft(id) { return this.del('drafts', id); }
  draftIds() { return this.keys('drafts'); }
  clearDrafts() { return this.clear('drafts'); }
  putOriginal(name, blob) { return this.put('originals', name, blob); }
  getOriginal(name) { return this.get('originals', name); }
  deleteOriginal(name) { return this.del('originals', name); }
  originalNames() { return this.keys('originals'); }
  clearOriginals() { return this.clear('originals'); }
}
