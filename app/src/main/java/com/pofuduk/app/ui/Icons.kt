package com.pofuduk.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pofuduk's own symbols: one rounded style on a 24 × 24 grid, drawn here so every phone shows the same thing (emoji
 * differ from maker to maker) without an icon library. `Icon` tints them, so the colour here does not matter.
 */
object PofudukIcons {
    private val ink = SolidColor(Color.Black)

    private class Part(val data: String, val fill: Boolean, val stroke: Float, val evenOdd: Boolean = false)

    /** A solid shape; the thin round-joined outline softens its corners. */
    private fun solid(data: String, soften: Float = 1.2f) = Part(data, fill = true, stroke = soften)

    private fun line(data: String, width: Float = 2f) = Part(data, fill = false, stroke = width)

    private fun hollow(data: String) = Part(data, fill = true, stroke = 0f, evenOdd = true)

    private fun icon(name: String, vararg parts: Part): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (part in parts) {
            builder.addPath(
                pathData = PathParser().parsePathString(part.data).toNodes(),
                pathFillType = if (part.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = if (part.fill) ink else null,
                stroke = if (part.stroke > 0f) ink else null,
                strokeLineWidth = part.stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }

    private const val SPEAKER = "M3.5 9.5H7L12 5V19L7 14.5H3.5Z"

    val SpeakerOn by lazy { icon("speakerOn", solid(SPEAKER, 1.8f), line("M15.2 9A4.5 4.5 0 0 1 15.2 15"), line("M17.8 6.3A8.4 8.4 0 0 1 17.8 17.7")) }
    val SpeakerOff by lazy { icon("speakerOff", solid(SPEAKER, 1.8f), line("M15.5 9.5L20.5 14.5M20.5 9.5L15.5 14.5")) }
    val Mic by lazy {
        icon(
            "mic", solid("M12 3.5A3 3 0 0 1 15 6.500V11.500A3 3 0 0 1 9 11.500V6.500A3 3 0 0 1 12 3.500Z"),
            line("M5.5 11A6.500 6.500 0 0 0 18.500 11M12 17.500V20.500M8.500 20.500H15.500"),
        )
    }
    val Stop by lazy { icon("stop", solid("M7 7H17V17H7Z", 3f)) }
    val Pause by lazy { icon("pause", line("M8.500 6.500V17.500M15.500 6.500V17.500", 3.8f)) }
    val Play by lazy { icon("play", solid("M8.500 6L18.500 12L8.500 18Z", 2.4f)) }
    val Replay by lazy { icon("replay", line("M12 5.500A7 7 0 1 1 5.300 10.500", 2.4f), solid("M12.500 2.500L8.500 5.500L12.500 8.500Z", 1.4f)) }
    val Send by lazy { icon("send", line("M12 19V5.500M6 11L12 5L18 11", 2.6f)) }

    val Gear by lazy {
        // Eight teeth around a ring with a hole in the middle.
        fun at(radius: Double, degrees: Double): String {
            val a = degrees * PI / 180
            return "${12 + radius * cos(a)} ${12 + radius * sin(a)}"
        }
        val teeth = (0 until 8).joinToString("") { i ->
            val a = i * 45.0
            (if (i == 0) "M" else "L") + at(7.4, a - 15) + "L" + at(9.8, a - 9) + "L" + at(9.8, a + 9) + "L" + at(7.4, a + 15)
        } + "Z"
        icon("gear", hollow("${teeth}M15.200 12A3.200 3.200 0 1 0 8.800 12A3.200 3.200 0 1 0 15.200 12Z"), line(teeth, 1.2f))
    }

    val Pin by lazy {
        icon(
            "pin", hollow("M12 2.500A7 7 0 0 1 19 9.500C19 14.500 12 21.500 12 21.500C12 21.500 5 14.500 5 9.500A7 7 0 0 1 12 2.500ZM14.600 9.500A2.600 2.600 0 1 0 9.400 9.500A2.600 2.600 0 1 0 14.600 9.500Z"),
        )
    }
    /** The phone's own position (as iOS "location.fill"). */
    val LocationArrow by lazy { icon("locationArrow", solid("M19.500 4.500L4.500 11L11 13L13 19.500Z", 2f)) }

    val ChevronRight by lazy { icon("chevronRight", line("M9.500 5.500L16 12L9.500 18.500", 2.6f)) }
    val ChevronDown by lazy { icon("chevronDown", line("M5.500 9L12 15.500L18.500 9", 2.6f)) }
    val ChevronUp by lazy { icon("chevronUp", line("M5.500 15L12 8.500L18.500 15", 2.6f)) }
    val Check by lazy { icon("check", line("M5 12.500L9.800 17.200L19 7", 2.8f)) }
    val Cross by lazy { icon("cross", line("M6.500 6.500L17.500 17.500M17.500 6.500L6.500 17.500", 2.8f)) }

    val TextLines by lazy { icon("textLines", line("M4 6H20M4 10.500H15M4 15H20M4 19.500H13")) }
    val Info by lazy { icon("info", line("M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12Z"), line("M12 11V16.500M12 7.600V7.700", 2.4f)) }
    val ShieldCheck by lazy { icon("shieldCheck", line("M12 3L19.500 6V11C19.500 15.800 16.300 19.400 12 21C7.700 19.400 4.500 15.800 4.500 11V6Z"), line("M8.500 11.800L11 14.300L15.500 9.500")) }
    val External by lazy { icon("external", line("M14 4H20V10M20 4L11.500 12.500M18 14V19.500H4.500V6H10")) }
    val Sparkles by lazy {
        icon(
            "sparkles", solid("M10 3.500C10.800 8 13 10.200 17.500 11C13 11.800 10.800 14 10 18.500C9.200 14 7 11.800 2.500 11C7 10.200 9.200 8 10 3.500Z"),
            solid("M18 14.500C18.400 16.800 19.200 17.600 21.500 18C19.200 18.400 18.400 19.200 18 21.500C17.600 19.200 16.800 18.400 14.500 18C16.800 17.600 17.600 16.800 18 14.500Z"),
        )
    }
    val Drop by lazy { icon("drop", solid("M12 3.500C15.500 8 18 11 18 14.500A6 6 0 0 1 6 14.500C6 11 8.500 8 12 3.500Z")) }
    /** Six arms with a small branch on each: snow (the rain map's "cm kar"). */
    val Snowflake by lazy {
        icon(
            "snowflake",
            line("M12 3V21M4.200 7.500L19.800 16.500M19.800 7.500L4.200 16.500", 2.2f),
            line("M9.500 5L12 7.500L14.500 5M9.500 19L12 16.500L14.500 19", 2f),
        )
    }
    /** Only the temperature of a far day is known (iOS "thermometer.medium"). */
    val Thermometer by lazy {
        icon(
            "thermometer", line("M9 12.500V5.500A3 3 0 0 1 15 5.500V12.500A5 5 0 1 1 9 12.500Z"), line("M12 8.500V16.500"),
            solid("M14 16.500A2 2 0 1 1 10 16.500A2 2 0 1 1 14 16.500Z", 0f),
        )
    }
    val Umbrella by lazy { icon("umbrella", solid("M3.500 12A8.500 8.500 0 0 1 20.500 12Z"), line("M12 12V18.500A2 2 0 0 1 8 18.500")) }
    val Bulb by lazy { icon("bulb", line("M9.500 16.500C9.500 14 6 13 6 9A6 6 0 0 1 18 9C18 13 14.500 14 14.500 16.500Z"), line("M10 20.500H14")) }
    val Trophy by lazy {
        icon(
            "trophy", solid("M7.500 4H16.500V9A4.500 4.500 0 0 1 7.500 9Z"),
            line("M7 6H4.500C4.500 9 6 10.500 8.500 10.800M17 6H19.500C19.500 9 18 10.500 15.500 10.800M12 14V19.500M8.500 20H15.500"),
        )
    }
    val Stopwatch by lazy { icon("stopwatch", line("M19.500 13.500A7.500 7.500 0 1 1 4.500 13.500A7.500 7.500 0 1 1 19.500 13.500Z"), line("M12 9.500V13.500L14.500 15.500M10 2.500H14M12 2.500V6")) }
    val Hourglass by lazy { icon("hourglass", line("M6.500 3H17.500M6.500 21H17.500M8 3V6C8 8.500 12 10 12 12C12 14 8 15.500 8 18V21M16 3V6C16 8.500 12 10 12 12C12 14 16 15.500 16 18V21")) }
    val Exclamation by lazy { icon("exclamation", line("M12 4.500V13.500M12 19V19.100", 3.4f)) }
    val Warning by lazy { icon("warning", line("M12 4L21.500 20H2.500Z"), line("M12 10V14M12 17V17.100", 2.2f)) }
    val BarChart by lazy { icon("barChart", line("M5.500 19.500V12M12 19.500V4.500M18.500 19.500V9", 3.4f)) }
    val City by lazy { icon("city", line("M4 20V6L11 3.500V20M11 10H20V20M2.500 20H21.500M7 9V9.100M7 13V13.100M15.500 14V14.100")) }
    val Calendar by lazy {
        icon(
            "calendar", line("M5 5.500H19A1.500 1.500 0 0 1 20.500 7V19A1.500 1.500 0 0 1 19 20.500H5A1.500 1.500 0 0 1 3.500 19V7A1.500 1.500 0 0 1 5 5.500Z"),
            line("M3.500 10H20.500M8 3V7M16 3V7"), line("M8 14V14.100M12 14V14.100M16 14V14.100M8 17V17.100M12 17V17.100", 2.4f),
        )
    }
    val Question by lazy { icon("question", line("M8.500 8A3.500 3.500 0 1 1 13.500 11.200C12.400 11.800 12 12.500 12 14M12 18.500V18.600", 2.8f)) }
    val HalfCircle by lazy { icon("halfCircle", line("M20 12A8 8 0 1 1 4 12A8 8 0 1 1 20 12Z"), solid("M12 4A8 8 0 0 0 12 20Z", 0f)) }
    val Star by lazy { icon("star", solid("M12 3.500L14.600 9L20.500 9.800L16.200 13.900L17.300 19.800L12 16.900L6.700 19.800L7.800 13.900L3.500 9.800L9.400 9Z", 1.8f)) }
}
