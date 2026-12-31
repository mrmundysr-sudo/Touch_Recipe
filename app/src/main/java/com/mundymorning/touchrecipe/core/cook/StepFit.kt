package com.mundymorning.touchrecipe.core.cook

/** Cook Mode split screen: the step being read is shown as large as it can be while still fitting its half of the screen. */
object StepFit {
    const val MAX_SP = 44
    const val MIN_SP = 22
    const val LINE_HEIGHT = 1.3f

    /** The smallest size for a text size [scale]. For very large text it comes closer to the rest of the page, so more than a line or two fits; it never falls below that. */
    fun smallest(scale: Float): Int = if (scale <= 1.5f) MIN_SP else maxOf(18, kotlin.math.ceil(MIN_SP * 1.5f / scale).toInt())

    /**
     * How far a step may shrink below [smallest] when that alone makes the whole of it visible: nobody should have to scroll with floury hands for one
     * last word. Up to 15 % for someone who reads at a larger text size, and never below what [MIN_SP] is at the normal one.
     */
    fun tight(scale: Float): Int = smallest(scale).let { if (scale in 1f..1.5f) maxOf(kotlin.math.ceil(MIN_SP / scale - 0.01f), kotlin.math.ceil(it * 0.85f)).toInt() else it }

    /**
     * The largest whole size between [max] and [min] at which the whole step fits ([fits] tries a size: found by trying, not guessed from the length),
     * or, a little smaller, down to [tight]. When not even that fits, [min] is returned and the caller makes the text scrollable.
     */
    fun largest(min: Int = MIN_SP, max: Int = MAX_SP, tight: Int = min, fits: (Int) -> Boolean): Int {
        for (s in max downTo minOf(tight, min)) if (fits(s)) return s
        return min
    }
}
