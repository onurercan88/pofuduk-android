package com.pofuduk.app.minigame

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.pofuduk.core.minigame.WeatherAdventureController
import com.pofuduk.core.minigame.WeatherAdventureEngine
import com.pofuduk.core.minigame.WeatherAdventureEvent
import com.pofuduk.core.minigame.WeatherAdventureKind
import com.pofuduk.core.minigame.WeatherAdventureLayout
import com.pofuduk.core.minigame.WeatherAdventureLevel
import com.pofuduk.core.minigame.WeatherAdventureObject
import com.pofuduk.core.minigame.WeatherAdventureStage
import com.pofuduk.core.minigame.WeatherAdventureCharacterState
import com.pofuduk.core.model.CharacterMood
import kotlin.math.cos
import kotlin.math.sin
import android.graphics.Paint as TextPaint

/**
 * Draws the game that [WeatherAdventureController] runs (the iOS `WeatherAdventureScene`). It holds no game state:
 * every frame it draws things where the engine says they are, plus its own short effects.
 */
internal class AdventureScene(labelFace: Typeface) {
    private val art = AdventureArt()

    /** Animation time; stands still while the game is paused. */
    private var clock = 0.0

    /** Time of the effects; always runs. */
    private var now = 0.0

    private class SkyCloud(val x: Double, var y: Double, val size: Double, val speed: Double)

    private val clouds = listOf(
        SkyCloud(0.18, 0.10, 0.42, 0.030), SkyCloud(0.82, 0.28, 0.30, 0.022), SkyCloud(0.30, 0.52, 0.26, 0.018),
        SkyCloud(0.74, 0.70, 0.38, 0.034), SkyCloud(0.12, 0.86, 0.24, 0.026),
    )

    private class Spark(val lane: Double, val angle: Double, val color: Color, val since: Double)
    private class Floater(val lane: Double, val text: String, val since: Double)

    private val sparks = ArrayDeque<Spark>()
    private val floaters = ArrayDeque<Floater>()
    private var hurtSince = -10.0

    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = labelFace
        fontVariationSettings = "'wght' 800"
    }

    /** An empty sky for a new game. */
    fun reset() {
        sparks.clear()
        floaters.clear()
        hurtSince = -10.0
        clock = 0.0
    }

    fun show(events: List<WeatherAdventureEvent>, lane: Double, reducesMotion: Boolean) {
        for (event in events) {
            when (event) {
                is WeatherAdventureEvent.Collected -> {
                    floaters.addLast(Floater(lane, "+${event.points}", now))
                    while (floaters.size > 4) floaters.removeFirst()
                    val color = if (event.kind == WeatherAdventureKind.SUN) Color(0xFFFF9500) else Color(0xFFFFCC00)
                    burst(lane, color, 7, reducesMotion)
                }
                is WeatherAdventureEvent.ShieldGained -> burst(lane, Color.White, 8, reducesMotion)
                is WeatherAdventureEvent.ShieldUsed -> burst(lane, Color(0.55f, 0.75f, 1f), 14, reducesMotion)
                is WeatherAdventureEvent.Damaged -> hurtSince = now
                else -> Unit
            }
        }
    }

    private fun burst(lane: Double, color: Color, count: Int, reducesMotion: Boolean) {
        val number = if (reducesMotion) 3 else count
        for (i in 0 until number) sparks.addLast(Spark(lane, i.toDouble() / number * 2 * Math.PI, color, now))
        while (sparks.size > 16) sparks.removeFirst()
    }

    /** Moves the animation on by [seconds]; call once per frame, before drawing. */
    fun advance(seconds: Double, stage: WeatherAdventureStage, level: WeatherAdventureLevel, reducesMotion: Boolean) {
        now += seconds
        val isStill = stage == WeatherAdventureStage.PAUSED
        if (!isStill) clock += seconds
        if (isStill || reducesMotion) return
        val hurry = 1 + level.ordinal * 0.8
        for (cloud in clouds) {
            cloud.y += cloud.speed * hurry * seconds
            if (cloud.y > 1.15) cloud.y = -0.15
        }
    }

    fun DrawScope.draw(
        controller: WeatherAdventureController,
        speaking: Boolean,
        reducesMotion: Boolean,
    ) {
        if (size.width <= 10 || size.height <= 10) return
        val layout = WeatherAdventureLayout(size.width.toDouble(), size.height.toDouble())
        val engine = controller.engine
        val stage = controller.stage

        drawRect(
            Brush.verticalGradient(listOf(Color(0.66f, 0.82f, 1f), Color(0.85f, 0.89f, 1f), Color(0.99f, 0.89f, 0.93f))),
        )
        with(art) {
            for (cloud in clouds) {
                cloudDecor(Offset((size.width * cloud.x).toFloat(), layout.y(cloud.y).toFloat()), (size.width * cloud.size).toFloat())
            }
        }

        // After the end the sky is empty: a warning or a lump of ice frozen behind the result says nothing.
        val isOver = stage == WeatherAdventureStage.VICTORY || stage == WeatherAdventureStage.GAME_OVER
        val flying = if (isOver) null else engine

        // The world shakes when a life is lost.
        translate(left = if (reducesMotion) 0f else shake(now - hurtSince) * density) {
            val things = flying?.visibleObjects.orEmpty()
            if (flying != null) {
                things.filter { it.kind == WeatherAdventureKind.LIGHTNING }.forEach { strikeLane(it, flying, layout, reducesMotion) }
                gustStreaks(flying, layout, reducesMotion)
                things.filter { it.kind != WeatherAdventureKind.LIGHTNING }.sortedBy { it.kind.isHazard }
                    .forEach { falling(it, flying, layout, reducesMotion) }
            }
            val where = pofuduk(controller, layout, speaking, reducesMotion)
            if (flying != null) {
                things.filter { it.kind == WeatherAdventureKind.LIGHTNING }.forEach { strikeBolt(it, flying, layout, reducesMotion) }
                gustArrow(flying, layout)
            }
            effects(layout, where.y, reducesMotion)
        }
    }

    /** -9, +8, -4, 0 points, as on iOS. */
    private fun shake(since: Double): Float {
        fun between(from: Double, to: Double, part: Double) = (from + (to - from) * part).toFloat()
        return when {
            since < 0 || since >= 0.26 -> 0f
            since < 0.05 -> between(0.0, -9.0, since / 0.05)
            since < 0.13 -> between(-9.0, 8.0, (since - 0.05) / 0.08)
            since < 0.20 -> between(8.0, -4.0, (since - 0.13) / 0.07)
            else -> between(-4.0, 0.0, (since - 0.20) / 0.06)
        }
    }

    /** Returns where he is and how wide his picture is. */
    private fun DrawScope.pofuduk(
        controller: WeatherAdventureController,
        layout: WeatherAdventureLayout,
        speaking: Boolean,
        reducesMotion: Boolean,
    ): Offset {
        val engine = controller.engine
        val position = engine?.playerX ?: 1.0
        val side = layout.pixels(POFUDUK_SIZE).toFloat()
        val state = controller.characterState
        val excited = state == WeatherAdventureCharacterState.READY || state == WeatherAdventureCharacterState.VICTORY
        val bob = if (reducesMotion) 0f else (sin(clock * if (excited) 7 else 3) * 4).toFloat() * density
        val center = Offset(layout.x(position).toFloat(), layout.y(controller.playerLine).toFloat() - bob)
        // Leans the way he is going.
        val lean = if (reducesMotion) 0.0 else engine?.lean ?: 0.0

        // The face of what he is doing; the time inside the figure only drives blinking and the mouth.
        val mood: CharacterMood
        val time: Double
        if (speaking) {
            mood = CharacterMood.SPEAKING
            time = if ((clock * 7).toInt() % 2 == 0) 1.0 else 1.14
        } else {
            mood = state.mood
            time = if (mood == CharacterMood.IDLE && clock.mod(4.2) < 0.14) 4.2 else 1.0
        }

        val protected = controller.stage == WeatherAdventureStage.PLAYING && engine?.isInvulnerable == true
        val alpha = if (protected && (reducesMotion || (clock * 10).toInt() % 2 == 0)) 0.55f else 1f
        // Red for a moment after a hit.
        val since = now - hurtSince
        val red = when {
            since < 0 || since >= 0.45 -> 0f
            since < 0.05 -> (since / 0.05 * 0.65).toFloat()
            else -> (0.65 * (1 - (since - 0.05) / 0.4)).toFloat()
        }

        val layer = androidx.compose.ui.graphics.Paint().apply {
            this.alpha = alpha
            if (red > 0f) colorFilter = ColorFilter.tint(Color(1f, 0.35f, 0.4f, red), BlendMode.SrcAtop)
        }
        drawIntoCanvas { it.saveLayer(Rect(center.x - side, center.y - side, center.x + side, center.y + side), layer) }
        rotate(Math.toDegrees(lean * 0.3).toFloat(), center) {
            with(art) { pofuduk(center, side, mood, time) }
        }
        drawIntoCanvas { it.restore() }

        if (engine?.hasShield == true) {
            with(art) {
                shield(center, side)
                heldUmbrella(center + Offset(side * 0.22f, -side * 0.36f), side * 0.7f)
            }
        }
        return center
    }

    private fun DrawScope.falling(
        thing: WeatherAdventureObject,
        engine: WeatherAdventureEngine,
        layout: WeatherAdventureLayout,
        reducesMotion: Boolean,
    ) {
        val time = engine.elapsed
        val line = engine.configuration.playerLine
        val center = Offset(layout.x(thing.x(time, line)).toFloat(), layout.y(thing.y(time, line)).toFloat())
        val size = Size(layout.pixels(thing.size.width).toFloat(), layout.pixels(thing.size.height).toFloat())
        val spin = if (reducesMotion) 0.0 else when (thing.kind) {
            WeatherAdventureKind.ICE -> (time - thing.arrival) * 2.4
            WeatherAdventureKind.SUN -> (time - thing.arrival) * 0.9
            WeatherAdventureKind.STAR -> sin((time - thing.arrival) * 4) * 0.2
            else -> 0.0
        }
        rotate(Math.toDegrees(-spin).toFloat(), center) {
            with(art) { falling(thing.kind, center, size) }
        }
    }

    // Lightning: first its lane glows under a sign, then the bolt.

    private fun pulse(time: Double, reducesMotion: Boolean) = if (reducesMotion) 0.5 else (sin(time * 14) + 1) / 2

    private fun fade(thing: WeatherAdventureObject, engine: WeatherAdventureEngine): Double =
        maxOf(0.0, 1 - maxOf(0.0, engine.elapsed - thing.arrival - engine.configuration.lightningStrike) / 0.15)

    private fun DrawScope.strikeLane(
        thing: WeatherAdventureObject,
        engine: WeatherAdventureEngine,
        layout: WeatherAdventureLayout,
        reducesMotion: Boolean,
    ) {
        val width = layout.laneWidth.toFloat() - 6 * density
        val alpha = if (engine.elapsed < thing.arrival) {
            0.16 + 0.22 * pulse(engine.elapsed, reducesMotion)
        } else {
            0.5 * fade(thing, engine)
        }
        drawRect(
            Color(1f, 0.8f, 0.1f, alpha.toFloat().coerceIn(0f, 1f)),
            Offset(layout.x(thing.lane.toDouble()).toFloat() - width / 2, 0f), Size(width, size.height),
        )
    }

    private fun DrawScope.strikeBolt(
        thing: WeatherAdventureObject,
        engine: WeatherAdventureEngine,
        layout: WeatherAdventureLayout,
        reducesMotion: Boolean,
    ) {
        val x = layout.x(thing.lane.toDouble()).toFloat()
        val lane = layout.laneWidth.toFloat()
        with(art) {
            if (engine.elapsed < thing.arrival) {
                val grow = (1 + 0.1 * pulse(engine.elapsed, reducesMotion)).toFloat()
                warningSign(Offset(x, lane * 0.45f), Size(lane * 0.5f * grow, lane * 0.47f * grow))
            } else {
                val bottom = layout.y(engine.configuration.playerLine).toFloat()
                bolt(Offset(x, bottom / 2), Size(lane * 0.55f, bottom), fade(thing, engine).toFloat().coerceIn(0f, 1f))
            }
        }
    }

    // Wind

    private fun gust(engine: WeatherAdventureEngine) = engine.winds.firstOrNull {
        engine.elapsed >= it.time - engine.configuration.windWarning && engine.elapsed <= it.time + 0.45
    }

    private fun DrawScope.gustStreaks(engine: WeatherAdventureEngine, layout: WeatherAdventureLayout, reducesMotion: Boolean) {
        val gust = gust(engine) ?: return
        val width = size.width
        for (i in 0 until 6) {
            val phase = if (reducesMotion) 0.5 else (clock * 0.9 + i * 0.17) % 1
            val along = (phase * (width + 90 * density) - 45 * density).toFloat()
            val x = if (gust.direction > 0) along else width - along
            with(art) {
                streak(Offset(x, layout.y(0.2 + 0.11 * i).toFloat()), Size(90 * density, 8 * density), gust.direction)
            }
        }
    }

    private fun DrawScope.gustArrow(engine: WeatherAdventureEngine, layout: WeatherAdventureLayout) {
        val gust = gust(engine) ?: return
        with(art) {
            gustArrow(
                Offset(size.width / 2, layout.y(0.62).toFloat()),
                Size(layout.pixels(0.42).toFloat(), layout.pixels(0.31).toFloat()), gust.direction,
            )
        }
    }

    // Sparks around him and the points floating up.

    private fun DrawScope.effects(layout: WeatherAdventureLayout, playerY: Float, reducesMotion: Boolean) {
        val side = layout.pixels(POFUDUK_SIZE).toFloat()
        sparks.removeAll { now - it.since > 0.65 }
        for (spark in sparks) {
            val age = now - spark.since
            val reach = if (reducesMotion) 0f else side * 0.55f * (age / 0.45).coerceAtMost(1.0).toFloat()
            val at = Offset(
                layout.x(spark.lane).toFloat() + (cos(spark.angle) * reach).toFloat(),
                playerY - (sin(spark.angle) * reach).toFloat(),
            )
            val alpha = if (age < 0.45) 1f else (1 - (age - 0.45) / 0.2).toFloat().coerceIn(0f, 1f)
            with(art) { spark(at, 18 * density, spark.color, alpha) }
        }
        floaters.removeAll { now - it.since > 0.6 }
        for (floater in floaters) {
            val part = ((now - floater.since) / 0.6).toFloat().coerceIn(0f, 1f)
            labelPaint.textSize = 22 * density
            labelPaint.color = Color(0.36f, 0.22f, 0.62f, 1 - part).toArgb()
            val rise = if (reducesMotion) 0f else 46 * density * part
            drawIntoCanvas {
                it.nativeCanvas.drawText(floater.text, layout.x(floater.lane).toFloat(), playerY - side * 0.45f - rise, labelPaint)
            }
        }
    }

    private companion object {
        /** Width of Pofuduk's picture in lane widths (the cloud itself fills about three quarters of it). */
        const val POFUDUK_SIZE = 1.2
    }
}
