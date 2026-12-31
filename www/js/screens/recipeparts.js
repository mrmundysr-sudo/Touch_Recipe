// Parts of a recipe that several pages show: its photograph, its times, its lines, a memory, the original card, and a recipe to look at only.
import { h, minutesLabel } from '../ui/dom.js';
import { photoImg } from '../ui/widgets.js';
import { artPiece, glyph, handwritten, heading, numberSeal } from '../ui/parts.js';
import { metaLine } from '../ui/shared.js';
import { timeSpans } from '../engine/voicecmd.js';
import { byLine, dayText } from '../engine/heritage.js';
import { stillLifeOf, turnOf } from '../engine/stilllife.js';
import { effectiveTotal } from '../engine/models.js';

/** The recipe's photograph, or a still life that fits it where there is none. */
export function recipePicture(ctx, r, { cls = '', alt = '' } = {}) {
  if (r.photo) return photoImg(ctx.photos, r.photo, { fallback: '', alt, cls });
  const piece = stillLifeOf(r.title, r.categoryIds, r.id);
  return h('div', { class: `still k${turnOf(r.id ?? '', 4)} ${piece === 'dutch_oven' ? 'whole' : piece === 'lemon_corner' ? 'from-above' : ''} ${cls}`, 'aria-hidden': 'true' }, artPiece(piece));
}

/** The amount at the start of an ingredient in bold, so it can be found from across the kitchen. */
export function boldAmount(line) {
  const m = /^\s*(?:[\d¼½¾⅐⅑⅒⅓⅔⅕⅖⅗⅘⅙⅚⅛⅜⅝⅞.,/⁄\s–-]+(?:to\s+[\d¼½¾⅓⅔⅛⅜⅝⅞.,/\s]+)?)(?:(?:cups?|tablespoons?|teaspoons?|tbsps?|tsps?|ounces?|oz|pounds?|lbs?|lb|grams?|g|kg|ml|l|liters?|litres?|quarts?|qt|pints?|pt|cloves?|sticks?|cans?|slices?|pinch(?:es)?|dash(?:es)?|bunch(?:es)?|sprigs?|stalks?|heads?|packages?|pkg)\b\.?)?/i.exec(line);
  const end = m && /\d|[¼½¾⅐-⅞]/.test(m[0]) ? m[0].trimEnd().length : 0;
  return end ? [h('b', null, line.slice(0, end)), line.slice(end)] : [line];
}

/** A step with its opening words in bold when they work as a title ("Sear the beef."), and its times picked out. */
export function stepWords(text) {
  const lead = /^[^.!?:]{3,32}[.:](?=\s+\S)/.exec(text)?.[0] ?? '', bold = lead && lead.split(' ').length <= 5 && !/\d/.test(lead) ? lead.length : 0;
  const out = []; let at = 0;
  if (bold) { out.push(h('b', null, text.slice(0, bold))); at = bold; }
  for (const { start, keep, end } of timeSpans(text)) { if (start < at) continue; if (start > at) out.push(text.slice(at, start)); out.push(h('span', { class: 'when' }, keep > start ? [h('span', { class: 'one-line' }, text.slice(start, keep - 1)), ' '] : null, h('span', { class: 'one-line' }, text.slice(keep, end)))); at = end; }
  if (at < text.length) out.push(text.slice(at));
  return out;
}

export function facts(r) {
  const known = [['Timer', 'Prep time', minutesLabel(r.prepMinutes)], ['PotFull', 'Cook time', minutesLabel(r.cookMinutes)], ['Clock', 'Total time', minutesLabel(effectiveTotal(r))], ['ForkKnife', 'Serves', r.servings == null ? null : String(r.servings)]].filter(([, , v]) => v);
  return known.length ? h('div', { class: 'facts' }, known.map(([icon, name, value]) => h('div', { class: 'fact', role: 'img', 'aria-label': `${name}: ${value}` }, glyph(icon, 27), h('b', null, value), h('small', null, name)))) : null;
}

/** “From Grandma Rose, since 1962”: where the line has to end, it ends after the comma and not between two names. */
export const byHand = (f) => byLine(f).split(/ (?=since )/).map((x, i) => [i ? ' ' : null, h('span', { class: 'whole' }, x)]);

/** A photograph lying on the page: white border, soft shadow, turned a little, its caption in handwriting. */
export function photoPrint(ctx, name, { caption = '', turn = 'left', onclick = null, testid = null, alt = null, cls = '' } = {}) {
  return h(onclick ? 'button' : 'div', { type: onclick ? 'button' : null, class: `print ${turn} ${cls}`, onclick, 'data-testid': testid, 'aria-label': onclick ? alt || caption || 'Family photo' : null }, photoImg(ctx.photos, name, { fallback: '', alt: onclick ? '' : alt || caption || 'Family photo' }), caption ? handwritten(caption) : null);
}

export function memoryRow(ctx, m, onclick = null) {
  return h(onclick ? 'button' : 'div', { type: onclick ? 'button' : null, class: 'memory', onclick, 'data-testid': `memory:${m.id}` },
    m.photo ? photoPrint(ctx, m.photo, { turn: turnOf(m.id, 4) % 2 ? 'right' : 'left', alt: `Photo from ${dayText(m.date) || 'this memory'}` }) : h('span', { class: 'action-icon' }, glyph('HeartFull', 20)),
    h('div', { class: 'words' }, m.date ? handwritten(dayText(m.date)) : null, (m.text ?? '').trim() ? h('p', { class: 'story' }, m.text) : null, (m.by ?? '').trim() ? h('small', { class: 'soft' }, `Remembered by ${m.by}`) : null));
}

/** The first page of the original that was kept, as a print. Never altered. */
export function originalPrint(ctx, source, { onclick = null, testid = null } = {}) {
  const box = h('div', { class: 'photo', style: 'aspect-ratio:auto;min-height:70px;background:#FFFCF5' }), name = source.cleaned?.[0] || source.files?.[0];
  if (name) ctx.drafts.url(name).then((u) => { if (u) { box.textContent = ''; box.append(h('img', { src: u, alt: '', style: 'position:static;height:auto', draggable: 'false' })); } }).catch(() => {});
  return h(onclick ? 'button' : 'div', { type: onclick ? 'button' : null, class: 'print right', onclick, 'data-testid': testid, 'aria-label': 'The original card' }, box);
}

export function ingredientLines(list) { return list.map((i) => (i.header ? h('div', { class: 'sub-head', role: 'heading', 'aria-level': '3' }, i.text) : h('div', { class: 'ing', style: 'cursor:default;min-height:0;padding:7px 0' }, h('span', { class: 'words' }, boldAmount(i.text))))); }
export function directionLines(list) { let n = 0; return list.map((d) => (d.header ? h('div', { class: 'sub-head', role: 'heading', 'aria-level': '3' }, d.text) : h('div', { class: 'step', style: 'padding:9px 0' }, numberSeal(++n), h('span', { class: 'words' }, d.text)))); }

/** A recipe to look at, not to change: earlier versions, deleted recipes, and recipes someone has sent. */
export function recipeGlance(ctx, r, { picture = null } = {}) {
  return h('div', { class: 'glance', 'data-testid': 'recipe-glance' },
    picture ?? (r.photo ? photoImg(ctx.photos, r.photo, { fallback: '', alt: `Photo of ${r.title}`, cls: 'glance-photo' }) : null), byLine(r.family) ? handwritten(byHand(r.family)) : null, (r.description ?? '').trim() ? h('p', { class: 'story' }, r.description) : null, metaLine(r) ? h('p', { class: 'soft small' }, metaLine(r)) : null,
    r.ingredients.length ? heading('Ingredients', { level: 3 }) : null, ingredientLines(r.ingredients), r.directions.length ? heading('Directions', { level: 3 }) : null, directionLines(r.directions),
    (r.notes ?? '').trim() ? [heading('Notes', { level: 3 }), h('p', { class: 'story' }, r.notes)] : null, (r.family?.story ?? '').trim() ? [heading('The story behind it', { level: 3 }), h('p', { class: 'story' }, r.family.story)] : null);
}

/** When there is nothing to show: the kitchen cat, one sentence, and at most a few things to do. */
export const emptyPage = (title, text, ...actions) => h('div', { class: 'empty-page' }, artPiece('kitchen_cat', '', 'width:210px'), h('h2', null, title), h('p', { class: 'soft' }, text), actions.length ? h('div', { class: 'stack' }, actions) : null);
