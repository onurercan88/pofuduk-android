package com.pofuduk.core.quiz

import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import kotlin.math.ceil

/** How pressing the countdown is. The screen shows it with words, an icon and motion, never with colour alone. */
enum class QuizTimerUrgency { CALM, HALFWAY, ATTENTION, CRITICAL }

/**
 * A countdown kept as a start time, not as a counter: time passed in the background counts, and redrawing the
 * screen cannot restart it. Immutable: [start] and [stop] return the changed countdown.
 */
data class QuizTimerEngine(
    /** Seconds. */
    val limit: Double,
    val startedAt: Instant? = null,
    val stoppedAt: Instant? = null,
) {
    val isRunning: Boolean get() = startedAt != null && stoppedAt == null

    /** When the time is up; null before the start. */
    val deadline: Instant? get() = startedAt?.plusSeconds(limit)

    /** Only the first call starts it. */
    fun start(now: Instant): QuizTimerEngine = if (startedAt == null) copy(startedAt = now) else this

    fun stop(now: Instant): QuizTimerEngine = if (isRunning) copy(stoppedAt = now) else this

    fun remaining(now: Instant): Double {
        val start = startedAt ?: return limit
        val elapsed = (stoppedAt ?: now).secondsSince(start)
        return minOf(limit, maxOf(0.0, limit - elapsed))
    }

    /** The number shown: 30 until the first full second has passed, 1 during the last second, then 0. */
    fun remainingSeconds(now: Instant): Int = ceil(remaining(now)).toInt()

    fun fractionRemaining(now: Instant): Double = if (limit > 0) remaining(now) / limit else 0.0

    fun isExpired(now: Instant): Boolean = startedAt != null && remaining(now) <= 0

    /** The last 5 and 10 seconds, then the second half of the time. */
    fun urgency(now: Instant): QuizTimerUrgency {
        val left = remainingSeconds(now)
        return when {
            left <= 5 -> QuizTimerUrgency.CRITICAL
            left <= 10 -> QuizTimerUrgency.ATTENTION
            remaining(now) <= limit / 2 -> QuizTimerUrgency.HALFWAY
            else -> QuizTimerUrgency.CALM
        }
    }
}
