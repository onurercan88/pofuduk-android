package com.pofuduk.core

import com.pofuduk.core.engine.LastKnownLocationRetry
import com.pofuduk.core.engine.LastKnownLocationRetry.Outcome
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.model.LocationIssue
import com.pofuduk.core.model.LocationResolution
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Port of iOS 60f615c (HomeViewModelTests): the device fix is retried by itself while "Son bilinen konum" is shown. */
@OptIn(ExperimentalCoroutinesApi::class)
class LastKnownLocationRetryTest {
    private val lastKnown = Place(
        "İstanbul", district = "Kadıköy", province = "İstanbul", coordinate = Coordinate(40.99, 29.03),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.LAST_KNOWN,
    )
    private val sameByGps = lastKnown.copy(coordinate = Coordinate(40.98, 29.04), source = LocationSource.GPS)
    private val ankara = Place(
        "Ankara", province = "Ankara", coordinate = Coordinate(39.93, 32.86),
        timeZoneIdentifier = "Europe/Istanbul", source = LocationSource.GPS,
    )

    /** Stands in for the home screen: the place shown, what the next device fix gives, and what the retry did. */
    private class Screen(var shown: Place?, var next: LocationResolution) {
        var attempts = 0
        var duringFix: () -> Unit = {}
        val badgeDropped = mutableListOf<Place>()
        val loaded = mutableListOf<Place>()

        fun retry(scope: CoroutineScope, delayMs: Long = LastKnownLocationRetry.DEFAULT_DELAY_MS) = LastKnownLocationRetry(
            scope,
            resolve = { attempts++; duringFix(); next },
            shownPlace = { shown },
            onSamePlace = { badgeDropped += it; shown = shown?.copy(source = LocationSource.GPS) },
            onOtherPlace = { loaded += it; shown = it },
            delayMs = delayMs,
        )
    }

    @Test fun lastKnownPlaceIsRetriedOnItsOwn() = runTest {
        val screen = Screen(lastKnown, next = LocationResolution.Resolved(sameByGps))
        screen.retry(this).schedule()
        advanceTimeBy(LastKnownLocationRetry.DEFAULT_DELAY_MS - 1)
        runCurrent()
        assertEquals(0, screen.attempts, "Not before the pause")
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, screen.attempts)
        assertEquals(LocationSource.GPS, screen.shown?.source, "The badge goes away without asking the user to pull down")
        assertEquals(listOf(sameByGps), screen.badgeDropped)
        assertTrue(screen.loaded.isEmpty(), "Same place: no reload, a briefing being spoken goes on")
        advanceUntilIdle()
        assertEquals(1, screen.attempts, "One attempt, not a loop")
    }

    @Test fun comingBackWithLastKnownPlaceTriesAgain() = runTest {
        val screen = Screen(lastKnown, next = LocationResolution.Resolved(lastKnown)) // still no fix
        val retry = screen.retry(this)
        retry.retryNow()
        runCurrent()
        assertEquals(1, screen.attempts)
        assertEquals(LocationSource.LAST_KNOWN, screen.shown?.source, "Still no fix: the badge stays")
        assertTrue(screen.badgeDropped.isEmpty() && screen.loaded.isEmpty())

        screen.next = LocationResolution.Resolved(sameByGps)
        retry.retryNow()
        runCurrent()
        assertEquals(2, screen.attempts)
        assertEquals(LocationSource.GPS, screen.shown?.source)
    }

    @Test fun retryThatFindsAnotherPlaceLoadsItsForecast() = runTest {
        val screen = Screen(lastKnown, next = LocationResolution.Resolved(ankara))
        screen.retry(this).retryNow()
        runCurrent()
        assertEquals(listOf(ankara), screen.loaded)
        assertTrue(screen.badgeDropped.isEmpty())
        assertEquals("Ankara", screen.shown?.name)
    }

    @Test fun noRetryWithoutTheBadgeOrOnceALoadHasStarted() = runTest {
        val screen = Screen(sameByGps, next = LocationResolution.Resolved(ankara))
        val retry = screen.retry(this)
        retry.schedule()
        retry.retryNow()
        screen.shown = null // loading, failed, demo or choosing a location
        retry.retryNow()
        advanceUntilIdle()
        assertEquals(0, screen.attempts)

        // Pull to refresh or a chosen city before the pause is over: that load decides.
        screen.shown = lastKnown
        retry.schedule()
        advanceTimeBy(1_000)
        retry.cancel()
        advanceUntilIdle()
        assertEquals(0, screen.attempts)

        // ... or while the fix is running: its result is dropped.
        screen.duringFix = { screen.shown = null }
        retry.retryNow()
        advanceUntilIdle()
        assertEquals(1, screen.attempts)
        assertTrue(screen.badgeDropped.isEmpty() && screen.loaded.isEmpty())
    }

    @Test fun onlyAFreshDeviceFixCounts() {
        val denied = LocationResolution.NeedsUserChoice(LocationIssue.PERMISSION_DENIED)
        assertEquals(Outcome.KeepShowing, LastKnownLocationRetry.outcome(lastKnown, denied))
        assertEquals(Outcome.KeepShowing, LastKnownLocationRetry.outcome(lastKnown, LocationResolution.Resolved(lastKnown)))
        val manual = LocationResolution.Resolved(ankara.copy(source = LocationSource.MANUAL))
        assertEquals(Outcome.KeepShowing, LastKnownLocationRetry.outcome(lastKnown, manual))
        assertEquals(Outcome.KeepShowing, LastKnownLocationRetry.outcome(sameByGps, LocationResolution.Resolved(ankara)))
        // Same city, another district: a different forecast point, so it is loaded.
        val uskudar = sameByGps.copy(district = "Üsküdar")
        assertEquals(Outcome.OtherPlace(uskudar), LastKnownLocationRetry.outcome(lastKnown, LocationResolution.Resolved(uskudar)))
        assertEquals(Outcome.SamePlace(sameByGps), LastKnownLocationRetry.outcome(lastKnown, LocationResolution.Resolved(sameByGps)))
    }
}
