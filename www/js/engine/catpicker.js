// The floating category picker: a small label in the category's colour with an arrow either side. Swipe the label (left = next, right =
// previous) or tap an arrow to change the category; both loop. Tap the label to accept. Plain DOM and no imports, so the same code runs in
// the app's review screen and inside the in-app browser's page (tools/livebundle.* joins it into the injected script).
// categoryOf(id) -> { id, label, color }; the caller owns the list of categories and what changing one means (onStep).

/**
 * @param o.categoryOf  looks a category up by id
 * @param o.onStep      (dir) => void, dir is 1 (next) or -1 (previous)
 * @param o.onAccept    () => void, the label was tapped
 * @param o.label       the spoken name of the whole control
 * @returns { el, show(catId), set(catId), hide(), visible }
 */
export function createPicker({ categoryOf, onStep, onAccept, label = 'What is the boxed text?' }) {
  const el = document.createElement('div'); el.setAttribute('data-tr-live', ''); el.setAttribute('role', 'group'); el.setAttribute('aria-label', label); el.setAttribute('aria-live', 'polite');
  Object.assign(el.style, { position: 'fixed', left: '50%', transform: 'translateX(-50%)', bottom: 'calc(14px + env(safe-area-inset-bottom, 0px))', zIndex: '2147483647', display: 'none', alignItems: 'center', gap: '6px', maxWidth: 'calc(100vw - 12px)', boxSizing: 'border-box', padding: '6px', borderRadius: '30px', background: 'rgba(255,255,255,.96)', boxShadow: '0 2px 14px rgba(0,0,0,.35)', font: '600 17px -apple-system, system-ui, sans-serif', touchAction: 'none', userSelect: 'none', webkitUserSelect: 'none' });
  const pill = (name, onTap, extra) => {
    const b = document.createElement('div'); b.setAttribute('role', 'button'); b.setAttribute('aria-label', name); b.tabIndex = 0;
    Object.assign(b.style, Object.assign({ minWidth: '48px', height: '48px', borderRadius: '24px', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#fff', cursor: 'pointer', boxSizing: 'border-box' }, extra || {}));
    b.addEventListener('click', (e) => { e.stopPropagation(); onTap(); }); return b;
  };
  const prev = pill('Previous category', () => onStep(-1), { background: '#555', fontSize: '22px', flex: '0 0 48px' }); prev.textContent = '‹';
  const next = pill('Next category', () => onStep(1), { background: '#555', fontSize: '22px', flex: '0 0 48px' }); next.textContent = '›';
  const lab = pill('Accept category', () => onAccept(), { padding: '0 18px', minWidth: '130px', fontSize: '19px', lineHeight: '1.1', textAlign: 'center' });
  el.append(prev, lab, next);
  let visible = false;
  const set = (id) => { const c = categoryOf(id); lab.style.background = c.color; lab.textContent = c.label; lab.setAttribute('aria-label', `${c.label}. Tap to accept. Swipe or use the arrows to change.`); };
  // a sideways swipe on the label steps once; the click that follows it is swallowed (a press clears a stale flag first)
  let p = null;
  el.addEventListener('pointerdown', (e) => { el._swallow = false; p = { id: e.pointerId, x: e.clientX, moved: false }; });
  el.addEventListener('pointermove', (e) => { if (!p || e.pointerId !== p.id || p.moved) return; const dx = e.clientX - p.x; if (Math.abs(dx) >= 28) { p.moved = true; p.suppress = true; onStep(dx < 0 ? 1 : -1); } });
  const end = (e) => { if (p && e.pointerId === p.id) { const s = p.suppress; p = null; if (s) el._swallow = true; } };
  el.addEventListener('pointerup', end); el.addEventListener('pointercancel', end);
  el.addEventListener('click', (e) => { if (el._swallow) { el._swallow = false; e.stopPropagation(); e.stopImmediatePropagation(); } }, true);
  return { el, set, show(id) { set(id); el.style.display = 'flex'; visible = true; }, hide() { el.style.display = 'none'; visible = false; }, get visible() { return visible; } };
}
