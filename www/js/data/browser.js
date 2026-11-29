// The in-app recipe browser (iPhone): a web page with a box the person drags over the whole recipe. The native side (tools/patch_ios.py,
// TouchRecipeBrowserPlugin) scrolls the boxed part of the page and returns overlapping pictures of just that box. The bridge is injectable
// so the flow runs in tests.
import { plugin } from './native.js';

export class BrowserNative {
  constructor(p = null) { this._p = p; }
  get plugin() { return this._p || plugin('TouchRecipeBrowser'); }
  get available() { return !!this.plugin; }
  /** @returns {{ files: [{path,width,height}], url, title } | null} null when the person closed the browser without capturing */
  async open(url = '') {
    const r = await this.plugin.open({ url });
    if (!r || r.cancelled || !Array.isArray(r.files) || !r.files.length) return null;
    return { files: r.files, url: r.url || '', title: r.title || '' };
  }
}
