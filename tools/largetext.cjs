// An iPhone whose text is set larger in its Settings (Display & Brightness, Text Size). The app asks how large "-apple-system-body" is there, which Chromium doesn't know.
// For Playwright: context.addInitScript(require('./largetext.cjs'), 1.42), before the page is opened. The app's own size (1.2 unless it was changed) comes on top of it, 1.7 is the most.
module.exports = (times) => {
  const supports = CSS.supports.bind(CSS), style = window.getComputedStyle.bind(window);
  CSS.supports = (...a) => a[1] === '-apple-system-body' || supports(...a);
  window.getComputedStyle = (e, p) => (e.textContent === 'A' && e.style?.visibility === 'hidden' && e.style.position === 'absolute' ? { fontSize: `${17 * times}px` } : style(e, p));
};
