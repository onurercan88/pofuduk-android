package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.util.plusSeconds
import com.pofuduk.core.util.roundedHalfAway
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/**
 * A model that only takes part in the comparison of the long-range report: temperature and precipitation of an
 * ensemble through Open-Meteo's ensemble API (iOS `OpenMeteoComparisonModel`). It has no part in the report's own
 * numbers and brings no snow.
 *
 * Like the ECMWF model, its members are not the members of the main report, so nothing is mixed per member: it becomes
 * a forecast of its own, analysed with the same engine, and the report compares its daily highs, lows and rain with
 * the main model's ([ModelComparisonEngine]).
 */
class OpenMeteoComparisonModel private constructor(
    val id: ForecastModelID,
    /** The API's name of the model (the name of its data folder, too). */
    val modelName: String,
    /** Control (0) + the perturbed members. */
    val memberCount: Int,
    val gridSpacing: Double,
    val maxHorizonHours: Int,
    /** Longest answer that is asked for, in days: more than 14 days count as several calls. */
    val maxForecastDays: Int,
    /** What the credit of the data owner asks for, and that the values were changed. */
    val attribution: String,
) {
    val members: List<Int> get() = (0 until memberCount).toList()
    val descriptor: ForecastModelDescriptor
        get() = DefaultForecastModelRegistry.descriptor(id) ?: ForecastModelDescriptor.GEM_ENSEMBLE

    internal fun url(coordinate: Coordinate, forecastDays: Int, base: String = "${OpenMeteoEnsemble.API_BASE}/v1/ensemble"): String =
        OpenMeteoEnsemble.query(
            base, coordinate, units.joinToString(",") { it.first }, modelName, min(maxForecastDays, max(1, forecastDays)),
        )

    /** Places that share the cell of this grid share the forecast. */
    fun gridPoint(coordinate: Coordinate): Coordinate = Coordinate(
        latitude = (coordinate.latitude / gridSpacing).roundedHalfAway() * gridSpacing,
        longitude = (coordinate.longitude / gridSpacing).roundedHalfAway() * gridSpacing,
    )

    /** [run]: the model run the hours belong to (the answer doesn't say). */
    fun forecast(data: String, run: ForecastRun, requested: Coordinate, horizonHours: Int, now: Instant): EnsembleForecast {
        val answer = OpenMeteoEnsemble.Answer.read(data, units)
        val table = answer.table(units.map { it.first }, members)
        if (table["precipitation"].isNullOrEmpty() || table["temperature_2m"].isNullOrEmpty()) {
            throw LongRangeError.InvalidData("no precipitation or temperature in the answer")
        }

        val hours = (GEFS.STEP_HOURS..min(horizonHours, maxHorizonHours) step GEFS.STEP_HOURS).toList()
        val result = ForecastVariable.entries.associateWith { mutableListOf<EnsembleStep>() }
        for (hour in hours) {
            val end = run.referenceTime.plusSeconds(hour * 3600.0)
            val start = end.plusSeconds(-GEFS.STEP_HOURS * 3600.0)
            val rains = mutableMapOf<Int, Double>()
            val highs = mutableMapOf<Int, Double>()
            val lows = mutableMapOf<Int, Double>()
            for (member in members) {
                // The extremes of the window, like the main model's: seven hours, to include the start.
                answer.window(table, "temperature_2m", member, end, GEFS.STEP_HOURS + 1)?.let {
                    highs[member] = it.max()
                    lows[member] = it.min()
                }
                answer.window(table, "precipitation", member, end, GEFS.STEP_HOURS)?.let {
                    rains[member] = OpenMeteoEnsemble.amount(it.sum())
                }
            }
            val steps = listOf(
                ForecastVariable.PRECIPITATION to rains, ForecastVariable.TEMPERATURE_2M_MAX to highs,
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
            model = id, selection = RunSelection(run), requested = requested,
            gridPoint = Coordinate(answer.latitude, answer.longitude), gridSpacingDegrees = gridSpacing,
            expectedMembers = members.size, horizonHours = hours.lastOrNull() ?: horizonHours, series = result,
            retrievedAt = now, modelElevation = answer.elevation, provenance = ForecastProvenance.OPEN_METEO,
        )
    }

    companion object {
        /** Variable → unit the answer must declare. */
        internal val units = listOf("precipitation" to "mm", "temperature_2m" to "°C")

        /**
         * The GEM global ensemble of the Canadian Meteorological Centre: 21 members, 0.25°, 16 days. Its 3-hourly steps
         * are interpolated to hours by Open-Meteo, so its daily extremes may be a little milder. ECCC's licence asks for
         * "Data Source: Environment and Climate Change Canada" and forbids implying the provider's endorsement.
         */
        val GEM = OpenMeteoComparisonModel(
            ForecastModelID.GEM_ENSEMBLE, "cmc_gem_geps", memberCount = 21, gridSpacing = 0.25, maxHorizonHours = 384,
            maxForecastDays = 16,
            attribution = "Data Source: Environment and Climate Change Canada (GEM topluluk tahmini), Open-Meteo.com üzerinden. Kurum bu uygulamayı onaylamaz; değerler Pofuduk tarafından işlenmiştir.",
        )

        /**
         * The global ICON ensemble (ICON-EPS) of the Deutscher Wetterdienst on its own grid: 40 members, about 13 km,
         * 7.5 days, hourly values. Only this API name has a status file of its own. DWD's CC BY 4.0 asks for "Source:
         * Deutscher Wetterdienst" and, for processed data, "Based on data from Deutscher Wetterdienst".
         */
        val ICON = OpenMeteoComparisonModel(
            ForecastModelID.ICON, "dwd_icon_global_eps_native", memberCount = 40, gridSpacing = 0.125, maxHorizonHours = 180,
            maxForecastDays = 8,
            attribution = "Source: Deutscher Wetterdienst (ICON-EPS topluluk tahmini), Open-Meteo.com üzerinden. Based on data from Deutscher Wetterdienst; değerler Pofuduk tarafından işlenmiştir. Kurum bu uygulamayı onaylamaz.",
        )

        val all: List<OpenMeteoComparisonModel> = listOf(GEM, ICON)

        /** The model with this identifier, for the credit of a report's model. */
        fun model(id: ForecastModelID): OpenMeteoComparisonModel? = all.firstOrNull { it.id == id }
    }
}

/** A comparison model behind the same interface as the others. Used next to the main forecast, never instead of it. */
class OpenMeteoComparisonProvider(
    val model: OpenMeteoComparisonModel,
    private val http: HttpClient,
    private val apiBase: String = OpenMeteoEnsemble.API_BASE,
) : EnsembleForecastProvider {
    override val descriptor: ForecastModelDescriptor get() = model.descriptor

    override fun gridPoint(coordinate: Coordinate) = model.gridPoint(coordinate)

    override suspend fun latestRun(horizonHours: Int, now: Instant) = RunSelection(currentRun())

    override suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast {
        val horizon = min(horizonHours, model.maxHorizonHours)
        val days = OpenMeteoEnsemble.forecastDays(selection.run, horizon, now)
        val response = http.get(model.url(coordinate, days, "$apiBase/v1/ensemble"))
        OpenMeteoStatus.check(response)
        val forecast = model.forecast(response.text, selection.run, coordinate, horizon, now)
        // As for the other sources: the answer has no run time, so a run that changed meanwhile is not trusted.
        if (currentRun() != selection.run) throw LongRangeError.Network
        return forecast
    }

    private suspend fun currentRun() = OpenMeteoStatus.currentRun(http, apiBase, model.modelName)
}
