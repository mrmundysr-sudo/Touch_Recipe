// Opens the library when the app starts. The one rule: the app never goes on with an empty library when there is, or may be, one that could not be
// read. Either the recipes are there, or they are brought back from the copy on this phone, or the person is told what happened and what they can do.
import { h, mount } from '../ui/dom.js';
import { glyph } from '../ui/parts.js';
import { FileMaker } from './files.js';
import { BackupManager } from './backup.js';

const when = (at) => new Date(at).toLocaleString(undefined, { weekday: 'long', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit' });
const many = (n) => `${n} recipe${n === 1 ? '' : 's'}`;

const page = (title, ...kids) => h('main', { class: 'start-page', 'data-testid': 'start-page' }, h('h1', null, title), ...kids);
const button = (label, onclick, testid, primary = true) => h('button', { type: 'button', class: 'btn' + (primary ? ' primary' : ''), 'data-testid': testid, onclick }, label);

/** Resolves once `repo` holds the library. -> null, or { recipes, at } when it had to be brought back from the copy. */
export async function openLibrary(root, { repo, second }) {
  for (;;) {
    let error = null;
    try {
      // nothing is written into an empty database before the copy was looked for: whatever interrupts the way back, the next start begins it again
      await repo.init({ hold: second.available }); if (!repo.fresh || !second.available) return null;
      const found = await second.find(); if (!found?.recipes) { await repo.ensureSeeded(); return null; }
      // the database is new, but this phone holds recipes: iOS has cleared it
      const line = h('p', { 'aria-live': 'polite' }, 'One moment.'); mount(root, page(`Bringing your ${many(found.recipes)} back`, line));
      const back = await second.bringBack((n, total) => { if (total && n % 10 === 0) line.textContent = `Picture ${n + 1} of ${total}`; });
      await repo.init(); return back;
    } catch (e) { error = e; console.error('the library could not be opened', e); }
    const again = await askWhat(root, error, { repo, second }); mount(root); if (again?.recipes != null) return again;
  }
}

/** Nothing is deleted here on its own. -> null to try again, or what was brought back. */
async function askWhat(root, error, { repo, second }) {
  const copy = second.available ? await second.find().catch(() => null) : null;
  return new Promise((resolve) => {
    const note = h('p', { class: 'start-note', 'aria-live': 'polite', 'data-testid': 'start-note' });
    const say = (t) => { note.textContent = t; };
    mount(root, page('Your recipes can’t be opened right now',
      h('p', null, 'Nothing was deleted. This can happen when the phone is very short of space or was switched off while saving. Closing other apps, freeing some space or restarting the phone often helps.'),
      button('Try again', () => resolve(null), 'start-again'),
      copy?.recipes ? h('p', null, `This phone also keeps a second copy: ${many(copy.recipes)}, from ${when(copy.at)}.`) : null,
      copy?.recipes ? button('Use the second copy', async (e) => {
        e.target.disabled = true; say('One moment.');
        try { await second.setAside(); const back = await second.bringBack((n, total) => { if (total && n % 10 === 0) say(`Picture ${n + 1} of ${total}`); }); await repo.init(); resolve(back); }
        catch (x) { console.error(x); e.target.disabled = false; say('That did not work. The second copy is still there. Please restart the phone and try again.'); }
      }, 'start-copy', false) : null,
      copy?.recipes ? button('Save the second copy as a file', async () => { try { await saveSecond(second); } catch (x) { console.error(x); say('The file could not be made.'); } }, 'start-file', false) : null, note,
      h('details', null, h('summary', null, 'What the phone said'), h('p', null, `${error?.name ?? 'Error'}: ${error?.message ?? error}`))));
  });
}

/** The second copy as an ordinary backup file, for the share sheet. */
async function saveSecond(second) {
  const { repo, prefs, photos } = await second.asLibrary(), f = new FileMaker(`touch-recipe-backup-${new Date().toISOString().slice(0, 10)}.zip`, 'application/zip');
  await new BackupManager({ repo, photos, prefs }).writeTo((b) => f.write(b)); await f.close(); return f.share('Save your recipes');
}

/** A slip that stays on the screen for as long as the last change is not stored. Put aside it is a small tab, and everything that was under it can be reached. */
export function watchSaving(root, { repo, sendCopy, say = () => {} }) {
  let el = null;
  const put = (x) => { el?.remove(); el = x; if (x) root.append(x); };
  const tab = () => h('button', { type: 'button', class: 'not-saved-tab', 'data-testid': 'not-saved-tab', 'aria-label': 'Your last change is not saved. Read more', onclick: () => put(slip()) }, h('span', null, 'Not saved yet'));
  const slip = () => h('div', { class: 'not-saved', role: 'alert', 'data-testid': 'not-saved' },
    h('p', null, repo.trouble?.full ? 'Your last change is not saved: this phone is out of space. Free some space and it is saved by itself, as long as the app stays open.' : 'Your last change is not saved yet. The app keeps trying. Please leave it open for a moment.'),
    h('button', { type: 'button', class: 'waiting-away', 'aria-label': 'Put this note aside', 'data-testid': 'save-aside', onclick: () => { put(tab()); el.focus({ preventScroll: true }); } }, glyph('Close', 20)),
    h('div', { class: 'not-saved-row' }, button('Try again', () => repo.saveNow(), 'save-again'), button('Send a copy', sendCopy, 'save-copy', false)));
  const draw = () => {
    const t = repo.trouble; if (t && t.tries > 1) { if (!el) put(slip()); return; }
    if (el) { put(null); if (!t) say('Everything is saved now.'); }
  };
  repo.subscribe(draw); draw();
}
