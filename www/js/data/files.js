// Files outside the app's database: a file written piece by piece, handed to the share sheet, or fetched back.
import { plugin, isNative } from './native.js';
import { joined } from './zip.js';

const te = new TextEncoder();
export const fromB64 = (text) => Uint8Array.from(atob(text), (c) => c.charCodeAt(0));
export const toB64 = (bytes) => { let s = ''; const CH = 0x8000; for (let i = 0; i < bytes.length; i += CH) s += String.fromCharCode.apply(null, bytes.subarray(i, i + CH)); return btoa(s); };
/** Names from outside are only ever used when they are plain file names. */
export const isPlainName = (n) => typeof n === 'string' && /^[A-Za-z0-9_][A-Za-z0-9_.-]{0,120}$/.test(n) && !n.includes('..');
/** Ids become keys and file names, so one from outside is only used as it is when it is plain. */
export const isPlainId = (id) => typeof id === 'string' && /^[A-Za-z0-9_-]{1,80}$/.test(id) && id !== 'undefined';
/** Files that arrive before a recipe names them, and the clean-up that takes away what nothing names: one after the other, never at the same moment. */
let last = Promise.resolve();
export function oneAtATime(work) { const r = last.then(work); last = r.catch(() => {}); return r; }
/** Takes away again, newest first, what was added before something failed. */
export async function takeBack(steps) { for (const f of steps.reverse()) try { await f(); } catch (e) { console.error('could not be taken back', e); } }
export const outOfSpace = (e) => /quota|space|disk full|ENOSPC/i.test(`${e?.name} ${e?.message}`);

const CHUNK = 768 * 1024;   // a multiple of 3, so the pieces join up in base64
/** A file in the app's temporary folder. On the iPhone it goes to disk in pieces; in a plain browser it is collected and downloaded. */
export class FileMaker {
  constructor(name, mime = 'application/octet-stream') { this.name = name; this.mime = mime; this.fs = isNative() ? plugin('Filesystem') : null; this.buf = []; this.held = 0; this.size = 0; this.started = false; this.uri = null; }
  async write(bytes) {
    this.size += bytes.length; this.buf.push(bytes.slice()); this.held += bytes.length;
    if (this.fs) while (this.held >= CHUNK) await this._out(false); else if (this.buf.length > 64) this.buf = [new Blob(this.buf)];
  }
  async _out(last) {
    const all = joined(this.buf), n = last ? all.length : Math.floor(all.length / CHUNK) * CHUNK;
    for (let i = 0; i < n || (last && !this.started); i += CHUNK) {
      const data = toB64(all.subarray(i, Math.min(n, i + CHUNK)));
      if (this.started) await this.fs.appendFile({ path: this.name, data, directory: 'CACHE' });
      else { this.uri = (await this.fs.writeFile({ path: this.name, data, directory: 'CACHE' })).uri; this.started = true; }
    }
    this.buf = n < all.length ? [all.slice(n)] : []; this.held = all.length - n;
  }
  /** Finishes the file and makes sure that all of it is there. */
  async close() {
    if (!this.fs) { this.blob = new Blob(this.buf, { type: this.mime }); return this; }
    await this._out(true);
    const s = await this.fs.stat({ path: this.name, directory: 'CACHE' }).catch(() => null);
    if (s && Number(s.size) !== this.size) { await this.discard(); throw new Error('The file is not complete.'); }
    return this;
  }
  async discard() { this.buf = []; if (this.started) await this.fs.deleteFile({ path: this.name, directory: 'CACHE' }).catch(() => {}); }
  /** Opens the share sheet (Save to Files, AirDrop, Messages…). False when the person closed it without choosing. */
  async share(title) {
    if (this.fs) {
      try { await plugin('Share').share({ title: this.name, url: this.uri, dialogTitle: title }); return true; }
      catch (e) { if (/cancel/i.test(String(e?.message))) return false; throw e; }
    }
    const url = URL.createObjectURL(this.blob), a = document.createElement('a'); a.href = url; a.download = this.name; document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(url), 5000);
    return true;
  }
}
/** Saves or shares something small in one go. */
export async function saveFile(name, bytesOrText, mime, title = 'Save your backup') {
  const f = new FileMaker(name, mime); await f.write(typeof bytesOrText === 'string' ? te.encode(bytesOrText) : bytesOrText); await f.close(); return f.share(title);
}
/** A file another app handed over (Messages, AirDrop, Files) -> Blob. */
export async function fetchFile(url) {
  const c = globalThis.Capacitor;
  if (c?.convertFileSrc) { try { const r = await fetch(c.convertFileSrc(url)); if (r.ok) { const b = await r.blob(); if (b.size) return b; } } catch { /* read it the other way */ } }
  const r = await plugin('Filesystem').readFile({ path: url }); return typeof r.data === 'string' ? new Blob([fromB64(r.data)]) : r.data;
}
