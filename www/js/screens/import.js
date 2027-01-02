// Bringing a recipe in. The web address comes first, because it works best for most recipes found online; every other way (writing, pasting, a photo,
// a handwritten card, a file, the browser, a screen recording) is one tap away, too. Nothing joins the collection here: what was read is looked over
// first. Port of ui/screens/ImportScreen.kt.
import { h, minutesLabel, mount } from '../ui/dom.js';
import { ArtPage } from '../ui/art.js';
import { Routes } from '../ui/nav.js';
import { dialog, sheet, say } from '../ui/widgets.js';
import { PaperPage, painted, inkLink, actionRow, heading, glyph, count, excerpt } from '../ui/parts.js';
import { recipePicture } from './recipeparts.js';
import { Severity, Confidence, effectiveTotal } from '../engine/models.js';
import { hasWords } from '../engine/editrows.js';
import { sourceIsEmpty } from '../engine/rescue.js';
import { ImportFailure, WEB_WORDS } from '../data/importer.js';
import { NO_ROOM } from '../data/atwork.js';
import { keepWords } from '../data/unsaved.js';
import { pickFile } from '../ui/shared.js';
import { recordingEntrySheet } from './recording.js';
import { assistantSheet } from './assistant.js';
import { markupAvailable, photoSource, pdfSource, textSource, webSource, browserSource, urlSource, openMarkup } from './markupsources.js';
import { BrowserNative } from '../data/browser.js';
import { liveImport } from './liveimport.js';

const FILES = 'application/pdf,image/*,text/plain,text/html,.txt,.html,.htm,.md';
/** The six ways as a list, for very large text: the words on a painted page can't grow. */
const WAYS = [
  ['url', 'Globe', 'Paste a web address', 'The easiest way when it’s on a website: the photo comes along'], ['text', 'Quill', 'Write or paste a recipe', 'Fill in a blank card, or paste words you copied'],
  ['scan', 'Camera', 'Scan a recipe', 'A cookbook page, a clipping or a handwritten card'], ['file', 'Folder', 'Import a PDF or file', 'Something already on this phone'],
  ['browse', 'Search', 'Browse for a recipe', 'Look on the web without leaving the kitchen'], ['share', 'Share', 'Share to Touch Recipe', 'How to send recipes here from other apps'],
];
const NS = 'http://www.w3.org/2000/svg';
const svg = (name, attrs, ...kids) => { const el = document.createElementNS(NS, name); for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v); el.append(...kids); return el; };

/** A slip of paper pinned over the envelope, with an arrow to it. The words are said by the envelope itself. */
function startHere() {
  const words = svg('text', { x: 226, y: 757, 'text-anchor': 'middle', 'font-family': 'var(--hand)', 'font-weight': 600, 'font-size': 38, fill: '#B3321C' }); words.textContent = 'On a website? Start here';
  const slip = svg('rect', { x: 32, y: 719, width: 388, height: 50, rx: 7, fill: 'url(#start-slip)', stroke: '#B99A62', 'stroke-opacity': 0.4 }), ink = { fill: 'none', stroke: '#B3321C', 'stroke-width': 3.6, 'stroke-linecap': 'round', 'stroke-linejoin': 'round' };
  const el = svg('svg', { viewBox: '0 0 841 1870', class: 'start-here', 'aria-hidden': 'true' }, svg('defs', {}, svg('linearGradient', { id: 'start-slip', x1: 0, y1: 0, x2: 0, y2: 1 }, svg('stop', { offset: 0, 'stop-color': '#FFFAEE' }), svg('stop', { offset: 1, 'stop-color': '#F5E8CE' }))),
    svg('g', { transform: 'rotate(-2.6 226 744)' }, slip, words), svg('path', { d: 'M338 770 C352 800 322 830 274 822 M289 811 L274 822 L288 834', ...ink }));
  // the slip is as wide as its words, once the handwriting is there
  document.fonts?.load('600 38px Caveat').then(() => requestAnimationFrame(() => { const w = words.isConnected ? words.getComputedTextLength() + 44 : 0; if (w > 100) { slip.setAttribute('x', 226 - w / 2); slip.setAttribute('width', w); } })).catch(() => {});
  return el;
}

/** The address in words that were copied: alone, or the one inside "Look at this: https://…". */
export function addressIn(importer, text) {
  const t = (text ?? '').trim(); if (!t || t.length > 3000) return null; const m = /https?:\/\/[^\s<>"']+/i.exec(t);
  return m ? importer.normalizeUrl(m[0].replace(/[.,)\]]+$/, '')) : /\s/.test(t) ? null : importer.normalizeUrl(t);
}

export function importScreen(params, ctx, nav) {
  const { importSession: session, editor, drafts, importer } = ctx, big = document.documentElement.dataset.big === '1', native = new BrowserNative();
  const vm = (params.__vm ||= { ui: { s: 'idle' }, last: null, job: null, moved: null });
  let resultSheet = null, alive = true;
  const setUi = (u) => { vm.ui = u; drawResult(); }, idle = () => setUi({ s: 'idle' }), working = (job) => (message) => { if (!job.cancelled) setUi({ s: 'working', message }); };
  const begins = (last) => { vm.last = last; if (vm.job) vm.job.cancelled = true; return (vm.job = { cancelled: false }); };
  const tellMoved = (title) => { if (title) say(`“${title}” is kept under Unfinished recipes.`, { ms: 6000 }); };
  // coming back from the pictures that were put in order, the import starts
  if (params.address) { const a = params.address; params.address = null; setTimeout(() => address(a), 0); }   // copied, and asked for on the kitchen counter
  if (params.startImport) { const input = params.startImport; params.startImport = null; setTimeout(() => start(input), 0); }

  // With the iPhone's reading bridge every kind of import but a web address goes through the same word review; without it (a desktop browser) the
  // direct ways below still work.
  const markup = () => markupAvailable();
  const reviewPhotos = (files) => { vm.last = { type: 'image', files }; return markup() ? openMarkup(nav, photoSource(ctx, files)) : nav.go(Routes.PHOTO_REVIEW, { files }); };
  function begin(input) {
    if (input.type === 'url') return address(input.url);
    if (!markup()) return start(input);
    vm.last = input;
    if (input.type === 'text') return openMarkup(nav, textSource(ctx, input.text, { card: input.card }));
    if (input.type === 'pdf') return openMarkup(nav, pdfSource(ctx, input.file));
    if (input.type === 'image') return openMarkup(nav, photoSource(ctx, [input.file]));
    const name = (input.file?.name || '').toLowerCase();
    if (/\.html?$/.test(name) || (input.mime || '').includes('html')) return openMarkup(nav, webSource(ctx, () => importer.fromFile(input, () => {})));
    if (/\.(txt|md)$/.test(name) || (input.mime || '').startsWith('text/')) return input.file.text().then((t) => openMarkup(nav, textSource(ctx, t)));
    return start(input);
  }
  /** What was read waits here until somebody has looked it over. */
  async function arrives(draft, url = null) { const got = await session.receive(draft, ctx.photos, url); if (!got) { setUi({ s: 'failed', message: NO_ROOM, retryable: false }); return null; } vm.moved = got.moved; return got.draft; }
  async function start(input) {
    const job = begins(input), status = working(job), fail = (message, more = {}) => setUi({ s: 'failed', message, retryable: false, offline: false, blocked: false, wrongAddress: false, ...more }); status('Starting…');
    try {
      let draft = await importer.import(input, status); if (job.cancelled) return;
      const nothing = !hasWords(draft.recipe) && draft.warnings.find((w) => w.severity === Severity.ERROR); if (nothing) return fail(nothing.message, { retryable: input.type === 'url', blocked: input.type === 'url' });
      draft = await importer.withPhotoCandidates(draft, status); if (job.cancelled) return;
      const got = await arrives(draft, input.url); if (got && !job.cancelled) setUi({ s: 'done', draft: got });
    } catch (e) {
      if (job.cancelled) return; if (!(e instanceof ImportFailure)) console.error('Import failed', e);
      if (e instanceof ImportFailure) fail(e.userMessage, { retryable: e.retryable, offline: e.offline, blocked: e.blocked, wrongAddress: e.wrongAddress && input.type === 'url' }); else fail('Something went wrong while importing. Nothing was saved.', { retryable: true });
    }
  }
  /**
   * A web address. The page's own recipe data is almost always right, so a recipe that is complete is filled in and opens to be looked over. A page
   * without it opens in the browser here, where its words can be picked (that needs the live browser; without it, the direct way runs).
   */
  async function address(raw) {
    const url = importer.normalizeUrl(raw) || raw; if (!markup() || !native.liveAvailable) return start({ type: 'url', url });
    const job = begins({ type: 'url', url }), status = working(job); status('Looking for recipe data on the page…'); let probe;
    try { probe = await importer.probeUrl(url, status); } catch (e) { console.error('Page check failed', e); probe = { structured: false, draft: null }; }
    if (job.cancelled) return; const why = probe.failure; if (why?.offline || why?.wrongAddress) return setUi({ s: 'failed', message: why.userMessage, retryable: true, offline: why.offline, wrongAddress: why.wrongAddress });
    if (!probe.structured) { idle(); return liveBrowse(url, probe.draft, job, { readIt: true }); }
    const got = await arrives(probe.draft, url); if (got) lookOver();
  }
  function lookOver() { idle(); nav.go(Routes.REVIEW, {}); tellMoved(vm.moved); vm.moved = null; }
  async function liveBrowse(url, base, job = begins({ type: 'url', url }), ask = {}) {
    const ui = { status: working(job), done: (moved) => { idle(); setTimeout(() => tellMoved(moved), 0); }, fail: (message) => setUi({ s: 'failed', message, retryable: false }), whole: (page) => wholePage(page, job) };
    try { await liveImport(ctx, nav, { url, base, ui, job, ask, native }); }
    catch (e) { console.error('Live page import failed', e); idle(); say((e && e.userMessage) || 'The page couldn’t be opened. Try again, or write or paste the recipe.'); }
  }
  /** "Bring it in" was tapped on a page that is open in the browser here. When its data turns out to be only part of a recipe, the words are picked on the page. */
  async function wholePage({ html, url }, job = begins({ type: 'url', url })) {
    let draft = null; try { draft = await importer.fromPage(html, url, working(job)); } catch (e) { console.error('The open page could not be read', e); }
    if (job.cancelled) return;
    if (draft?.recipe.title.trim() && draft.recipe.ingredients.some((i) => !i.header) && draft.recipe.directions.some((d) => !d.header)) { const got = await arrives(draft, url); if (got) lookOver(); return; }
    idle(); return liveBrowse(url, draft, job, { whole: false, note: 'Only part of the recipe is in the page’s data. Swipe right along its words to pick them.' });
  }
  /** The browser in the app: look for a recipe, then bring in what is on the page. */
  async function browseForRecipe(url = '') {
    try { const cap = await native.open(url); if (cap?.html) await wholePage(cap); else if (cap) openMarkup(nav, browserSource(ctx, cap)); } catch (e) { console.error(e); say('The browser couldn’t be opened.'); }
  }
  /** A card nobody's reader can make out is kept as a picture and stays in view while its words are typed. */
  async function keepCard(files) {
    const job = begins({ type: 'image', files }); working(job)('Keeping the card…');
    try { const draft = await importer.keepPictures(files); if (job.cancelled) return; const got = await arrives(draft); if (got) lookOver(); }
    catch (e) { console.error(e); setUi({ s: 'failed', message: e.userMessage ?? 'That picture could not be kept.', retryable: false }); }
  }
  async function writeBlank() { const moved = await session.makeRoom(); if (session.draft) return say(NO_ROOM, { ms: 7000 }); nav.go(Routes.REVIEW, {}); tellMoved(moved); }

  async function openWay(id) {
    if (id === 'back') return nav.backOr(Routes.HUB);
    if (id === 'url') return urlSheet(); if (id === 'text') return textSheet(); if (id === 'scan') return scanSheet(); if (id === 'share') return shareHelp();
    if (id === 'browse') return markup() && native.available ? browseForRecipe() : urlSheet();   // no browser in the app here: the web address
    const f = await pickFile({ accept: FILES }); if (f) begin(f.type === 'application/pdf' || /\.pdf$/i.test(f.name) ? { type: 'pdf', file: f } : f.type.startsWith('image/') ? { type: 'image', file: f } : { type: 'file', file: f, mime: f.type });
  }

  /** null when iOS did not let us read what was copied. */
  const copied = async () => { try { return (await navigator.clipboard.readText()) || ''; } catch { return null; } };
  const websiteTip = (words, close) => h('button', { type: 'button', class: 'tip', 'data-testid': 'use-address', onclick: () => { close(false); vm.ui.s === 'idle' || idle(); urlSheet(); } }, glyph('Globe', 21), h('span', null, words));

  function urlSheet(start = '') {
    sheet({ label: 'From a website', content: (close) => {
      const err = h('p', { class: 'form-error', role: 'alert', hidden: true }), tell = (t) => { err.textContent = t; err.hidden = !t; }, main = h('div'), more = h('div', { class: 'links' }); let filled = null;
      const url = h('input', { class: 'field', type: 'url', inputmode: 'url', autocapitalize: 'none', autocorrect: 'off', spellcheck: 'false', 'data-testid': 'url-field', placeholder: 'https://', enterkeyhint: 'go', oninput: () => { tell(''); draw(); }, onkeydown: (e) => { if (e.key === 'Enter') go(); } });
      const go = (then = address) => { const n = importer.normalizeUrl(url.value); if (n) { close(false); then(n); } else tell(url.value.trim() ? 'That doesn’t look like a web address.' : 'Paste or type the address of the recipe’s page first.'); };
      // one touch: what was copied is pasted and brought in at once
      const paste = async () => {
        const t = await copied(); if (t === null) return tell('The phone didn’t allow pasting. Hold a finger on the line above and choose Paste.');
        const a = addressIn(importer, t); if (a) { url.value = a; close(false); return address(a); }
        url.value = t.trim().slice(0, 300); draw(); tell(t.trim() ? 'What you copied is not a web address.' : 'Nothing is copied yet. Copy the address in your browser first.');
      };
      const draw = () => {
        const has = !!url.value.trim(); if (has === filled) return; filled = has;
        mount(main, painted(has ? 'Bring in the recipe' : 'Paste and bring it in', () => (has ? go() : paste()), { icon: has ? null : 'Copies', testid: 'url-import', cls: 'wide' }));
        mount(more, has && markup() && native.liveAvailable ? inkLink('Open the page and let me pick the words', () => go((n) => liveBrowse(n, null)), { icon: 'Eye', testid: 'url-browse' }) : null);
      };
      url.value = start; draw();
      return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'From a website'), h('p', { class: 'sheet-note' }, 'The easiest way for a recipe you found online: the ingredients, the steps and the photo come along.'),
        h('label', { class: 'lbl' }, 'Web address of the recipe', url), err, main, more, h('p', { class: 'sheet-note hint-line' }, glyph('Share', 21), h('span', null, 'In Safari: tap Share, then Copy. In other apps, look for “Copy link”. Then come back here.')));
    } });
  }
  function textSheet() {
    const kept = keepWords('import-text', '');
    sheet({ label: 'Write or paste a recipe', tall: true, content: (close) => {
      const text = h('textarea', { class: 'field big', rows: '7', 'data-testid': 'text-field', placeholder: '', oninput: () => { kept.set(text.value); draw(); } }), foot = h('div', { class: 'pair' }); let ready = null;
      const go = () => { const a = addressIn(importer, text.value), i = a && text.value.trim().split(/\s+/).length === 1 ? { type: 'url', url: a } : { type: 'text', text: text.value }; close(false); kept.done(); begin(i); };
      const paste = async () => { const t = await copied(); if (t === null) return say('The phone didn’t allow pasting. Hold a finger on the empty space and choose Paste.'); if (!t.trim()) return say('Nothing is copied yet.'); text.value = [text.value.trimEnd(), t].filter(Boolean).join('\n'); kept.set(text.value); draw(); };
      const draw = () => { const has = !!text.value.trim(); if (has === ready) return; ready = has; mount(foot, painted('Paste', paste, { tone: has ? 'paper' : 'main', icon: 'Copies', testid: 'text-paste' }), painted('Continue', go, { tone: has ? 'main' : 'paper', testid: 'text-import', disabled: !has })); };
      text.value = kept.value; draw();
      const again = kept.continued ? h('div', { class: 'continued' }, h('span', null, 'Here is what you had typed.'), inkLink('Start over', () => { kept.startOver(); text.value = ''; again.remove(); draw(); })) : null;
      return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Write or paste a recipe'), actionRow('Quill', 'Fill in a blank recipe card', 'Title, ingredients and steps, one line at a time', () => { close(false); writeBlank(); }, { testid: 'write-blank', tone: 'warm' }),
        heading('Or paste the words here', { level: 3 }), h('p', { class: 'sheet-note' }, 'Everything at once: title, ingredients, directions. It is sorted for you.'), again, h('label', { class: 'lbl', 'aria-label': 'The words of the recipe' }, text), foot, websiteTip('Is it on a website? Its web address brings in everything, with the photo.', close));
    } });
  }
  function scanSheet() {
    const choose = async (then) => { const files = await pickFile({ accept: 'image/*', multiple: true }); if (files.length) then(files); };
    /** One picture after the other, for the back of a card or the next page of the book. */
    async function shoot(byHand, files = []) {
      const f = await pickFile({ accept: 'image/*', capture: 'environment' }), all = f ? [...files, f] : files, n = all.length; if (!n) return;
      dialog({ title: n === 1 ? (byHand ? 'Got the card' : 'Page 1 taken') : `${n} ${byHand ? 'pictures' : 'pages'} taken`, dismissable: false,
        text: byHand ? 'Is there something on the back, or a second card? You can add it now.' : 'Add another page if the recipe goes on, or read what you have. The pages are read as one recipe, in the order taken.',
        confirm: byHand ? 'Start typing' : n === 1 ? 'Read it' : `Read ${n} pages`, onConfirm: () => (byHand ? keepCard : reviewPhotos)(all), cancel: byHand ? 'Add the back' : 'Add another page', onCancel: () => shoot(byHand, all), other: { label: 'Discard', destructive: true, testid: 'camera-discard', onClick: () => {} } });
    }
    sheet({ label: 'Scan a recipe', content: (close) => {
      const row = (icon, title, detail, act, opts) => actionRow(icon, title, detail, () => { close(false); act(); }, opts);
      return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Scan a recipe'), h('p', { class: 'sheet-note' }, 'Lay the page flat, in good light. The words are read here on your phone, and the picture is kept with the recipe.'), h('div', { class: 'sheet-scroll' },
        row('Camera', 'Take a photo', 'A cookbook page or a clipping', () => shoot(false), { testid: 'scan-camera', tone: 'warm' }), row('Picture', 'Choose photos', 'Several pages can be chosen together', () => choose(reviewPhotos), { testid: 'scan-photos' }),
        row('Quill', 'It’s a handwritten card', 'Keep the card, and type it in yourself', cardSheet, { testid: 'scan-hand' }), row('Play', 'Import a screen recording', 'For a recipe that scrolls by in another app', () => recordingEntrySheet(ctx, nav), { testid: 'scan-recording' }),
        markup() && native.available ? row('Search', 'Browse to a recipe page', 'Draw a box around the recipe on the page', () => browseForRecipe(), { testid: 'scan-browser' }) : null), websiteTip('Is it on a website? Its web address brings in everything, with the photo.', close));
    } });
    function cardSheet() {
      sheet({ label: 'Keep a handwritten card', content: (close) => { const row = (icon, title, detail, act, opts) => actionRow(icon, title, detail, () => { close(false); act(); }, opts);
        return h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'Keep a handwritten card'), h('p', { class: 'sheet-note' }, 'Nothing tries to read it. The card is kept as a picture with the recipe, and stays in view while you type the words.'),
          row('Camera', 'Take a photo of the card', 'Front first; you can add the back', () => shoot(true), { testid: 'card-camera', tone: 'warm' }), row('Picture', 'Choose photos of it', 'Front and back can be chosen together', () => choose(keepCard), { testid: 'card-photos' }),
          row('Help', 'Let your own assistant read it', 'With an AI app you already use; you decide what is sent', () => assistantSheet({ onText: (text, card) => begin({ type: 'text', text, card }) }), { testid: 'scan-assistant' })); } });
    }
  }
  function shareHelp() {
    const line = (n, ...words) => h('div', { class: 'num-line' }, h('span', { class: 'num-seal' }, String(n)), h('p', null, words));
    sheet({ label: 'Share to Touch Recipe', content: (close) => h('div', { class: 'sheet-col' }, h('h2', { class: 'sheet-title' }, 'From another app'), h('p', { class: 'sheet-note' }, 'A recipe in Safari, Pinterest or a message comes here in three taps.'),
      line(1, 'Open the recipe’s page and tap ', h('b', null, 'Share'), '.'), line(2, 'Choose ', h('b', null, 'Copy'), ' or ', h('b', null, 'Copy link'), '.'), line(3, 'Come back and tap ', h('b', null, 'Paste and bring it in'), '.'),
      h('p', { class: 'sheet-note' }, 'A recipe someone sent you as a Touch Recipe file opens here by itself when you tap it. Photos and PDFs come in through Scan a Recipe and Import PDF or File.'),
      painted('Paste a web address', () => { close(false); urlSheet(); }, { icon: 'Globe', cls: 'wide' })) });
  }

  // ---- what came of it ----
  function drawResult() {
    drawWaiting(); const u = vm.ui; if (u.s === 'idle' || !alive) { resultSheet?.close(false); resultSheet = null; return; }
    const last = vm.last ?? {}, pictures = last.type === 'image' ? last.files ?? [last.file] : [], web = last.type === 'url', cancel = () => { if (vm.job) vm.job.cancelled = true; idle(); }, slip = (...kids) => h('div', { class: 'sheet-col', 'data-testid': 'import-result', 'aria-live': 'polite' }, kids);
    const tip = (words) => websiteTip(words, () => {});
    let body;
    if (u.s === 'working') body = slip(h('h2', { class: 'sheet-title' }, 'One moment…'), h('p', { 'data-testid': 'import-status' }, u.message), h('div', { class: 'working-track' }, h('i', { class: 'unsure' })), painted('Cancel', cancel, { tone: 'paper' }));
    else if (u.s === 'failed') body = slip(h('h2', { class: 'sheet-title' }, u.offline ? 'You seem to be offline' : u.blocked ? 'This page wouldn’t open for us' : 'We couldn’t import that'), h('p', { 'data-testid': 'import-error' }, u.message), h('p', { class: 'sheet-note' }, 'Nothing was saved, and your other recipes are untouched.'), h('div', { class: 'stack' },
      u.wrongAddress ? painted('Look at the address', () => { idle(); urlSheet(last.url); }, { icon: 'Pencil', testid: 'result-mend' }) : u.retryable ? painted('Try again', () => (web ? address(last.url) : start(last)), { testid: 'result-retry' }) : null, pictures.length ? painted('Keep the picture and type it in', () => keepCard(pictures), { tone: u.retryable ? 'paper' : 'main', icon: 'Quill', testid: 'result-keep-card' }) : null,
      web && !u.offline && u.message !== WEB_WORDS.noSite && markup() && native.liveAvailable ? painted(u.wrongAddress ? 'Open the website and look for it' : 'Open the page here and pick the recipe’s words', () => { idle(); liveBrowse(last.url, null); }, { tone: 'paper', testid: 'result-open-page' }) : null, painted('Paste or type the recipe instead', () => { idle(); textSheet(); }, { tone: 'paper', testid: 'result-type' })),
      web ? null : tip('Is it on a website? Try its web address.'), inkLink('Close', idle, { cls: 'quiet' }));
    else {
      const d = u.draft, r = d.recipe, found = d.warnings.filter((w) => w.severity !== Severity.INFO), missing = found.some((w) => ['ingredients', 'directions', 'title'].includes(w.field)) || (d.unplaced ?? []).length > 0, high = d.confidence === Confidence.HIGH;
      const facts = [count(r.ingredients.filter((i) => !i.header).length, 'ingredient'), count(r.directions.filter((x) => !x.header).length, 'step'), minutesLabel(effectiveTotal(r)), r.servings == null ? null : `serves ${r.servings}`].filter(Boolean).join(' · ');
      body = slip(h('div', { class: 'sheet-scroll' }, h('h2', { class: 'sheet-title', 'data-testid': 'result-headline' }, missing ? 'This import may be incomplete' : high ? 'We found a recipe' : 'We found some of a recipe'),
        h('div', { class: 'torn kept-row', style: 'display:flex' }, recipePicture(ctx, { ...r, photo: session.photoFile ?? r.photo ?? null }, { cls: 'thumb' }), h('span', { class: 'words' }, h('strong', null, r.title.trim() || 'Untitled recipe'), h('small', null, facts))),
        h('p', { class: 'soft' }, high ? 'It came from the page’s own recipe data. Please give it a quick look all the same.' : d.confidence === Confidence.MEDIUM ? 'Some parts were read by the app. Please check them before you save.' : 'This was read from loose words, so mistakes are likely. Everything can be corrected.'),
        found.map((w) => h('p', { class: 'to-look' }, glyph('Warn', 20), h('span', null, w.message)))),
      h('div', { class: 'stack' }, painted('Look it over and save', lookOver, { icon: 'Check', testid: 'result-continue' }), painted('Compare with the original', () => { idle(); nav.go(Routes.RESCUE, {}); }, { tone: 'paper', icon: 'Copies', testid: 'result-rescue' })),
      h('div', { class: 'links' }, inkLink('Save for later', async () => { if (await session.setAside()) { idle(); say('Kept in Unfinished recipes'); } else say(NO_ROOM); }, { testid: 'result-later' }), inkLink('Discard', () => { session.clear(); idle(); }, { cls: 'quiet', testid: 'result-discard' })),
      !web && (missing || d.confidence === Confidence.LOW) ? tip('Is it on a website? Its web address reads better.') : null);
    }
    if (resultSheet && resultSheet.body.isConnected) mount(resultSheet.body, body);
    else resultSheet = sheet({ label: 'Your import', tall: false, content: body, onDismiss: () => { resultSheet = null; if (vm.ui.s === 'working') { if (vm.job) vm.job.cancelled = true; } vm.ui = { s: 'idle' }; drawWaiting(); } });
  }

  // ---- a web address copied a moment ago comes first; used or put away, it makes room for what is still to be finished ----
  const offer = h('div', { class: 'waiting torn', 'data-testid': 'copied-bar', hidden: true }); let copy = null;
  async function lookForCopy() { const n = await native.copiedLink(); if (!alive) return; copy = n !== null && n !== ctx.prefs.copiedSeen ? n : null; drawWaiting(); }
  const used = () => { if (copy !== null) ctx.prefs.copiedSeen = copy; copy = null; drawWaiting(); };
  async function bringCopied() {
    if (vm.ui.s === 'working') return; const t = await copied(); if (t === null) return say('The phone didn’t allow pasting. You can paste the address yourself.', { action: 'Paste it', onAction: () => urlSheet() });
    const a = addressIn(importer, t); used(); idle(); if (a) address(a); else urlSheet(t.trim().slice(0, 300));
  }
  mount(offer, h('button', { type: 'button', class: 'waiting-main', 'data-testid': 'copied-go', onclick: bringCopied }, glyph('Globe', 25), h('span', { class: 'words' }, h('small', { class: 'hand' }, 'You copied a web address'), h('strong', null, 'Bring in its recipe?')), glyph('Chevron', 21, 'dim')),
    h('button', { type: 'button', class: 'waiting-away', 'aria-label': 'Don’t offer this address', 'data-testid': 'copied-away', onclick: used }, glyph('Close', 20)));
  const back = () => { if (!document.hidden) lookForCopy(); }; document.addEventListener('visibilitychange', back); lookForCopy();

  // ---- what still waits: one thing opens by itself, with several the page that lists them all is the honest place to land ----
  const waiting = h('button', { type: 'button', class: 'waiting torn', 'data-testid': 'waiting-bar', hidden: true }); let turn = 0;
  async function drawWaiting() {
    const mine = ++turn, kept = await drafts.count(); if (mine !== turn || !alive) return;
    offer.hidden = copy === null || vm.ui.s === 'done'; if (!offer.hidden) { waiting.hidden = true; return; }
    const e = editor.open, o = e && (hasWords(e.recipe) || !sourceIsEmpty(e.source)) ? e : null, a = session.draft && !editor.isOf(session.draft) ? session.draft : null, others = kept + (a && o ? 1 : 0), more = others ? `${others} more waiting` : '';
    const list = () => nav.go(Routes.UNFINISHED), show = (icon, small, title, note, act) => { waiting.hidden = false; waiting.onclick = () => { if (vm.ui.s === 'working') return; idle(); act(); }; waiting.setAttribute('aria-label', [small, title, note].filter(Boolean).join('. ')); mount(waiting, glyph(icon, 25), h('span', { class: 'words' }, h('small', { class: 'hand' }, small), excerpt(title, '', { tag: 'strong' }), note ? h('small', { class: 'soft' }, note) : null), glyph('Chevron', 21, 'dim')); };
    if (vm.ui.s === 'done') waiting.hidden = true;
    else if (a) show('Note', 'Just brought in', a.recipe.title.trim() || 'A new recipe', more || 'look it over', others ? list : () => nav.go(Routes.REVIEW, {}));
    else if (o) show('Pencil', 'Still being written', o.recipe.title.trim() || 'A new recipe', more, others ? list : () => nav.go(Routes.REVIEW, o.editId ? { edit: o.editId } : {}));
    else if (kept) show('Folder', 'To finish', count(kept, 'unfinished recipe'), '', list); else waiting.hidden = true;
  }

  // ---- the page: the painted kitchen table, or a list when the text is very large ----
  let page;
  if (big) { page = PaperPage({ title: 'Import Recipe', corner: 'lemon_corner', cornerWidth: 120, testid: 'import', slot: 'page_06', onBack: () => openWay('back') }); page.show(offer, waiting, WAYS.map(([id, icon, title, detail]) => { const row = actionRow(icon, title, detail, () => openWay(id), { testid: `art:${id}`, tone: id === 'url' ? 'warm' : '' }); row.dataset.art = id; return row; })); }
  else { page = ArtPage(ctx.art, 'import', { title: 'Import Recipe', safe: [0.008, 0.972], prefs: ctx.prefs, onTarget: openWay, describe: (t) => (t.id === 'url' ? `${t.label}. The easiest way when the recipe is on a website` : null) }); page.dress.append(startHere()); for (const x of [offer, waiting]) { x.classList.add('over-art'); page.el.append(x); } }
  drawWaiting(); const un = drafts.subscribe(drawWaiting);
  page.destroy = () => { alive = false; turn++; un(); document.removeEventListener('visibilitychange', back); resultSheet?.close(false); resultSheet = null; };
  return page;
}
