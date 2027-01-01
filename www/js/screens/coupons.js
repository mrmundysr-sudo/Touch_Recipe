// Port of shop/CouponActivity.kt: a wallet of coupon pictures that works offline at the till.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { say, sheet, confirmDialog, backChip, chip, bigButton } from '../ui/widgets.js';
import { actions, form, safely } from './shop/kit.js';
import { storeLabel } from './shop/dialogs.js';
import { takePicture, readBarcodes, readText, canRead } from './shop/camera.js';
import { ShopStore } from '../data/shopstore.js';
import { plugin } from '../data/native.js';
import { openLink } from '../ui/shared.js';
import * as Planner from '../engine/planner.js';
import { dayText } from '../engine/heritage.js';

export const REMINDER = 'Not all coupons can be redeemed from a phone screen. Keep original paper coupons as backup and follow the coupon’s terms.';
const TABS = ['Active', 'Used', 'Expired'];
export const couponTab = (c, today = Planner.today()) => (c.used ? 'Used' : c.expires && c.expires < today ? 'Expired' : 'Active');
/** "Expires January 31, 2028", "Expires today", "Expired December 31, 2026": with the year, because a coupon can outlive it. */
export const lastDay = (expires, today = Planner.today()) => `${expires < today ? 'Expired' : 'Expires'} ${dayText(expires, today).replace(/^(Today|Yesterday)$/, (w) => w.toLowerCase())}`;

export function couponsScreen(params, ctx, nav) {
  const db = new ShopStore(ctx.repo);
  const all = () => ctx.repo.shop.coupons;
  let tab = 0, pos = 0, url = null, bright = null, token = 0;
  const body = h('div', { class: 'plain-body coupon-body' });
  const el = h('div', { class: 'plain', 'data-testid': 'coupons' }, h('div', { class: 'plain-bar' }, backChip(() => nav.backOr(Routes.GROCERY)), h('h1', null, 'Coupons')), body);

  const save = () => ctx.repo.touchShop();
  async function add(camera) {
    const picture = await takePicture({ camera });
    if (!picture) return;
    const id = crypto.randomUUID();
    await ctx.backend.putCoupon(id, picture);
    const coupon = { id, title: 'Coupon', terms: '', store: '', item: '', expires: '', link: '', paper: false, activated: false, used: false };
    all().push(coupon); tab = 0; pos = all().filter((c) => couponTab(c) === 'Active').length - 1; save();
    edit(coupon);
  }
  function edit(c) {
    const stores = db.stores().map(storeLabel), items = ctx.repo.shopList().live().map((l) => l.label);
    const options = (list, current) => [['', 'Any'], ...[...new Set([current, ...list].filter(Boolean))].map((x) => [x, x])];
    form('Edit coupon', [
      { name: 'title', label: 'Name', value: c.title }, { name: 'terms', label: 'Terms', multiline: true, value: c.terms },
      { name: 'store', label: 'Store', options: options(stores, c.store), value: c.store }, { name: 'item', label: 'Item', options: options(items, c.item), value: c.item },
      { name: 'expires', label: 'Expires', type: 'date', value: c.expires }, { name: 'link', label: 'Activation link', inputmode: 'url', value: c.link },
      { name: 'paper', label: 'I have the paper original', type: 'check', value: c.paper }, { name: 'activated', label: 'Activated', type: 'check', value: c.activated },
    ], 'Save', (v) => {
      if (v.link && !/^https:\/\/[^\s]+\.[^\s]+$/i.test(v.link)) throw new Error('Activation links must start with https://');
      Object.assign(c, v, { title: v.title || 'Coupon' }); save();
    }, { extra: canRead() ? (inputs) => h('button', { type: 'button', class: 'text-btn', onclick: () => safely(async () => {
      const blob = await ctx.backend.getCoupon(c.id);
      const text = blob ? (await readText(blob)).trim() : '';
      if (text) inputs.terms.value = text.slice(0, 2000); else say('No words were read from the picture.');
    }) }, 'Read visible terms from image') : null });
  }
  async function zoom(c) {
    const blob = await ctx.backend.getCoupon(c.id);
    if (!blob) return;
    const { boxes } = await readBarcodes(blob).catch(() => ({ boxes: [] }));
    const src = URL.createObjectURL(blob);
    let shown = src;
    if (boxes.length) {
      const bmp = await createImageBitmap(blob), b = boxes[0];
      const pad = 0.04, x = Math.max(0, b.left - pad) * bmp.width, y = Math.max(0, b.top - pad) * bmp.height;
      const w = Math.min(bmp.width - x, (b.width + pad * 2) * bmp.width), ht = Math.min(bmp.height - y, (b.height + pad * 2) * bmp.height);
      const canvas = h('canvas', { width: Math.round(w), height: Math.round(ht) });
      canvas.getContext('2d').drawImage(bmp, x, y, w, ht, 0, 0, canvas.width, canvas.height);
      shown = canvas.toDataURL('image/png');
    }
    sheet({ label: boxes.length ? 'Barcode' : 'Coupon', tall: true, onDismiss: () => URL.revokeObjectURL(src), content: h('div', { class: 'sheet-col zoom' }, h('img', { src: shown, alt: boxes.length ? 'Coupon barcode, enlarged' : c.title }), h('p', { class: 'sheet-note' }, REMINDER)) });
  }
  async function brightness() {
    const p = plugin('TouchRecipeOcr');
    if (!p?.setBrightness) { say('Turn up the screen brightness in Control Center.'); return; }
    if (bright != null) { await p.setBrightness({ value: bright }); bright = null; } else { bright = (await p.setBrightness({ value: 1 }))?.previous ?? 0.6; }
    render();
  }

  function render() {
    const mine = ++token;
    const list = all().filter((c) => couponTab(c) === TABS[tab]);
    pos = Math.min(Math.max(pos, 0), Math.max(list.length - 1, 0));
    const c = list[pos];
    const picture = h('button', { type: 'button', class: 'coupon-picture', 'aria-label': 'Enlarge the barcode', onclick: () => c && safely(() => zoom(c)) });
    if (c) ctx.backend.getCoupon(c.id).then((b) => {
      if (mine !== token || !b) return;
      if (url) URL.revokeObjectURL(url);
      url = URL.createObjectURL(b); mount(picture, h('img', { src: url, alt: c.title }));
    });
    let sx = null;
    picture.addEventListener('touchstart', (e) => { sx = e.touches[0].clientX; }, { passive: true });
    picture.addEventListener('touchend', (e) => { const dx = e.changedTouches[0].clientX - sx; if (Math.abs(dx) > 60) { e.preventDefault(); pos += dx < 0 ? 1 : -1; render(); } });
    mount(body,
      h('div', { class: 'sheet-row' }, ...(canRead() ? [bigButton('Photo coupon', () => safely(() => add(true)), { testid: 'coupon-photo' })] : []), bigButton('Import image', () => safely(() => add(false)), { primary: false, testid: 'coupon-import' })),
      h('div', { class: 'chips', style: 'margin:12px 0' }, TABS.map((t, i) => chip(`${t} (${all().filter((x) => couponTab(x) === t).length})`, tab === i, () => { tab = i; pos = 0; render(); }))),
      !c ? h('p', { 'data-testid': 'coupon-empty' }, tab === 0 ? 'No coupons yet. Photograph one or import a screenshot and it will be here at the till, even offline.' : `No ${TABS[tab].toLowerCase()} coupons.`) : h('div', { class: 'coupon-card' },
        h('h2', null, c.title),
        h('p', { class: 'sheet-note' }, [c.store, c.item, c.expires && lastDay(c.expires), c.paper && 'Paper original kept', c.activated && 'Activated'].filter(Boolean).join(' · ')),
        picture,
        list.length > 1 ? h('div', { class: 'row-line' }, bigButton('‹', () => { pos = (pos - 1 + list.length) % list.length; render(); }, { primary: false }), h('div', { style: 'flex:1;text-align:center' }, `${pos + 1} of ${list.length}`), bigButton('›', () => { pos = (pos + 1) % list.length; render(); }, { primary: false })) : null,
        c.terms ? h('p', { class: 'coupon-terms' }, c.terms) : null,
        h('div', { class: 'sheet-row' }, bigButton(c.used ? 'Mark unused' : 'Mark used', () => { c.used = !c.used; save(); }, { testid: 'coupon-used' }), bigButton(bright == null ? 'Brighten screen' : 'Normal brightness', () => safely(brightness), { primary: false })),
        h('div', { class: 'sheet-row', style: 'margin-top:8px' },
          bigButton('Edit', () => edit(c), { primary: false }),
          bigButton('More…', () => actions(c.title, [
            ...(c.link ? [{ label: 'Open activation link', run: () => openLink(c.link) }] : []),
            { label: 'Delete coupon', danger: true, testid: 'coupon-delete', run: () => confirmDialog('Delete this coupon?', 'The picture is removed from this iPhone.', 'Delete', () => safely(async () => { await ctx.backend.deleteCoupon(c.id); ctx.repo.shop.coupons = all().filter((x) => x.id !== c.id); save(); }), true) },
          ]), { primary: false, testid: 'coupon-more' }))),
      h('p', { class: 'sheet-note', style: 'margin-top:16px' }, REMINDER));
  }
  const off = ctx.repo.subscribe(render);
  render();
  return { el, destroy() { off(); token++; if (url) URL.revokeObjectURL(url); if (bright != null) plugin('TouchRecipeOcr')?.setBrightness?.({ value: bright }); } };
}
