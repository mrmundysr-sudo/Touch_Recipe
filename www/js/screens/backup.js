// Backup & Export. It answers one question first: are my recipes safe? Port of ui/screens/BackupScreen.kt, with the iPhone's share sheet in the place of Android's file picker.
import { h, mount } from '../ui/dom.js';
import { Routes } from '../ui/nav.js';
import { PaperPage, painted, inkLink, heading, handwritten, sheetOf, numberSeal, glyph, actionRow, count, facts, upper } from '../ui/parts.js';
import { sheet, say, confirmDialog } from '../ui/widgets.js';
import { pickFile } from '../ui/shared.js';
import { BackupManager, BackupException, notRead } from '../data/backup.js';
import { saveFile, outOfSpace } from '../data/files.js';
import { SAFETY } from '../data/copies.js';
import { momentText } from '../engine/heritage.js';
import { today } from '../engine/planner.js';

const DAY = 86400000;
export const backupManager = (ctx) => new BackupManager({ repo: ctx.repo, photos: ctx.photos, prefs: ctx.prefs, drafts: ctx.drafts, copies: ctx.copies, appVersion: ctx.appInfo?.version ?? '1.0.0' });
export const sizeText = (b) => (b < 1e6 ? `${Math.max(1, Math.round(b / 1000))} KB` : b < 1e7 ? `${(b / 1e6).toFixed(1)} MB` : `${Math.round(b / 1e6)} MB`);
const daysAgo = (at, now) => { const d = Math.floor((now - at) / DAY); return d <= 0 ? 'today' : d === 1 ? 'yesterday' : d <= 60 ? `${d} days ago` : `on ${momentText(at)}`; };

/** What is being done right now, or how it ended. It belongs to the app, not to the page: leaving the page doesn't stop it, and coming back shows it. */
const work = { doing: null, part: null, said: null, failed: false, restored: false, subs: new Set() };
const tell = (x) => { Object.assign(work, x); work.subs.forEach((f) => f()); };
async function busyWith(doing, f) {
  if (work.doing) return;
  tell({ doing, part: null, said: null, failed: false, restored: false });
  try { const said = await f((n, total) => { if (total > 0) tell({ part: n / total }); }); tell({ doing: null, said, restored: !!said?.startsWith('Done.') }); }
  catch (e) { console.error(e); tell({ doing: null, failed: true, said: e instanceof BackupException ? e.message : outOfSpace(e) ? 'There isn’t enough free space on this iPhone for that. Nothing was changed.' : 'That didn’t work. Nothing was changed.' }); }
}

const restored = (s) => ['Done. ' + [`${count(s.added, 'recipe')} added`, s.updated ? `${s.updated} brought up to date` : null, s.unchanged ? `${s.unchanged} already here` : null].filter(Boolean).join(', ') + '.',
  s.keptList ? 'Your own shopping list was kept.' : null, s.listProblem ? 'The shopping list in the backup could not be read; yours was left as it is.' : null, s.missing ? `${count(s.missing, 'picture')} could not be found in the file.` : null, s.unread ? notRead(s.unread) : null].filter(Boolean).join(' ');

/** Makes the file and opens the share sheet. It only counts as a backup when the person has put it somewhere. */
async function backUp(ctx, onProgress) {
  const now = Date.now(), r = await backupManager(ctx).make(`Touch Recipe backup ${today()}.zip`, { onProgress }), done = await r.file.share('Save your backup');
  if (!done) { await r.file.discard(); return 'The backup was not saved, because no place was chosen for it.'; }
  ctx.prefs.recordBackup(now, r.recipes);
  return `Saved: ${count(r.recipes, 'recipe')}${r.photos + r.originals ? ` and ${count(r.photos + r.originals, 'picture')}` : ''}, ${sizeText(r.size)}.`;
}
/** "Send a copy" on the slip that says a change could not be stored. */
export async function sendBackup(ctx) { try { say(await backUp(ctx)); } catch (e) { say(e instanceof BackupException ? e.message : 'The copy could not be made. Please try again.', { ms: 6500 }); } }

const words = (t, cls = '') => h('p', { class: cls }, t);
const status = (icon, good) => h('span', { class: 'status-seal' + (good ? ' good' : '') }, glyph(icon, 27));

export function backupScreen(params, ctx, nav) {
  const { repo, prefs } = ctx, page = PaperPage({ title: 'Backup & Export', corner: 'sage_sprig', cornerWidth: 74, testid: 'utility:Backup & Export', onBack: () => nav.backOr(Routes.DRAWER) });
  let copies = [], deleted = 0, second = null;

  async function open(file) {
    await busyWith('Checking the backup', async () => { const b = await backupManager(ctx).open(file); if (page.el.isConnected) inside(b); return null; });
  }
  const choose = async () => { const f = await pickFile({ accept: '.zip,.json,.touchrecipe,application/zip,application/json,application/octet-stream' }); if (f) open(f); };

  /** What is inside a backup, and the one decision there is to make. */
  function inside(b) {
    const v = b.preview, bare = !repo.hasAnything(); let mode = 'MERGE';
    const bring = (close, m) => { close(false); busyWith('Bringing everything back', async (onProgress) => restored(await backupManager(ctx).restore(b, m, { onProgress }))); };
    sheet({ label: 'What’s in this backup', content: (close) => {
      const root = h('div', { 'data-testid': 'restore-inside' }), more = v.recipes - v.names.length;
      const choice = (m, title, detail, testid) => h('button', { type: 'button', class: 'torn choice' + (mode === m ? ' sage on' : ''), role: 'radio', 'aria-checked': String(mode === m), 'data-testid': testid, onclick: () => { mode = m; draw(); } }, h('strong', null, title), h('small', null, detail));
      const draw = () => mount(root, h('h2', { class: 'sheet-title' }, 'What’s in this backup'), v.names.length ? handwritten(v.names.join(', ') + (more > 0 ? ` and ${more} more` : '')) : null,
        words(facts([count(v.recipes, 'recipe'), v.photos + v.originals ? count(v.photos + v.originals, 'picture') : null, v.cookbooks ? count(v.cookbooks, 'cookbook') : null, v.meals ? count(v.meals, 'planned meal') : null])), v.exportedAt > 0 ? words(`Made ${momentText(v.exportedAt)}`, 'soft small') : null,
        b.missing ? words(`${count(b.missing, 'picture')} could not be found in the file.${b.file.unread ? '' : ' The recipes are complete.'}`, 'form-error') : null, b.file.unread ? words(notRead(b.file.unread), 'form-error') : null,
        bare ? h('div', { class: 'stack' }, painted('Bring it all back', () => bring(close, 'REPLACE'), { icon: 'Check', testid: 'restore-go' })) : [h('div', { role: 'radiogroup', 'aria-label': 'What to do with it' }, choice('MERGE', 'Add to what I have', 'Brings in what is missing, and newer versions of what is here. Nothing of yours is removed.', 'restore-merge'),
          choice('REPLACE', 'Replace what I have', 'Your recipes, plans and lists become exactly those in the backup. A safety copy of today’s is made first.', 'restore-replace')), painted(mode === 'MERGE' ? `Add ${count(v.recipes, 'recipe')}` : 'Replace everything', () => bring(close, mode), { icon: 'Check', testid: 'restore-go', cls: 'wide' })],
        h('div', { style: 'text-align:center' }, inkLink('Not now', () => close())));
      draw(); return root;
    } });
  }

  function copySheet(s) {
    sheet({ label: SAFETY[s.reason], content: (close) => h('div', null, h('h2', { class: 'sheet-title' }, SAFETY[s.reason]), h('p', { class: 'sheet-note' }, `${upper(momentText(s.at))} · ${count(s.recipes, 'recipe')}`),
      words('Going back to it makes your recipes, plans and lists what they were then. What you have now is kept as another copy, so you can change your mind.'),
      h('div', { class: 'stack' }, painted('Go back to this copy', () => { close(false); busyWith('Bringing everything back', async () => { const r = await ctx.copies.restore(s.id); if (!r) throw new BackupException('This copy is no longer there.'); return `Done. ${count(r.recipes, 'recipe')} as they were then.`; }); }, { tone: 'green', icon: 'Undo', testid: 'safety-restore' })),
      inkLink('Delete this copy', () => { close(false); confirmDialog('Delete this copy?', `From ${momentText(s.at)}, with ${count(s.recipes, 'recipe')}. Your recipes stay as they are now, but you can’t go back to this copy any more.`, 'Delete', async () => { await ctx.backend.deleteCopy(s.id); refresh(); }, true); }, { icon: 'Trash', testid: 'safety-delete' })) });
  }

  const progress = () => (work.doing ? h('div', { 'data-testid': 'backup-working', 'aria-live': 'polite' }, h('strong', null, `${work.doing}…`), h('div', { class: 'working-track', style: 'margin:9px 0' }, h('i', { class: work.part == null ? 'unsure' : null, style: work.part == null ? null : `width:${Math.round(work.part * 100)}%` })), words('Please keep the app open until it is done.', 'soft small'))
    : work.said ? h('p', { class: work.failed ? 'form-error' : 'said', 'aria-live': 'polite', 'data-testid': 'backup-message' }, work.said) : null);
  const group = (title, ...kids) => sheetOf([title ? heading(title) : null, kids], { cls: 'group' });

  function moveIn() {
    const steps = ['On the other phone, open Touch Recipe’s kitchen drawer, then Backup & Export, and tap “Send everything”.', 'Let the file come to this iPhone: by a message, by e-mail, or with AirDrop from another iPhone.', 'Tap it there, or choose it here.'];
    return sheetOf([heading('Bring your recipes in'), steps.map((t, i) => h('div', { class: 'num-line' }, numberSeal(i + 1), h('span', null, t))), work.doing ? null : painted('Choose the file', choose, { icon: 'Phone', testid: 'backup-restore', cls: 'wide' }), progress(),
      work.doing ? null : words('If the other phone says “Back up everything” instead, that file works too, and so does any backup you saved earlier. You see what is inside before anything happens.', 'soft small')], { cls: 'group', testid: 'move-in' });
  }
  function safe(all) {
    const last = prefs.lastBackup, now = Date.now(), changed = repo.recipes().filter((r) => r.updatedAt > last.at).length, good = last.at > 0 && !changed, one = all === 1;
    const [title, text] = !last.at ? ['Not backed up yet', `Your ${count(all, 'recipe')} ${one ? 'is' : 'are'} only on this phone. If it gets lost, so ${one ? 'does it' : 'do they'}.`]
      : good ? ['Everything is backed up', `Last backup: ${momentText(last.at)}, with ${count(last.recipes, 'recipe')}.`] : [`${count(changed, 'recipe')} changed since your last backup`, `It was made ${daysAgo(last.at, now)}, with ${count(last.recipes, 'recipe')}.`];
    return sheetOf([h('div', { class: 'status-line' }, status(good ? 'Shield' : 'Warn', good), h('div', null, h('h2', null, title), words(text, 'soft'))), work.doing ? null : painted('Back up everything now', () => busyWith('Making your backup', (p) => backUp(ctx, p)), { icon: 'Shield', testid: 'backup-export', cls: 'wide' }), progress(),
      work.restored && !work.doing ? inkLink('See my recipes', () => nav.go(Routes.COLLECTION), { icon: 'Book', testid: 'restore-see' }) : null, work.doing ? null : words('You choose where it goes: Files, iCloud Drive, a message, a computer.', 'soft small')], { cls: 'group', testid: 'backup-status' });
  }

  function render() {
    const all = repo.recipeCount(), bare = !all;
    page.show(bare ? moveIn() : safe(all),
      bare ? null : group('Moving to another phone', words('Send one file with everything in it: by AirDrop, a message or e-mail. Open it on the other phone, iPhone or Android, and your kitchen moves in.'),
        painted('Send everything', () => busyWith('Packing everything', async (onProgress) => { const r = await backupManager(ctx).make('My recipes.touchrecipe', { onProgress, mime: 'application/octet-stream' }); if (!(await r.file.share('Send everything'))) await r.file.discard(); return null; }), { tone: 'paper', icon: 'Phone', testid: 'send-everything', cls: 'wide', disabled: !!work.doing })),
      bare ? null : group('Bring back a backup', words('You see what is inside first. Nothing changes until you say so.'), painted('Choose a backup file', choose, { tone: 'paper', icon: 'History', testid: 'backup-restore', cls: 'wide', disabled: !!work.doing })),
      copies.length || deleted ? group('Second chances', deleted ? actionRow('Trash', 'Recently deleted', `${count(deleted, 'recipe')} waiting there until you remove ${deleted === 1 ? 'it' : 'them'}.`, () => nav.go(Routes.DELETED), { testid: 'open-deleted' }) : null,
        copies.map((s) => actionRow('Shield', SAFETY[s.reason], `${upper(momentText(s.at))} · ${count(s.recipes, 'recipe')}`, () => copySheet(s), { testid: 'safety-copy' })), copies.length ? words('Touch Recipe makes these copies by itself. They stay on this phone.', 'soft small') : null) : null,
      ctx.secondCopy?.available && !bare ? group('On this iPhone, twice', words(second ? `Everything is also kept a second time on this iPhone, apart from the app’s own storage. Last brought up to date ${momentText(second.at)}.` : 'Everything is also kept a second time on this iPhone, apart from the app’s own storage. The first time takes a moment.'),
        words('It helps if the app’s storage is ever damaged or cleared, and it goes with the iPhone’s own backup if you have that switched on. A lost phone takes both with it, so please make a backup as well.', 'soft small')) : null,
      bare ? null : group('Never locked in', words('A backup is an ordinary ZIP file: your photos as pictures, and the recipes as readable text. Other programs can use it too.', 'soft small'),
        inkLink('Save only the recipes, as a data file (JSON)', () => busyWith('Making the file', async () => { const r = await backupManager(ctx).exportRecipesJson(); return (await saveFile(`Touch Recipe recipes ${today()}.json`, r.text, 'application/json', 'Save the recipes')) ? `Saved ${count(r.recipes, 'recipe')} as a data file, without photos.` : null; }), { icon: 'Card', testid: 'export-json' })));
  }
  async function refresh() { copies = await ctx.copies.all(); deleted = repo.deletedCount(); second = await ctx.secondCopy?.find().catch(() => null); if (page.el.isConnected) render(); }
  render(); refresh();
  let was = work.doing; const onWork = () => { if (!page.el.isConnected) return; const bar = page.el.querySelector('.working-track i'); if (work.doing && was === work.doing && bar && work.part != null) { bar.classList.remove('unsure'); bar.style.width = `${Math.round(work.part * 100)}%`; return; } was = work.doing; if (work.doing) render(); else refresh(); };
  work.subs.add(onWork); const stop = [repo.subscribe(() => { if (!work.doing) refresh(); }), prefs.subscribe(() => { if (!work.doing) render(); })];
  // a whole backup that was opened from a message or from Files
  const arrived = () => { const f = ctx.pending.backup; if (f && !work.doing) { ctx.pending.backup = null; open(f); } }; setTimeout(arrived, 0); page.el.addEventListener('backup-arrived', arrived);
  page.destroy = () => { work.subs.delete(onWork); stop.forEach((f) => f()); if (!work.doing) Object.assign(work, { said: null, failed: false, restored: false }); };
  return page;
}
