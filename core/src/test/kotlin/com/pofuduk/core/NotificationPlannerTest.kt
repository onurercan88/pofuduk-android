package com.pofuduk.core

import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.WeatherCondition.CLOUDY
import com.pofuduk.core.model.WeatherCondition.RAIN
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.notification.InMemoryNotificationLog
import com.pofuduk.core.notification.MorningBriefingSettings
import com.pofuduk.core.notification.NotificationCategory
import com.pofuduk.core.notification.NotificationPlanner
import com.pofuduk.core.notification.NotificationPreferences
import com.pofuduk.core.notification.PlannedNotification
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationPlannerTest {
    private val planner = NotificationPlanner()
    private val now = TestClock.date(13, 30)
    private val prefs = NotificationPreferences(isEnabled = true)
    private val rainAt15 = TestClock.snapshot(
        TestClock.hours(48) { i, t -> hourly(t, 18.0, if (i == 15) RAIN else CLOUDY, if (i == 15) 80 else 5, if (i == 15) 1.2 else 0.0) },
        now = now,
        daily = MockWeatherData.snapshot(MockWeatherData.Scenario.CLOUDY, now).daily,
    )

    @Test fun plansRainAndMorningAndRecordsThem() {
        val log = InMemoryNotificationLog()
        val plan = planner.plan(rainAt15, emptyList(), prefs, MorningBriefingSettings(sendsNotification = true), true, log, now, TestClock.istanbul)
        assertEquals(listOf(NotificationCategory.RAIN_SOON) + List(7) { NotificationCategory.MORNING_BRIEFING }, plan.map { it.category })
        assertEquals(TestClock.date(7, 30, day = 15), plan[1].fireDate)
        assertEquals(plan.drop(1), planner.plan(rainAt15, emptyList(), prefs, MorningBriefingSettings(sendsNotification = true), true, log, now, TestClock.istanbul, morningsOnly = true))
        assertEquals(plan.take(2), NotificationPlanner.listed(plan), "Only the next morning is listed")
        assertEquals(plan[0].fireDate, log.fireDate(plan[0].id))
        val stored = ListSerializer(PlannedNotification.serializer())
        assertEquals(plan, Json.decodeFromString(stored, Json.encodeToString(stored, plan)), "Set again after a restart")
        assertTrue(plan.first().body.startsWith("Saat 15.00 civarında İstanbul'da yağmur bekleniyor"), plan.first().body)
    }

    @Test fun nothingWithoutOptInPermissionOrRealData() {
        val log = InMemoryNotificationLog()
        val morning = MorningBriefingSettings(sendsNotification = true)
        assertTrue(planner.plan(rainAt15, emptyList(), prefs.copy(isEnabled = false), morning, true, log, now, TestClock.istanbul).isEmpty())
        assertTrue(planner.plan(rainAt15, emptyList(), prefs, morning, permissionGranted = false, log, now, TestClock.istanbul).isEmpty())
        assertTrue(planner.plan(rainAt15.copy(source = WeatherDataSource.DEMO), emptyList(), prefs, morning, true, log, now, TestClock.istanbul).isEmpty())
        // The mornings do not wait for a forecast.
        val mornings = planner.plan(null, emptyList(), prefs, morning, true, log, now, TestClock.istanbul)
        assertEquals(setOf(NotificationCategory.MORNING_BRIEFING), mornings.map { it.category }.toSet())
        assertTrue(planner.plan(null, emptyList(), prefs, MorningBriefingSettings(), true, log, now, TestClock.istanbul).isEmpty())
    }

    /** Planned in Istanbul, landed in London before the morning: half past seven is still to come there. */
    @Test fun aMorningIsNotLostOnAFlightToTheWest() {
        val log = InMemoryNotificationLog()
        val morning = MorningBriefingSettings(sendsNotification = true)
        assertEquals(TestClock.date(7, 30, day = 15), planner.plan(null, emptyList(), prefs, morning, true, log, now, TestClock.istanbul).first().fireDate)
        val landed = planner.plan(null, emptyList(), prefs, morning, true, log, TestClock.date(9, day = 15), ZoneId.of("Europe/London"))
        assertEquals(TestClock.date(10, 30, day = 15), landed.first().fireDate)
    }

    /** A delivered morning is not repeated; a time chosen after it is a new one. */
    @Test fun aTimeChangedAfterTodaysNotification() {
        val log = InMemoryNotificationLog()
        fun first(minute: Int, at: Instant) =
            planner.plan(null, emptyList(), prefs, MorningBriefingSettings(sendsNotification = true, minuteOfDay = minute), true, log, at, TestClock.istanbul)
                .first().fireDate
        val chosen = 13 * 60 + 35
        assertEquals(TestClock.date(13, 35), first(chosen, now))
        val later = TestClock.date(13, 36)
        assertEquals(TestClock.date(13, 35, day = 15), first(chosen, later))
        assertEquals(TestClock.date(13, 40), first(chosen + 5, later))
    }

    @Test fun deliveredMorningNotificationIsNotRepeated() {
        val log = InMemoryNotificationLog()
        val morning = MorningBriefingSettings(sendsNotification = true)
        val first = planner.plan(rainAt15, emptyList(), prefs, morning, true, log, now, TestClock.istanbul)
        val m = first.first { it.category == NotificationCategory.MORNING_BRIEFING }
        // Next morning after delivery (07:35): today's 07:30 must not be planned again.
        val later = m.fireDate.plusSeconds(5 * 60)
        val again = planner.plan(rainAt15.copy(retrievedAt = later, expiresAt = later.plusSeconds(1800)), emptyList(), prefs, morning, true, log, later, TestClock.istanbul)
        assertTrue(again.none { it.id == m.id }, again.toString())
    }
}
