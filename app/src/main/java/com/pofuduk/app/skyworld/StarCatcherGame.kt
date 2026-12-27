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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import com.pofuduk.core.skyworld.SkyAccessory
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.StarCatcherEngine
import com.pofuduk.core.skyworld.StarHazardKind
import com.pofuduk.core.skyworld.StarHazardView
import com.pofuduk.core.skyworld.StarPickup
import com.pofuduk.core.skyworld.StarPickupKind
import com.pofuduk.core.skyworld.StarPickupView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val Ink = Color(0.20f, 0.16f, 0.38f)
private const val STILL_TIME = 1.0

/**
 * The Güneş Adası game screen: the sunny sky, Pofuduk, the bar, the caption and the four steering buttons, with the
 * rules, countdown, pause and result cards over it. Playable with a finger drag, with the arrow buttons, or with
 * TalkBack's actions; with the sound off, everything Pofuduk says is shown as text.
 */
@Composable
fun StarCatcherGame(session: StarCatcherSession, feedback: AdventureFeedback, onExit: () -> Unit) {
    val world = session.world
    val reducesMotion = rememberReduceMotion() || world.progress.reducesCameraMotion
    val outfit = world.outfitFor(SkyGame.STAR_CATCHER)
    val cloud = remember { cloudBodyPath() }
    SkyFrameLoop { session.step(it) }
    // TalkBack reads the captions itself (Pofuduk's voice stays quiet then).
    AnnounceCaptions(world.audio)
    SkyGameFrame(session, feedback, onExit) {
        Box(Modifier.fillMaxSize().background(Color(0.52f, 0.78f, 0.98f))) {
            Field(session, reducesMotion, outfit, cloud)
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 8.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Hud(session)
                Caption(session)
                Box(Modifier.weight(1f))
                Controls(session)
            }
            Overlay(session, onExit)
        }
    }
}

@Composable
private fun Field(session: StarCatcherSession, reducesMotion: Boolean, outfit: List<SkyAccessory>, cloud: Path) {
    val summary = session.accessibilitySummary
    val density = LocalDensity.current
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(session) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val unit = StarProjection(size.width.toFloat(), size.height.toFloat()).unit
                    do {
                        val change = awaitPointerEventChange(down.id) ?: break
                        session.drag((change.position.x - down.position.x) / unit.toDouble(), -(change.position.y - down.position.y) / unit.toDouble())
                        change.consume()
                    } while (change.pressed)
                    session.endDrag()
                }
            }
            .semantics {
                contentDescription = "Oyun alanı. $summary. Sağa ya da sola uçmak ve yükselmek ya da alçalmak için eylemleri kullan."
                customActions = listOf(
                    CustomAccessibilityAction("Sola git") { session.nudge(-1, 0); true },
                    CustomAccessibilityAction("Sağa git") { session.nudge(1, 0); true },
                    CustomAccessibilityAction("Yukarı çık") { session.nudge(0, 1); true },
                    CustomAccessibilityAction("Aşağı in") { session.nudge(0, -1); true },
                )
            },
    ) {
        session.clockNow // read, so every frame is drawn
        drawField(session, reducesMotion, outfit, cloud)
    }
}

private suspend fun AwaitPointerEventScope.awaitPointerEventChange(id: PointerId) =
    awaitPointerEvent().changes.firstOrNull { it.id == id }

/** Where things are on screen: one unit of the sky is half its width (less on a wide screen). */
private class StarProjection(val width: Float, val height: Float) {
    val unit: Float = min(width * 0.48f, height * 0.27f)
    private val centerX = width / 2
    private val baseY = height * 0.82f
    fun point(x: Double, y: Double) = Offset(centerX + x.toFloat() * unit, baseY - y.toFloat() * unit)
    fun length(units: Double): Float = units.toFloat() * unit
}

private fun DrawScope.drawField(session: StarCatcherSession, reducesMotion: Boolean, outfit: List<SkyAccessory>, cloud: Path) {
    val engine = session.engine
    val time = session.clockNow
    val p = StarProjection(size.width, size.height)
    drawSky(time, reducesMotion)
    drawScenery(engine.elapsed, reducesMotion)
    drawWind(engine, time, reducesMotion)
    engine.visiblePickups.forEach { drawPickup(it, p) }
    engine.visibleHazards.forEach { drawHazard(it, p, time, reducesMotion) }
    if (session.isHitFlashing && !reducesMotion) drawRect(Color(1f, 0.6f, 0.7f, 0.16f))
    drawPlayer(session, engine, p, reducesMotion, outfit, cloud)
}

private fun DrawScope.drawPlayer(
    session: StarCatcherSession,
    engine: StarCatcherEngine,
    p: StarProjection,
    reducesMotion: Boolean,
    outfit: List<SkyAccessory>,
    cloud: Path,
) {
    val time = session.clockNow
    val spot = p.point(engine.playerX, engine.playerY)
    val size = p.length(0.56) // as wide as fits at the side limits
    val alpha = if (engine.isInvulnerable) (if (reducesMotion) 0.6f else (0.55 + 0.45 * abs(sin(time * 8))).toFloat()) else 1f
    // He leans into the way he is steering and stretches a little when climbing or diving.
    val lean = if (reducesMotion) 0.0 else ((engine.targetX - engine.playerX) * 3).coerceIn(-1.0, 1.0)
    val climb = if (reducesMotion) 0.0 else ((engine.targetY - engine.playerY) * 3).coerceIn(-1.0, 1.0)
    if (engine.isRainbowTime) {
        val colors = listOf(Color.Red, Color(1f, 0.58f, 0f), Color.Yellow, Color(0.2f, 0.78f, 0.35f), Color(0f, 0.48f, 1f), Color(0.69f, 0.32f, 0.87f), Color.Red)
        drawCircle(Brush.sweepGradient(colors, spot), radius = size * 0.55f, center = spot, style = Stroke(6f))
    }
    drawPofudukAt(
        center = spot, size = size,
        mood = if (engine.isDazed) CharacterMood.SURPRISED else session.mood,
        theme = WeatherTheme.SUNNY,
        time = if (reducesMotion) STILL_TIME else time,
        cloud = cloud, worn = outfit,
        rotation = (lean * 16).toFloat(),
        stretchX = (1 - abs(climb) * 0.04).toFloat(), stretchY = (1 + abs(climb) * 0.07).toFloat(),
        alpha = alpha,
    )
}

// Sky and scenery

private fun DrawScope.drawSky(time: Double, reducesMotion: Boolean) {
    drawRect(
        Brush.verticalGradient(listOf(Color(0.52f, 0.78f, 0.98f), Color(1f, 0.90f, 0.66f), Color(1f, 0.76f, 0.48f))),
    )
    val center = Offset(size.width * 0.82f, size.height * 0.20f)
    val radius = size.width * 0.11f
    val turn = if (reducesMotion) 0.0 else time * 0.15
    for (ray in 0 until 12) {
        val angle = turn + ray * PI / 6
        val across = (cos(angle) * radius).toFloat()
        val down = (sin(angle) * radius).toFloat()
        drawLine(
            Color(1f, 0.82f, 0.30f, 0.8f),
            Offset(center.x + across * 1.25f, center.y + down * 1.25f), Offset(center.x + across * 1.65f, center.y + down * 1.65f),
            strokeWidth = 5f, cap = StrokeCap.Round,
        )
    }
    drawCircle(Brush.radialGradient(listOf(Color(1f, 0.97f, 0.70f), Color(1f, 0.78f, 0.22f)), center, radius), radius, center)
}

/** Soft clouds and little flower islands drifting down behind everything, so the flight reads as forward. */
private fun DrawScope.drawScenery(elapsed: Double, reducesMotion: Boolean) {
    val flown = if (reducesMotion) 0f else elapsed.toFloat()
    val span = size.height + 200f
    fun drop(start: Float, speed: Float): Float = ((start * span + flown * speed) % span) - 100f
    for ((x, start, width) in listOf(Triple(0.18f, 0.10f, 0.30f), Triple(0.74f, 0.42f, 0.24f), Triple(0.34f, 0.68f, 0.20f), Triple(0.88f, 0.86f, 0.28f))) {
        puffs(Offset(size.width * x, drop(start, 22f)), size.width * width / 2, Color.White.copy(alpha = 0.45f))
    }
    for ((x, start) in listOf(0.07f to 0.30f, 0.94f to 0.74f)) {
        flowerIsland(Offset(size.width * x, drop(start, 34f)), size.width * 0.10f)
    }
}

private fun DrawScope.puffs(center: Offset, half: Float, color: Color) {
    val cloud = Path()
    for ((dx, dy, r) in listOf(Triple(-0.55f, 0.14f, 0.44f), Triple(0f, -0.12f, 0.60f), Triple(0.55f, 0.12f, 0.46f))) {
        val radius = half * r
        cloud.addOval(Rect(center.x + half * dx - radius, center.y + half * dy - radius, center.x + half * dx + radius, center.y + half * dy + radius))
    }
    drawPath(cloud, color)
}

private fun DrawScope.flowerIsland(center: Offset, half: Float) {
    val rock = Path().apply {
        moveTo(center.x - half, center.y)
        lineTo(center.x + half, center.y)
        quadraticTo(center.x, center.y + half * 3f, center.x - half, center.y)
    }
    drawPath(rock, Color(0.72f, 0.52f, 0.40f, 0.75f))
    drawOval(Color(0.46f, 0.74f, 0.40f), Offset(center.x - half, center.y - half * 0.22f), Size(half * 2, half * 0.44f))
    for (dx in listOf(-0.5f, 0.05f, 0.55f)) {
        val flower = Offset(center.x + half * dx, center.y - half * 0.38f)
        drawLine(Color(0.30f, 0.58f, 0.30f), Offset(flower.x, center.y - half * 0.05f), flower, 2f)
        for (petal in 0 until 5) {
            val angle = petal * 2 * PI / 5
            val r = half * 0.09f
            drawCircle(Color(1f, 0.56f, 0.62f), r, Offset(flower.x + (cos(angle) * r).toFloat(), flower.y + (sin(angle) * r).toFloat()))
        }
        drawCircle(Color(1f, 0.86f, 0.30f), half * 0.06f, flower)
    }
}

private fun DrawScope.drawWind(engine: StarCatcherEngine, time: Double, reducesMotion: Boolean) {
    val wind = engine.activeWind
    if (wind == 0.0) return
    val direction = if (wind > 0) 1f else -1f
    for (index in 0 until 9) {
        val row = size.height * (0.16f + 0.08f * index)
        val travel = if (reducesMotion) 0.5 else (time * 0.6 + index * 0.37) % 1.0
        val progress = if (direction > 0) travel.toFloat() else (1 - travel).toFloat()
        val x = size.width * (progress * 1.2f - 0.1f)
        val streak = Path().apply {
            moveTo(x, row); lineTo(x + direction * 46, row); lineTo(x + direction * 38, row - 5)
            moveTo(x + direction * 46, row); lineTo(x + direction * 38, row + 5)
        }
        drawPath(streak, Color.White.copy(alpha = 0.85f), style = Stroke(3f, cap = StrokeCap.Round))
    }
}

// Pickups

private fun DrawScope.drawPickup(pickup: StarPickupView, p: StarProjection) {
    val center = p.point(pickup.x, pickup.y)
    val size = p.length(StarPickup.RADIUS * 2.4)
    when (pickup.kind) {
        StarPickupKind.STAR -> {
            val outline = starPath(center.x, center.y, size * 0.62f)
            drawPath(outline, Color(0.55f, 0.28f, 0.05f), style = Stroke(size * 0.12f, join = StrokeJoin.Round))
            drawPath(outline, Color(1f, 0.84f, 0.14f))
        }
        StarPickupKind.SUN -> sunSymbol(center, size * 1.15f)
        StarPickupKind.RAINBOW -> rainbowPickup(center, size * 0.75f)
    }
}

private fun DrawScope.sunSymbol(center: Offset, size: Float) {
    val body = size * 0.28f
    for (ray in 0 until 8) {
        val angle = ray * PI / 4
        val from = Offset(center.x + (cos(angle) * size * 0.36f).toFloat(), center.y + (sin(angle) * size * 0.36f).toFloat())
        val to = Offset(center.x + (cos(angle) * size * 0.56f).toFloat(), center.y + (sin(angle) * size * 0.56f).toFloat())
        drawLine(Color(0.55f, 0.28f, 0.05f), from, to, size * 0.17f, StrokeCap.Round)
        drawLine(Color(1f, 0.50f, 0.10f), from, to, size * 0.09f, StrokeCap.Round)
    }
    drawCircle(Color(0.55f, 0.28f, 0.05f), body * 1.12f, center)
    drawCircle(Color(1f, 0.50f, 0.10f), body, center)
}

/** Arches of colour with "×2" under them: told apart by shape and text, not only by colour. */
private fun DrawScope.rainbowPickup(center: Offset, radius: Float) {
    val foot = Offset(center.x, center.y + radius * 0.35f)
    val colors = listOf(Color.Red, Color(1f, 0.58f, 0f), Color.Yellow, Color(0.2f, 0.78f, 0.35f), Color(0f, 0.48f, 1f))
    val band = radius * 0.14f
    fun arch(r: Float) = Path().apply {
        arcTo(Rect(foot.x - r, foot.y - r, foot.x + r, foot.y + r), 180f, 180f, forceMoveTo = true)
    }
    drawPath(arch(radius - band * 2), Color.White, style = Stroke(band * 5 + 4))
    colors.forEachIndexed { index, color -> drawPath(arch(radius - index * band), color, style = Stroke(band)) }
    drawPath(arch(radius + band * 0.5f + 2), Ink, style = Stroke(1.5f))
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Ink.toArgb()
        textSize = radius * 0.6f
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    drawContext.canvas.nativeCanvas.drawText("×2", foot.x, foot.y + radius * 0.3f + radius * 0.2f, paint)
}

// Hazards

private fun DrawScope.drawHazard(hazard: StarHazardView, p: StarProjection, time: Double, reducesMotion: Boolean) {
    val center = p.point(hazard.x, hazard.y)
    val half = p.length(hazard.radius)
    when (hazard.kind) {
        StarHazardKind.STORM_CLOUD -> stormCloud(center, half)
        StarHazardKind.BALLOON -> balloon(center, half)
        StarHazardKind.KITE -> kite(center, half, hazard.id, time, reducesMotion)
    }
}

private fun DrawScope.stormCloud(center: Offset, half: Float) {
    puffs(center, half * 1.08f, Ink)
    puffs(center, half, Color(0.45f, 0.42f, 0.62f))
    // A grumpy little face.
    val eye = max(2.5f, half * 0.08f)
    for (side in listOf(-1f, 1f)) {
        drawOval(Color.White, Offset(center.x + side * half * 0.28f - eye, center.y - eye * 1.6f), Size(eye * 2, eye * 2.4f))
        drawLine(
            Color.White, Offset(center.x + side * half * 0.46f, center.y - half * 0.34f), Offset(center.x + side * half * 0.14f, center.y - half * 0.20f),
            strokeWidth = max(2f, half * 0.06f), cap = StrokeCap.Round,
        )
    }
    val mouth = Path().apply {
        moveTo(center.x - half * 0.18f, center.y + half * 0.30f)
        quadraticTo(center.x, center.y + half * 0.14f, center.x + half * 0.18f, center.y + half * 0.30f)
    }
    drawPath(mouth, Color.White, style = Stroke(max(2f, half * 0.06f), cap = StrokeCap.Round))
}

private fun DrawScope.balloon(center: Offset, half: Float) {
    val red = Color(0.94f, 0.30f, 0.36f)
    val topLeft = Offset(center.x - half, center.y - half * 1.25f)
    val envelope = Size(half * 2, half * 1.9f)
    drawOval(red, topLeft, envelope)
    for (width in listOf(1.2f, 0.5f)) {
        drawOval(if (width > 1) Color.White else red, Offset(center.x - half * width / 2, topLeft.y), Size(half * width, envelope.height))
    }
    drawOval(Ink, topLeft, envelope, style = Stroke(max(2f, half * 0.09f)))
    val basket = Rect(center.x - half * 0.28f, center.y + half * 0.88f, center.x + half * 0.28f, center.y + half * 1.28f)
    for (side in listOf(-1f, 1f)) {
        drawLine(Ink, Offset(center.x + side * half * 0.45f, topLeft.y + envelope.height - half * 0.18f), Offset(center.x + side * half * 0.24f, basket.top), 2f)
    }
    drawRoundRect(Color(0.62f, 0.42f, 0.24f), basket.topLeft, basket.size, CornerRadius(half * 0.08f))
    drawRoundRect(Ink, basket.topLeft, basket.size, CornerRadius(half * 0.08f), style = Stroke(2f))
}

private fun DrawScope.kite(center: Offset, half: Float, id: Int, time: Double, reducesMotion: Boolean) {
    val top = Offset(center.x, center.y - half * 1.25f)
    val right = Offset(center.x + half, center.y - half * 0.2f)
    val bottom = Offset(center.x, center.y + half)
    val left = Offset(center.x - half, center.y - half * 0.2f)
    val body = Path().apply { moveTo(top.x, top.y); lineTo(right.x, right.y); lineTo(bottom.x, bottom.y); lineTo(left.x, left.y); close() }
    drawPath(body, Color(0.20f, 0.66f, 0.62f))
    val upper = Path().apply { moveTo(top.x, top.y); lineTo(right.x, right.y); lineTo(left.x, left.y); close() }
    drawPath(upper, Color(0.60f, 0.36f, 0.80f))
    drawPath(body, Ink, style = Stroke(max(2f, half * 0.12f), join = StrokeJoin.Round))
    drawLine(Ink, top, bottom, 1.5f)
    drawLine(Ink, left, right, 1.5f)
    // The tail, waving.
    val wave = if (reducesMotion) 0f else (sin(time * 6 + id) * half * 0.35).toFloat()
    val tail = Path().apply {
        moveTo(bottom.x, bottom.y)
        cubicTo(bottom.x + half * 0.5f + wave, bottom.y + half * 0.4f, bottom.x - half * 0.5f + wave, bottom.y + half * 0.9f, bottom.x, bottom.y + half * 1.4f)
    }
    drawPath(tail, Ink, style = Stroke(2f))
}

// The bar, the caption and the buttons

/** Above the sky: pause, time (not in Rahat Keşif), lives, the collected stars and sun sparks, the wind, the rainbow. */
@Composable
private fun Hud(session: StarCatcherSession) {
    val hud = session.hud
    SkyArcadeHud(
        canPause = session.stage == SkyRoundStage.PLAYING || session.stage == SkyRoundStage.COUNTDOWN,
        onPause = { session.pause() },
        showsTime = session.showsTime, secondsLeft = hud.secondsLeft,
        hasLives = session.hasLives, maxLives = session.maxLives, lives = hud.lives,
        stars = hud.stars, suns = hud.suns, sunWord = "güneş parçacığı",
        progress = hud.progress, wind = hud.wind, rainbow = hud.rainbow,
    )
}

/** At the top: Pofuduk flies low, so words down there would cover him. */
@Composable
private fun Caption(session: StarCatcherSession) = SkyCaptionBand(session.world.audio, session.stage)

@Composable
private fun Controls(session: StarCatcherSession) {
    val playing = session.isPlaying
    Row(
        Modifier.fillMaxWidth().then(if (playing) Modifier else Modifier.background(Color.Transparent)),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val alpha = if (playing) 1f else 0.5f
        val modifier = Modifier.weight(1f).alpha(alpha)
        SkyArrowButton(180f, "Sola git", playing, modifier) { session.nudge(-1, 0) }
        SkyArrowButton(-90f, "Yukarı çık", playing, modifier) { session.nudge(0, 1) }
        SkyArrowButton(90f, "Aşağı in", playing, modifier) { session.nudge(0, -1) }
        SkyArrowButton(0f, "Sağa git", playing, modifier) { session.nudge(1, 0) }
    }
}

// Cards

@Composable
private fun Overlay(session: StarCatcherSession, onExit: () -> Unit) {
    when (session.stage) {
        SkyRoundStage.INTRO -> Box(Modifier.fillMaxSize(), Alignment.Center) { IntroCard(session, onExit) }
        SkyRoundStage.COUNTDOWN -> session.countdownLabel?.let { SkyCountdown(it, onLightSky = true) }
        SkyRoundStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { SkyPauseCard({ session.resume() }, onExit) }
        SkyRoundStage.FINISHED -> if (session.result != null) Box(Modifier.fillMaxSize(), Alignment.Center) { ResultCard(session, onExit) }
        SkyRoundStage.PLAYING -> Unit
    }
}

/** The rules before the flight: how to steer, what to collect, what to stay away from. */
@Composable
private fun IntroCard(session: StarCatcherSession, onExit: () -> Unit) {
    SkyCard {
        SkyTitle(SkyGame.STAR_CATCHER.title)
        SkyCaptionText("Mod: ${session.difficulty.title}")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkyWorldTexts.starRules.forEach { SkyRule(it) }
            if (!session.difficulty.canLoseLives) SkyRule("Bu modda can kaybetmezsin; acele etme.") { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
            if (session.guidesByVoice) SkyRule(SkyWorldTexts.GUIDE_RULE)
            SkyScoreGoal.goal(SkyGame.STAR_CATCHER, session.difficulty)?.let { goal ->
                SkyRule(SkyWorldTexts.goalRule(goal)) { glyphTarget(Color(0.36f, 0.32f, 0.82f)) }
            }
        }
        AdventureButton("Başla", Modifier.fillMaxWidth()) { session.begin() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** The end of a flight: what Pofuduk says, the numbers, anything new that was earned, one small fact about the sun. */
@Composable
private fun ResultCard(session: StarCatcherSession, onExit: () -> Unit) {
    val result = session.result
    val audio = session.world.audio
    SkyCard {
        SkyTitle(if (result?.completed == true) "Uçuş tamam!" else "Güzel deneme!")
        AdventureSpokenText(session.resultLines, audio.track, 16.sp)
        SkyBody("Puan: ${result?.score ?: 0}", bold = true)
        SkyBody("Topladığın: ${session.hud.stars} yıldız, ${session.hud.suns} güneş parçacığı")
        session.reward?.let { SkyRewardLines(it, maxOf(session.bestBefore, result?.score ?: 0), result) }
        SkyInfoCardBox(session.infoCard)
        AdventureButton(SkyWorldTexts.PLAY_AGAIN, Modifier.fillMaxWidth()) { session.restart() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}
