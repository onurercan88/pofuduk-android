package com.pofuduk.core.rainmap

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.util.InstantSerializer
import com.pofuduk.core.util.localDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToLong

// The precipitation forecast map ("Yağış Haritası"). A scheduled job in the iOS repo (.github/workflows/rain-map.yml,
// tools/rain-map) turns DWD ICON-EU model output into the areas of rain, sleet and snow over Turkey, per hour and per six
// hours; both apps draw the same files on a map. It is a model forecast, not radar.

/** What the data cover, in degrees. */
@Serializable
data class RainMapBounds(val west: Double, val south: Double, val east: Double, val north: Double) {
    fun contains(point: Coordinate): Boolean = point.longitude in west..east && point.latitude in south..north
}

/** What falls; the colour family on the map. */
@Serializable
enum class RainMapKind {
    @SerialName("rain") RAIN,
    @SerialName("sleet") SLEET,
    @SerialName("snow") SNOW,
}

/**
 * Everywhere one kind reaches one of the sheet's levels. Areas are nested: a deeper level is painted over the lighter one.
 * [shapes] are polygons, each with its outline first and then its holes. No ring repeats its first point.
 */
data class RainMapArea(val kind: RainMapKind, val level: Int, val shapes: List<List<List<Coordinate>>>)

/** What falls from [start] on, for [hours] hours. [areas]: each kind from its lightest to its deepest level, as painted. */
data class RainMapFrame(val start: Instant, val hours: Int, val areas: List<RainMapArea> = emptyList()) {
    val end: Instant get() = start.plusSeconds(hours * 3600L)
}

/** One published file: the hours, or the six-hour periods with the totals of four of them in a row. */
data class RainMapSheet(
    /** When the model run began. */
    val run: Instant,
    val publishedAt: Instant,
    val bounds: RainMapBounds = RainMap.coverage,
    val attribution: String,
    /** Millimetres (snow as water) at which each colour begins. */
    val levels: List<Double>,
    val frames: List<RainMapFrame>,
    val totalLevels: List<Double> = emptyList(),
    val totals: List<RainMapFrame> = emptyList(),
)

enum class RainMapError {
    NETWORK,
    INVALID_DATA,

    /** The published forecast no longer reaches the present hour. */
    OUTDATED,
}

class RainMapException(val error: RainMapError) : Exception(error.name)

/** A loaded map. [hours] and [periods] begin with the running one. */
data class RainMapContent(
    val publishedAt: Instant,
    val bounds: RainMapBounds,
    val attribution: String,
    val hours: List<RainMapFrame>,
    val hourLevels: List<Double>,
    val periods: List<RainMapFrame>,
    val periodLevels: List<Double>,
    /** All the periods together; null when the run does not reach that far. */
    val total: RainMapFrame?,
    val totalLevels: List<Double>,
) {
    companion object {
        /** Null when one of the files no longer reaches [now]. */
        fun of(hours: RainMapSheet, periods: RainMapSheet, now: Instant): RainMapContent? {
            val hourly = RainMap.upcoming(hours.frames, now, RainMap.HOURS_SHOWN)
            val shown = RainMap.upcoming(periods.frames, now, RainMap.PERIODS_SHOWN)
            val first = shown.firstOrNull()
            if (first == null || hourly.isEmpty()) return null
            return RainMapContent(
                publishedAt = minOf(hours.publishedAt, periods.publishedAt), bounds = periods.bounds, attribution = periods.attribution,
                hours = hourly, hourLevels = hours.levels, periods = shown, periodLevels = periods.levels,
                total = periods.totals.firstOrNull { it.start == first.start }, totalLevels = periods.totalLevels,
            )
        }
    }
}

fun interface RainMapProviding {
    suspend fun content(now: Instant): RainMapContent
}

object RainMap {
    const val SCHEMA = 2
    internal const val HOURS_PATH = "v2/hours.json"
    internal const val PERIODS_PATH = "v2/periods.json"
    const val HOURS_SHOWN = 24
    const val PERIODS_SHOWN = 4

    /** What the published data cover (`BOUNDS` in build_frames.py). */
    val coverage = RainMapBounds(west = 25.0, south = 35.0, east = 45.5, north = 43.0)

    /** Older than this, the screen says so. */
    val staleAfter: Duration = Duration.ofHours(12)

    private const val LARGEST_FILE = 8_000_000
    private val json = Json { ignoreUnknownKeys = true }

    /** Reads and checks a published file: it comes from the network and is drawn as it is. */
    fun sheet(data: ByteArray): RainMapSheet {
        val sheet = try {
            if (data.size <= LARGEST_FILE) json.decodeFromString<RainMapFile>(data.toString(Charsets.UTF_8)).sheet() else null
        } catch (e: IllegalArgumentException) { // broken JSON or a missing field
            null
        } catch (e: DateTimeException) { // a date that is not one
            null
        }
        return sheet ?: throw RainMapException(RainMapError.INVALID_DATA)
    }

    /** The frames that have not ended yet, the running one first. */
    fun upcoming(frames: List<RainMapFrame>, now: Instant, limit: Int): List<RainMapFrame> =
        frames.filter { it.end.isAfter(now) }.take(limit)

    fun isStale(publishedAt: Instant, now: Instant): Boolean = Duration.between(publishedAt, now) > staleAfter

    /**
     * A map loaded within the last half hour is still the right one, unless the hour it begins with has ended: then its
     * first frame is a past hour and "Toplam yağış" would add up a finished hour (iOS `RainMap.canReuse`).
     */
    fun canReuse(content: RainMapContent, loadedAt: Instant, now: Instant): Boolean {
        val first = content.hours.firstOrNull() ?: return false
        return Duration.between(loadedAt, now) < Duration.ofMinutes(30) && first.end.isAfter(now)
    }

    /** "Şimdi", "Bugün 23.00", "Yarın 02.00", then the weekday. */
    fun hourLabel(start: Instant, now: Instant, zone: ZoneId): String {
        if (!start.isAfter(now) && now.isBefore(start.plusSeconds(3600))) return "Şimdi"
        return "${dayName(start, now, zone)} ${TurkishFormatting.clockTime(start, zone)}"
    }

    /** "12.00–18.00" */
    fun clockSpan(frame: RainMapFrame, zone: ZoneId): String =
        "${TurkishFormatting.clockTime(frame.start, zone)}–${TurkishFormatting.clockTime(frame.end, zone)}"

    /** "Bugün 12.00–18.00"; over more than a period "Bugün 12.00 – Yarın 12.00". */
    fun spanLabel(frame: RainMapFrame, now: Instant, zone: ZoneId): String {
        val day = dayName(frame.start, now, zone)
        if (frame.hours <= 6) return "$day ${clockSpan(frame, zone)}"
        return "$day ${TurkishFormatting.clockTime(frame.start, zone)} – ${dayName(frame.end, now, zone)} ${TurkishFormatting.clockTime(frame.end, zone)}"
    }

    private fun dayName(date: Instant, now: Instant, zone: ZoneId): String =
        when (ChronoUnit.DAYS.between(now.localDate(zone), date.localDate(zone))) {
            0L -> "Bugün"
            1L -> "Yarın"
            else -> TurkishFormatting.weekdayName(date, zone)
        }

    /** The amounts a colour stands for: "5–10 mm", the deepest one "20 mm ve üstü". */
    fun amountText(level: Int, levels: List<Double>): String {
        val from = levels.getOrNull(level) ?: return ""
        val to = levels.getOrNull(level + 1) ?: return "${number(from)} mm ve üstü"
        return "${number(from)}–${number(to)} mm"
    }

    /** "0,2", "2,5", "10" */
    fun number(value: Double): String {
        val tenths = (value.coerceIn(0.0, 100_000.0) * 10).roundToLong()
        return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
    }
}

/** The colours of the areas and of the legend, light to deep, as 0xRRGGBB. */
object RainMapPalette {
    fun colors(kind: RainMapKind): List<Int> = when (kind) {
        RainMapKind.RAIN -> listOf(0xCFDFF7, 0xAFCBED, 0x86A5E0, 0x5069C8, 0x303F9C, 0x17195E)
        RainMapKind.SLEET -> listOf(0xD5EDE1, 0xAFD8C6, 0x7FB9A4, 0x558F7D, 0x38695C, 0x24453F)
        RainMapKind.SNOW -> listOf(0xEEDDF3, 0xDDB8E7, 0xC08FD4, 0x9D5DB3, 0x77348B, 0x50165F)
    }

    fun color(kind: RainMapKind, level: Int): Int = colors(kind).let { it[level.coerceIn(0, it.size - 1)] }

    /** The thin line around an area: its own colour, darker. */
    fun outline(color: Int): Int {
        fun darker(shift: Int) = ((color shr shift and 0xFF) * 7 / 10) shl shift
        return darker(16) or darker(8) or darker(0)
    }
}

/**
 * The published JSON (`rain_areas.py`). Rings are whole thousandths of a degree: the first point, then the steps from point
 * to point.
 */
@Serializable
private class RainMapFile(
    val schema: Int,
    @Serializable(with = InstantSerializer::class) val run: Instant,
    @Serializable(with = InstantSerializer::class) val publishedAt: Instant,
    val bounds: RainMapBounds,
    val attribution: String,
    val levels: List<Double>,
    val frames: List<Frame>,
    val totalLevels: List<Double> = emptyList(),
    val totals: List<Frame> = emptyList(),
) {
    @Serializable
    class Area(val kind: RainMapKind, val level: Int, val shapes: List<List<List<Int>>>)

    @Serializable
    class Frame(@Serializable(with = InstantSerializer::class) val start: Instant, val hours: Int, val areas: List<Area>)

    /** Null when something in it cannot be right. */
    fun sheet(): RainMapSheet? {
        val valid = schema == RainMap.SCHEMA && bounds.west >= -180 && bounds.east <= 180 && bounds.west < bounds.east &&
            bounds.south >= -85 && bounds.north <= 85 && bounds.south < bounds.north && frames.size in 1..72
        if (!valid) return null
        val shown = checked(frames, levels) ?: return null
        val sums = checked(totals, totalLevels) ?: return null
        return RainMapSheet(run, publishedAt, bounds, attribution, levels, shown, totalLevels, sums)
    }

    private fun checked(frames: List<Frame>, levels: List<Double>): List<RainMapFrame>? {
        val valid = (frames.isEmpty() || levels.size in 1..6) && levels.all { it > 0 } &&
            levels.zipWithNext().all { (first, next) -> first < next } &&
            frames.zipWithNext().all { (first, next) -> first.start.isBefore(next.start) } && frames.all { it.hours in 1..24 }
        if (!valid) return null
        return frames.map { frame ->
            RainMapFrame(frame.start, frame.hours, frame.areas.map { area ->
                if (area.level !in levels.indices || area.shapes.any { it.isEmpty() }) return null
                RainMapArea(area.kind, area.level, area.shapes.map { shape ->
                    shape.map { ring -> (if (ring.size >= 6) RainMapLines.decoded(ring, bounds) else null) ?: return null }
                })
            })
        }
    }
}

/** Lines written as whole thousandths of a degree: the areas from the network and the coast that comes with the app. */
object RainMapLines {
    @Serializable
    private class Coast(val lines: List<List<Int>>)

    /** "coast.json" of the app (`tools/rain-map/build_base.py`): the shore lines, open or closed. */
    fun coast(data: ByteArray): List<List<Coordinate>> {
        val file = try {
            Json { ignoreUnknownKeys = true }.decodeFromString<Coast>(data.toString(Charsets.UTF_8))
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        val world = RainMapBounds(west = -180.0, south = -85.0, east = 180.0, north = 85.0)
        return file.lines.mapNotNull { if (it.size >= 4) decoded(it, world) else null }
    }

    /** Null when a number is missing or a point lies outside [bounds]. */
    internal fun decoded(numbers: List<Int>, bounds: RainMapBounds): List<Coordinate>? {
        if (numbers.size % 2 != 0) return null
        val slack = 0.01
        val points = ArrayList<Coordinate>(numbers.size / 2)
        var x = 0
        var y = 0
        for (index in numbers.indices step 2) {
            if (abs(numbers[index].toLong()) > 360_000 || abs(numbers[index + 1].toLong()) > 360_000) return null
            x += numbers[index]
            y += numbers[index + 1]
            val longitude = x / 1000.0
            val latitude = y / 1000.0
            if (longitude !in bounds.west - slack..bounds.east + slack || latitude !in bounds.south - slack..bounds.north + slack) return null
            points.add(Coordinate(latitude, longitude))
        }
        return points
    }
}

/** Reads the files the job publishes. No coordinates are sent: every phone asks for the same files. */
class PublishedRainMapProvider(
    private val http: HttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : RainMapProviding {

    override suspend fun content(now: Instant): RainMapContent = coroutineScope {
        val hours = async { sheet(RainMap.HOURS_PATH) }
        val periods = async { sheet(RainMap.PERIODS_PATH) }
        RainMapContent.of(hours.await(), periods.await(), now) ?: throw RainMapException(RainMapError.OUTDATED)
    }

    private suspend fun sheet(path: String): RainMapSheet {
        val response = try {
            http.get(baseUrl + path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RainMapException(RainMapError.NETWORK)
        }
        if (response.statusCode != 200) throw RainMapException(RainMapError.NETWORK)
        return RainMap.sheet(response.body)
    }

    companion object {
        /** The `rain-map` data branch the workflow writes (in the iOS repository). */
        const val DEFAULT_BASE_URL = "https://raw.githubusercontent.com/onurercan88/pofuduk/rain-map/"
    }
}
