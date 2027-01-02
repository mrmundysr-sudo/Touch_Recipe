// Port of shop/ShoppingActivity.kt: one shopping list shared with recipes and the meal planner. Painted header, aisles on parchment,
// swipe to check off or select, undo for everything, prices, stores, budget, coupons, scanning and backup.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { say, undoable, confirmDialog, fitText, chip } from '../ui/widgets.js';
import { actions, choose, form, info, cents, amount, dateText, safely } from './shop/kit.js';
import { shopDialogs, storeLabel, productLabel } from './shop/dialogs.js';
import { ShopStore } from '../data/shopstore.js';
import * as C from '../engine/shop/core.js';
import * as N from '../engine/shop/names.js';
import { say as sayLine, amounts } from '../engine/shop/say.js';
import { glyph } from '../ui/parts.js';
import * as R from '../engine/shop/rules.js';
import * as Shop from '../engine/shop/backup.js';
import * as Planner from '../engine/planner.js';
import { BackupManager, saveFile, fromB64 } from '../data/backup.js';
import { outOfSpace } from '../data/files.js';
import { keepAwake } from '../data/notify.js';
import { createVoice } from '../data/speech.js';
import { VoiceEntries } from '../engine/shop/voice.js';
import { shareText, pickFile } from '../ui/shared.js';

const ACTIONS = ['Check off', 'Move aisle', 'Mark staple', 'Last bought', 'Remove staple', 'Trash', 'Mark Have', 'Need again'];
const { UnitSize, pretty } = N;
const up = R.upFirst;
const session = { selected: new Set(), action: 0, draft: '' };

export function groceryScreen(params, ctx, nav) {
  const db = new ShopStore(ctx.repo);
  const core = () => ctx.repo.shopList();
  const dlg = shopDialogs(ctx, nav, db);
  const { selected } = session;
  let lit = null, voice = null, settle = null;
  /** Ticked off a moment ago: these keep their place until the shopper pauses, so the list never moves under a thumb that is about to tick the next one. */
  const settling = new Set(), SETTLE = 1100;

  const el = h('div', { class: 'shop', 'data-testid': 'shop' });
  const header = h('header', { class: 'shop-head' });
  const rows = h('div', { class: 'shop-rows' });
  const list = h('div', { class: 'shop-list', 'data-testid': 'grocery-list' }, rows);
  const rail = h('div', { class: 'shop-rail', hidden: true });
  const chips = h('div', { class: 'shop-suggest', hidden: true });
  const entry = h('input', { class: 'shop-entry', type: 'text', placeholder: 'Add milk, eggs, bread…', 'aria-label': 'Add groceries', enterkeyhint: 'done', autocapitalize: 'sentences', value: session.draft, 'data-testid': 'shop-entry',
    oninput: () => { session.draft = entry.value; suggestions(); }, onfocus: () => { el.classList.add('typing'); suggestions(); },
    onblur: () => setTimeout(() => { if (document.activeElement !== entry) { el.classList.remove('typing'); chips.hidden = true; } }, 150),
    onkeydown: (e) => { if (e.key === 'Enter') { e.preventDefault(); if (entry.value.trim()) quickAdd(); else entry.blur(); } } });
  const navItem = (icon, label, run, testid) => h('button', { class: 'shop-nav', type: 'button', onclick: () => safely(run), 'data-testid': testid }, glyph(icon, 23), label);
  const dock = h('div', { class: 'shop-dock' }, chips,
    h('div', { class: 'shop-composer' }, entry,
      h('button', { class: 'shop-mic', type: 'button', 'aria-label': 'Add by voice', onclick: () => safely(startVoice) }, glyph('Mic', 24)),
      h('button', { class: 'shop-add', type: 'button', 'aria-label': 'Add', 'data-testid': 'shop-add', onpointerdown: (e) => e.preventDefault(), onclick: () => quickAdd() }, glyph('Plus', 24))),
    h('nav', { class: 'shop-navs' },
      navItem('Scan', 'Scan', () => scan(false), 'nav-scan'), navItem('Receipt', 'Receipt', () => scan(true), 'nav-receipt'), navItem('Shop', 'Stores', () => storesMenu(), 'nav-stores'),
      navItem('Ticket', 'Coupons', () => nav.go(Routes.COUPONS), 'nav-coupons'), navItem('Clipboard', 'Paste list', () => paste(), 'nav-paste')));
  el.append(header, list, rail, dock);

  // ---- changes ----------------------------------------------------------------------------------------------------
  function mutate(done, fn) {
    safely(() => { if (fn() === false) say('No change'); else if (done) undoable(done, undo); });
  }
  function undo() {
    const what = core().latest;
    if (!what) { say('Nothing to undo yet'); return; }
    settling.clear(); core().undo(); say('Undid: ' + what.toLowerCase());
  }
  function quickAdd() {
    const parsed = N.quick(entry.value);
    if (!parsed.length) { say('Type an item first'); return; }
    const what = parsed.length === 1 ? up(sayLine(parsed[0].raw, parsed[0].original, [{ amount: parsed[0].quantity, unit: parsed[0].unit }]).name) : `${parsed.length} items`;
    entry.value = session.draft = '';
    mutate(`Added ${what}`, () => core().add(parsed));
    suggestions();
  }
  function suggestions() {
    const typed = entry.value, last = typed.slice(typed.lastIndexOf(',') + 1).trim();
    const found = document.activeElement === entry ? R.suggest(core().state, last) : [];
    chips.hidden = !found.length;
    mount(chips, found.map((name) => h('button', { class: 'chip', type: 'button', onpointerdown: (e) => e.preventDefault(), onclick: () => {
      entry.value = (typed.includes(',') ? typed.slice(0, typed.lastIndexOf(',')) + ', ' : '') + name; quickAdd();
    } }, name)));
  }
  function paste(prefill = '', source = 'Batch') {
    form('Paste a list', [{ name: 'text', label: 'One item per line', multiline: true, value: prefill, placeholder: '2 cups flour\n3 tbsp flour\n6 eggs' }], 'Add batch', (v) => {
      const lines = v.text.split(/[\n;]+/).filter((l) => l.trim());
      const parsed = lines.map(N.item).filter(Boolean);
      if (!parsed.length || parsed.length !== lines.length || parsed.length > 250) throw new Error('Check the quantities and keep the batch under 251 lines.');
      mutate(`Added ${parsed.length} items`, () => core().add(parsed, `${source} ${new Date().toLocaleString('en-US')} · ${Date.now() % 100000}`));
    }, { note: 'The whole batch can be removed later in Rescue.' });
  }

  async function startVoice() {
    voice ??= createVoice();
    const nope = (why) => info('Voice adding', `${why}\nTip: tap the add box and use the microphone on your keyboard instead. Separate items with commas.`);
    if (!voice.supported) { nope('Voice adding needs the app on an iPhone.'); return; }
    let status = await voice.status();
    if (status.permission === 'prompt') status = { ...status, ...(await voice.request()) };
    if (status.permission !== 'granted') { nope('Microphone or speech recognition permission is off. You can turn it on in Settings.'); return; }
    const { sheet, bigButton } = await import('../ui/widgets.js');
    const entries = new VoiceEntries();
    let listening = false;
    const kept = h('ul', { class: 'heard-kept', 'data-testid': 'voice-kept' });
    const heard = h('p', { class: 'heard', 'aria-live': 'polite', 'data-testid': 'voice-heard' });
    const prompt = () => (entries.kept.length ? 'Listening… say the next one.' : 'Listening… say your groceries.');
    const show = (message = null) => { mount(kept, entries.kept.map((t) => h('li', null, glyph('Check', 18), up(t)))); heard.textContent = message ?? (entries.current || prompt()); };
    const begin = async () => {
      try { await voice.start({}); listening = true; show(); } catch { listening = false; show('Voice recognition couldn’t start.'); }
    };
    const off = voice.on((e) => {
      if (e.type === 'transcript') { entries.hear(e.text, e.session ?? 0); show(); }
      else if (e.type === 'listening') { listening = e.listening; if (!e.listening && e.reason !== 'stopped') show(e.message || 'Listening paused. Tap + to carry on.'); }
    });
    const next = async () => {
      const added = entries.keep();
      if (!listening) await begin(); else { if (added) await voice.restart(); show(); }
    };
    const stop = () => { off(); voice.stop(); };
    sheet({ label: 'Listening', onDismiss: stop, content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Add by voice'),
      h('p', { class: 'sheet-note' }, 'Tap + after each entry to keep it and say the next.'),
      h('div', { class: 'sheet-scroll' }, kept, heard),
      h('div', { class: 'voice-actions' }, bigButton('Cancel', () => close(), { primary: false }),
        h('button', { type: 'button', class: 'voice-more', 'aria-label': 'Keep this entry and listen for the next', 'data-testid': 'voice-more', onclick: () => safely(next) }, '+'),
        bigButton('Review items', () => {
          stop(); close(false);
          const inputs = entries.inputs();
          if (inputs.length) paste(inputs.map((i) => i.original).join('\n'), 'Voice'); else say('Didn’t catch any items.');
        }, { testid: 'voice-review' }))) });
    show();
    await begin();
  }

  // ---- header -----------------------------------------------------------------------------------------------------
  const at = (node, x0, y0, x1, y1) => { Object.assign(node.style, { left: `${(x0 / 841) * 100}%`, top: `${(y0 / 410) * 100}%`, width: `${((x1 - x0) / 841) * 100}%`, height: `${((y1 - y0) / 410) * 100}%` }); return node; };
  const hot = (label, run, box, testid, cls = 'hot', text = null) => at(h('button', { class: cls, type: 'button', 'aria-label': label, 'data-testid': testid, onclick: () => safely(run) }, text), ...box);
  function drawHeader(all, purchases, prices) {
    const toGet = all.filter((l) => !l.checked && !C.allHave(l)).length, inCart = all.filter((l) => l.checked).length, atHome = all.filter((l) => !l.checked && C.allHave(l)).length;
    const headline = !all.length ? 'Nothing yet' : !toGet && inCart ? 'All in the cart' : [`${toGet} to get`, inCart && `${inCart} in cart`, atHome && !inCart && `${atHome} at home`].filter(Boolean).join(' · ');
    const total = toGet + inCart;
    const b = R.totals(all, prices), spent = db.spent(), budget = ctx.repo.shop.budgetCents;
    const over = budget > 0 && Math.max(b.cost, spent) > budget;
    const money = [(b.priced > 0 || b.cost > 0) && `Est. ${R.money(b.remainingCost)} left (${b.remainingPriced} of ${b.remainingLines} priced)`, spent > 0 && `Spent ${R.money(spent)}`, budget > 0 && `${over ? 'Over budget' : 'Budget'} ${R.money(budget)}`].filter(Boolean).join('  ·  ');
    const latest = core().latest;
    const undoBtn = hot(latest ? `Undo ${latest}` : 'Nothing to undo', undo, [500, 16, 600, 116], 'shop-undo', 'round' + (latest ? '' : ' dim'), glyph('Undo', 22));
    mount(header,
      hot('Back to Touch Recipe', () => nav.backOr(Routes.HUB), [20, 8, 130, 118], 'shop-back'),
      undoBtn, hot('Share list', share, [612, 16, 712, 116], 'shop-share', 'round', glyph('Share', 22)), hot('More options', mainMenu, [724, 16, 824, 116], 'shop-more', 'round', glyph('More', 22)),
      hot('Add this week’s planned meals', addPlannedMeals, [286, 290, 360, 374], 'shop-week'),
      at(h('button', { class: 'summary', type: 'button', 'data-testid': 'shop-summary', 'aria-label': `${headline}. ${money}. Budget and spending.`, onclick: spendingMenu }, fitText(headline, {})), 46, 303, 293, 361),
      inCart ? at(h('div', { class: 'progress', role: 'progressbar', 'aria-label': 'Items in the cart', 'aria-valuemax': String(total), 'aria-valuenow': String(inCart) }, h('i', { style: `width:${(inCart / total) * 100}%` })), 46, 362, 350, 374) : null,
      money ? at(h('button', { class: 'money' + (over ? ' over' : ''), type: 'button', 'data-testid': 'shop-money', onclick: spendingMenu }, fitText(money, {})), 46, 374, 520, 410) : null);
  }

  // ---- list -------------------------------------------------------------------------------------------------------
  const rowEls = new Map();
  function render() {
    if (!el.isConnected && el.dataset.drawn) return;
    el.dataset.drawn = '1';
    const scrollTop = list.scrollTop;
    for (const k of [...settling]) if (!core().state.lines[k]?.checked) settling.delete(k);
    const all = core().live(settling);
    const showHave = ctx.repo.shop.showHave !== false;
    const live = showHave ? all : all.filter((l) => !(C.allHave(l) && !l.checked));
    const stores = db.stores(), products = db.products(), purchases = db.purchases();
    const prices = Object.fromEntries(all.map((r) => [r.key, R.estimate(r, { stores, products, purchases, receipts: core().state.receipts, quotes: db.quotes(r) })]));
    for (const k of [...selected]) if (!live.some((l) => l.key === k)) selected.delete(k);
    rowEls.clear();
    drawHeader(all, purchases, prices);
    const done = live.filter((l) => l.checked && !settling.has(l.key)), open = live.filter((l) => !done.includes(l));
    const kids = [];
    const groups = (items) => {
      const by = new Map();
      for (const l of items) { const g = C.allHave(l) && !l.checked ? 'Have at home' : l.aisle; if (!by.has(g)) by.set(g, []); by.get(g).push(l); }
      for (const [g, ls] of by) { kids.push(h('h3', { class: 'aisle' }, `${g} · ${ls.length}`)); kids.push(...ls.map((l) => row(l, products, prices[l.key]))); }
    };
    const ids = [...new Set(open.map((l) => l.storeId))];
    if (ids.length > 1 || ids.some(Boolean)) {
      ids.sort((a, b) => (Number(!!a) - Number(!!b)) || String(stores.find((s) => s.id === a)?.name ?? '').localeCompare(String(stores.find((s) => s.id === b)?.name ?? '')));
      for (const id of ids) {
        const branch = stores.find((s) => s.id === id);
        kids.push(h('h2', { class: 'store-head' }, branch?.name ?? 'Any store'));
        if (branch) kids.push(branch.address ? h('p', { class: 'store-addr' }, branch.address) : null, h('div', { class: 'store-acts' },
          h('button', { type: 'button', class: 'chip', onclick: () => dlg.goThere(branch) }, 'Directions'), h('button', { type: 'button', class: 'chip', onclick: () => dlg.call(branch) }, 'Call'), h('button', { type: 'button', class: 'chip', onclick: () => dlg.visit(branch) }, 'Website')));
        groups(open.filter((l) => l.storeId === id));
      }
    } else groups(open);
    if (!open.length) kids.push(emptyState(done.length > 0, !all.length));
    if (done.length) {
      kids.push(h('div', { class: 'cart-head' }, h('h3', { class: 'aisle' }, `In the cart · ${done.length}`), h('button', { class: 'text-btn', type: 'button', 'data-testid': 'finish-trip', onclick: finishTrip }, 'Finish trip')));
      const dates = core().state.dates;
      kids.push(...done.sort((a, b) => (dates[b.key] ?? 0) - (dates[a.key] ?? 0)).map((l) => row(l, products, prices[l.key])));
    }
    if (live.length) kids.push(h('p', { class: 'shop-hint' }, 'Swipe a name right to select, or drag down the left edge.'));
    mount(rows, kids);
    list.scrollTop = scrollTop;
    drawRail();
  }

  function emptyState(shopped, blank) {
    const staples = R.missingStaples(core().state).length;
    const button = (label, run, primary, testid) => h('button', { class: `big-btn ${primary ? 'primary' : 'outline'}`, type: 'button', 'data-testid': testid, onclick: () => safely(run) }, label);
    return h('div', { class: 'shop-empty', 'data-testid': 'grocery-empty' },
      shopped ? null : h('div', { class: 'cart-art', 'aria-hidden': 'true' }, glyph('Basket', 64)),
      h('h2', null, shopped ? 'That’s everything' : blank ? 'Your list is empty' : 'Nothing to shop for here'),
      h('p', null, shopped ? 'Finish the trip to clear the cart.' : 'Add ingredients from a recipe, or type, speak, scan or paste your own.'),
      shopped ? button('Finish trip', finishTrip, true) : null,
      staples ? button(`Add my ${staples} ${staples === 1 ? 'staple' : 'staples'}`, addStaples, !shopped) : null,
      shopped ? null : button('Add this week’s meals', addPlannedMeals, false, 'empty-week'),
      blank ? button('Paste a list', () => paste(), false) : null);
  }

  function row(r, products, est) {
    const active = selected.has(r.key), dim = r.checked || C.allHave(r);
    const q = C.quantities(r), partly = Object.keys(r.have).length > 0 && !C.allHave(r);
    const said = sayLine(r.label, r.portions[0]?.original, partly ? C.needed(r) : q.groups), name = up(said.name);
    const details = [said.size, partly && `Have ${amounts(C.atHome(r))} of ${amounts(q.groups)}`,
      r.staple && 'Staple' + (core().state.dates[r.key] ? ` · last ${dateText(core().state.dates[r.key])}` : '')].filter(Boolean).join('  ·  ');
    const recipes = [...new Set(r.portions.map((p) => p.mealOrigin?.recipeName).filter(Boolean))];
    const product = products.find((p) => p.id === r.productId);
    let price = null;
    if (!r.checked && est?.components.length) {
      const c = est.components[0];
      const src = c.source + (c.at ? ` · ${dateText(c.at)}` : '') + (c.fromOtherStore ? ' (different/unknown branch)' : '');
      const oz = R.unitPrice(c, 'OZ'), lb = R.unitPrice(c, 'LB');
      const per = oz != null && lb != null ? ` · ${R.money(oz)}/oz · ${R.money(lb)}/lb` : c.sourceUnit && R.unitPrice(c, c.sourceUnit) != null ? ` · ${R.money(R.unitPrice(c, c.sourceUnit))}/${UnitSize[c.sourceUnit].label}` : '';
      price = `~${R.money(R.priceCents(est))}${R.isPriced(est) ? '' : ' (partial)'} · ${src}${per}`;
    }
    const info_ = h('button', { class: 'item-info', type: 'button', 'data-testid': `item:${r.key}`, 'aria-label': [[name, said.amount].filter(Boolean).join(', '), details, 'Swipe right to select, left to deselect. Tap for details.'].filter(Boolean).join('. ') },
      h('span', { class: 'item-name' + (dim ? ' done' : '') }, name, said.amount ? h('span', { class: 'item-amount' }, said.amount) : null),
      details ? h('span', { class: 'item-meta' }, details) : null,
      recipes.length ? h('span', { class: 'item-for' }, 'For ' + recipes.slice(0, 2).join(', ') + (recipes.length > 2 ? ` +${recipes.length - 2} more` : '')) : null,
      product ? h('span', { class: 'item-meta' }, productLabel(product)) : null,
      price ? h('span', { class: 'item-for' }, price) : null);
    const check = h('button', { class: 'item-check', type: 'button', role: 'checkbox', 'aria-checked': String(r.checked), 'aria-label': r.checked ? `Uncheck ${r.label}` : `Check off ${r.label}. Swipe here or tap.`, 'data-testid': `check:${r.key}` },
      h('span', { class: 'tick' }, r.checked ? glyph('Check', 20) : C.allHave(r) ? 'Have' : ''));
    const card = h('div', { class: 'item-card' + (active ? ' selected' : '') }, info_, check);
    const grip = h('span', { class: 'grip', 'aria-hidden': 'true' }, '⋮');
    const outer = h('div', { class: 'item-row' }, grip, card);
    rowEls.set(r.key, outer);
    gesture(info_, card, { tap: () => details_(r.key), hold: () => toggle(r.key), swipe: (dx) => { if (dx > 0) selected.add(r.key); else selected.delete(r.key); render(); } });
    gesture(check, card, { tap: () => checkOff(r), swipe: () => checkOff(r) });
    return outer;
  }

  /** Horizontal swipes with visible travel; taps and long presses still work and vertical drags scroll. */
  function gesture(node, moving, { tap, hold = null, swipe }) {
    let x = 0, y = 0, mode = null, timer = null, pointer = null;
    const end = () => { clearTimeout(timer); pointer = null; moving.style.transform = ''; };
    node.addEventListener('pointerdown', (e) => { pointer = e.pointerId; x = e.clientX; y = e.clientY; mode = null; if (hold) timer = setTimeout(() => { mode = 'held'; hold(); }, 500); });
    node.addEventListener('pointermove', (e) => {
      if (e.pointerId !== pointer) return;
      const dx = e.clientX - x, dy = e.clientY - y;
      if (!mode) {
        if (Math.abs(dx) > 10 && Math.abs(dx) > Math.abs(dy) * 1.25) { mode = 'swipe'; clearTimeout(timer); try { node.setPointerCapture(pointer); } catch { /* ignore */ } }
        else if (Math.abs(dy) > 10) { mode = 'scroll'; clearTimeout(timer); }
      }
      if (mode === 'swipe') moving.style.transform = `translateX(${Math.max(-56, Math.min(56, dx / 2))}px)`;
    });
    node.addEventListener('pointerup', (e) => { if (e.pointerId !== pointer) return; const dx = e.clientX - x; end(); if (mode === 'swipe' && Math.abs(dx) >= 40) swipe(dx); });
    node.addEventListener('pointercancel', () => { mode = 'scroll'; end(); });
    node.addEventListener('contextmenu', (e) => e.preventDefault());
    // A click follows pointerup (and is all a keyboard or VoiceOver sends); a swipe or long press must not also tap.
    node.addEventListener('click', () => { if (mode === 'swipe' || mode === 'held' || mode === 'scroll') { mode = null; return; } tap(); });
  }

  // Drag down the left edge to select the rows the box covers.
  const boxEl = h('div', { class: 'select-box', hidden: true });
  el.append(boxEl);
  list.addEventListener('pointerdown', (e) => {
    if (!e.target.classList?.contains('grip')) return;
    e.preventDefault();
    const start = { x: e.clientX, y: e.clientY }, base = el.getBoundingClientRect();
    const draw = (ev) => {
      const l = Math.min(start.x, ev.clientX), t = Math.min(start.y, ev.clientY), w = Math.abs(ev.clientX - start.x), ht = Math.abs(ev.clientY - start.y);
      boxEl.hidden = false; Object.assign(boxEl.style, { left: `${l - base.left}px`, top: `${t - base.top}px`, width: `${w}px`, height: `${ht}px` });
      return { l, t, r: l + w, b: t + ht, w, ht };
    };
    const done = (ev) => {
      const box = draw(ev); boxEl.hidden = true;
      window.removeEventListener('pointermove', draw); window.removeEventListener('pointerup', done); window.removeEventListener('pointercancel', done);
      if (box.w < 24 || box.ht < 14) return;
      for (const [k, node] of rowEls) { const r = node.getBoundingClientRect(); if (r.left < box.r && r.right > box.l && r.top < box.b && r.bottom > box.t) selected.add(k); }
      render();
    };
    window.addEventListener('pointermove', draw); window.addEventListener('pointerup', done); window.addEventListener('pointercancel', done);
  });

  const toggle = (key) => { if (selected.has(key)) selected.delete(key); else selected.add(key); render(); };
  function checkOff(r) {
    if (C.allHave(r) && !r.checked) { dlg.have(r); return; }
    if (r.checked) settling.delete(r.key); else settling.add(r.key);
    mutate(`${up(r.label)} ${r.checked ? 'back on the list' : 'in the cart'}`, () => (r.checked ? core().unstrike(r.key) : core().strike(r.key, Date.now())));
    clearTimeout(settle); settle = setTimeout(() => { settling.clear(); render(); }, SETTLE);
  }

  // ---- selection rail ---------------------------------------------------------------------------------------------
  function drawRail() {
    rail.hidden = !selected.size;
    if (!selected.size) return;
    const flip = (d) => { session.action = (session.action + d + ACTIONS.length) % ACTIONS.length; drawRail(); };
    mount(rail,
      h('button', { type: 'button', class: 'rail-btn', 'aria-label': 'Previous action', onclick: () => flip(-1) }, glyph('ChevronLeft', 24)),
      h('button', { type: 'button', class: 'rail-main', 'data-testid': 'rail-apply', onclick: () => safely(applyAction) }, `${ACTIONS[session.action]} · ${selected.size}`),
      h('button', { type: 'button', class: 'rail-btn', 'aria-label': 'Next action', 'data-testid': 'rail-next', onclick: () => flip(1) }, glyph('Chevron', 24)),
      h('button', { type: 'button', class: 'rail-btn danger', 'aria-label': 'Delete selected', onclick: () => { const keys = [...selected]; selected.clear(); mutate(`Moved ${keys.length} to trash`, () => core().trash(keys)); } }, glyph('Trash', 23)),
      h('button', { type: 'button', class: 'rail-btn', 'aria-label': 'Clear selection', 'data-testid': 'rail-clear', onclick: () => { selected.clear(); render(); } }, glyph('Close', 22)));
  }
  function applyAction() {
    const keys = [...selected], n = keys.length;
    if (!n) return;
    switch (ACTIONS[session.action]) {
      case 'Check off': selected.clear(); mutate(`${n} in the cart`, () => core().strikeAll(keys, Date.now())); render(); break;
      case 'Move aisle': moveAisle(keys); break;
      case 'Mark staple': mutate(`Marked ${n} as staples`, () => core().staple(keys)); break;
      case 'Remove staple': mutate('Removed staple mark', () => core().unStaple(keys)); break;
      case 'Trash': selected.clear(); mutate(`Moved ${n} to trash`, () => core().trash(keys)); break;
      case 'Mark Have': mutate(`Marked ${n} as at home`, () => core().setHaveAll(keys, true)); break;
      case 'Need again': mutate('Back on the list', () => core().setHaveAll(keys, false)); break;
      default: info('Last bought', keys.map((k) => `${core().state.lines[k]?.label ?? k}: ${core().state.dates[k] ? dateText(core().state.dates[k]) : 'not yet checked off'}`).join('\n'));
    }
  }
  function moveAisle(keys) {
    const aisles = [...new Set([...N.standardAisles, ...core().live().map((l) => l.aisle)])];
    actions(keys.length === 1 ? 'Move to aisle' : `Move ${keys.length} items`, [
      { label: 'Custom aisle…', run: () => form('Custom aisle', [{ name: 'a', label: 'Aisle name', placeholder: 'e.g. Aisle 4' }], 'Move', (v) => { if (!v.a) throw new Error('Enter a name.'); mutate(`Moved to ${v.a}`, () => core().move(keys, v.a)); }) },
      ...aisles.map((a) => ({ label: a, run: () => mutate(`Moved to ${a}`, () => core().move(keys, a)) })),
    ], { note: 'The app remembers this for next time.' });
  }

  // ---- one item ---------------------------------------------------------------------------------------------------
  function details_(key) {
    const r = core().state.lines[key];
    if (!r) return;
    const q = C.quantities(r), name = up(r.label);
    const items = r.checked ? [{ label: 'Put back on the list', run: () => checkOff(r) }]
      : [{ label: 'Check off', run: () => (C.allHave(r) ? say('Already at home. Choose Need all first.') : checkOff(r)) }, { label: 'Already have…', sub: 'Mark all or part as at home', run: () => dlg.have(r) }];
    const seen = new Set();
    for (const p of r.portions) {
      const o = p.mealOrigin;
      if (!o || seen.has(o.recipeId) || seen.size >= 3 || !ctx.repo.recipe(o.recipeId)) continue;
      seen.add(o.recipeId);
      items.push({ label: `Open ${o.recipeName}`, sub: 'Recipe', run: () => nav.go(Routes.DETAIL, { id: o.recipeId }) });
    }
    items.push({ label: 'Rename…', run: () => rename(r) }, { label: 'Move aisle…', sub: r.aisle, run: () => moveAisle([key]) },
      r.staple ? { label: 'Remove staple', sub: 'No longer a regular buy', run: () => mutate('Removed staple mark', () => core().unStaple([key])) }
        : { label: 'Make it a staple', sub: 'Re-add all staples with one tap', run: () => mutate(`${name} is a staple`, () => core().staple([key])) },
      { label: 'Price, store and product…', run: () => pricing(r) }, { label: 'More…', sub: 'Units, pantry, split, select', run: () => advanced(r), testid: 'item-more' },
      { label: 'Delete', danger: true, testid: 'item-delete', run: () => { selected.delete(key); mutate(`${name} moved to trash`, () => core().trash([key])); } });
    const only = q.groups.length === 1 && !r.checked ? q.groups[0] : null;
    actions(name, items, { note: [only ? null : amounts(q.groups), r.aisle, core().state.dates[key] && `last bought ${dateText(core().state.dates[key])}`].filter(Boolean).join(' · '), extra: only ? (close) => stepper(key, only, close) : null });
  }
  function stepper(key, start, close) {
    let total = start;
    const value = h('button', { type: 'button', class: 'step-value', 'data-testid': 'step-value', onclick: () => { close(false); const l = core().state.lines[key]; if (l) correctQuantity(l); } });
    const show = () => { value.textContent = amounts([total]); };
    const change = (d) => safely(() => { const next = N.round(total.amount + d); if (next > 0 && core().replace(key, UnitSize[total.unit].basis, next, total.unit)) { total = { ...total, amount: next }; show(); } });
    show();
    return h('div', { class: 'stepper' }, h('button', { type: 'button', 'aria-label': 'One less', onclick: () => change(-1) }, '−'), value, h('button', { type: 'button', 'aria-label': 'One more', 'data-testid': 'step-more', onclick: () => change(1) }, '+'));
  }
  const rename = (r) => form('Rename', [{ name: 'name', label: 'Item name', value: r.label }], 'Save', (v) => {
    if (v.name === r.label) return;
    if (!core().rename(r.key, v.name)) throw new Error('Enter a name that isn’t already on your list.');
    selected.delete(r.key);
  });
  function pricing(r) {
    const items = [{ label: 'Set a plan price…', run: () => dlg.price(r) }, { label: 'Assign store…', sub: db.store(r.storeId)?.name ?? 'Any store', run: () => dlg.assign(r) },
      { label: 'Choose specific product…', sub: 'Brand and pack size', run: () => dlg.pickProduct(r) }, { label: 'Compare receipt prices', run: () => dlg.comparePrices(r) }];
    if (db.quotes(r).browser) items.push({ label: 'Saved store-page product', run: () => dlg.browserProduct(r) });
    if (r.portions.length > 1) items.push({ label: 'Move one contribution to another store…', run: () => choose('Choose a contribution', r.portions.map((p) => `${p.original} · ${p.source}`), (i) => dlg.assign(r, r.portions[i])) });
    actions(up(r.label), items, { note: 'Price, store and product' });
  }
  function advanced(r) {
    const q = C.quantities(r);
    const units = Object.keys(UnitSize).filter((u) => q.groups.some((g) => UnitSize[g.unit].basis === UnitSize[u].basis));
    const items = [{ label: selected.has(r.key) ? 'Deselect' : 'Select', testid: 'item-select', run: () => toggle(r.key) }, { label: 'Correct quantity', sub: amounts(q.groups), run: () => correctQuantity(r) }];
    if (units.length > 1) items.push({ label: 'Display units', run: () => choose(`Display units · ${amounts(q.groups)}`, units.map((u) => UnitSize[u].label), (j) => mutate(null, () => core().override(r.key, units[j]))) });
    const home = core().state.pantry[r.ingredientKey];
    items.push({ label: 'Pantry count', sub: home != null ? `${pretty(home)} at home` : 'Track how many you have', run: () => pantry(r) }, { label: 'Split into another item', sub: 'Separate one entry under a new name', run: () => split(r) });
    if (r.previousAisle) items.push({ label: 'Restore previous aisle', sub: r.previousAisle, run: () => mutate(null, () => core().restoreAisle(r.key)) });
    const meals = r.portions.filter((p) => p.mealOrigin);
    if (meals.length) items.push({ label: 'Remove one meal contribution…', run: () => choose('Remove a meal contribution', meals.map((p) => `${p.original} · ${p.source}`), (j) => confirmDialog('Remove only this contribution?', meals[j].original, 'Remove', () => mutate('Removed', () => core().removeMealIngredient(meals[j].id)))) });
    actions(up(r.label), items, { note: 'More options' });
  }
  function correctQuantity(r) {
    const groups = C.quantities(r).groups;
    const edit = (g) => form(`Quantity in ${UnitSize[g.unit].label}`, [{ name: 'n', label: 'Quantity', inputmode: 'decimal', value: pretty(g.amount) }], 'Save', (v) => { const n = amount(v.n); mutate(null, () => core().replace(r.key, UnitSize[g.unit].basis, n, g.unit)); }, { note: 'This scales the unit group without removing its sources.' });
    if (groups.length === 1) edit(groups[0]); else choose('Which quantity?', groups.map((g) => amounts([g])), (i) => edit(groups[i]));
  }
  function split(r) {
    const ask = (p) => form('Give it a separate item name', [{ name: 'n', label: 'Distinct name, e.g. sharp cheddar' }], 'Separate', (v) => { if (!core().split(r.key, p.id, v.n)) throw new Error('Use a different name.'); }, { note: p.original });
    if (r.portions.length === 1) ask(r.portions[0]); else choose('Pick the original entry', r.portions.map((p) => `${p.original} · ${p.source}`), (i) => ask(r.portions[i]));
  }
  const pantry = (r) => form(`Pantry · ${r.label}`, [{ name: 'n', label: 'Current home count', inputmode: 'decimal', value: core().state.pantry[r.ingredientKey] != null ? pretty(core().state.pantry[r.ingredientKey]) : '' }], 'Save',
    (v) => { const n = amount(v.n, { zero: true, what: 'count' }); mutate('Pantry updated', () => core().setPantry(r.key, n)); }, { note: 'When a countable item is checked off, its amount is subtracted from this home count. Undo restores it.' });

  // ---- menus ------------------------------------------------------------------------------------------------------
  async function addPlannedMeals() {
    const week = ctx.week.value, meals = ctx.repo.plannedMeals(week);
    if (!meals.length) { actions('No meals planned', [{ label: 'Open Meal Planner', sub: 'Choose what to cook, then come back', run: () => nav.go(Routes.PLANNER) }], { note: Planner.rangeLabel(week) }); return; }
    const r = await ctx.repo.shopWeek(week);
    const parts = [r.added && `${r.added} added`, r.removed && `${r.removed} removed`].filter(Boolean);
    if (!parts.length) say(`The list already matches ${meals.length} planned ${meals.length === 1 ? 'meal' : 'meals'}`);
    else undoable(`Meal plan: ${parts.join(', ')}`, undo);
  }
  function addStaples() {
    const staples = R.missingStaples(core().state);
    if (!staples.length) { say('No staples to add. Open an item and choose “Make it a staple”.'); return; }
    choose('Add staples', [`Add all ${staples.length}`, ...staples.map((l) => up(l.label))], (i) => {
      const picked = i === 0 ? staples : [staples[i - 1]];
      mutate(`Added ${picked.length} ${picked.length === 1 ? 'staple' : 'staples'}`, () => core().add(picked.map((l) => ({ raw: l.label, quantity: 1, unit: 'EACH', original: l.label })), `Staples · ${Date.now()}`));
    });
  }
  function finishTrip() {
    confirmDialog('Finish this trip?', 'Checked-off items move to Trash and spending restarts at zero. Unchecked groceries and price history stay.', 'Finish', () => safely(() => {
      // Only offer Undo when the list itself changed; otherwise it would undo something unrelated.
      const moved = core().startNextTrip();
      db.startTrip();
      if (moved) undoable('Trip finished', undo); else say('New trip started');
    }));
  }
  function share() {
    const open = core().live().filter((l) => !l.checked && !C.allHave(l));
    if (!open.length) { say('Nothing to share yet'); return; }
    shareText('Grocery list', R.shareText(open));
  }
  function mainMenu() {
    const s = ctx.repo.shop, staples = R.missingStaples(core().state).length, show = s.showHave !== false;
    actions('Shopping list', [
      { label: 'Add my staples', sub: staples ? `${staples} ready to add` : 'Mark items as staples to use this', run: addStaples },
      { label: 'Add this week’s planned meals', sub: Planner.rangeLabel(ctx.week.value), run: addPlannedMeals },
      { label: 'Meal Planner', sub: 'Plan the week’s cooking', run: () => nav.go(Routes.PLANNER) },
      { label: 'My recipes', sub: 'Add ingredients from any recipe', run: () => nav.go(Routes.COLLECTION) },
      { label: 'Budget and spending', run: spendingMenu },
      { label: 'Rescue', sub: 'Undo, trash, batches, barcodes', run: rescue, testid: 'menu-rescue' },
      { label: s.keepAwake ? 'Let the screen sleep' : 'Keep screen on while shopping', run: () => { s.keepAwake = !s.keepAwake; ctx.repo.touchShop(); awake(); say(s.keepAwake ? 'Screen will stay on' : 'Screen can sleep again'); } },
      { label: show ? 'Hide items you have at home' : 'Show items you have at home', run: () => { s.showHave = !show; ctx.repo.touchShop(); } },
      { label: 'Back up to a file', sub: 'List, history, prices and coupons', run: backUp },
      { label: 'Restore from a backup', run: restore },
    ], { note: 'Works offline. Stays on this iPhone.' });
  }
  const storesMenu = () => actions('Stores', [
    { label: 'My store branches', sub: 'Directions, call, website', run: () => dlg.allStores(), testid: 'menu-branches' },
    { label: 'Browse stores', sub: 'Save products and prices from a website', run: () => {
      const stores = db.stores();
      if (!stores.length) dlg.browse(null); else choose('Browse which store?', ['Enter a website', ...stores.map(storeLabel)], (j) => dlg.browse(stores[j - 1] ?? null));
    } },
    { label: 'Import a recipe', sub: 'Save it, then add its ingredients', run: () => nav.go(Routes.IMPORT) },
  ], { note: 'Branches, directions and online shelves' });
  const spendingMenu = () => actions('Budget and spending', [
    { label: 'Set trip budget', sub: db.budgetText(), testid: 'menu-budget', run: () => form('Trip budget in dollars', [{ name: 'b', label: '0 for no limit', inputmode: 'decimal', value: ctx.repo.shop.budgetCents ? (ctx.repo.shop.budgetCents / 100).toFixed(2) : '' }], 'Save', (v) => { ctx.repo.shop.budgetCents = cents(v.b || '0', 'budget'); ctx.repo.touchShop(); }, { note: 'Unpriced items aren’t counted until you add a price.' }) },
    { label: 'Purchase bank', sub: 'Saved receipts and products', run: () => dlg.purchaseBank() },
    { label: 'Start a new trip', sub: 'Clears the cart and restarts spending', run: finishTrip },
  ]);
  function rescue() {
    const c = core();
    const sources = [...new Set(c.live().filter((l) => !l.checked).flatMap((l) => l.portions.map((p) => p.source)))].filter((s) => s !== 'Manual' && s !== 'Manual correction');
    const removed = Object.values(c.state.lines).filter((l) => l.trashed);
    actions('Rescue', [
      { label: 'Undo', sub: c.latest ?? 'Nothing this session', run: undo },
      { label: 'Restore from trash', sub: `${removed.length} items`, testid: 'rescue-trash', run: () => (removed.length ? choose('Tap an item to restore it', removed.map((l) => [l.label, amounts(C.quantities(l).groups)].filter(Boolean).join(' · ')), (j) => mutate(`Restored ${removed[j].label}`, () => core().restore([removed[j].key]))) : say('Trash is empty')) },
      { label: 'Remove an imported batch', sub: `${sources.length} batches`, run: () => (sources.length ? choose('Remove contributions from', sources, (j) => mutate('Batch removed', () => core().removeSource(sources[j]))) : say('No removable batches')) },
      { label: 'Restock suggestions', sub: 'Low pantry items', run: restock },
      { label: 'Forget barcode matches', run: () => confirmDialog('Forget learned barcodes?', 'Your grocery items and receipt prices will stay.', 'Forget', () => safely(() => { core().clearCodeMappings(); db.clearBarcodes(); say('Barcodes forgotten'); })) },
      { label: 'Empty trash', sub: `Permanently removes ${removed.length} items`, danger: true, run: () => (removed.length ? confirmDialog('Empty trash permanently?', `These ${removed.length} items and this session’s undo history will be removed.`, 'Empty trash', () => safely(() => { core().emptyTrash(); say('Trash emptied'); }), true) : say('Trash is empty')) },
    ], { note: 'Nothing is lost until you empty the trash.' });
  }
  function restock() {
    const st = core().state, now = Date.now();
    const soon = Object.entries(st.pantry).filter(([k, v]) => v <= 1 && st.dates[k] && now - st.dates[k] >= 7 * 86400000);
    info('Consider restocking', soon.length ? soon.map(([k, v]) => `${st.lines[k]?.label ?? k} · ${pretty(v)} at home`).join('\n') : 'Nothing is low with a last-bought date at least a week old.');
  }

  // ---- shopping-only backup (the same file the Android app writes) ------------------------------------------------
  async function backUp() {
    const json = await new BackupManager({ repo: ctx.repo, photos: ctx.photos, prefs: ctx.prefs }).shoppingJson();
    await saveFile(`touch-recipe-shopping-${Planner.today()}.json`, json, 'application/json');
  }
  async function restore() {
    const file = await pickFile({ accept: '.json,application/json' });
    if (!file) return;
    if (file.size > 96 * 1024 * 1024) { info('Restore failed', 'That file is too large to be a shopping-list backup.'); return; }
    let back;
    try { back = Shop.read(await file.text()); } catch (e) { info('Restore failed', `${e.message} Your current data wasn’t changed.`); return; }
    confirmDialog('Replace everything with this backup?', 'Your current list, history, prices and coupons will be replaced.', 'Restore', () => safely(async () => {
      // the pictures first: they are what a full phone has no room for, and then nothing else has been touched. What is here now goes last
      const { backend } = ctx, mine = ctx.repo.shop.coupons, put = [];
      try { for (const c of back.coupons) if (c.image && !(await backend.getCoupon(c.id))) { await backend.putCoupon(c.id, new Blob([fromB64(c.image)])); put.push(c.id); } }
      catch (e) { console.warn('The pictures of the coupons could not be stored', e); for (const id of put) await backend.deleteCoupon(id).catch(() => {}); info('Restore failed', `${outOfSpace(e) ? 'There isn’t enough free space on this iPhone.' : 'The pictures of the coupons couldn’t be stored.'} Your current data wasn’t changed.`); return; }
      Object.assign(ctx.repo.shop, { list: back.list, planner: back.planner, budgetCents: back.budgetCents, coupons: back.coupons.map(({ image, ...c }) => c), shopped: {}, skipped: {} });
      selected.clear(); ctx.repo.touchShop(); say('Backup restored');
      await ctx.repo.whenStored(async () => { for (const c of mine) if (!ctx.repo.shop.coupons.some((x) => x.id === c.id)) await backend.deleteCoupon(c.id); });   // by then it may be another list again
    }), true);
  }
  const scan = (receipt) => import('./shop/scan.js').then((m) => m.openScan(ctx, db, { receipt }));

  function awake() { lit?.stop(); lit = ctx.repo.shop.keepAwake ? keepAwake() : null; }

  const off = ctx.repo.subscribe(render);
  render();
  awake();
  return { el, destroy() { off(); clearTimeout(settle); lit?.stop(); voice?.stop(); voice?.dispose(); } };
}
