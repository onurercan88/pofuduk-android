package com.pofuduk.app.widget

import android.content.Context
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.SizeF
import android.util.TypedValue
import com.pofuduk.app.R
import com.pofuduk.core.widget.WidgetContent
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Which layout a widget of one size gets, and how big its texts are (pixels). Measured before drawing, because the views of
 * a launcher cannot drop or trade anything by themselves. On a big widget the texts grow a little, for a large font as far as
 * there is room; what does not fit goes in a fixed order: the chances of rain, the hours, the long sentence. The degrees, the
 * time of the data and the sources always stay.
 */
internal class WidgetPlan(
    val layout: Int,
    val degrees: Float,
    val place: Float,
    /** Data time (2x2), range and condition. */
    val small: Float,
    val condition: Float = small,
    val sources: Float,
    /** null = no room for the bubble. */
    val sentence: String? = null,
    val sentenceSize: Float = 0f,
    /** 2x2: the place has a line of its own over the degrees. */
    val isPlaceAbove: Boolean = false,
    /** 4x2 and 4x1: the place, shorter if the whole name has no room. */
    val header: String = "",
    /** 4x2, on the right of the header: low and high, or "16.00 tahmini" where the footer has no room for it. */
    val range: String? = null,
    /** 4x2 and 4x1, on the left of the footer. */
    val data: String? = null,
    /** 4x2: the data time has a line of its own over the sources. */
    val isDataAbove: Boolean = false,
    val hours: Int = 0,
    val showsChance: Boolean = false,
    val hourDegrees: Float = 0f,
    val hourSmall: Float = 0f,
) {
    companion object {
        /** From this width on the medium arrangement. */
        private const val MEDIUM_WIDTH = 250f
        private const val FIVE_HOURS_WIDTH = 310f
        /** Below this height the low arrangements. */
        private const val FULL_HEIGHT = 150f
        /** The left column's share, as in widget_medium.xml and widget_medium_low.xml. */
        private const val MEDIUM_LEFT = 0.31f
        private const val LOW_LEFT = 0.26f

        private const val PADDING = 12f
        private const val TAIL = 6f

        fun of(context: Context, content: WidgetContent, size: SizeF): WidgetPlan = Planner(context, content, size).plan()

        fun isMedium(size: SizeF) = size.width >= MEDIUM_WIDTH
    }

    private class Planner(context: Context, private val c: WidgetContent, private val size: SizeF) {
        private val metrics = context.resources.displayMetrics
        private val dp = metrics.density
        /** What the user's font size makes of the sentence (Android 14 enlarges small texts more than big ones). */
        private val font = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, metrics) / (13 * dp)
        private val width = (size.width - 2 * PADDING) * dp
        private val height = (size.height - 2 * PADDING) * dp

        private val regular = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
        private val strong = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        private val bold = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }

        private val hasWeather = c.temperature != null
        private val sources = WidgetRenderer.sourceLine(c, isMedium(size))

        fun plan(): WidgetPlan = when {
            !isMedium(size) -> small()
            size.height < FULL_HEIGHT -> mediumLow()
            else -> medium() ?: mediumLow()
        }

        // 2x2

        private fun small(): WidgetPlan {
            if (hasWeather && size.height < FULL_HEIGHT) return smallLow()
            scales(floor = 0.85f).forEach { s -> small(s, figure = if (s > font) max(56 * dp, height * 0.44f) else 44 * dp)?.let { return it } }
            scales(floor = 0.75f).forEach { s -> small(s, figure = 30 * dp)?.let { return it } }
            return if (hasWeather) smallLow() else small(0.9f, figure = 0f, withBubble = false)!!
        }

        private fun small(s: Float, figure: Float, withBubble: Boolean = true): WidgetPlan? {
            val degrees = 24 * s * dp
            var place = 12 * s * dp
            var time = 11 * s * dp
            val beside = width - bold.width(c.temperature.orEmpty(), degrees) - 6 * dp
            val isAbove = !hasWeather || strong.width(c.placeName, place * 0.9f) > beside
            place = strong.fitted(c.placeName, place, least = 10 * dp, width = if (isAbove) width else beside)
            time = regular.fitted(c.smallDataLine.orEmpty(), time, least = 9 * dp, width = beside)
            val header = when {
                !hasWeather -> strong.line(place)
                isAbove -> strong.line(place) + max(regular.line(time), bold.line(degrees))
                else -> max(strong.line(place) + regular.line(time), bold.line(degrees))
            }
            val small = sourcesSize(s)
            val sentence = 13 * s * dp
            val bubble = if (withBubble) TAIL * dp + bubble(c.sentence, sentence, width) else 0f
            if (height - header - 2 * dp - bubble - sourcesHeight(small) < figure) return null
            return WidgetPlan(
                R.layout.widget_small, degrees, place, time, sources = small, isPlaceAbove = isAbove,
                sentence = c.sentence.takeIf { withBubble }, sentenceSize = sentence,
            )
        }

        private fun smallLow(): WidgetPlan {
            fun of(s: Float, figure: Float): WidgetPlan? {
                val degrees = 26 * s * dp
                val time = 11 * s * dp
                val small = sourcesSize(s)
                val room = height - sourcesHeight(small) - 2 * dp
                val place = strong.fitted(c.placeName, 12 * s * dp, least = 9 * dp, width = width)
                val left = max(bold.width(c.temperature!!, degrees), regular.width(c.smallDataLine!!, time))
                val block = room - strong.line(place)
                val fits = bold.line(degrees) + regular.line(time) <= block && min(width - left - 4 * dp, block) >= figure
                return if (!fits) null else WidgetPlan(
                    R.layout.widget_small_low, degrees, place, time, sources = small,
                )
            }
            return scales(floor = 0.85f).firstNotNullOfOrNull { s -> of(s, if (s > font) height * 0.5f else 32 * dp) }
                ?: scales(floor = 0.7f).firstNotNullOfOrNull { of(it, 26 * dp) } ?: of(0.7f, -1e6f) ?: small(0.7f, -1e6f, withBubble = false)!!
        }

        /** Under everything in the middle: one line if it can be read, else two. */
        private fun sourcesSize(s: Float): Float {
            val wanted = 11 * s * dp
            val one = regular.fitted(sources, wanted, least = 0f, width = width)
            if (one >= wanted * 0.8f) return one
            return generateSequence(wanted) { it - dp / 2 }.first { it <= 8 * dp || regular.lines(sources, it, width) <= 2 }
        }

        private fun sourcesHeight(text: Float) = if (sources.isEmpty()) 0f else 4 * dp + regular.lines(sources, text, width) * regular.line(text)

        // 4x2

        private fun medium(): WidgetPlan? {
            val readable = 0.9f * font.coerceIn(0.9f, 1.3f)
            val hasChance = c.hours.any { it.chance != null }
            if (c.hours.isNotEmpty()) {
                if (hasChance) scales(readable).firstNotNullOfOrNull { medium(it, c.longSentence, showsHours = true, showsChance = true) }?.let { return it }
                scales(readable).firstNotNullOfOrNull { medium(it, c.longSentence, showsHours = true) }?.let { return it }
                if (hasChance) scales(readable).firstNotNullOfOrNull { medium(it, c.sentence, showsHours = true, showsChance = true) }?.let { return it }
                scales(readable).firstNotNullOfOrNull { medium(it, c.sentence, showsHours = true) }?.let { return it }
            }
            return scales(readable).firstNotNullOfOrNull { medium(it, c.longSentence) }
                ?: scales(floor = 0.8f).firstNotNullOfOrNull { medium(it, c.sentence) }
        }

        private fun medium(s: Float, sentence: String, showsHours: Boolean = false, showsChance: Boolean = false): WidgetPlan? {
            val columns = width - 4 * dp
            val left = columns * MEDIUM_LEFT
            val right = columns - left - TAIL * dp
            val degrees = bold.fitted(c.temperature.orEmpty(), 30 * s * dp, least = 0f, width = left)
            val small = 11 * s * dp
            val condition = conditionSize(small, left)
            val text = 13 * s * dp
            // The hour of the forecast goes up into the header before the footer takes a second line.
            val isNoteAbove = c.forecastNote != null && footer(s, c.dataLine.orEmpty()).second
            val data = if (isNoteAbove) shortDataLine else c.dataLine
            val (footer, isDataAbove) = footer(s, data.orEmpty())
            val (header, range, place) = header(s, if (isNoteAbove) c.forecastNote else c.range, right) ?: return null
            val body = height - footerHeight(footer, isDataAbove)

            val under = if (hasWeather) bold.line(degrees) + regular.lines(c.conditionTitle, condition, left) * regular.line(condition) else 0f
            if (body - under < if (s > font) max(56 * dp, body * 0.42f) else 40 * dp) return null

            val count = if (!showsHours) 0 else if (size.width >= FIVE_HOURS_WIDTH) 5 else 4
            val hours = c.hours.take(count)
            val column = if (count == 0) 0f else right / count - 8 * dp
            val hourSmall = hours.minOfOrNull { regular.fitted(it.label, small, least = 9 * dp, width = column) } ?: 0f
            val hourDegrees = hours.minOfOrNull { strong.fitted(it.temperature, text, least = 9 * dp, width = column) } ?: 0f
            val hoursHeight = if (count == 0) 0f else {
                (8 + 20) * dp + regular.line(hourSmall) * (if (showsChance) 2 else 1) + strong.line(hourDegrees)
            }
            // The gaps around the bubble.
            val gaps = (if (count == 0) 4 else 8) * dp
            if (strong.line(place) + gaps + bubble(sentence, text, right) + hoursHeight > body) return null
            return WidgetPlan(
                R.layout.widget_medium, degrees, place, small, condition, sources = footer, sentence = sentence, sentenceSize = text,
                header = header, range = range, data = data, isDataAbove = isDataAbove, hours = count, showsChance = showsChance, hourDegrees = hourDegrees, hourSmall = hourSmall,
            )
        }

        /** "Veri: Cum 14.30", without the hour of the forecast, which then stands elsewhere. */
        private val shortDataLine = c.dataTime?.let { "Veri: $it" } ?: c.dataLine

        /**
         * Place, what stands on its right, and the place's size. What has no room shrinks a little, then the province goes; a
         * note such as "Yaklaşık konum" stays, and the other side goes. null = too big to begin with.
         */
        private fun header(s: Float, beside: String?, width: Float): Triple<String, String?, Float>? {
            val wanted = 12 * s * dp
            val room = if (beside == null) width else width - regular.width(beside, 11 * s * dp) - 8 * dp
            fun size(text: String, room: Float) = strong.fitted(text, wanted, least = 0f, width = room)
            val whole = size(c.headerLine, room)
            // On a big widget the place may stay at its usual size while the rest grows.
            if (whole >= 0.9f * 12 * min(s, font) * dp) return Triple(c.headerLine, beside, whole)
            if (s > font) return null
            if (c.placeNote == null) return Triple(c.placeName, beside, max(size(c.placeName, room), min(wanted, 8 * dp)))
            return Triple(c.headerLine, null, max(size(c.headerLine, width), min(wanted, 8 * dp)))
        }

        private fun mediumLow(): WidgetPlan {
            val columns = width - 4 * dp
            val right = columns * (1 - LOW_LEFT) - TAIL * dp
            val conditionLine = WidgetRenderer.lowConditionLine(c).orEmpty()
            fun of(s: Float, sentence: String?): WidgetPlan? {
                val degrees = 24 * s * dp
                val text = 13 * s * dp
                val (footer, isDataAbove) = footer(s, shortDataLine.orEmpty())
                val beside = right - if (hasWeather) bold.width(c.temperature.orEmpty(), degrees) + 8 * dp else 0f
                val (name, _, place) = header(s, null, beside) ?: return null
                val condition = regular.fitted(conditionLine, 11 * s * dp, least = 8 * dp, width = beside)
                val header = if (hasWeather) max(bold.line(degrees), strong.line(place) + regular.line(condition)) else strong.line(place)
                val bubble = if (sentence == null) 0f else 4 * dp + bubble(sentence, text, right)
                if (sentence != null && header + bubble > height - footerHeight(footer, isDataAbove)) return null
                return WidgetPlan(
                    R.layout.widget_medium_low, degrees, place, condition, sources = footer, sentence = sentence, sentenceSize = text,
                    header = name, data = shortDataLine, isDataAbove = isDataAbove,
                )
            }
            return scales(floor = min(font, 1.2f)).firstNotNullOfOrNull { of(it, c.longSentence) }
                ?: scales(floor = 0.75f).firstNotNullOfOrNull { of(it, c.sentence) } ?: of(min(0.85f, font), null)!!
        }

        /** Text size, and whether the data time needs a line of its own. */
        private fun footer(s: Float, data: String): Pair<Float, Boolean> {
            val wanted = 11 * s * dp
            val together = regular.fitted(data + sources, wanted, least = 0f, width = width - 10 * dp)
            if (data.isEmpty() || sources.isEmpty() || together >= min(wanted, 9.5f * dp)) return together to false
            val longer = if (regular.width(data, 1f) > regular.width(sources, 1f)) data else sources
            return regular.fitted(longer, wanted, least = 0f, width = width) to true
        }

        private fun footerHeight(text: Float, isDataAbove: Boolean) =
            if (c.dataLine == null) 0f else 4 * dp + regular.line(text) * (if (isDataAbove) 2 else 1)

        /** One line, or two before it gets too small. */
        private fun conditionSize(wanted: Float, width: Float): Float {
            val one = regular.fitted(c.conditionTitle, wanted, least = 0f, width = width)
            if (one >= wanted * 0.88f) return one
            return generateSequence(wanted) { it - dp / 2 }.first { it <= 8 * dp || regular.lines(c.conditionTitle, it, width) <= 2 }
        }

        // Measuring

        /** From big to small. A usual widget keeps nearly the same size in every weather; only a high one grows more. */
        private fun scales(floor: Float): Sequence<Float> = generateSequence(font * (size.height / 200).coerceIn(if (hasWeather) 1.15f else 1.25f, 1.6f)) { it - 0.05f }
            .takeWhile { it >= floor - 0.001f }

        /** The bubble's height without its tail; far too high if the text needs more than three lines. */
        private fun bubble(sentence: String, text: Float, width: Float): Float {
            val lines = strong.lines(sentence, text, width - 17 * dp)
            return if (lines > 3) 1e6f else 10 * dp + lines * strong.line(text)
        }

        private fun TextPaint.width(text: String, size: Float): Float {
            textSize = size
            return measureText(text)
        }

        private fun TextPaint.line(size: Float): Float {
            textSize = size
            return fontMetricsInt.let { it.descent - it.ascent }.toFloat()
        }

        /** [size], or smaller until [text] fits into one line of [width]. */
        private fun TextPaint.fitted(text: String, size: Float, least: Float, width: Float): Float {
            // Step by step: the widths of the letters do not shrink evenly.
            var fitting = size
            while (fitting > min(least, size) && fitting > dp && ceil(width(text, fitting)) + dp > width) fitting -= dp / 8
            return max(fitting, min(least, size))
        }

        /** As the TextView will break it; a word that would be torn apart counts as far too many lines. */
        private fun TextPaint.lines(text: String, size: Float, width: Float): Int {
            if (text.isEmpty()) return 0
            if (text.split(' ').any { width(it, size) > width - 1 }) return 99
            textSize = size
            return StaticLayout.Builder.obtain(text, 0, text.length, this, width.toInt().coerceAtLeast(1))
                .setIncludePad(false).setBreakStrategy(BALANCED).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build().lineCount
        }
    }
}

/** As in styles_widget.xml. */
private const val BALANCED = Layout.BREAK_STRATEGY_BALANCED
