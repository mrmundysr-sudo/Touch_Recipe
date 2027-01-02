// Timer & Tools: kitchen timers, a converter, and the tables that hang inside a cupboard door. Port of ui/screens/ToolsScreen.kt.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, seal, inkLink, heading, sheetOf, glyph } from '../ui/parts.js';
import { chip, dialog, say } from '../ui/widgets.js';
import * as T from '../engine/timer.js';
import * as Conv from '../engine/convert.js';
import { notifier } from '../data/notify.js';
import { readyBell, ringBell } from '../data/bell.js';

const words = (t, cls = '') => h('p', { class: cls }, t);
const group = (title, ...kids) => sheetOf([title ? heading(title) : null, kids], { cls: 'group' });
const digits = (e, n) => { e.target.value = e.target.value.replace(/\D/g, '').slice(0, n); return e.target.value; };

export function toolsScreen(params, ctx, nav) {
  const vm = (params.__vm ||= { tab: 0, turn: 'VOLUME', amount: '1', from: 'cup', to: 'ml', food: 0, name: '', mins: '' }), { prefs } = ctx;
  const page = PaperPage({ title: 'Timer & Tools', corner: 'thyme', cornerWidth: 54, testid: 'utility:Timer & Tools', onBack: () => nav.backOr(Routes.DRAWER) }), tabs = h('div', { class: 'chips', role: 'tablist' }), panel = h('div');
  let stop = null;
  const draw = () => { stop?.(); stop = null; mount(tabs, ['Timer', 'Convert', 'Measures'].map((t, i) => chip(t, vm.tab === i, () => { vm.tab = i; draw(); }, { role: 'tab', 'aria-selected': String(vm.tab === i) }))); mount(panel); stop = [timers, converter, tables][vm.tab](panel) ?? null; };
  page.show(tabs, panel); draw(); page.destroy = () => stop?.();

  function timers(root) {
    const list = h('div'), times = new Map(), clock = () => Date.now();
    const set = (t) => { if (t.endAtMs != null) notifier.schedule('kt-' + t.id, `${t.name} is done`, t.endAtMs); else notifier.cancel('kt-' + t.id); };
    async function start(minutes) {
      readyBell(); const before = prefs.timers, l = T.addTimer(before, vm.name, minutes, clock()); if (l.length === before.length) return;
      vm.name = ''; vm.mins = ''; prefs.saveTimers(l); drawAll();
      if (!prefs.notifAsked && (await notifier.shouldExplain())) { prefs.notifAsked = true; if ((await notifier.request()) !== 'granted') say('Without notifications, the timer only rings while Touch Recipe is open.', { ms: 6500 }); }
      set(l[l.length - 1]);
    }
    const change = (t, to) => { readyBell(); const next = T.withClock(t, to); prefs.saveTimers(prefs.timers.map((x) => (x.id === t.id ? next : x))); set(next); };
    const rename = (t) => { const v = h('input', { class: 'field', type: 'text', value: t.name, maxlength: '40', 'data-testid': 'timer-rename', 'aria-label': 'Name of the timer', autocapitalize: 'sentences' }); dialog({ title: 'What is this timer for?', content: v, confirm: 'Save', onConfirm: () => { if (v.value.trim()) prefs.saveTimers(prefs.timers.map((x) => (x.id === t.id ? { ...x, name: v.value.trim() } : x))); } }); };
    function card(t) {
      const c = T.namedTimerClock(t), running = T.timerRunning(c), done = !running && t.remainingMs === 0, time = h('div', { class: 'time', 'data-testid': `timer-time:${t.id}` }); times.set(t.id, [t, time]);
      return sheetOf([h('button', { type: 'button', class: 'timer-name', 'aria-label': `Change the name ${t.name}`, onclick: () => rename(t) }, h('strong', null, t.name), glyph('Pencil', 16, 'dim')), time, h('div', { class: 'timer-row' },
        painted(running ? 'Pause' : done ? 'Again' : 'Start', () => change(t, T.pressed(c, clock())), { tone: 'green', icon: running ? 'Pause' : 'Play' }), painted('+1 min', () => change(t, T.plus(c, 60000, clock())), { tone: 'paper', hint: `One minute more for ${t.name}` }),
        h('span', { class: 'timer-seals' }, !done && T.remaining(c, clock()) !== t.totalMs ? seal('Repeat', `Start ${t.name} over`, () => change(t, running ? T.start(T.reset(c), clock()) : T.reset(c))) : null, seal('Close', `Remove ${t.name}`, () => { prefs.saveTimers(prefs.timers.filter((x) => x.id !== t.id)); notifier.cancel('kt-' + t.id); })))], { cls: 'timer-card' + (done ? ' done' : ''), testid: `timer:${t.id}` });
    }
    const drawList = () => { times.clear(); mount(list, prefs.timers.map(card)); tick(); };
    function tick() {
      const now = clock(), [settled, ended] = T.settle(prefs.timers, now);
      if (ended.length && document.visibilityState === 'hidden') return;          // behind another app the notification rings, and stays until someone looks
      if (ended.length) { ended.forEach((f) => notifier.cancel('kt-' + f.id)); prefs.saveTimers(settled); if (ended.some((f) => now - f.endAtMs < 5000)) ringBell(prefs); return; }
      times.forEach(([t, el]) => { const c = T.namedTimerClock(t), over = !T.timerRunning(c) && t.remainingMs === 0, left = T.formatMs(T.remaining(c, now)); if (el.textContent !== (over ? 'Time’s up!' : left)) { el.textContent = over ? 'Time’s up!' : left; el.setAttribute('aria-label', over ? `${t.name}: time’s up` : `${t.name}: ${left} left`); } });
    }
    function drawAll() {
      const name = h('input', { class: 'field', type: 'text', 'data-testid': 'timer-name', placeholder: 'Biscuits', value: vm.name, maxlength: '40', autocapitalize: 'sentences', oninput: (e) => { vm.name = e.target.value; } });
      const mins = h('input', { class: 'field', type: 'text', inputmode: 'numeric', 'data-testid': 'timer-mins', placeholder: '25', value: vm.mins, oninput: (e) => { vm.mins = digits(e, 3); own.disabled = !(parseInt(vm.mins, 10) > 0); }, onkeydown: (e) => { if (e.key === 'Enter' && parseInt(vm.mins, 10) > 0) start(parseInt(vm.mins, 10)); } });
      const own = painted('Start', () => start(parseInt(vm.mins, 10)), { tone: 'green', icon: 'Play', testid: 'timer-start', disabled: !(parseInt(vm.mins, 10) > 0) });
      mount(root, h('div', { 'data-testid': 'tool-timer' }, list, group(prefs.timers.length ? 'Another timer' : 'Set a timer', prefs.timers.length >= T.MAX_TIMERS ? words(`That’s the most timers at once (${T.MAX_TIMERS}). Remove one to add another.`)
        : [h('label', { class: 'lbl' }, 'What for?', name), h('div', { class: 'chips', style: 'margin:12px 0' }, [1, 3, 5, 10, 15, 20, 30, 45, 60].map((m) => chip(`${m} min`, false, () => start(m)))), h('div', { class: 'own-minutes' }, h('label', { class: 'lbl' }, 'Or your own minutes', mins), own)],
        words('Every timer keeps running when you leave this page or close the app. If notifications are allowed, it rings then, too.', 'soft small')))); drawList();
    }
    drawAll(); let many = prefs.timers.length; const un = prefs.subscribe(() => { if (!root.isConnected) return; if (prefs.timers.length !== many && !root.contains(document.activeElement?.closest?.('.field'))) drawAll(); else drawList(); many = prefs.timers.length; }), iv = setInterval(() => { if (root.isConnected) tick(); }, 250);
    return () => { un(); clearInterval(iv); };
  }

  function converter(root) {
    const TURNS = { VOLUME: ['Cups and spoons', 'cup', 'ml', '1'], WEIGHT: ['Weight', 'oz', 'g', '8'], TEMPERATURE: ['Oven', '°F', '°C', '350'], INGREDIENT: ['Cups to grams', 'cup', 'g', '1'] };
    const out = h('div', { class: 'convert-out', 'aria-live': 'polite' }), turns = h('div', { class: 'chips' }), foods = h('div'), from = h('div', { class: 'chips' }), to = h('div', { class: 'chips' });
    const field = h('input', { class: 'field', type: 'text', 'data-testid': 'convert-amount', placeholder: '1 1/2', oninput: (e) => { vm.amount = e.target.value.slice(0, 12); result(); } });
    const units = () => (vm.turn === 'INGREDIENT' ? ['cup', 'tbsp', 'tsp', 'g', 'oz'] : Conv.unitsFor(Conv.Kind[vm.turn])), food = () => Conv.weights[vm.food];
    const result = () => { const v = Conv.readAmount(vm.amount), r = v == null ? null : vm.turn === 'INGREDIENT' ? Conv.convertFood(v, vm.from, vm.to, food()[1]) : Conv.format(Conv.Kind[vm.turn], Conv.convert(Conv.Kind[vm.turn], v, vm.from, vm.to), vm.to);
      mount(out, h('span', null, r == null ? 'Type an amount, like 2 or 1 1/2' : `${vm.amount.trim()} ${vm.from}${vm.turn === 'INGREDIENT' ? ` of ${food()[0].toLowerCase()}` : ''} =`), r == null ? null : h('b', { 'data-testid': 'convert-result' }, r)); };
    const pick = (box, key) => mount(box, units().map((u) => chip(u === 'l' ? 'liter' : u, vm[key] === u, () => { vm[key] = u; all(); })));
    const all = () => { mount(turns, Object.entries(TURNS).map(([k, [label, a, b, n]]) => chip(label, vm.turn === k, () => { Object.assign(vm, { turn: k, from: a, to: b, amount: n }); field.value = n; all(); }, { 'data-testid': `turn:${k}` })));
      mount(foods, vm.turn === 'INGREDIENT' ? [h('h3', { class: 'label' }, 'Of what?'), h('div', { class: 'chips' }, Conv.weights.map(([n], i) => chip(n, vm.food === i, () => { vm.food = i; all(); })))] : null); pick(from, 'from'); pick(to, 'to'); result(); };
    if (!TURNS[vm.turn]) Object.assign(vm, { turn: 'VOLUME', from: 'cup', to: 'ml' }); field.value = vm.amount; all();
    mount(root, group(null, turns, out, h('label', { class: 'lbl' }, 'Amount', field), foods, h('div', { class: 'label-row' }, h('h3', { class: 'label' }, 'From'), inkLink('Swap', () => { [vm.from, vm.to] = [vm.to, vm.from]; all(); }, { icon: 'Repeat', testid: 'convert-swap' })), from, h('h3', { class: 'label' }, 'To'), to));
  }

  function tables(root) {
    const table = (rows) => h('div', { class: 'table' }, rows.map(([a, b]) => h('div', null, h('strong', null, a), h('span', null, b)))), split = (t, c) => [t.slice(0, t.indexOf(c)).trim(), t.slice(t.indexOf(c) + 1).trim().replaceAll(' = ', ', ')];
    mount(root, group('Cups, spoons and sticks', table(Conv.equivalents.filter((e) => e.includes('=')).map((e) => split(e, '=')))), group('What a cup weighs', words('Fill the cup loosely and level it. For baking, a scale is more accurate.', 'soft small'), table(Conv.weights.map(([n, g]) => [n, `${g} g`]))), group('Oven', table(Conv.ovenTemps.map((e) => split(e, ':')))));
  }
  return page;
}
