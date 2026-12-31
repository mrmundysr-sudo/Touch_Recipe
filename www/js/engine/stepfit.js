// Cook Mode split screen: the step being read is shown as large as it can be while still fitting its half of the screen.
// The limits are at the Normal text size (x1.0); the Text size setting scales both ends (Large x1.2 gives 26 to 53, Extra large x1.4 gives 31 to 62).
export const MAX_PX = 44;
export const MIN_PX = 22;
export const LINE_HEIGHT = 1.3;

/** The smallest size at Normal text. For very large text it comes closer to the rest of the page, so more than a line or two fits; it never falls below that (as on Android). */
export const smallest = (scale) => (scale <= 1.5 ? MIN_PX : Math.max(18, Math.ceil((MIN_PX * 1.5) / scale)));

/** How far a step may shrink below `smallest` when that alone makes the whole of it visible (as on Android): up to 15 %, and never below MIN_PX. */
export const tight = (scale) => (scale >= 1 && scale <= 1.5 ? Math.max(Math.ceil(MIN_PX / scale - 0.01), Math.ceil(smallest(scale) * 0.85)) : smallest(scale));

/** The limits for a text size multiplier, in whole pixels. */
export const limitsFor = (scale = 1) => { const s = Number(scale) > 0 ? Number(scale) : 1; return { tight: Math.round(tight(s) * s), min: Math.round(smallest(s) * s), max: Math.round(MAX_PX * s) }; };

/**
 * The largest whole size from max down to min at which the whole step fits (`fits(size)` tries it: found by trying, not guessed from the
 * length), or, a little smaller, down to tight. When not even that fits, min is returned and the caller makes the text scrollable.
 */
export function largestFit(min, max, fits, tightest = min) {
  for (let s = max; s >= Math.min(tightest, min); s--) if (fits(s)) return s;
  return min;
}
