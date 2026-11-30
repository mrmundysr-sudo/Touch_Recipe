import test from 'node:test';
import assert from 'node:assert/strict';
import { tidyAssistantText, hasUnsureWords, ASSISTANT_PROMPT } from '../www/js/engine/assistant.js';

test('a ditto mark takes the unit of the line above', () => {
  const out = tidyAssistantText('Ingredients:\n1/2 cup water\n1/4 " lemon juice\n1/3 cup butter');
  assert.equal(out, 'Ingredients:\n1/2 cup water\n1/4 cup lemon juice\n1/3 cup butter');
});
test('keeps the unit exactly as written and handles mixed numbers', () => {
  assert.equal(tidyAssistantText('2 Tble sugar\n1 1/2 ” flour'), '2 Tble sugar\n1 1/2 Tble flour');
});
test('a ditto with no known unit above is left alone', () => {
  assert.equal(tidyAssistantText('2 eggs\n1/4 " lemon juice'), '2 eggs\n1/4 " lemon juice');
});
test('ordinary text is unchanged', () => {
  const t = 'Lemon Bread Pudding\nIngredients:\n2 1/2 cups bread\n4 Tble sugar for meringue\nDirections:\nBake 35 min. at 350°';
  assert.equal(tidyAssistantText(t), t);
});
test('unsure marks are noticed; the prompt asks for them', () => {
  assert.ok(hasUnsureWords('1 cup flo[?]ur'));
  assert.ok(!hasUnsureWords('1 cup flour'));
  assert.match(ASSISTANT_PROMPT, /\[\?\]/);
});

import { ImportService } from '../www/js/data/importer.js';
test('text from an assistant keeps the card photo and warns about [?] marks', async () => {
  const saved = [];
  const svc = new ImportService({ photos: null, originals: { saveFile: async (b, ext) => { saved.push(ext); return 'card.jpg'; } } });
  const card = new Blob(['x'], { type: 'image/jpeg' });
  const d = await svc.fromMarkup('Lemon Pudding\nIngredients:\n1 cup flo[?]ur\nDirections:\nBake 35 min.', { kind: 'TEXT', card }, () => {});
  assert.deepEqual(d.source.files, ['card.jpg']);
  assert.ok(d.warnings.some((w) => /\[\?\]/.test(w.message)));
  const plain = await svc.fromMarkup('Lemon Pudding\nIngredients:\n1 cup flour\nDirections:\nBake.', { kind: 'TEXT' }, () => {});
  assert.deepEqual(plain.source.files, []);
  assert.ok(!plain.warnings.some((w) => /\[\?\]/.test(w.message)));
});
