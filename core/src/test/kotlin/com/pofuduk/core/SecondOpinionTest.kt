package com.pofuduk.core

import com.pofuduk.core.conversation.DateReference
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherAnswerEngine
import com.pofuduk.core.conversation.WeatherTopic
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
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class FixedForecast(val value: WeatherSnapshot) : WeatherRepository {
    override suspend fun snapshot(place: Place, forceRefresh: Boolean) = value
}

private class StubProvider(val result: Result<WeatherSnapshot>) : WeatherProvider {
    override val source = WeatherDataSource.OPEN_METEO
    override val maxForecastDays = 5
    override suspend fun fetchSnapshot(place: Place): WeatherSnapshot = result.getOrThrow()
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

    @Test fun secondSourceNeverRemovesRainAndIsNotCreditedWhenUnused() {
        val primary = forecast(WeatherDataSource.APPLE_WEATHER, wet = mapOf(10 to 2.0), current = WeatherCondition.RAIN)
        val merged = PrecipitationMerger.merge(primary, forecast(WeatherDataSource.OPEN_METEO), now)
        assertEquals(primary, merged)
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
