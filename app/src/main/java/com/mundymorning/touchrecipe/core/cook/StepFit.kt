package com.mundymorning.touchrecipe.core.cook

/** Cook Mode split screen: the step being read is shown as large as it can be while still fitting its half of the screen. */
object StepFit {
    const val MAX_SP = 44
    const val MIN_SP = 22
    const val LINE_HEIGHT = 1.3f

    /** The smallest size for a text size [scale]. For very large text it comes closer to the rest of the page, so more than a line or two fits; it never falls below that. */
    fun smallest(scale: Float): Int = if (scale <= 1.5f) MIN_SP else maxOf(18, kotlin.math.ceil(MIN_SP * 1.5f / scale).toInt())

    /**
     * The largest whole size between [max] and [min] at which the whole step fits ([fits] tries a size: found by trying, not guessed from the length).
     * When even [min] does not fit, [min] is returned and the caller makes the text scrollable.
     */
    fun largest(min: Int = MIN_SP, max: Int = MAX_SP, fits: (Int) -> Boolean): Int {
        var s = max
        while (s > min) { if (fits(s)) return s; s-- }
        return min
    }
}
