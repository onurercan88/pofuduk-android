package com.pofuduk.core.widget

import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import java.time.Instant

/** Forecasts for the widget tests: the sample scenarios as if Apple Weather had sent them for a chosen place. */
internal object WidgetData {
    fun snapshot(
        scenario: MockWeatherData.Scenario, fetched: Instant, change: (WeatherSnapshot) -> WeatherSnapshot = { it },
    ): WeatherSnapshot {
        val s = MockWeatherData.snapshot(scenario, fetched)
        return change(s.copy(source = WeatherDataSource.APPLE_WEATHER, place = s.place.copy(source = LocationSource.MANUAL)))
    }

    fun forecast(
        scenario: MockWeatherData.Scenario, fetched: Instant, change: (WeatherSnapshot) -> WeatherSnapshot = { it },
    ): WidgetForecast = WidgetForecast.of(snapshot(scenario, fetched, change))!!

    fun content(
        scenario: MockWeatherData.Scenario, fetched: Instant, at: Instant = fetched,
        change: (WeatherSnapshot) -> WeatherSnapshot = { it },
    ): WidgetContent = WidgetContent(forecast(scenario, fetched, change), at)
}
