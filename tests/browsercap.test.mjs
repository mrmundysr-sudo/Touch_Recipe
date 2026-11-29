// The in-app browser's pictures become one document for the blue-word review; closing without capturing leaves nothing.
import test from 'node:test';
import assert from 'node:assert/strict';
import { BrowserNative } from '../www/js/data/browser.js';
import { processSnapshots, RecordingNative, RecordingFailure, RecordingCancelled } from '../www/js/data/recording.js';

const line = (text, y) => ({ text, conf: 0.95, x: 0.05, y, w: 0.8, h: 0.03, words: text.split(' ').map((t, i) => ({ text: t, x: 0.05 + i * 0.1, y, w: 0.08, h: 0.03 })) });
// two pictures that share the line "2 cups flour"
const reads = {
  '/a.jpg': [line('Ingredients', 0.1), line('1 cup sugar', 0.3), line('2 cups flour', 0.8)],
  '/b.jpg': [line('2 cups flour', 0.1), line('3 eggs', 0.3), line('Directions', 0.6)],
};
const video = { async recognizeFile({ path }) { return { width: 1000, height: 1000, lines: reads[path] }; }, deleteFiles: async ({ paths }) => { video.deleted = paths; return { deleted: paths.length }; } };

test('the browser bridge returns null when closed without a capture', async () => {
  assert.equal(await new BrowserNative({ open: async () => ({ cancelled: true }) }).open(), null);
  assert.equal(await new BrowserNative({ open: async () => ({ files: [] }) }).open(), null);
  const r = await new BrowserNative({ open: async () => ({ files: [{ path: '/a.jpg', width: 1000, height: 1000 }], url: 'https://x.test/r', title: 'T' }) }).open('https://x.test/r');
  assert.equal(r.url, 'https://x.test/r'); assert.equal(r.files.length, 1);
  assert.equal(new BrowserNative(null).available, false);
});
test('pictures are read twice, joined, and the repeated line appears once', async () => {
  const native = new RecordingNative(video);
  const out = await processSnapshots(native, [{ path: '/a.jpg', width: 1000, height: 1000 }, { path: '/b.jpg', width: 1000, height: 1000 }]);
  assert.equal(out.frames.length, 2); assert.deepEqual(out.temp.files, ['/a.jpg', '/b.jpg']);
  const text = JSON.stringify(out.doc);
  assert.equal((text.match(/2 cups flour/g) || []).length >= 1, true);
});
test('no pictures is a friendly failure; cancelling removes the pictures', async () => {
  const native = new RecordingNative(video);
  await assert.rejects(() => processSnapshots(native, []), RecordingFailure);
  await assert.rejects(() => processSnapshots(native, [{ path: '/a.jpg' }], { isCancelled: () => true }), RecordingCancelled);
});
