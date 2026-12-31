// Port of ui/art/ArtManifest.kt + ArtScreen.kt: the illustrated page, pixel-accurate cutout hit testing,
// the first-load illumination, tap flashes and accessibility/keyboard nodes. 1 design px = 1 px of the 841-wide artwork.
import { h } from './dom.js';

export class ArtLoader {
  constructor(base = 'art/') { this.base = base; this.cuts = new Map(); this.data = new Map(); this.manifest = null; }
  async init() {
    const res = await fetch(this.base + 'manifest.json');
    this.manifest = await res.json();
    this.aspect = this.manifest.artSize[0] / this.manifest.artSize[1];
    return this;
  }
  page(key) {
    const p = this.manifest.pages[key];
    if (!p) throw new Error(`Unknown art page '${key}'`);
    const rect = (a) => ({ x: a[0], y: a[1], w: a[2], h: a[3], cx: a[0] + a[2] / 2, cy: a[1] + a[3] / 2 });
    return {
      key, clean: this.base.replace(/art\/$/, '') + p.clean, bg: p.bg,
      targets: p.targets.map((t) => ({ ...t, box: rect(t.box), hit: rect(t.hit), layerUrl: t.layer ? this.base.replace(/art\/$/, '') + t.layer : null })),
      regions: Object.fromEntries(Object.entries(p.regions || {}).map(([k, v]) => [k, rect(v)])),
      days: (p.days || []).map((d) => Object.fromEntries(Object.entries(d).map(([k, v]) => [k, rect(v)]))),
      region(name) { const r = this.regions[name]; if (!r) throw new Error(`Missing art region '${name}' on page '${key}'`); return r; },
      target(id) { return this.targets.find((t) => t.id === id); },
    };
  }
  /** Loads a cutout's alpha channel once so taps can be resolved against the real object silhouette. */
  async loadCut(url) {
    if (this.cuts.has(url)) return this.cuts.get(url);
    const p = (async () => {
      try {
        const blob = await (await fetch(url)).blob();
        const bmp = await createImageBitmap(blob);
        const c = document.createElement('canvas'); c.width = bmp.width; c.height = bmp.height;
        const ctx = c.getContext('2d', { willReadFrequently: true });
        ctx.drawImage(bmp, 0, 0);
        const data = ctx.getImageData(0, 0, c.width, c.height);
        this.data.set(url, data);
        return data;
      } catch { return null; }
    })();
    this.cuts.set(url, p);
    return p;
  }
  async preload(page) { await Promise.all(page.targets.filter((t) => t.layerUrl).map((t) => this.loadCut(t.layerUrl))); }
  contains(r, x, y) { return x >= r.x && x <= r.x + r.w && y >= r.y && y <= r.y + r.h; }
  opaqueAt(t, nx, ny) {
    if (!t.layerUrl || !this.contains(t.box, nx, ny)) return false;
    const img = this.data.get(t.layerUrl);
    if (!img) return false;
    const px = Math.min(img.width - 1, Math.max(0, Math.floor(((nx - t.box.x) / t.box.w) * img.width)));
    const py = Math.min(img.height - 1, Math.max(0, Math.floor(((ny - t.box.y) / t.box.h) * img.height)));
    return img.data[(py * img.width + px) * 4 + 3] > 24;
  }
  /** Resolves a tap: opaque object pixels first (top-most wins), then the smallest explicit box, then the nearest generous hit region. */
  resolve(page, nx, ny) {
    for (const t of [...page.targets].reverse()) if (this.opaqueAt(t, nx, ny)) return t;
    const boxes = page.targets.filter((t) => !t.layerUrl && this.contains(t.box, nx, ny)).sort((a, b) => a.box.w * a.box.h - b.box.w * b.box.h);
    if (boxes.length) return boxes[0];
    const inside = page.targets.filter((t) => this.contains(t.hit, nx, ny));
    if (!inside.length) return null;
    const score = (t) => { const dx = (nx - t.box.cx) / t.box.w, dy = (ny - t.box.cy) / t.box.h; return dx * dx + dy * dy; };
    return inside.reduce((a, b) => (score(b) < score(a) ? b : a));
  }
}

export const pct = (n) => `${(n * 100).toFixed(4)}%`;
export const place = (el, r) => { Object.assign(el.style, { position: 'absolute', left: pct(r.x), top: pct(r.y), width: pct(r.w), height: pct(r.h) }); return el; };
export const dp = (n) => `calc(var(--u) * ${n})`;
export const sp = (n) => `calc(var(--u) * ${n} * var(--ts, 1))`;

/**
 * A picture whose middle takes whatever height is left (the card in the Rolodex): what is above `head` hangs from the top of the screen, what is
 * below `foot` stands on the bottom, so the artwork reaches every edge without being pulled out of shape. Rows of the 1870-high artwork.
 */
export const ROLODEX = { head: 236, foot: 1640 };
const ALL = 1870;
const rowOf = ({ head, foot }, y) => (y <= head ? `calc(var(--top) + ${y} * var(--u))` : y >= foot ? `calc(100% - var(--foot) - ${ALL - y} * var(--u))`
  : `calc(var(--top) + ${head} * var(--u) + ${((y - head) / (foot - head)).toFixed(5)} * (100% - var(--foot) - ${ALL - foot} * var(--u) - var(--top) - ${head} * var(--u)))`);
const placeTall = (tall, el, r) => { const a = rowOf(tall, r.y * ALL), b = rowOf(tall, (r.y + r.h) * ALL); Object.assign(el.style, { position: 'absolute', left: pct(r.x), width: pct(r.w), top: a, height: `calc(${b} - ${a})` }); return el; };

/**
 * Builds an illustrated page. Returns { el, stage, page, scope, setEnabled, setGlowing, setDescribe, destroy }.
 * opts: { title, onTarget(id), describe(target)->string|null, enabled(id)->bool, glowing:Set, prefs }
 *   safe [from, to]: the part of the picture's height that has to stay clear of the camera and of the line at the foot of the screen; the rest may
 *     run under them, so the picture fills the screen. Where it still is narrower, the same scene lies out of focus around it.
 *   beside: what lies above this row may stand beside the camera, at the left or right (the back button of the drawer).
 *   edge: how much of its height, from the top, shows nothing but background. Where the screen goes on above the picture, that much is drawn out.
 *   tall { head, foot } and picture: see ROLODEX.
 *   names [[words, x, y], ...]: name tags for the objects, centred at a point of the 841-wide artwork. They come with the guide glow, again whenever
 *     someone taps where nothing is, and stay while namesStay().
 */
export function ArtPage(art, key, opts = {}) {
  // opts.inert: target ids whose artwork stays but whose touches are handled by code-rendered content (e.g. a scrolling tab strip)
  const page = art.page(key);
  if (opts.inert) page.targets = page.targets.filter((t) => !opts.inert.includes(t.id));
  const prefs = opts.prefs;
  const reduced = () => document.documentElement.dataset.reduced === '1';
  const { tall = null, safe: [from, to] = [0, 1], beside = from, edge = 0.0086 } = opts, put = tall ? (node, r) => placeTall(tall, node, r) : place;
  const el = h('div', { class: 'art-viewport' + (tall ? ' art-tall' : ''), role: 'region', 'aria-label': opts.title || key, 'data-page': key });
  el.style.cssText = `background:${page.bg};--from:${from};--beside:${beside};--to:${to};--edge:${edge};` + (tall ? `--head:${tall.head};--tail:${ALL - tall.foot};--mid:${tall.foot - tall.head}` : '');
  const picture = (cls = '') => h('img', { class: cls, src: opts.picture ?? page.clean, alt: '', draggable: 'false' }), part = (cls) => h('div', { class: cls }, picture());
  // behind: the scene out of focus; the picture, its own edge mirrored where the screen goes on; what this page adds to it; lamp light in the dark themes
  const dress = h('div', { class: 'art-place art-dress', 'aria-hidden': 'true' }), stage = h('div', { class: 'art-place art-stage' });
  el.append(...(tall ? [part('art-mid'), part('art-head'), part('art-tail'), part('art-over'), part('art-under')] : [picture('art-around'), h('div', { class: 'art-scene' }, part('art-over'), part('art-under'), picture('art-img'))]), dress, h('div', { class: 'art-evening', 'aria-hidden': 'true' }), stage);
  const fit = () => { layTags(); const w = el.clientWidth, hh = el.clientHeight, r = { x: stage.offsetLeft, y: stage.offsetTop, w: stage.offsetWidth, h: stage.offsetHeight }; if (!w || tall) return; el.classList.toggle('sides', r.x > 0.6); el.classList.toggle('framed', r.x > 0.6 || r.y > 0.6 || r.y + r.h < hh - 0.6); };
  const watch = typeof ResizeObserver === 'function' ? new ResizeObserver(fit) : null; watch?.observe(el);
  /** The row of the artwork at a height on the stage. */
  const rowAt = (y) => {
    if (!tall) return y / stage.clientHeight; const u = stage.clientWidth / 841, head = el.querySelector('.art-head'), tail = el.querySelector('.art-tail'), a = head.offsetTop + head.offsetHeight, b = tail.offsetTop;
    return (y <= a ? (y - head.offsetTop) / u : y >= b ? tall.foot + (y - b) / u : tall.head + ((y - a) / (b - a)) * (tall.foot - tall.head)) / ALL;
  };
  const state = { enabled: opts.enabled || (() => true), glowing: opts.glowing || new Set(), describe: opts.describe || (() => null) };

  // on a page that goes dark altogether, the things to touch stay visible
  if (tall) page.targets.forEach((t) => { if (t.layerUrl) stage.append(put(h('img', { class: 'art-lit', src: t.layerUrl, alt: '', draggable: 'false' }), t.box)); });
  // illumination layer
  const glowEls = new Map();
  const glowLayer = h('div', { class: 'art-glow' });
  page.targets.forEach((t) => {
    if (t.glow === false) return;
    const g = h('div', { class: 'glow ' + (t.layerUrl ? 'glow-cut' : 'glow-box'), 'data-glow': t.id });
    if (t.layerUrl) { g.style.webkitMaskImage = g.style.maskImage = `url(${t.layerUrl})`; }
    put(g, t.box);
    glowEls.set(t.id, g); glowLayer.append(g);
  });
  stage.append(glowLayer);

  // tap layer: whole physical objects resolve through their cutout alpha first
  const trigger = (id) => {
    if (!state.enabled(id)) return;
    const g = glowEls.get(id);
    if (g) { g.classList.remove('flash'); void g.offsetWidth; g.classList.add('flash'); }
    setTimeout(() => opts.onTarget && opts.onTarget(id), reduced() ? 0 : 130);
  };
  const tapLayer = h('div', { class: 'art-tap' });
  tapLayer.addEventListener('click', (e) => {
    const r = stage.getBoundingClientRect();
    const t = art.resolve(page, (e.clientX - r.left) / r.width, rowAt(e.clientY - r.top));
    if (t) trigger(t.id); else shine();   // a tap on nothing: a person looking for something to touch
  });
  stage.append(tapLayer);

  const tags = (opts.names ?? []).map(([words]) => h('span', { class: 'name-tag' }, words)), tagLayer = h('div', { class: 'art-names' + (opts.namesStay?.() ? ' stay' : ''), 'aria-hidden': 'true' }, tags); let tagsAway = 0;
  if (tags.length) stage.append(tagLayer);
  /** On its point, but never over the edge of the page. */
  const layTags = () => { const w = stage.offsetWidth, u = w / 841; tags.forEach((t, i) => { const [, x, y] = opts.names[i], half = t.offsetWidth / 2; t.style.left = `${Math.min(Math.max(x * u - half, 6), Math.max(6, w - 2 * half - 6))}px`; t.style.top = `${y * u - t.offsetHeight / 2}px`; }); };
  if (tags.length) { requestAnimationFrame(layTags); document.fonts?.ready?.then(layTags); }

  // accessibility / keyboard nodes (one real button per target)
  const nodes = new Map();
  page.targets.forEach((t) => {
    const b = h('button', { class: 'art-target', type: 'button', 'data-art': t.id, 'data-testid': `art:${t.id}`, 'aria-label': state.describe(t) || t.label, title: t.hint,
      onclick: (e) => { if (e.detail === 0 || e.pointerType === '') trigger(t.id); } });
    put(b, t.hit);
    nodes.set(t.id, b); stage.append(b);
  });
  const refreshLabels = () => page.targets.forEach((t) => { const b = nodes.get(t.id); b.setAttribute('aria-label', state.describe(t) || t.label); b.disabled = !state.enabled(t.id); });

  // overlay for code-rendered content (rows, text); sits above the tap layer
  const content = h('div', { class: 'art-content' });
  stage.append(content);

  // first-load illumination: teaches the first two visits of each page, then stays out of the way
  let played = false, shining = false;
  /** Everything that can be touched lights up, one after the other, and says what it is. */
  function shine() {
    if (shining) return; shining = true;
    const list = page.targets.filter((t) => t.glow !== false), long = (reduced() ? 700 : 520 + 120 * list.length) + 50;
    list.forEach((t, i) => {
      const g = glowEls.get(t.id);
      g.style.animationDelay = reduced() ? '0ms' : `${120 * i}ms`;
      g.classList.add(reduced() ? 'intro-reduced' : 'intro');
      setTimeout(() => g.classList.remove('intro', 'intro-reduced'), (reduced() ? 700 : 520) + (reduced() ? 0 : 120 * i) + 50);
    });
    layTags(); tagLayer.classList.add('on'); clearTimeout(tagsAway); tagsAway = setTimeout(() => tagLayer.classList.remove('on'), long + 4200); setTimeout(() => { shining = false; }, long);
  }
  const playIntro = () => {
    if (played) return; played = true;
    const guide = prefs ? prefs.glowGuide : true;
    const plays = prefs ? prefs.glowPlays(key) : 0;
    if (!guide || plays >= 2 || (art.shown && art.shown.has(key))) return;
    (art.shown ||= new Set()).add(key); prefs?.markGlowPlayed(key); shine();
  };
  art.preload(page).catch(() => {});
  requestAnimationFrame(() => setTimeout(playIntro, 60));

  const scope = {
    page, stage, content, art, dp, sp, place: put,
    region(name) { return put(h('div'), page.region(name)); },
  };
  return {
    el, stage, page, scope, content, trigger, place: put, dress,
    setGlowing(set) { state.glowing = set; glowEls.forEach((g, id) => g.classList.toggle('on', set.has(id))); },
    refreshLabels,
    setEnabled(fn) { state.enabled = fn; refreshLabels(); },
    setDescribe(fn) { state.describe = fn; refreshLabels(); },
    destroy() {},
    /** Called for every page when it goes, whatever a screen makes of `destroy`. */
    leave() { watch?.disconnect(); clearTimeout(tagsAway); },
  };
}
