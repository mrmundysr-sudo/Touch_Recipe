// Port of ui/screens/CookScreen.kt: step-by-step Cook Mode with a wall-clock timer that survives leaving the screen.
import * as Planner from '../engine/planner.js';
import { h, mount } from '../ui/dom.js';
import { ScrollPage } from '../ui/page.js';
import { Routes } from '../ui/nav.js';
import { dialog, photoImg, bigButton } from '../ui/widgets.js';
import * as Q from '../engine/quantity.js';
import * as T from '../engine/timer.js';
import { notifier, keepAwake } from '../data/notify.js';
import { segments } from '../engine/voicecmd.js';
import { createCookAudio } from './cookaudio.js';
import { largestFit, limitsFor, LINE_HEIGHT } from '../engine/stepfit.js';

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
    finish() { const u = ui; ui = { ...u, finished: true }; ctx.repo.markCooked(id, Planner.today()); ctx.repo.saveCookSession({ recipeId: id, stepIndex: u.index, completed: [...u.completed], timer: T.CookTimer(), timerStep: u.timerStep, finished: true }); },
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
    onRange: () => { const el = page.body.querySelector('[data-testid=step-text]'); if (alive && ui && el) { el.replaceChildren(...textNodes(curStep().text, audio.wordRange)); keepSpokenInView(); } } });
  const onRoute = () => audio.destroy();   // any later route change means this screen is being left: silence and release the microphone now
  setTimeout(() => { if (alive) document.addEventListener('route', onRoute); }, 0);
  const live = { clock: null, timerText: null, label: null };
  let diagOpen = false, shownIndex = -1, lastStepTouch = 0, lastListTouch = 0, ro = null;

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
      h('button', { type: 'button', class: `tr-status ${st.statusKind}`, role: 'status', 'aria-live': 'polite', 'aria-expanded': String(diagOpen), 'aria-label': 'Voice control status. Double tap for details', 'data-testid': 'voice-status',
        onclick: () => { diagOpen = !diagOpen; const d = page.body.querySelector('[data-testid=voice-diag]'); if (d) { d.classList.toggle('open', diagOpen); d.querySelector('[data-testid=voice-status]')?.setAttribute('aria-expanded', String(diagOpen)); fitStep(); } } },
        st.status || (st.listening ? 'Say “Recipe”, then “next step”, “repeat that” or “previous step”' : '')),
      h('div', { class: 'tr-heard', 'data-testid': 'voice-heard' }, st.heard ? `Heard: “${st.heard}”` : 'Heard: nothing yet'),
      h('div', { class: 'tr-meter-row' }, h('span', { class: 'tr-meter-label' }, 'Mic'), h('div', { class: 'tr-meter', role: 'img', 'aria-label': `Microphone level ${Math.round(st.level * 100)} percent`, 'data-testid': 'voice-level' }, h('div', { style: `width:${Math.round(Math.min(1, st.level) * 100)}%` })),
        h('span', { class: 'tr-meter-label' }, `${st.onDevice === false ? 'Apple’s speech servers' : st.onDevice ? 'On this iPhone' : ''}${st.headphones ? ' · headphones (no echo)' : st.echo != null ? ` · echo cancel ${st.echo ? 'on' : 'off'}` : ''}`)),
      h('div', { class: 'tr-meter-label', 'data-testid': 'voice-stats' }, `${st.commands} command${st.commands === 1 ? '' : 's'} · ${st.words} words in this pass · ${st.restarts} restart${st.restarts === 1 ? '' : 's'}`),
      st.note ? h('div', { class: 'tr-note', 'data-testid': 'voice-note' }, st.note) : null,
    ];
  }
  /** Read-aloud controls (play/pause, repeat, microphone toggle) and the live listening indicator. */
  function audioRow(inline = null) {
    const st = audio.state, speaking = st.speech === 'speaking';
    return h('div', { class: 'tr-audio', 'data-testid': 'cook-audio' },
      h('div', { class: 'tr-audio-row' },
        audio.supported ? audioBtn(speaking ? 'pause' : 'play', speaking ? 'Pause reading' : st.speech === 'paused' ? 'Resume reading' : 'Read this step aloud', () => audio.playPause(), 'read-playpause') : null,
        audio.supported ? audioBtn('repeat', 'Repeat this step', () => audio.repeat(), 'read-repeat') : null,
        audioBtn(st.voiceOn ? 'mic' : 'micOff', st.voiceOn ? 'Voice control on. Double tap to turn off' : 'Voice control off. Double tap to turn on', () => audio.toggleVoice(), 'voice-toggle', String(st.voiceOn)),
        audio.canChooseVoice ? h('button', { class: 'text-btn tr-voice-btn', type: 'button', 'data-testid': 'voice-choose', onclick: () => audio.chooseVoice() }, 'Voice') : null,
        inline,
        st.voiceOn ? h('div', { class: `tr-listen${st.listening ? ' on' : ''}`, role: 'status', 'aria-live': 'polite', 'data-testid': 'voice-indicator' }, h('span', { class: 'tr-dot', 'aria-hidden': 'true' }), st.listening ? 'Listening for “Recipe”' : 'Voice control paused') : null),
      st.voiceOn ? h('div', { class: `tr-diag${diagOpen ? ' open' : ''}`, 'data-testid': 'voice-diag' }, ...diagNodes()) : null,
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
    const compact = (window.innerHeight || 800) < 700;
    // two equal halves under the title bar: the step being read on top (as large as it can be and still fit), the whole recipe below; each scrolls on its own
    const stepText = h('div', { 'data-testid': 'step-text', class: `cook-stepinner${audio.stepHighlighted ? ' tr-reading' : ''}` }, ...textNodes(step.text, audio.wordRange));
    const scroller = h('div', { class: 'cook-steptext', 'data-testid': 'step-scroll', tabindex: '-1' }, stepText);
    const bar = h('i', { class: 'cook-scrollbar', 'aria-hidden': 'true' });
    const stepWrap = h('div', { class: 'cook-stepwrap', 'data-testid': 'step-wrap' }, scroller, bar);
    for (const ev of ['touchstart', 'pointerdown', 'wheel']) scroller.addEventListener(ev, () => { lastStepTouch = Date.now(); }, { passive: true });
    scroller.addEventListener('scroll', updateBar, { passive: true });
    const headRow = h('div', { class: 'cook-head' },
      h('div', { role: 'text', 'aria-label': `Step ${u.index + 1} of ${u.steps.length}`, class: 'cook-head-txt' }, h('span', { class: 'cook-head-word' }, 'Step '), h('b', { 'data-testid': 'step-number', class: 'cook-num' }, String(u.index + 1)), h('span', null, ` of ${u.steps.length}`)),
      u.completed.has(u.index) ? h('div', { 'data-testid': 'step-done', class: 'cook-done' }, '✓ done') : null);
    const prog = h('div', { role: 'progressbar', 'aria-valuemin': '0', 'aria-valuemax': '100', 'aria-valuenow': String(Math.round(progress * 100)), 'aria-label': `${u.completed.size} of ${u.steps.length} steps completed`, 'data-testid': 'cook-progress', class: 'cook-progress' },
      h('div', { style: `width:${Math.round(progress * 100)}%;height:100%;background:var(--tomato)` }));
    const head = h('div', { class: 'cook-headwrap' }, headRow, prog);
    const nav2 = h('div', { class: 'cook-nav' }, bigButton('Previous', () => goPrev(), { primary: false, disabled: u.index === 0, testid: 'cook-prev' }), bigButton(last ? 'Finish cooking' : 'Next step', goNext, { testid: 'cook-next' }));
    for (const k of ['prev', 'next']) nav2.querySelector(`[data-testid=cook-${k}]`).dataset.art = k;
    // the controls stay pinned at the bottom of this half
    const controls = h('div', { class: 'cook-controls' }, audioRow(!T.timerConfigured(u.timer) ? timerRow : null), T.timerConfigured(u.timer) ? timerRow : null, nav2);
    const top = h('div', { class: `cook-top${compact ? ' compact' : ''}`, 'data-testid': 'cook-card', 'data-art-slot': 'cook_step' }, head, stepWrap, controls);
    // the bottom half: the whole recipe (times and servings, every ingredient, every step, notes); tap a step to jump to it
    let n = 0;
    const r = ctx.repo.getRecipe(id);
    const mins = (m) => (m == null ? null : m >= 60 ? `${Math.floor(m / 60)} hr${m % 60 ? ` ${m % 60} min` : ''}` : `${m} min`);
    const facts = [r.prepMinutes != null ? `Prep ${mins(r.prepMinutes)}` : null, r.cookMinutes != null ? `Cook ${mins(r.cookMinutes)}` : null, (r.totalMinutes ?? ((r.prepMinutes || r.cookMinutes) ? (r.prepMinutes || 0) + (r.cookMinutes || 0) : null)) != null ? `Total ${mins(r.totalMinutes ?? ((r.prepMinutes || 0) + (r.cookMinutes || 0)))}` : null, (params.servings || r.servings) ? `Serves ${params.servings || r.servings}` : null].filter(Boolean);
    const steps = h('section', { class: 'sp-sec', 'data-art-slot': 'cook_steps', 'data-testid': 'step-list' }, h('h2', { class: 'sp-h2' }, 'Directions'),
      ...r.directions.map((d) => {
        if (d.header) return h('div', { role: 'heading', 'aria-level': '3', style: 'font-weight:700;color:var(--forest);padding-top:6px' }, d.text);
        const i = n++;
        return h('button', { type: 'button', class: `sp-line${i === u.index ? ' selected' : ''}`, style: 'text-align:left;width:100%;cursor:pointer', 'aria-current': i === u.index ? 'step' : null, 'data-testid': `jump:${i}`, onclick: () => goJump(i) },
          h('strong', { style: 'flex:none;min-width:2ch' }, `${i + 1}.`), h('span', null, ...textNodes(d.text)), u.completed.has(i) ? h('span', { 'aria-label': 'done', style: 'margin-left:auto;color:var(--forest)' }, '✓') : null);
      }));
    const bottom = h('div', { class: 'cook-bottom', 'data-testid': 'cook-bottom' },
      h('div', { class: 'cook-recipehead' }, h('div', { class: 'cook-recipetitle' }, u.recipe.title.trim() || 'Recipe'), facts.length ? h('div', { class: 'cook-facts' }, facts.join(' · ')) : null),
      ingredientsSection(u), steps, (r.notes || '').trim() ? h('section', { class: 'sp-sec', 'data-testid': 'cook-notes' }, h('h2', { class: 'sp-h2' }, 'Notes'), h('div', { style: 'white-space:pre-wrap;line-height:1.4' }, r.notes.trim())) : null);
    for (const ev of ['touchstart', 'pointerdown', 'wheel']) bottom.addEventListener(ev, () => { lastListTouch = Date.now(); }, { passive: true });
    const oldBottom = page.body.querySelector('.cook-bottom'), keep = oldBottom ? oldBottom.scrollTop : 0, oldStep = page.body.querySelector('[data-testid=step-scroll]');
    const sameStep = shownIndex === u.index && oldStep ? oldStep.scrollTop : 0;
    page.body.classList.add('cook-split');
    mount(page.body, top, bottom);
    bottom.scrollTop = keep;
    if (shownIndex !== u.index) {
      // a new step: its place in the list is brought into view, unless the list was being scrolled by hand a moment ago
      const target = bottom.querySelector(`[data-testid="jump:${u.index}"]`);
      if (shownIndex !== -1 && target && Date.now() - lastListTouch > 4000) bottom.scrollTop = Math.max(0, target.offsetTop - bottom.clientHeight / 3);
      shownIndex = u.index;
    }
    fitStep(); scroller.scrollTop = sameStep; updateBar();
    if (ro) ro.disconnect();
    if (typeof ResizeObserver !== 'undefined') { ro = new ResizeObserver(() => fitStep()); ro.observe(stepWrap); }
    tick();
  }

  /** Chooses the font size of the step: the largest whole size (44 down to 22 at Normal text, scaled by the Text size setting) at which all of it fits; otherwise the smallest, and it scrolls. */
  function fitStep() {
    const scroller = page.body.querySelector('[data-testid=step-scroll]'); if (!scroller || !scroller.clientHeight) return;
    const ts = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--ts')) || 1;
    const { min, max } = limitsFor(ts);
    scroller.style.lineHeight = String(LINE_HEIGHT);
    const size = largestFit(min, max, (px) => { scroller.style.fontSize = `${px}px`; return scroller.scrollHeight <= scroller.clientHeight + 1; });
    scroller.style.fontSize = `${size}px`; scroller.dataset.size = String(size);
    const over = scroller.scrollHeight > scroller.clientHeight + 1;
    scroller.parentElement.classList.toggle('overflow', over); scroller.dataset.overflow = String(over);
    updateBar();
  }
  function updateBar() {
    const sc = page.body.querySelector('[data-testid=step-scroll]'); if (!sc) return;
    const wrap = sc.parentElement, bar = wrap.querySelector('.cook-scrollbar'), max = sc.scrollHeight - sc.clientHeight;
    wrap.classList.toggle('more', max > 1 && sc.scrollTop < max - 2);
    if (max <= 1) { bar.style.display = 'none'; return; }
    const hgt = Math.max(28, (sc.clientHeight * sc.clientHeight) / sc.scrollHeight);
    bar.style.display = 'block'; bar.style.height = `${hgt}px`; bar.style.top = `${(sc.scrollTop / max) * (sc.clientHeight - hgt)}px`;
  }
  /** While a long step is read aloud its spoken word is kept in view, but not while the person is touching it or has just scrolled it (about 4 seconds). */
  function keepSpokenInView() {
    const sc = page.body.querySelector('[data-testid=step-scroll]'); if (!sc || sc.dataset.overflow !== 'true' || Date.now() - lastStepTouch < 4000) return;
    const sp = sc.querySelector('.tr-spoken'); if (!sp) return;
    const a = sp.getBoundingClientRect(), b = sc.getBoundingClientRect();
    if (a.top < b.top + 6 || a.bottom > b.bottom - 28) sc.scrollTop += a.top - b.top - b.height * 0.3;
    updateBar();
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
