// The pages in the kitchen drawer: settings, categories, themes, help, about, print and share. Port of ui/screens/SettingsScreens.kt and PrintScreen.kt.
// Backup & Export is in backup.js, Timer & Tools in tools.js.
import { searchText } from '../engine/models.js';
import { allIn, wordsOf } from '../engine/searchwords.js';
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, heading, handwritten, sheetOf, glyph, actionRow, artPiece, count } from '../ui/parts.js';
import { sheet, say } from '../ui/widgets.js';
import { TextSize } from '../data/prefs.js';
import { categoryCatalogContent } from './categoryparts.js';
import * as Planner from '../engine/planner.js';
import * as M from '../engine/meals.js';
import { shareText as shoppingText } from '../engine/shop/rules.js';
import { recipeText, shareText } from '../ui/shared.js';
import { paperVariables } from '../ui/paper.js';
import { recipePicture } from './recipeparts.js';
import { openSharedFileFromPicker } from './sharing.js';
import { isPlainName } from '../data/files.js';
import { BackupException } from '../data/backup.js';

export { backupScreen, sendBackup } from './backup.js';
export { toolsScreen } from './tools.js';

const words = (t, cls = '') => h('p', { class: cls }, t);
/** One subject on one sheet of paper. */
export const group = (title, ...kids) => sheetOf([title ? heading(title) : null, kids], { cls: 'group' });
export const switchRow = (icon, label, on, onChange, { note = null, testid = null } = {}) => h('label', { class: 'switch-row' }, h('span', { class: 'action-icon' }, glyph(icon, 24)), h('span', { class: 'grow' }, h('strong', null, label), note ? h('small', null, note) : null),
  h('input', { class: 'switch', type: 'checkbox', role: 'switch', checked: on, 'aria-label': label, 'data-testid': testid, onchange: (e) => onChange(e.target.checked) }));
const drawerPage = (title, nav, { back = Routes.DRAWER, corner = 'sage_sprig', cornerWidth = 74 } = {}) => PaperPage({ title, corner, cornerWidth, testid: `utility:${title}`, onBack: () => nav.backOr(back) });
const replayTips = (ctx) => { ctx.prefs.resetGlow(); say('The tips will show again the next time you open each page.'); };

export function settingsScreen(params, ctx, nav) {
  const pr = ctx.prefs, page = drawerPage('Settings', nav);
  const draw = () => {
    const now = TextSize[pr.textSize].scale;
    page.show(
      group('Easy on the eyes', h('h3', { class: 'label' }, 'Text size'), h('div', { class: 'sizes', role: 'radiogroup', 'aria-label': 'Text size' }, Object.entries(TextSize).map(([k, t]) => h('button', { type: 'button', class: 'size' + (pr.textSize === k ? ' on' : ''), role: 'radio', 'aria-checked': String(pr.textSize === k), 'data-testid': `text-size:${k}`, onclick: () => pr.setTextSize(k) },
        h('b', { 'aria-hidden': 'true', style: `font-size:${Math.round((22 * t.scale) / now)}px` }, 'Aa'), h('span', null, t.label)))), words('This comes on top of the text size you chose for the whole iPhone.', 'soft small'),
        actionRow('Eye', 'Colors', themeName(pr.theme), () => nav.go(Routes.THEMES), { testid: 'open-themes' }), switchRow('Leaf', 'Less motion', pr.motion === 'REDUCED', (v) => pr.setMotion(v ? 'REDUCED' : 'SYSTEM'), { note: 'Pages change quietly and nothing sways. The iPhone’s own setting for this always counts too.' })),
      group('Around the kitchen', switchRow('Note', 'Name tags on everything', pr.kitchenNames, (v) => pr.setKitchenNames(v), { note: 'Shows what each thing in the kitchen opens.', testid: 'kitchen-names' }),
        switchRow('Picture', 'A family photo on the fridge', pr.fridgePhoto, (v) => pr.setFridgePhoto(v), { note: 'Another one every day, from the photos you keep with your recipes.', testid: 'fridge-photo-switch' }), switchRow('Star', 'Light up what can be touched', pr.glowGuide, (v) => pr.setGlowGuide(v), { note: 'The first times you open a page.' }), inkLink('Show the first-time tips again', () => replayTips(ctx), { icon: 'Repeat', testid: 'replay-tips' })),
      group('While you cook', switchRow('Eye', 'Keep the screen on', pr.keepAwake, (v) => pr.setKeepAwake(v), { note: 'Until it’s left alone for an hour' }), switchRow('Bell', 'Vibrate when a timer ends', pr.timerVibrate, (v) => pr.setTimerVibrate(v))),
      group('Planning', switchRow('Calendar', 'The week starts on Sunday', pr.sundayStart, (v) => { pr.setSundayStart(v); ctx.week.set(Planner.weekStart(ctx.week.value, v ? 0 : 1)); }, { testid: 'sunday-start' })),
      group('Only yours', words('Your recipes, photos, plans and lists are kept on this iPhone. There is no account, there are no ads, and nobody counts what you do. Photos are read on the iPhone itself. The internet is used only when you bring in a web page or look at a store’s website.'),
        words('If you back up this iPhone to iCloud or a computer, Apple’s backup includes them too.', 'soft small'),
        actionRow('Lock', 'Privacy policy', 'What is kept, and when the internet is used', () => nav.go(Routes.PRIVACY), { testid: 'open-privacy' }), actionRow('Shield', 'Backup & Export', null, () => nav.go(Routes.BACKUP), { testid: 'open-backup' })),
      group('About', actionRow('Info', `Touch Recipe ${ctx.appInfo?.version ?? ''}`.trim(), 'Mundy Morning Studios, open-source notices', () => nav.go(Routes.LICENSES), { testid: 'open-about' }), actionRow('Trash', 'Delete everything', 'Empties the app, as if it were new.', () => wipeSheet(ctx), { testid: 'wipe', tone: 'danger' })));
  };
  draw(); const stop = pr.subscribe(() => { if (page.el.isConnected) setTimeout(draw, 0); }); page.destroy = stop; return page;
}

/** Deleting everything keeps a way back unless the person says no to it. */
function wipeSheet(ctx) {
  const n = ctx.repo.recipeCount(); let keep = true;
  sheet({ label: 'Delete everything?', content: (close) => {
    const root = h('div');
    const go = async (e) => { e.currentTarget.disabled = true; try { const copy = await ctx.housekeeping.eraseEverything(keep); close(false); say(copy ? 'Everything is deleted. A safety copy waits under Backup & Export.' : 'Everything is deleted.'); } catch (x) { console.error(x); close(false); say(x instanceof BackupException ? x.message : 'Not everything could be deleted. Please try again.', { ms: 7000 }); } };
    const draw = () => mount(root, h('h2', { class: 'sheet-title' }, 'Delete everything?'), words(`This removes ${n ? `your ${count(n, 'recipe')}` : 'all recipes'}, with their photos and stories, the meal plans, the shopping list with its prices and coupons, and your cooking progress.`),
      switchRow('Shield', 'Keep a safety copy on this iPhone', keep, (v) => { keep = v; draw(); }, { testid: 'wipe-keep', note: keep ? 'You can bring everything back from Backup & Export.' : 'Nothing you made will be left on this iPhone. This can’t be undone.' }),
      painted(keep ? 'Delete everything' : 'Delete everything for good', go, { icon: 'Trash', testid: 'wipe-go', cls: 'wide' }), h('div', { class: 'centered' }, inkLink('Keep my recipes', () => close())));
    draw(); return root;
  } });
}

export function categoriesScreen(params, ctx, nav) {
  const page = drawerPage('Category Management', nav);
  page.show(words('Choose the categories you want to sort your recipes into, and add your own.', 'soft beside-corner'), categoryCatalogContent(ctx, null, null)); return page;
}

// ---- themes ----
const LOOKS = [
  ['SYSTEM', 'Like my phone', 'Light by day, dark when the iPhone turns dark.', 'light'], ['LIGHT', 'Kitchen Light', 'Warm cream and forest green.', 'light'], ['DARK', 'Forest Night', 'Easy on the eyes in a dim kitchen.', 'dark'],
  ['GARDEN', 'Garden Sage', 'Fresh herb greens.', 'garden'], ['HARVEST', 'Harvest Amber', 'Toasted, like a baked crust.', 'harvest'], ['BERRY', 'Berry Night', 'Dark plum and apricot.', 'berry'],
];
const themeName = (mode) => LOOKS.find(([m]) => m === mode)?.[1] ?? LOOKS[0][1];
/** A recipe page, small enough to compare. */
const littlePage = (theme, cls = '') => h('span', { class: `little ${cls}`, style: Object.entries(paperVariables(theme)).filter(([k]) => /^--p-/.test(k)).map(([k, v]) => `${k}:${v}`).join(';') }, h('b', null, 'Apple Pie'), h('span', { class: 'hand' }, 'from Grandma'), [86, 104, 70].map((w) => h('i', { style: `width:${w}px` })), h('u'), h('u', { class: 'green' }));
export function themesScreen(params, ctx, nav) {
  const page = drawerPage('Themes', nav);
  const draw = () => page.show(words('Choose the paper your recipes are written on.', 'soft beside-corner'), h('div', { class: 'looks', role: 'radiogroup', 'aria-label': 'Theme' }, LOOKS.map(([mode, title, detail, paper]) => { const on = ctx.prefs.theme === mode;
    return h('button', { type: 'button', class: 'look' + (on ? ' on' : ''), role: 'radio', 'aria-checked': String(on), 'data-testid': `theme:${mode}`, onclick: () => ctx.prefs.setTheme(mode) }, h('span', { class: 'look-page', 'aria-hidden': 'true' }, littlePage(paper), mode === 'SYSTEM' ? littlePage('dark', 'half') : null), h('span', { class: 'look-name' }, h('strong', null, title), on ? glyph('Check', 22) : null), h('small', null, detail)); })));
  draw(); page.destroy = ctx.prefs.subscribe(() => { if (page.el.isConnected) draw(); }); return page;
}

// ---- help ----
const TOPICS = [
  ['Note', 'Bring a recipe in', 'Is it on a website? Copy its web address, tap the card on the fridge and paste it. That is the easiest way, and the photo comes along.\n\nFor a cookbook or an old recipe card take a photo, for a PDF choose the file, or start with a blank card and write. You always see the recipe before it is saved.'],
  ['Camera', 'Keep an old handwritten card', 'Take a photo of it on the import page. If the writing can be read, the recipe is filled in for you. If not, you type while the card stays in view. Either way the picture of the card stays with the recipe.'],
  ['Pencil', 'Put right what was read wrong', 'On the review page every line can be changed. A mark shows where the reading was unsure. Return starts a new line, Delete at the start of a line joins two. “Undo” brings a removed line back.'],
  ['Heart', 'Family stories, photos and memories', 'Open a recipe and tap the line with the quill. Write who it comes from and what you remember. After cooking, add a memory: the date, a few words, a photo.'],
  ['Pot', 'Cook step by step', 'Open a recipe and tap Cook, or tap the stove. Turn the steps with the large buttons, or say “Recipe, next step”. If you leave, the stove brings you back to your step, and your timer keeps running.'],
  ['Calendar', 'Plan the week', 'Tap the calendar with the cat. Every day has breakfast, lunch and dinner, with as many dishes as you like. The button at the bottom puts what you need on the grocery list.'],
  ['Bag', 'Shop', 'Tap the bag on the counter. Type, speak or scan what you need, or add it from a recipe. Tap the circle when it is in your cart; swipe a name right to select several. Set a budget, photograph a receipt to remember prices, and keep coupons in the wallet.'],
  ['Gift', 'Send recipes to the family', 'Open a recipe and choose Send, or choose several in the drawer under Print & Share. The other phone needs Touch Recipe too, iPhone or Android. The story and the original card go along if you want them to.'],
  ['Shield', 'Never lose a recipe', 'In the drawer under Backup, save everything to Files, iCloud Drive or a computer. Deleted recipes wait under Recently deleted, and every recipe keeps its earlier versions.'],
  ['Globe', 'When a website can’t be read', 'Some sites don’t let apps read them, or ask you to sign in. Open the page in Safari, copy the recipe, and paste it on the import page.'],
];
export function helpScreen(params, ctx, nav) {
  const page = drawerPage('Help', nav), vm = (params.__vm ||= { open: new Set([0]) });
  const draw = () => page.show(sheetOf(TOPICS.map(([icon, title, text], i) => { const on = vm.open.has(i);   // a question opens and closes its own answer only: if the one above closed with it, the line just tapped would slide away from under the finger
    return h('div', { class: 'topic' + (on ? ' on' : ''), 'data-testid': `help:${i}` }, h('button', { type: 'button', 'aria-expanded': String(on), onclick: () => { if (on) vm.open.delete(i); else vm.open.add(i); draw(); } }, h('span', { class: 'action-icon' }, glyph(icon, 23)), h('strong', null, title), glyph('ChevronDown', 20, 'dim')), on ? text.split('\n\n').map((t) => words(t)) : null); }), { cls: 'group' }),
    inkLink('Show the first-time tips again', () => replayTips(ctx), { icon: 'Repeat' }));
  draw(); return page;
}

// ---- about ----
/** License texts are broken into lines for a typewriter. For a phone, the lines of a paragraph are joined again; not a word is changed. */
export function flowing(text) {
  const out = []; let cur = ''; const end = () => { if (cur.trim()) out.push(cur); cur = ''; };
  for (const raw of text.split(/\r?\n/)) { const l = raw.trim();
    if (!l) end(); else if (l.length > 6 && [...l].every((c) => c === l[0])) { end(); if (out.at(-1) !== '———') out.push('———'); }
    else cur += (cur ? (cur.slice(cur.lastIndexOf('\n') + 1).length > 45 && !/^([-*•]|\(?[0-9a-z]{1,3}[.)])\s/.test(l) ? ' ' : '\n') : '') + l; }
  end(); return out;
}
export function aboutScreen(params, ctx, nav) {
  if (params.file && isPlainName(params.file)) {
    const page = PaperPage({ title: 'License', testid: 'notice', onBack: () => nav.backOr(Routes.LICENSES) });
    fetch(`licenses/${params.file}`).then((r) => r.text()).then((t) => page.show(h('div', { class: 'notice-text small', 'data-testid': 'notice-text' }, flowing(t).map((x) => words(x))))).catch(() => page.show(words('This text could not be opened.'))); return page;
  }
  const page = drawerPage('About', nav, { back: Routes.SETTINGS, corner: null }), list = h('div');
  page.show(h('div', { class: 'imprint' }, artPiece('sage_sprig', '', 'width:104px'), h('h2', null, 'Touch Recipe'), handwritten('for the recipes that make a family'), ctx.appInfo?.version ? words(`Version ${ctx.appInfo.version}${ctx.appInfo.build ? ` (${ctx.appInfo.build})` : ''}`, 'soft small') : null, words('Mundy Morning Studios', 'soft small')),
    actionRow('Lock', 'Privacy policy', 'What is kept, and when the internet is used', () => nav.go(Routes.PRIVACY)),
    group('Open-source notices', words('Touch Recipe is built with the work of many generous people. Tap a line to read its license. Pictures and PDFs are read with the iPhone’s own text recognition.', 'soft small'), list));
  fetch('licenses/index.json').then((r) => r.json()).then((all) => mount(list, all.map((n) => actionRow('Book', n.name, [n.use, n.license].filter(Boolean).join('\n'), () => nav.go(Routes.LICENSES, { file: n.file }), { testid: `notice:${n.file}` })))).catch((e) => console.error(e));
  return page;
}

// ---- privacy ----
/** The privacy policy. Both apps and the page for the website (docs/store/privacy-policy.html) are made from one text, and it is part of the app so it can be read without the internet. */
export function privacyScreen(params, ctx, nav) {
  const page = drawerPage('Privacy policy', nav, { back: Routes.SETTINGS });
  fetch('privacy.json').then((r) => r.json()).then((t) => page.show(h('div', { class: 'privacy-lead' }, handwritten(t.lead), words(t.short)),
    sheetOf(t.sections.map((s) => h('section', { class: 'privacy-part' }, glyph(s.icon, 24), h('div', null, h('h2', null, s.title), s.text.map((x) => words(x))))), { cls: 'group' }), words(`${t.of}. ${t.date}.`, 'soft small')))
    .catch((e) => { console.error(e); page.show(words('This text could not be opened.')); });
  return page;
}

// ---- print and share ----
export function printScreen(params, ctx, nav) {
  const page = drawerPage('Print & Share', nav, { corner: 'rosemary', cornerWidth: 60 }), vm = (params.__vm ||= { find: '' }), week = () => ctx.week.value, rows = h('div');
  const planText = () => { const to = Planner.addDays(week(), 6); return M.planText(week(), ctx.repo.mealsFor(week(), to), ctx.repo.notes(week(), to), new Map(ctx.repo.recipes().map((r) => [r.id, r]))); };
  const list = () => {
    const all = ctx.repo.recipes().sort((a, b) => a.title.toLowerCase().localeCompare(b.title.toLowerCase())), q = vm.find.trim(), asked = wordsOf(q), found = all.filter((r) => allIn(searchText(r), asked));
    mount(rows, found.slice(0, q || all.length <= 8 ? 40 : 6).map((r) => h('button', { type: 'button', class: 'pick-row', 'aria-label': `Print or share ${r.title}`, 'data-testid': 'print-pick', onclick: () => shareText(r.title, recipeText(r, null)) }, recipePicture(ctx, r, { cls: 'thumb' }), h('span', { class: 'words' }, h('strong', null, r.title.trim() || 'Untitled recipe')), glyph('Print', 22, 'dim'))), q && !found.length ? words(`No recipe with “${vm.find.trim()}”.`, 'soft') : null);
  };
  const draw = () => {
    const recipes = ctx.repo.recipes(), books = ctx.repo.cookbooks(), pair = (what, title, text) => h('div', { class: 'pair' }, painted('Print', () => shareText(title, text()), { tone: 'paper', icon: 'Print', testid: `print:${what}`, hint: `Print the ${what}` }), painted('Share', () => shareText(title, text()), { tone: 'paper', icon: 'Share', testid: `share:${what}`, hint: `Share the ${what}` }));
    page.show(
      group('To the family', words('Send recipes exactly as they are, with their photos and stories, to anyone who has Touch Recipe on an iPhone or an Android phone. They choose what to keep.'),
        h('div', { class: 'stack' }, painted('Send recipes', () => nav.go(Routes.SEND), { tone: 'green', icon: 'Gift', testid: 'send-recipes' }), painted('Open recipes someone sent', () => openSharedFileFromPicker(ctx), { tone: 'paper', icon: 'Folder', testid: 'open-shared' }))),
      group('On paper, or as a PDF', words('In the panel that opens, choose Print. To keep a PDF, open the preview there and share it.', 'soft small'), recipes.length > 8 ? h('input', { class: 'field', type: 'search', placeholder: 'Which recipe?', 'aria-label': 'Find a recipe to print', 'data-testid': 'print-find', value: vm.find, oninput: (e) => { vm.find = e.target.value; list(); } }) : null, recipes.length ? rows : words('Save a recipe first. Then you can print it here.', 'soft')),
      group('The week’s meals', words(Planner.rangeLabel(week()), 'soft small'), pair('meal plan', 'Meal plan', planText)), group('The grocery list', pair('grocery list', 'Grocery list', () => shoppingText(ctx.repo.shopList().live()))),
      books.length ? group(books.length === 1 ? 'Your family cookbook' : 'Your family cookbooks', books.map((b) => h('p', { class: 'quiet-line' }, glyph('Book', 24), h('strong', null, b.title.trim() || 'Our Family Cookbook'))), words('Kept safe here and in every backup. Cookbooks are put together and printed on an Android phone for now.', 'soft small')) : null);
    list();
  };
  draw(); page.destroy = ctx.repo.subscribe(() => { if (page.el.isConnected && !page.el.contains(document.activeElement)) draw(); }); return page;
}
