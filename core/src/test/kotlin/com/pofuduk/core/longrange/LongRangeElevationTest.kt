package com.pofuduk.core.longrange

import com.pofuduk.core.longrange.LongRangeFixtures as F
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Port of the iOS `LongRangeElevationTests` and the one portable test of `LongRangeExtraVariableTests`. Not ported:
 * the GRIB2 surface-height decoding, the terrain download, the published cells and the elevation lookup (all part
 * of the published-GEFS pipeline and of `OpenMeteoElevationProvider`/`CachedElevationProvider`, which Android lacks),
 * and the line of `EnsembleReportFormatter` (console only).
 */
class LongRangeElevationTest {
    private val now = F.utc(2026, 11, 30, 2)
    /** The attribution is that of iOS' `OpenMeteoElevationProvider`. */
    private val antalya = PlaceElevation(metres = 55.0, attribution = "Yükseklik verisi: Copernicus DEM, Open-Meteo.com (CC BY 4.0).")

    private fun forecast(modelElevation: Double?): EnsembleForecast =
        F.forecast { variable, _, _ ->
            when (variable) {
                ForecastVariable.PRECIPITATION -> 2.0
                ForecastVariable.TEMPERATURE_850HPA -> -4.0
                else -> 12.0
            }
        }.copy(modelElevation = modelElevation)

    @Test fun testOnlySurfaceTemperaturesMove() {
        val correction = assertNotNull(ElevationCorrection.of(725.0, antalya))
        assertEquals(4.355, correction.temperatureOffset, 1e-9)
        val original = forecast(modelElevation = 725.0)
        val moved = correction.applied(original)
        for (variable in listOf(ForecastVariable.TEMPERATURE_2M, ForecastVariable.TEMPERATURE_2M_MAX, ForecastVariable.TEMPERATURE_2M_MIN)) {
            assertEquals(16.355, moved.series.getValue(variable)[0].values.getValue(5), 1e-9)
        }
        assertEquals(original.series[ForecastVariable.TEMPERATURE_850HPA], moved.series[ForecastVariable.TEMPERATURE_850HPA])
        assertEquals(original.series[ForecastVariable.PRECIPITATION], moved.series[ForecastVariable.PRECIPITATION])

        assertNull(ElevationCorrection.of(null, antalya))
        assertNull(ElevationCorrection.of(725.0, null))
        assertNull(ElevationCorrection.of(Double.NaN, antalya))
    }

    private fun report(modelElevation: Double?, place: PlaceElevation?): EnsembleReport =
        EnsembleAnalysisEngine().analyze(forecast(modelElevation), timeZone = F.istanbulZone, now = now, placeElevation = place)

    private fun sources(report: EnsembleReport): String =
        LongRangeWeatherSummaryEngine().summarize(report, placeName = "Antalya").section(LongRangeSummary.Section.Kind.SOURCES)!!.text

    @Test fun testReportAndSummaryUseTheCorrectedHeight() {
        val corrected = report(modelElevation = 725.0, place = antalya)
        assertEquals(16.355, corrected.days[0].maximumTemperature!!.median, 1e-9)
        assertEquals(0.0, corrected.days[0].maximumTemperature!!.standardDeviation, 1e-9)
        assertEquals(-4.0, corrected.days[0].temperature850?.median)
        val text = sources(corrected)
        assertTrue(text.contains("gerçeğinden yaklaşık 670 metre fazla; sıcaklıkları yaklaşık 4 derece yukarı düzelttim."), text)
        assertTrue(text.contains("Copernicus DEM, Open-Meteo.com"))

        val higher = report(modelElevation = 459.0, place = PlaceElevation(metres = 714.0, attribution = "x"))
        assertTrue(sources(higher).contains("metre az; sıcaklıkları yaklaşık 2 derece aşağı düzelttim."), sources(higher))

        val flat = report(modelElevation = 56.0, place = PlaceElevation(metres = 36.0, attribution = "x"))
        assertFalse(sources(flat).contains("düzelttim"))
    }

    @Test fun testWithoutBothHeightsTheReportSaysSo() {
        for (report in listOf(report(modelElevation = null, place = antalya), report(modelElevation = 725.0, place = null))) {
            assertNull(report.elevationCorrection)
            assertEquals(12.0, report.days[0].maximumTemperature?.median)
            assertTrue(sources(report).contains("Yükseklik düzeltmesi yapılamadı."))
            assertFalse(sources(report).contains("Copernicus"))
        }
    }

    // From the iOS `ExtraVariablePublishTests`

    @Test fun testPlausibleRangesCoverEveryVariable() {
        for (variable in ForecastVariable.entries) {
            assertTrue(variable.plausibleRange.start < variable.plausibleRange.endInclusive, "$variable")
        }
        assertEquals(4, ForecastVariable.entries.count { it.isWindowed })
    }
}
