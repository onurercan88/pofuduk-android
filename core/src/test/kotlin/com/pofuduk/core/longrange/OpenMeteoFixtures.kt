package com.pofuduk.core.longrange

import com.pofuduk.core.provider.HttpResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Real answers of Open-Meteo's ensemble API (2026-12-01, models=ncep_gefs05, 41.01 N 28.98 E, forecast_days=1), cut
 * down to the control and the first three members; the files are the ones of the iOS tests. Open-Meteo.com data,
 * CC BY 4.0.
 */
object OpenMeteoFixtures {
    private fun resource(name: String): String =
        checkNotNull(OpenMeteoFixtures::class.java.getResourceAsStream("/openmeteo/$name")) { "missing resource $name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    /** The real status file of the model (2026-12-01): the newest run started at 06.00 UTC that day. */
    val meta: String = resource("meta.json")
    val realExcerpt: String = resource("realExcerpt.json")
}

/** Open-Meteo "hourly" answers with 31 members in the real format, as the iOS tests build them. */
internal object OpenMeteoAnswers {
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC)

    /**
     * An answer in the real format. `values(variable, member, hourIndex)`; null = null in the JSON.
     * [names] lists the variables and their units (default: those of the GEFS source).
     */
    fun answer(
        members: Int = 31, hours: Int = 24, start: Instant = LongRangeFixtures.utc(2026, 12, 1), offset: Int = 0,
        units: Map<String, String> = emptyMap(), skipHour: Int? = null,
        names: List<Pair<String, String>> = OpenMeteoEnsemble.units,
        latitude: Double = 41.0, longitude: Double = 29.0, elevation: Double = 36.0,
        values: (String, Int, Int) -> Double?,
    ): String {
        val times = (0 until hours).map { timeFormat.format(start.plusSeconds(it * 3600L)) }.toMutableList()
        if (skipHour != null) times.removeAt(skipHour)
        val hourly = mutableMapOf<String, kotlinx.serialization.json.JsonElement>("time" to JsonArray(times.map { JsonPrimitive(it) }))
        val declared = mutableMapOf<String, kotlinx.serialization.json.JsonElement>("time" to JsonPrimitive("iso8601"))
        for ((name, unit) in names) {
            declared[name] = JsonPrimitive(units[name] ?: unit)
            for (member in 0 until members) {
                val key = if (member == 0) name else name + "_member" + String.format(Locale.ROOT, "%02d", member)
                hourly[key] = JsonArray((times.indices).map { index ->
                    values(name, member, index)?.let { JsonPrimitive(it) } ?: JsonNull
                })
                declared[key] = JsonPrimitive(units[name] ?: unit)
            }
        }
        val root = JsonObject(mapOf(
            "latitude" to JsonPrimitive(latitude), "longitude" to JsonPrimitive(longitude), "utc_offset_seconds" to JsonPrimitive(offset),
            "timezone" to JsonPrimitive("GMT"), "elevation" to JsonPrimitive(elevation),
            "hourly_units" to JsonObject(declared), "hourly" to JsonObject(hourly),
        ))
        return Json.encodeToString(JsonObject.serializer(), root)
    }

    fun ok(text: String) = HttpResponse(text.toByteArray(), 200)

    /**
     * The status file with another run time (the real one says 1796104800 = 2026-12-01 06.00 UTC). [dataEndAfter]: how
     * many hours the data reach after the run (the end itself excluded), 387 in the real file of a run that ends at 384 h.
     */
    fun metaFile(run: Long, dataEndAfter: Int = 387): String = OpenMeteoFixtures.meta
        .replace("1796104800", run.toString()).replace("1797498000", (run + dataEndAfter * 3600L).toString())

    /** Serves the status file and [data]; [statusFile] gets the number of the status request (1, 2, ...). */
    fun server(data: String, statusFile: (Int) -> HttpResponse): RoutedHttpClient {
        val metaCalls = AtomicInteger()
        return RoutedHttpClient { url ->
            if (URI(url).path.endsWith("meta.json")) statusFile(metaCalls.incrementAndGet()) else ok(data)
        }
    }
}
