package com.pofuduk.app.skyworld

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.app.ui.theme.LightPalette
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.WaterCycleEngine
import com.pofuduk.core.skyworld.WaterPhase
import com.pofuduk.core.skyworld.WaterSpot
import com.pofuduk.core.skyworld.WaterStage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val LandColor = Color(0.42f, 0.72f, 0.40f)
private val MountainColor = Color(0.30f, 0.52f, 0.45f)
private val WaterBlue = Color(0.32f, 0.62f, 0.93f)
private val DropBlue = Color(0.25f, 0.55f, 0.92f)
private const val STILL_TIME = 1.0

private fun WaterStage.skyColors(): List<Color> = when (this) {
    WaterStage.EVAPORATION, WaterStage.GROUND -> listOf(Color(0.55f, 0.80f, 0.98f), Color(0.86f, 0.95f, 0.90f))
    WaterStage.RISING -> listOf(Color(0.48f, 0.72f, 0.96f), Color(0.80f, 0.92f, 0.98f))
    WaterStage.CONDENSATION, WaterStage.CLOUD -> listOf(Color(0.36f, 0.55f, 0.86f), Color(0.68f, 0.83f, 0.97f))
    WaterStage.RAIN -> listOf(Color(0.48f, 0.56f, 0.72f), Color(0.72f, 0.80f, 0.88f))
}

private fun groundColor(stage: WaterStage, phase: WaterPhase): Color {
    if (phase == WaterPhase.ORDERING || phase == WaterPhase.FINISHED) return LandColor
    return when (stage) {
        WaterStage.EVAPORATION, WaterStage.RISING, WaterStage.GROUND -> LandColor
        else -> MountainColor
    }
}

/**
 * The Yağmur Ormanı game screen: the step's picture with Pofuduk and the pieces, the bar above, and below it the
 * question, the task or the explanation. Every piece can be dragged or just tapped (or its destination tapped), and with
 * the sound off everything Pofuduk says is on screen.
 */
@Composable
fun WaterCycleGame(session: WaterCycleSession, feedback: AdventureFeedback, onExit: () -> Unit) {
    val world = session.world
    val reducesMotion = rememberReduceMotion() || world.progress.reducesCameraMotion
    SkyFrameLoop { session.step(it) }
    AnnounceCaptions(world.audio)
    session.revision // read, so every change of the journey is drawn
    val engine = session.engine
    SkyGameFrame(session, feedback, onExit) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(engine.stage.skyColors()))) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Hud(session) }
                Picture(session, reducesMotion, Modifier.weight(1f))
                if (session.stage == SkyRoundStage.PLAYING) {
                    Box(Modifier.fillMaxWidth().background(groundColor(engine.stage, engine.phase)).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Panel(session)
                    }
                }
            }
            Overlay(session, onExit)
        }
    }
}

// Picture

@Composable
private fun Picture(session: WaterCycleSession, reducesMotion: Boolean, modifier: Modifier) {
    session.revision // read, so every change of the journey is drawn here too
    val engine = session.engine
    val cloud = remember { cloudBodyPath() }
    val outfit = session.world.outfitFor(SkyGame.WATER_CYCLE)
    var size by remember { mutableStateOf(Size.Zero) }
    Box(modifier.fillMaxWidth().onSizeChanged { size = Size(it.width.toFloat(), it.height.toFloat()) }) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            session.clockNow // read, so every frame is drawn
            val time = if (reducesMotion) 0.0 else session.clockNow
            drawScene(engine.stage, engine.phase, engine.doneMoves.size, time)
            val side = min(96.dp.toPx(), this.size.height * 0.34f)
            drawPofudukAt(
                center = Offset(side / 2 + 8.dp.toPx(), this.size.height - side / 2), size = side,
                mood = session.shownMood, theme = WeatherTheme.RAINY,
                time = if (reducesMotion) STILL_TIME else session.clockNow, cloud = cloud, worn = outfit,
            )
        }
        if (engine.phase == WaterPhase.ACTION && session.stage == SkyRoundStage.PLAYING && size.width > 0f) {
            Places(session, size)
            Pieces(session, size)
        }
    }
}

/** Where the pieces go. At the last step each place is a button of its own. */
@Composable
private fun Places(session: WaterCycleSession, size: Size) {
    session.revision // read, so every change of the journey is drawn here too
    val engine = session.engine
    val density = LocalDensity.current
    val palette = LocalPalette.current
    fun spot(s: WaterSpot) = Offset(s.x.toFloat() * size.width, s.y.toFloat() * size.height)
    if (engine.stage == WaterStage.GROUND) {
        val names = listOf("Dere", "Göl", "Toprak")
        for (move in engine.openMoves) {
            val at = spot(move.to)
            val w = with(density) { 68.dp.toPx() }
            val h = with(density) { 60.dp.toPx() }
            Column(
                Modifier
                    .offset { IntOffset((at.x - w / 2).toInt(), (at.y - h / 2).toInt()) }
                    .size(68.dp, 60.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surfaceStrong)
                    .border(BorderStroke(3.dp, palette.accent), RoundedCornerShape(16.dp))
                    .semantics { contentDescription = move.label; role = Role.Button; onClick { session.perform(move.id); true } }
                    .clickable { session.perform(move.id) },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(names[move.id % 3], color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
    } else {
        val move = engine.openMoves.firstOrNull() ?: return
        val at = spot(move.to)
        val d = with(density) { 72.dp.toPx() }
        Box(
            Modifier
                .offset { IntOffset((at.x - d / 2).toInt(), (at.y - d / 2).toInt()) }
                .size(72.dp)
                .clearAndSetSemantics { } // the pieces are the buttons
                .clickable { session.perform(move.id) }
                .drawBehind {
                    drawCircle(
                        Color.White, radius = this.size.minDimension / 2 - 2.dp.toPx(),
                        style = Stroke(4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
                    )
                },
        )
    }
}

/** The pieces to carry: dragged (or tapped) to the ring. The last step has one drop with several places to go. */
@Composable
private fun Pieces(session: WaterCycleSession, size: Size) {
    session.revision // read, so every change of the journey is drawn here too
    val engine = session.engine
    val isLast = engine.stage == WaterStage.GROUND
    val moves = if (isLast) engine.openMoves.take(1) else engine.openMoves
    val half = with(LocalDensity.current) { 28.dp.toPx() }
    for (move in moves) {
        var drag by remember(move.id, engine.stageIndex) { mutableStateOf(Offset.Zero) }
        val from = Offset(move.from.x.toFloat() * size.width, move.from.y.toFloat() * size.height)
        Box(
            Modifier
                .offset { IntOffset((from.x - half + drag.x).toInt(), (from.y - half + drag.y).toInt()) }
                .size(56.dp)
                .semantics {
                    contentDescription = if (isLast) "Su damlamız" else move.label
                    if (!isLast) {
                        role = Role.Button
                        onClick { session.perform(move.id); true }
                    }
                }
                .pointerInput(move.id, engine.stageIndex, size) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var moved = Offset.Zero
                        while (true) {
                            val change = awaitPointerEventChangeFor(down.id) ?: break
                            // The pointer position is in the piece's own space, which moves with it: the drag is kept
                            // from where the finger came down, in the screen's frame.
                            moved = change.position - down.position + drag
                            change.consume()
                            if (!change.pressed) break
                            drag = moved
                        }
                        drag = Offset.Zero
                        if (hypot(moved.x, moved.y) < 12.dp.toPx()) {
                            if (!isLast) session.perform(move.id) // a tap
                        } else {
                            val spot = WaterSpot((from.x + moved.x) / size.width.toDouble(), (from.y + moved.y) / size.height.toDouble())
                            session.release(move.id, spot, size.width.toDouble(), size.height.toDouble())
                        }
                    }
                },
        ) {
            WaterPiece(engine.stage)
        }
    }
}

internal suspend fun AwaitPointerEventScope.awaitPointerEventChangeFor(id: PointerId) =
    awaitPointerEvent().changes.firstOrNull { it.id == id }

/** A piece to carry. Each kind has its own shape, so it is not told by colour alone. */
@Composable
private fun WaterPiece(stage: WaterStage) {
    val accent = LocalPalette.current.accent
    Canvas(Modifier.size(56.dp)) {
        val c = center
        val u = 1.dp.toPx()
        val r = size.minDimension / 2
        drawCircle(Color.Black.copy(alpha = 0.12f), r, c + Offset(0f, 2 * u))
        drawCircle(Color.White.copy(alpha = 0.92f), r, c)
        when (stage) {
            WaterStage.EVAPORATION -> {
                val orange = Color(0.76f, 0.38f, 0f)
                drawCircle(orange, r - 1.5f * u, c, style = Stroke(3 * u))
                drawCircle(orange, 7 * u, c)
                for (ray in 0 until 8) {
                    val a = ray * PI / 4
                    val from = c + Offset((cos(a) * 11 * u).toFloat(), (sin(a) * 11 * u).toFloat())
                    val to = c + Offset((cos(a) * 16 * u).toFloat(), (sin(a) * 16 * u).toFloat())
                    drawLine(orange, from, to, 3 * u, StrokeCap.Round)
                }
            }
            WaterStage.RISING, WaterStage.CONDENSATION -> {
                // Vapour cannot be seen; the broken outline says it is only drawn so it can be carried.
                drawCircle(accent, r - 1.5f * u, c, style = Stroke(3 * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * u, 4 * u))))
                drawPath(waterDrop(c, 24 * u), accent, style = Stroke(2.5f * u))
            }
            WaterStage.CLOUD, WaterStage.RAIN -> {
                drawCircle(Color(0.20f, 0.48f, 0.86f), r - 1.5f * u, c, style = Stroke(3 * u))
                drawPath(waterDrop(c, 26 * u), DropBlue)
            }
            WaterStage.GROUND -> {
                drawCircle(Color(0.20f, 0.48f, 0.86f), r - 1.5f * u, c, style = Stroke(3 * u))
                drawPath(waterDrop(c, 38 * u), DropBlue)
                drawCircle(Color.White, 3 * u, c + Offset(-6 * u, 6 * u))
                drawCircle(Color.White, 3 * u, c + Offset(6 * u, 6 * u))
            }
        }
    }
}

/** A drop, `width` tall, with its tip up; [center] is its middle. */
private fun waterDrop(center: Offset, width: Float): Path {
    val top = Offset(center.x, center.y - width * 0.5f)
    val round = Offset(center.x, center.y + width * 0.12f)
    val r = width * 0.32f
    return Path().apply {
        moveTo(top.x, top.y)
        quadraticTo(center.x + r * 1.2f, center.y - width * 0.15f, round.x + r, round.y)
        arcTo(Rect(round.x - r, round.y - r, round.x + r, round.y + r), 0f, 180f, false)
        quadraticTo(center.x - r * 1.2f, center.y - width * 0.15f, top.x, top.y)
        close()
    }
}

// Scene

private fun DrawScope.drawScene(stage: WaterStage, phase: WaterPhase, done: Int, time: Double) {
    if (phase == WaterPhase.ORDERING || phase == WaterPhase.FINISHED) {
        wholeCycle()
        return
    }
    val isDone = phase == WaterPhase.EXPLANATION
    when (stage) {
        WaterStage.EVAPORATION -> evaporation(done, time)
        WaterStage.RISING -> rising(stage, done, time)
        WaterStage.CONDENSATION -> condensation(stage, done)
        WaterStage.CLOUD -> cloudForming(stage, done)
        WaterStage.RAIN -> raining(stage, done, isDone, time)
        WaterStage.GROUND -> ground(isDone, time)
    }
}

private fun DrawScope.evaporation(done: Int, time: Double) {
    val w = size.width
    val h = size.height
    sun(Offset(w * 0.84f, w * 0.11f + 4f), w * 0.11f)
    land()
    val shrink = 1 - min(done, 3) * 0.14f
    water(Offset(w * 0.55f, h * 0.86f), w * 0.44f * shrink, h * 0.13f * shrink)
    // Rising warmth over the puddle, one wisp for each ray.
    for (index in 0 until min(done, 3)) wisp(Offset(w * (0.42f + 0.13f * index), h * 0.68f), h * 0.16f, index.toDouble(), time)
}

private fun DrawScope.rising(stage: WaterStage, done: Int, time: Double) {
    val w = size.width
    val h = size.height
    land()
    water(Offset(w * 0.5f, h * 0.93f), w * 0.34f, h * 0.08f)
    stage.action.moves.forEachIndexed { index, move ->
        val center = Offset(w * move.to.x.toFloat(), h * move.to.y.toFloat())
        val radius = w * 0.085f
        drawCircle(Color.White.copy(alpha = if (index < done) 0.75f else 0.35f), radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(2.dp.toPx()))
        wisp(Offset(center.x, center.y + radius * 0.7f), radius * 1.4f, index.toDouble(), time)
    }
}

private fun DrawScope.condensation(stage: WaterStage, done: Int) {
    val w = size.width
    val h = size.height
    mountains()
    val spot = stage.action.moves[0].to
    val center = Offset(w * spot.x.toFloat(), h * spot.y.toFloat())
    val u = 1.dp.toPx()
    // The droplet grows around the grain as the vapour arrives.
    if (done > 0) {
        val radius = w * (0.02f + 0.018f * done)
        drawCircle(Color(0.45f, 0.72f, 0.96f, 0.85f), radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(2 * u))
    }
    for ((dx, dy) in listOf(-4f to 2f, 5f to -3f, 1f to 6f, -1f to -5f)) {
        drawCircle(Color(0.45f, 0.33f, 0.22f), 3 * u, Offset(center.x + dx * u, center.y + dy * u))
    }
    drawLabel("toz", center.x, center.y + w * 0.12f, 13.sp.toPx(), LightPalette.ink)
}

private fun DrawScope.cloudForming(stage: WaterStage, done: Int) {
    val w = size.width
    val h = size.height
    mountains()
    val spot = stage.action.moves[0].to
    val grown = done.toFloat() / stage.action.required
    cloud(Offset(w * spot.x.toFloat(), h * spot.y.toFloat()), w * (0.28f + 0.3f * grown), 0.35f + 0.65f * grown)
}

private fun DrawScope.raining(stage: WaterStage, done: Int, isDone: Boolean, time: Double) {
    val w = size.width
    val h = size.height
    mountains()
    cloud(Offset(w * 0.5f, max(h * 0.3f, w * 0.24f)), w * 0.7f, 0.95f)
    val spot = stage.action.moves[0].to
    val center = Offset(w * spot.x.toFloat(), h * spot.y.toFloat())
    drop(Offset(center.x, center.y + if (isDone) h * 0.16f else 0f), w * (0.08f + 0.018f * done))
    if (isDone) rainStreaks(time)
}

private fun DrawScope.ground(isDone: Boolean, time: Double) {
    val w = size.width
    val h = size.height
    val u = 1.dp.toPx()
    cloud(Offset(w * 0.52f, w * 0.17f), w * 0.5f, 0.95f)
    // High enough to carry the river, the lake and the soil; the usual plants would peek out from under them.
    land(crest = 0.48f, withPlants = false)
    plants(Offset(w * 0.54f, h * 0.67f), 36 * u)
    // River, lake and soil with plants, where the three places are.
    val river = Path().apply {
        moveTo(w * -0.06f, h * 0.58f) // comes in from off screen
        cubicTo(w * 0.4f, h * 0.58f, w * 0.02f, h * 0.82f, w * 0.4f, h * 0.87f) // into the lake
    }
    drawPath(river, WaterBlue, style = Stroke(w * 0.09f, cap = StrokeCap.Round))
    water(Offset(w * 0.52f, h * 0.86f), w * 0.36f, h * 0.2f)
    drawOval(Color(0.6f, 0.45f, 0.3f), Offset(w * 0.68f, h * 0.62f), Size(w * 0.34f, h * 0.2f))
    plants(Offset(w * 0.93f, h * 0.66f), h * 0.16f)
    if (isDone) wisp(Offset(w * 0.52f, h * 0.72f), h * 0.2f, 0.0, time)
}

/** Behind the last puzzle and the result: sun, cloud, rain, lake and a rainbow together. */
private fun DrawScope.wholeCycle() {
    val w = size.width
    val h = size.height
    val center = Offset(w * 0.5f, h * 0.95f)
    val colors = listOf(Color.Red, Color(1f, 0.58f, 0f), Color.Yellow, Color(0.2f, 0.78f, 0.35f), Color(0f, 0.48f, 1f), Color(0.69f, 0.32f, 0.87f))
    val band = 7.dp.toPx()
    colors.forEachIndexed { index, color ->
        val r = w * 0.42f - index * band
        drawArc(color.copy(alpha = 0.8f), 180f, 180f, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(band))
    }
    sun(Offset(w * 0.84f, h * 0.16f), w * 0.09f)
    cloud(Offset(w * 0.3f, h * 0.22f), w * 0.42f, 1f)
    land()
    water(Offset(w * 0.55f, h * 0.9f), w * 0.42f, h * 0.12f)
}

// Pieces of the picture

private fun DrawScope.sun(center: Offset, radius: Float) {
    drawCircle(
        Brush.radialGradient(listOf(Color(1f, 0.95f, 0.6f), Color(1f, 0.74f, 0.2f)), center = center, radius = radius),
        radius, center,
    )
}

private fun DrawScope.land(crest: Float = 0.78f, withPlants: Boolean = true) {
    val w = size.width
    val h = size.height
    val hill = Path().apply {
        moveTo(0f, h * (crest + 0.06f))
        quadraticTo(w * 0.5f, h * (crest - 0.06f), w, h * (crest + 0.04f))
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    drawPath(hill, LandColor)
    if (!withPlants) return
    for (x in listOf(0.08f, 0.3f, 0.8f, 0.94f)) plants(Offset(w * x, h * 0.84f), min(h * 0.09f, 44.dp.toPx()))
}

private fun DrawScope.plants(base: Offset, height: Float) {
    for (lean in listOf(-0.5f, 0f, 0.5f)) {
        val leaf = Path().apply {
            moveTo(base.x, base.y)
            quadraticTo(base.x + height * (lean * 0.7f - 0.3f), base.y - height * 0.7f, base.x + height * lean, base.y - height)
            quadraticTo(base.x + height * (lean * 0.4f + 0.3f), base.y - height * 0.4f, base.x, base.y)
        }
        drawPath(leaf, Color(0.18f, 0.5f, 0.26f))
    }
}

private fun DrawScope.water(center: Offset, width: Float, height: Float) {
    val topLeft = Offset(center.x - width / 2, center.y - height / 2)
    drawOval(WaterBlue, topLeft, Size(width, height))
    drawOval(
        Color.White.copy(alpha = 0.6f), Offset(topLeft.x + width * 0.18f, topLeft.y + height * 0.24f),
        Size(width * 0.64f, height * 0.52f), style = Stroke(2.dp.toPx()),
    )
}

private fun DrawScope.mountains() {
    val w = size.width
    val h = size.height
    val range = Path().apply {
        moveTo(0f, h)
        for ((x, y) in listOf(0.0f to 0.92f, 0.2f to 0.78f, 0.38f to 0.9f, 0.62f to 0.74f, 0.82f to 0.9f, 1.0f to 0.8f)) lineTo(w * x, h * y)
        lineTo(w, h)
        close()
    }
    drawPath(range, MountainColor)
}

private fun DrawScope.cloud(center: Offset, width: Float, opacity: Float) {
    val shape = Path()
    for ((dx, dy, r) in listOf(Triple(-0.3f, 0.04f, 0.18f), Triple(-0.08f, -0.08f, 0.24f), Triple(0.18f, -0.03f, 0.21f), Triple(0.34f, 0.06f, 0.15f), Triple(0f, 0.08f, 0.2f))) {
        val radius = width * r
        shape.addOval(Rect(center.x + width * dx - radius, center.y + width * dy - radius, center.x + width * dx + radius, center.y + width * dy + radius))
    }
    drawPath(shape, Color.White.copy(alpha = opacity))
}

private fun DrawScope.drop(center: Offset, width: Float) {
    val shape = Path().apply {
        moveTo(center.x, center.y - width)
        quadraticTo(center.x + width * 0.4f, center.y - width * 0.4f, center.x + width / 2, center.y + width * 0.2f)
        arcTo(Rect(center.x - width / 2, center.y + width * 0.2f - width / 2, center.x + width / 2, center.y + width * 0.2f + width / 2), 0f, 180f, false)
        quadraticTo(center.x - width * 0.4f, center.y - width * 0.4f, center.x, center.y - width)
        close()
    }
    drawPath(shape, DropBlue)
    drawPath(shape, Color.White, style = Stroke(2.dp.toPx()))
}

/** Soft wavy lines going up: warmth and vapour. */
private fun DrawScope.wisp(base: Offset, height: Float, shift: Double, time: Double) {
    val u = 1.dp.toPx()
    val path = Path().apply {
        moveTo(base.x, base.y)
        for (step in 1..6) {
            val part = step / 6.0
            lineTo(base.x + (sin(part * PI * 3 + time * 2 + shift) * 5 * u).toFloat(), base.y - height * part.toFloat())
        }
    }
    drawPath(path, Color.White.copy(alpha = 0.8f), style = Stroke(3 * u, cap = StrokeCap.Round))
}

private fun DrawScope.rainStreaks(time: Double) {
    val u = 1.dp.toPx()
    for (index in 0 until 14) {
        val x = size.width * (0.18f + 0.66f * ((index * 5) % 14) / 14f)
        val fall = ((time * 0.9 + index * 0.137) % 1.0).toFloat()
        val y = size.height * (0.4f + 0.45f * fall)
        drawLine(DropBlue, Offset(x, y), Offset(x - 3 * u, y + 14 * u), 3 * u, StrokeCap.Round)
    }
}

private fun DrawScope.drawLabel(text: String, x: Float, y: Float, textSize: Float, color: Color) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        this.textSize = textSize
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    drawContext.canvas.nativeCanvas.drawText(text, x, y, paint)
}

// The bar

/** Above the picture: pause, which step, lives, the question's time (Usta) and the way travelled. */
@Composable
private fun Hud(session: WaterCycleSession) {
    session.revision // read, so every change of the journey is drawn here too
    val palette = LocalPalette.current
    val engine = session.engine
    val count = WaterCycleEngine.STEP_COUNT
    // On an explanation the step just done still shows: stepsDone already counts it.
    val number = if (engine.phase == WaterPhase.EXPLANATION) engine.stepsDone else min(engine.stepsDone + 1, count)
    val title = if (engine.phase == WaterPhase.ORDERING) "Döngüyü sırala" else engine.stage.title
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SkyPauseButton(enabled = session.stage == SkyRoundStage.PLAYING) { session.pause() }
                SkyHudChip("Adım $number / $count: $title") {
                    Text("$number/$count · $title", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                SkyHudChip(if (session.hasLives) "Can: ${engine.lives ?: 0}" else "Can yok, rahat keşif") {
                    if (session.hasLives) {
                        repeat(session.maxLives) { index ->
                            SkyGlyph { glyphHeart(Color(0.82f, 0.16f, 0.34f), filled = index < (engine.lives ?: 0)) }
                        }
                    } else {
                        SkyGlyph { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
                        Text("Rahat", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                session.secondsLeft?.let { seconds ->
                    SkyHudChip("Kalan süre $seconds saniye") {
                        SkyGlyph { glyphTimer(palette.ink) }
                        SkyHudNumber("$seconds", 20)
                    }
                }
            }
            LinearProgressIndicator(
                progress = { engine.stepsDone.toFloat() / count },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "" },
                color = palette.accent,
                trackColor = Color.White.copy(alpha = 0.6f),
            )
        }
    }
}

// Panel and cards

/** Below the picture: the question and its options, the task, the explanation, or the four names to put in order. */
@Composable
private fun Panel(session: WaterCycleSession) {
    session.revision // read, so every change of the journey is drawn here too
    val palette = LocalPalette.current
    val engine = session.engine
    val audio = session.world.audio
    val density = LocalDensity.current
    // When this step appeared: the second tap of a double tap on "Devam" must not answer the next question.
    var shownAt by remember { mutableStateOf(System.nanoTime()) }
    remember(engine.phase, engine.stageIndex) { shownAt = System.nanoTime() }
    fun settled(action: () -> Unit) {
        if ((System.nanoTime() - shownAt) / 1_000_000 > 400) action()
    }

    @Composable
    fun spoken(text: String, size: Int, weight: FontWeight) {
        if (text in audio.captionLines) {
            AdventureSpokenText(audio.captionLines, audio.track, size.sp)
        } else {
            Text(text, color = palette.ink, fontSize = size.sp, fontWeight = weight, textAlign = TextAlign.Center)
        }
    }

    @Composable
    fun hint() {
        engine.hint?.let { text ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("💡", fontSize = 16.sp)
                Text(text, color = palette.ink, fontSize = 15.sp, textAlign = TextAlign.Center)
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .background(palette.surfaceStrong, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (engine.phase) {
            WaterPhase.QUESTION -> {
                spoken(engine.question.prompt, 17, FontWeight.SemiBold)
                hint()
                engine.options.forEach { option ->
                    val ruledOut = option.id in engine.ruledOut
                    WaterChoice(option.text, ruledOut, if (ruledOut) "${option.text}, yanlış cevap" else option.text) { settled { session.choose(option) } }
                }
            }
            WaterPhase.ACTION -> {
                spoken(engine.stage.instruction, 17, FontWeight.SemiBold)
                if (engine.action.required > 1) {
                    Text("${engine.doneMoves.size} / ${engine.action.required}", color = palette.ink, fontSize = 14.sp)
                }
            }
            WaterPhase.EXPLANATION -> {
                spoken(engine.stage.explanation, 16, FontWeight.Normal)
                AdventureButton("Devam", Modifier.fillMaxWidth()) { settled { session.next() } }
            }
            WaterPhase.ORDERING -> {
                spoken(SkyWorldTexts.WATER_ORDER_PROMPT, 17, FontWeight.SemiBold)
                hint()
                // Two beside each other; one to a row at the largest sizes, so no name is cut off.
                val perRow = if (density.fontScale >= 1.5f) 1 else 2
                engine.orderCards.chunked(perRow).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { step ->
                            val place = engine.placedSteps.indexOf(step).takeIf { it >= 0 }
                            val wrong = step in engine.wrongCards
                            val label = place?.let { "${step.title}, ${it + 1}. sırada" } ?: if (wrong) "${step.title}, yanlış" else step.title
                            WaterChoice(
                                text = step.title, ruledOut = wrong, description = label, enabled = place == null && !wrong,
                                prefix = place?.let { "${it + 1}" }, modifier = Modifier.weight(1f),
                            ) { settled { session.place(step) } }
                        }
                    }
                }
            }
            WaterPhase.FINISHED -> Unit
        }
    }
}

/** An option or a card. A tried wrong one stays, struck through with a cross: not told by colour alone. */
@Composable
private fun WaterChoice(
    text: String,
    ruledOut: Boolean,
    description: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = !ruledOut,
    prefix: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .border(BorderStroke(1.5.dp, if (enabled) palette.accent else palette.inkSecondary.copy(alpha = 0.4f)), shape)
            .semantics(mergeDescendants = true) { contentDescription = description; role = Role.Button }
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (prefix != null) Text("$prefix ", color = palette.accent, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        if (ruledOut) Text("✕ ", color = palette.inkSecondary, fontSize = 16.sp)
        Text(
            text, color = if (enabled) palette.ink else palette.inkSecondary, fontSize = 16.sp, textAlign = TextAlign.Center,
            textDecoration = if (ruledOut) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
private fun Overlay(session: WaterCycleSession, onExit: () -> Unit) {
    when (session.stage) {
        SkyRoundStage.INTRO -> Box(Modifier.fillMaxSize(), Alignment.Center) { IntroCard(session, onExit) }
        SkyRoundStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { SkyPauseCard({ session.resume() }, onExit) }
        SkyRoundStage.FINISHED -> if (session.result != null) Box(Modifier.fillMaxSize(), Alignment.Center) { ResultCard(session, onExit) }
        SkyRoundStage.COUNTDOWN, SkyRoundStage.PLAYING -> Unit
    }
}

/** The rules before the journey. */
@Composable
private fun IntroCard(session: WaterCycleSession, onExit: () -> Unit) {
    SkyCard {
        SkyTitle(SkyGame.WATER_CYCLE.title)
        SkyCaptionText("Mod: ${session.difficulty.title}")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkyWorldTexts.waterRules.forEach { SkyRule(it) }
            if (!session.difficulty.canLoseLives) SkyRule("Bu modda can kaybetmezsin; acele etme.") { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
            SkyScoreGoal.goal(SkyGame.WATER_CYCLE, session.difficulty)?.let { goal ->
                SkyRule(SkyWorldTexts.goalRule(goal)) { glyphTarget(Color(0.36f, 0.32f, 0.82f)) }
            }
        }
        AdventureButton("Başla", Modifier.fillMaxWidth()) { session.begin() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** The end of the journey: what Pofuduk says, the numbers, anything new that was earned, one small fact about water. */
@Composable
private fun ResultCard(session: WaterCycleSession, onExit: () -> Unit) {
    session.revision // read, so every change of the journey is drawn here too
    val result = session.result
    val audio = session.world.audio
    SkyCard {
        SkyTitle(if (result?.completed == true) "Döngü tamam!" else "Güzel deneme!")
        AdventureSpokenText(session.resultLines, audio.track, 16.sp)
        SkyBody("Puan: ${result?.score ?: 0}", bold = true)
        SkyBody("İlk denemede doğru: ${session.engine.firstTries} / ${WaterStage.entries.size}")
        session.reward?.let { SkyRewardLines(it, maxOf(session.bestBefore, result?.score ?: 0), result) }
        SkyInfoCardBox(session.infoCard)
        AdventureButton(SkyWorldTexts.PLAY_AGAIN, Modifier.fillMaxWidth()) { session.restart() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}
