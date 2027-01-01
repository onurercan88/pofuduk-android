package com.pofuduk.core.widget

import java.time.Instant

/** The moments at which the widget looks different, known in advance from the stored forecast. */
object WidgetTimeline {
    /**
     * Ascending, without doubles, all after [now]. The stored hours decide, not the clock's: some zones are half an hour
     * off. Android sets its alarm for the first one.
     */
    fun changes(forecast: WidgetForecast, now: Instant): List<Instant> {
        val end = forecast.expiredFrom
        val hours = forecast.snapshot.hourly.map { it.time }
        val moments = hours.filter { it < end }.toMutableSet()
        // Where the next hour is missing, this one still ends after an hour.
        for (hour in hours) if (hour.plusSeconds(3600) < end) moments += hour.plusSeconds(3600)
        // The reading ends here, unless a stored hour follows at once anyway.
        val readingEnd = forecast.snapshot.expiresAt
        val hourFollows = hours.any { it >= readingEnd && it <= readingEnd.plusSeconds(5 * 60) }
        if (readingEnd < end && !hourFollows) moments += readingEnd
        // Day and night change the look in the middle of an hour.
        moments += forecast.snapshot.daily.flatMap { listOfNotNull(it.sunrise, it.sunset) }.filter { it < end }
        moments += end
        return moments.filter { it > now }.sorted()
    }

    /** One entry of the iPhone's timeline for each. */
    fun entryDates(forecast: WidgetForecast?, now: Instant): List<Instant> =
        listOf(now) + (forecast?.let { changes(it, now) } ?: emptyList())
}
