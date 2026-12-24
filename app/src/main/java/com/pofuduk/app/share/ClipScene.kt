package com.pofuduk.app.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.pofuduk.app.R
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.drawPofuduk
import com.pofuduk.app.character.drawWeatherEffects
import com.pofuduk.app.character.pofudukHeight
import com.pofuduk.app.character.reactionAt
import com.pofuduk.app.ui.theme.LightPalette
import com.pofuduk.app.ui.theme.backgroundGradient
import com.pofuduk.core.clip.ClipMoment
import com.pofuduk.core.clip.ClipTimeline
import com.pofuduk.core.clip.WeatherClipTexts
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.TextRange
import kotlin.math.ceil

/**
 * One picture of a clip at any moment, in a 360 x 640 design space (iOS `ClipScene.swift`). The app's own renderer draws Pofuduk.
 * For one thread at a time; several scenes of the same clip may draw side by side.
 */
class ClipScene(context: Context, private val timeline: ClipTimeline) {
    private val clip = timeline.clip
    private val font = context.resources.getFont(R.font.nunito)
    private val cloud = cloudBodyPath()
    private val scope = CanvasDrawScope()
    private val palette = LightPalette
    private val bubbles = HashMap<String, StaticLayout>()

    /** The app's, but deeper for snow: there the flakes fall behind cards, here they are most of the picture. */
    private val sky = if (clip.theme == WeatherTheme.SNOWY) listOf(Color(0.62f, 0.77f, 0.94f), Color(0.86f, 0.92f, 1f)) else backgroundGradient(clip.theme, dark = false)

    /** How far he would jump at each of the timeline's changes. */
    private val jumps = timeline.changes.associateWith { change ->
        fun height(at: Double) = timeline.moment(at).let { pofudukHeight(it.appearance, it.clock) }
        height(change - 0.001) - height(change + 0.001)
    }

    private fun paint(size: Float, weight: Int, color: Color) = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(font, Typeface.NORMAL)
        fontVariationSettings = "'wght' $weight"
        textSize = size
        this.color = color.toArgb()
    }

    private val namePaint = paint(40f, 900, palette.accent)
    private val claimPaint = paint(17f, 700, palette.ink)
    private val brandPaint = paint(15f, 800, palette.ink.copy(alpha = 0.85f))
    private val laughPaint = paint(19f, 800, palette.accent)

    private val temperatures = Line(clip.temperatures, paint(27f, 800, palette.accent), CARD_TEXT_WIDTH, 27f)
    private val place = Line(clip.place, paint(27f, 800, palette.ink), CARD_TEXT_WIDTH - temperatures.width - 12, 12f)

    /** A name that is too long for the line takes two small ones. */
    private val longPlace = if (place.isWhole) null else {
        val name = clip.place.replace("-", "-\u200B") // may break there
        StaticLayout.Builder.obtain(name, 0, name.length, paint(14f, 800, palette.ink), (CARD_TEXT_WIDTH - temperatures.width - 12).toInt())
            .setLineSpacing(0f, 0.85f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
    }
    private val detail = Line("${clip.date} · ${clip.condition}", paint(15.5f, 700, palette.inkSecondary), CARD_TEXT_WIDTH, 12f)
    private val credit = Line(WeatherClipTexts.CREDIT, paint(10.5f, 600, palette.inkSecondary), CARD_TEXT_WIDTH, 8f)

    /** One line that has to fit [room]: smaller letters first, down to [smallest], then "…". */
    private class Line(text: String, val paint: TextPaint, room: Float, smallest: Float) {
        val text: String
        val width: Float
        val isWhole: Boolean

        init {
            while (paint.measureText(text) > room && paint.textSize > smallest) paint.textSize = maxOf(paint.textSize - 0.25f, smallest)
            this.text = if (paint.measureText(text) <= room) text else TextUtils.ellipsize(text, paint, room, TextUtils.TruncateAt.END).toString()
            width = paint.measureText(this.text)
            isWhole = this.text == text
        }
    }

    fun draw(seconds: Double, picture: Bitmap) {
        val size = Size(picture.width.toFloat(), picture.height.toFloat())
        val k = size.width / WIDTH
        scope.draw(Density(1f), LayoutDirection.Ltr, Canvas(picture.asImageBitmap()), size) {
            scale(k, k, Offset.Zero) { scene(seconds, timeline.moment(seconds)) }
        }
    }

    private fun DrawScope.scene(seconds: Double, moment: ClipMoment) {
        drawRect(Brush.verticalGradient(sky, 0f, HEIGHT), Offset.Zero, Size(WIDTH, HEIGHT))
        weather(moment.clock)
        drawCard() // his umbrella hat may fly in front of it

        val centre = Offset(WIDTH / 2, 318f)
        translate(centre.x - 100 * POFUDUK, centre.y - 100 * POFUDUK - settling(seconds) * POFUDUK) {
            scale(POFUDUK, POFUDUK, Offset.Zero) { drawPofuduk(moment.appearance, moment.clock, cloud) }
        }
        moment.appearance.reactionAt(moment.clock)?.let { laughBubble(it.laugh, it.progress, centre) }

        val sentence = moment.sentence
        val outro = moment.outroAge
        if (outro != null) outro(outro) else if (sentence != null) bubble(sentence.text, moment.spoken, moment.sentenceAge)
        text(WeatherClipTexts.BRAND, brandPaint, WIDTH / 2, 614f)
    }

    /** Every mood floats in its own way; he glides from one to the next instead of jumping. */
    private fun settling(seconds: Double): Float {
        // The giggle comes so soon after the last word that two of them overlap.
        return jumps.entries.sumOf { (change, jump) ->
            val left = if (change > seconds) 0.0 else 1 - ((seconds - change) / 0.25).coerceAtMost(1.0)
            jump * left * left * (3 - 2 * left)
        }.toFloat()
    }

    /** The app's effects are made for a box about this wide and half as high: a second, shifted layer fills the picture. */
    private fun DrawScope.weather(clock: Double) {
        // The effects ask for the size of their canvas.
        fun layer(at: Offset, time: Double) = translate(at.x, at.y) {
            val outer = drawContext.size
            drawContext.size = Size(WIDTH, HEIGHT)
            drawWeatherEffects(clip.theme, time)
            drawContext.size = outer
        }
        // The sun stands under the card, not behind it.
        layer(if (clip.theme == WeatherTheme.SUNNY) Offset(6f, 108f) else Offset.Zero, clock)
        if (clip.theme == WeatherTheme.SNOWY || clip.theme == WeatherTheme.RAINY) {
            layer(Offset(150f, 0f), clock + 11.7)
            layer(Offset(150f - WIDTH, 0f), clock + 11.7)
        }
    }

    private fun DrawScope.drawCard() {
        panel(Offset(28f, 66f), Size(WIDTH - 56, 86f), 22f, alpha = 0.82f)
        val canvas = drawContext.canvas.nativeCanvas
        if (longPlace == null) canvas.drawText(place.text, 46f, 97f, place.paint) else translate(46f, 72f) { longPlace.draw(canvas) }
        canvas.drawText(temperatures.text, WIDTH - 46 - temperatures.width, 97f, temperatures.paint)
        canvas.drawText(detail.text, 46f, 120f, detail.paint)
        canvas.drawText(credit.text, 46f, 139f, credit.paint)
    }

    private fun DrawScope.panel(at: Offset, size: Size, radius: Float, alpha: Float) {
        drawRoundRect(Color.Black.copy(alpha = 0.05f), at + Offset(0f, 3f), size, CornerRadius(radius))
        drawRoundRect(Color.White.copy(alpha = alpha), at, size, CornerRadius(radius))
    }

    /** As large as fits above the app's name. */
    private fun words(sentence: String): StaticLayout {
        var size = 22f
        while (true) {
            val layout = StaticLayout.Builder.obtain(sentence, 0, sentence.length, paint(size, 700, palette.ink), (WIDTH - 56 - 28).toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(3f, 1f).setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
            if (layout.height <= 116 || size <= 14) return layout
            size -= 1
        }
    }

    private fun DrawScope.bubble(sentence: String, spoken: TextRange?, age: Double) {
        val layout = bubbles.getOrPut(sentence) { words(sentence) }
        val at = Offset(28f, BUBBLE_TOP)
        val grown = (0.92 + 0.08 * (age / 0.16).coerceIn(0.0, 1.0)).toFloat()
        withTransform({ scale(grown, grown, Offset(WIDTH / 2, BUBBLE_TOP)) }) {
            val tail = Path().apply { moveTo(WIDTH / 2 - 13, at.y + 1); lineTo(WIDTH / 2, at.y - 13); lineTo(WIDTH / 2 + 13, at.y + 1); close() }
            drawPath(tail, Color.White.copy(alpha = 0.95f))
            panel(at, Size(WIDTH - 56, layout.height + 28f), 24f, alpha = 0.95f)
            translate(at.x + 14, at.y + 14) {
                if (spoken != null) highlight(layout, spoken)
                layout.draw(drawContext.canvas.nativeCanvas)
            }
        }
    }

    /** Behind the piece being heard; it may run over the end of a line. */
    private fun DrawScope.highlight(layout: StaticLayout, range: TextRange) {
        val end = range.location + range.length
        val paint = layout.paint
        for (line in layout.getLineForOffset(range.location)..layout.getLineForOffset(end - 1)) {
            val from = maxOf(range.location, layout.getLineStart(line))
            val to = minOf(end, layout.getLineVisibleEnd(line))
            if (from >= to) continue
            val left = layout.getPrimaryHorizontal(from)
            val right = left + paint.measureText(layout.text, from, to)
            val baseline = layout.getLineBaseline(line)
            drawRoundRect(
                palette.highlight.copy(alpha = 0.75f), Offset(left - 3, baseline + paint.ascent() * 0.86f),
                Size(right - left + 6, (paint.descent() - paint.ascent()) * 0.86f), CornerRadius(7f),
            )
        }
    }

    /** "Hihi!" floats up and fades, as in the app. */
    private fun DrawScope.laughBubble(laugh: String, progress: Double, centre: Offset) {
        val alpha = if (progress > 0.75) ((1 - progress) * 4).toFloat().coerceIn(0f, 1f) else 1f
        val grown = (0.6 + 0.4 * minOf(1.0, progress * 5)).toFloat()
        val at = centre + Offset(74f, -92f - (progress * 24).toFloat())
        val size = Size(laughPaint.measureText(laugh) + 28, 34f)
        withTransform({ scale(grown, grown, at) }) {
            drawRoundRect(Color.White.copy(alpha = 0.95f * alpha), at - Offset(size.width / 2, size.height / 2), size, CornerRadius(17f))
            laughPaint.alpha = ceil(255 * alpha).toInt()
            text(laugh, laughPaint, at.x, at.y + 6.5f)
        }
    }

    private fun DrawScope.outro(age: Double) {
        val grown = (0.7 + 0.3 * (age / 0.25).coerceIn(0.0, 1.0)).toFloat()
        withTransform({ scale(grown, grown, Offset(WIDTH / 2, BUBBLE_TOP + 45)) }) {
            panel(Offset(28f, BUBBLE_TOP), Size(WIDTH - 56, 98f), 24f, alpha = 0.95f)
            text(WeatherClipTexts.OUTRO_TITLE, namePaint, WIDTH / 2, BUBBLE_TOP + 45)
            text(WeatherClipTexts.OUTRO_CLAIM, claimPaint, WIDTH / 2, BUBBLE_TOP + 75)
        }
    }

    private fun DrawScope.text(text: String, paint: TextPaint, centre: Float, baseline: Float) =
        drawContext.canvas.nativeCanvas.drawText(text, centre - paint.measureText(text) / 2, baseline, paint)

    private companion object {
        const val WIDTH = 360f
        const val HEIGHT = 640f
        const val POFUDUK = 1.1f
        const val BUBBLE_TOP = 446f
        const val CARD_TEXT_WIDTH = WIDTH - 2 * 46
    }
}
