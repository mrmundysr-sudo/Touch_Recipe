// The screen stays on while someone cooks, but a recipe forgotten on the counter must not empty the battery overnight (www/js/data/notify.js).
import test from 'node:test';
import assert from 'node:assert/strict';

const listeners = new Map(); let held = 0, asked = 0;
globalThis.document = { visibilityState: 'visible', addEventListener: (e, f) => listeners.set(e, [...(listeners.get(e) ?? []), f]), removeEventListener: (e, f) => listeners.set(e, (listeners.get(e) ?? []).filter((x) => x !== f)) };
const say = (e) => (listeners.get(e) ?? []).forEach((f) => f());
Object.defineProperty(globalThis, 'navigator', { configurable: true, value: { wakeLock: { async request() {
  asked++; held++; let mine = true; const gone = [];
  return { addEventListener: (_, f) => gone.push(f), async release() { if (mine) { mine = false; held--; gone.forEach((f) => f()); } } };
} } } });
const { keepAwake, AWAKE_MS } = await import('../www/js/data/notify.js');
const rest = () => new Promise((r) => setImmediate(() => setImmediate(r)));

test('the screen may sleep an hour after the last use, and stays on again as soon as someone touches it', async (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const screen = keepAwake(); await rest(); assert.equal(held, 1);
  t.mock.timers.tick(AWAKE_MS - 1000); await rest(); assert.equal(held, 1);
  say('pointerdown'); await rest(); assert.equal(held, 1); assert.equal(asked, 1, 'one lock is enough');
  t.mock.timers.tick(AWAKE_MS - 1000); await rest(); assert.equal(held, 1, 'the hour starts again with every touch');
  screen.used(); t.mock.timers.tick(AWAKE_MS - 1); await rest(); assert.equal(held, 1, 'and with every step turned by voice');
  t.mock.timers.tick(1); await rest(); assert.equal(held, 0, 'left alone for an hour');
  say('pointerdown'); await rest(); assert.equal(held, 1);
  screen.stop(); await rest(); assert.equal(held, 0); say('pointerdown'); await rest(); assert.equal(held, 0, 'nothing is held once the page is closed');
  assert.deepEqual([...listeners.values()].flat(), []);
});

test('a lock that is only granted after the page was closed is given back', async (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const screen = keepAwake(); screen.stop(); await rest(); assert.equal(held, 0);
});

test('coming back to the app counts as use', async (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const screen = keepAwake({ after: 1000 }); await rest(); t.mock.timers.tick(1000); await rest(); assert.equal(held, 0);
  document.visibilityState = 'hidden'; say('visibilitychange'); await rest(); assert.equal(held, 0);
  document.visibilityState = 'visible'; say('visibilitychange'); await rest(); assert.equal(held, 1); screen.stop(); await rest(); assert.equal(held, 0);
});
