// App boot: storage, preferences, theme, art manifest, routes.
import { h, mount } from './ui/dom.js';
import { ArtLoader } from './ui/art.js';
import { Nav, Routes } from './ui/nav.js';
import { initSnack, initOverlays, say } from './ui/widgets.js';
import { Repository } from './data/repo.js';
import { IdbBackend } from './data/idb.js';
import { PhotoStore } from './data/photos.js';
import { DraftStore } from './data/drafts.js';
import { Prefs, TextSize } from './data/prefs.js';
import * as Planner from './engine/planner.js';
import { splashScreen, hubScreen, drawerScreen } from './screens/hub.js';
import { collectionScreen } from './screens/collection.js';
import { detailScreen } from './screens/detail.js';

export const routes = {
  [Routes.SPLASH]: splashScreen, [Routes.HUB]: hubScreen, [Routes.DRAWER]: drawerScreen,
  [Routes.COLLECTION]: collectionScreen, [Routes.DETAIL]: detailScreen,
};
const LATE = {
  [Routes.COOK]: ['cook', 'cookScreen'], [Routes.IMPORT]: ['import', 'importScreen'], [Routes.REVIEW]: ['review', 'reviewScreen'], [Routes.PLANNER]: ['planner', 'plannerScreen'], [Routes.GROCERY]: ['grocery', 'groceryScreen'],
  [Routes.RESCUE]: ['rescue', 'rescueScreen'], [Routes.UNFINISHED]: ['unfinished', 'unfinishedScreen'], [Routes.ORIGINAL]: ['unfinished', 'originalScreen'], [Routes.PHOTO_REVIEW]: ['photoreview', 'photoReviewScreen'], [Routes.COUPONS]: ['coupons', 'couponsScreen'], [Routes.RECORDING]: ['recording', 'recordingScreen'],
  [Routes.PRIVACY]: ['utility', 'privacyScreen'], [Routes.SETTINGS]: ['utility', 'settingsScreen'], [Routes.CATEGORIES]: ['utility', 'categoriesScreen'], [Routes.THEMES]: ['utility', 'themesScreen'], [Routes.HELP]: ['utility', 'helpScreen'], [Routes.PRINT]: ['utility', 'printScreen'], [Routes.LICENSES]: ['utility', 'aboutScreen'],
  [Routes.BACKUP]: ['backup', 'backupScreen'], [Routes.TOOLS]: ['tools', 'toolsScreen'], [Routes.FAMILY]: ['family', 'familyScreen'], [Routes.VERSIONS]: ['keeping', 'versionsScreen'], [Routes.DELETED]: ['keeping', 'deletedScreen'], [Routes.SEND]: ['sharing', 'sendScreen'], [Routes.RECEIVE]: ['sharing', 'receiveScreen'],
};
/** The pages behind the kitchen. One that can't be loaded never keeps the others from working. */
export async function registerLateRoutes() {
  const files = [...new Set(Object.values(LATE).map(([f]) => f))], mods = new Map(await Promise.all(files.map(async (f) => [f, await import(`./screens/${f}.js`).catch((e) => { console.error(f, e); return {}; })])));
  for (const [route, [f, name]] of Object.entries(LATE)) { const screen = mods.get(f)[name]; if (screen) routes[route] = screen; else console.error('no page', route); }
}

/** How much larger than usual the text of the whole iPhone is set (Settings, Display & Brightness, Text Size): its body text is 17 there. */
function phoneTextScale() {
  if (!globalThis.CSS?.supports?.('font', '-apple-system-body') || !document.body) return 1;
  const probe = document.createElement('span'); probe.style.cssText = 'font:-apple-system-body;position:absolute;visibility:hidden'; probe.textContent = 'A';
  document.body.append(probe); const px = parseFloat(getComputedStyle(probe).fontSize); probe.remove();
  return px > 0 ? Math.min(1.6, Math.max(1, px / 17)) : 1;
}
let letters = 0;
function applyTheme(prefs) {
  const root = document.documentElement;
  const mq = matchMedia('(prefers-color-scheme: dark)');
  const t = prefs.theme;
  root.dataset.theme = t === 'SYSTEM' ? (mq.matches ? 'dark' : 'light') : t.toLowerCase();
  // the app's own text size on top of the one chosen for the whole iPhone; painted pages have fixed room for their words
  const size = Math.min(1.7, TextSize[prefs.textSize].scale * phoneTextScale());
  root.style.setProperty('--ts', String(size)); root.style.setProperty('--ts-art', String(Math.min(1.4, size)));
  root.dataset.big = size > 1.3 ? '1' : '0';
  applyPaper(root, root.dataset.theme);
  const reduced = prefs.motion === 'REDUCED' || matchMedia('(prefers-reduced-motion: reduce)').matches;
  root.dataset.reduced = reduced ? '1' : '0';
  if (size !== letters) { letters = size; wordsAgain(); }
}

import { ImportService } from './data/importer.js';
import { applyPaper } from './ui/paper.js';
import { plugin } from './data/native.js';
import { SecondCopy } from './data/secondcopy.js';
import { SafetyCopies } from './data/copies.js';
import { Housekeeping } from './data/housekeeping.js';
import { EditorStore, ImportSession } from './data/atwork.js';
import { openLibrary, watchSaving } from './data/safekeeping.js';
import { leaveOutSecondTaps } from './ui/secondtap.js';
import { keepWordsWhole, wordsAgain } from './ui/wholewords.js';
import { BrowserNative } from './data/browser.js';
export async function boot({ backend = new IdbBackend(), storage = globalThis.localStorage } = {}) {
  const prefs = new Prefs(storage);
  applyTheme(prefs);
  prefs.subscribe(() => applyTheme(prefs));
  matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => applyTheme(prefs));
  document.addEventListener('visibilitychange', () => { if (!document.hidden) applyTheme(prefs); });   // back from the phone's Settings, perhaps with larger text
  try { navigator.storage?.persist?.(); } catch { /* best effort: ask the OS not to evict recipes under storage pressure */ }
  const root = document.getElementById('app'), repo = new Repository(backend), drafts = new DraftStore(backend);
  const secondCopy = new SecondCopy({ repo, drafts, backend, storage });
  const broughtBack = await openLibrary(root, { repo, second: secondCopy }); mount(root);
  const photos = new PhotoStore(backend);
  const art = await new ArtLoader('art/').init();
  const weekState = { v: Planner.weekStart(Planner.today(), prefs.sundayStart ? 0 : 1), subs: new Set(), get value() { return this.v; }, set(x) { this.v = x; this.subs.forEach((f) => f()); }, subscribe(f) { this.subs.add(f); return () => this.subs.delete(f); } };
  const importer = new ImportService({ photos, originals: drafts });
  let appInfo = null; try { appInfo = await plugin('App')?.getInfo?.(); } catch { /* browser */ }
  const copies = new SafetyCopies({ repo, prefs, drafts }), editor = new EditorStore(drafts), importSession = new ImportSession(drafts, editor);
  await Promise.all([editor.load(), importSession.load()]).catch((e) => console.error(e));   // what was being worked on when the app was closed
  const ctx = { repo, prefs, photos, drafts, art, backend, importer, appInfo, copies, secondCopy, broughtBack, week: weekState, editor, importSession, browser: new BrowserNative(), pending: { share: null } };
  ctx.housekeeping = new Housekeeping(ctx);
  const host = h('div', { id: 'host', style: 'position:absolute;inset:0' });
  root.append(host);
  initOverlays(root); initSnack(root); leaveOutSecondTaps(); keepWordsWhole();
  watchSaving(root, { repo, say, sendCopy: () => import('./screens/backup.js').then((m) => m.sendBackup(ctx)).catch((e) => console.error(e)) });
  // one-time amount clean-up (decimals -> fractions), after a backup, with Undo
  try { const [{ runAmountTidy }, { undoable }] = await Promise.all([import('./data/tidyrun.js'), import('./ui/widgets.js')]); setTimeout(() => runAmountTidy(ctx, { say, undoable }).catch((e) => console.error(e)), 1500); } catch (e) { console.error(e); }
  await registerLateRoutes();
  const nav = new Nav(host, routes, ctx);
  ctx.nav = nav;
  import('./screens/sharing.js').then((m) => m.listenForOpenedFiles(ctx)).catch((e) => console.error(e));
  window.__app = { ctx, nav };
  import('./data/reminders.js').then((m) => m.watchReminders(ctx, nav)).catch((e) => console.error(e));
  nav.go(Routes.SPLASH, {}, { root: true });
  // quietly, once the kitchen is up: copies the app keeps by itself, and a tidy of pictures nothing uses
  setTimeout(() => { secondCopy.watch(); ctx.housekeeping.upkeep(appInfo ? `${appInfo.version} (${appInfo.build})` : '').catch((e) => console.error(e)); }, 4000);
  if (broughtBack) setTimeout(() => say(`Your ${broughtBack.recipes} recipe${broughtBack.recipes === 1 ? '' : 's'} were brought back from the copy on this phone.`, { ms: 9000 }), 2500);
  if (window.__TOUR__) setTimeout(() => import('./tour.js').then((m) => m.runTour({ ctx, nav })).catch((e) => console.error(e)), 2500);
  return { ctx, nav };
}

if (typeof document !== 'undefined' && !window.__NO_BOOT__) boot().catch((e) => { console.error(e); document.body.append(h('pre', { style: 'color:#fff;padding:16px;position:fixed;z-index:99;white-space:pre-wrap' }, String(e && e.stack || e))); });
