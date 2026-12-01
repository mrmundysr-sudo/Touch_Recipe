// Port of ui/screens/ImportScreen.kt: URL, paste/type, scan, file, and the result sheet.
import { h, mount } from '../ui/dom.js';
import { ArtPage } from '../ui/art.js';
import { Routes } from '../ui/nav.js';
import { bigButton, sheet, say, textButton } from '../ui/widgets.js';
import { Severity, Confidence } from '../engine/models.js';
import { ImportFailure } from '../data/importer.js';
import { pickFile } from '../ui/shared.js';
import { recordingEntrySheet } from './recording.js';
import { assistantSheet } from './assistant.js';
import { markupAvailable, photoSource, pdfSource, urlSource, textSource, webSource, browserSource, openMarkup } from './markupsources.js';
import { BrowserNative } from '../data/browser.js';
import { liveImport } from './liveimport.js';

export function importScreen(params, ctx, nav) {
  const vm = (params.__vm ||= { ui: ctx.importSession.draft ? { s: 'done', draft: ctx.importSession.draft } : { s: 'idle' }, last: null, job: null, resultOpen: false });
  let resultSheet = null;
  vm.resultOpen = vm.ui.s !== 'idle';
  const setUi = (u) => { vm.ui = u; if (u.s !== 'idle') vm.resultOpen = true; drawResult(); };

  // If coming back from photo review with markup, start the import
  if (params.startImport) {
    setTimeout(() => start(params.startImport), 0);
    params.startImport = null;
  }

  // With the iPhone's reading bridge every kind of import goes through the same blue-word review; without it (a browser, Android for now)
  // the earlier flows below still work.
  const markup = () => markupAvailable();
  const reviewPhotos = (files) => (markup() ? openMarkup(nav, photoSource(ctx, files)) : nav.go(Routes.PHOTO_REVIEW, { files }));
  function begin(input) {
    if (!markup()) return start(input);
    switch (input.type) {
      case 'url': return openMarkup(nav, urlSource(ctx, input.url));
      case 'text': return openMarkup(nav, textSource(ctx, input.text, { card: input.card }));
      case 'pdf': return openMarkup(nav, pdfSource(ctx, input.file));
      case 'image': return openMarkup(nav, photoSource(ctx, [input.file]));
      case 'file': {
        const name = (input.file.name || '').toLowerCase();
        if (/\.html?$/.test(name) || (input.mime || '').includes('html')) return openMarkup(nav, webSource(ctx, () => ctx.importer.fromFile(input, () => {})));
        if (/\.(txt|md)$/.test(name) || (input.mime || '').startsWith('text/')) return input.file.text().then((t) => openMarkup(nav, textSource(ctx, t)));
        return start(input);
      }
      default: return start(input);
    }
  }
  async function start(input) {
    vm.last = input; if (vm.job) vm.job.cancelled = true; ctx.importSession.clear();
    const job = (vm.job = { cancelled: false });
    setUi({ s: 'working', message: 'Starting…' });
    try {
      let draft = await ctx.importer.import(input, (m) => { if (!job.cancelled) setUi({ s: 'working', message: m }); });
      if (job.cancelled) return;
      if (!draft.recipe.title.trim() && !draft.recipe.ingredients.length && !draft.recipe.directions.length && draft.warnings.some((w) => w.severity === Severity.ERROR)) {
        setUi({ s: 'failed', message: draft.warnings.find((w) => w.severity === Severity.ERROR).message, retryable: input.type === 'url', offline: false, blocked: input.type === 'url' }); return;
      }
      draft = await ctx.importer.withPhotoCandidates(draft, (message) => { if (!job.cancelled) setUi({ s: 'working', message }); });
      ctx.importSession.photos = draft.photos || null;
      const selectedPhoto = draft.photos?.candidates?.find((c) => c.id === draft.photos.selectedId);
      const sourcePhoto = selectedPhoto?.blob || draft.dishPhotoBlob;
      if (sourcePhoto) ctx.importSession.photoFile = await ctx.photos.saveBlob(sourcePhoto);
      if (draft.photos?.selectedId && !ctx.importSession.photoFile) draft = { ...draft, warnings: [...draft.warnings, { field: 'photo', message: "The picture from the source couldn't be saved. You can choose another or add your own.", severity: Severity.WARNING }] };
      ctx.importSession.draft = draft;
      setUi({ s: 'done', draft });
    } catch (e) {
      if (job.cancelled) return;
      console.error('Import failed', e);
      if (e instanceof ImportFailure) setUi({ s: 'failed', message: e.userMessage, retryable: e.retryable, offline: e.offline, blocked: e.blocked });
      else {
        const msg = (e && e.message) ? `Something went wrong: ${e.message}` : 'Something went wrong while importing. Nothing was saved.';
        setUi({ s: 'failed', message: msg, retryable: true, offline: false, blocked: false });
      }
    }
  }
  const cancel = () => { if (vm.job) vm.job.cancelled = true; vm.ui = { s: 'idle' }; vm.resultOpen = false; drawResult(); };
  const dismiss = () => { if (vm.ui.s !== 'done') vm.ui = { s: 'idle' }; };
  const discard = () => { ctx.importSession.clear(); vm.ui = { s: 'idle' }; vm.resultOpen = false; drawResult(); };

  let barRefresh = () => {};
  const art = ArtPage(ctx.art, 'import', { title: 'Import Recipe', prefs: ctx.prefs, onTarget: async (id) => {
    switch (id) {
      case 'back': nav.backOr(Routes.HUB); break;
      case 'url': urlSheet(); break;
      case 'text': textSheet(); break;
      case 'scan': scanSheet(); break;
      case 'file': { const f = await pickFile({ accept: 'application/pdf,image/*,text/plain,text/html,.txt,.html,.htm,.md' }); if (f) begin(f.type === 'application/pdf' || /\.pdf$/i.test(f.name) ? { type: 'pdf', file: f } : f.type.startsWith('image/') ? { type: 'image', file: f } : { type: 'file', file: f, mime: f.type }); break; }
      case 'share': shareHelp(); break;
      case 'browse': if (markup() && new BrowserNative().available) browseForRecipe(); else urlSheet(); break;   // no in-app browser yet (Android, browser): the link sheet
    }
  } });

  const clip = async () => { try { return (await navigator.clipboard.readText()) || ''; } catch { say('Paste access was not allowed. Long-press in the field and choose Paste.'); return ''; } };

  function urlSheet() {
    sheet({ label: 'Paste Recipe URL', content: (close) => {
      const err = h('div', { style: 'color:var(--error);font-size:14px;min-height:1.2em' });
      const url = h('input', { class: 'field', type: 'url', inputmode: 'url', autocapitalize: 'none', autocorrect: 'off', 'data-testid': 'url-field', 'aria-label': 'Recipe web address', placeholder: 'Recipe web address', enterkeyhint: 'go',
        oninput: () => { err.textContent = ''; }, onkeydown: (e) => { if (e.key === 'Enter') go(); } });
      const go = () => { const n = ctx.importer.normalizeUrl(url.value); if (n) { close(false); urlEntry(n); } else err.textContent = "That doesn't look like a web address."; };
      return h('div', { style: 'display:flex;flex-direction:column;gap:10px' }, h('h2', { class: 'sheet-title' }, 'Paste Recipe URL'),
        h('p', { class: 'sheet-note' }, 'Touch Recipe will fetch this one page from the internet and look for the recipe. Nothing else is sent.'), url, err,
        h('div', { class: 'sheet-row' }, bigButton('Paste from clipboard', async () => { url.value = (await clip()).trim(); err.textContent = ''; }, { primary: false }), bigButton('Import', go, { testid: 'url-import' })),
        markup() && new BrowserNative().liveAvailable ? textButton('Skip the check and select the recipe words on the page', () => { const n = ctx.importer.normalizeUrl(url.value); close(false); liveBrowse(n || '', null); })
          : markup() && new BrowserNative().available ? textButton('Open it in the in-app browser and box the recipe', () => { const n = ctx.importer.normalizeUrl(url.value); close(false); browseForRecipe(n || ''); }) : null);
    } });
  }
  function textSheet() {
    sheet({ label: 'Paste or type a recipe', tall: true, content: (close) => {
      const text = h('textarea', { class: 'field', 'data-testid': 'text-field', 'aria-label': 'Recipe text', placeholder: 'Recipe text', style: 'min-height:200px;max-height:320px', oninput: () => { go.disabled = !text.value.trim(); } });
      const go = bigButton('Continue', () => { close(false); const i = ctx.importer.classify(text.value); begin(i.type === 'url' ? { type: 'text', text: text.value } : i); }, { disabled: true, testid: 'text-import' });
      return h('div', { style: 'display:flex;flex-direction:column;gap:10px' }, h('h2', { class: 'sheet-title' }, 'Paste or type a recipe'),
        h('p', { class: 'sheet-note' }, 'Paste a recipe from anywhere, or type one in. Headings such as Ingredients and Directions help; you can fix everything on the next screen.'), text,
        h('div', { class: 'sheet-row' }, bigButton('Paste from clipboard', async () => { text.value = await clip(); go.disabled = !text.value.trim(); }, { primary: false }), go));
    } });
  }
  /**
   * Paste Recipe URL. 1) Look for the page's own recipe data (JSON-LD). 2) Found: the recipe is filled in and opens in Review & Save. 3) Not found: open the
   * real page in the in-app browser and let the person select its words (live). Without the live browser (Android, a desktop browser, an
   * older iPhone build) the earlier link import runs as before.
   */
  async function urlEntry(n) {
    const native = new BrowserNative();
    if (!markup() || !native.liveAvailable) return begin({ type: 'url', url: n });
    vm.last = { type: 'url', url: n }; if (vm.job) vm.job.cancelled = true; ctx.importSession.clear();
    const job = (vm.job = { cancelled: false });
    setUi({ s: 'working', message: 'Looking for recipe data on the page…' });
    let probe;
    try { probe = await ctx.importer.probeUrl(n, (m) => { if (!job.cancelled) setUi({ s: 'working', message: m }); }); }
    catch (e) { if (job.cancelled) return; console.error('Page check failed', e); probe = { structured: false, draft: null }; }
    if (job.cancelled) return;
    vm.ui = { s: 'idle' }; vm.resultOpen = false; drawResult();
    if (probe.structured) return openStructured(probe.draft);
    return liveBrowse(n, probe.draft, job);
  }
  /** The page's own recipe data is almost always right, so there is no word-selection step: the recipe is filled in and Review & Save opens (it can be edited there). */
  async function openStructured(draft) {
    ctx.importSession.clear();
    ctx.importSession.photos = draft.photos || null;
    const selectedPhoto = draft.photos?.candidates?.find((c) => c.id === draft.photos.selectedId);
    const sourcePhoto = selectedPhoto?.blob || draft.dishPhotoBlob;
    if (sourcePhoto) { try { ctx.importSession.photoFile = await ctx.photos.saveBlob(sourcePhoto); } catch { /* the recipe still opens; a picture can be added there */ } }
    ctx.importSession.draft = draft;
    nav.go(Routes.REVIEW, {});
  }
  async function liveBrowse(url, base, job = { cancelled: false }) {
    const ui = { status: (message) => { if (!job.cancelled) setUi({ s: 'working', message }); },
      done: () => { vm.ui = { s: 'idle' }; vm.resultOpen = false; drawResult(); },
      fail: (message) => setUi({ s: 'failed', message, retryable: false, offline: false, blocked: false }) };
    try { await liveImport(ctx, nav, { url, base, ui, job }); }
    catch (e) { console.error('Live page import failed', e); ui.done(); say((e && e.userMessage) || "The page couldn't be opened. Try again, or use Paste or Type Recipe."); }
  }
  /** The in-app browser: find the recipe, drag a box over it, Capture. The boxed pictures open in the blue-word review. */
  async function browseForRecipe(url = '') {
    try { const cap = await new BrowserNative().open(url); if (cap) openMarkup(nav, browserSource(ctx, cap)); }
    catch { say("The browser couldn't be opened."); }
  }
  function scanSheet() {
    sheet({ label: 'Scan a recipe', content: (close) => h('div', { style: 'display:flex;flex-direction:column;gap:10px' }, h('h2', { class: 'sheet-title' }, 'Scan a recipe'),
      h('p', null, "Take a clear, well-lit photo of a cookbook page or recipe card. Touch Recipe reads the text on this device. The photo isn't uploaded anywhere. Handwriting and busy layouts may need corrections."),
      bigButton('Take a photo', async () => { close(false); const f = await pickFile({ accept: 'image/*', capture: 'environment' }); if (f) reviewPhotos([f]); }),
      bigButton('Choose a photo', async () => { close(false); const f = await pickFile({ accept: 'image/*' }); if (f) reviewPhotos([f]); }, { primary: false }),
      bigButton('Choose several pictures', async () => { close(false); const fs = await pickFile({ accept: 'image/*', multiple: true }); if (fs && fs.length) reviewPhotos(fs); }, { primary: false }),
      bigButton('Import a screen recording', () => { close(false); recordingEntrySheet(ctx, nav); }, { primary: false, testid: 'scan-recording' }),
      markup() && new BrowserNative().available ? bigButton('Browse to a recipe page', async () => { close(false); await browseForRecipe(); }, { primary: false, testid: 'scan-browser' }) : null,
      bigButton('Handwritten card? Get help from your own assistant', () => { close(false); assistantSheet({ onText: (text, card) => begin({ type: 'text', text, card }) }); }, { primary: false, testid: 'scan-assistant' }),
      textButton('Type or paste instead', () => { close(false); textSheet(); })) });
  }
  function shareHelp() {
    sheet({ label: 'Share to Touch Recipe', content: (close) => h('div', { style: 'display:flex;flex-direction:column;gap:10px' }, h('h2', { class: 'sheet-title' }, 'Bring a recipe in from anywhere'),
      h('p', null, 'In Safari or any app, tap Share and choose Copy to copy the recipe link (or select and copy the recipe text). Then come back here and use Paste Recipe URL or Paste or Type Recipe: “Paste from clipboard” fills it in for you.'),
      h('p', null, 'Photos and PDFs from your Photos or Files apps work with Scan a Recipe and Import PDF or File.'),
      bigButton('Got it', () => close())) });
  }

  function drawResult() {
    barRefresh();   // the waiting bar follows the import's state
    if (!vm.resultOpen || vm.ui.s === 'idle') { resultSheet?.close(false); resultSheet = null; return; }
    const u = vm.ui;
    const body = (() => {
      if (u.s === 'working') return h('div', { class: 'sheet-col', 'data-testid': 'import-result', 'aria-live': 'polite' }, h('h2', { class: 'sheet-title' }, 'Importing…'),
        h('div', { style: 'height:6px;border-radius:3px;background:var(--surface-var);overflow:hidden' }, h('div', { class: 'indeterminate' })),
        h('p', { 'data-testid': 'import-status' }, u.message), bigButton('Cancel', cancel, { primary: false }));
      if (u.s === 'failed') return h('div', { class: 'sheet-col', 'data-testid': 'import-result', 'aria-live': 'polite' },
        h('h2', { class: 'sheet-title' }, u.offline ? 'You seem to be offline' : u.blocked ? "This page wouldn't open for us" : "We couldn't import that"),
        h('p', { 'data-testid': 'import-error' }, u.message), h('p', { class: 'sheet-note' }, 'Nothing was saved. Your other recipes are untouched.'),
        u.retryable ? bigButton('Try again', () => start(vm.last)) : null,
        bigButton('Paste or type the recipe instead', () => { vm.resultOpen = false; dismiss(); drawResult(); textSheet(); }, { primary: !u.retryable }),
        textButton('Close', () => { vm.resultOpen = false; dismiss(); drawResult(); }));
      const d = u.draft, r = d.recipe;
      return h('div', { class: 'sheet-col', 'data-testid': 'import-result', 'aria-live': 'polite' },
        h('h2', { class: 'sheet-title' }, d.confidence === Confidence.HIGH ? 'We found a recipe' : 'We found some of a recipe'),
        h('div', { style: 'font-family:var(--display);font-size:20px;font-weight:600' }, r.title.trim() || 'Untitled recipe'),
        h('p', { style: 'margin:0' }, `${r.ingredients.filter((i) => !i.header).length} ingredients · ${r.directions.filter((x) => !x.header).length} directions` + (r.servings != null ? ` · serves ${r.servings}` : '')),
        h('p', null, d.confidence === Confidence.HIGH ? "This came from the page's own recipe data, but extraction is never perfect. Please give it a quick check." : d.confidence === Confidence.MEDIUM ? 'Some parts were interpreted automatically. Please check the details before saving.' : 'This was guessed from text or layout, so mistakes are likely. Please check carefully; everything can be edited.'),
        ...d.warnings.filter((w) => w.severity !== Severity.INFO).map((w) => h('p', { style: 'color:var(--error);font-size:14px;margin:2px 0' }, `⚠ ${w.message}`)),
        bigButton('Fix it in Recipe Rescue', () => { vm.resultOpen = false; drawResult(); nav.go(Routes.RESCUE, {}); }, { primary: d.confidence !== Confidence.HIGH, testid: 'result-rescue' }),
        bigButton('Continue to Review', () => { vm.resultOpen = false; drawResult(); nav.go(Routes.REVIEW, {}); }, { primary: d.confidence === Confidence.HIGH, testid: 'result-continue' }),
        textButton('Discard this import', discard));
    })();
    if (resultSheet && resultSheet.body.isConnected) mount(resultSheet.body, body);
    else resultSheet = sheet({ label: 'Import result', tall: true, content: body, onDismiss: () => { vm.resultOpen = false; dismiss(); resultSheet = null; } });
  }
  // one coded bar at the bottom (real text, so it can be read aloud and resized), shown only when there is something to continue:
  // an import still waiting for review, or unfinished recipes saved in Recipe Rescue. It covers the footer sentence while it shows.
  const barMain = h('span', { style: 'font-weight:700' }), barSub = h('span', { style: 'font-size:calc(13px * var(--ts));opacity:.8' });
  const bar = h('button', { type: 'button', 'data-testid': 'waiting-bar', 'aria-live': 'polite',
    style: 'position:absolute;left:50%;transform:translateX(-50%);width:min(86%,520px);min-height:48px;bottom:calc(10px + env(safe-area-inset-bottom));z-index:5;display:none;flex-direction:column;align-items:center;justify-content:center;gap:1px;padding:6px 12px;border-radius:16px;border:2px solid var(--forest);background:#FAF5E6;color:var(--forest);font-family:var(--display);font-size:calc(15px * var(--ts));text-align:center;cursor:pointer',
    onclick: () => { if (ctx.importSession.draft) nav.go(Routes.REVIEW, {}); else nav.go(Routes.UNFINISHED, {}); } }, barMain, barSub);
  art.el.append(bar);
  const barUpdate = async () => {
    const waiting = !!ctx.importSession.draft, n = await ctx.drafts.count();
    const saved = `${n} unfinished recipe${n === 1 ? '' : 's'}`;
    bar.style.display = waiting || n ? 'flex' : 'none';
    barMain.textContent = waiting ? 'Recipe waiting · Continue to Review ›' : `${saved} · Open ›`;
    barSub.textContent = waiting && n ? `${saved} saved` : '';
    barSub.style.display = waiting && n ? '' : 'none';
    bar.setAttribute('aria-label', waiting ? `Recipe waiting. Continue to Review.${n ? ' ' + saved + ' saved.' : ''}` : `${saved}. Open.`);
  };
  barRefresh = barUpdate; barUpdate(); const unBar = ctx.drafts.subscribe(barUpdate);
  if (vm.resultOpen) setTimeout(drawResult, 0);
  art.destroy = () => { resultSheet?.close(false); unBar(); };
  return art;
}
