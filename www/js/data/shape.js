// What a backup may hold: the same kinds of values as Android's data classes (core/model/Models.kt, core/backup/Backup.kt). One odd value, from another
// version of the app or from an editor, must not cost a family its recipes: what does not fit is left out, as small a piece as can be, and what it
// belongs to is counted. Things a newer version has added are carried along. The same file is read by both apps' tests: tests/fixtures/backup/odd.json.
const text = (v) => (typeof v === 'string' ? v : undefined), flag = (v) => (typeof v === 'boolean' ? v : undefined);
const number = (v) => { const n = typeof v === 'string' && v.trim() ? Number(v) : v; return typeof n === 'number' && Number.isFinite(n) ? n : undefined; };
const whole = (v) => { const n = number(v); return Number.isInteger(n) ? n : undefined; };
const list = (kind) => (v, odd) => (Array.isArray(v) ? v.flatMap((x) => { const y = x == null ? undefined : kind(x, odd); if (y !== undefined) return [y]; odd(); return []; }) : undefined);
/** An object with these fields. `needs` are the ones it is worth nothing without. */
const thing = (fields, ...needs) => (v, odd) => {
  if (!v || typeof v !== 'object' || Array.isArray(v)) return undefined;
  const good = {};
  for (const [k, x] of Object.entries(v)) {
    if (x == null || k === '__proto__') continue;
    const y = Object.hasOwn(fields, k) ? fields[k](x, odd) : x; if (y === undefined) odd(); else good[k] = y;
  }
  return needs.some((k) => good[k] === undefined) ? undefined : good;
};

const ingredient = thing({ id: text, text, header: flag, checked: flag }, 'text'), direction = thing({ id: text, text, timerSeconds: whole, header: flag, image: text }, 'text');
const family = thing({ from: text, since: text, place: text, occasion: text, story: text, photos: list(thing({ file: text, caption: text }, 'file')), memories: list(thing({ id: text, date: text, text, photo: text, by: text })) });
const recipe = thing({ id: text, title: text, description: text, notes: text, photo: text, sourceUrl: text, sourceName: text, cuisine: text, prepMinutes: whole, cookMinutes: whole, totalMinutes: whole, servings: whole,
  ingredients: list(ingredient), directions: list(direction), categoryIds: list(text), favorite: flag, rawSource: text, createdAt: whole, updatedAt: whole, rating: whole, family, variationOf: text, variationOfTitle: text });
const source = thing({ kind: text, url: text, files: list(text), text, capturedAt: whole, cleaned: list(text), dishPhoto: text });
const helpNotes = list(thing({ id: text, target: text, text, resolved: flag, page: whole, x: number, y: number }, 'target', 'text'));

/** Each list of things in a backup. */
const LISTS = {
  recipes: recipe,
  categories: thing({ id: text, name: text, group: text, builtIn: flag, enabled: flag, sortOrder: whole }, 'id', 'name', 'group', 'builtIn', 'enabled', 'sortOrder'),
  mealPlan: thing({ date: text, recipeId: text, servings: whole, id: text, slot: text, title: text, course: text, position: whole, cooked: flag, leftover: flag }, 'date'),
  dayNotes: thing({ date: text, text }, 'date', 'text'),
  menus: thing({ id: text, name: text, items: list(thing({ day: whole, slot: text, recipeId: text, title: text, course: text, servings: whole }, 'day', 'slot')), createdAt: whole }, 'name'),
  groceryItems: thing({ id: text, weekStart: text, name: text, quantityText: text, aisle: text, checked: flag, sortIndex: whole, key: text, generated: flag, edited: flag, sources: list(thing({ recipeId: text, title: text }, 'recipeId', 'title')) }, 'weekStart', 'name', 'aisle'),
  cookbooks: thing({ id: text, title: text, subtitle: text, dedication: text, cover: text, chapters: list(thing({ id: text, title: text, intro: text, recipeIds: list(text) })), createdAt: whole, updatedAt: whole, cards: flag, paper: text }),
  originals: thing({ recipeId: text, source, helpNotes }, 'recipeId'),
  unfinished: thing({ id: text, recipe, source, helpNotes, findings: list(text), recipeId: text, imageCandidates: list(text), createdAt: whole, updatedAt: whole, by: text, sourceText: text }),
};
const quiet = () => {};

/** `f`, the parsed file, with nothing in it but values both apps can read. `unread` counts the things that could not be read, or only in part. */
export function whatIsThere(f) {
  let unread = 0; const out = { version: whole(f.version) ?? 1, exportedAt: whole(f.exportedAt) ?? 0, appVersion: text(f.appVersion) ?? '', kind: text(f.kind) ?? null };
  for (const [name, kind] of Object.entries(LISTS)) {
    const v = f[name]; out[name] = []; if (v == null) continue;
    if (!Array.isArray(v)) { unread++; continue; }
    for (const one of v) {
      let odd = false; const x = one == null ? undefined : kind(one, () => { odd = true; });
      if (odd || x === undefined) unread++;
      if (x !== undefined && (!odd || Object.keys(x).some((k) => k !== 'id'))) out[name].push(x);
    }
  }
  const p = f.preferences; out.preferences = p && typeof p === 'object' && !Array.isArray(p) ? Object.fromEntries(Object.entries(p).filter(([, v]) => typeof v === 'string')) : {};
  out.contents = thing({ photos: whole, originals: whole })(f.contents, quiet) ?? null; out.share = thing({ from: text, message: text })(f.share, quiet) ?? null;
  return { ...out, unread };
}
