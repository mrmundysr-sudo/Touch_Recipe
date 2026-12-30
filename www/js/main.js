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
export async function registerLateRoutes() {
  const mods = await Promise.allSettled([import('./screens/cook.js'), import('./screens/import.js'), import('./screens/review.js'), import('./screens/planner.js'), import('./screens/grocery.js'), import('./screens/utility.js'), import('./screens/rescue.js'), import('./screens/unfinished.js'), import('./screens/photoreview.js'), import('./screens/recording.js'), import('./screens/coupons.js')]);
  const [cook, imp, review, planner, grocery, util, rescue, unf, photo, rec, coupons] = mods.map((m) => (m.status === 'fulfilled' ? m.value : {}));
  Object.assign(routes, {
    ...(rescue.rescueScreen ? { [Routes.RESCUE]: rescue.rescueScreen } : {}), ...(unf.unfinishedScreen ? { [Routes.UNFINISHED]: unf.unfinishedScreen, [Routes.ORIGINAL]: unf.originalScreen } : {}),
    ...(cook.cookScreen ? { [Routes.COOK]: cook.cookScreen } : {}), ...(imp.importScreen ? { [Routes.IMPORT]: imp.importScreen } : {}), ...(review.reviewScreen ? { [Routes.REVIEW]: review.reviewScreen } : {}),
    ...(planner.plannerScreen ? { [Routes.PLANNER]: planner.plannerScreen } : {}), ...(grocery.groceryScreen ? { [Routes.GROCERY]: grocery.groceryScreen } : {}),
    ...(util.settingsScreen ? { [Routes.SETTINGS]: util.settingsScreen, [Routes.CATEGORIES]: util.categoriesScreen, [Routes.BACKUP]: util.backupScreen, [Routes.THEMES]: util.themesScreen, [Routes.HELP]: util.helpScreen, [Routes.TOOLS]: util.toolsScreen, [Routes.PRINT]: util.printScreen } : {}),
    ...(photo.photoReviewScreen ? { [Routes.PHOTO_REVIEW]: photo.photoReviewScreen } : {}),
    ...(coupons.couponsScreen ? { [Routes.COUPONS]: coupons.couponsScreen } : {}),
    ...(rec.recordingScreen ? { [Routes.RECORDING]: rec.recordingScreen } : {}),
  });
}

function applyTheme(prefs) {
  const root = document.documentElement;
  const mq = matchMedia('(prefers-color-scheme: dark)');
  const t = prefs.theme;
  root.dataset.theme = t === 'SYSTEM' ? (mq.matches ? 'dark' : 'light') : t.toLowerCase();
  root.style.setProperty('--ts', String(TextSize[prefs.textSize].scale));
  const reduced = prefs.motion === 'REDUCED' || matchMedia('(prefers-reduced-motion: reduce)').matches;
  root.dataset.reduced = reduced ? '1' : '0';
}

import { ImportService } from './data/importer.js';
import { plugin } from './data/native.js';
import { SecondCopy } from './data/secondcopy.js';
import { SafetyCopies } from './data/copies.js';
import { Housekeeping } from './data/housekeeping.js';
import { openLibrary, watchSaving } from './data/safekeeping.js';
export async function boot({ backend = new IdbBackend(), storage = globalThis.localStorage } = {}) {
  const prefs = new Prefs(storage);
  applyTheme(prefs);
  prefs.subscribe(() => applyTheme(prefs));
  matchMedia('(prefers-color-scheme: dark)').addEventListener?.('change', () => applyTheme(prefs));
  try { navigator.storage?.persist?.(); } catch { /* best effort: ask the OS not to evict recipes under storage pressure */ }
  const root = document.getElementById('app'), repo = new Repository(backend), drafts = new DraftStore(backend);
  const secondCopy = new SecondCopy({ repo, drafts, backend, storage });
  const broughtBack = await openLibrary(root, { repo, second: secondCopy }); mount(root);
  const photos = new PhotoStore(backend);
  const art = await new ArtLoader('art/').init();
  const weekState = { v: Planner.weekStart(Planner.today(), prefs.sundayStart ? 0 : 1), subs: new Set(), get value() { return this.v; }, set(x) { this.v = x; this.subs.forEach((f) => f()); }, subscribe(f) { this.subs.add(f); return () => this.subs.delete(f); } };
  const importer = new ImportService({ photos, originals: drafts });
  let appInfo = null; try { appInfo = await plugin('App')?.getInfo?.(); } catch { /* browser */ }
  const copies = new SafetyCopies({ repo, prefs });
  const ctx = { repo, prefs, photos, drafts, art, backend, importer, appInfo, copies, secondCopy, week: weekState, importSession: { draft: null, photoFile: null, photos: null, clear() { this.draft = null; this.photoFile = null; this.photos = null; } }, pending: { share: null } };
  ctx.housekeeping = new Housekeeping(ctx);
  const host = h('div', { id: 'host', style: 'position:absolute;inset:0' });
  root.append(host);
  initOverlays(root); initSnack(root);
  watchSaving(root, { repo, sendCopy: () => import('./screens/utility.js').then((m) => m.sendBackup(ctx)).catch((e) => console.error(e)) });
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
