// The in-app recipe browser (iPhone): a web page with a box the person drags over the whole recipe. The native side (tools/patch_ios.py,
// TouchRecipeBrowserPlugin) scrolls the boxed part of the page and returns overlapping pictures of just that box. The bridge is injectable
// so the flow runs in tests.
//
// When the open page carries its recipe as data (app/src/main/assets/hasrecipe.js tells), "Bring it in" returns the whole page as `html`.
//
// Live mode (Paste Recipe URL, when the page has no recipe data): `openLive` shows the same browser, but the person selects the page's own
// words on the live page (engine/livesel.js; the page-side code is tools/swift/livepage.js) and nothing is photographed.
import { plugin } from './native.js';

const page = (r) => ({ html: String(r.html), url: r.url || '', title: r.title || '' });

export class BrowserNative {
  constructor(p = null) { this._p = p; }
  get plugin() { return this._p || plugin('TouchRecipeBrowser'); }
  get available() { return !!this.plugin; }
  /** The live page needs the newer native method; an older build of the app only has `open`. */
  get liveAvailable() { const p = this.plugin; return !!p && typeof p.openLive === 'function'; }
  /** Was a web address copied? Only that much is asked, without reading it. @returns the number of the copy, or null */
  async copiedLink() {
    const p = this.plugin; if (!p || typeof p.copiedLink !== 'function') return null;
    try { const r = await p.copiedLink(); return r?.link ? Number(r.change) || 0 : null; } catch { return null; }
  }
  /** Forgets which websites were opened in the app: their cookies and stored pages. What the app keeps itself is not touched. */
  async forgetVisits() { const p = this.plugin; if (typeof p?.forgetVisits === 'function') try { await p.forgetVisits(); } catch (e) { console.error(e); } }
  /** @returns {{ files: [{path,width,height}], url, title } | { html, url, title } | null} null when the person closed the browser without capturing */
  async open(url = '', { store = false } = {}) {
    const r = await this.plugin.open({ url, store });
    if (r && !r.cancelled && r.html) return page(r);
    if (!r || r.cancelled || !Array.isArray(r.files) || !r.files.length) return null;
    return { files: r.files, url: r.url || '', title: r.title || '' };
  }
  /**
   * @param whole offer to bring in the page's own recipe data; `readIt`: do so at once, because the person asked for this very page; `note`: what to say first
   * @returns {{ lines: [{cat, text}], url, title, count } | { html, url, title } | null} the words the person selected, one line per block of the page, each with
   * its category, or the page itself; null when the browser was closed
   */
  async openLive(url = '', { whole = true, readIt = false, note = '' } = {}) {
    const r = await this.plugin.openLive({ url, whole, readIt, note });
    if (r && !r.cancelled && r.html) return page(r);
    if (!r || r.cancelled || !Array.isArray(r.lines)) return null;
    return { lines: r.lines.filter((l) => l && l.text && l.cat), url: r.url || '', title: r.title || '', count: Number(r.count) || 0 };
  }
}
