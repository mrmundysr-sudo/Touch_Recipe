// Paste Recipe URL, live page path: the page check (JSON-LD or not), the browser bridge, and the hand-off to Recipe Rescue.
// A fake fetcher and a fake native browser only: no network, no device.
import test from 'node:test';
import assert from 'node:assert/strict';
import { parseHTML } from 'linkedom';
import * as Web from '../www/js/engine/webextract.js';
import { ImportService } from '../www/js/data/importer.js';
import { MemoryBackend } from '../www/js/data/repo.js';
import { DraftStore } from '../www/js/data/drafts.js';
import { EditorStore, ImportSession } from '../www/js/data/atwork.js';
import { BrowserNative } from '../www/js/data/browser.js';
import { liveImport } from '../www/js/screens/liveimport.js';
import { Routes } from '../www/js/ui/nav.js';
import { ImportMethod } from '../www/js/engine/models.js';

Web.setHtmlParser((html) => parseHTML(/<html[\s>]/i.test(html) ? html : `<html><head></head><body>${html}</body></html>`).document);

const ld = `<html><head><title>Pasta</title><script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Best Pasta","recipeIngredient":["1 lb spaghetti","2 tbsp olive oil"],"recipeInstructions":[{"@type":"HowToStep","text":"Boil pasta 9 minutes."},{"@type":"HowToStep","text":"Toss with oil."}]}</script></head><body><h1>Best Pasta</h1></body></html>`;
const plain = `<html><head><title>Smoky Chili</title></head><body><h1>Smoky Chili</h1><p>My grandmother made this every Sunday and nobody ever wrote it down.</p></body></html>`;
const importer = (page) => new ImportService({ fetcher: { fetchPage: async () => page }, ocr: {}, photos: { saveBlob: async () => 'p.jpg' } });
const ok = (body, finalUrl = 'https://example.com/r') => ({ kind: 'page', body, finalUrl });

test('page check: recipe data (JSON-LD) found, so the existing structured flow runs', async () => {
  const p = await importer(ok(ld)).probeUrl('https://example.com/r');
  assert.equal(p.structured, true); assert.equal(p.draft.method, ImportMethod.JSON_LD); assert.equal(p.draft.recipe.title, 'Best Pasta');
});
test('page check: a plain page has no recipe data, so the live page opens', async () => {
  const p = await importer(ok(plain)).probeUrl('https://example.com/r');
  assert.equal(p.structured, false); assert.ok(p.draft, 'what was found is kept for its page details and pictures');
});
test('page check: a page that cannot be fetched is not a dead end', async () => {
  const p = await importer({ kind: 'blocked', message: 'This site blocks apps.' }).probeUrl('https://example.com/r');
  assert.equal(p.structured, false); assert.equal(p.draft, null); assert.match(p.failure.userMessage, /blocks apps/);
});
test('page check: JSON-LD with ingredients but no directions is not enough', async () => {
  const half = ld.replace(/,"recipeInstructions":\[.*?\]\}/, '}');
  const p = await importer(ok(half)).probeUrl('https://example.com/r');
  assert.equal(p.structured, false);
});

const fakeNative = (r) => new BrowserNative({ openLive: async () => r });
const mkCtx = (page) => { const drafts = new DraftStore(new MemoryBackend()); return { drafts, importer: importer(page), importSession: new ImportSession(drafts, new EditorStore(drafts)), photos: { saveBlob: async () => 'p.jpg' } }; };
const mkNav = () => { const went = []; return { went, go: (name, params) => went.push([name, params]) }; };
const mkUi = () => { const log = { status: [], done: 0, fail: [] }; return { log, status: (m) => log.status.push(m), done: () => { log.done++; }, fail: (m) => log.fail.push(m) }; };

const lines = [
  { cat: 'title', text: 'Smoky Weeknight Chili' }, { cat: 'time', text: 'Prep Time: 15 minutes' },
  { cat: 'ingredients', text: '2 tablespoons olive oil' }, { cat: 'ingredients', text: '1 large onion, diced' },
  { cat: 'steps', text: 'Heat the oil in a large pot over medium heat and cook the onion until soft.' }, { cat: 'notes', text: 'Note: leftovers keep four days.' },
];

test('live selection becomes a draft and goes to Recipe Rescue, with the page address kept', async () => {
  const ctx = mkCtx(ok(plain)), nav = mkNav(), ui = mkUi();
  const base = (await ctx.importer.probeUrl('https://example.com/r')).draft;
  const out = await liveImport(ctx, nav, { url: 'https://example.com/r', base, ui, native: fakeNative({ lines, url: 'https://example.com/r', title: 'Smoky Chili', count: 40 }) });
  assert.equal(out, 'opened');
  assert.deepEqual(nav.went, [[Routes.RESCUE, {}]]);
  const d = ctx.importSession.draft;
  assert.equal(d.recipe.title, 'Smoky Weeknight Chili');
  assert.equal(d.recipe.ingredients.filter((i) => !i.header).length, 2);
  assert.equal(d.recipe.directions.filter((x) => !x.header).length, 1);
  assert.equal(d.recipe.sourceUrl, 'https://example.com/r');
  assert.equal(d.source.kind, 'WEB'); assert.equal(d.source.markup.live, true);
  assert.equal(ui.log.done, 1);
});
test('closing the browser without selecting leaves nothing behind', async () => {
  const ctx = mkCtx(ok(plain)), nav = mkNav(), ui = mkUi();
  assert.equal(await liveImport(ctx, nav, { url: 'https://example.com/r', ui, native: fakeNative({ cancelled: true }) }), 'closed');
  assert.equal(nav.went.length, 0); assert.equal(ctx.importSession.draft, null);
});
test('selecting nothing says so and offers another way', async () => {
  const ctx = mkCtx(ok(plain)), nav = mkNav(), ui = mkUi();
  assert.equal(await liveImport(ctx, nav, { url: 'https://example.com/r', ui, native: fakeNative({ lines: [], url: 'https://example.com/r' }) }), 'empty');
  assert.equal(nav.went.length, 0); assert.match(ui.log.fail[0], /Nothing was selected/);
});
test('the bridge: older app builds without the live method are detected', () => {
  assert.equal(new BrowserNative({ open: async () => null }).liveAvailable, false);
  assert.equal(new BrowserNative({ open: async () => null, openLive: async () => null }).liveAvailable, true);
  assert.equal(new BrowserNative(null).available, false);
});
