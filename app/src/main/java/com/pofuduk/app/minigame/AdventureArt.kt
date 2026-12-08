package com.pofuduk.app.minigame

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.drawPofuduk
import com.pofuduk.app.character.drawUmbrella
import com.pofuduk.core.minigame.WeatherAdventureKind
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Every picture of the mini game, drawn on the Canvas in the iOS design sizes. Pofuduk is the app's own character,
 * plain, so no accessory of today's weather gets into the game. Made once per screen: the paths are reused.
 */
internal class AdventureArt {
    private val cloud = cloudBodyPath()
    private val stormBody = Path().apply {
        addPath(cloudBodyPath())
        transform(Matrix().apply { scale(0.6f, 0.41f) })
    }

    /** One outline, so the see-through cloud shows no overlapping circles. */
    private val decor = listOf(
        circle(39f, 45f, 24f), circle(69f, 35f, 31f), circle(101f, 49f, 20f),
    ).fold(Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(9f, 39f, 121f, 71f, CornerRadius(16f, 16f))) }) { all, part ->
        Path().apply { op(all, part, PathOperation.Union) }
    }
    private val star = star(40f, 43.3f, 34.5f, 0.44f)
    private val ice = polygon(
        listOf(6f to 0f, 52f to 20f, 66f to 44f, 80f to 80f, 34f to 62f, 16f to 36f),
        listOf(52f to 0f, 80f to 4f, 68f to 32f),
        listOf(0f to 50f, 26f to 64f, 4f to 80f),
        map = { x, y -> Offset(5 + x / 80 * 70, 5 + y / 80 * 70) },
    )
    private val ridge = Path().apply { moveTo(17f, 15f); lineTo(37f, 35f); lineTo(63f, 65f) }
    private val bolt = boltPath(3f, 3f, 54f, 354f)
    private val stormBolt = boltPath(49f, 40f, 22f, 31f)
    private val warningBolt = boltPath(22f, 22f, 16f, 26f)
    private val warning = Path().apply { moveTo(30f, 3f); lineTo(58f, 53f); lineTo(2f, 53f); close() }
    private val sparkle = Path().apply {
        moveTo(12f, 0f)
        quadraticTo(13.5f, 10.5f, 24f, 12f)
        quadraticTo(13.5f, 13.5f, 12f, 24f)
        quadraticTo(10.5f, 13.5f, 0f, 12f)
        quadraticTo(10.5f, 10.5f, 12f, 0f)
        close()
    }
    private val arrow = Path().apply {
        moveTo(9f, 22f); lineTo(50f, 22f)
        moveTo(35f, 8f); lineTo(50f, 22f); lineTo(35f, 36f)
    }

    /** Pofuduk with the face of [mood]; the picture is [side] wide, the figure inside it 200/260 of that. */
    fun DrawScope.pofuduk(center: Offset, side: Float, mood: CharacterMood, time: Double) {
        val k = side / 260f
        withTransform({
            translate(center.x - 100 * k, center.y - 100 * k)
            scale(k, k, Offset.Zero)
        }) {
            drawPofuduk(CharacterAppearance(mood, WeatherTheme.CLOUDY), time, cloud, showsShadow = false)
        }
    }

    fun DrawScope.cloudDecor(center: Offset, width: Float) {
        inBox(center, Size(width, width * 0.57f), 130f, 74f) { drawPath(decor, Color.White.copy(alpha = 0.65f)) }
    }

    /** Anything that falls; [size] is what can hit, centred at [center]. */
    fun DrawScope.falling(kind: WeatherAdventureKind, center: Offset, size: Size) {
        when (kind) {
            WeatherAdventureKind.STAR -> star(center, size)
            WeatherAdventureKind.SUN -> sun(center, size)
            WeatherAdventureKind.HAIL -> hail(center, size)
            WeatherAdventureKind.ICE -> ice(center, size)
            WeatherAdventureKind.STORM_CLOUD -> stormCloud(center, size)
            WeatherAdventureKind.UMBRELLA -> umbrellaPickup(center, size)
            WeatherAdventureKind.LIGHTNING -> Unit // strikes, see [bolt]
        }
    }

    private fun DrawScope.star(center: Offset, size: Size) = inBox(center, size, 80f, 80f) {
        drawCircle(
            Brush.radialGradient(
                0.15f to Color.Yellow.copy(alpha = 0.6f), 1f to Color.Transparent, center = Offset(40f, 40f), radius = 40f,
            ),
            40f, Offset(40f, 40f),
        )
        drawPath(star, Brush.verticalGradient(listOf(Color(1f, 0.9f, 0.35f), Color(1f, 0.68f, 0.08f)), 10f, 70f))
        drawPath(star, Color(0.78f, 0.45f, 0f), style = Stroke(3f, join = StrokeJoin.Round))
    }

    private fun DrawScope.sun(center: Offset, size: Size) = inBox(center, size, 80f, 80f) {
        for (i in 0 until 8) {
            rotate(i * 45f, Offset(40f, 40f)) {
                drawRoundRect(Color(1f, 0.55f, 0.1f), Offset(36f, 0.5f), Size(8f, 17f), CornerRadius(4f, 4f))
            }
        }
        drawCircle(
            Brush.radialGradient(
                listOf(Color(1f, 0.94f, 0.55f), Color(1f, 0.64f, 0.12f)), center = Offset(40f, 40f), radius = 24f,
            ),
            22f, Offset(40f, 40f),
        )
        drawCircle(Color(0.86f, 0.42f, 0f), 22f, Offset(40f, 40f), style = Stroke(2f))
    }

    /**
     * Dark, hard lumps with the lines of their fall above them (pale round ones read as soap bubbles). The lumps fill
     * [size], which is what can hit; the lines stick out above it.
     */
    private fun DrawScope.hail(center: Offset, size: Size) {
        val sx = size.width / 80
        val sy = size.height / 80
        withTransform({
            translate(center.x - 40 * sx, center.y - 80 * sy)
            scale(sx, sy, Offset.Zero)
        }) {
            fallLine(18f, 20f, 26f)
            fallLine(41f, 0f, 38f)
            fallLine(64f, 30f, 24f)
            pellet(Offset(29f, 92f), 48f)
            pellet(Offset(59f, 78f), 36f)
            pellet(Offset(35f, 57f), 28f)
        }
    }

    private fun DrawScope.fallLine(x: Float, top: Float, height: Float) {
        val ink = Color(0.16f, 0.25f, 0.56f)
        drawRoundRect(
            Brush.verticalGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = 0.85f)), top, top + height),
            Offset(x - 3, top), Size(6f, height), CornerRadius(3f, 3f),
        )
    }

    private fun DrawScope.pellet(center: Offset, diameter: Float) {
        val r = diameter / 2
        drawCircle(
            Brush.linearGradient(
                listOf(Color(0.72f, 0.84f, 1f), Color(0.22f, 0.35f, 0.68f)),
                start = center - Offset(r, r), end = center + Offset(r, r),
            ),
            r, center,
        )
        drawCircle(NAVY, r, center, style = Stroke(4f))
        drawCircle(Color.White, diameter * 0.09f, center - Offset(diameter * 0.18f, diameter * 0.18f))
    }

    /** Sharp splinters, dark and outlined like the hail (a smooth pale lump read as a gem to collect). */
    private fun DrawScope.ice(center: Offset, size: Size) = inBox(center, size, 80f, 80f) {
        drawPath(
            ice,
            Brush.linearGradient(
                listOf(Color(0.7f, 0.9f, 1f), Color(0.16f, 0.38f, 0.68f)), start = Offset(5f, 5f), end = Offset(75f, 75f),
            ),
        )
        drawPath(ice, NAVY, style = Stroke(4f, join = StrokeJoin.Miter))
        drawPath(ridge, Color.White, style = Stroke(2.5f))
    }

    private fun DrawScope.stormCloud(center: Offset, size: Size) = inBox(center, size, 120f, 82f) {
        drawPath(stormBody, Brush.verticalGradient(listOf(Color(0.46f, 0.48f, 0.66f), Color(0.23f, 0.25f, 0.42f)), 8f, 72f))
        drawPath(stormBody, Color(0.16f, 0.18f, 0.32f), style = Stroke(2f))
        drawPath(stormBolt, Color(1f, 0.86f, 0.3f))
    }

    private fun DrawScope.umbrellaPickup(center: Offset, size: Size) = inBox(center, size, 100f, 100f) {
        val middle = Offset(50f, 50f)
        drawCircle(Color.White.copy(alpha = 0.85f), 50f, middle)
        drawCircle(ACCENT, 47.5f, middle, style = Stroke(5f))
        scale(0.72f, middle) { drawUmbrella(1.0, middle, null) }
    }

    /** The umbrella he holds while shielded. */
    fun DrawScope.heldUmbrella(center: Offset, side: Float) = inBox(center, Size(side, side), 120f, 120f) {
        drawUmbrella(1.0, Offset(60f, 60f), null)
    }

    fun DrawScope.shield(center: Offset, side: Float) = inBox(center, Size(side, side), 120f, 120f) {
        val middle = Offset(60f, 60f)
        drawCircle(Color(0.55f, 0.75f, 1f).copy(alpha = 0.22f), 60f, middle)
        drawCircle(Color.White.copy(alpha = 0.95f), 58f, middle, style = Stroke(4f))
        drawCircle(ACCENT.copy(alpha = 0.7f), 54f, middle, style = Stroke(2f))
    }

    /** A forked lightning bolt filling [size]. */
    fun DrawScope.bolt(center: Offset, size: Size, alpha: Float) = inBox(center, size, 60f, 360f) {
        drawPath(bolt, Brush.verticalGradient(listOf(Color.White, Color(1f, 0.86f, 0.2f)), 0f, 360f), alpha = alpha)
        drawPath(bolt, Color(0.9f, 0.55f, 0f), alpha = alpha, style = Stroke(3f, join = StrokeJoin.Round))
    }

    fun DrawScope.warningSign(center: Offset, size: Size) = inBox(center, size, 60f, 56f) {
        drawPath(warning, Color(1f, 0.82f, 0.15f))
        drawPath(warning, Color(0.45f, 0.25f, 0f), style = Stroke(3f, join = StrokeJoin.Round))
        drawPath(warningBolt, Color(0.3f, 0.16f, 0f))
    }

    fun DrawScope.spark(center: Offset, side: Float, color: Color, alpha: Float) = inBox(center, Size(side, side), 24f, 24f) {
        drawPath(sparkle, color, alpha = alpha)
    }

    /** A gust's streak, pointing the way it blows ([direction] -1 or 1). */
    fun DrawScope.streak(center: Offset, size: Size, direction: Int) = inBox(center, size, 90f, 10f) {
        scale(direction.toFloat(), 1f, Offset(45f, 5f)) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0f), Color.White), 0f, 90f),
                Offset.Zero, Size(90f, 10f), CornerRadius(5f, 5f),
            )
        }
    }

    fun DrawScope.gustArrow(center: Offset, size: Size, direction: Int) = inBox(center, size, 60f, 44f) {
        scale(direction.toFloat(), 1f, Offset(30f, 22f)) {
            drawPath(arrow, ACCENT, style = Stroke(8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    private inline fun DrawScope.inBox(center: Offset, size: Size, width: Float, height: Float, block: DrawScope.() -> Unit) {
        withTransform({
            translate(center.x - size.width / 2, center.y - size.height / 2)
            scale(size.width / width, size.height / height, Offset.Zero)
        }) { block() }
    }

    companion object {
        val ACCENT = Color(0.36f, 0.32f, 0.82f)
        private val NAVY = Color(0.09f, 0.15f, 0.4f)

        private fun circle(x: Float, y: Float, r: Float) =
            Path().apply { addOval(androidx.compose.ui.geometry.Rect(x - r, y - r, x + r, y + r)) }

        private fun polygon(vararg shapes: List<Pair<Float, Float>>, map: (Float, Float) -> Offset) = Path().apply {
            for (points in shapes) {
                points.forEachIndexed { i, (x, y) ->
                    val p = map(x, y)
                    if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            }
        }

        /** Five points around ([cx], [cy]), the first one up. */
        fun star(cx: Float, cy: Float, radius: Float, inner: Float) = Path().apply {
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) radius else radius * inner
                val angle = -PI / 2 + i * PI / 5
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        fun boltPath(left: Float, top: Float, width: Float, height: Float) = polygon(
            listOf(
                0.5f to 0f, 0.95f to 0f, 0.62f to 0.3f, 0.9f to 0.3f, 0.52f to 0.63f, 0.76f to 0.63f,
                0.24f to 1f, 0.4f to 0.7f, 0.14f to 0.7f, 0.36f to 0.38f, 0.1f to 0.38f,
            ),
            map = { x, y -> Offset(left + x * width, top + y * height) },
        )
    }
}
