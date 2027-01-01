// Many people tap twice, everywhere. When the first tap opens a page, a sheet or a question, or makes a list close up, the second one lands on
// something nobody has seen yet, let alone aimed at: it ticked the next grocery, gave a recipe five stars, or emptied the app before the question
// was read. That tap is left out. So is the one that would take the first back at once: a tick, an opened answer, a timer that has just been started.
// Nor does a third or a fourth one count, as children tap. Whatever else stays in its place may be tapped as quickly as one likes.
// Only taps are meant: a finger that slides or scrolls is heard at once, and the tap after it is a first one. (Android: ui/components/SecondTap.kt)
const QUICK = 500, NEAR = 30;   // milliseconds from one touch to the next, and how far apart two taps of one finger may lie
const RHYTHM = 1200;            // milliseconds from the tap that counted: whoever still goes on tapping after that means it
const SLIDE = 20;               // a finger that comes up farther than this from where it went down has not tapped
const THING = 'button, a[href], input, textarea, select, summary, label, [role=button], [role=checkbox], [role=switch], [role=radio], [role=tab]';
const TICK = '[aria-checked], [aria-pressed], [aria-expanded], [role=switch], input[type=checkbox], input[type=radio]', isTick = (el) => !!el.matches?.(TICK) || (el.tagName === 'LABEL' && !!el.querySelector(TICK));
/** What it is and what it says. "Start" that has become "Pause" is another button. */
const nameOf = (el) => [el.tagName, el.dataset?.testid, el.dataset?.art, el.getAttribute?.('aria-label'), (el.textContent ?? '').trim().slice(0, 80)].join('|');

export function leaveOutSecondTaps(page = window) {
  let last = null, out = false, from = [0, 0];
  // A page that is drawn again has new things with the old names. In a list, though, the same name in the same place may be the next row: that one was
  // there already, or there was more than one of them.
  const same = (el, name) => name === last.name && (el === last.el || (last.only && !last.there.has(el)));
  page.addEventListener('pointerdown', (e) => {
    if (!e.isPrimary) return; from = [e.clientX, e.clientY];
    const el = e.target.closest?.(THING) ?? e.target, name = nameOf(el), now = e.timeStamp;
    const again = !!last && now - last.touched < QUICK && now - last.at < RHYTHM && Math.hypot(e.clientX - last.x, e.clientY - last.y) <= NEAR;
    out = again && (!same(el, name) || isTick(el)); if (out) { last.touched = now; return; }
    const things = [...document.querySelectorAll(THING)];
    last = { el, name, at: now, touched: now, x: e.clientX, y: e.clientY, there: new WeakSet(things), only: things.filter((x) => nameOf(x) === name).length < 2 };
  }, true);
  const noTap = () => { last = null; out = false; };
  page.addEventListener('pointercancel', noTap, true);   // the page is being scrolled
  page.addEventListener('pointerup', (e) => { if (e.isPrimary && Math.hypot(e.clientX - from[0], e.clientY - from[1]) > SLIDE) noTap(); }, true);
  // one press for the one touch that is left out; a keyboard, a screen reader and the app itself press without a finger, and those count always
  page.addEventListener('click', (e) => { if (out && e.detail > 0) { out = false; e.preventDefault(); e.stopImmediatePropagation(); } }, true);
}
