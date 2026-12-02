// Port of ui/screens/CookScreen.kt: step-by-step Cook Mode with a wall-clock timer that survives leaving the screen.
import { h, mount } from '../ui/dom.js';
import { ScrollPage } from '../ui/page.js';
import { Routes } from '../ui/nav.js';
import { dialog, photoImg, bigButton } from '../ui/widgets.js';
import * as Q from '../engine/quantity.js';
import * as T from '../engine/timer.js';
import { notifier, keepAwake } from '../data/notify.js';
import { segments } from '../engine/voicecmd.js';
import { createCookAudio } from './cookaudio.js';

export function cookScreen(params, ctx, nav) {
  const id = params.id;
  const clock = () => ctx.clock ? ctx.clock() : Date.now();
  let ui = null, missing = false, ticker = null, stopAwake = null, alive = true, timeUpShown = false;

  const persist = (u) => ctx.repo.saveCookSession({ recipeId: id, stepIndex: u.index, completed: [...u.completed].sort((a, b) => a - b), timer: u.timer, timerStep: u.timerStep, finished: u.finished });
  const update = (f) => { if (!ui) return; ui = f(ui); persist(ui); render(); };
  const busy = (u) => T.timerRunning(u.timer) || (T.timerConfigured(u.timer) && u.timer.remainingMs > 0 && u.timer.remainingMs < u.timer.totalMs);
  const carry = (u, to) => (busy(u) ? [u.timer, u.timerStep] : [T.withDuration(u.steps[to].timerSeconds), to]);

  const vm = {
    next() { if (ui.index >= ui.steps.length - 1) { update((x) => ({ ...x, completed: new Set([...x.completed, x.index]) })); return true; }
      update((x) => { const to = x.index + 1; const [t, ts] = carry(x, to); return { ...x, index: to, completed: new Set([...x.completed, x.index]), timer: t, timerStep: ts }; }); return false; },
    prev() { update((x) => { if (x.index === 0) return x; const to = x.index - 1; const [t, ts] = carry(x, to); return { ...x, index: to, timer: t, timerStep: ts }; }); },
    jump(i) { update((x) => { const [t, ts] = carry(x, i); return { ...x, index: i, timer: t, timerStep: ts }; }); },
    startPause() { let out = null; update((x) => { const t = T.timerRunning(x.timer) ? T.pause(x.timer, clock()) : T.start(x.timer, clock()); out = t; return { ...x, timer: t, timerStep: T.timerRunning(x.timer) ? x.timerStep : x.index }; }); return out; },
    reset() { update((x) => ({ ...x, timer: T.reset(x.timer), timerStep: x.index })); },
    setDuration(s) { update((x) => ({ ...x, timer: T.withDuration(s), timerStep: x.index })); },
    timerFinished() { update((x) => ({ ...x, timer: { ...x.timer, remainingMs: 0, endAtMs: null } })); },
    finish() { const u = ui; ui = { ...u, finished: true }; ctx.repo.saveCookSession({ recipeId: id, stepIndex: u.index, completed: [...u.completed], timer: T.CookTimer(), timerStep: u.timerStep, finished: true }); },
  };

  const scheduleAlarm = (t) => { if (!ui) return; if (t?.endAtMs != null) notifier.schedule(id, `${ui.recipe.title} — step ${ui.timerStep + 1} timer is done`, t.endAtMs); else notifier.cancel(id); };
  const toggleTimer = async () => {
    if (!T.timerConfigured(ui.timer)) return durationDialog();
    if (T.timerRunning(ui.timer)) return scheduleAlarm(vm.startPause());
    if (!ctx.prefs.notifAsked && (await notifier.shouldExplain())) {
      dialog({ title: 'Timer alerts', text: 'Touch Recipe can notify you when a timer finishes, even if the screen is off or you switch apps. iOS will ask for permission to show notifications. You can also keep going without it; the timer still works while this screen is open.',
        confirm: 'Continue', cancel: 'Not now',
        onConfirm: async () => { ctx.prefs.notifAsked = true; await notifier.request(); scheduleAlarm(vm.startPause()); },
        onCancel: () => { ctx.prefs.notifAsked = true; scheduleAlarm(vm.startPause()); } });
      return;
    }
    scheduleAlarm(vm.startPause());
  };

  const pressTimer = () => {
    if (!ui) return;
    if (T.timerConfigured(ui.timer) && !T.timerRunning(ui.timer) && T.remaining(ui.timer, clock()) === 0 && ui.timer.remainingMs === 0) { vm.reset(); scheduleAlarm(vm.startPause()); } else toggleTimer();
  };

  const page = ScrollPage({ title: 'Cook Mode', slot: 'page_13', testid: 'cook', onBack: () => { if (!ui) nav.backOr(Routes.HUB); else nav.backOr(Routes.DETAIL, { id }); } });
  const art = { el: page.el, destroy: null, stage: { parentElement: page.el } };
  // Navigation returns 'moved' | 'same' | 'finish'; when the step changes the old step is silenced and, while reading is on, the new one is read aloud.
  const goNext = () => {
    if (!ui) return 'same';
    const before = ui.index;
    if (vm.next()) { dialog({ title: 'All steps done', text: 'Nice cooking! Finish this session, or stay and review the steps.', confirm: 'Finish', cancel: 'Keep reviewing', onConfirm: () => { vm.finish(); notifier.cancel(id); nav.backOr(Routes.DETAIL, { id }); } }); return 'finish'; }
    if (ui.index !== before) { audio.stepChanged(); return 'moved'; }
    return 'same';
  };
  const goPrev = () => { if (!ui) return 'same'; const before = ui.index; vm.prev(); if (ui.index !== before) { audio.stepChanged(); return 'moved'; } return 'same'; };
  const goJump = (i) => { if (!ui) return; const before = ui.index; vm.jump(i); if (ui.index !== before) audio.stepChanged(); };
  const curStep = () => ui.steps[Math.min(Math.max(ui.index, 0), ui.steps.length - 1)];
  // Direction text is never rewritten: it is only cut into pieces so time amounts (and the word being read) can be styled.
  const textNodes = (text, hl = null) => segments(text, hl).map((p) => (p.time || p.spoken ? h('span', { class: `${p.time ? 'tr-time' : ''}${p.spoken ? ' tr-spoken' : ''}`.trim() }, p.text) : p.text));
  const audio = createCookAudio({ prefs: ctx.prefs, stepText: () => curStep().text, actions: { next: goNext, previous: goPrev },
    onChange: () => { if (alive && ui) render(); },
    onDiag: () => { const el = page.body.querySelector('[data-testid=voice-diag]'); if (alive && ui && el) el.replaceChildren(...diagNodes().filter(Boolean)); },
    onRange: () => { const el = page.body.querySelector('[data-testid=step-text]'); if (alive && ui && el) el.replaceChildren(...textNodes(curStep().text, audio.wordRange)); } });
  const onRoute = () => audio.destroy();   // any later route change means this screen is being left: silence and release the microphone now
  setTimeout(() => { if (alive) document.addEventListener('route', onRoute); }, 0);
  const live = { clock: null, timerText: null, label: null };

  function durationDialog() {
    const cur = Math.floor(ui.timer.totalMs / 1000);
    const min = h('input', { class: 'field', type: 'text', inputmode: 'numeric', pattern: '[0-9]*', 'data-testid': 'timer-minutes', 'aria-label': 'Minutes', placeholder: 'Minutes', value: Math.floor(cur / 60) > 0 ? String(Math.floor(cur / 60)) : '' });
    const sec = h('input', { class: 'field', type: 'text', inputmode: 'numeric', pattern: '[0-9]*', 'data-testid': 'timer-seconds', 'aria-label': 'Seconds', placeholder: 'Seconds', value: cur % 60 > 0 ? String(cur % 60) : '' });
    [min, sec].forEach((i) => i.addEventListener('input', () => { i.value = i.value.replace(/\D/g, '').slice(0, i === min ? 3 : 2); }));
    let dlg;
    const content2 = h('div', null, h('p', null, 'Set how long this step should be timed. Leave both empty for no timer.'), h('div', { style: 'display:flex;gap:8px' }, min, sec),
      cur > 0 ? h('button', { class: 'text-btn', type: 'button', onclick: () => { vm.reset(); notifier.cancel(id); dlg.close(); } }, `Reset to ${T.formatMs(cur * 1000)}`) : null);
    dlg = dialog({ title: 'Step timer', content: content2, confirm: 'Set', onConfirm: () => { const total = (parseInt(min.value, 10) || 0) * 60 + (parseInt(sec.value, 10) || 0); vm.setDuration(total > 0 ? total : null); notifier.cancel(id); } });
  }

  function ingredientsSection(u) {
    const ingredients = ctx.repo.recipe(id)?.ingredients ?? u.recipe.ingredients;
    const factor = Q.factor(u.recipe.servings, params.servings);
    return h('section', { class: 'sp-sec', 'data-testid': 'cook-ingredients', 'data-art-slot': 'cook_ingredients' }, h('h2', { class: 'sp-h2' }, 'Ingredients'),
      !ingredients.length ? h('div', { class: 'sp-warn' }, 'This recipe has no ingredients listed.') : null,
      ...ingredients.map((ing) => {
        if (ing.header) return h('div', { role: 'heading', 'aria-level': '3', style: 'padding-top:8px;font-weight:700;color:var(--forest)' }, ing.text);
        const shown = Q.tidyAmounts(Q.scale(ing.text, factor));
        const toggle = () => ctx.repo.updateIngredients(id, (l) => l.map((x) => (x.id === ing.id ? { ...x, checked: !x.checked } : x)));
        return h('div', { role: 'checkbox', tabindex: '0', 'aria-checked': String(ing.checked), 'aria-label': shown, 'data-testid': `cook-ing:${ing.id}`, class: 'sp-line', style: 'cursor:pointer', onclick: toggle, onkeydown: (e) => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); toggle(); } } },
          h('div', { style: `width:26px;height:26px;flex:none;border-radius:6px;border:2px solid var(--forest);background:${ing.checked ? 'var(--forest)' : 'transparent'};color:var(--cream);display:flex;align-items:center;justify-content:center;font-weight:700` }, ing.checked ? '✓' : ''),
          h('div', { style: ing.checked ? 'text-decoration:line-through;opacity:.7' : '' }, shown));
      }));
  }
  const drawIngredients = () => { if (!ui || !alive) return; const old = page.body.querySelector('[data-testid=cook-ingredients]'); if (old) old.replaceWith(ingredientsSection(ui)); };

  const ICONS = {
    play: '<path d="M8 5v14l11-7z" fill="currentColor"/>', pause: '<path d="M7 5h4v14H7zM13 5h4v14h-4z" fill="currentColor"/>',
    repeat: '<path d="M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>',
    mic: '<rect x="9" y="3" width="6" height="12" rx="3" fill="currentColor"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>',
    micOff: '<rect x="9" y="3" width="6" height="12" rx="3" fill="currentColor"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/><path d="M3.5 3.5l17 17" stroke="var(--surface,#FBF4E6)" stroke-width="5" stroke-linecap="round"/><path d="M3.5 3.5l17 17" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/>',
  };
  const icon = (n) => h('span', { class: 'tr-icon', 'aria-hidden': 'true', html: `<svg viewBox="0 0 24 24" width="24" height="24" focusable="false">${ICONS[n]}</svg>` });
  const audioBtn = (name, label, onclick, testid, pressed = null) => h('button', { type: 'button', class: 'tr-audio-btn', 'aria-label': label, 'aria-pressed': pressed, 'data-testid': testid, onclick }, icon(name));
  /** What voice control is doing right now: the status, what was heard (shown here only, never stored), the microphone level and the recognizer mode. */
  function diagNodes() {
    const st = audio.state;
    return [
      h('div', { class: `tr-status ${st.statusKind}`, role: 'status', 'aria-live': 'polite', 'data-testid': 'voice-status' }, st.status || (st.listening ? 'Say “Recipe”, then “next step”, “repeat that” or “previous step”' : '')),
      h('div', { class: 'tr-heard', 'data-testid': 'voice-heard' }, st.heard ? `Heard: “${st.heard}”` : 'Heard: nothing yet'),
      h('div', { class: 'tr-meter-row' }, h('span', { class: 'tr-meter-label' }, 'Mic'), h('div', { class: 'tr-meter', role: 'img', 'aria-label': `Microphone level ${Math.round(st.level * 100)} percent`, 'data-testid': 'voice-level' }, h('div', { style: `width:${Math.round(Math.min(1, st.level) * 100)}%` })),
        h('span', { class: 'tr-meter-label' }, `${st.onDevice === false ? 'Apple’s speech servers' : st.onDevice ? 'On this iPhone' : ''}${st.headphones ? ' · headphones (no echo)' : st.echo != null ? ` · echo cancel ${st.echo ? 'on' : 'off'}` : ''}`)),
      h('div', { class: 'tr-meter-label', 'data-testid': 'voice-stats' }, `${st.commands} command${st.commands === 1 ? '' : 's'} · ${st.words} words in this pass · ${st.restarts} restart${st.restarts === 1 ? '' : 's'}`),
      st.note ? h('div', { class: 'tr-note', 'data-testid': 'voice-note' }, st.note) : null,
    ];
  }
  /** Read-aloud controls (play/pause, repeat, microphone toggle) and the live listening indicator. */
  function audioRow() {
    const st = audio.state, speaking = st.speech === 'speaking';
    return h('div', { class: 'tr-audio', 'data-testid': 'cook-audio' },
      h('div', { class: 'tr-audio-row' },
        audio.supported ? audioBtn(speaking ? 'pause' : 'play', speaking ? 'Pause reading' : st.speech === 'paused' ? 'Resume reading' : 'Read this step aloud', () => audio.playPause(), 'read-playpause') : null,
        audio.supported ? audioBtn('repeat', 'Repeat this step', () => audio.repeat(), 'read-repeat') : null,
        audioBtn(st.voiceOn ? 'mic' : 'micOff', st.voiceOn ? 'Voice control on. Double tap to turn off' : 'Voice control off. Double tap to turn on', () => audio.toggleVoice(), 'voice-toggle', String(st.voiceOn)),
        audio.canChooseVoice ? h('button', { class: 'text-btn tr-voice-btn', type: 'button', 'data-testid': 'voice-choose', onclick: () => audio.chooseVoice() }, 'Voice') : null,
        st.voiceOn ? h('div', { class: `tr-listen${st.listening ? ' on' : ''}`, role: 'status', 'aria-live': 'polite', 'data-testid': 'voice-indicator' }, h('span', { class: 'tr-dot', 'aria-hidden': 'true' }), st.listening ? 'Listening for “Recipe”' : 'Voice control paused') : null),
      st.voiceOn ? h('div', { class: 'tr-diag', 'data-testid': 'voice-diag' }, ...diagNodes()) : null,
      st.message ? h('div', { class: 'tr-msg', role: 'status', 'data-testid': 'voice-message' }, st.message, h('button', { class: 'text-btn', type: 'button', onclick: () => audio.dismissMessage() }, 'OK')) : null);
  }

  function render() {
    live.clock = live.label = null;
    if (missing) { mount(page.body, h('div', { class: 'sp-warn' }, h('strong', null, 'Nothing to cook yet. '), 'This recipe has no directions. Add some in the recipe, then Cook Mode can guide you step by step.')); return; }
    if (!ui) return;
    const u = ui, step = u.steps[Math.min(Math.max(u.index, 0), u.steps.length - 1)];
    page.setTitle(u.recipe.title.trim() || 'Cook Mode');
    let timerRow;
    if (T.timerConfigured(u.timer)) {
      live.label = h('span', { 'data-testid': 'timer-label', style: 'font-weight:700' });
      live.clock = h('span', { 'data-testid': 'clock-face', style: 'margin-left:14px;font-weight:700;font-size:30px;font-variant-numeric:tabular-nums' });
      timerRow = h('div', null, h('div', { class: 'row-line', style: 'gap:0;flex-wrap:wrap;align-items:center' },
        h('button', { type: 'button', 'data-testid': 'timer-button', style: 'min-height:48px;border:0;border-radius:14px;background:#CF4A27;color:#FFF4E0;padding:8px 20px;cursor:pointer;font-size:17px', onclick: pressTimer }, live.label), live.clock,
        h('button', { class: 'text-btn', type: 'button', 'data-testid': 'timer-change', style: 'color:var(--forest)', onclick: durationDialog }, 'Change')),
        u.timerStep !== u.index ? h('div', { style: 'color:var(--forest);font-weight:600' }, `(timer from step ${u.timerStep + 1})`) : null);
    } else timerRow = h('button', { class: 'text-btn', type: 'button', 'data-testid': 'timer-add', style: 'color:var(--forest);font-weight:600;padding:0', onclick: durationDialog }, '⏱ Add a timer');
    const progress = u.completed.size / u.steps.length;
    const last = u.index >= u.steps.length - 1;
    // the current step stays pinned at the top while the whole recipe scrolls underneath
    const card = h('div', { class: 'sp-line', style: 'position:sticky;top:0;z-index:3;flex-direction:column;background:var(--surface,#FBF4E6);box-shadow:0 4px 12px rgba(0,0,0,.12)', 'data-testid': 'cook-card', 'data-art-slot': 'cook_step' },
      h('div', { role: 'text', 'aria-label': `Step ${u.index + 1} of ${u.steps.length}`, style: 'font-weight:700;color:var(--forest)' }, `Step ${u.index + 1} of ${u.steps.length}`),
      h('div', { class: 'row-line', style: 'gap:0;align-items:center' }, h('div', { 'data-testid': 'step-number', style: 'font-family:var(--display);font-weight:700;font-size:48px;color:var(--tomato);line-height:1.1' }, String(u.index + 1)),
        u.completed.has(u.index) ? h('div', { 'data-testid': 'step-done', style: 'margin-left:8px;color:var(--forest);font-weight:700' }, '✓ done') : null),
      h('div', { 'data-testid': 'step-text', class: audio.stepHighlighted ? 'tr-reading' : '', style: 'font-size:calc(24px * var(--ts));line-height:1.35' }, ...textNodes(step.text, audio.wordRange)), audioRow(), timerRow,
      h('div', { role: 'progressbar', 'aria-valuemin': '0', 'aria-valuemax': '100', 'aria-valuenow': String(Math.round(progress * 100)), 'aria-label': `${u.completed.size} of ${u.steps.length} steps completed`, 'data-testid': 'cook-progress', style: 'height:8px;border-radius:4px;background:var(--cream-deep);overflow:hidden;width:100%' }, h('div', { style: `height:100%;width:${progress * 100}%;background:var(--tomato)` })),
      h('div', { class: 'sheet-row', style: 'width:100%' }, bigButton('Previous', () => goPrev(), { primary: false, disabled: u.index === 0, testid: 'cook-prev' }), bigButton(last ? 'Finish cooking' : 'Next step', goNext, { testid: 'cook-next' })));
    for (const [k] of [['prev'], ['next']]) { const b = card.querySelector(k === 'prev' ? '[data-testid=cook-prev]' : '[data-testid=cook-next]'); b.dataset.art = k; }
    // every step is listed so the whole method can be read by scrolling; tap one to jump to it
    let n = 0;
    const steps = h('section', { class: 'sp-sec', 'data-art-slot': 'cook_steps', 'data-testid': 'step-list' }, h('h2', { class: 'sp-h2' }, 'All steps'),
      ...ctx.repo.getRecipe(id).directions.map((d) => {
        if (d.header) return h('div', { role: 'heading', 'aria-level': '3', style: 'font-weight:700;color:var(--forest);padding-top:6px' }, d.text);
        const i = n++;
        return h('button', { type: 'button', class: `sp-line${i === u.index ? ' selected' : ''}`, style: 'text-align:left;width:100%;cursor:pointer', 'aria-current': i === u.index ? 'step' : null, 'data-testid': `jump:${i}`, onclick: () => goJump(i) },
          h('strong', { style: 'flex:none;min-width:2ch' }, `${i + 1}.`), h('span', null, ...textNodes(d.text)), u.completed.has(i) ? h('span', { 'aria-label': 'done', style: 'margin-left:auto;color:var(--forest)' }, '✓') : null);
      }));
    const keep = page.body.scrollTop;
    mount(page.body, card, ingredientsSection(u), steps);
    page.body.scrollTop = keep;
    tick();
  }

  function tick() {
    if (!ui) return;
    const now = clock(), u = ui, rem = T.remaining(u.timer, now);
    if (live.clock) {
      live.clock.textContent = T.formatMs(u.timer.endAtMs != null || u.timer.remainingMs > 0 ? rem : u.timer.totalMs);
      live.label.textContent = T.timerRunning(u.timer) ? 'Pause timer' : rem === 0 && u.timer.remainingMs === 0 ? 'Restart timer' : u.timer.remainingMs > 0 && u.timer.remainingMs < u.timer.totalMs ? 'Resume timer' : 'Start timer';
    }
    if (T.timerRunning(u.timer) && rem === 0 && !timeUpShown) {
      timeUpShown = true; vm.timerFinished(); notifier.cancel(id);
      if (ctx.prefs.timerVibrate) notifier.buzz();
      dialog({ title: "Time's up!", text: `The timer for step ${u.timerStep + 1} has finished.`, confirm: 'Reset timer', cancel: 'OK', onConfirm: () => { timeUpShown = false; vm.reset(); }, onCancel: () => { timeUpShown = false; } });
    }
  }

  (async () => {
    const r = ctx.repo.getRecipe(id);
    const steps = r ? r.directions.filter((d) => !d.header) : [];
    if (!r || !steps.length) { missing = true; render(); return; }
    const s = ctx.repo.cookSession(id);
    if (s && !s.finished) ui = { recipe: r, steps, index: Math.min(Math.max(s.stepIndex, 0), steps.length - 1), completed: new Set((s.completed || []).filter((i) => i < steps.length)), timer: s.timer, timerStep: s.timerStep, finished: false };
    else { ui = { recipe: r, steps, index: 0, completed: new Set(), timer: T.withDuration(steps[0].timerSeconds), timerStep: 0, finished: false }; persist(ui); }
    render();
    audio.resumeIfEnabled();
    // a timer that ran out while the app was away shows as finished right away
    tick();
  })();
  ticker = setInterval(() => { if (alive) tick(); }, 250);
  stopAwake = ctx.prefs.keepAwake ? keepAwake(true) : null;
  const unRepo = ctx.repo.subscribe(() => { if (alive && art.el.isConnected && ui) drawIngredients(); });
  art.destroy = () => { alive = false; document.removeEventListener('route', onRoute); audio.destroy(); clearInterval(ticker); stopAwake && stopAwake(); unRepo(); };
  return art;
}
