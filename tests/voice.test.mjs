import test from 'node:test';
import assert from 'node:assert/strict';
import { VoiceEntries } from '../www/js/engine/shop/voice.js';

const names = (v) => v.inputs().map((i) => i.original.toLowerCase());

test('without + the heard words are worked up as before', () => {
  const v = new VoiceEntries();
  v.hear('milk', 1); v.hear('milk and eggs.', 1);
  assert.deepEqual(names(v), ['milk', 'eggs']);
});
test('+ keeps the entry and the next words start a new one', () => {
  const v = new VoiceEntries();
  v.hear('squash', 1);
  assert.equal(v.keep(), true);
  v.hear('squash', 1);            // late result from the request before +
  assert.equal(v.current, '');
  v.hear('green beans', 2);
  assert.deepEqual(v.kept, ['squash']);
  assert.deepEqual(names(v), ['squash', 'green beans']);
});
test('a pause starts a new request without losing the words before it', () => {
  const v = new VoiceEntries();
  v.hear('rice', 1); v.hear('bread', 2);
  assert.deepEqual(names(v), ['rice', 'bread']);
});
test('+ with nothing heard keeps nothing', () => {
  assert.equal(new VoiceEntries().keep(), false);
});
