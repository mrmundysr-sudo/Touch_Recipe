// Port of ui/screens/PlannerSheets.kt: everything that opens over the meal planner.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { sheet, bigButton, chip, say, undoable, confirmDialog, dialog } from '../ui/widgets.js';
import { recipePicture } from './recipeparts.js';
import { actions, form } from './shop/kit.js';
import { shareText, metaLine } from '../ui/shared.js';
import { filter, Sort } from '../engine/search.js';
import * as P from '../engine/planner.js';
import * as M from '../engine/meals.js';
import * as N from '../engine/shop/names.js';
import { notifier } from '../data/notify.js';
import { syncReminders } from '../data/reminders.js';

const dayName = (d) => `${P.dayLabel(d)}, ${P.dateLabel(d)}`;
const map = (repo) => new Map(repo.recipes().map((r) => [r.id, r]));
const dishes = (n) => `${n} ${n === 1 ? 'dish' : 'dishes'}`;
const PICKS = { ALL: 'All', FAVORITES: 'Favorites', RECENT: 'Recent', MAIN: 'Mains', SIDE: 'Sides', STARTER: 'Starters', DESSERT: 'Desserts', DRINK: 'Drinks' };

/** Adds another week's plan to this one, with undo. */
export async function copyWeek(ctx, from, to, nothing) {
  const added = await ctx.repo.copyWeek(from, to);
  if (!added.length) say(nothing); else undoable(`Copied ${dishes(added.length)}`, () => ctx.repo.removeMeals(added));
}

/** A sheet whose contents redraw after each change. */
function panel(title, draw, { note = null, tall = false, onDismiss } = {}) {
  let api;
  const body = h('div', { class: 'sheet-scroll gap' });
  const redraw = () => mount(body, draw((...a) => api.close(...a), redraw));
  api = sheet({ label: title, tall, onDismiss, content: () => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, title), note ? h('p', { class: 'sheet-note' }, note) : null, body) });
  redraw();
  return { ...api, redraw };
}
const row = (label, run, { sub = null, danger = false, testid = null } = {}) => h('button', { type: 'button', class: 'listrow act' + (danger ? ' danger' : ''), 'data-testid': testid, onclick: run }, h('span', null, label), sub ? h('small', null, sub) : null);
const toggle = (label, on, set, testid, sub = null) => h('label', { class: 'check-line toggle-line', 'data-testid': testid }, h('span', { style: 'flex:1' }, h('span', null, label), sub ? h('small', null, sub) : null),
  h('input', { type: 'checkbox', role: 'switch', class: 'switch', checked: on, onchange: (e) => set(e.target.checked) }));
const stepper = (label, value, testid, less, more) => h('div', { class: 'row-line plan-step' }, h('div', { style: 'flex:1;font-weight:600' }, label),
  h('button', { type: 'button', 'aria-label': `Fewer: ${label}`, 'data-testid': `${testid}:less`, onclick: less }, '−'), h('output', { 'data-testid': `${testid}:value` }, value),
  h('button', { type: 'button', 'aria-label': `More: ${label}`, 'data-testid': `${testid}:more`, onclick: more }, '+'));
const slotChips = (slots, on, pick, prefix) => h('div', { class: 'chips' }, slots.map((s) => chip(M.MealSlot[s], on(s), () => pick(s), { 'data-testid': `${prefix}:${s}` })));
const dateChips = (dates, chosen, toggleDate) => h('div', { class: 'chips' }, dates.map((d) => chip(`${P.dayLabel(d).slice(0, 3)} ${P.dateLabel(d)}`, chosen.has(d), () => toggleDate(d), { 'data-testid': `date:${d}` })));

export function plannerSheets(ctx, nav, shop) {
  const repo = ctx.repo, prefs = ctx.prefs;
  const week = () => ctx.week.value;
  const first = () => (prefs.sundayStart ? 0 : 1);
  const weekEntries = () => repo.mealsFor(week(), P.addDays(week(), 6));
  const household = () => prefs.planServings || null;
  const added = (list, message) => undoable(message, () => repo.removeMeals(list));
  const removed = async (list, message) => { await repo.removeMeals(list); undoable(message, () => repo.restoreMeals(list)); };
  const entry = (date, r, slot) => ({ date, recipeId: r.id, servings: household() ?? r.servings ?? null, slot, course: M.courseOf(r) });
  const recent = (date) => [...new Set(repo.mealsFor(P.addDays(date, -21), date).sort((a, b) => b.date.localeCompare(a.date)).map((m) => m.recipeId).filter(Boolean))];
  const planText = () => M.planText(week(), weekEntries(), repo.notes(week(), P.addDays(week(), 6)), map(repo));

  // ---- choose any number of recipes, or write something in, for one meal ----
  function add(date, startSlot) {
    let slot = startSlot, q = '', pick = 'ALL', written = '';
    const chosen = [];
    const recipes = repo.recipes();
    const search = h('input', { class: 'field', type: 'search', placeholder: 'Search your recipes', 'aria-label': 'Search your recipes', 'data-testid': 'picker-search', oninput: (e) => { q = e.target.value; own.hidden = quick.hidden = !!q.trim(); drawList(); } });   // what was found stands right below the search, above the keyboard
    const own = h('input', { class: 'field', placeholder: 'Or write it in: garlic bread…', 'aria-label': 'Write a dish in', autocapitalize: 'sentences', maxlength: 120, 'data-testid': 'written-field', oninput: (e) => { written = e.target.value; drawGo(); } });
    const title = h('h2', { class: 'sheet-title' }), slots = h('div'), filters = h('div', { class: 'chips scroll' }), list = h('div', { 'data-testid': 'picker-list' }), go = h('div');
    const quick = h('div', { class: 'chips' }, ['Leftovers', 'Eating out', 'Takeout'].map((x) => h('button', { type: 'button', class: 'chip', 'data-testid': `quick:${x}`, onclick: () => commit(entries(x)) }, x)));
    const entries = (extra = null) => {
      const picked = chosen.map((id) => recipes.find((r) => r.id === id)).filter(Boolean).map((r) => entry(date, r, slot));
      const text = (extra ?? written).trim();
      return text ? [...picked, { date, recipeId: '', slot, title: text.slice(0, 120) }] : picked;
    };
    let close;
    async function commit(items) {
      if (!items.length) return;
      close(false);
      const done = await repo.addMeals(items);
      added(done, done.length === 1 ? `Added ${M.titleOf(done[0], map(repo))}` : `Added ${done.length} dishes`);
    }
    function drawGo() { const n = entries().length; mount(go, bigButton(n <= 1 ? 'Add to plan' : `Add ${n} dishes`, () => commit(entries()), { testid: 'add-go', cls: 'wide', disabled: !n })); }
    function drawHead() {
      title.textContent = `Add to ${P.dayLabel(date)} ${M.MealSlot[slot].toLowerCase()}`;
      mount(slots, slotChips(M.SLOTS, (s) => s === slot, (s) => { slot = s; drawHead(); }, 'add-slot'));
      mount(filters, Object.entries(PICKS).map(([k, label]) => chip(label, pick === k, () => { pick = k; drawHead(); drawList(); }, { 'data-testid': `filter:${k}` })));
    }
    function drawList() {
      const found = filter(recipes, [], q, null, false, Sort.TITLE);
      const shown = pick === 'ALL' ? found : pick === 'FAVORITES' ? found.filter((r) => r.favorite) : pick === 'RECENT' ? recent(date).map((id) => found.find((r) => r.id === id)).filter(Boolean) : found.filter((r) => M.courseOf(r) === pick);
      mount(list, shown.map((r) => {
        const pic = recipePicture(ctx, r, { cls: 'dish-pic' }), box = h('span', { class: 'box', 'aria-hidden': 'true' }), show = () => { const on = chosen.includes(r.id); row.setAttribute('aria-checked', String(on)); box.textContent = on ? '✓' : ''; };
        // only this row changes: drawn anew, the list would begin at its top again with every tick
        const row = h('button', { type: 'button', class: 'pick', role: 'checkbox', 'data-testid': `pick:${r.id}`, onclick: () => { const at = chosen.indexOf(r.id); if (at < 0) chosen.push(r.id); else chosen.splice(at, 1); show(); drawGo(); } },
          pic, h('span', { class: 'dish-text' }, h('strong', null, (r.favorite ? '★ ' : '') + (r.title || 'Untitled recipe')), h('small', null, metaLine(r))), box);
        show(); return row;
      }), shown.length ? null : h('div', null, h('p', null, recipes.length ? 'No recipes match.' : 'No saved recipes yet. Import one, or write the dish in above.'), recipes.length ? null : bigButton('Import a recipe', () => { close(false); nav.go(Routes.IMPORT); })));
    }
    ({ close } = sheet({ label: 'Add to meal plan', tall: true, content: h('div', { class: 'sheet-col' }, title,
      // all of it is scrolled, not only the recipes: on a small iPhone with an enlarged display, or in large letters, what stands above them filled the sheet, and no room was left for them
      h('div', { class: 'sheet-scroll gap' }, slots, search, filters, own, quick, list), go) }));
    drawHead(); drawList(); drawGo();
  }

  // ---- one dish ----
  function dish(id) {
    const find = () => repo.allMeals().find((m) => m.id === id);
    let e = find();
    if (!e) return;
    const r = repo.recipe(e.recipeId), title = M.titleOf(e, map(repo)), date = e.date;
    panel(title, (close, redraw) => {
      e = find();
      if (!e) return null;
      const update = async (patch) => { await repo.updateMeal({ ...e, ...patch }); redraw(); };
      const meal = repo.mealsFor(e.date, e.date).filter((m) => m.slot === e.slot);
      const serves = r && !e.leftover ? e.servings ?? r.servings ?? 4 : null;
      const tomorrow = P.addDays(date, 1);
      return [
        r ? bigButton('Open recipe', () => { close(false); nav.go(Routes.DETAIL, { id: r.id }); }, { testid: 'dish-open' }) : null,
        r && !e.leftover && r.directions.some((d) => !d.header) ? bigButton('Start cooking', () => { close(false); nav.go(Routes.COOK, { id: r.id, servings: e.servings }); }, { primary: false }) : null,
        toggle('Cooked', e.cooked, (v) => update({ cooked: v }), 'dish-cooked'),
        serves ? stepper('Servings', String(serves), 'dish-servings', () => update({ servings: Math.max(1, serves - 1) }), () => update({ servings: Math.min(99, serves + 1) })) : null,
        h('h3', { class: 'sheet-sub' }, 'Course'),
        h('div', { class: 'chips' }, Object.entries(M.Course).map(([k, label]) => chip(label, e.course === k, () => update({ course: e.course === k ? '' : k }), { 'data-testid': `course:${k}` }))),
        row('Move to another day or meal…', () => { close(false); place(e, true); }, { testid: 'dish-move' }),
        row('Copy to other days…', () => { close(false); place(e, false); }, { testid: 'dish-copy' }),
        r && !e.leftover ? row('Plan the leftovers', async () => { close(false); const done = await repo.addMeals([{ ...e, date: tomorrow, slot: 'LUNCH', leftover: true, cooked: false }]); added(done, `Leftovers planned for ${P.dayLabel(tomorrow)} lunch`); },
          { sub: `Adds it to lunch on ${P.dayLabel(tomorrow)}, without shopping for it again`, testid: 'dish-leftovers' }) : null,
        meal.length > 1 ? h('div', { class: 'sheet-row' },
          bigButton('↑ Move up', async () => { await repo.reorderMeal(e, -1); redraw(); }, { primary: false, disabled: meal[0].id === e.id }),
          bigButton('↓ Move down', async () => { await repo.reorderMeal(e, 1); redraw(); }, { primary: false, disabled: meal[meal.length - 1].id === e.id })) : null,
        r ? null : row('Add to Grocery List', () => { close(false); repo.shopList().add(N.quick(title), 'Added from the meal plan'); say(`Added “${title}” to your grocery list.`); }, { sub: `Puts “${title}” on the list`, testid: 'dish-shop' }),
        row('Add to calendar', () => { close(false); addToCalendar(date, M.slotOf(e.slot), title); }, { sub: 'Saves a calendar event you can open or send', testid: 'dish-calendar' }),
        row('Remove from plan', () => { close(false); removed([e], `Removed ${title}`); }, { danger: true, testid: 'dish-remove' }),
      ];
    }, { note: `${dayName(date)} · ${M.MealSlot[M.slotOf(e.slot)]}` });
  }

  function place(e, move) {
    const chosen = new Set(move ? [e.date] : []);
    let slot = M.slotOf(e.slot);
    const title = M.titleOf(e, map(repo));
    const days = [...P.days(week()), ...P.days(P.addDays(week(), 7))];
    panel(move ? `Move “${title}”` : `Copy “${title}”`, (close, redraw) => [
      dateChips(days, chosen, (d) => { if (move) { chosen.clear(); chosen.add(d); } else if (chosen.has(d)) chosen.delete(d); else chosen.add(d); redraw(); }),
      h('div', { style: 'margin:10px 0' }, slotChips(M.SLOTS, (s) => s === slot, (s) => { slot = s; redraw(); }, 'slot')),
      bigButton(move ? 'Move' : 'Copy', async () => {
        const dates = [...chosen].sort(); close(false);
        if (move) { await repo.moveMeal(e, dates[0], slot); undoable(`Moved to ${P.dayLabel(dates[0])} ${M.MealSlot[slot].toLowerCase()}`, () => repo.updateMeal(e)); }
        else { const done = await repo.addMeals(dates.map((date) => ({ ...e, date, slot, cooked: false }))); added(done, `Copied to ${done.length} ${done.length === 1 ? 'day' : 'days'}`); }
      }, { testid: 'place-go', disabled: !chosen.size }),
    ], { note: move ? 'Choose a day and a meal.' : 'Choose one or more days.' });
  }

  // ---- one day ----
  function dayMenu(date) {
    const mine = repo.mealsFor(date, date);
    actions(dayName(date), [
      { label: repo.notes(date, date)[date] ? 'Edit note' : 'Add a note', sub: 'Thaw the chicken, guests at 6…', testid: 'day-note', run: () => note(date) },
      { label: 'Add a snack', testid: 'day-snack', run: () => add(date, 'SNACK') },
      ...(mine.length ? [{ label: 'Copy this day to…', testid: 'day-copy', run: () => copyDay(date) }, { label: 'Clear this day', danger: true, testid: 'day-clear', run: () => removed(mine, `Cleared ${P.dayLabel(date)}`) }] : []),
    ]);
  }
  function copyDay(date) {
    const chosen = new Set();
    const days = [...P.days(week()), ...P.days(P.addDays(week(), 7))].filter((d) => d !== date);
    panel(`Copy ${P.dayLabel(date)} to…`, (close, redraw) => [
      dateChips(days, chosen, (d) => { if (chosen.has(d)) chosen.delete(d); else chosen.add(d); redraw(); }),
      bigButton('Copy', async () => {
        close(false);
        const mine = repo.mealsFor(date, date);
        const done = await repo.addMeals([...chosen].sort().flatMap((d) => mine.map((m) => ({ ...m, date: d, cooked: false }))));
        added(done, `Copied to ${chosen.size} ${chosen.size === 1 ? 'day' : 'days'}`);
      }, { testid: 'copy-day-go', disabled: !chosen.size }),
    ], { note: 'Its meals are added to the days you choose.' });
  }
  const note = (date) => form(`Note for ${P.dayLabel(date)}`, [{ name: 'text', label: 'Note', multiline: true, value: repo.notes(date, date)[date] ?? '', placeholder: 'Thaw the chicken, guests at 6…' }], 'Save', (v) => { repo.setNote(date, v.text); });

  // ---- the week ----
  function weekMenu() {
    const entries = weekEntries(), next = P.addDays(week(), 7);
    actions('This week', [
      { label: 'Plan it for me', sub: 'Suggests recipes for empty meals', testid: 'week-autofill', run: autoFill },
      { label: 'Copy last week here', testid: 'week-copy-last', run: () => copyWeek(ctx, P.addDays(week(), -7), week(), 'Last week has nothing planned.') },
      ...(entries.length ? [{ label: 'Repeat this week next week', testid: 'week-copy-next', run: () => copyWeek(ctx, week(), next, 'Nothing to copy.') }, { label: 'Save as a menu', sub: 'Plan it again any week', testid: 'week-save', run: saveMenu }] : []),
      { label: 'Meal reminders', sub: 'A notification with what’s planned', testid: 'week-reminders', run: reminders },
      { label: 'Use a saved menu', testid: 'week-menus', run: menus },
      { label: 'Share meal plan', testid: 'week-share', run: () => shareText('Meal plan', planText()) },
      { label: 'Print meal plan', sub: 'Choose Print in the share sheet', testid: 'week-print', run: () => shareText('Meal plan', planText()) },
      { label: 'Planner settings', sub: 'Which meals show, household size, first day', testid: 'week-settings', run: options },
      ...(entries.length ? [{ label: 'Clear this week', danger: true, testid: 'week-clear', run: () => removed(entries, 'Cleared the week') }] : []),
    ], { note: P.rangeLabel(week()) });
  }
  function pickWeek() {
    panel('Choose a week', (close, redraw) => [
      h('div', { class: 'row-line' },
        bigButton('‹ Previous', () => { ctx.week.set(P.addDays(week(), -7)); redraw(); }, { primary: false, testid: 'week-prev' }),
        h('div', { style: 'flex:1;text-align:center;font-weight:700' }, P.rangeLabel(week())),
        bigButton('Next ›', () => { ctx.week.set(P.addDays(week(), 7)); redraw(); }, { primary: false, testid: 'week-next' })),
      bigButton('This week', () => { close(false); ctx.week.set(P.weekStart(P.today(), first())); }, { primary: false }),
      h('label', { class: 'lbl' }, 'Pick a date', h('input', { class: 'field', type: 'date', value: week(), 'data-testid': 'week-date', onchange: (e) => { if (e.target.value) { ctx.week.set(P.weekStart(e.target.value, first())); redraw(); } } })),
      bigButton('Done', () => close(), { testid: 'week-done' }),
    ]);
  }
  function autoFill() {
    const slots = new Set(['DINNER']);
    let favorites = false, picks = [];
    const dropped = new Set();
    const roll = () => {
      dropped.clear();
      const days = P.days(week()), open = days.filter((d) => d >= P.today());
      picks = M.suggest(repo.recipes(), weekEntries(), open.length ? open : days, slots, favorites, new Set(recent(P.addDays(week(), -1))));
    };
    roll();
    panel('Plan it for me', (close, redraw) => {
      const kept = picks.filter((s) => !dropped.has(`${s.date}/${s.slot}`));
      return [
        h('div', { class: 'chips' }, ['BREAKFAST', 'LUNCH', 'DINNER'].map((s) => chip(M.MealSlot[s], slots.has(s), () => { if (slots.has(s)) slots.delete(s); else slots.add(s); roll(); redraw(); }, { 'data-testid': `fill:${s}` })),
          chip('Favorites only', favorites, () => { favorites = !favorites; roll(); redraw(); })),
        kept.length ? null : h('p', null, 'Nothing to suggest. Those meals may be full, or no recipes fit. Recipes in the Breakfast category are used for breakfast.'),
        kept.map((s) => h('div', { class: 'row-line', 'data-testid': `suggest:${s.date}:${s.slot}` }, h('div', { style: 'flex:1;min-width:0' }, h('small', null, `${P.dayLabel(s.date)} · ${M.MealSlot[s.slot]}`), h('div', { style: 'font-weight:700' }, s.recipe.title || 'Untitled recipe')),
          h('button', { type: 'button', class: 'plan-icon', 'aria-label': `Leave ${P.dayLabel(s.date)} ${M.MealSlot[s.slot].toLowerCase()} empty`, onclick: () => { dropped.add(`${s.date}/${s.slot}`); redraw(); } }, '−'))),
        bigButton('Shuffle', () => { roll(); redraw(); }, { primary: false }),
        bigButton(`Add ${kept.length} to plan`, async () => {
          close(false);
          const done = await repo.addMeals(kept.map((s) => entry(s.date, s.recipe, s.slot)));
          added(done, `Planned ${done.length} ${done.length === 1 ? 'meal' : 'meals'}`);
        }, { testid: 'fill-go', disabled: !kept.length }),
      ];
    }, { note: 'Suggestions from your own recipes for meals that are still empty.' });
  }
  const saveMenu = () => form('Save this week as a menu', [{ name: 'name', label: 'Menu name', placeholder: 'Busy school week' }], 'Save menu', (v) => { repo.saveMenu(v.name, week()).then((ok) => ok && say('Menu saved.')); }, { note: 'Using a name you already have replaces that menu.' });
  function menus() {
    panel('Saved menus', (close, redraw) => {
      const list = repo.menus();
      return [list.length ? null : h('p', null, 'No menus yet. Plan a week you like, then choose “Save as a menu”.'),
        list.map((menu) => h('div', { class: 'row-line' },
          h('div', { style: 'flex:1;min-width:0' }, row(menu.name, async () => { close(false); const done = await repo.applyMenu(menu, week()); if (!done.length) say('None of those recipes are saved any more.'); else added(done, `Added “${menu.name}”`); }, { sub: dishes(menu.items.length), testid: `menu:${menu.name}` })),
          h('button', { type: 'button', class: 'plan-icon', 'aria-label': `Delete menu ${menu.name}`, onclick: () => confirmDialog('Delete this menu?', `“${menu.name}” will be removed. Weeks already planned stay as they are.`, 'Delete', async () => { await repo.deleteMenu(menu.id); redraw(); }, true) }, '−')))];
    }, { note: `A menu is added to the week of ${P.rangeLabel(week())}.` });
  }
  function shopDays() {
    const recipes = map(repo);
    const shoppable = weekEntries().filter((e) => recipes.has(e.recipeId) && !e.leftover);
    const withMeals = P.days(week()).filter((d) => shoppable.some((e) => e.date === d));
    // Days already gone are left unticked, unless that would leave nothing.
    const skipped = new Set(repo.shop.skipped[week()] ?? []);
    const fresh = withMeals.filter((d) => d >= P.today() && !skipped.has(d));
    const chosen = new Set(fresh.length ? fresh : withMeals);
    panel('Shop for this week', (close, redraw) => [
      withMeals.length ? null : h('p', null, 'No recipes are planned this week.'),
      withMeals.map((d) => h('button', { type: 'button', class: 'pick', role: 'checkbox', 'aria-checked': String(chosen.has(d)), 'data-testid': `shop-day:${d}`, onclick: () => { if (chosen.has(d)) chosen.delete(d); else chosen.add(d); redraw(); } },
        h('span', { class: 'box', 'aria-hidden': 'true' }, chosen.has(d) ? '✓' : ''), h('span', { class: 'dish-text' }, h('strong', null, dayName(d)), h('small', null, shoppable.filter((e) => e.date === d).map((e) => M.titleOf(e, recipes)).join(', '))))),
      withMeals.length ? bigButton('Add to Grocery List', () => { close(false); shop(chosen); }, { testid: 'shop-go', disabled: !chosen.size }) : null,
      bigButton('Open Grocery List', () => { close(false); nav.go(Routes.GROCERY); }, { primary: false }),
    ], { note: 'Ingredients are combined on your grocery list. Days you leave out are taken off it.' });
  }
  function options() {
    panel('Planner settings', (close, redraw) => [
      h('h3', { class: 'sheet-sub' }, 'Meals shown on every day'),
      slotChips(M.SLOTS, (s) => prefs.planSlots.has(s), (s) => { const next = prefs.planSlots; if (next.has(s)) next.delete(s); else next.add(s); if (next.size) prefs.setPlanSlots(next); redraw(); }, 'show'),
      h('p', { class: 'sheet-note' }, 'A meal with something planned is always shown.'),
      stepper('Servings for new meals', prefs.planServings ? String(prefs.planServings) : 'Recipe', 'household', () => { prefs.setPlanServings(Math.max(0, prefs.planServings - 1)); redraw(); }, () => { prefs.setPlanServings(Math.min(99, prefs.planServings + 1)); redraw(); }),
      toggle('Week starts on Sunday', prefs.sundayStart, (v) => { const anchor = P.addDays(week(), 1); prefs.setSundayStart(v); ctx.week.set(P.weekStart(anchor, v ? 0 : 1)); redraw(); }, 'sunday-start'),
      bigButton('Done', () => close()),
    ]);
  }
  function reminders() {
    let allowed = null;
    const api = panel('Meal reminders', (close, redraw) => {
      const times = prefs.reminders;
      const save = async (next) => { prefs.setReminders(next); await syncReminders(repo, prefs); redraw(); };
      return [
        allowed === false && Object.keys(times).length ? h('p', { class: 'form-error', 'data-testid': 'reminders-blocked' }, 'Notifications are off for Touch Recipe, so reminders can’t appear. Turn them on in iPhone Settings › Notifications › Touch Recipe.') : null,
        notifier.native() ? null : h('p', { class: 'sheet-note' }, 'Reminders are delivered by the iPhone app.'),
        M.REMINDERS.map((k) => {
          const kind = M.ReminderKind[k], on = times[k] != null;
          const clock = (n) => `${String(Math.floor(n / 60)).padStart(2, '0')}:${String(n % 60).padStart(2, '0')}`;
          return h('div', null,
            toggle(kind.label, on, async (v) => {
              const next = { ...prefs.reminders };
              if (v) next[k] = kind.defaultMinutes; else delete next[k];
              if (v && notifier.native()) allowed = (await notifier.request()) === 'granted';
              await save(next);
            }, `remind:${k}`, kind.detail),
            on ? h('label', { class: 'check-line' }, h('span', { style: 'flex:1' }, `${kind.label} reminder time`), h('input', { class: 'field time', type: 'time', value: clock(times[k]), 'data-testid': `remind-time:${k}`, onchange: (e) => { const [hh, mm] = e.target.value.split(':').map(Number); if (Number.isFinite(mm)) save({ ...prefs.reminders, [k]: hh * 60 + mm }); } })) : null);
        }),
        bigButton('Done', () => close()),
      ];
    }, { note: 'A notification with what you’ve planned. Nothing is sent for an empty meal or one already cooked.' });
    if (notifier.native()) notifier.state().then((s) => { allowed = s !== 'denied'; api.redraw(); });
  }

  return { add, dish, dayMenu, note, weekMenu, pickWeek, autoFill, shopDays };
}

/** An .ics event handed to the share sheet; iOS offers to add it to Calendar, and no calendar permission is needed. */
export async function addToCalendar(date, slot, title) {
  const hour = { BREAKFAST: 8, LUNCH: 12, SNACK: 15, DINNER: 18 }[slot];
  const stamp = (h) => `${date.replace(/-/g, '')}T${String(h).padStart(2, '0')}0000`;
  const text = (s) => s.replace(/\\/g, '\\\\').replace(/\n/g, '\\n').replace(/([,;])/g, '\\$1');
  const ics = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Mundy Morning//Touch Recipe//EN', 'BEGIN:VEVENT', `UID:${crypto.randomUUID()}@touchrecipe`, `DTSTAMP:${new Date().toISOString().replace(/[-:]|\.\d+/g, '')}`,
    `DTSTART:${stamp(hour)}`, `DTEND:${stamp(hour + 1)}`, `SUMMARY:${text(`${slot === 'SNACK' ? 'Snack' : M.MealSlot[slot]}: ${title}`)}`, 'END:VEVENT', 'END:VCALENDAR', ''].join('\r\n');
  const { saveFile } = await import('../data/backup.js');
  await saveFile(`meal-${date}.ics`, ics, 'text/calendar', 'Add to your calendar');
}
