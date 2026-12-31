// Port of core/kitchen/Holidays.kt and CounterNote.kt: the days families cook the same dishes for, the slip of paper on the kitchen counter,
// and the dish on the front of the Rolodex. Days are ISO strings (YYYY-MM-DD).
import { effectiveTotal } from './models.js';
import { SLOTS, ordered, slotOf, titleOf } from './meals.js';

const DAY = 86_400_000, pad = (n) => String(n).padStart(2, '0');
/** The number of a day, counted from January 1, 1970, and back. */
export const dayNo = (iso) => { const [y, m, d] = iso.split('-').map(Number); return Date.UTC(y, m - 1, d) / DAY; };
export const dayOf = (no) => { const d = new Date(no * DAY); return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`; };
const on = (y, m, d) => Date.UTC(y, m - 1, d) / DAY, between = (a, b) => dayNo(b) - dayNo(a), mod = (a, n) => ((a % n) + n) % n;
/** The [n]th [weekday] (Sunday = 0) of a month. */
const nth = (y, m, weekday, n) => { const first = on(y, m, 1); return first + mod(weekday - mod(first + 4, 7), 7) + 7 * (n - 1); };

/** Easter Sunday of the Western churches (the anonymous Gregorian computus). */
export function easter(y) {
  const f = Math.floor, a = y % 19, b = f(y / 100), c = y % 100, d = f(b / 4), e = b % 4, g = f((b - f((b + 8) / 25) + 1) / 3);
  const h = (19 * a + b - d - g + 15) % 30, i = f(c / 4), k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7, m = f((a + 11 * h + 22 * l) / 451), n = h + l - 7 * m + 114;
  return on(y, f(n / 31), (n % 31) + 1);
}
const hebrewDays = (year) => { const months = Math.floor((235 * year - 234) / 19), parts = 12084 + 13753 * months, day = 29 * months + Math.floor(parts / 25920); return (3 * (day + 1)) % 7 < 3 ? day + 1 : day; };
/** The first day of a Hebrew year (Rosh Hashanah), after Reingold and Dershowitz. */
export function tishri(year) {
  const before = hebrewDays(year - 1), here = hebrewDays(year), after = hebrewDays(year + 1);
  return here + (after - here === 356 ? 2 : here - before === 382 ? 1 : 0) - 1373427 - 719163;
}
/** 1 Shawwal, by the Umm al-Qura calendar the phone knows; the moon may move it by a day. */
const eids = new Map();
function eid(year) {
  if (eids.has(year)) return eids.get(year);
  let found = null;
  try {
    const f = new Intl.DateTimeFormat('en-u-ca-islamic-umalqura-nu-latn', { timeZone: 'UTC', month: 'numeric', day: 'numeric' });
    const read = (no) => { const p = Object.fromEntries(f.formatToParts(new Date(no * DAY)).map((x) => [x.type, x.value])); return [Number(p.month), Number(p.day)]; };
    if (f.resolvedOptions().calendar === 'islamic-umalqura') for (let no = on(year, 1, 1), end = on(year, 12, 31); no <= end && found === null;) {
      const [m, d] = read(no); if (m === 10 && d === 1) found = no;
      else no += Math.max(1, (mod(10 - m, 12) || (d === 1 ? 0 : 12)) * 29 - d - 6);   // most of the way there in one step, the last days one by one
    }
  } catch { /* a phone without this calendar has no Eid slip */ }
  eids.set(year, found); return found;
}

/** A recipe belongs to one when its own words say so ("Christmas Eve at Grandma's"), so there is nothing to fill in and no list to keep. */
export const HOLIDAYS = {
  NEW_YEAR: ['New Year’s Day', ['new year'], (y) => on(y, 1, 1)],
  VALENTINE: ['Valentine’s Day', ['valentine'], (y) => on(y, 2, 14)],
  ST_PATRICK: ['St. Patrick’s Day', ["patrick's", 'patricks', 'patrick’s'], (y) => on(y, 3, 17)],
  EASTER: ['Easter', ['easter'], easter],
  PASSOVER: ['Passover', ['passover', 'pesach', 'seder'], (y) => tishri(y + 3761) - 164],
  EID: ['Eid', ['eid', 'ramadan'], eid],
  MOTHER: ['Mother’s Day', ["mother's day", 'mothers day', 'mother’s day', 'mothering sunday'], (y, land) => (land === 'GB' || land === 'IE' ? easter(y) - 21 : nth(y, 5, 0, 2))],
  FATHER: ['Father’s Day', ["father's day", 'fathers day', 'father’s day'], (y) => nth(y, 6, 0, 3)],
  FOURTH: ['the Fourth of July', ['fourth of july', '4th of july', 'independence day', 'july 4'], (y) => on(y, 7, 4)],
  ROSH_HASHANAH: ['Rosh Hashanah', ['rosh hashanah', 'jewish new year'], (y) => tishri(y + 3761)],
  HALLOWEEN: ['Halloween', ['halloween'], (y) => on(y, 10, 31)],
  THANKSGIVING: ['Thanksgiving', ['thanksgiving'], (y, land) => (land === 'CA' ? nth(y, 10, 1, 2) : nth(y, 11, 4, 4))],
  // the evening before 25 Kislev; the month before it has 30 days in a "complete" year
  HANUKKAH: ['Hanukkah', ['hanukkah', 'chanukah', 'hanukah'], (y) => { const start = tishri(y + 3761); return start + ((tishri(y + 3762) - start) % 10 === 5 ? 83 : 82); }],
  CHRISTMAS: ['Christmas', ['christmas', 'xmas', 'x-mas', 'noel', 'noël', 'navidad'], (y) => on(y, 12, 25)],
};
export const holidayOn = (name, year, land = 'US') => { const no = HOLIDAYS[name][2](year, land); return no == null ? null : dayOf(no); };
const letter = /\p{L}/u;
export function speaksOf(name, text) {
  const t = String(text ?? '').toLowerCase();
  return HOLIDAYS[name][1].some((w) => { for (let i = t.indexOf(w); i >= 0; i = t.indexOf(w, i + 1)) { const before = t[i - 1] ?? '', after = t[i + w.length] ?? ''; if (!letter.test(before) && (!letter.test(after) || w.length > 4)) return true; } return false; });
}
/** The holidays of the next [days] days, soonest first: [name, day]. */
export function soon(today, days, land = 'US') {
  const now = dayNo(today), year = Number(today.slice(0, 4));
  return Object.keys(HOLIDAYS).map((name) => [name, [year, year + 1].map((y) => HOLIDAYS[name][2](y, land)).find((no) => no != null && no >= now && no - now <= days)])
    .filter(([, no]) => no != null).sort((a, b) => a[1] - b[1]).map(([name, no]) => [name, dayOf(no)]);
}
export const holidayRecipes = (name, recipes) => recipes.filter((r) => [r.family?.occasion, r.title, r.family?.story].some((t) => speaksOf(name, t)));

const capital = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s), titled = (r, other = 'Untitled recipe') => r.title.trim() ? r.title : other;
export const duration = (m) => (m >= 60 ? `${Math.floor(m / 60)} hr${m % 60 ? ` ${m % 60} min` : ''}` : `${m} min`);
const sameDay = (a, b) => a.slice(5) === b.slice(5) || (a.slice(5) === '02-29' && b.slice(5) === '02-28' && new Date(Date.UTC(Number(b.slice(0, 4)), 1, 29)).getUTCMonth() !== 1);

const notes = {
  cooking(f) {
    const r = f.recipes.find((x) => x.id === f.cookingId); if (!r) return null; const steps = r.directions.filter((d) => !d.header).length;
    return { kind: 'COOKING', key: `cooking:${r.id}`, lead: 'On the stove', title: titled(r), detail: steps ? `Step ${Math.min(Math.max(f.cookingStep + 1, 1), steps)} of ${steps}` : '', recipeId: r.id };
  },
  copied: (f) => (f.copied == null ? null : { kind: 'COPIED', key: `copied:${f.copied}`, lead: 'You copied a web address', title: 'Bring in its recipe?', detail: '' }),
  writing: (f) => (f.writing ? { kind: 'WRITING', key: `writing:${f.writing.id}`, lead: 'Not saved yet', title: titled(f.writing, 'A recipe without a name'), detail: 'Carry on writing' } : null),
  checking: (f) => (f.checking ? { kind: 'CHECKING', key: `checking:${f.checking.id}`, lead: 'Just brought in', title: titled(f.checking, 'A new recipe'), detail: 'Look it over and save it' } : null),
  /** Only once there is something to lose, and only while it is not in any backup. */
  backup(f) {
    const since = f.backedUp ?? f.firstRecipe; if (!since) return null; const days = between(since, f.today);
    if (f.backedUp ? !((f.unsaved >= 8 && days >= 14) || (f.unsaved >= 1 && days >= 60)) : !(f.unsaved >= 8 && days >= 2)) return null;
    return { kind: 'BACKUP', key: 'backup', lead: 'Keep them safe', title: f.unsaved === 1 ? '1 recipe is not in a backup' : `${f.unsaved} recipes are not in a backup`, detail: 'Make a copy now' };
  },
  /** The next meal of today that is planned and not cooked yet. */
  meal(f) {
    const from = SLOTS.indexOf(f.hour < 10 ? 'BREAKFAST' : f.hour < 14 ? 'LUNCH' : 'DINNER'), byId = new Map(f.recipes.map((r) => [r.id, r]));
    const open = ordered(f.meals.filter((m) => m.date === f.today && !m.cooked && (!m.recipeId || byId.has(m.recipeId))));
    const slot = SLOTS.find((s, i) => i >= from && s !== 'SNACK' && open.some((m) => slotOf(m.slot) === s)); if (!slot) return null;
    const dishes = open.filter((m) => slotOf(m.slot) === slot), r = byId.get(dishes[0].recipeId), total = r ? effectiveTotal(r) : null;
    const more = dishes.length === 1 ? null : dishes.length === 2 ? `with ${titleOf(dishes[1], byId)}` : `and ${dishes.length - 1} more`;
    return { kind: 'MEAL', key: `meal:${f.today}:${slot}`, lead: slot === 'BREAKFAST' ? 'For breakfast' : slot === 'LUNCH' ? 'For lunch' : 'Tonight', title: titleOf(dishes[0], byId), detail: capital([more, total > 0 ? `takes ${duration(total)}` : null].filter(Boolean).join(', ')), recipeId: r?.id ?? null };
  },
  /** "Three years ago today": something written down on this day of an earlier year. */
  memory(f) {
    const found = f.recipes.flatMap((r) => (r.family?.memories ?? []).filter((m) => /^\d{4}-\d\d-\d\d$/.test(m.date ?? '') && sameDay(m.date, f.today) && m.date.slice(0, 4) < f.today.slice(0, 4)).map((m) => [r, m]));
    if (!found.length) return null; const [r, m] = found.reduce((a, b) => (b[1].date > a[1].date ? b : a)), years = Number(f.today.slice(0, 4)) - Number(m.date.slice(0, 4));
    return { kind: 'MEMORY', key: `memory:${m.id}:${f.today}`, lead: years === 1 ? 'A year ago today' : `${years} years ago today`, title: titled(r), detail: m.text.trim().split('\n')[0], recipeId: r.id };
  },
  /** A holiday within ten days that the family's own recipes speak of. */
  holiday(f) {
    for (const [name, day] of soon(f.today, 10, f.country)) {
      const mine = holidayRecipes(name, f.recipes); if (!mine.length) continue;
      const days = between(f.today, day), label = capital(HOLIDAYS[name][0]), one = mine.length === 1 ? mine[0] : null;
      return { kind: 'HOLIDAY', key: `holiday:${name}:${day.slice(0, 4)}`, lead: days === 0 ? `${label} is today` : days === 1 ? `${label} is tomorrow` : `${label} is in ${days} days`, title: one ? titled(one) : `${mine.length} family recipes for it`,
        detail: one ? one.family?.occasion ?? '' : mine.slice(0, 2).map((r) => r.title).join(' · '), recipeId: one?.id ?? null, query: one ? null : HOLIDAYS[name][1][0] };
    }
    return null;
  },
};

/**
 * The slip of paper on the kitchen counter: the one thing most worth knowing when the app is opened. There is at most one, it can be put away, and
 * most days it simply says what is for dinner. (Android's slip also speaks of printed family cookbooks, which the iPhone app does not make yet.)
 * facts: { today, hour, recipes, meals (today's), copied, cookingId, cookingStep, writing, checking, unsaved, backedUp, firstRecipe, country, hidden(note) }
 */
export function counterNote(facts) {
  const f = { hour: 12, recipes: [], meals: [], copied: null, cookingId: null, cookingStep: 0, writing: null, checking: null, unsaved: 0, backedUp: null, firstRecipe: null, country: 'US', hidden: () => false, ...facts };
  for (const make of Object.values(notes)) { const n = make(f); if (n && !f.hidden(n)) return { detail: '', recipeId: null, query: null, ...n }; }
  return null;
}

/** The dish whose picture is on the Rolodex's front card today: what is planned, or else another of the family's dishes every day. */
export function dishOfTheDay(today, recipes, meals) {
  const shown = recipes.filter((r) => r.photo).sort((a, b) => (a.id < b.id ? -1 : 1)); if (!shown.length) return null;
  for (const m of meals) if (m.date === today && slotOf(m.slot) === 'DINNER') { const r = shown.find((x) => x.id === m.recipeId); if (r) return r; }
  const loved = shown.filter((r) => r.favorite || r.rating >= 4 || r.family), from = loved.length ? loved : shown;
  return from[mod(dayNo(today), from.length)];
}

/** Every photograph the family keeps with its recipes: { file, caption, recipe }. */
export const familyPictures = (recipes) => recipes.flatMap((r) => (r.family ? [...(r.family.photos ?? []).map((p) => ({ file: p.file, caption: p.caption.trim() ? p.caption : r.family.since ?? '', recipe: r })),
  ...(r.family.memories ?? []).filter((m) => m.photo).map((m) => ({ file: m.photo, caption: (m.date ?? '').slice(0, 4), recipe: r }))] : []));
/** The one on the fridge: the pinned one, or another every day. */
export const fridgePicture = (today, recipes, pinned = '') => { const all = familyPictures(recipes); return all.find((p) => p.file === pinned) ?? all[mod(dayNo(today), Math.max(1, all.length))] ?? null; };

const leaning = new Set(['a', 'an', 'the', 'at', 'in', 'on', 'of', 'and', 'or', 'with', 'for', 'to', 'from', 'by', 'our', 'my', 'her', 'his', 'their', 'your', '&', '+']);
/** Shorter and shorter beginnings of a caption that still sound finished: "Easter at the long table" becomes "Easter at the long", then "Easter", never "Easter at the". */
export function shortened(words) {
  const out = []; for (let n = words.length - 1; n >= 1; n--) if (n === 1 || !leaning.has(words[n - 1].toLowerCase().replace(/^[,;.:]+|[,;.:]+$/g, ''))) out.push(words.slice(0, n).join(' ').replace(/[,;.:\-–]+$/, ''));
  return out;
}
