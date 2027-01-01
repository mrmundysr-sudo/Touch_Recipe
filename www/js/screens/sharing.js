// Touch Recipe to Touch Recipe (docs/SHARE_APP_TO_APP_PLAN.md). Sending: choose, look at the parcel, one file through the share sheet. Receiving: who it is
// from, their words, and a clear choice for every recipe. Nothing is saved until the person taps the button. Port of ui/screens/SharingUi.kt.
import { allIn, wordsOf } from '../engine/searchwords.js';
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, handwritten, sheetOf, paperBox, glyph, count } from '../ui/parts.js';
import { sheet, dialog, say, undoable, chip } from '../ui/widgets.js';
import { pickFile } from '../ui/shared.js';
import { recipePicture, recipeGlance, photoPrint, emptyPage } from './recipeparts.js';
import { sizeText } from './backup.js';
import { BackupException, blobOf, notRead } from '../data/backup.js';
import { fetchFile } from '../data/files.js';
import { makeShare, parseShare, importShared, classify, untouchedIn, weigh, SHARE_EXT } from '../data/share.js';
import { plugin } from '../data/native.js';
import { familyIsEmpty, searchText } from '../engine/models.js';
import { fromLine } from '../engine/heritage.js';

const msgOf = (e) => (e instanceof BackupException ? e.message : 'That didn’t work. Nothing was changed.');
const env = (ctx) => ({ repo: ctx.repo, photos: ctx.photos, drafts: ctx.drafts, appVersion: ctx.appInfo?.version ?? '' });
const byTitle = (a, b) => a.title.trim().toLowerCase().localeCompare(b.title.trim().toLowerCase());
const field = (label, value, onInput, { testid, hint = '', lines = 1 } = {}) => { const i = h(lines > 1 ? 'textarea' : 'input', { class: 'field' + (lines > 1 ? ' big' : ''), type: lines > 1 ? null : 'text', rows: lines > 1 ? String(lines) : null, placeholder: hint, 'data-testid': testid, autocapitalize: 'sentences', oninput: (e) => onInput(e.target.value) }); i.value = value; return h('label', { class: 'lbl' }, label, i); };

/** `ids` chosen before (one recipe from its page) go straight to the parcel; otherwise the recipes are chosen first. */
export function sendScreen(params, ctx, nav) {
  const vm = (params.__vm ||= { chosen: [...(params.ids ?? [])], choosing: !(params.ids ?? []).length, only: '', find: '', words: '', story: true }), { repo, prefs } = ctx;
  const page = PaperPage({ title: 'Send recipes', corner: 'thyme', cornerWidth: 58, testid: 'send', onBack: () => { if (!vm.choosing && !(params.ids ?? []).length) { vm.choosing = true; draw(); } else nav.backOr(Routes.HUB); } });
  let busy = false;
  const draw = () => (vm.choosing ? choosing() : parcel());

  function choosing() {
    page.setTitle('Send recipes'); page.body.scrollTop = 0;
    const all = repo.recipes().sort(byTitle), rows = h('div'), chips = h('div', { class: 'chips', style: 'margin:10px 0' }); vm.chosen = vm.chosen.filter((id) => repo.recipe(id));
    if (!all.length) { page.setBar(); page.show(emptyPage('Nothing to send yet', 'Save a recipe first. Then you can send it to anyone in the family who has Touch Recipe.')); return; }
    const family = all.some((r) => !familyIsEmpty(r.family)), hearts = all.some((r) => r.favorite);
    const list = () => {
      const asked = wordsOf(vm.find), shown = all.filter((r) => (vm.only !== 'family' || !familyIsEmpty(r.family)) && (vm.only !== 'hearts' || r.favorite) && allIn(searchText(r), asked)), every = shown.length > 0 && shown.every((r) => vm.chosen.includes(r.id));
      const pick = (id) => { vm.chosen = vm.chosen.includes(id) ? vm.chosen.filter((x) => x !== id) : [...vm.chosen, id]; };
      mount(chips, family || hearts ? chip('All', !vm.only, () => { vm.only = ''; list(); }) : null, family ? chip('Family recipes', vm.only === 'family', () => { vm.only = 'family'; list(); }, { 'data-testid': 'send-family' }) : null, hearts ? chip('Favorites', vm.only === 'hearts', () => { vm.only = 'hearts'; list(); }) : null,
        inkLink(every ? 'Choose none of these' : `Choose all ${shown.length}`, () => { const ids = shown.map((r) => r.id); vm.chosen = every ? vm.chosen.filter((x) => !ids.includes(x)) : [...new Set([...vm.chosen, ...ids])]; list(); }, { testid: 'send-all' }));
      mount(rows, shown.length ? shown.map((r) => { const row = h('button', { type: 'button', class: 'pick-row', role: 'checkbox', 'aria-checked': String(vm.chosen.includes(r.id)), 'data-testid': 'send-row' }, paperBox(vm.chosen.includes(r.id)), recipePicture(ctx, r, { cls: 'thumb' }), h('span', { class: 'words' }, h('strong', null, r.title.trim() || 'Untitled recipe'), fromLine(r.family) ? handwritten(fromLine(r.family), { tag: 'span' }) : null));
        row.addEventListener('click', () => { pick(r.id); const on = vm.chosen.includes(r.id); row.setAttribute('aria-checked', String(on)); row.firstElementChild.classList.toggle('on', on); bar(); }); return row; }) : h('p', { class: 'soft' }, 'No recipe here matches that.')); bar();
    };
    const bar = () => page.setBar(painted(vm.chosen.length ? `Next: ${count(vm.chosen.length, 'recipe')}` : 'Choose recipes', () => { vm.choosing = false; draw(); }, { disabled: !vm.chosen.length, testid: 'send-next', icon: vm.chosen.length ? 'Forward' : null }));
    page.show(h('p', { class: 'soft small beside-corner' }, 'They arrive just as they are here, with their photos and stories. Yours stay as they are.'), all.length > 12 ? field('Title, ingredient, person…', vm.find, (x) => { vm.find = x; list(); }, { testid: 'send-find' }) : null, chips, rows); list();
  }

  /** The parcel: what is inside, who it is from, a few words, and one button. */
  async function parcel() {
    const recipes = vm.chosen.map((id) => repo.recipe(id)).filter(Boolean); if (!recipes.length) { vm.choosing = true; choosing(); return; }
    page.setTitle(recipes.length === 1 ? 'Send this recipe' : `Send ${recipes.length} recipes`); page.body.scrollTop = 0;
    const note = h('p', { class: 'said', 'aria-live': 'polite', 'data-testid': 'send-status', hidden: true }), inside = h('div'), weight = h('p', { class: 'soft small' }), ids = recipes.map((r) => r.id);
    const tellSize = async () => { const w = await weigh(env(ctx), ids, vm.story); if (!page.el.isConnected) return; weight.textContent = w.pictures ? `${count(w.pictures, 'picture')}, about ${sizeText(w.bytes)}.${w.bytes > 18e6 ? ' E-mail often refuses files that big; AirDrop and iCloud Drive don’t.' : ''}` : ''; };
    const tell = (t, bad = false) => { note.hidden = !t; note.textContent = t ?? ''; note.className = bad ? 'form-error' : 'said'; };
    async function send() {
      if (busy) return; busy = true; buttons(); tell(null); prefs.senderName = from.trim();
      try { const s = await makeShare(env(ctx), ids, { story: vm.story, from: from.trim(), message: vm.words.trim(), onProgress: (n, total) => { if (total > 3) tell(`Packing picture ${Math.min(n + 1, total)} of ${total}…`); } });
        if (await s.file.share('Send recipes')) tell('Sent it? You can send it to someone else too.'); else { await s.file.discard(); tell(null); } }
      catch (e) { console.error(e); tell(msgOf(e), true); }
      busy = false; buttons();
    }
    const buttons = () => page.setBar(painted(busy ? 'Packing…' : 'Send', send, { icon: 'Share', disabled: busy, testid: 'send-go' }));
    let from = prefs.senderName; const pictured = recipes.filter((r) => r.photo).slice(0, 3), w = await weigh(env(ctx), ids, true);
    const about = [w.stories ? count(w.stories, 'family story', 'family stories') : null, w.cards ? count(w.cards, 'handwritten or printed card') : null].filter(Boolean).join(' and ');
    const story = () => mount(inside, about ? h('label', { class: 'switch-row' }, h('div', { class: 'grow' }, h('strong', null, 'Include the family’s stories, photos and cards'), h('small', null, vm.story ? about : 'Only the recipes and their main photos go.')), h('input', { class: 'switch', type: 'checkbox', role: 'switch', checked: vm.story, 'data-testid': 'send-story', 'aria-label': 'Include the family’s stories, photos and cards', onchange: (e) => { vm.story = e.target.checked; story(); tellSize(); } })) : null);
    story(); buttons();
    page.show(note, sheetOf([pictured.length ? h('div', { class: 'prints n' + pictured.length }, pictured.map((r, i) => photoPrint(ctx, r.photo, { turn: i % 2 ? 'right' : 'left', alt: `Photo of ${r.title}` }))) : null, recipes.slice(0, 4).map((r) => h('h3', { class: 'parcel-title' }, r.title.trim() || 'Untitled recipe')), recipes.length > 4 ? h('p', { class: 'soft' }, `and ${recipes.length - 4} more`) : null,
      inkLink('Change what’s in it', () => { vm.choosing = true; choosing(); }, { icon: 'Pencil', testid: 'send-change' })]), field('From', from, (x) => { from = x.slice(0, 60); }, { testid: 'send-from', hint: 'Mom' }), field('A few words to go with it (if you like)', vm.words, (x) => { vm.words = x.slice(0, 600); }, { testid: 'send-words', hint: 'Dad’s favorite on Sundays.', lines: 2 }), inside, weight,
      h('p', { class: 'soft small quiet-line' }, glyph('Lock', 20), h('span', null, 'The file goes only to the person you send it to. They need Touch Recipe, on iPhone or Android, and choose what to add.')));
    tellSize();
  }
  draw(); return page;
}

const CHOICES = [['skip', 'Skip'], ['copy', 'Keep both'], ['replace', 'Replace mine']];
/** What someone sent. */
export function receiveScreen(params, ctx, nav) {
  const parsed = ctx.pending.share, { repo } = ctx, urls = new Map();
  const close = () => { urls.forEach((u) => URL.revokeObjectURL(u)); urls.clear(); };
  const notNow = () => { ctx.pending.share = null; nav.backOr(Routes.HUB); say('Nothing was added. Open the file again whenever you like.'); };
  const page = PaperPage({ title: parsed?.from ? `From ${parsed.from}` : 'Shared recipes', corner: 'thyme', cornerWidth: 58, testid: 'receive', onBack: () => (ctx.pending.share ? notNow() : nav.backOr(Routes.HUB)) });
  page.destroy = close;
  if (!parsed) { page.show(emptyPage('Nothing waiting here', 'When someone sends you recipes, open the file from their message and they appear here.')); return page; }
  const rows = classify(parsed.recipes, repo.recipes(), untouchedIn(repo)), choice = new Map(rows.map((r) => [r.recipe.id, r.suggested])), differ = rows.filter((r) => r.state === 'CHANGED' || r.state === 'ALIKE');
  const picture = (name, cls) => { const box = h('span', { class: `photo ${cls}` }), entry = parsed.photos.get(name); (async () => { if (!urls.has(name)) urls.set(name, URL.createObjectURL(await blobOf(name, entry))); box.append(h('img', { src: urls.get(name), alt: '', draggable: 'false' })); })().catch(() => {}); return box; };
  const shown = (r, cls) => (r.photo && parsed.photos.has(r.photo) ? picture(r.photo, cls) : null);
  const look = (r) => sheet({ label: r.title, tall: true, content: () => h('div', { class: 'sheet-scroll' }, h('h2', { class: 'sheet-title' }, r.title.trim() || 'Untitled recipe'), recipeGlance(ctx, { ...r, photo: null }, { picture: shown(r, 'glance-photo') })) });
  let adding = false, problem = null;
  const about = ({ state, suggested, recipe }) => (state === 'NEW' ? `New to you${parsed.hasCard(recipe.id) ? ', with the original card' : ''}` : state === 'SAME' ? 'You already have this recipe, just the same' : state === 'ALIKE' ? 'You have another recipe with this name' : suggested === 'replace' ? 'A newer version of a recipe you were sent. You haven’t changed yours.' : 'You already have this recipe, and it’s different');

  async function add() {
    adding = true; problem = null; draw();
    try {
      const r = await importShared(env(ctx), parsed, choice); ctx.pending.share = null;
      const bits = [r.added - r.copied ? `${r.added - r.copied} added` : null, r.copied ? `${r.copied} kept beside yours` : null, r.replaced ? `${r.replaced} replaced` : null].filter(Boolean).join(', ') + (r.cardsLost ? '. There was no room for the original card.' : '');
      if (rows.length === 1 && r.ids.length === 1) nav.go(Routes.DETAIL, { id: r.ids[0] }, { replace: true }); else nav.go(Routes.COLLECTION, {}, { replace: true });
      undoable(bits, () => r.undo());
    } catch (e) { console.error(e); adding = false; problem = msgOf(e); draw(); }
  }
  function row(x) {
    const r = x.recipe, id = r.id, title = r.title.trim() || 'Untitled recipe', now = choice.get(id), fresh = x.state === 'NEW';
    return h('div', { class: 'torn', 'data-testid': fresh ? 'receive-new' : 'receive-dup' }, h('div', { class: 'received' }, fresh ? h('button', { type: 'button', class: 'box-button', role: 'checkbox', 'aria-checked': String(now !== 'skip'), 'aria-label': `Add ${title}`, 'data-testid': 'receive-pick', onclick: () => { choice.set(id, now === 'skip' ? 'add' : 'skip'); draw(); } }, paperBox(now !== 'skip')) : null,
      h('button', { type: 'button', class: 'kept-row', 'aria-label': `Look at ${title}`, onclick: () => look(r) }, shown(r, 'thumb') ?? recipePicture(ctx, { ...r, photo: null }, { cls: 'thumb' }), h('span', { class: 'words' }, h('strong', null, title), fromLine(r.family) ? handwritten(fromLine(r.family), { tag: 'span' }) : null, h('small', { class: 'soft' }, about(x))))),
      differ.includes(x) ? [h('div', { class: 'differences' }, x.differences.slice(0, 4).map((d) => h('span', { class: 'kept-what' }, `• ${d}`))), h('div', { class: 'chips', role: 'radiogroup', 'aria-label': `What to do with ${title}` }, CHOICES.map(([k, l]) => chip(l, now === k, () => { choice.set(id, k); draw(); }, { 'data-testid': `dup-${k}`, role: 'radio', 'aria-checked': String(now === k) }))),
        now === 'replace' ? h('p', { class: 'soft small' }, 'Your own memories and photos stay, and your version is kept under Earlier versions.') : null] : null);
  }
  function draw() {
    const fresh = rows.filter((x) => x.state === 'NEW' && choice.get(x.recipe.id) !== 'skip').length + differ.filter((x) => choice.get(x.recipe.id) === 'copy').length, swapped = differ.filter((x) => choice.get(x.recipe.id) === 'replace').length, some = (s) => rows.filter((x) => x.state === s).length;
    page.setBar(painted(fresh + swapped ? 'Not now' : 'Close', notNow, { tone: 'paper', disabled: adding, testid: 'receive-close' }), fresh + swapped ? painted(adding ? 'Adding…' : [fresh ? `Add ${count(fresh, 'recipe')}` : null, swapped ? `${fresh ? 'replace' : 'Replace'} ${swapped}` : null].filter(Boolean).join(', '), add, { icon: 'Check', disabled: adding, testid: 'receive-add', cls: 'wider' }) : null);
    page.show(parsed.message ? sheetOf([handwritten(`“${parsed.message}”`), parsed.from ? h('div', { class: 'hand signed' }, `— ${parsed.from}`) : null], { cls: 'tilted', testid: 'receive-message' }) : null, parsed.book ? h('p', { class: 'quiet-line' }, glyph('Book', 24), h('span', null, `The cookbook “${parsed.book.title.trim() || 'Family cookbook'}” comes with these recipes.`)) : null,
      h('p', { class: 'soft small', 'data-testid': 'receive-summary' }, [some('NEW') ? `${some('NEW')} new` : null, differ.length ? `${differ.length} different from yours` : null, some('SAME') ? `${some('SAME')} you already have` : null].filter(Boolean).join(', ') + (fresh + swapped ? '. Nothing is changed until you tap the button.' : '. Nothing will be added or changed.')),
      parsed.missing ? h('p', { class: 'form-error' }, `${count(parsed.missing, 'picture')} did not come through.${parsed.unread ? '' : ' The recipes are complete.'}`) : null, parsed.unread ? h('p', { class: 'form-error', 'data-testid': 'receive-unread' }, notRead(parsed.unread)) : null, problem ? h('p', { class: 'form-error', role: 'alert' }, problem) : null,
      differ.length > 1 ? h('div', { class: 'links' }, h('span', { class: 'small', style: 'align-self:center' }, `For all ${differ.length} you have already:`), CHOICES.map(([k, l]) => inkLink(l, () => { differ.forEach((x) => choice.set(x.recipe.id, k)); draw(); }, { testid: `receive-all:${k}` }))) : null, rows.map(row));
  }
  draw(); return page;
}

/** Opens a received file: a few recipes go to their own page, the whole kitchen of another phone to the Backup page. A file that cannot be used is explained. */
export async function receiveFile(ctx, source) {
  const { nav, pending } = ctx;
  try {
    const parsed = await parseShare(source);
    if (parsed.backup) { pending.backup = source; if (nav.current?.name === Routes.BACKUP) document.querySelector('[data-testid="utility:Backup & Export"]')?.dispatchEvent(new CustomEvent('backup-arrived')); else nav.go(Routes.BACKUP); return true; }
    pending.share = parsed; nav.go(Routes.RECEIVE, {}, nav.current?.name === Routes.RECEIVE ? { replace: true } : {}); return true;
  } catch (e) { if (!(e instanceof BackupException)) console.error(e); dialog({ title: 'This file can’t be opened', text: msgOf(e), confirm: 'OK', noCancel: true }); return false; }
}
/** "Open a shared recipe file" from inside the app. */
export async function openSharedFileFromPicker(ctx) { const f = await pickFile({ accept: `.${SHARE_EXT},.zip,application/octet-stream` }); if (f) await receiveFile(ctx, f); }

/** Files opened from Messages, AirDrop or Files arrive as an address from the system, also when the app was started by one. */
export function listenForOpenedFiles(ctx) {
  const app = plugin('App'); if (!app?.addListener) return; let last = null;
  const open = async ({ url } = {}) => {
    if (!url || url === last || !/\.touchrecipe(\?|$)/i.test(url)) return; last = url; setTimeout(() => { last = null; }, 3000);
    let blob; try { blob = await fetchFile(url); } catch (e) { console.error(e); say('That file couldn’t be opened. Nothing was changed.', { ms: 6500 }); return; }
    for (let i = 0; i < 40 && (!ctx.nav?.current || ctx.nav.current.name === Routes.SPLASH); i++) await new Promise((r) => setTimeout(r, 250));   // the kitchen first
    await receiveFile(ctx, blob);
  };
  app.addListener('appUrlOpen', open); app.getLaunchUrl?.().then((x) => x && open(x)).catch(() => {});
}
