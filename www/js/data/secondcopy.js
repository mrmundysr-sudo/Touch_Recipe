// A second, independent copy of everything, as ordinary files in the app's own folder. A web view keeps its database where iOS may clear it when
// the phone runs out of space; these files stay, and they are part of the phone's own backup. The copy follows a little behind the library, and is
// brought up to date when the app is left. If the database is ever found empty, the library is filled again from here.
import { plugin, isNative } from './native.js';
import { fromB64, toB64 } from './files.js';
import { Repository, MemoryBackend } from './repo.js';

const ROOT = 'Kept copy', DIR = 'LIBRARY', WAIT = 20000, LATEST = 90000;
const PILES = [['photos', 'photoNames', 'getPhoto', 'putPhoto'], ['originals', 'originalNames', 'getOriginal', 'putOriginal'], ['coupons', 'couponNames', 'getCoupon', 'putCoupon']];
const TYPES = { pdf: 'application/pdf', png: 'image/png', webp: 'image/webp', html: 'text/html', txt: 'text/plain' };
const fileOf = (keptId) => `${keptId.replaceAll('|', '~')}.json`, idOf = (file) => file.replace(/\.json$/, '').replaceAll('~', '|');

export class SecondCopy {
  constructor({ repo, drafts, backend, storage = globalThis.localStorage, fs = isNative() ? plugin('Filesystem') : null, clock = () => Date.now() }) { Object.assign(this, { repo, drafts, backend, storage, fs, clock }); this.have = null; this.last = null; this.since = 0; }
  get available() { return !!this.fs; }
  _at(path) { return { path: `${ROOT}/${path}`, directory: DIR }; }
  async _list(folder) { try { return (await this.fs.readdir(this._at(folder))).files.map((f) => (typeof f === 'string' ? { name: f } : f)); } catch { return []; } }
  async _put(path, blob) { await this.fs.writeFile({ ...this._at(path), data: toB64(new Uint8Array(await blob.arrayBuffer())), recursive: true }); }

  /** The newest complete library in the folder. Two files take turns, so one that was cut short never replaces the last good one. */
  async _newest() {
    let best = null;
    for (const file of ['library-a.json', 'library-b.json']) {
      try { const t = (await this.fs.readFile({ ...this._at(file), encoding: 'utf8' })).data, o = JSON.parse(t); if (o?.state && o.end === true && (!best || o.at > best.at)) best = { ...o, file }; } catch { /* not there, or not complete */ }
    }
    return best;
  }
  /** What the copy holds, or null. */
  async find() { const l = this.fs ? await this._newest() : null; return l ? { at: l.at, recipes: Object.keys(l.state.recipes ?? {}).length } : null; }

  /** Follows the library from now on. */
  watch() {
    if (!this.fs) return;
    const soon = () => { const now = this.clock(); this.since ||= now; clearTimeout(this.timer); this.timer = setTimeout(() => this.write().catch((e) => console.error('second copy', e)), Math.max(0, Math.min(WAIT, this.since + LATEST - now))); };
    this.repo.subscribe(soon); this.drafts.subscribe(soon); soon();
    const leaving = () => { if (this.since) { clearTimeout(this.timer); this.write().catch((e) => console.error('second copy', e)); } };
    plugin('App')?.addListener?.('pause', leaving); document.addEventListener?.('visibilitychange', () => { if (document.hidden) leaving(); });
  }

  /** Brings the copy up to date. Every picture is written once; the library last, so it never names a picture that is not there. */
  write(options = {}) { this.busy = (this.busy ?? Promise.resolve()).catch(() => {}).then(() => this._write(options)); return this.busy; }
  async _write({ empty = false }) {
    if (!this.fs) return null; this.since = 0;
    if (empty) { await this.fs.rmdir({ ...this._at(''), path: ROOT, recursive: true }).catch(() => {}); this.have = null; this.last = null; }
    if (!(await this.repo.flush())) { this.since = this.clock(); }        // what cannot be stored in the database is worth all the more here
    if (!this.have) {
      const l = await this._newest(); this.last = l?.file ?? null; this.have = {};
      for (const [pile] of PILES) { const said = l?.files?.[pile] ?? {}; this.have[pile] = new Map((await this._list(pile)).filter((f) => said[f.name] != null && (f.size == null || Number(f.size) === said[f.name])).map((f) => [f.name, said[f.name]])); }
      this.have.history = new Set((await this._list('history')).map((f) => idOf(f.name)));
    }
    let written = 0;
    for (const [pile, names, get] of PILES) {
      const here = await this.backend[names](), mine = this.have[pile];
      for (const n of here) if (!mine.has(n)) { const b = await this.backend[get](n); if (!b) continue; await this._put(`${pile}/${n}`, b); mine.set(n, b.size); written++; }
      if (here.length || !this.repo.recipeCount()) { const now = new Set(here); for (const n of [...mine.keys()]) if (!now.has(n)) { await this.fs.deleteFile(this._at(`${pile}/${n}`)).catch(() => {}); mine.delete(n); } }
    }
    const kept = new Set(await this.backend.keptIds());
    for (const id of kept) if (!this.have.history.has(id)) { const k = await this.backend.getKept(id); if (!k) continue; await this.fs.writeFile({ ...this._at(`history/${fileOf(id)}`), data: JSON.stringify(k), encoding: 'utf8', recursive: true }); this.have.history.add(id); }
    for (const id of [...this.have.history]) if (!kept.has(id)) { await this.fs.deleteFile(this._at(`history/${fileOf(id)}`)).catch(() => {}); this.have.history.delete(id); }

    const drafts = []; for (const id of await this.backend.draftIds()) { const d = await this.backend.getDraft(id); if (d) drafts.push({ id, d: d.undo ? { ...d, undo: [], redo: [] } : d }); }
    const settings = {}; try { for (let i = 0; i < this.storage.length; i++) { const k = this.storage.key(i); if (k && !k.startsWith('glow_')) settings[k] = this.storage.getItem(k); } } catch { /* settings can be made again */ }
    const file = this.last === 'library-a.json' ? 'library-b.json' : 'library-a.json';
    await this.fs.writeFile({ ...this._at(file), encoding: 'utf8', recursive: true, data: JSON.stringify({ at: this.clock(), state: this.repo.state, drafts, settings, files: Object.fromEntries(PILES.map(([p]) => [p, Object.fromEntries(this.have[p])])), end: true }) });
    this.last = file; return { pictures: written };
  }

  /** Makes room for the copy when the person asked for it: a library that is only unreadable is put aside, not thrown away; a database that cannot be opened at all is made new. */
  async setAside() {
    try { const text = await this.backend.raw(); if (text) await this.backend.putCopy(`unreadable-${this.clock()}`, text); } catch { await this.backend.startOver(); }
    this.have = null;
  }
  /** The copy as a library in memory, to make a backup file of it without the database. Pictures are read when their turn comes. */
  async asLibrary() {
    const l = await this._newest(), backend = new MemoryBackend(l.state), repo = await new Repository(backend).init(), names = (await this._list('photos')).map((f) => f.name);
    const photos = { all: async () => names, blob: async (n) => { const r = await this.fs.readFile(this._at(`photos/${n}`)); return typeof r.data === 'string' ? new Blob([fromB64(r.data)], { type: 'image/jpeg' }) : r.data; } };
    return { repo, photos, prefs: { exportable: () => ({}) } };
  }

  /** Fills an empty database again. The words are stored last and in one step, so an interruption only means that it starts again. */
  async bringBack(onProgress = () => {}) {
    const l = await this._newest(); if (!l) return null;
    const lists = []; for (const [pile, names, , put] of PILES) { const here = new Set(await this.backend[names]()); lists.push([pile, put, (await this._list(pile)).map((f) => f.name).filter((n) => !here.has(n))]); }
    const total = lists.reduce((n, [, , x]) => n + x.length, 0); let done = 0, pictures = 0;
    for (const [pile, put, files] of lists) for (const n of files) {
      onProgress(done++, total);
      try { const r = await this.fs.readFile(this._at(`${pile}/${n}`)); await this.backend[put](n, typeof r.data === 'string' ? new Blob([fromB64(r.data)], { type: TYPES[n.split('.').pop()] ?? 'image/jpeg' }) : r.data); pictures++; } catch (e) { console.error('second copy', n, e); }
    }
    for (const { id, d } of l.drafts ?? []) if (!(await this.backend.getDraft(id))) await this.backend.putDraft(id, d);
    const put = new Map(); for (const f of await this._list('history')) { try { put.set(idOf(f.name), JSON.parse((await this.fs.readFile({ ...this._at(`history/${f.name}`), encoding: 'utf8' })).data)); } catch (e) { console.error('second copy', f.name, e); } }
    try { for (const [k, v] of Object.entries(l.settings ?? {})) if (this.storage.getItem(k) == null) this.storage.setItem(k, v); } catch { /* settings can be made again */ }
    await this.backend.save(l.state, { put, del: new Set(), clear: false });
    return { at: l.at, recipes: Object.keys(l.state.recipes ?? {}).length, pictures };
  }
}
