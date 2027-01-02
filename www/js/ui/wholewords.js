// Words are never broken in the middle. Where one is wider than its place, the text is drawn a little smaller instead, as on Android (Modifier.wholeWords).
const PLACES = 'h1, h2, h3, strong, .hand, .t, .item-name, .chip, .paint, .big-btn, .btn', SMALLEST = 0.55, WORD = /[\p{L}\p{N}’'…]{2,}/gu;
const before = new WeakMap();   // what is drawn smaller now, with the size it was given otherwise

/** Where a piece of text stands that goes on in the next line; null when all of it is in one line. */
function splitAt(text, from, to) {
  const range = document.createRange(); range.setStart(text, from); range.setEnd(text, to); const at = [...range.getClientRects()].filter((b) => b.width > 0);
  return at.length > 1 && at[at.length - 1].top - at[0].top > at[0].height / 2 ? at[0].top : null;
}

/** Whether a word is wider than its place and would be cut off at the edge. */
const cutOff = (e, style) => !e.childElementCount && e.clientWidth > 0 && e.scrollWidth > e.clientWidth + 1 && style.whiteSpace !== 'nowrap';

/** Whether a word in sight goes on in the next line, or is cut off. What lies inside [e] and is a place of its own is asked by itself. */
function torn(e) {
  const words = e.textContent.match(WORD); if (!words || !e.getClientRects().length) return false;
  // most names are short: no letter is wider than it is high, so there is nothing to measure
  const s = getComputedStyle(e); if (!e.childElementCount && e.clientWidth && Math.max(...words.map((w) => w.length)) * parseFloat(s.fontSize) < e.clientWidth - parseFloat(s.paddingLeft) - parseFloat(s.paddingRight)) return false;
  if (cutOff(e, s)) return true;
  const end = e.getBoundingClientRect().bottom - 2, texts = document.createTreeWalker(e, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) {
    const t = texts.currentNode; if (t.parentElement.closest(PLACES) !== e) continue;
    for (const m of t.data.matchAll(WORD)) { const top = splitAt(t, m.index, m.index + m[0].length); if (top !== null && top < end) return true; }
  }
  return false;
}

/** For the checks (js/tour.js, tools/reach.cjs): every word of a page that is torn or cut off, whether the rule looks after its place or not. The large first letter of a story is no word. */
export function tornWords(page) {
  const out = [], texts = document.createTreeWalker(page, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) {
    const t = texts.currentNode, e = t.parentElement; if (!t.data.trim() || !e.getClientRects().length || e.closest('svg, script, style, textarea, select')) continue;
    const found = (word) => out.push({ word, line: t.data.trim().slice(0, 42), place: e.closest('[data-testid]')?.dataset.testid ?? '' }), s = getComputedStyle(e); if (s.overflowX !== 'visible' && cutOff(e, s)) found('something at the edge');
    for (const m of t.data.matchAll(WORD)) { const end = m.index + m[0].length; if (splitAt(t, m.index, end) !== null && splitAt(t, m.index + 1, end) !== null) found(m[0]); }
  }
  return out;
}

/** All of them together, a step at a time: a long list is laid out a few times and not once for every name. */
function fit(places) {
  for (const e of places) if (before.has(e)) { e.style.fontSize = before.get(e); before.delete(e); }
  let wide = places.filter(torn); const own = new Map(wide.map((e) => [e, { given: e.style.fontSize, px: parseFloat(getComputedStyle(e).fontSize) }]));
  for (let s = 0.95; s >= SMALLEST && wide.length; s -= 0.05) { for (const e of wide) e.style.fontSize = `${(own.get(e).px * s).toFixed(1)}px`; wide = wide.filter(torn); }
  for (const e of wide) { e.style.fontSize = own.get(e).given; own.delete(e); }       // longer than any word should be: large and broken is easier to read than tiny
  for (const [e, { given }] of own) before.set(e, given);
}

/** Everything once more: the letters have become larger, the phone was turned, or a typeface has arrived. */
export const wordsAgain = () => { for (const e of document.querySelectorAll('.clamp')) e.again?.(); fit([...document.querySelectorAll(PLACES)]); };

/** From now on, for whatever comes onto the page, before it is painted. */
export function keepWordsWhole() {
  new MutationObserver((changes) => {
    const come = new Set();
    for (const { addedNodes } of changes) for (const n of addedNodes) {
      const own = (n.nodeType === 1 ? n : n.parentElement)?.closest(PLACES); if (own) come.add(own);
      if (n.nodeType === 1) for (const e of n.querySelectorAll(PLACES)) come.add(e);
    }
    if (come.size) fit([...come].filter((e) => e.isConnected));
  }).observe(document.body, { childList: true, subtree: true });
  let wide = innerWidth; addEventListener('resize', () => { if (innerWidth !== wide) { wide = innerWidth; wordsAgain(); } });
  document.fonts?.addEventListener?.('loadingdone', wordsAgain);
}
