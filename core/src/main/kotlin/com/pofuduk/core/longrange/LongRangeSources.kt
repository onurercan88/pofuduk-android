package com.pofuduk.core.longrange

import com.pofuduk.core.model.Coordinate
import java.time.Instant

// Contracts for long-range data sources, and the registry of what may actually be used (iOS `LongRangeSources.swift`).

enum class ForecastModelKind { ENSEMBLE, DETERMINISTIC, REFERENCE_ONLY }

enum class ForecastAccessStatus {
    /** Implemented and fetching real data. */
    AVAILABLE,
    /** Published openly, but files are too large or packed to process on the phone. */
    REQUIRES_SERVER_PROCESSING,
    /** Only studied for method; no data or graphics are taken. */
    REFERENCE_ONLY,
}

data class DataLicense(
    val name: String,
    val attribution: String,
    val url: String,
    /** True only when an open licence or written permission allowing reuse in the app was checked. */
    val reuseVerified: Boolean,
)

data class ForecastModelDescriptor(
    val id: ForecastModelID,
    val name: String,
    val kind: ForecastModelKind,
    val source: String,
    val gridSpacingDegrees: Double?,
    /** Only what Pofuduk can really deliver from this source today. */
    val variables: List<ForecastVariable>,
    val memberCount: Int?,
    val maxHorizonHours: Int?,
    val license: DataLicense,
    val status: ForecastAccessStatus,
) {
    /** Findings and terms: iOS LONG_RANGE_FORECAST.md (checked 2026-11-30). */
    companion object {
        val GFS_ENSEMBLE = ForecastModelDescriptor(
            ForecastModelID.GFS_ENSEMBLE, "GFS Ensemble (GEFS)", ForecastModelKind.ENSEMBLE, "NOAA/NCEP NOMADS",
            0.5,
            // The cloud cover comes from Open-Meteo only ([OpenMeteoEnsemble]): it is not read from NOAA's files.
            ForecastVariable.entries.filter { it != ForecastVariable.CLOUD_COVER }, 31, 384,
            DataLicense(
                "NOAA/NWS kamu malı",
                "Veri: NOAA/NCEP GEFS. NOAA bu uygulamayı onaylamaz; değerler Pofuduk tarafından işlenmiştir.",
                "https://www.weather.gov/disclaimer", reuseVerified = true,
            ),
            ForecastAccessStatus.AVAILABLE,
        )
        val ECMWF_ENSEMBLE = ForecastModelDescriptor(
            ForecastModelID.ECMWF_ENSEMBLE, "ECMWF IFS Ensemble", ForecastModelKind.ENSEMBLE, "ECMWF Open Data",
            0.25, emptyList(), 50, 360,
            DataLicense(
                "CC BY 4.0", "© European Centre for Medium-Range Weather Forecasts (ECMWF), www.ecmwf.int, CC BY 4.0",
                "https://www.ecmwf.int/en/forecasts/datasets/open-data", reuseVerified = true,
            ),
            ForecastAccessStatus.REQUIRES_SERVER_PROCESSING,
        )
        /** The global ICON ensemble (ICON-EPS), reached through Open-Meteo ([OpenMeteoComparisonModel.ICON]). */
        val ICON = ForecastModelDescriptor(
            ForecastModelID.ICON, "ICON-EPS (global)", ForecastModelKind.ENSEMBLE, "DWD Open Data",
            0.125, emptyList(), 40, 180,
            DataLicense(
                "CC BY 4.0", "Source: Deutscher Wetterdienst",
                "https://www.dwd.de/EN/service/legal_notice/legal_notice_node.html", reuseVerified = true,
            ),
            ForecastAccessStatus.REQUIRES_SERVER_PROCESSING,
        )
        /**
         * Reached through Open-Meteo ([OpenMeteoComparisonModel.GEM]). Licence and usage policy were summarised by a
         * helper on 2026-12-02 (free, commercial use allowed, attribution, no endorsement): the owner still compares them
         * with the licence page before release, so this stays "not verified".
         */
        val GEM_ENSEMBLE = ForecastModelDescriptor(
            ForecastModelID.GEM_ENSEMBLE, "GEM Ensemble (GEPS)", ForecastModelKind.ENSEMBLE,
            "Environment and Climate Change Canada", 0.25, emptyList(), 21, 384,
            DataLicense(
                "ECCC Data Services End-use Licence", "Data Source: Environment and Climate Change Canada",
                "https://eccc-msc.github.io/open-data/en/licence/", reuseVerified = false,
            ),
            ForecastAccessStatus.REQUIRES_SERVER_PROCESSING,
        )
        val WETTERZENTRALE = ForecastModelDescriptor(
            ForecastModelID.WETTERZENTRALE, "Wetterzentrale", ForecastModelKind.REFERENCE_ONLY, "wetterzentrale.de",
            null, emptyList(), null, null,
            DataLicense(
                "CC BY-NC 4.0 (yazılı izin yok)", "www.wetterzentrale.de",
                "https://www.wetterzentrale.de/de/contact.php", reuseVerified = false,
            ),
            ForecastAccessStatus.REFERENCE_ONLY,
        )
    }
}

interface ForecastProvider {
    val descriptor: ForecastModelDescriptor
}

interface EnsembleForecastProvider : ForecastProvider {
    /** Newest run that has every file needed up to [horizonHours]. */
    suspend fun latestRun(horizonHours: Int, now: Instant): RunSelection
    suspend fun forecast(coordinate: Coordinate, selection: RunSelection, horizonHours: Int, now: Instant): EnsembleForecast
    /** Grid point a coordinate maps to (used as the cache key). */
    fun gridPoint(coordinate: Coordinate): Coordinate
}

fun interface DataLicenseValidator {
    fun mayUse(model: ForecastModelDescriptor): Boolean
}

object DefaultDataLicenseValidator : DataLicenseValidator {
    override fun mayUse(model: ForecastModelDescriptor): Boolean =
        model.license.reuseVerified && model.license.attribution.isNotEmpty() && model.kind != ForecastModelKind.REFERENCE_ONLY
}

interface ForecastModelRegistry {
    val models: List<ForecastModelDescriptor>

    fun descriptor(id: ForecastModelID): ForecastModelDescriptor? = models.firstOrNull { it.id == id }

    /** Models whose data can be shown: implemented and licensed. */
    fun usableModels(validator: DataLicenseValidator = DefaultDataLicenseValidator): List<ForecastModelDescriptor> =
        models.filter { it.status == ForecastAccessStatus.AVAILABLE && validator.mayUse(it) }
}

object DefaultForecastModelRegistry : ForecastModelRegistry {
    override val models: List<ForecastModelDescriptor> = with(ForecastModelDescriptor) {
        listOf(GFS_ENSEMBLE, ECMWF_ENSEMBLE, ICON, GEM_ENSEMBLE, WETTERZENTRALE)
    }
}
