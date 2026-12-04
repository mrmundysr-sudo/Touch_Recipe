// Cook Mode split screen: the step being read is shown as large as it can be while still fitting its half of the screen.
// The limits are at the Normal text size (x1.0); the Text size setting scales both ends (Large x1.2 gives 26 to 53, Extra large x1.4 gives 31 to 62).
export const MAX_PX = 44;
export const MIN_PX = 22;
export const LINE_HEIGHT = 1.3;

/** The limits for a text size multiplier: whole pixels, so someone who chose bigger text never gets smaller text than they chose. */
export const limitsFor = (scale = 1) => { const s = Number(scale) > 0 ? Number(scale) : 1; return { min: Math.round(MIN_PX * s), max: Math.round(MAX_PX * s) }; };

/**
 * The largest whole size from max down to min at which the whole step fits (`fits(size)` tries it: found by trying, not guessed from the
 * length). When even min does not fit, min is returned and the caller makes the text scrollable.
 */
export function largestFit(min, max, fits) {
  for (let s = max; s > min; s--) if (fits(s)) return s;
  return min;
}
