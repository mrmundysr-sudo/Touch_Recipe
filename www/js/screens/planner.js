// Port of ui/screens/PlannerScreen.kt: the meal planner. Any number of dishes for breakfast, lunch, dinner and snacks,
// a week and a month view, and the plan becomes the shopping list.
import { h, mount, minutesLabel } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { backChip, bigButton, chip, fitText, say } from '../ui/widgets.js';
import { recipePicture } from './recipeparts.js';
import { effectiveTotal } from '../engine/models.js';
import { glyph } from '../ui/parts.js';
import * as P from '../engine/planner.js';
import * as M from '../engine/meals.js';
import { plannerSheets, copyWeek } from './plannersheets.js';

const INITIAL = ['S', 'M', 'T', 'W', 'T', 'F', 'S'];
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];
const monthStart = (iso) => iso.slice(0, 8) + '01';
const shiftMonth = (iso, n) => { const d = P.fromIso(iso); return P.toIso(new Date(d.getFullYear(), d.getMonth() + n, 1, 12)); };
export const recipeMap = (repo) => new Map(repo.recipes().map((r) => [r.id, r]));

export function plannerScreen(params, ctx, nav) {
  const st = (params.__vm ||= { month: null, scroll: 0, show: params.day ?? null });
  const first = () => (ctx.prefs.sundayStart ? 0 : 1);
  const week = () => ctx.week.value;
  const sheets = plannerSheets(ctx, nav, () => shop());

  const head = h('header', { class: 'plan-head' });
  const body = h('div', { class: 'plan-body' });
  const scroll = h('div', { class: 'plan-scroll', 'data-testid': 'planner-list', onscroll: () => { st.scroll = scroll.scrollTop; } }, head, body);
  const bar = h('div', { class: 'plan-bar' });
  const el = h('div', { class: 'plan', 'data-testid': 'planner' }, scroll, bar);

  async function shop(days = null) {
    try { await ctx.repo.shopWeek(week(), days); nav.go(Routes.GROCERY); }
    catch (e) { console.error(e); say('The grocery list couldn’t be updated. Your plan is unchanged.'); }
  }

  // The painted calendar-and-basket scene; its week box, calendar and basket stay tappable.
  const area = (node, x0, y0, x1, y1) => { Object.assign(node.style, { left: `${(x0 / 841) * 100}%`, top: `${(y0 / 525) * 100}%`, width: `${((x1 - x0) / 841) * 100}%`, height: `${((y1 - y0) / 525) * 100}%` }); return node; };
  const hot = (label, testid, run, ...box) => area(h('button', { type: 'button', class: 'hot', 'aria-label': label, 'data-testid': testid, onclick: run }), ...box);
  function drawHeader() {
    const back = backChip(() => nav.backOr(Routes.HUB)); back.classList.add('plan-back');
    mount(head,
      area(h('button', { type: 'button', class: 'plan-week', 'data-testid': 'week-label', 'aria-label': `${P.rangeLabel(week())}. Choose a week.`, onclick: () => sheets.pickWeek() }, fitText(P.rangeLabel(week()), {})), 133, 194, 407, 253),
      hot('Cat calendar: choose a week', 'plan-calendar', () => sheets.pickWeek(), 262, 376, 514, 520),
      hot('Grocery basket: shop this week', 'plan-basket', () => sheets.shopDays(), 530, 150, 841, 505),
      back);
  }

  function render() {
    const from = week(), to = P.addDays(from, 6), today = P.today();
    const entries = ctx.repo.mealsFor(from, to), recipes = recipeMap(ctx.repo);
    const month = st.month;
    drawHeader();

    const step = (n) => { if (month) { st.month = shiftMonth(month, n); render(); } else ctx.week.set(P.addDays(week(), 7 * n)); };
    const arrow = (label, glyph, n) => h('button', { type: 'button', class: 'plan-icon', 'aria-label': label, onclick: () => step(n) }, glyph);
    const title = month ? `${MONTHS[P.fromIso(month).getMonth()]} ${P.fromIso(month).getFullYear()}` : P.rangeLabel(from);
    const kids = [
      h('div', { class: 'plan-range' }, arrow(month ? 'Previous month' : 'Previous week', '‹', -1),
        h('button', { type: 'button', class: 'plan-title', 'data-testid': 'range-label', 'aria-live': 'polite', onclick: () => sheets.pickWeek() }, fitText(title, { minScale: 0.45 })),
        arrow(month ? 'Next month' : 'Next week', '›', 1)),
      h('div', { class: 'plan-views' },
        chip('Week', !month, () => { st.month = null; render(); }, { 'data-testid': 'view-week' }),
        chip('Month', !!month, () => { st.month = monthStart(today >= from && today <= to ? today : P.addDays(from, 3)); render(); }, { 'data-testid': 'view-month' }),
        h('span', { style: 'flex:1' }),
        h('button', { type: 'button', class: 'text-btn', 'data-testid': 'plan-today', onclick: () => { st.month = null; st.show = today; const w = P.weekStart(today, first()); if (w === week()) render(); else ctx.week.set(w); } }, 'Today'),
        h('button', { type: 'button', class: 'plan-icon', 'aria-label': 'Week options', 'data-testid': 'week-menu', onclick: () => sheets.weekMenu() }, '⋮')),
    ];

    if (month) kids.push(monthView(month, from));
    else {
      kids.push(h('div', { class: 'day-strip' }, P.days(from).map((d, i) => {
        const n = entries.filter((e) => e.date === d).length;
        return h('button', { type: 'button', class: d === today ? 'now' : '', 'data-testid': `strip:${i}`, 'aria-label': `${P.dayLabel(d)} ${P.dateLabel(d)}, ${n} planned`, onclick: () => { st.show = d; scrollTo(); } },
          h('small', null, INITIAL[P.fromIso(d).getDay()]), h('b', null, String(P.fromIso(d).getDate())), h('i', { class: n ? 'on' : '' }));
      })));
      if (!entries.length) kids.push(h('div', { class: 'plan-card empty' }, h('h2', null, 'Nothing planned this week'), h('p', null, 'Tap “＋ Add” on any meal, or start with a few suggestions.'),
        bigButton('Plan it for me', () => sheets.autoFill(), { testid: 'plan-autofill' }), bigButton('Copy last week', () => copyWeek(ctx, P.addDays(week(), -7), week(), 'Last week has nothing planned.'), { primary: false })));
      kids.push(...P.days(from).map((d, i) => dayCard(d, i, d === today, entries.filter((e) => e.date === d), ctx.repo.notes(from, to)[d], recipes)));
    }
    mount(body, kids);
    drawBar(entries, recipes);
    scroll.scrollTop = st.scroll;
  }

  function dayCard(date, i, isToday, entries, note, recipes) {
    const time = entries.filter((e) => !e.cooked && !e.leftover).reduce((n, e) => n + (recipes.has(e.recipeId) ? effectiveTotal(recipes.get(e.recipeId)) ?? 0 : 0), 0);
    const slots = ctx.prefs.planSlots;
    return h('section', { class: 'plan-card' + (isToday ? ' today' : ''), 'data-testid': `day-card:${i}`, 'data-date': date },
      h('div', { class: 'day-top' }, h('div', { style: 'flex:1;min-width:0' },
        h('h2', null, isToday ? `Today · ${P.dayLabel(date)}` : P.dayLabel(date)),
        h('p', { 'data-testid': `day-date:${i}` }, [P.dateLabel(date), time > 0 && `${minutesLabel(time)} of cooking`].filter(Boolean).join(' · '))),
        h('button', { type: 'button', class: 'plan-icon', 'aria-label': `${P.dayLabel(date)} options`, 'data-testid': `day-menu:${i}`, onclick: () => sheets.dayMenu(date) }, '⋮')),
      M.SLOTS.map((slot) => {
        const dishes = entries.filter((e) => M.slotOf(e.slot) === slot);
        if (!dishes.length && !slots.has(slot)) return null;
        return h('div', { class: 'slot' }, h('div', { class: 'slot-head' }, h('h3', null, M.MealSlot[slot]),
          h('button', { type: 'button', class: 'text-btn', 'aria-label': `Add to ${P.dayLabel(date)} ${M.MealSlot[slot].toLowerCase()}`, 'data-testid': `add:${i}:${slot}`, onclick: () => sheets.add(date, slot) }, '＋ Add')),
          dishes.map((e, n) => dishRow(e, recipes, `dish:${i}:${slot}:${n}`)));
      }),
      note ? h('button', { type: 'button', class: 'plan-note', 'data-testid': `note:${i}`, 'aria-label': `Edit note: ${note}`, onclick: () => sheets.note(date) }, '✎ ' + note) : null);
  }

  function dishRow(e, recipes, testid) {
    const r = recipes.get(e.recipeId), title = M.titleOf(e, recipes);
    const facts = [e.cooked && '✓ Cooked', e.leftover && 'Leftovers', e.course && e.course !== 'MAIN' && M.Course[e.course],
      !e.leftover && r && minutesLabel(effectiveTotal(r)), !e.leftover && r && (e.servings ?? r.servings) && `serves ${e.servings ?? r.servings}`].filter(Boolean).join(' · ');
    const picture = r ? recipePicture(ctx, r, { cls: 'dish-pic' }) : h('div', { class: 'photo dish-pic' }, h('span', { class: 'photo-fallback' }, '✎'));
    return h('div', { class: 'dish' + (e.cooked ? ' cooked' : ''), 'data-testid': testid },
      h('button', { type: 'button', class: 'dish-main', onclick: () => (r && !e.leftover ? nav.go(Routes.DETAIL, { id: r.id }) : sheets.dish(e.id)) },
        picture, h('span', { class: 'dish-text' }, h('strong', null, title), facts ? h('small', null, facts) : null)),
      h('button', { type: 'button', class: 'plan-icon', 'aria-label': `Options for ${title}`, 'data-testid': 'dish-options', onclick: () => sheets.dish(e.id) }, glyph('More', 22)));
  }

  function monthView(month, shown) {
    const grid = M.monthGrid(month, first()), today = P.today();
    const all = ctx.repo.mealsFor(grid[0], grid[grid.length - 1]);
    return h('div', { 'data-testid': 'month-grid' },
      h('div', { class: 'month' },
        grid.slice(0, 7).map((d) => h('span', { class: 'month-day', 'aria-hidden': 'true' }, P.dayLabel(d).slice(0, 3))),
        grid.map((d) => {
          const meals = all.filter((e) => e.date === d);
          const cls = ['month-cell', P.weekStart(d, first()) === shown && 'shown', d === today && 'now', d.slice(0, 7) !== month.slice(0, 7) && 'out'].filter(Boolean).join(' ');
          return h('button', { type: 'button', class: cls, 'data-testid': `month:${d}`, 'aria-label': `${P.dayLabel(d)} ${P.dateLabel(d)}, ${meals.length} planned`, onclick: () => { st.month = null; st.show = d; const w = P.weekStart(d, first()); if (w === week()) render(); else ctx.week.set(w); } },
            h('b', null, String(P.fromIso(d).getDate())),
            h('span', { class: 'dots' }, M.SLOTS.filter((s) => meals.some((e) => M.slotOf(e.slot) === s)).map((s) => h('i', { class: 'm-' + s.toLowerCase() }))),
            meals.length ? h('small', null, String(meals.length)) : null);
        })),
      h('p', { class: 'month-key' }, M.SLOTS.map((s) => h('span', null, h('i', { class: 'm-' + s.toLowerCase() }), ' ', M.MealSlot[s]))));
  }

  // ---- the plan becomes the shopping list ----
  function drawBar(entries, recipes) {
    const signature = M.shoppingSignature(entries);
    const count = new Set(entries.filter((e) => recipes.has(e.recipeId) && !e.leftover).map((e) => e.recipeId)).size;
    const shopped = ctx.repo.shop.shopped[week()] ?? null;
    const stale = shopped != null && shopped !== signature;
    const label = stale ? 'Plan changed · Update Grocery List' : shopped != null && count ? 'Grocery List is up to date · Open' : count ? `Add to Grocery List · ${count}\u00a0${count === 1 ? 'recipe' : 'recipes'}` : 'Open Grocery List';
    mount(bar, bigButton(label, () => { if (stale) shop(); else if (shopped != null || !count) nav.go(Routes.GROCERY); else sheets.shopDays(); }, { primary: stale || (shopped == null && count > 0), testid: 'plan-shop' }));
  }

  function scrollTo() {
    const card = st.show && body.querySelector(`[data-date="${st.show}"]`);
    if (!card) return;
    st.show = null;
    scroll.scrollTo({ top: card.offsetTop - 8, behavior: document.documentElement.classList.contains('reduce-motion') ? 'auto' : 'smooth' });
  }

  render();
  requestAnimationFrame(() => { if (st.show) scrollTo(); else scroll.scrollTop = st.scroll; });
  let lastWeek = week();
  const unWeek = ctx.week.subscribe(() => { if (week() !== lastWeek) lastWeek = week(); render(); if (st.show) requestAnimationFrame(scrollTo); });
  const unRepo = ctx.repo.subscribe(render);
  const unPrefs = ctx.prefs.subscribe(render);
  return { el, destroy() { unWeek(); unRepo(); unPrefs(); } };
}
