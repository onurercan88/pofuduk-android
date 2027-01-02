package com.pofuduk.core

import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.LaterPrecipitationRelation
import com.pofuduk.core.engine.PrecipitationKind
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.DailyForecast
import com.pofuduk.core.model.HourlyForecast
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.provider.AppleWeatherSnapshotBuilder
import com.pofuduk.core.provider.WeatherProvider
import com.pofuduk.core.provider.WeatherRepository
import com.pofuduk.core.repository.PrecipitationMerger
import com.pofuduk.core.repository.PrecipitationSecondOpinionRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FixedForecast(val value: WeatherSnapshot) : WeatherRepository {
    override suspend fun snapshot(place: Place, forceRefresh: Boolean) = value
}

private class StubProvider(val result: Result<WeatherSnapshot>) : WeatherProvider {
    override val source = WeatherDataSource.OPEN_METEO
    override val maxForecastDays = 5
    override suspend fun fetchSnapshot(place: Place): WeatherSnapshot = result.getOrThrow()
}

/** Gives its answers one after the other; null = no answer. */
private class ScriptedProvider(answers: List<WeatherSnapshot?>, private val delayMillis: Long = 0) : WeatherProvider {
    override val source = WeatherDataSource.OPEN_METEO
    override val maxForecastDays = 5
    private val answers = answers.toMutableList()
    override suspend fun fetchSnapshot(place: Place): WeatherSnapshot {
        delay(delayMillis)
        return answers.removeAt(0) ?: throw networkError
    }
}

/** Port of the iOS `SecondOpinionTests`. */
class SecondOpinionTest {
    private val now = TestClock.date(9)

    /** A windy, dry day; [wet] maps an hour of the day to its amount (chance 80 %). */
    private fun forecast(
        source: WeatherDataSource,
        wet: Map<Int, Double> = emptyMap(),
        current: WeatherCondition = WeatherCondition.WINDY,
    ): WeatherSnapshot {
        val hours = TestClock.hours { index, time ->
            val mm = wet[index]
            HourlyForecast(
                time = time, temperature = 12.0,
                condition = if (mm == null) WeatherCondition.WINDY else WeatherCondition.RAIN,
                precipitationProbability = if (mm == null) 10 else 80, precipitationMm = mm ?: 0.0,
            )
        }
        val day = DailyForecast(
            date = TestClock.date(0), minTemperature = 8.0, maxTemperature = 14.0,
            condition = WeatherCondition.WINDY, precipitationProbability = 10, precipitationSumMm = 0.0,
        )
        val weather = CurrentWeather(now, 12.0, 10.0, current, humidity = 70, windSpeedKmh = 35.0)
        return TestClock.snapshot(hours, current = weather, now = now, daily = listOf(day), source = source)
    }

    @Test fun rainFromEitherSourceCounts() {
        val merged = PrecipitationMerger.merge(
            forecast(WeatherDataSource.APPLE_WEATHER),
            forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(7 to 4.0, 10 to 2.0, 11 to 3.0), current = WeatherCondition.RAIN),
            now,
        )
        assertEquals(WeatherCondition.RAIN, merged.current.condition)
        assertEquals(WeatherCondition.WINDY, merged.hourly[7].condition, "Past hours are left alone")
        assertEquals(WeatherCondition.RAIN, merged.hourly[10].condition)
        assertEquals(3.0, merged.hourly[11].precipitationMm)
        assertEquals(WeatherCondition.WINDY, merged.hourly[12].condition)
        assertEquals(5.0, merged.daily[0].precipitationSumMm)
        assertEquals(80, merged.daily[0].precipitationProbability)
        assertEquals(WeatherCondition.RAIN, merged.daily[0].condition)
        assertEquals(WeatherDataSource.APPLE_WEATHER, merged.source)
        assertEquals(WeatherDataSource.OPEN_METEO, merged.crossCheckSource)
    }

    /** Open-Meteo's "now" is the quarter of an hour before the full hour: its rain fell in the hour that has just ended. */
    @Test fun rainThatJustEndedIsKnownButCountsForNothingElse() {
        val primary = forecast(WeatherDataSource.APPLE_WEATHER)
        val merged = PrecipitationMerger.merge(
            primary, forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(8 to 4.0, 11 to 2.0), current = WeatherCondition.RAIN), now,
        )
        assertEquals(WeatherCondition.RAIN, merged.hourly[8].condition)
        assertEquals(4.0, merged.hourly[8].precipitationMm)
        assertEquals(2.0, merged.daily[0].precipitationSumMm, "Only what is still to come is added to the day")
        assertEquals(LaterPrecipitationRelation.RESUMES, WeatherSummaryEngine().analyze(merged, now).laterPrecipitation)

        assertEquals(
            primary, PrecipitationMerger.merge(primary, forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(8 to 4.0)), now),
            "Nothing of it is shown: no credit",
        )
    }

    @Test fun secondSourceNeverRemovesRainAndIsNotCreditedWhenUnused() {
        val primary = forecast(WeatherDataSource.APPLE_WEATHER, wet = mapOf(10 to 2.0), current = WeatherCondition.RAIN)
        val merged = PrecipitationMerger.merge(primary, forecast(WeatherDataSource.OPEN_METEO), now)
        assertEquals(primary, merged)
    }

    /** A cold morning: the given condition and chance per hour of the day, other hours dry and cloudy. */
    private fun cold(
        source: WeatherDataSource,
        current: WeatherCondition,
        day: WeatherCondition,
        wet: Map<Int, Pair<WeatherCondition, Int>>,
        observedAt: Instant = now,
    ): WeatherSnapshot {
        val hours = TestClock.hours { index, time ->
            val entry = wet[index]
            HourlyForecast(
                time = time, temperature = 2.0, condition = entry?.first ?: WeatherCondition.CLOUDY,
                precipitationProbability = entry?.second ?: 5, precipitationMm = if (entry == null) 0.0 else 0.4,
            )
        }
        val today = DailyForecast(
            date = TestClock.date(0), minTemperature = 1.0, maxTemperature = 4.0,
            condition = day, precipitationProbability = 50, precipitationSumMm = 1.0,
        )
        val weather = CurrentWeather(observedAt, 2.0, -7.0, current, humidity = 84, windSpeedKmh = 27.0)
        return TestClock.snapshot(hours, current = weather, now = now, daily = listOf(today), source = source)
    }

    /** Phone report, Küçükçekmece: "hava karlı", then "yağmur ihtimali yüzde 49". */
    @Test fun snowFromTheSecondSourceIsSnowEverywhere() {
        val apple = cold(
            WeatherDataSource.APPLE_WEATHER, current = WeatherCondition.DRIZZLE, day = WeatherCondition.DRIZZLE,
            wet = mapOf(
                9 to (WeatherCondition.DRIZZLE to 49), 10 to (WeatherCondition.DRIZZLE to 44),
                11 to (WeatherCondition.DRIZZLE to 35),
            ),
        )
        val openMeteo = cold(
            WeatherDataSource.OPEN_METEO, current = WeatherCondition.SNOW, day = WeatherCondition.SNOW,
            wet = mapOf(
                9 to (WeatherCondition.RAIN to 70), 10 to (WeatherCondition.SNOW to 60),
                11 to (WeatherCondition.SNOW to 45),
            ),
        )
        val merged = PrecipitationMerger.merge(apple, openMeteo, now)
        assertEquals(WeatherCondition.SNOW, merged.current.condition)
        assertEquals(WeatherCondition.SNOW, merged.hourly[9].condition, "It is snowing now, so the current hour is snow")
        assertEquals(WeatherCondition.SNOW, merged.hourly[10].condition)
        assertEquals(WeatherCondition.SNOW, merged.hourly[11].condition)
        assertEquals(44, merged.hourly[10].precipitationProbability, "Only the type changes")
        assertEquals(WeatherCondition.SNOW, merged.daily[0].condition)
        assertEquals(WeatherDataSource.OPEN_METEO, merged.crossCheckSource)

        val analysis = WeatherSummaryEngine().analyze(merged, now)
        assertEquals(PrecipitationKind.SNOW, analysis.precipitation?.kind)
        val said = CharacterPersonalityEngine().precipitationSentences(analysis).joinToString(" ")
        assertTrue(said.contains("Şu sıralar kar var") && said.contains("ihtimali yüzde 49"), said)
        assertFalse(said.contains("yağmur"), said)
    }

    @Test fun secondSourceSnowKeepsThunderstormsDryHoursAndOldObservations() {
        val apple = cold(
            WeatherDataSource.APPLE_WEATHER, current = WeatherCondition.RAIN, day = WeatherCondition.CLOUDY,
            wet = mapOf(10 to (WeatherCondition.THUNDERSTORM to 70)),
        )
        val openMeteo = cold(
            WeatherDataSource.OPEN_METEO, current = WeatherCondition.SNOW, day = WeatherCondition.SNOW,
            wet = mapOf(10 to (WeatherCondition.SNOW to 60), 12 to (WeatherCondition.SNOW to 20)),
            observedAt = now.minusSeconds(3600),
        )
        val merged = PrecipitationMerger.merge(apple, openMeteo, now)
        assertEquals(WeatherCondition.RAIN, merged.current.condition, "An hour-old reading says nothing about now")
        assertEquals(WeatherCondition.THUNDERSTORM, merged.hourly[10].condition)
        assertEquals(WeatherCondition.CLOUDY, merged.hourly[12].condition, "A 20 % chance does not add snow to a dry hour")
        assertEquals(WeatherCondition.CLOUDY, merged.daily[0].condition)
    }

    /** Hail stays hail like a thunderstorm does: the second source's snow does not rename it (now, hours, or the day). */
    @Test fun secondSourceSnowDoesNotRenameHail() {
        val apple = cold(
            WeatherDataSource.APPLE_WEATHER, current = WeatherCondition.HAIL, day = WeatherCondition.HAIL,
            wet = mapOf(9 to (WeatherCondition.HAIL to 70), 10 to (WeatherCondition.HAIL to 60)),
        )
        val openMeteo = cold(
            WeatherDataSource.OPEN_METEO, current = WeatherCondition.SNOW, day = WeatherCondition.SNOW,
            wet = mapOf(9 to (WeatherCondition.SNOW to 60), 10 to (WeatherCondition.SNOW to 60)),
        )
        val merged = PrecipitationMerger.merge(apple, openMeteo, now)
        assertEquals(WeatherCondition.HAIL, merged.current.condition)
        assertEquals(WeatherCondition.HAIL, merged.hourly[9].condition)
        assertEquals(WeatherCondition.HAIL, merged.hourly[10].condition)
        assertEquals(WeatherCondition.HAIL, merged.daily[0].condition)
    }

    /** The "Yarın" card shows tomorrow evening on its own, more than 24 hours ahead in the morning. */
    @Test fun tomorrowEveningIsCheckedAndTheDayAfterIsNot() {
        fun snapshot(source: WeatherDataSource, wet: Set<Int>): WeatherSnapshot {
            val hours = TestClock.hours(72) { index, time ->
                HourlyForecast(
                    time = time, temperature = 2.0,
                    condition = if (index in wet) WeatherCondition.SNOW else WeatherCondition.CLOUDY,
                    precipitationProbability = if (index in wet) 70 else 5,
                    precipitationMm = if (index in wet) 1.0 else 0.0,
                )
            }
            return TestClock.snapshot(hours, now = now, source = source)
        }
        // Hour 46 is tomorrow 22:00, hour 49 the day after at 01:00.
        val merged = PrecipitationMerger.merge(
            snapshot(WeatherDataSource.APPLE_WEATHER, emptySet()),
            snapshot(WeatherDataSource.OPEN_METEO, setOf(46, 49)), now,
        )
        assertEquals(WeatherCondition.SNOW, merged.hourly[46].condition)
        assertEquals(WeatherCondition.CLOUDY, merged.hourly[49].condition)
    }

    @Test fun runningPeriodIsNamedAfterTheSnowFallingNow() {
        val snapshot = cold(
            WeatherDataSource.APPLE_WEATHER, current = WeatherCondition.SNOW, day = WeatherCondition.RAIN,
            wet = mapOf(
                9 to (WeatherCondition.SNOW to 70), 10 to (WeatherCondition.RAIN to 70),
                11 to (WeatherCondition.RAIN to 70),
            ),
        )
        assertEquals(PrecipitationKind.SNOW, WeatherSummaryEngine().analyze(snapshot, now).precipitation?.kind)
    }

    /** Not in the iOS tests: a change to the daily forecast alone must still be kept and credited. */
    @Test fun snowForTomorrowAloneIsKeptAndCredited() {
        val primary = forecast(WeatherDataSource.APPLE_WEATHER)
        val tomorrow = primary.daily[0].copy(date = TestClock.date(0, day = 15), condition = WeatherCondition.RAIN)
        val apple = primary.copy(daily = primary.daily + tomorrow)
        val openMeteo = forecast(WeatherDataSource.OPEN_METEO).copy(daily = listOf(tomorrow.copy(condition = WeatherCondition.SNOW)))
        val merged = PrecipitationMerger.merge(apple, openMeteo, now)
        assertEquals(WeatherCondition.SNOW, merged.daily[1].condition)
        assertEquals(WeatherDataSource.OPEN_METEO, merged.crossCheckSource)
    }

    @Test fun repositoryChecksOnlyAppleAndSurvivesFailure() = runTest {
        val wet = forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(10 to 2.0))
        suspend fun result(base: WeatherSnapshot, second: Result<WeatherSnapshot>): WeatherSnapshot =
            PrecipitationSecondOpinionRepository(FixedForecast(base), StubProvider(second), now = { now })
                .snapshot(base.place, forceRefresh = false)
        val apple = forecast(WeatherDataSource.APPLE_WEATHER)
        val checked = result(apple, Result.success(wet))
        assertEquals(WeatherCondition.RAIN, checked.hourly[10].condition)
        val failed = result(apple, Result.failure(networkError))
        assertEquals(apple, failed)
        val fallback = forecast(WeatherDataSource.WEATHER_API)
        val untouched = result(fallback, Result.success(wet))
        assertEquals(fallback, untouched)
    }

    /** Rain only the second source saw does not vanish because it did not answer this time, but it does when it takes it back. */
    @Test fun rainStaysWhenTheSecondSourceDoesNotAnswer() = runTest {
        val apple = forecast(WeatherDataSource.APPLE_WEATHER)
        val wet = forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(15 to 2.0))
        val dry = forecast(WeatherDataSource.OPEN_METEO)
        var time = now
        val base = object : WeatherRepository {
            override suspend fun snapshot(place: Place, forceRefresh: Boolean) =
                apple.copy(retrievedAt = time, expiresAt = time.plusSeconds(1800))
        }
        suspend fun rain(repository: PrecipitationSecondOpinionRepository, afterMinutes: Long): Boolean {
            time = now.plusSeconds(afterMinutes * 60)
            val snapshot = repository.snapshot(apple.place, forceRefresh = true)
            val isRain = snapshot.hourly[15].condition == WeatherCondition.RAIN
            assertEquals(isRain, snapshot.crossCheckSource != null)
            return isRain
        }
        val silent = PrecipitationSecondOpinionRepository(base, ScriptedProvider(listOf(wet, null, null)), now = { time })
        for ((minutes, expected) in listOf(0L to true, 174L to true, 180L to false)) {
            assertEquals(expected, rain(silent, minutes), "$minutes minutes after its only answer")
        }
        val changed = PrecipitationSecondOpinionRepository(base, ScriptedProvider(listOf(wet, dry)), now = { time })
        assertTrue(rain(changed, 0))
        assertFalse(rain(changed, 60), "its newest answer counts")
    }

    /** The second source, once the main one for want of Apple's, took the rain back: its older answer must not return it. */
    @Test fun aNewerMainForecastOfTheSecondSourceReplacesItsOlderAnswer() = runTest {
        val apple = forecast(WeatherDataSource.APPLE_WEATHER)
        val wet = forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(15 to 2.0))
        var time = now
        var main = apple
        val base = object : WeatherRepository {
            override suspend fun snapshot(place: Place, forceRefresh: Boolean) =
                main.copy(retrievedAt = time, expiresAt = time.plusSeconds(1800))
        }
        val repository = PrecipitationSecondOpinionRepository(base, ScriptedProvider(listOf(wet, null)), now = { time })
        val seen = listOf(apple, forecast(WeatherDataSource.OPEN_METEO), apple).mapIndexed { hours, forecast ->
            time = now.plusSeconds(hours * 3600L)
            main = forecast
            repository.snapshot(apple.place, forceRefresh = true).hourly[15].condition
        }
        assertEquals(listOf(WeatherCondition.RAIN, WeatherCondition.WINDY, WeatherCondition.WINDY), seen)
    }

    /** As slow as the client's own limits allow for one address: 5 s to connect and 5 s to read. */
    @Test fun aLateSecondAnswerCounts() = runTest {
        val apple = forecast(WeatherDataSource.APPLE_WEATHER)
        val late = ScriptedProvider(listOf(forecast(WeatherDataSource.OPEN_METEO, wet = mapOf(10 to 2.0))), delayMillis = 10_000)
        val snapshot = PrecipitationSecondOpinionRepository(FixedForecast(apple), late, now = { now }).snapshot(apple.place, forceRefresh = false)
        assertEquals(WeatherCondition.RAIN, snapshot.hourly[10].condition)
    }

    @Test fun windyAppleHourWithRainShowsRain() {
        fun condition(raw: String, chance: Double, mm: Double): WeatherCondition = AppleWeatherSnapshotBuilder.hourCondition(
            AppleWeatherSnapshotBuilder.Hour(
                time = now, temperature = 12.0, feelsLike = 10.0, condition = raw, precipitationChance = chance,
                precipitationMm = mm, windKmh = 35.0, gustKmh = null, uvIndex = 1,
            ),
        )
        assertEquals(WeatherCondition.RAIN, condition("windy", chance = 0.6, mm = 1.2))
        assertEquals(WeatherCondition.DRIZZLE, condition("breezy", chance = 0.4, mm = 0.2))
        assertEquals(WeatherCondition.WINDY, condition("windy", chance = 0.1, mm = 1.2))
        assertEquals(WeatherCondition.WINDY, condition("windy", chance = 0.9, mm = 0.0))
    }

    @Test fun remainingAmountIsSaid() {
        val snapshot = forecast(WeatherDataSource.APPLE_WEATHER, wet = mapOf(7 to 9.0, 10 to 2.0, 15 to 4.0))
        val analysis = WeatherSummaryEngine().analyze(snapshot, now)
        assertEquals(6.0, analysis.restOfDayPrecipitationMm)
        val query = ResolvedQuery(WeatherTopic.RAIN, DateReference.Today)
        val text = WeatherAnswerEngine().answer(query, snapshot, now).fullText
        assertTrue(text.contains("toplam yaklaşık 6 milimetre"), text)
    }
}
