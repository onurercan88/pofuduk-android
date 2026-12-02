package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.roundedHalfAway
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/**
 * The second model of the long-range report: the ECMWF IFS ensemble (0.25°, control + 50 members, about 15 days)
 * through Open-Meteo's ensemble API, CC BY 4.0 (iOS `OpenMeteoECMWF`). It gives the report its snow and a second
 * opinion on temperature and rain.
 *
 * The members of this model are not the members of the main report, so nothing is mixed per member: this source
 * becomes a forecast of its own, analysed with the same engine. The report takes over only its daily snow statistics
 * and compares its highs, lows and rain with those of the main model ([ModelComparisonEngine]).
 */
object OpenMeteoECMWF {
    /** The API's name of the ECMWF IFS ensemble at 0.25°. */
    const val MODEL_NAME = "ecmwf_ifs025"
    /** Control (0) + 50 perturbed members. */
    val members: List<Int> = (0..50).toList()
    const val GRID_SPACING = 0.25
    /** The newest runs reach 360 hours; later hours come back empty. */
    const val MAX_HORIZON_HOURS = 360
    /** CC BY 4.0: the creator, the licence and that the values were changed. */
    const val ATTRIBUTION = "İkinci model: © ECMWF (www.ecmwf.int) IFS topluluk tahmini, CC BY 4.0; Open-Meteo.com üzerinden. ECMWF bu uygulamayı onaylamaz; değerler Pofuduk tarafından işlenmiştir."

    /** Variable → unit the answer must declare. The snowfall is snow, not water: 7 cm of snow are 10 mm of water. */
    internal val units = listOf("precipitation" to "mm", "snowfall" to "cm", "snow_depth" to "m", "temperature_2m" to "°C")
    internal const val MILLIMETRES_OF_WATER_PER_CENTIMETRE_OF_SNOW = 10.0 / 7.0

    internal fun url(coordinate: Coordinate, forecastDays: Int, base: String = "${OpenMeteoEnsemble.API_BASE}/v1/ensemble"): String =
        OpenMeteoEnsemble.query(base, coordinate, units.joinToString(",") { it.first }, MODEL_NAME, min(16, max(1, forecastDays)))

    fun gridPoint(coordinate: Coordinate): Coordinate = Coordinate(
        latitude = (coordinate.latitude / GRID_SPACING).roundedHalfAway() * GRID_SPACING,
        longitude = (coordinate.longitude / GRID_SPACING).roundedHalfAway() * GRID_SPACING,
    )

    /** [run]: the model run the hours belong to (the answer doesn't say). */
    fun forecast(data: String, run: ForecastRun, requested: Coordinate, horizonHours: Int, now: Instant): EnsembleForecast {
        val answer = OpenMeteoEnsemble.Answer.read(data, units)
        val table = answer.table(units.map { it.first }, members)
        if (table["precipitation"].isNullOrEmpty() || table["snowfall"].isNullOrEmpty() || table["temperature_2m"].isNullOrEmpty()) {
            throw LongRangeError.InvalidData("no snow or temperature in the answer")
        }

        val hours = (GEFS.STEP_HOURS..min(horizonHours, MAX_HORIZON_HOURS) step GEFS.STEP_HOURS).toList()
        val result = ForecastVariable.entries.associateWith { mutableListOf<EnsembleStep>() }
        for (hour in hours) {
            val end = run.referenceTime.plusSeconds(hour * 3600.0)
            val start = end.plusSeconds(-GEFS.STEP_HOURS * 3600.0)
            val rains = mutableMapOf<Int, Double>()
            val shares = mutableMapOf<Int, Double>()
            val depths = mutableMapOf<Int, Double>()
            val highs = mutableMapOf<Int, Double>()
            val lows = mutableMapOf<Int, Double>()
            for (member in members) {
                // The extremes of the window, like the main model's: seven hours, to include the start.
                answer.window(table, "temperature_2m", member, end, GEFS.STEP_HOURS + 1)?.let {
                    highs[member] = it.max()
                    lows[member] = it.min()
                }
                // Snow counts only with the precipitation and the snowfall of every hour of the window.
                val rain = answer.window(table, "precipitation", member, end, GEFS.STEP_HOURS) ?: continue
                val snow = answer.window(table, "snowfall", member, end, GEFS.STEP_HOURS) ?: continue
                val water = OpenMeteoEnsemble.amount(rain.sum())
                val snowWater = OpenMeteoEnsemble.amount(snow.sum()) * MILLIMETRES_OF_WATER_PER_CENTIMETRE_OF_SNOW
                rains[member] = water
                // The snow of the window can't be more than what fell; the model's own rounding may say so.
                shares[member] = if (water > 0) min(1.0, max(0.0, snowWater / water)) else 0.0
                answer.at(table, "snow_depth", member, end)?.let { depth ->
                    depths[member] = if (depth < 0 && depth > -0.01) 0.0 else depth
                }
            }
            val steps = listOf(
                ForecastVariable.PRECIPITATION to rains, ForecastVariable.SNOW_FRACTION to shares,
                ForecastVariable.SNOW_DEPTH to depths, ForecastVariable.TEMPERATURE_2M_MAX to highs,
                ForecastVariable.TEMPERATURE_2M_MIN to lows,
            )
            for ((variable, values) in steps) {
                OpenMeteoEnsemble.checkRange(variable, values)
                result.getValue(variable) += EnsembleStep(end, if (variable.isWindowed) start else null, values.toMap())
            }
        }
        if (result.getValue(ForecastVariable.PRECIPITATION).none { it.values.isNotEmpty() }) {
            throw LongRangeError.InvalidData("the answer has no hours of this run")
        }
        return EnsembleForecast(
            model = ForecastModelID.ECMWF_ENSEMBLE, selection = RunSelection(run), requested = requested,
            gridPoint = Coordinate(answer.latitude, answer.longitude), gridSpacingDegrees = GRID_SPACING,
            expectedMembers = members.size, horizonHours = hours.lastOrNull() ?: horizonHours, series = result,
            retrievedAt = now, modelElevation = answer.elevation, provenance = ForecastProvenance.OPEN_METEO,
        )
    }
}

/** The snow source behind the same interface as the others. Used next to the main forecast, never instead of it. */
class OpenMeteoECMWFProvider(
    private val http: HttpClient,
    private val apiBase: String = OpenMeteoEnsemble.API_BASE,
) : EnsembleForecastProvider {
    override val descriptor = ForecastModelDescriptor.ECMWF_ENSEMBLE

    override fun gridPoint(coordinate: Coordinate) = OpenMeteoECMWF.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(currentRun())

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val horizon = min(horizonHours, OpenMeteoECMWF.MAX_HORIZON_HOURS)
        val days = OpenMeteoEnsemble.forecastDays(selection.run, horizon, now)
        val response = http.get(OpenMeteoECMWF.url(coordinate, days, "$apiBase/v1/ensemble"))
        OpenMeteoStatus.check(response)
        val forecast = OpenMeteoECMWF.forecast(response.text, selection.run, coordinate, horizon, now)
        // As for the main source: the answer has no run time, so a run that changed meanwhile is not trusted.
        if (currentRun() != selection.run) throw LongRangeError.Network
        return forecast
    }

    private suspend fun currentRun() = OpenMeteoStatus.currentRun(http, apiBase, OpenMeteoECMWF.MODEL_NAME)
}
