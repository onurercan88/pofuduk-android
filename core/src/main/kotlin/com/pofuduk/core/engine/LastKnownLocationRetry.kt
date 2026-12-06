package com.pofuduk.core.engine

import com.pofuduk.core.model.LocationResolution
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Son bilinen konum" on screen means the device fix failed and the last GPS place (≤ 12 h) is shown. After a long
 * idle the first attempt often fails and the next one works (what pulling down did by hand), so the fix is tried once
 * more by itself: [delayMs] after such a load ([schedule]) and when the app comes back to the foreground ([retryNow]).
 * One attempt each, not a loop (iOS 60f615c).
 *
 * What the attempt found decides what happens:
 * - same name and district: [onSamePlace], only the badge goes away (no reload, so a briefing being spoken goes on);
 * - another place: [onOtherPlace], its forecast is loaded silently;
 * - no device fix again: nothing changes, pulling down still works.
 */
class LastKnownLocationRetry(
    private val scope: CoroutineScope,
    private val resolve: suspend () -> LocationResolution,
    /** The place on screen, or null while nothing loaded is shown (loading, failed, demo, choosing a location). */
    private val shownPlace: () -> Place?,
    private val onSamePlace: (Place) -> Unit,
    private val onOtherPlace: (Place) -> Unit,
    var delayMs: Long = DEFAULT_DELAY_MS,
) {
    private var job: Job? = null

    fun schedule() = start(delayMs)

    fun retryNow() = start(0)

    /** A load is starting (pull to refresh, a chosen city): that load decides the place now. */
    fun cancel() {
        job?.cancel()
        job = null
    }

    private fun start(pauseMs: Long) {
        if (shownPlace()?.source != LocationSource.LAST_KNOWN) return
        job?.cancel()
        job = scope.launch {
            if (pauseMs > 0) delay(pauseMs)
            if (shownPlace()?.source != LocationSource.LAST_KNOWN) return@launch
            val found = resolve()
            // The user may have pulled to refresh or chosen a city while the fix was running.
            val shown = shownPlace() ?: return@launch
            // The reload below cancels a pending retry first; it must not be this one.
            if (job === coroutineContext[Job]) job = null
            when (val outcome = outcome(shown, found)) {
                is Outcome.SamePlace -> onSamePlace(outcome.place)
                is Outcome.OtherPlace -> onOtherPlace(outcome.place)
                Outcome.KeepShowing -> Unit
            }
        }
    }

    sealed interface Outcome {
        data object KeepShowing : Outcome
        data class SamePlace(val place: Place) : Outcome
        data class OtherPlace(val place: Place) : Outcome
    }

    companion object {
        const val DEFAULT_DELAY_MS = 3_000L

        fun outcome(shown: Place, found: LocationResolution): Outcome {
            if (shown.source != LocationSource.LAST_KNOWN) return Outcome.KeepShowing
            val place = (found as? LocationResolution.Resolved)?.place ?: return Outcome.KeepShowing
            if (place.source != LocationSource.GPS) return Outcome.KeepShowing
            return if (place.name == shown.name && place.district == shown.district) {
                Outcome.SamePlace(place)
            } else {
                Outcome.OtherPlace(place)
            }
        }
    }
}
