// The in-app recipe browser (iPhone): a web page with a box the person drags over the whole recipe. The native side (tools/patch_ios.py,
// TouchRecipeBrowserPlugin) scrolls the boxed part of the page and returns overlapping pictures of just that box. The bridge is injectable
// so the flow runs in tests.
//
// Live mode (Paste Recipe URL, when the page has no recipe data): `openLive` shows the same browser, but the person selects the page's own
// words on the live page (engine/livesel.js; the page-side code is tools/swift/livepage.js) and nothing is photographed.
import { plugin } from './native.js';

export class BrowserNative {
  constructor(p = null) { this._p = p; }
  get plugin() { return this._p || plugin('TouchRecipeBrowser'); }
  get available() { return !!this.plugin; }
  /** The live page needs the newer native method; an older build of the app only has `open`. */
  get liveAvailable() { const p = this.plugin; return !!p && typeof p.openLive === 'function'; }
  /** @returns {{ files: [{path,width,height}], url, title } | null} null when the person closed the browser without capturing */
  async open(url = '', { store = false } = {}) {
    const r = await this.plugin.open({ url, store });
    if (!r || r.cancelled || !Array.isArray(r.files) || !r.files.length) return null;
    return { files: r.files, url: r.url || '', title: r.title || '' };
  }
  /** @returns {{ lines: [{cat, text}], url, title, count } | null} the words the person selected, one line per block of the page, each with its category; null when the browser was closed */
  async openLive(url = '') {
    const r = await this.plugin.openLive({ url });
    if (!r || r.cancelled || !Array.isArray(r.lines)) return null;
    return { lines: r.lines.filter((l) => l && l.text && l.cat), url: r.url || '', title: r.title || '', count: Number(r.count) || 0 };
  }
}
