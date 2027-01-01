// Manual cut-out: drag the four corners over a picture and keep that part. The original picture is never changed.
import { h } from '../ui/dom.js';
import { sheet, bigButton } from '../ui/widgets.js';
import * as Img from '../data/imagetools.js';

const CORNERS = { tl: 'Top left corner', tr: 'Top right corner', br: 'Bottom right corner', bl: 'Bottom left corner' };
const AROUND = 22;    // half a handle stands out over the edge of the picture
const LEAST = 120;    // a very long page would become a thread if all of it had to be seen at once; from here on it is scrolled

export function cropSheet(blob, { title = 'Crop', onDone }) {
  let done = () => {};   // lets go of the picture, whether a part of it is kept or not
  sheet({ label: title, tall: true, content: (close) => {
    const url = URL.createObjectURL(blob);
    const img = h('img', { src: url, alt: 'Picture to crop', style: 'width:100%;display:block;pointer-events:none' });
    const box = h('div', { class: 'crop-box', 'data-testid': 'crop-box' });
    const stage = h('div', { class: 'crop-stage' }, img, h('div', { class: 'crop-shade' }, box));
    const room = h('div', { class: 'sheet-scroll crop-room', 'data-testid': 'crop-room' }, stage);
    const note = h('p', { class: 'sheet-note', 'aria-live': 'polite', 'data-testid': 'crop-note' }, 'Drag the four round handles so the box covers just the part you want.');
    // the picture has to fit into the room above the buttons. As wide as the page, a photo on a small iPhone had its two lower corners below the edge, out of reach
    const fit = () => {
      const w = img.naturalWidth, t = img.naturalHeight, wide = room.clientWidth - 2 * AROUND, high = room.clientHeight - 2 * AROUND; if (!w || !t || wide <= 0) return;
      stage.style.width = `${Math.floor(Math.min(wide, Math.max(LEAST, high * w / t)))}px`;
    };
    img.addEventListener('load', fit); const watch = new ResizeObserver(fit); watch.observe(room); done = () => { watch.disconnect(); URL.revokeObjectURL(url); };
    const r = { l: 0.1, t: 0.1, r: 0.9, b: 0.9 };
    const put = (k, x, y) => {
      if (k.includes('l')) r.l = Math.max(0, Math.min(x, r.r - 0.05)); else r.r = Math.min(1, Math.max(x, r.l + 0.05));
      if (k.includes('t')) r.t = Math.max(0, Math.min(y, r.b - 0.05)); else r.b = Math.min(1, Math.max(y, r.t + 0.05));
      layout();
    };
    const at = (k) => [k.includes('l') ? r.l : r.r, k.includes('t') ? r.t : r.b];
    const handles = Object.keys(CORNERS).map((k) => { const el = h('div', { class: 'crop-handle', 'data-testid': `crop-${k}`, role: 'slider', tabindex: '0', 'aria-label': CORNERS[k], 'aria-valuemin': '0', 'aria-valuemax': '100' }); stage.append(el); return [k, el]; });
    const layout = () => {
      box.style.left = r.l * 100 + '%'; box.style.top = r.t * 100 + '%'; box.style.width = (r.r - r.l) * 100 + '%'; box.style.height = (r.b - r.t) * 100 + '%';
      for (const [k, el] of handles) {
        const [x, y] = at(k).map((v) => Math.round(v * 100)); el.style.left = at(k)[0] * 100 + '%'; el.style.top = at(k)[1] * 100 + '%';
        el.setAttribute('aria-valuenow', x); el.setAttribute('aria-valuetext', `${x} percent from the left, ${y} percent from the top`);
      }
    };
    for (const [k, el] of handles) {
      el.addEventListener('pointerdown', (e) => { el.setPointerCapture(e.pointerId); e.preventDefault(); });
      el.addEventListener('pointermove', (e) => { if (!el.hasPointerCapture(e.pointerId)) return; const b = stage.getBoundingClientRect(); put(k, (e.clientX - b.left) / b.width, (e.clientY - b.top) / b.height); });
      el.addEventListener('keydown', (e) => { const by = { ArrowLeft: [-0.02, 0], ArrowRight: [0.02, 0], ArrowUp: [0, -0.02], ArrowDown: [0, 0.02] }[e.key]; if (!by) return; e.preventDefault(); const [x, y] = at(k); put(k, x + by[0], y + by[1]); });
    }
    layout();
    const auto = async () => {
      const f = Img.findPhotoRegion(await Img.decode(blob, 2400)); if (f) { Object.assign(r, { l: f.left, t: f.top, r: f.right, b: f.bottom }); layout(); }
      note.textContent = f ? 'Found. Drag a handle if it is a little off.' : 'No photo could be told apart here. Drag the handles to it.';
    };
    return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, title), note, room,
      h('div', { class: 'sheet-row' }, bigButton('Find the photo for me', auto, { primary: false, testid: 'crop-auto' }), bigButton('Keep this part', async () => { close(false); done(); onDone(await Img.cropRegion(blob, { left: r.l, top: r.t, right: r.r, bottom: r.b })); }, { testid: 'crop-keep' })),
      bigButton('Cancel', () => close(), { primary: false }));
  }, onDismiss: () => done() });
}
