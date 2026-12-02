package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.provider.HttpResponse
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.secondsSince
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Open-Meteo's ensemble API (https://open-meteo.com/en/docs/ensemble-api) with the NOAA GEFS members (iOS
 * `OpenMeteoEnsemble`). Free for non-commercial use under CC BY 4.0 (Open-Meteo confirmed on 2026-12-02 that the
 * free, ad-free app qualifies).
 *
 * What the API gives differs from GEFS files, and the differences are handled here:
 * - hourly values, interpolated from the model's 3 and 6 hourly steps; windows are rebuilt from the hours (sum for
 *   rain, extremes for temperature);
 * - no snow worth using (its snowfall is 8–10 % of the precipitation at +4 to +8 °C): the series stay empty and the
 *   snow comes from another model ([OpenMeteoECMWF]);
 * - wind as speed in km/h and direction instead of components;
 * - temperatures already moved to the height of a 90 m terrain model, so no second height correction is made;
 * - no 850 hPa temperature in this request: the series is left empty, never made up;
 * - no run time in the answer: the caller supplies it.
 */
object OpenMeteoEnsemble {
    /** The API's name of the GFS ensemble at 0.5°: 31 members, up to 35 days. */
    const val MODEL_NAME = "ncep_gefs05"
    const val ATTRIBUTION = "Veri: Open-Meteo.com (CC BY 4.0). Model: NOAA/NCEP GEFS."
    const val API_BASE = "https://ensemble-api.open-meteo.com"

    /** Not delivered by this source: left empty in every step (850 hPa temperature, snow). */
    internal val unavailable = setOf(
        ForecastVariable.TEMPERATURE_850HPA, ForecastVariable.SNOW_FRACTION, ForecastVariable.SNOW_DEPTH,
    )

    /** Variable → unit the answer must declare. Anything else means a different unit system. */
    internal val units = listOf(
        "temperature_2m" to "°C", "precipitation" to "mm", "wind_speed_10m" to "km/h", "wind_direction_10m" to "°",
        "relative_humidity_2m" to "%", "pressure_msl" to "hPa",
    )

    /**
     * The API interpolates the model's steps to hours, and next to a peak the hours can dip a little below zero
     * (-0.03 mm for GEFS, -0.6 mm over six hours for ECMWF). A sum this close to zero counts as dry; anything
     * further below is still refused.
     */
    internal const val INTERPOLATION_NOISE_MM = 1.0

    internal fun amount(sum: Double): Double = if (sum < 0 && sum >= -INTERPOLATION_NOISE_MM) 0.0 else sum

    /** Two decimals of a degree are about a kilometre: the model cell is 50 km wide. */
    internal fun url(coordinate: Coordinate, forecastDays: Int, base: String = "$API_BASE/v1/ensemble"): String =
        query(base, coordinate, units.joinToString(",") { it.first }, MODEL_NAME, min(35, max(1, forecastDays)))

    internal fun query(base: String, coordinate: Coordinate, hourly: String, model: String, days: Int): String =
        base + "?latitude=" + String.format(Locale.ROOT, "%.2f", coordinate.latitude) +
            "&longitude=" + String.format(Locale.ROOT, "%.2f", coordinate.longitude) +
            "&hourly=$hourly&models=$model&forecast_days=$days"

    /** Days of data from today 00:00 UTC needed to cover [horizonHours] after [run]. */
    internal fun forecastDays(run: ForecastRun, horizonHours: Int, now: Instant): Int {
        val start = now.truncatedTo(ChronoUnit.DAYS)
        val end = run.referenceTime.plusSeconds(horizonHours * 3600.0)
        return max(1, ceil(end.secondsSince(start) / 86_400).toInt())
    }

    // Reading the answer

    /** [run]: the model run the hours belong to (the answer doesn't say). */
    fun forecast(data: String, run: ForecastRun, requested: Coordinate, horizonHours: Int, now: Instant): EnsembleForecast {
        val answer = Answer.read(data, units)
        val members = GEFS.members
        val table = answer.table(units.map { it.first }, members)
        if (table["temperature_2m"].isNullOrEmpty()) throw LongRangeError.InvalidData("no temperature in the answer")

        val hours = GEFS.forecastHours(horizonHours)
        val result = ForecastVariable.entries.associateWith { mutableListOf<EnsembleStep>() }
        for (hour in hours) {
            val end = run.referenceTime.plusSeconds(hour * 3600.0)
            val start = end.plusSeconds(-GEFS.STEP_HOURS * 3600.0)
            val instant = mutableMapOf<ForecastVariable, MutableMap<Int, Double>>()
            val windowed = mutableMapOf<ForecastVariable, MutableMap<Int, Double>>()
            for (member in members) {
                // Windows: six hourly values ending at the step (7 for the extremes, to include the start).
                answer.window(table, "precipitation", member, end, 6)?.let {
                    windowed.getOrPut(ForecastVariable.PRECIPITATION) { mutableMapOf() }[member] = amount(it.sum())
                }
                answer.window(table, "temperature_2m", member, end, 7)?.let {
                    windowed.getOrPut(ForecastVariable.TEMPERATURE_2M_MAX) { mutableMapOf() }[member] = it.max()
                    windowed.getOrPut(ForecastVariable.TEMPERATURE_2M_MIN) { mutableMapOf() }[member] = it.min()
                }
                answer.at(table, "temperature_2m", member, end)?.let {
                    instant.getOrPut(ForecastVariable.TEMPERATURE_2M) { mutableMapOf() }[member] = it
                }
                answer.at(table, "relative_humidity_2m", member, end)?.let {
                    instant.getOrPut(ForecastVariable.RELATIVE_HUMIDITY_2M) { mutableMapOf() }[member] = min(100.0, max(0.0, it))
                }
                answer.at(table, "pressure_msl", member, end)?.let {
                    instant.getOrPut(ForecastVariable.SEA_LEVEL_PRESSURE) { mutableMapOf() }[member] = it
                }
                val speed = answer.at(table, "wind_speed_10m", member, end)
                val direction = answer.at(table, "wind_direction_10m", member, end)
                if (speed != null && direction != null) {
                    // The direction the wind comes from; components point where it blows to, in m/s.
                    val ms = speed / 3.6
                    val radians = direction * Math.PI / 180
                    instant.getOrPut(ForecastVariable.WIND_U_10M) { mutableMapOf() }[member] = -ms * sin(radians)
                    instant.getOrPut(ForecastVariable.WIND_V_10M) { mutableMapOf() }[member] = -ms * cos(radians)
                }
            }
            for (variable in ForecastVariable.entries) {
                if (variable in unavailable) continue
                val values = (if (variable.isWindowed) windowed[variable] else instant[variable]) ?: emptyMap()
                checkRange(variable, values)
                result.getValue(variable) += EnsembleStep(end, if (variable.isWindowed) start else null, values.toMap())
            }
        }
        if (result.getValue(ForecastVariable.TEMPERATURE_2M).none { it.values.isNotEmpty() }) {
            throw LongRangeError.InvalidData("the answer has no hours of this run")
        }
        return EnsembleForecast(
            model = ForecastModelID.GFS_ENSEMBLE, selection = RunSelection(run), requested = requested,
            gridPoint = Coordinate(answer.latitude, answer.longitude), gridSpacingDegrees = GEFS.GRID_SPACING,
            expectedMembers = members.size, horizonHours = hours.lastOrNull() ?: horizonHours,
            series = result, retrievedAt = now, modelElevation = answer.elevation, provenance = ForecastProvenance.OPEN_METEO,
        )
    }

    internal fun checkRange(variable: ForecastVariable, values: Map<Int, Double>) {
        for ((member, value) in values) {
            if (value !in variable.plausibleRange) {
                throw LongRangeError.InvalidData("$variable of member $member out of range: $value")
            }
        }
    }

    /** JSON numbers; null, strings and anything else are no number. */
    internal fun number(value: JsonElement?): Double? =
        (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    private val hourFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT)

    /** "2026-12-01T06:00" → instant, for every hour of the answer; consecutive hours only. */
    internal fun hourIndex(times: List<String>): Map<Instant, Int> {
        val index = mutableMapOf<Instant, Int>()
        var previous: Instant? = null
        times.forEachIndexed { i, text ->
            val date = try {
                LocalDateTime.parse(text, hourFormat).toInstant(ZoneOffset.UTC)
            } catch (e: DateTimeParseException) {
                throw LongRangeError.InvalidData("time $text")
            }
            if (previous != null && date.secondsSince(previous!!) != 3600.0) {
                throw LongRangeError.InvalidData("hours are not consecutive")
            }
            index[date] = i
            previous = date
        }
        return index
    }

    /** The parts of an ensemble answer both Open-Meteo sources read. */
    internal class Answer(
        val hourly: JsonObject,
        val times: List<String>,
        val latitude: Double,
        val longitude: Double,
        val elevation: Double?,
        val index: Map<Instant, Int>,
    ) {
        /** name → member → one number per hour (null for an hour without a number). */
        fun table(names: List<String>, members: List<Int>): Map<String, Map<Int, List<Double?>>> {
            val table = mutableMapOf<String, MutableMap<Int, List<Double?>>>()
            for (name in names) {
                for (member in members) {
                    val key = if (member == 0) name else name + "_member" + String.format(Locale.ROOT, "%02d", member)
                    val raw = hourly[key] as? JsonArray ?: continue
                    if (raw.size != times.size) continue
                    table.getOrPut(name) { mutableMapOf() }[member] = raw.map { number(it) }
                }
            }
            return table
        }

        fun at(table: Map<String, Map<Int, List<Double?>>>, name: String, member: Int, time: Instant): Double? {
            val i = index[time] ?: return null
            return table[name]?.get(member)?.get(i)
        }

        /** The values of the last [count] hours up to and including [end], or null if any is missing. */
        fun window(table: Map<String, Map<Int, List<Double?>>>, name: String, member: Int, end: Instant, count: Int): List<Double>? {
            val values = (0 until count).map { at(table, name, member, end.plusSeconds(-it * 3600.0)) }
            return if (values.any { it == null }) null else values.filterNotNull()
        }

        companion object {
            fun read(data: String, units: List<Pair<String, String>>): Answer {
                val root = try {
                    Json.parseToJsonElement(data) as? JsonObject
                } catch (e: Exception) {
                    null
                }
                val hourly = root?.get("hourly") as? JsonObject
                val times = (hourly?.get("time") as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                val latitude = number(root?.get("latitude"))
                val longitude = number(root?.get("longitude"))
                if (root == null || hourly == null || times == null || times.any { it == null } || latitude == null || longitude == null) {
                    throw LongRangeError.InvalidData("unreadable ensemble answer")
                }
                if (number(root["utc_offset_seconds"]) != 0.0) throw LongRangeError.InvalidData("times are not UTC")
                val declared = root["hourly_units"] as? JsonObject
                for ((name, unit) in units) {
                    val value = (declared?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (value != unit) throw LongRangeError.InvalidData("unit of $name: $value")
                }
                val hours = times.filterNotNull()
                return Answer(hourly, hours, latitude, longitude, number(root["elevation"]), hourIndex(hours))
            }
        }
    }
}

/** What Open-Meteo says about a model besides its numbers, shared by the sources built on its ensemble API. */
internal object OpenMeteoStatus {
    /** When the newest run of the model started, from the model's status file. Runs start every six hours. */
    suspend fun currentRun(http: HttpClient, apiBase: String, model: String): ForecastRun {
        val response = http.get("$apiBase/data/$model/static/meta.json")
        check(response)
        val root = try {
            Json.parseToJsonElement(response.text) as? JsonObject
        } catch (e: Exception) {
            null
        }
        val seconds = OpenMeteoEnsemble.number(root?.get("last_run_initialisation_time"))
        if (seconds == null || seconds <= 0 || seconds % (GEFS.STEP_HOURS * 3600.0) != 0.0) {
            throw LongRangeError.InvalidData("unreadable status file")
        }
        return ForecastRun(Instant.ofEpochSecond(seconds.toLong()))
    }

    fun check(response: HttpResponse) {
        if (response.statusCode == 429) throw LongRangeError.RateLimited
        if (response.statusCode != 200) throw LongRangeError.Network
    }
}

/** Open-Meteo's GEFS members behind the provider interface (iOS `OpenMeteoEnsembleProvider`). */
class OpenMeteoEnsembleProvider(
    private val http: HttpClient,
    private val apiBase: String = OpenMeteoEnsemble.API_BASE,
) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.GFS_ENSEMBLE

    override fun gridPoint(coordinate: Coordinate) = GEFS.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(currentRun())

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val days = OpenMeteoEnsemble.forecastDays(selection.run, horizonHours, now)
        val response = http.get(OpenMeteoEnsemble.url(coordinate, days, "$apiBase/v1/ensemble"))
        OpenMeteoStatus.check(response)
        val forecast = OpenMeteoEnsemble.forecast(response.text, selection.run, coordinate, horizonHours, now)
        // The answer has no run time, so it is taken to belong to the run of the status file. If a newer run arrived
        // between the two requests, the hours belong to that one: better no data than data under the wrong run.
        if (currentRun() != selection.run) throw LongRangeError.Network
        return forecast
    }

    private suspend fun currentRun() = OpenMeteoStatus.currentRun(http, apiBase, OpenMeteoEnsemble.MODEL_NAME)
}
