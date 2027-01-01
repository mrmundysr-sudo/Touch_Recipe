// Browser check of adding groceries by voice, with a stand-in for the iPhone speech plugin. Run: node tools/e2e-voice.cjs
const { chromium } = require('playwright');
const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs');
  const srv = await serve(0); const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true });
  const errors = []; page.on('pageerror', (e) => errors.push(e.message)); page.on('console', (m) => m.type() === 'error' && errors.push(m.text()));
  await page.addInitScript(() => {
    const subs = {}; let session = 0;
    const emit = (n, e) => (subs[n] || []).forEach((f) => f(e));
    window.__say = (text, s = session) => emit('transcript', { text, session: s, final: false });
    window.__session = () => session;
    const speech = {
      addListener: (n, f) => { (subs[n] ||= []).push(f); return { remove() {} }; },
      voiceStatus: async () => ({ available: true, permission: 'granted', onDevice: true }),
      startListening: async () => { session += 1; emit('listenState', { listening: true }); return {}; },
      restartListening: async () => { session += 1; },
      stopListening: async () => { emit('listenState', { listening: false, reason: 'stopped' }); },
    };
    window.Capacitor = { isNativePlatform: () => false, Plugins: { TouchRecipeSpeech: speech }, isPluginAvailable: (n) => n === 'TouchRecipeSpeech', registerPlugin: () => undefined, convertFileSrc: (p) => p };
  });
  await page.goto(`http://localhost:${srv.address().port}/`);
  await page.waitForFunction(() => window.__app); await page.waitForTimeout(2500);
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; window.__app.nav.go('grocery', {}, { root: true }); });
  const tid = (x) => page.locator(`[data-testid="${x}"]`);
  const wait = () => page.waitForTimeout(350);
  const ok = (m) => console.log('ok  -', m);
  await page.locator('.shop-mic').click(); await wait();
  await page.evaluate(() => window.__say('Squash')); await wait();
  assert.equal(await tid('voice-heard').innerText(), 'Squash'); ok('heard words shown');
  const first = await page.evaluate(() => window.__session());
  await tid('voice-more').click(); await wait();
  assert.ok((await tid('voice-kept').innerText()).includes('Squash')); assert.equal(await page.evaluate(() => window.__session()), first + 1); ok('+ keeps the entry and listens again');
  await page.evaluate((s) => window.__say('Squash', s), first); await wait();
  assert.ok((await tid('voice-heard').innerText()).startsWith('Listening')); ok('a late result from before + is ignored');
  await page.evaluate(() => window.__say('salt and pepper')); await wait(); await tid('voice-more').click(); await wait();
  await page.evaluate(() => window.__say('milk')); await wait();
  if (process.env.SHOT) await page.screenshot({ path: process.env.SHOT });
  await tid('voice-review').click(); await wait(); await wait();
  const text = await page.locator('.sheet textarea').inputValue();
  assert.deepEqual(text.toLowerCase().split('\n'), ['squash', 'salt and pepper', 'milk']); ok('review lists every entry');
  await tid('form-save').click(); await wait();
  assert.equal(await page.evaluate(() => window.__app.ctx.repo.shopList().live().length), 3); ok('three items added');
  assert.deepEqual(errors, []);
  await browser.close(); srv.close();
})().catch((e) => { console.error('FAIL', e.message); process.exit(1); });
