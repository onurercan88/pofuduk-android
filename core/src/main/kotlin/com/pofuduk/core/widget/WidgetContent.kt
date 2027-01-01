package com.pofuduk.core.widget

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.CurrentWeather
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.WeatherCondition
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.model.isDaylight
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.foundationWeekday
import com.pofuduk.core.util.secondsSince
import java.time.Instant
import java.time.ZoneId

/** Where the weather on the widget comes from. */
enum class WidgetSource {
    APPLE_WEATHER, OPEN_METEO, WEATHER_API, DEMO;

    /** [appleName]: how this platform writes Apple's text mark. */
    internal fun text(appleName: String): String = when (this) {
        APPLE_WEATHER -> appleName
        OPEN_METEO -> WeatherDataSource.OPEN_METEO.attribution
        WEATHER_API -> WeatherDataSource.WEATHER_API.attribution
        DEMO -> WeatherDataSource.DEMO.attribution
    }

    internal companion object {
        fun of(source: WeatherDataSource): WidgetSource = when (source) {
            WeatherDataSource.APPLE_WEATHER -> APPLE_WEATHER
            WeatherDataSource.OPEN_METEO -> OPEN_METEO
            WeatherDataSource.WEATHER_API -> WEATHER_API
            WeatherDataSource.DEMO -> DEMO
        }
    }
}

/** One of the next hours on the medium widget. */
data class WidgetHour(
    val time: Instant,
    /** "15.00" */
    val label: String,
    val condition: WeatherCondition,
    val isDay: Boolean,
    /** "22°" */
    val temperature: String,
    /** "%70"; null below 20 %. */
    val chance: String?,
)

/** Everything the home screen widget shows at one moment: a stored forecast and the clock, nothing else. */
@ConsistentCopyVisibility
data class WidgetContent internal constructor(
    val state: State,
    /** "Kadıköy" */
    val placeName: String,
    /** "Kadıköy, İstanbul" */
    val placeFull: String,
    /** "Yaklaşık konum" / "Son bilinen konum" */
    val placeNote: String? = null,
    /** "17°" */
    val temperature: String? = null,
    /** "Parçalı bulutlu"; empty without weather. */
    val conditionTitle: String = "",
    val condition: WeatherCondition? = null,
    val isDay: Boolean = true,
    val theme: WeatherTheme = WeatherTheme.CLOUDY,
    val mood: CharacterMood,
    /** "9° / 18°" */
    val range: String? = null,
    /** Small widget, at most 42 characters. */
    val sentence: String,
    /** Medium widget, at most 60 characters. */
    val longSentence: String = sentence,
    /** The next 5. */
    val hours: List<WidgetHour> = emptyList(),
    /** When the forecast was fetched, always with the day: "Cum 14.30". */
    val dataTime: String? = null,
    /**
     * The same in the small widget: "Veri 14.30". Without the first word it was taken for a clock that stands still. The day has
     * no room, and nothing is drawn for longer than [WidgetForecast.MAX_AGE_SECONDS], so the hour alone is clear.
     */
    val smallDataLine: String? = null,
    /** "16.00 tahmini", only in the forecast state. */
    val forecastNote: String? = null,
    val sources: List<WidgetSource> = emptyList(),
    /** One spoken label for the whole widget. */
    val accessibilityLabel: String,
) {
    enum class State {
        /** The reading of the last fetch, still fresh. */
        READING,
        /** The stored forecast for this hour. */
        FORECAST,
        /** Nothing to show for this moment (too old, no hour, clock set back): Pofuduk sleeps. */
        ASLEEP,
        /** The app has not stored a forecast yet. */
        NO_DATA,
    }

    // Small lines

    /** Medium header: "Kadıköy, İstanbul" or "Kadıköy · Yaklaşık konum". */
    val headerLine: String get() = placeNote?.let { "$placeName · $it" } ?: placeFull

    /** Medium footer, left: "Veri: Cum 14.30", "16.00 tahmini · Veri: Cum 14.30". Asleep, in both sizes: "Güncel veri yok". */
    val dataLine: String?
        get() = if (state == State.ASLEEP) NO_CURRENT_DATA
        else dataTime?.let { (forecastNote?.let { note -> "$note · " } ?: "") + "Veri: $it" }

    /** "Apple Weather, Open-Meteo.com"; empty without weather. [appleName]: this platform's text mark. */
    fun sourceText(appleName: String): String = sourceText(sources, appleName)

    companion object {
        private const val NO_CURRENT_DATA = "Güncel veri yok"
        private val shortWeekdays = listOf("Paz", "Pzt", "Sal", "Çar", "Per", "Cum", "Cmt")

        operator fun invoke(forecast: WidgetForecast?, at: Instant): WidgetContent {
            if (forecast == null) {
                return WidgetContent(
                    state = State.NO_DATA, placeName = "Pofuduk", placeFull = "Pofuduk", mood = CharacterMood.HAPPY,
                    sentence = "Merhaba! Dokun, havayı anlatayım.",
                    accessibilityLabel = "Pofuduk. Havayı göstermem için dokun.",
                )
            }
            val place = forecast.snapshot.place
            val (snapshot, hour) = shown(forecast, at) ?: return WidgetContent(
                state = State.ASLEEP, placeName = place.district ?: place.name, placeFull = place.displayName,
                mood = CharacterMood.SLEEPING, sentence = "Uyuyakalmışım! Dokun, bakayım.",
                accessibilityLabel = "Pofuduk. ${place.displayName}. $NO_CURRENT_DATA. Yenilemek için dokun.",
            )
            return weather(snapshot, hour, at)
        }

        /** [hour]: start of the forecast hour that is shown; null for a reading. */
        private fun weather(snapshot: WeatherSnapshot, hour: Instant?, at: Instant): WidgetContent {
            val place = snapshot.place
            val zone = place.timeZone
            val a = WeatherSummaryEngine().analyze(snapshot, at)
            val said = WidgetSentences.make(a, snapshot.hourly, isReading = hour == null)
            val conditionName = TurkishFormatting.conditionName(a.current.condition, a.current.isDay)
            val clock = TurkishFormatting.clockTime(snapshot.retrievedAt, zone)
            val note = placeNote(place.source)
            val hourNote = hour?.let { "${TurkishFormatting.clockTime(it, zone)} tahmini" }
            val sources = listOfNotNull(snapshot.source, snapshot.crossCheckSource).distinct().map(WidgetSource::of)
            val low = a.minTemperature
            val high = a.maxTemperature
            return WidgetContent(
                state = if (hour == null) State.READING else State.FORECAST,
                placeName = place.district ?: place.name,
                placeFull = place.displayName,
                placeNote = note,
                temperature = TurkishFormatting.shortTemperature(a.current.temperature),
                conditionTitle = conditionName.capitalizedFirstTurkish(),
                condition = a.current.condition,
                isDay = a.current.isDay,
                theme = a.theme,
                // Same rule as the briefing: a likely thunderstorm later today makes the look serious.
                mood = if (a.outlookTheme == WeatherTheme.STORMY) CharacterMood.WARNING
                else CharacterPersonalityEngine().restingMood(a.theme),
                range = if (low != null && high != null) {
                    "${TurkishFormatting.shortTemperature(low)} / ${TurkishFormatting.shortTemperature(high)}"
                } else {
                    null
                },
                sentence = said.short,
                longSentence = said.long,
                hours = hours(snapshot, zone, at),
                dataTime = "${shortWeekdays[snapshot.retrievedAt.foundationWeekday(zone) - 1]} $clock",
                smallDataLine = "Veri $clock",
                forecastNote = hourNote,
                sources = sources,
                accessibilityLabel = listOfNotNull("Pofuduk", place.displayName, note).joinToString(". ") + ". " +
                    (hourNote?.let { "Saat $it: " } ?: "") +
                    "${TurkishFormatting.temperature(a.current.temperature)}, $conditionName. ${said.long} " +
                    "Verinin saati ${TurkishFormatting.weekdayName(snapshot.retrievedAt, zone)} $clock. Kaynak: " +
                    sourceText(sources, WeatherDataSource.APPLE_WEATHER.attribution) + ".",
            )
        }

        private fun hours(snapshot: WeatherSnapshot, zone: ZoneId, at: Instant): List<WidgetHour> =
            snapshot.hourly.filter { it.time > at }.take(5).map { h ->
                WidgetHour(
                    time = h.time, label = TurkishFormatting.clockTime(h.time, zone), condition = h.condition,
                    isDay = snapshot.daily.isDaylight(h.time, zone), temperature = TurkishFormatting.shortTemperature(h.temperature),
                    chance = h.precipitationProbability?.takeIf { it >= 20 }?.let { "%$it" },
                )
            }

        private fun sourceText(sources: List<WidgetSource>, appleName: String): String =
            sources.joinToString(", ") { it.text(appleName) }

        private fun placeNote(source: LocationSource): String? = when (source) {
            LocationSource.IP_APPROXIMATE -> "Yaklaşık konum"
            LocationSource.LAST_KNOWN -> "Son bilinen konum"
            LocationSource.GPS, LocationSource.MANUAL, LocationSource.DEMO -> null
        }

        /** The snapshot to tell about, and the forecast hour it was made for (null for a reading); null = asleep. */
        private fun shown(forecast: WidgetForecast, at: Instant): Pair<WeatherSnapshot, Instant?>? {
            val snapshot = forecast.snapshot
            if (forecast.isFromFuture(at) || at >= forecast.expiredFrom) return null
            if (at < snapshot.expiresAt) return snapshot to null
            val h = snapshot.hourly.lastOrNull { it.time <= at }?.takeIf { at.secondsSince(it.time) < 3600 } ?: return null
            // `WeatherSummaryEngine` always reads `current`: it gets the hour of the forecast instead of the old reading.
            val current = CurrentWeather(
                time = h.time, temperature = h.temperature, feelsLike = h.feelsLike ?: h.temperature, condition = h.condition,
                humidity = snapshot.current.humidity, windSpeedKmh = h.windSpeedKmh ?: 0.0, windGustKmh = h.windGustKmh,
                windDirectionDegrees = null, uvIndex = h.uvIndex,
                isDay = snapshot.daily.isDaylight(at, snapshot.place.timeZone),
            )
            return snapshot.copy(current = current) to h.time
        }
    }
}
