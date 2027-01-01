// Developer-only check of Cook Mode read-aloud + voice control in a browser with a FAKE native plugin (no real speech or microphone).
//   npm install && npx playwright install chromium (or use an installed Chromium) && node tools/e2e-cook-audio.cjs
const { chromium } = require('playwright');
const assert = require('assert');
(async () => {
  const { serve } = await import('./serve.mjs'); const srv = await serve(0); const port = srv.address().port;
  const browser = await chromium.launch();
  const c = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  await c.addInitScript(() => {
    const L = {}; const log = []; window.__log = log;
    const emit = (ev, d) => (L[ev] || []).forEach((f) => f(d));
    window.__emit = emit;
    let perm = 'prompt', id = 0; window.__perm = (v) => { perm = v; };
    const fake = {
      addListener: async (ev, fn) => { (L[ev] = L[ev] || []).push(fn); return { remove: () => {} }; },
      speak: async ({ text, id: i, voice }) => { id = i; if (i === -1) { log.push('preview:' + voice); return {}; } log.push('speak:' + text.slice(0, 18)); log.push('voice:' + (voice || '')); setTimeout(() => emit('speechState', { id, state: 'speaking' }), 0); return {}; },
      personalVoiceStatus: async () => ({ status: window.__pv || 'notDetermined' }),
      requestPersonalVoice: async () => { log.push('requestPersonalVoice'); window.__pv = 'authorized'; return { status: 'authorized' }; },
      listVoices: async () => ({ voices: [...(window.__pv === 'authorized' ? [{ id: 'v.me', name: 'My Voice', language: 'en-US', quality: 'personal' }] : []), { id: 'v.enh', name: 'Ava', language: 'en-US', quality: 'enhanced' }, { id: 'v.std', name: 'Nora', language: 'en-US', quality: 'standard' }], best: 'v.enh', hasEnhanced: true }),
      pauseSpeaking: async () => { log.push('pause'); }, resumeSpeaking: async () => { log.push('resume'); }, stopSpeaking: async () => { log.push('stopSpeaking'); },
      voiceStatus: async () => ({ available: true, permission: perm, onDevice: true }),
      requestVoicePermissions: async () => { log.push('requestPermissions'); perm = window.__grant === false ? 'denied' : 'granted'; return { permission: perm }; },
      startListening: async (o) => { log.push('startListening'); window.__startOpts = o; emit('listenState', { listening: true, onDevice: true, session: 1, echoCancel: o && o.echoCancel !== false }); return { onDevice: true, echoCancel: !(o && o.echoCancel === false) && !window.__hp, headphones: !!window.__hp }; },
      stopListening: async () => { log.push('stopListening'); }, restartListening: async () => { log.push('restartListening'); }, openSettings: async () => { log.push('openSettings'); },
    };
    window.Capacitor = { Plugins: { TouchRecipeSpeech: fake } };
  });
  const page = await c.newPage(); const errors = [];
  page.on('pageerror', (e) => errors.push('pageerror: ' + e.message)); page.on('console', (m) => { if (m.type() === 'error') errors.push('console: ' + m.text()); });
  await page.goto(`http://localhost:${port}/`); await page.waitForFunction(() => window.__app, null, { timeout: 15000 });
  await page.evaluate(() => { window.__app.ctx.prefs.welcomeSeen = true; }); await page.waitForFunction(() => window.__app.nav.current && window.__app.nav.current.name === 'hub', null, { timeout: 20000 });
  await page.evaluate(async () => {
    const { ctx, nav } = window.__app; const m = await import('/js/engine/models.js');
    for (const [id, t] of [['r1', 'Meatballs'], ['r2', 'Soup']]) await ctx.repo.saveRecipe(m.Recipe({ id, title: t, servings: 4, ingredients: [m.Ingredient({ text: '1 cup flour' })],
      directions: ['Soften for 5 minutes. Set aside and let cool.', 'Chill for 15 minutes, or up to overnight.', 'Brown the meatballs in batches.'].map((x) => m.Direction({ text: x })) }));
    nav.go('detail', { id: 'r1' });
  });
  await page.waitForTimeout(500);
  await page.evaluate(() => window.__app.nav.go('cook', { id: 'r1' })); await page.waitForSelector('[data-testid=cook-card]'); await page.waitForTimeout(400);
  const log = () => page.evaluate(() => window.__log.slice());
  const stepText = () => page.textContent('[data-testid=step-text]');
  const ok = (m) => console.log('ok  - ' + m);

  assert.deepEqual(await log(), []); ok('nothing is spoken or listened to when Cook Mode opens');
  assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'false'); assert.equal(await page.locator('[data-testid=voice-indicator]').count(), 0); ok('voice control is off by default, no indicator');
  assert.equal(await stepText(), 'Soften for 5 minutes. Set aside and let cool.'); assert.equal(await page.textContent('.tr-time'), '5 minutes'); ok('text unchanged; "5 minutes" is marked');

  await page.click('[data-testid=read-playpause]'); await page.waitForTimeout(150);
  assert.ok((await log()).includes('speak:Soften for 5 minut')); ok('play reads the selected step');
  await page.evaluate(() => { const l = window.__log; window.__emit('speechRange', { id: l.length ? 1 : 1, location: 22, length: 3 }); });
  await page.waitForTimeout(100);
  assert.equal(await page.textContent('.tr-spoken'), 'Set'); assert.equal(await stepText(), 'Soften for 5 minutes. Set aside and let cool.'); assert.ok(await page.locator('.tr-reading').count()); ok('spoken word highlighted, text unchanged, step highlighted');
  // (a tap within half a second of "play" belongs to it: tapped twice, the step is read all the same)
  await page.waitForTimeout(450); await page.click('[data-testid=read-playpause]'); await page.waitForTimeout(550); assert.ok((await log()).includes('pause')); await page.click('[data-testid=read-playpause]'); await page.waitForTimeout(100); assert.ok((await log()).includes('resume')); ok('pause / resume');
  await page.click('[data-testid=cook-next]'); await page.waitForTimeout(250);
  assert.ok((await log()).some((x) => x.startsWith('speak:Chill for 15'))); assert.equal(await page.textContent('.tr-time'), '15 minutes'); ok('Next step reads the new step (reading was on)');
  await page.click('[data-testid=read-repeat]'); await page.waitForTimeout(150); assert.equal((await log()).filter((x) => x.startsWith('speak:Chill')).length, 2); ok('repeat reads the step again');

  // microphone: explanation first, then permission, then listening
  await page.click('[data-testid=voice-toggle]'); await page.waitForSelector('.dialog');
  assert.ok((await page.textContent('.dialog')).includes('Voice control lets you say ‘Recipe’ to give cooking commands such as ‘next step’ or ‘repeat that.’ Touch Recipe listens only while Cook Mode is open and voice control is enabled. You can turn it off at any time.'));
  assert.ok(!(await log()).includes('requestPermissions')); ok('explanation shown before any permission request');
  await page.click('.dialog .text-btn:first-child'); await page.waitForTimeout(100); assert.ok(!(await log()).includes('requestPermissions')); assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'false'); ok('"Not now" leaves voice control off and requests nothing');
  await page.click('[data-testid=voice-toggle]'); await page.waitForSelector('.dialog'); await page.click('[data-testid=dialog-confirm]'); await page.waitForSelector('[data-testid=voice-indicator]');
  assert.ok((await log()).includes('requestPermissions') && (await log()).includes('startListening')); assert.ok((await page.textContent('[data-testid=voice-indicator]')).includes('Listening')); ok('Continue requests permission and shows the listening indicator');

  const say = async (t, session = 1, wait = 1150) => { await page.evaluate(([x, n]) => window.__emit('transcript', { text: x, session: n, final: false }), [t, session]); await page.waitForTimeout(wait); };
  const stepNo = () => page.textContent('[data-testid=step-number]');
  const status = () => page.textContent('[data-testid=voice-status]');
  assert.ok((await page.textContent('[data-testid=voice-status]')).includes('Say “Recipe”')); ok('hint shown while listening');
  await page.evaluate(() => window.__emit('inputLevel', { level: 0.6 })); await page.waitForTimeout(100); assert.ok((await page.getAttribute('[data-testid=voice-level] > div', 'style')).includes('60%')); ok('microphone level meter moves');
  await say('next step', 1); assert.equal(await stepNo(), '2'); assert.equal(await page.textContent('[data-testid=voice-heard]'), 'Heard: “next step”'); ok('no wake word: ignored, and what was heard is shown');
  await say('next step Recipe next step'); assert.equal(await page.textContent('[data-testid=step-number]'), '3'); assert.ok((await log()).some((x) => x.startsWith('speak:Brown the')));  ok('"Recipe next step" advances and reads');
  await say('next step Recipe next step Recipe previous step'); assert.equal(await page.textContent('[data-testid=step-number]'), '2'); ok('"Recipe previous step"');
  assert.ok((await status()).includes('Previous step')); ok('accepted command is confirmed on screen');
  // the wake word alone, then the command after a recognition restart (new session)
  await say('Recipe', 2); assert.ok((await status()).includes('Heard “Recipe”')); ok('"Recipe" alone: waiting for a command is shown');
  assert.ok(!(await page.textContent('[data-testid=voice-diag]')).includes('null')); ok('no stray text in the feedback line');
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/cook-voice-armed.png' });
  await page.evaluate(() => window.__emit('listenState', { listening: true, onDevice: true, session: 3 })); await say('next step', 3);
  assert.equal(await stepNo(), '3'); ok('wake word and command as separate phrases, across a recognition restart');
  await say('recipes previous steps', 4); assert.equal(await stepNo(), '2'); ok('"recipes previous steps" (common mis-hearing) works');
  await say('Recipe dance now', 5); assert.ok((await status()).includes('Didn’t understand')); assert.equal(await stepNo(), '2'); ok('an unknown command is reported and does nothing');
  await say('Recipe next step', 6); assert.equal(await stepNo(), '3');
  await say('Recipe previous step', 7); assert.equal(await stepNo(), '2');
  const n = (await log()).filter((x) => x.startsWith('speak:')).length;
  await say('next step Recipe next step Recipe previous step Recipe repeat that'); assert.equal((await log()).filter((x) => x.startsWith('speak:')).length, n + 1); ok('"Recipe repeat that" reads the displayed step again');
  await say('next step Recipe next step Recipe previous step Recipe repeat that Recipe stop'); await page.waitForTimeout(100);
  assert.ok((await log()).slice(-6).includes('stopSpeaking')); assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'true'); ok('"Recipe stop" stops speech, voice control stays on');
  await page.click('[data-testid=cook-prev]'); await page.waitForTimeout(250); const sp = (await log()).filter((x) => x.startsWith('speak:')).length; await page.waitForTimeout(100); assert.equal(sp, (await log()).filter((x) => x.startsWith('speak:')).length); ok('after stop, buttons move without reading until Play');

  // restart after a command, cooldown, stall watchdog
  assert.ok((await log()).includes('restartListening')); ok('recognition restarts after an accepted command');
  assert.ok((await page.textContent('[data-testid=voice-stats]')).includes('commands')); ok('feedback line shows commands / words / restarts');
  const before = await stepNo();
  await say('Recipe next step', 20, 50); await say('Recipe next step Recipe previous step', 20, 50); await page.waitForTimeout(1200);
  assert.notEqual(await stepNo(), before); ok('a second command inside one second is ignored (cannot chain)');
  await page.evaluate(() => window.__emit('inputLevel', { level: 0.3 })); const r0 = (await log()).filter((x) => x === 'restartListening').length;
  await page.waitForTimeout(4600); assert.ok((await log()).filter((x) => x === 'restartListening').length > r0); ok('stalled microphone (no audio levels for 3.5 s) restarts recognition');
  assert.ok((await page.textContent('[data-testid=voice-note]')).includes('stalled')); ok('and says so');
  await page.evaluate(() => window.__emit('inputLevel', { level: 0.3 }));

  // choosing a voice
  await page.click('[data-testid=voice-choose]'); await page.waitForSelector('[data-testid=voice-list]');
  await page.click('[data-testid="voice-preview:v.enh"]'); await page.waitForTimeout(100); assert.ok((await log()).includes('preview:v.enh')); ok('voice preview plays the sample');
  await page.click('[data-testid="voice-pick:v.enh"]'); await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(150);
  await page.click('[data-testid=read-repeat]'); await page.waitForTimeout(200); assert.equal((await log()).filter((x) => x.startsWith('voice:')).pop(), 'voice:v.enh'); ok('the chosen voice is used and remembered');
  assert.equal(await page.evaluate(() => window.__app.ctx.prefs.ttsVoice), 'v.enh');

  // echo cancellation status and setting
  assert.ok((await page.textContent('[data-testid=voice-diag]')).includes('echo cancel on')); ok('feedback line shows echo cancellation is on');
  assert.equal(await page.evaluate(() => window.__startOpts.echoCancel), true);

  // 10-second reset (shortened to 2 s here): swaps recognition when quiet, waits while someone is talking, never while "Recipe" waits for a command
  await page.evaluate(() => { window.__TR_PERIODIC_MS = 2000; });
  let n0 = (await log()).filter((x) => x === 'restartListening').length;
  await page.waitForTimeout(3600); assert.ok((await log()).filter((x) => x === 'restartListening').length > n0); ok('periodic reset happens by itself when quiet');
  n0 = (await log()).filter((x) => x === 'restartListening').length;
  for (let i = 0; i < 11; i++) { await page.evaluate(() => window.__emit('inputLevel', { level: 0.7 })); await page.waitForTimeout(250); }
  assert.equal((await log()).filter((x) => x === 'restartListening').length, n0); ok('no reset while someone is talking (up to twice the interval)');
  await page.waitForTimeout(2300); assert.ok((await log()).filter((x) => x === 'restartListening').length > n0); ok('and it resets as soon as it is quiet again');
  await say('Recipe', 30, 50); n0 = (await log()).filter((x) => x === 'restartListening').length; for (let i = 0; i < 7; i++) { await page.evaluate(() => window.__emit('inputLevel', { level: 0.05 })); await page.waitForTimeout(470); }
  assert.equal((await log()).filter((x) => x === 'restartListening').length, n0); ok('no reset while "Recipe" is waiting for its command');
  await say('Recipe previous step', 30, 1200); await page.evaluate(() => { window.__TR_PERIODIC_MS = 0; });
  await page.click('[data-testid=voice-choose]'); await page.waitForSelector('[data-testid=echo-toggle]');
  assert.ok((await page.textContent('[data-testid=echo-toggle]')).includes('on')); await page.click('[data-testid=echo-toggle]'); await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(500);
  assert.equal(await page.evaluate(() => window.__startOpts.echoCancel), false); assert.ok((await page.textContent('[data-testid=voice-diag]')).includes('echo cancel off')); ok('echo cancellation can be switched off in Voice settings, voice control restarts with it off');
  await page.click('[data-testid=voice-choose]'); await page.waitForSelector('[data-testid=echo-toggle]'); await page.click('[data-testid=echo-toggle]'); await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(500);
  assert.equal(await page.evaluate(() => window.__startOpts.echoCancel), true); assert.equal(await page.evaluate(() => window.__startOpts.retryEcho), true); ok('and back on (asks native to retry after any earlier crash)');

  // interruption + error
  await page.evaluate(() => window.__emit('listenState', { listening: false, reason: 'interrupted' })); await page.waitForTimeout(150);
  assert.ok((await page.textContent('[data-testid=voice-indicator]')).includes('paused')); ok('interruption shows paused');
  await page.evaluate(() => window.__emit('listenState', { listening: true })); await page.waitForTimeout(100); assert.ok((await page.textContent('[data-testid=voice-indicator]')).includes('Listening'));
  await page.evaluate(() => window.__emit('listenState', { listening: false, reason: 'error', message: 'Speech recognition stopped.' })); await page.waitForTimeout(150);
  assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'false'); assert.ok(await page.locator('[data-testid=voice-message]').count()); ok('recognition error turns voice control off with a message');

  // toggle off / remember / exit. Half a second between two taps on the same switch: a quicker one does not take the first back
  await page.click('[data-testid=voice-toggle]'); await page.waitForTimeout(550); assert.equal(await page.locator('.dialog').count(), 0); assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'true'); ok('explanation is not shown a second time');
  await page.click('[data-testid=voice-toggle]'); await page.waitForTimeout(550); assert.ok((await log()).slice(-1)[0] === 'stopListening'); assert.equal(await page.locator('[data-testid=voice-indicator]').count(), 0); ok('toggling off stops listening');
  await page.click('[data-testid=voice-toggle]'); await page.waitForTimeout(150);
  await page.click('[data-testid=read-playpause]'); await page.waitForTimeout(100);
  await page.evaluate(() => window.__app.nav.go('cook', { id: 'r2' })); await page.waitForTimeout(500);
  const tail = (await log()).slice(-6); assert.ok(tail.includes('stopListening') && tail.includes('stopSpeaking')); ok('selecting another recipe stops speech and the microphone');
  await page.waitForSelector('[data-testid=cook-card]'); await page.waitForTimeout(400);
  assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'true'); assert.ok((await page.textContent('[data-testid=voice-indicator]')).includes('Listening')); ok('voice setting remembered for the next Cook Mode');
  await page.evaluate(() => window.__app.nav.go('hub', {}, { root: true })); await page.waitForTimeout(500);
  const l2 = await log(); assert.equal(l2[l2.length - 1] === 'stopListening' || l2.slice(-3).includes('stopListening'), true); ok('leaving Cook Mode releases the microphone');

  // permission denied path
  await page.evaluate(() => { window.__app.ctx.prefs.voiceEnabled = false; window.__app.ctx.prefs.voiceIntroSeen = true; window.__perm('denied'); });
  await page.evaluate(() => window.__app.nav.go('cook', { id: 'r1' })); await page.waitForSelector('[data-testid=cook-card]'); await page.waitForTimeout(300);
  await page.evaluate(() => { window.__log.length = 0; });
  await page.click('[data-testid=voice-toggle]'); await page.waitForTimeout(300);
  assert.ok((await page.textContent('.dialog')).includes('Open Settings') && (await page.textContent('.dialog')).includes('Settings > Touch Recipe')); assert.equal(await page.getAttribute('[data-testid=voice-toggle]', 'aria-pressed'), 'false'); ok('denied permission: voice stays off and offers Settings');
  await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(100); assert.ok((await log()).includes('openSettings'));
  await page.screenshot({ path: (process.env.SHOTS || '/tmp') + '/cook-audio.png' });
  // spoken text is cleaned, the highlight lands on the shown words, the phone does not hear itself, Personal Voice
  await page.evaluate(async () => { const { ctx } = window.__app; const m = await import('/js/engine/models.js'); window.__perm('granted'); ctx.prefs.voiceEnabled = true;
    await ctx.repo.saveRecipe(m.Recipe({ id: 'r3', title: 'Pie', servings: 4, ingredients: [m.Ingredient({ text: '1 cup flour' })], directions: [m.Direction({ text: 'Add ½ cup flour and bake at 350°F for 15-20 min.' }), m.Direction({ text: 'Serve warm.' })] })); window.__app.nav.go('cook', { id: 'r3' }); });
  await page.waitForSelector('[data-testid=cook-card]'); await page.waitForSelector('[data-testid=voice-indicator]'); await page.waitForTimeout(400);
  await page.evaluate(() => { window.__log.length = 0; });
  await page.click('[data-testid=read-playpause]'); await page.waitForTimeout(300);
  const said = (await log()).find((x) => x.startsWith('speak:')); assert.ok(said.includes('Add half a cup flo'), said); ok('the voice is given the cleaned text ("half a cup", not "½ cup")');
  assert.equal(await page.textContent('[data-testid=step-text]'), 'Add ½ cup flour and bake at 350°F for 15-20 min.'); ok('the text on screen is exactly as written');
  const spoken = 'Add half a cup flour and bake at 350 degrees Fahrenheit for 15 to 20 minutes.';
  await page.evaluate(([t]) => window.__emit('speechRange', { id: 1, location: t.indexOf('half'), length: 4 }), [spoken]); await page.waitForTimeout(150);
  assert.equal(await page.textContent('.tr-spoken'), '½ cup'); ok('the highlight is drawn on "½ cup" for the spoken "half a cup"');
  await page.evaluate(([t]) => window.__emit('speechRange', { id: 1, location: t.indexOf('Fahrenheit'), length: 10 }), [spoken]); await page.waitForTimeout(150);
  assert.equal(await page.textContent('.tr-spoken'), '350°F'); ok('and on "350°F" for "350 degrees Fahrenheit"');
  const sayT = async (t, n = 40) => { await page.evaluate(([x, k]) => window.__emit('transcript', { text: x, session: k, final: false }), [t, n]); await page.waitForTimeout(200); };
  await sayT('add half a cup flour and bake at 350 degrees'); assert.equal(await page.textContent('[data-testid=voice-heard]'), 'Heard: “(the phone’s own voice)”'); ok('while it reads, its own voice is not shown as what you said');
  await sayT('add half a cup flour and bake at 350 degrees recipe stop'); await page.waitForTimeout(250);
  assert.equal(await page.textContent('[data-testid=voice-heard]'), 'Heard: “recipe stop”'); assert.ok((await log()).slice(-8).includes('stopSpeaking')); ok('"Recipe, stop" is still heard in the middle of the phone\'s own voice');
  await page.click('[data-testid=voice-choose]'); await page.waitForSelector('[data-testid=personal-use]'); ok('the Voice picker offers Personal Voice when iOS has not been asked yet');
  await page.click('[data-testid=personal-use]'); await page.waitForFunction(() => document.querySelectorAll('.dialog').length >= 2); assert.ok((await page.locator('.dialog').last().textContent()).includes('Personal Voice lets Touch Recipe')); await page.locator('.dialog [data-testid=dialog-confirm]').last().click(); await page.waitForSelector('[data-testid="voice-pick:v.me"]');
  assert.ok((await log()).includes('requestPersonalVoice')); assert.ok((await page.textContent('[data-testid="voice-pick:v.me"]')).includes('Your Personal Voice')); ok('after allowing it, the Personal Voice is listed first and can be previewed and chosen');
  await page.click('[data-testid="voice-pick:v.me"]'); await page.click('[data-testid=dialog-confirm]'); await page.waitForTimeout(200); assert.equal(await page.evaluate(() => window.__app.ctx.prefs.ttsVoice), 'v.me');
  await page.evaluate(() => { window.__hp = true; }); await page.click('[data-testid=voice-toggle]'); await page.waitForTimeout(200); await page.click('[data-testid=voice-toggle]'); await page.waitForSelector('[data-testid=voice-diag]'); await page.waitForTimeout(300);
  assert.ok((await page.textContent('[data-testid=voice-diag]')).includes('headphones (no echo)')); ok('with headphones the feedback line says no echo cancellation is needed');
  assert.deepEqual(errors, [], errors.join('\n'));
  await browser.close(); srv.close(); console.log('cook audio e2e passed');
})().catch((e) => { console.error('FAILED', e.message || e); process.exit(1); });
