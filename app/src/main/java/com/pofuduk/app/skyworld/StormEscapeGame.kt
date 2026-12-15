package com.pofuduk.app.skyworld

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.StormEscapeEngine
import com.pofuduk.core.skyworld.StormFieldProjection
import com.pofuduk.core.skyworld.StormHazardKind
import com.pofuduk.core.skyworld.StormHazardView
import com.pofuduk.core.skyworld.StormLook
import com.pofuduk.core.skyworld.StormPickup
import com.pofuduk.core.skyworld.StormPickupKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

private val Night = Color(0.16f, 0.12f, 0.34f)
private val StormCloudColor = Color(0.30f, 0.25f, 0.48f)
private const val STILL_TIME = 1.0

/**
 * The Fırtına Vadisi game screen: valley, Pofuduk, the bar, the caption and the two steering buttons, with the rules,
 * countdown, pause and result cards over it. Playable with a finger drag, with the arrow buttons, or with TalkBack's
 * actions; with the sound off, everything Pofuduk says is shown as text.
 */
@Composable
fun StormEscapeGame(session: StormEscapeSession, feedback: AdventureFeedback, onExit: () -> Unit) {
    val world = session.world
    val reducesMotion = rememberReduceMotion() || world.progress.reducesCameraMotion
    val outfit = world.outfitFor(SkyGame.STORM_ESCAPE).filter { it != SkyAccessory.STORM_SHIELD }
    val cloud = remember { cloudBodyPath() }
    SkyFrameLoop { session.step(it) }
    AnnounceCaptions(world.audio)
    // TalkBack: the way to the gap, said when it changes.
    SkyGameFrame(session, feedback, onExit) {
        Box(Modifier.fillMaxSize().background(Color(0.27f, 0.24f, 0.50f))) {
            Field(session, reducesMotion, outfit, cloud)
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 8.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Hud(session)
                Box(Modifier.weight(1f), Alignment.BottomCenter) { SkyCaptionBand(world.audio, session.stage) }
                Controls(session)
            }
            Overlay(session, onExit)
        }
    }
}

@Composable
private fun Field(session: StormEscapeSession, reducesMotion: Boolean, outfit: List<SkyAccessory>, cloud: Path) {
    val summary = session.accessibilitySummary
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(session) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val field = StormFieldProjection(size.width.toDouble(), size.height.toDouble())
                    session.steer(field.lane(down.position.x.toDouble()))
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        session.steer(field.lane(change.position.x.toDouble()))
                        change.consume()
                    } while (change.pressed)
                }
            }
            .semantics {
                contentDescription = "Oyun alanı. $summary. Sağa ya da sola gitmek için eylemleri kullan."
                customActions = listOf(
                    CustomAccessibilityAction("Sola git") { session.nudge(-1); true },
                    CustomAccessibilityAction("Sağa git") { session.nudge(1); true },
                )
            },
    ) {
        session.clockNow // read, so every frame is drawn
        drawValley(session, reducesMotion, outfit, cloud)
    }
}

private fun DrawScope.drawValley(session: StormEscapeSession, reducesMotion: Boolean, outfit: List<SkyAccessory>, cloud: Path) {
    val engine = session.engine
    val time = session.clockNow
    val field = StormFieldProjection(size.width.toDouble(), size.height.toDouble())
    drawBackdrop(field)
    drawWind(engine, time, reducesMotion)
    val things = ArrayList<Pair<Double, DrawScope.() -> Unit>>()
    for (hazard in engine.visibleHazards) {
        if (hazard.phase == StormHazardView.Phase.PASSED && hazard.kind == StormHazardKind.LIGHTNING) continue
        things += hazard.depth to { drawHazard(hazard, field, time, reducesMotion) }
    }
    for (pickup in engine.visiblePickups) {
        val depth = engine.depth(pickup)
        things += depth to { drawPickup(pickup, depth, field) }
    }
    things.sortedByDescending { it.first }.forEach { it.second(this) }
    if (session.isLightningFlashing && !reducesMotion) drawRect(Color.White.copy(alpha = 0.14f))
    if (session.isHitFlashing && !reducesMotion) drawRect(Color(1f, 0.6f, 0.7f, 0.16f))
    drawPlayer(session, engine, field, reducesMotion, outfit, cloud)
}

// Valley

private fun DrawScope.drawBackdrop(field: StormFieldProjection) {
    val horizon = field.horizon.toFloat()
    drawRect(
        Brush.verticalGradient(listOf(Color(0.27f, 0.24f, 0.50f), Color(0.74f, 0.60f, 0.86f)), startY = 0f, endY = horizon),
        size = Size(size.width, horizon + 2f),
    )
    // Far mountains.
    val peaks = listOf(0.10f to 0.70f, 0.26f to 0.42f, 0.42f to 0.66f, 0.58f to 0.36f, 0.76f to 0.62f, 0.90f to 0.45f, 1.0f to 0.7f)
    val mountains = Path().apply {
        moveTo(0f, horizon)
        peaks.forEach { (x, h) -> lineTo(size.width * x, horizon - horizon * 0.34f * (1 - h) - 8f) }
        lineTo(size.width, horizon)
        close()
    }
    drawPath(mountains, Color(0.43f, 0.37f, 0.64f))
    drawRect(
        Brush.verticalGradient(listOf(Color(0.46f, 0.42f, 0.70f), Color(0.26f, 0.23f, 0.47f)), startY = horizon, endY = size.height),
        topLeft = Offset(0f, horizon), size = Size(size.width, size.height - horizon),
    )
    // A few lines that run to the horizon, so the way forward reads as depth.
    val u = 1.dp.toPx()
    for (lane in listOf(-1.0, -0.5, 0.0, 0.5, 1.0)) {
        val far = field.point(lane, 1.0)
        drawLine(
            Color.White.copy(alpha = 0.12f), Offset(far.x.toFloat(), far.y.toFloat()),
            Offset((field.centerX + lane * field.halfWidth * 1.6).toFloat(), size.height), 1.5f * u,
        )
    }
}

private fun DrawScope.drawWind(engine: StormEscapeEngine, time: Double, reducesMotion: Boolean) {
    val wind = engine.activeWind
    if (wind == 0.0) return
    val direction = if (wind > 0) 1f else -1f
    val u = 1.dp.toPx()
    for (index in 0 until StormLook.WIND_STREAK_COUNT) {
        val spot = StormLook.windStreak(index, time, wind, reducesMotion)
        val row = size.height * spot.y.toFloat()
        val x = size.width * spot.x.toFloat()
        val streak = Path().apply {
            moveTo(x, row)
            lineTo(x + direction * 46 * u, row)
            lineTo(x + direction * 38 * u, row - 5 * u)
            moveTo(x + direction * 46 * u, row)
            lineTo(x + direction * 38 * u, row + 5 * u)
        }
        drawPath(streak, Color.White.copy(alpha = 0.55f), style = Stroke(3 * u, cap = StrokeCap.Round))
    }
}

// Pofuduk

private fun DrawScope.drawPlayer(
    session: StormEscapeSession,
    engine: StormEscapeEngine,
    field: StormFieldProjection,
    reducesMotion: Boolean,
    outfit: List<SkyAccessory>,
    cloud: Path,
) {
    val time = session.clockNow
    val spot = field.point(engine.playerX, 0.0)
    val side = field.playerSide.toFloat() // sized by the field, to match the hit area
    val blinking = engine.isInvulnerable && !engine.isProtected
    val alpha = if (blinking) (if (reducesMotion) 0.6f else (0.55 + 0.45 * abs(sin(time * 8))).toFloat()) else 1f
    val center = Offset(spot.x.toFloat(), spot.y.toFloat() - side * 0.37f)
    drawPofudukAt(
        center = center, size = side,
        mood = if (engine.isDazed) CharacterMood.SURPRISED else session.mood,
        theme = WeatherTheme.STORMY,
        time = if (reducesMotion) STILL_TIME else time,
        cloud = cloud, worn = outfit, alpha = alpha,
    )
    val u = 1.dp.toPx()
    val pink = Color(1f, 0.55f, 0.75f)
    if (engine.hasShield) {
        drawCircle(
            pink, radius = side * 0.575f, center = center,
            style = Stroke(4 * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * u, 5 * u))),
        )
        umbrella(Offset(center.x + side * 0.42f, center.y - side * 0.4f), side * 0.26f, pink)
    }
    if (engine.isProtected) {
        drawCircle(Color(0.55f, 0.95f, 0.85f), radius = side * 0.61f, center = center, style = Stroke(5 * u))
    }
}

// Hazards

private fun DrawScope.drawHazard(hazard: StormHazardView, field: StormFieldProjection, time: Double, reducesMotion: Boolean) {
    when (hazard.kind) {
        StormHazardKind.HAIL -> hail(hazard, field)
        StormHazardKind.STORM_CLOUD -> stormCloud(hazard, field)
        StormHazardKind.LIGHTNING -> lightning(hazard, field, time, reducesMotion)
    }
}

private fun DrawScope.hail(hazard: StormHazardView, field: StormFieldProjection) {
    val u = 1.dp.toPx()
    val spot = field.point(hazard.x, hazard.depth)
    val center = Offset(spot.x.toFloat(), spot.y.toFloat())
    val half = max(10 * u, field.length(hazard.halfWidth, hazard.depth).toFloat())
    val topLeft = Offset(center.x - half, center.y - half)
    drawCircle(
        Brush.linearGradient(
            listOf(Color(0.92f, 0.98f, 1f), Color(0.55f, 0.78f, 0.96f)),
            start = topLeft, end = Offset(center.x + half, center.y + half),
        ),
        radius = half, center = center,
    )
    drawCircle(Color(0.10f, 0.20f, 0.45f), radius = half, center = center, style = Stroke(max(2 * u, half * 0.12f)))
    // Facets, so it reads as ice and not only by its colour.
    val facets = Path().apply {
        moveTo(center.x - half * 0.5f, center.y - half * 0.1f)
        lineTo(center.x - half * 0.1f, center.y - half * 0.5f)
        moveTo(center.x + half * 0.1f, center.y + half * 0.5f)
        lineTo(center.x + half * 0.5f, center.y + half * 0.1f)
    }
    drawPath(facets, Color.White, style = Stroke(max(2 * u, half * 0.1f), cap = StrokeCap.Round))
}

private fun DrawScope.stormCloud(hazard: StormHazardView, field: StormFieldProjection) {
    val u = 1.dp.toPx()
    val spot = field.point(hazard.x, hazard.depth)
    val cx = spot.x.toFloat()
    val cy = spot.y.toFloat()
    val half = max(14 * u, field.length(hazard.halfWidth, hazard.depth).toFloat())
    val puffs = listOf(Triple(-0.55f, 0.12f, 0.52f), Triple(0f, -0.18f, 0.66f), Triple(0.55f, 0.10f, 0.52f), Triple(0f, 0.22f, 0.62f))
    for ((dx, dy, r) in puffs) drawCircle(StormCloudColor, radius = half * r, center = Offset(cx + half * dx, cy + half * dy))
    val outline = Rect(cx - half * 1.05f, cy - half * 0.75f, cx + half * 1.05f, cy + half * 0.75f)
    // A light edge under the dark dashes, so the cloud stands out from the dark valley.
    drawOval(Color.White.copy(alpha = 0.55f), outline.topLeft, outline.size, style = Stroke(max(3 * u, half * 0.1f)))
    drawOval(
        Color(0.12f, 0.10f, 0.28f).copy(alpha = 0.7f), outline.topLeft, outline.size,
        style = Stroke(max(2 * u, half * 0.06f), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * u, 5 * u))),
    )
    // A cross little face.
    val eye = max(2.5f * u, half * 0.07f)
    for (side in listOf(-1f, 1f)) {
        drawOval(Color.White, Offset(cx + side * half * 0.28f - eye, cy - eye), Size(eye * 2, eye * 2.4f))
    }
    val mouth = Path().apply {
        moveTo(cx - half * 0.16f, cy + half * 0.32f)
        quadraticTo(cx, cy + half * 0.2f, cx + half * 0.16f, cy + half * 0.32f)
    }
    drawPath(mouth, Color.White, style = Stroke(max(2 * u, half * 0.05f), cap = StrokeCap.Round))
}

private fun DrawScope.lightning(hazard: StormHazardView, field: StormFieldProjection, time: Double, reducesMotion: Boolean) {
    val u = 1.dp.toPx()
    val spot = field.point(hazard.x, 0.0)
    val gx = spot.x.toFloat()
    val gy = spot.y.toFloat()
    val half = max(16 * u, field.length(hazard.halfWidth, 0.0).toFloat())
    when (hazard.phase) {
        StormHazardView.Phase.APPROACHING -> {
            // A small dark cloud gathers high up at the spot.
            drawOval(StormCloudColor.copy(alpha = 0.85f), Offset(gx - half, size.height * 0.04f), Size(half * 2, half * 0.9f))
        }
        StormHazardView.Phase.WARNING -> {
            val pulse = if (reducesMotion) 1f else (0.85 + 0.15 * sin(time * 14)).toFloat()
            val spotTop = Offset(gx - half, gy - half * 0.42f)
            val spotSize = Size(half * 2, half * 0.84f)
            val strength = (0.25 + 0.4 * hazard.warningProgress).toFloat()
            drawOval(Color(1f, 0.86f, 0.30f).copy(alpha = strength), spotTop, spotSize)
            drawOval(
                Color.White, Offset(spotTop.x - 4 * u * pulse, spotTop.y - 2 * u * pulse),
                Size(spotSize.width + 8 * u * pulse, spotSize.height + 4 * u * pulse),
                style = Stroke(3.5f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(9 * u, 6 * u))),
            )
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color(0.35f, 0.12f, 0.45f).toArgb()
                textSize = max(22 * u, half * 0.9f)
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
            }
            drawContext.canvas.nativeCanvas.drawText("!", gx, gy + paint.textSize * 0.35f, paint)
            drawLine(
                Color.White.copy(alpha = (0.28 + 0.3 * hazard.warningProgress).toFloat()), Offset(gx, 0f), Offset(gx, spotTop.y), 3 * u,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * u, 8 * u)),
            )
        }
        StormHazardView.Phase.ACTIVE -> {
            val steps = 7
            val bolt = Path().apply {
                moveTo(gx, 0f)
                for (step in 1..steps) {
                    val t = step.toFloat() / steps
                    val wiggle = if (step % 2 == 0) half * 0.35f else -half * 0.35f
                    lineTo(gx + (if (step == steps) 0f else wiggle), gy * t)
                }
            }
            fun stroke(color: Color, width: Float) = drawPath(bolt, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            stroke(Color(0.35f, 0.12f, 0.45f), max(10 * u, half * 0.5f))
            stroke(Color(1f, 0.92f, 0.40f), max(6 * u, half * 0.3f))
            stroke(Color.White, max(2 * u, half * 0.1f))
        }
        StormHazardView.Phase.PASSED -> Unit
    }
}

// Pickups

private fun DrawScope.drawPickup(pickup: StormPickup, depth: Double, field: StormFieldProjection) {
    val u = 1.dp.toPx()
    val spot = field.point(pickup.x, depth)
    val center = Offset(spot.x.toFloat(), spot.y.toFloat())
    val size = max(26 * u, field.length(pickup.radius * 2.2, depth).toFloat())
    when (pickup.kind) {
        StormPickupKind.STAR -> {
            val outline = starPath(center.x, center.y, size * 0.6f)
            drawPath(outline, Night, style = Stroke(size * 0.16f, join = StrokeJoin.Round))
            drawPath(outline, Color(1f, 0.84f, 0.20f))
        }
        StormPickupKind.SUN -> {
            val orange = Color(1f, 0.60f, 0.15f)
            val body = size * 0.24f
            for (ray in 0 until 8) {
                val angle = ray * PI / 4
                val from = Offset(center.x + (cos(angle) * size * 0.34f).toFloat(), center.y + (sin(angle) * size * 0.34f).toFloat())
                val to = Offset(center.x + (cos(angle) * size * 0.52f).toFloat(), center.y + (sin(angle) * size * 0.52f).toFloat())
                drawLine(Night, from, to, size * 0.16f, StrokeCap.Round)
                drawLine(orange, from, to, size * 0.08f, StrokeCap.Round)
            }
            drawCircle(Night, body * 1.14f, center)
            drawCircle(orange, body, center)
        }
        StormPickupKind.SHIELD -> umbrella(center, size * 0.6f, Color(1f, 0.55f, 0.75f), outline = true)
        StormPickupKind.ENERGY -> sparkles(center, size * 0.55f, Color(0.55f, 0.95f, 0.85f))
    }
}

/** An open umbrella: a half-round top with ribs, a hooked handle. */
private fun DrawScope.umbrella(center: Offset, size: Float, color: Color, outline: Boolean = false) {
    val r = size * 0.55f
    val top = Offset(center.x, center.y - size * 0.1f)
    val canopy = Path().apply {
        arcTo(Rect(top.x - r, top.y - r, top.x + r, top.y + r), 180f, 180f, forceMoveTo = true)
        // scalloped hem
        quadraticTo(top.x + r * 0.67f, top.y - r * 0.2f, top.x + r * 0.33f, top.y)
        quadraticTo(top.x, top.y - r * 0.2f, top.x - r * 0.33f, top.y)
        quadraticTo(top.x - r * 0.67f, top.y - r * 0.2f, top.x - r, top.y)
        close()
    }
    val handle = Path().apply {
        moveTo(top.x, top.y)
        lineTo(top.x, top.y + r * 1.0f)
        quadraticTo(top.x, top.y + r * 1.35f, top.x - r * 0.3f, top.y + r * 1.2f)
    }
    if (outline) {
        drawPath(canopy, Night, style = Stroke(size * 0.16f, join = StrokeJoin.Round))
        drawPath(handle, Night, style = Stroke(size * 0.2f, cap = StrokeCap.Round))
    }
    drawPath(handle, color, style = Stroke(size * 0.09f, cap = StrokeCap.Round))
    drawPath(canopy, color)
    drawLine(Color.White.copy(alpha = 0.6f), Offset(top.x, top.y - r), Offset(top.x, top.y), size * 0.04f)
}

/** Three little four-pointed sparks. */
private fun DrawScope.sparkles(center: Offset, size: Float, color: Color) {
    fun spark(c: Offset, r: Float) = Path().apply {
        moveTo(c.x, c.y - r)
        quadraticTo(c.x, c.y, c.x + r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y + r)
        quadraticTo(c.x, c.y, c.x - r, c.y)
        quadraticTo(c.x, c.y, c.x, c.y - r)
        close()
    }
    val sparks = listOf(Offset(center.x - size * 0.15f, center.y + size * 0.08f) to size * 0.62f, Offset(center.x + size * 0.42f, center.y - size * 0.34f) to size * 0.3f, Offset(center.x + size * 0.38f, center.y + size * 0.4f) to size * 0.24f)
    sparks.forEach { (c, r) -> drawPath(spark(c, r), Night, style = Stroke(size * 0.2f, join = StrokeJoin.Round)) }
    sparks.forEach { (c, r) -> drawPath(spark(c, r), color) }
}

// The bar, the caption and the buttons

@Composable
private fun Hud(session: StormEscapeSession) {
    val hud = session.hud
    SkyArcadeHud(
        canPause = session.stage == SkyRoundStage.PLAYING || session.stage == SkyRoundStage.COUNTDOWN,
        onPause = { session.pause() },
        showsTime = session.showsTime, secondsLeft = hud.secondsLeft,
        hasLives = session.hasLives, maxLives = session.maxLives, lives = hud.lives,
        stars = hud.stars, suns = hud.suns, sunWord = "güneş",
        progress = hud.progress, wind = hud.wind,
    )
}

@Composable
private fun Controls(session: StormEscapeSession) {
    val playing = session.isPlaying
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val modifier = Modifier.weight(1f).alpha(if (playing) 1f else 0.5f)
        SkyArrowButton(180f, "Sola git", playing, modifier) { session.nudge(-1) }
        SkyArrowButton(0f, "Sağa git", playing, modifier) { session.nudge(1) }
    }
}

// Cards

@Composable
private fun Overlay(session: StormEscapeSession, onExit: () -> Unit) {
    when (session.stage) {
        SkyRoundStage.INTRO -> Box(Modifier.fillMaxSize(), Alignment.Center) { IntroCard(session, onExit) }
        SkyRoundStage.COUNTDOWN -> session.countdownLabel?.let { SkyCountdown(it) }
        SkyRoundStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { SkyPauseCard({ session.resume() }, onExit) }
        SkyRoundStage.FINISHED -> if (session.result != null) Box(Modifier.fillMaxSize(), Alignment.Center) { ResultCard(session, onExit) }
        SkyRoundStage.PLAYING -> Unit
    }
}

/** The rules before the round: how to steer, what to avoid, what to collect. */
@Composable
private fun IntroCard(session: StormEscapeSession, onExit: () -> Unit) {
    SkyCard {
        SkyTitle(SkyGame.STORM_ESCAPE.title)
        SkyCaptionText("Mod: ${session.difficulty.title}")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkyWorldTexts.stormRules.forEach { SkyRule(it) }
            if (!session.difficulty.canLoseLives) SkyRule("Bu modda can kaybetmezsin; acele etme.") { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
            if (session.guidesByVoice) SkyRule(SkyWorldTexts.GUIDE_RULE)
            SkyScoreGoal.goal(SkyGame.STORM_ESCAPE, session.difficulty)?.let { goal ->
                SkyRule(SkyWorldTexts.goalRule(goal)) { glyphTarget(Color(0.36f, 0.32f, 0.82f)) }
            }
        }
        SkyCaptionText(SkyWorldTexts.STORM_DISCLAIMER)
        AdventureButton("Başla", Modifier.fillMaxWidth()) { session.begin() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** The end of a round: what Pofuduk says, the numbers, anything new that was earned, one small fact. */
@Composable
private fun ResultCard(session: StormEscapeSession, onExit: () -> Unit) {
    val result = session.result
    val audio = session.world.audio
    SkyCard {
        SkyTitle(if (result?.completed == true) "Vadiyi geçtin!" else "Güzel deneme!")
        AdventureSpokenText(session.resultLines, audio.track, 16.sp)
        SkyBody("Puan: ${result?.score ?: 0}", bold = true)
        SkyBody("Topladığın: ${session.hud.stars} yıldız, ${session.hud.suns} güneş")
        session.reward?.let { SkyRewardLines(it, maxOf(session.bestBefore, result?.score ?: 0), result) }
        SkyInfoCardBox(session.infoCard)
        AdventureButton(SkyWorldTexts.PLAY_AGAIN, Modifier.fillMaxWidth()) { session.restart() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}
