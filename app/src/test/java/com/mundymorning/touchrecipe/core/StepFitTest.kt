package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.cook.StepFit
import org.junit.Assert.*
import org.junit.Test

class StepFitTest {
    /** A fake measurement: a step of [chars] characters in a box [w] wide and [h] tall; each character is 0.5 x size wide, a line is 1.3 x size tall. */
    private fun fits(chars: Int, w: Float, h: Float): (Int) -> Boolean = { s ->
        val perLine = maxOf(1, (w / (s * 0.5f)).toInt()); val lines = (chars + perLine - 1) / perLine
        lines * s * StepFit.LINE_HEIGHT <= h
    }

    @Test fun aShortStepGetsTheLargestSize() = assertEquals(44, StepFit.largest(fits = fits(10, 360f, 300f)))

    @Test fun aLongerStepShrinksToTheLargestSizeThatFits() {
        val f = fits(330, 360f, 300f); val s = StepFit.largest(fits = f)
        assertTrue("between the limits", s in 23..43); assertTrue("it fits", f(s)); assertFalse("the next size up does not", f(s + 1))
    }

    @Test fun aStepThatNeverFitsStaysAtTheSmallestSize() = assertEquals(22, StepFit.largest(fits = fits(2000, 360f, 300f)))

    @Test fun theLimitsAreWhatTheCallerSays() {
        assertEquals(30, StepFit.largest(min = 10, max = 30, fits = { true })); assertEquals(10, StepFit.largest(min = 10, max = 30, fits = { false }))
        assertEquals(44, StepFit.MAX_SP); assertEquals(22, StepFit.MIN_SP)
    }

    @Test fun everyStepLengthGivesTheLargestThatFits() {
        for (chars in listOf(1, 20, 60, 120, 240, 400, 700)) {
            val f = fits(chars, 340f, 260f); val s = StepFit.largest(fits = f)
            if (s > StepFit.MIN_SP) assertTrue("$chars chars at $s fits", f(s))
            if (s < StepFit.MAX_SP && f(s)) assertFalse("$chars chars: ${s + 1} would also fit", f(s + 1))
        }
    }
}
