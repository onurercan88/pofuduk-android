package com.pofuduk.core.rainmap

import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.model.Coordinate
import com.pofuduk.core.provider.HttpClient
import com.pofuduk.core.util.InstantSerializer
import com.pofuduk.core.util.localDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// The precipitation forecast map ("Yağış Haritası"). A scheduled job in the iOS repo (.github/workflows/rain-map.yml,
// tools/rain-map/build_frames.py) turns DWD ICON-EU model output into one transparent image per hour over Turkey;
// both apps draw the same files on a map. It is a model forecast, not radar.

/** What an image covers, in degrees. The images are Web Mercator, like the map. */
@Serializable
data class RainMapBounds(val west: Double, val south: Double, val east: Double, val north: Double) {
    fun contains(point: Coordinate): Boolean = point.longitude in west..east && point.latitude in south..north
}

@Serializable
data class RainMapFrame(
    /** The image shows the precipitation of the hour that begins here. */
    @Serializable(with = InstantSerializer::class) val start: Instant,
    /** Relative to the published folder. */
    val path: String,
)

@Serializable
data class RainMapManifest(
    val schema: Int,
    /** When the model run began. */
    @Serializable(with = InstantSerializer::class) val run: Instant,
    @Serializable(with = InstantSerializer::class) val publishedAt: Instant,
    val bounds: RainMapBounds,
    val attribution: String,
    val frames: List<RainMapFrame>,
)

enum class RainMapError {
    NETWORK,
    INVALID_DATA,

    /** The published forecast no longer reaches the present hour. */
    OUTDATED,
}

class RainMapException(val error: RainMapError) : Exception(error.name)

/** A loaded map: one image per frame, the running hour first. */
class RainMapContent(val manifest: RainMapManifest, val frames: List<RainMapFrame>, val images: List<ByteArray>)

fun interface RainMapProviding {
    suspend fun content(now: Instant): RainMapContent
}

object RainMap {
    const val SCHEMA = 1
    const val MANIFEST_PATH = "v1/manifest.json"
    const val HOURS_SHOWN = 24

    /** What the published images cover (`BOUNDS` in build_frames.py). */
    val coverage = RainMapBounds(west = 25.0, south = 35.0, east = 45.5, north = 43.0)

    /** Older than this, the screen says so. */
    val staleAfter: Duration = Duration.ofHours(12)

    private const val LARGEST_IMAGE = 600_000
    private const val FRAME_FOLDER = "v1/frames/"
    private val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val json = Json { ignoreUnknownKeys = true }

    /** Reads and checks the manifest: it comes from the network and decides what is downloaded next. */
    fun manifest(data: ByteArray): RainMapManifest {
        val manifest = try {
            json.decodeFromString<RainMapManifest>(data.toString(Charsets.UTF_8))
        } catch (e: Exception) { // broken JSON, a missing field or a date that is not one
            throw RainMapException(RainMapError.INVALID_DATA)
        }
        val b = manifest.bounds
        val valid = manifest.schema == SCHEMA && manifest.frames.size in 1..72 &&
            b.west >= -180 && b.east <= 180 && b.west < b.east &&
            b.south >= -85 && b.north <= 85 && b.south < b.north &&
            manifest.frames.all { isFramePath(it.path) } &&
            manifest.frames.zipWithNext().all { (first, next) -> first.start.isBefore(next.start) }
        if (!valid) throw RainMapException(RainMapError.INVALID_DATA)
        return manifest
    }

    /** A plain file name inside `v1/frames/`: never another host or folder. */
    internal fun isFramePath(path: String): Boolean {
        if (!path.startsWith(FRAME_FOLDER) || !path.endsWith(".png")) return false
        val name = path.removePrefix(FRAME_FOLDER).removeSuffix(".png")
        return name.isNotEmpty() && name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
    }

    internal fun isImage(data: ByteArray): Boolean =
        data.size in pngSignature.size..LARGEST_IMAGE && data.copyOf(pngSignature.size).contentEquals(pngSignature)

    /** The hours that have not ended yet, the running one first. */
    fun upcoming(manifest: RainMapManifest, now: Instant): List<RainMapFrame> =
        manifest.frames.filter { it.start.plusSeconds(3600).isAfter(now) }.take(HOURS_SHOWN)

    fun isStale(manifest: RainMapManifest, now: Instant): Boolean =
        Duration.between(manifest.publishedAt, now) > staleAfter

    /**
     * Images loaded within the last half hour are still the right ones, unless the hour they begin with has ended:
     * then the first image is a past hour and "Toplam yağış" would add up a finished hour (iOS `RainMap.canReuse`).
     */
    fun canReuse(frames: List<RainMapFrame>, loadedAt: Instant, now: Instant): Boolean {
        val first = frames.firstOrNull() ?: return false
        return Duration.between(loadedAt, now) < Duration.ofMinutes(30) && first.start.plusSeconds(3600).isAfter(now)
    }

    /** "Şimdi", "Bugün 23.00", "Yarın 02.00", then the weekday. */
    fun hourLabel(start: Instant, now: Instant, zone: ZoneId): String {
        if (!start.isAfter(now) && now.isBefore(start.plusSeconds(3600))) return "Şimdi"
        val day = when (ChronoUnit.DAYS.between(now.localDate(zone), start.localDate(zone))) {
            0L -> "Bugün"
            1L -> "Yarın"
            else -> TurkishFormatting.weekdayName(start, zone)
        }
        return "$day ${TurkishFormatting.clockTime(start, zone)}"
    }
}

/** Reads the files the job publishes. No coordinates are sent: every phone asks for the same files. */
class PublishedRainMapProvider(
    private val http: HttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) : RainMapProviding {

    override suspend fun content(now: Instant): RainMapContent = try {
        load(now)
    } catch (e: RainMapException) {
        if (e.error != RainMapError.NETWORK) throw e
        // The files may have been replaced between the manifest and a frame: read the new list once.
        load(now)
    }

    private suspend fun load(now: Instant): RainMapContent = coroutineScope {
        val manifest = RainMap.manifest(file(RainMap.MANIFEST_PATH))
        val frames = RainMap.upcoming(manifest, now)
        if (frames.isEmpty()) throw RainMapException(RainMapError.OUTDATED)
        val images = frames.map { frame ->
            async {
                file(frame.path).also { if (!RainMap.isImage(it)) throw RainMapException(RainMapError.INVALID_DATA) }
            }
        }.awaitAll()
        RainMapContent(manifest, frames, images)
    }

    private suspend fun file(path: String): ByteArray {
        val response = try {
            http.get(baseUrl + path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RainMapException(RainMapError.NETWORK)
        }
        if (response.statusCode != 200) throw RainMapException(RainMapError.NETWORK)
        return response.body
    }

    companion object {
        /** The `rain-map` data branch the workflow writes (in the iOS repository). */
        const val DEFAULT_BASE_URL = "https://raw.githubusercontent.com/onurercan88/pofuduk/rain-map/"
    }
}
