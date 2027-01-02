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
import kotlin.math.floor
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
 * - cloud cover in %: the mean of each window, and only an extra ([extras]);
 * - temperatures already moved to the height of a 90 m terrain model, so no second height correction is made;
 * - no 850 hPa temperature in this request: the series is left empty, never made up;
 * - no run time in the answer: the caller supplies it;
 * - a run of 00:00 arrives in two deliveries, which don't join smoothly ([lastHour], [joinHours]).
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
     * Asked for as well, but no report depends on it: the cloud cover only gives the far days their sky
     * (`DayTendency`). Missing, in another unit or with holes, it is left out and the report is the same as without it.
     */
    internal val extraUnits = listOf("cloud_cover" to "%")
    internal val extras = setOf(ForecastVariable.CLOUD_COVER)

    /**
     * The API interpolates the model's steps to hours, and next to a peak the hours can dip a little below zero
     * (-0.03 mm for GEFS, -0.6 mm over six hours for ECMWF). A sum this close to zero counts as dry; anything
     * further below is still refused.
     */
    internal const val INTERPOLATION_NOISE_MM = 1.0

    internal fun amount(sum: Double): Double = if (sum < 0 && sum >= -INTERPOLATION_NOISE_MM) 0.0 else sum

    /** Two decimals of a degree are about a kilometre: the model cell is 50 km wide. */
    internal fun url(coordinate: Coordinate, forecastDays: Int, base: String = "$API_BASE/v1/ensemble"): String =
        query(base, coordinate, (units + extraUnits).joinToString(",") { it.first }, MODEL_NAME, min(35, max(1, forecastDays)))

    internal fun query(base: String, coordinate: Coordinate, hourly: String, model: String, days: Int): String =
        base + "?latitude=" + String.format(Locale.ROOT, "%.2f", coordinate.latitude) +
            "&longitude=" + String.format(Locale.ROOT, "%.2f", coordinate.longitude) +
            "&hourly=$hourly&models=$model&forecast_days=$days"

    /**
     * Days of data from today 00:00 UTC needed to cover [horizonHours] after [run], that hour itself included: a day
     * ends at 23:00, so a run of 00:00 needs one day more than its hours fill. Without it the last window was missing,
     * and with it the 16th day of every report made from the 00:00 run.
     */
    internal fun forecastDays(run: ForecastRun, horizonHours: Int, now: Instant): Int {
        val start = now.truncatedTo(ChronoUnit.DAYS)
        val end = run.referenceTime.plusSeconds(horizonHours * 3600.0)
        return max(1, floor(end.secondsSince(start) / 86_400).toInt() + 1)
    }

    // The run of 00:00

    /**
     * The last hour a report can need: its 16th day ends 16 days after a day that began at most
     * [LongRangeForecastService.MAXIMUM_RUN_AGE_SECONDS] after the run, and its last window up to one step later.
     * Counted from the run and not from now, because a copy is kept per run and still read the next day.
     */
    internal val farthestHour =
        GEFS.MAX_HORIZON_HOURS + (LongRangeForecastService.MAXIMUM_RUN_AGE_SECONDS / 3600).toInt() + GEFS.STEP_HOURS

    /**
     * How far to read [run], when Open-Meteo has it beyond the regular 384 hours; null = the regular horizon.
     *
     * Only the run of 00:00 goes on (to 35 days), and it comes in two deliveries: 384 hours in the morning, the rest
     * almost a day later (2026-12-30: at 03:50 UTC for the run of the 29th). From then until the next run the status
     * file names yesterday's 00:00 run again, and 384 hours after that the 16th day isn't over anywhere in Europe.
     * Until the second delivery the later hours of an answer are those of an older run, so the end of the data in the
     * status file decides: run + 387 h after the first delivery, + 843 h after the second.
     *
     * After the second one the first 384 hours of the answer are no longer this run's: the runs since then have replaced
     * them, last the one of 18:00 (2026-12-30). The status file doesn't say so, and the report gives the run it names:
     * 18 hours too early.
     */
    internal fun lastHour(run: ForecastRun, dataEnd: Instant?): Int? {
        if (dataEnd == null || run.referenceTime.atOffset(ZoneOffset.UTC).hour != 0) return null
        // The end itself is not covered any more.
        val covered = ceil(dataEnd.secondsSince(run.referenceTime) / 3600).toInt() - 1
        val last = min(covered, farthestHour) / GEFS.STEP_HOURS * GEFS.STEP_HOURS
        return last.takeIf { it > GEFS.MAX_HORIZON_HOURS }
    }

    /**
     * The ends of the first two windows of the second delivery. It brings the hours 390, 396, 402, …, and the API fills
     * the three-hourly steps between them, but not the first ones: at 387 and 393 h the temperature of another run
     * stays, with other members (real answer of 2026-12-30: single members jump by 7 °C and back). With those hours
     * the highs of the day were 1.4 °C too high and the lows 1.5 °C too low (Istanbul), so these two windows take their
     * temperatures from the delivered hours only, and their cloud cover, so that no member mixes two runs. Rain needs
     * nothing: both halves of a window are replaced.
     */
    internal val joinHours = (GEFS.MAX_HORIZON_HOURS + 1)..(GEFS.MAX_HORIZON_HOURS + 2 * GEFS.STEP_HOURS)

    // Reading the answer

    /**
     * [run]: the model run the hours belong to (the answer doesn't say). [lastHour]: read on to this hour of the run, as
     * far as the answer has whole windows (see the function of that name).
     */
    fun forecast(
        data: String,
        run: ForecastRun,
        requested: Coordinate,
        horizonHours: Int,
        now: Instant,
        lastHour: Int? = null,
    ): EnsembleForecast {
        val answer = Answer.read(data, units)
        val members = GEFS.members
        val table = answer.table((units + extraUnits.filter { (name, unit) -> answer.unit(name) == unit }).map { it.first }, members)
        if (table["temperature_2m"].isNullOrEmpty()) throw LongRangeError.InvalidData("no temperature in the answer")

        var hours = GEFS.forecastHours(horizonHours)
        if (lastHour != null && hours.lastOrNull() == GEFS.MAX_HORIZON_HOURS) {
            hours = hours + (GEFS.MAX_HORIZON_HOURS + GEFS.STEP_HOURS..lastHour step GEFS.STEP_HOURS)
        }

        /** The values of a window that ends at [hour] of the run: its last [count] hours, at the join only the delivered ones. */
        fun windowValues(name: String, member: Int, hour: Int, end: Instant, count: Int): List<Double>? {
            if (hour !in joinHours) return answer.window(table, name, member, end, count)
            val last = answer.at(table, name, member, end) ?: return null
            if (hour - GEFS.STEP_HOURS !in joinHours) return listOf(last)
            return answer.at(table, name, member, end.plusSeconds(-GEFS.STEP_HOURS * 3600.0))?.let { listOf(it, last) }
        }

        var lastRead = hours.lastOrNull() ?: horizonHours
        val result = ForecastVariable.entries.associateWith { mutableListOf<EnsembleStep>() }
        for (hour in hours) {
            val end = run.referenceTime.plusSeconds(hour * 3600.0)
            val start = end.plusSeconds(-GEFS.STEP_HOURS * 3600.0)
            val instant = mutableMapOf<ForecastVariable, MutableMap<Int, Double>>()
            val windowed = mutableMapOf<ForecastVariable, MutableMap<Int, Double>>()
            for (member in members) {
                // Windows: six hourly values ending at the step.
                answer.window(table, "precipitation", member, end, 6)?.let {
                    windowed.getOrPut(ForecastVariable.PRECIPITATION) { mutableMapOf() }[member] = amount(it.sum())
                }
                // The extremes: seven hours, to include the start.
                windowValues("temperature_2m", member, hour, end, 7)?.let {
                    windowed.getOrPut(ForecastVariable.TEMPERATURE_2M_MAX) { mutableMapOf() }[member] = it.max()
                    windowed.getOrPut(ForecastVariable.TEMPERATURE_2M_MIN) { mutableMapOf() }[member] = it.min()
                }
                windowValues("cloud_cover", member, hour, end, 6)?.let {
                    windowed.getOrPut(ForecastVariable.CLOUD_COVER) { mutableMapOf() }[member] = min(100.0, max(0.0, it.average()))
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
            // Beyond the regular horizon nothing is listed as missing: the first window that isn't whole ends the series
            // (an extra may be missing there too).
            val hasGap = hour > GEFS.MAX_HORIZON_HOURS && ForecastVariable.entries.any { variable ->
                val count = (if (variable.isWindowed) windowed[variable] else instant[variable])?.size ?: 0
                variable !in unavailable && variable !in extras && (count == 0 || count < (result.getValue(variable).lastOrNull()?.values?.size ?: 0))
            }
            if (hasGap) {
                lastRead = hour - GEFS.STEP_HOURS
                break
            }
            // The instants at 384 h are still another run's than the hours from here on, with other members, and in
            // Turkey and Europe they are on the day after the join: its strongest wind was that of two scenarios
            // (Istanbul, 2026-12-30: 20 instead of 14 km/h). The windows that end there are whole and stay.
            if (hour == GEFS.MAX_HORIZON_HOURS + GEFS.STEP_HOURS) {
                ForecastVariable.entries.filter { !it.isWindowed }.forEach { result.getValue(it).removeLastOrNull() }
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
            model = ForecastModelID.GFS_ENSEMBLE, selection = RunSelection(run, lastHour = lastHour), requested = requested,
            gridPoint = Coordinate(answer.latitude, answer.longitude), gridSpacingDegrees = GEFS.GRID_SPACING,
            expectedMembers = members.size, horizonHours = lastRead,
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
        private val declared: JsonObject?,
    ) {
        /** The unit the answer declares for a variable; null without one. */
        fun unit(name: String): String? = unit(declared, name)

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
                    val value = unit(declared, name)
                    if (value != unit) throw LongRangeError.InvalidData("unit of $name: $value")
                }
                val hours = times.filterNotNull()
                return Answer(hourly, hours, latitude, longitude, number(root["elevation"]), hourIndex(hours), declared)
            }

            private fun unit(declared: JsonObject?, name: String): String? =
                (declared?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
        }
    }
}

/** What Open-Meteo says about a model besides its numbers, shared by the sources built on its ensemble API. */
internal object OpenMeteoStatus {
    /** When the newest run of the model started, from the model's status file. Runs start every six hours. */
    suspend fun currentRun(http: HttpClient, apiBase: String, model: String): ForecastRun = current(http, apiBase, model).first

    /** That run, and the end of the time its data cover (that hour excluded; null when the file doesn't say). */
    suspend fun current(http: HttpClient, apiBase: String, model: String): Pair<ForecastRun, Instant?> {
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
        val dataEnd = OpenMeteoEnsemble.number(root?.get("data_end_time"))?.let { Instant.ofEpochSecond(it.toLong()) }
        return ForecastRun(Instant.ofEpochSecond(seconds.toLong())) to dataEnd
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

    override suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection {
        val (run, dataEnd) = OpenMeteoStatus.current(http, apiBase, OpenMeteoEnsemble.MODEL_NAME)
        return RunSelection(run, lastHour = if (horizonHours < GEFS.MAX_HORIZON_HOURS) null else OpenMeteoEnsemble.lastHour(run, dataEnd))
    }

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val days = OpenMeteoEnsemble.forecastDays(selection.run, selection.lastHour ?: horizonHours, now)
        val response = http.get(OpenMeteoEnsemble.url(coordinate, days, "$apiBase/v1/ensemble"))
        OpenMeteoStatus.check(response)
        val forecast = OpenMeteoEnsemble.forecast(response.text, selection.run, coordinate, horizonHours, now, selection.lastHour)
        // The answer has no run time, so it is taken to belong to the run of the status file. If a newer run (or the
        // rest of this one) arrived between the two requests, the hours belong to that: better no data than data under
        // the wrong run.
        val after = latestRun(horizonHours, now)
        if (after.run != selection.run || after.lastHour != selection.lastHour) throw LongRangeError.Network
        return forecast
    }
}
