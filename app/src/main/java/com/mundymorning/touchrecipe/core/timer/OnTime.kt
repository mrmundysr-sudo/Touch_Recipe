package com.mundymorning.touchrecipe.core.timer

/**
 * Being on time without asking anyone for a permission.
 *
 * Unless the person has allowed an app exact alarms, Android may bring an alarm late: by up to three quarters of the time that was left when it
 * was set. A roast that needs 40 more minutes could ring half an hour too late. So the alarm is asked for early enough to be on time even
 * then, and when it does come early, it is asked for again for what is left. Under ten seconds Android no longer puts an alarm off.
 *
 * A phone in deep sleep lets such an alarm through at most seven times an hour. Waiting out the last seconds awake keeps a timer within that,
 * even if every single alarm came at its earliest.
 */
object OnTime {
    /** So little is left that the phone simply stays awake for it. Android gives a receiver called by an alarm a minute. */
    const val WAIT = 25_000L
    private const val PUNCTUAL = 10_000L

    /** When to ask for an alarm that is [due]. */
    fun askAt(now: Long, due: Long): Long { val left = due - now; return if (left < PUNCTUAL) due else now + (left / 1.75).toLong() }
}
