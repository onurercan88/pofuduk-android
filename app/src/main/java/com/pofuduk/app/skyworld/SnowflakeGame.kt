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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.SnowArm
import com.pofuduk.core.skyworld.SnowBranch
import com.pofuduk.core.skyworld.SnowGeometry
import com.pofuduk.core.skyworld.SnowPhase
import com.pofuduk.core.skyworld.SnowPoint
import com.pofuduk.core.skyworld.SnowPolygon
import com.pofuduk.core.skyworld.SnowPose
import com.pofuduk.core.skyworld.SnowPuzzle
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val PlateColor = Color(0.11f, 0.21f, 0.38f)
private val IceColor = Color(0.92f, 0.97f, 1f)
private val IceEdge = Color(0.52f, 0.74f, 0.95f)
private val IceSide = Color(0.55f, 0.73f, 0.90f)
private val IceBack = Color(0.34f, 0.52f, 0.74f)
private const val STILL_TIME = 1.0

/**
 * The Karlı Dağlar game screen: the crystal on a deep blue plate with Pofuduk beside it, the bar above, and below it the
 * puzzle's buttons or what the finished crystal teaches. Everything can be done by tapping; arms can also be dragged up
 * to the crystal, rings turned with a finger and the finished crystal tipped and turned.
 */
@Composable
fun SnowflakeGame(session: SnowflakeSession, feedback: AdventureFeedback, onExit: () -> Unit) {
    val world = session.world
    val reducesMotion = rememberReduceMotion() || world.progress.reducesCameraMotion
    SkyFrameLoop { session.step(it) }
    AnnounceCaptions(world.audio)
    session.revision // read, so every change of the workshop is drawn
    SkyGameFrame(session, feedback, onExit) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "" }) {
                backdrop(if (reducesMotion) 0.0 else session.clockNow)
            }
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Hud(session) }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).alpha(if (session.stage == SkyRoundStage.INTRO || (session.stage == SkyRoundStage.FINISHED && session.result != null)) 0f else 1f)) {
                    CrystalPicture(session, reducesMotion)
                }
                if (session.stage == SkyRoundStage.PLAYING) {
                    Box(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) { Panel(session) }
                }
            }
            Overlay(session, onExit)
        }
    }
}

// Backdrop

/** Snowy mountains, pines and soft falling snow behind the workshop. */
private fun DrawScope.backdrop(time: Double) {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color(0.6f, 0.78f, 0.95f), Color(0.9f, 0.96f, 1f))))
    mountain(Offset(w * 0.2f, h * 0.5f), w * 0.9f, Color(0.55f, 0.68f, 0.86f))
    mountain(Offset(w * 0.82f, h * 0.44f), w, Color(0.45f, 0.6f, 0.82f))
    mountain(Offset(w * 0.5f, h * 0.62f), w * 0.8f, Color(0.66f, 0.78f, 0.92f))
    val hill = Path().apply {
        moveTo(0f, h * 0.71f)
        quadraticTo(w * 0.5f, h * 0.66f, w, h * 0.7f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }
    // Snow in shade, so the white panel still stands out on it.
    drawPath(hill, Color(0.84f, 0.91f, 0.99f))
    for ((x, height) in listOf(0.06f to 0.1f, 0.16f to 0.07f, 0.9f to 0.11f, 0.8f to 0.08f)) pine(Offset(w * x, h * 0.72f), h * height)
    for (index in 0 until 36) {
        val speed = 0.025 + 0.012 * (index % 4)
        val y = ((index * 29 % 36) / 36.0 + time * speed) % 1.0
        val x = (index * 17 % 36) / 36.0 + sin(time * 0.6 + index) * 0.012
        val radius = (1.5f + (index % 3)).dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.85f), radius, Offset((w * x).toFloat(), (h * y).toFloat()))
    }
}

private fun DrawScope.mountain(peak: Offset, width: Float, color: Color) {
    val base = size.height * 0.86f
    val half = width / 2
    drawPath(
        Path().apply {
            moveTo(peak.x - half, base)
            lineTo(peak.x, peak.y)
            lineTo(peak.x + half, base)
            close()
        },
        color,
    )
    // The snow cap, a quarter of the way down, with a ragged lower edge.
    val drop = (base - peak.y) * 0.25f
    val spread = half * 0.25f
    drawPath(
        Path().apply {
            moveTo(peak.x, peak.y)
            lineTo(peak.x + spread, peak.y + drop)
            lineTo(peak.x + spread * 0.45f, peak.y + drop * 0.72f)
            lineTo(peak.x, peak.y + drop * 1.1f)
            lineTo(peak.x - spread * 0.5f, peak.y + drop * 0.72f)
            lineTo(peak.x - spread, peak.y + drop)
            close()
        },
        Color.White,
    )
}

private fun DrawScope.pine(base: Offset, height: Float) {
    for (tier in 0 until 3) {
        val top = base.y - height * (0.55f + 0.22f * tier)
        val bottom = base.y - height * 0.22f * tier
        val half = height * (0.32f - 0.07f * tier)
        drawPath(
            Path().apply {
                moveTo(base.x, top)
                lineTo(base.x + half, bottom)
                lineTo(base.x - half, bottom)
                close()
            },
            Color(0.16f, 0.40f, 0.38f),
        )
    }
}

// Picture

private class Frame(val size: Size) {
    val centre = Offset(size.width / 2, size.height / 2)

    // Arms are 1 long, with the tip's plate reaching a little further.
    val scale = min(size.width, size.height) / 2 / 1.14f

    fun point(p: SnowPoint) = Offset(centre.x + p.x.toFloat() * scale, centre.y - p.y.toFloat() * scale)

    fun path(polygon: SnowPolygon): Path = pathOf(polygon.map { point(it) })
}

private fun pathOf(points: List<Offset>): Path = Path().apply {
    points.forEachIndexed { index, p -> if (index == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
    close()
}

/** What the plate shows. */
private sealed interface Picture {
    data class Whole(val arm: SnowArm) : Picture
    data class Missing(val arm: SnowArm, val at: Int) : Picture
    data class Rings(val arm: SnowArm, val turns: List<Int>) : Picture
    data class Broken(val arm: SnowArm, val survives: List<List<Boolean>>, val draft: List<SnowBranch?>) : Picture
    data object Hidden : Picture
    data class Solid(val arm: SnowArm, val pose: SnowPose) : Picture
}

private class Drag(val ring: Int, var angle: Double, var carried: Double = 0.0)

@Composable
private fun CrystalPicture(session: SnowflakeSession, reducesMotion: Boolean) {
    session.revision // read, so every change of the workshop is drawn here too
    val engine = session.engine
    val cloud = remember { cloudBodyPath() }
    val outfit = session.world.outfitFor(SkyGame.SNOWFLAKE_WORKSHOP)
    var tilting by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val sideDp = minOf(maxWidth, maxHeight)
        val side = with(density) { sideDp.toPx() }
        val figure = minOf(72.dp, sideDp * 0.24f)
        // A pause must not give extra time to look or to think, so the crystal is put away.
        val covered = session.stage == SkyRoundStage.PAUSED && (engine.phase == SnowPhase.LOOKING || engine.phase == SnowPhase.PUZZLE)
        val chosenPicture: Picture = when (engine.phase) {
            SnowPhase.LOOKING, SnowPhase.FINISHED -> Picture.Whole(engine.arm)
            SnowPhase.EXPLANATION -> {
                var pose = session.pose
                // A slow sway shows that the plate has a thickness.
                if (!reducesMotion && !tilting) pose = pose.turned(sin(session.clockNow * 0.8) * 8, 0.0)
                Picture.Solid(engine.arm, pose)
            }
            SnowPhase.PUZZLE -> when (engine.puzzle) {
                SnowPuzzle.MISSING_ARM -> Picture.Missing(engine.arm, engine.missingArm)
                SnowPuzzle.RINGS -> Picture.Rings(engine.arm, engine.turns)
                SnowPuzzle.SYMMETRY -> Picture.Broken(engine.arm, engine.survives, engine.draft)
                SnowPuzzle.MEMORY -> Picture.Hidden
            }
        }
        val picture = if (covered) Picture.Hidden else chosenPicture
        val whole = "Altı kollu kar kristali. Her kolda ${engine.arm.summary}."
        val description = when {
            covered -> "Kristal saklandı."
            engine.phase == SnowPhase.LOOKING || engine.phase == SnowPhase.FINISHED -> whole
            engine.phase == SnowPhase.EXPLANATION -> "Biten kristal. $whole"
            else -> when (engine.puzzle) {
                SnowPuzzle.MISSING_ARM -> "Bir kolu eksik kristal. Diğer kollarda ${engine.arm.summary}."
                SnowPuzzle.RINGS -> "Halkaları kaymış kristal."
                SnowPuzzle.SYMMETRY -> "Kırık kristal. ${engine.brokenSummary}"
                SnowPuzzle.MEMORY -> "Kristal saklandı."
            }
        }
        val turningRings = !covered && engine.phase == SnowPhase.PUZZLE && engine.puzzle == SnowPuzzle.RINGS
        val tipping = !covered && engine.phase == SnowPhase.EXPLANATION
        Box(
            Modifier
                .size(sideDp)
                .align(Alignment.Center)
                .clip(RoundedCornerShape(24.dp))
                .background(PlateColor.copy(alpha = 0.96f))
                .semantics { contentDescription = description }
                .pointerInput(turningRings, tipping, side) {
                    if (!turningRings && !tipping) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val frame = Frame(Size(side, side))
                        fun angle(p: Offset) = atan2((frame.centre.y - p.y).toDouble(), (p.x - frame.centre.x).toDouble()) * 180 / Math.PI
                        val start = session.pose
                        var drag: Drag? = null
                        if (turningRings) {
                            val radius = hypot(down.position.x - frame.centre.x, down.position.y - frame.centre.y) / max(frame.scale, 1f)
                            val edges = SnowGeometry.ringEdges(engine.turns.size)
                            val ring = edges.drop(1).indexOfFirst { radius < it }.takeIf { it >= 0 } ?: max(0, engine.turns.size - 1)
                            drag = Drag(ring, angle(down.position))
                        }
                        while (true) {
                            val change = awaitPointerEventChangeFor(down.id) ?: break
                            if (!change.pressed) break
                            if (drag != null) {
                                // A finger going round the centre turns the ring it started on.
                                var delta = angle(change.position) - drag.angle
                                if (delta > 180) delta -= 360 else if (delta < -180) delta += 360
                                drag.angle = angle(change.position)
                                drag.carried += delta
                                while (drag.carried >= SnowGeometry.TURN_DEGREES) {
                                    session.turnRing(drag.ring)
                                    drag.carried -= SnowGeometry.TURN_DEGREES
                                }
                                while (drag.carried <= -SnowGeometry.TURN_DEGREES) {
                                    session.turnRing(drag.ring, -1)
                                    drag.carried += SnowGeometry.TURN_DEGREES
                                }
                            } else {
                                val moved = change.position - down.position
                                if (hypot(moved.x, moved.y) > 2.dp.toPx()) tilting = true
                                session.hold(start.turned(moved.x * 0.5, moved.y * 0.5))
                            }
                            change.consume()
                        }
                        tilting = false
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) { crystal(picture, Frame(this.size), edge = 1.5.dp.toPx(), dash = 1.dp.toPx()) }
        }
        Canvas(Modifier.size(figure).align(Alignment.BottomStart).offset(x = (maxWidth - sideDp) / 2, y = -(maxHeight - sideDp) / 2)) {
            drawPofudukAt(
                center = center, size = this.size.minDimension, mood = session.shownMood, theme = WeatherTheme.SNOWY,
                time = if (reducesMotion) STILL_TIME else session.clockNow, cloud = cloud, worn = outfit,
            )
        }
    }
}

private fun DrawScope.crystal(picture: Picture, frame: Frame, edge: Float, dash: Float) {
    when (picture) {
        is Picture.Whole -> draw(SnowGeometry.crystal(picture.arm), frame, edge)
        is Picture.Missing -> {
            draw(SnowGeometry.crystal(picture.arm, missing = picture.at), frame, edge)
            gap(picture.at, frame, dash)
        }
        is Picture.Rings -> {
            guides(picture.arm, frame, dash)
            // Ring by ring, so it shows which part turns with which button.
            for (pieces in SnowGeometry.ringPieces(picture.arm, picture.turns)) draw(pieces, frame, edge)
        }
        is Picture.Broken -> broken(picture.arm, picture.survives, picture.draft, frame, edge, dash)
        Picture.Hidden -> hidden(frame, dash)
        is Picture.Solid -> solid(SnowGeometry.crystal(picture.arm), picture.pose, frame, edge)
    }
}

/** Edges first and the faces over them, so only the outline of overlapping parts shows. */
private fun DrawScope.draw(shapes: List<SnowPolygon>, frame: Frame, edge: Float) {
    val paths = shapes.map { frame.path(it) }
    for (path in paths) drawPath(path, IceEdge, style = Stroke(edge * 2))
    for (path in paths) drawPath(path, IceColor)
}

private fun DrawScope.line(from: SnowPoint, to: SnowPoint, frame: Frame, opacity: Float, dash: Float) {
    drawLine(
        Color.White.copy(alpha = opacity), frame.point(from), frame.point(to), 2 * dash,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * dash, 6 * dash)),
    )
}

private fun DrawScope.mark(at: SnowPoint, radius: Double, frame: Frame, dash: Float) {
    val c = frame.point(at)
    val r = radius.toFloat() * frame.scale
    drawCircle(PlateColor, r, c)
    drawCircle(Color.White, r, c, style = Stroke(1.5f * dash, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * dash, 3 * dash))))
    drawQuestion(c, max(10.dp.toPx(), r * 1.3f))
}

private fun DrawScope.drawQuestion(at: Offset, textSize: Float) {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.White.toArgb()
        this.textSize = textSize
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    drawContext.canvas.nativeCanvas.drawText("?", at.x, at.y + textSize * 0.35f, paint)
}

private fun turned(p: SnowPoint, degrees: Double) = p.turned(degrees)

/** Where the missing arm belongs. */
private fun DrawScope.gap(index: Int, frame: Frame, dash: Float) {
    val angle = SnowGeometry.armAngle(index)
    line(turned(SnowPoint(0.0, SnowGeometry.CORE_RADIUS), angle), turned(SnowPoint(0.0, 1.0), angle), frame, 0.8f, dash)
    mark(turned(SnowPoint(0.0, 0.62), angle), 0.13, frame, dash)
}

/** Faint lines where the arms belong and circles between the rings, so there is something to line up with. */
private fun DrawScope.guides(arm: SnowArm, frame: Frame, dash: Float) {
    for (index in 0 until SnowGeometry.ARM_COUNT) {
        line(SnowPoint(0.0, 0.0), turned(SnowPoint(0.0, 1.1), SnowGeometry.armAngle(index)), frame, 0.45f, dash)
    }
    for (radius in SnowGeometry.ringEdges(arm.branches.size).drop(1).dropLast(1)) {
        drawCircle(Color.White.copy(alpha = 0.25f), radius.toFloat() * frame.scale, frame.centre, style = Stroke(dash))
    }
}

/** Whole parts where they survived, the player's choice (outlined with dashes) or a question mark where not. */
private fun DrawScope.broken(arm: SnowArm, survives: List<List<Boolean>>, draft: List<SnowBranch?>, frame: Frame, edge: Float, dash: Float) {
    val count = arm.branches.size
    val bare = SnowArm(List(count) { SnowBranch.NONE })
    val solid = mutableListOf(SnowGeometry.core)
    val chosen = mutableListOf<SnowPolygon>()
    val marks = mutableListOf<SnowPoint>()
    for (index in 0 until SnowGeometry.ARM_COUNT) {
        val angle = SnowGeometry.armAngle(index)
        fun turnedAll(shapes: List<SnowPolygon>) = shapes.map { polygon -> polygon.map { it.turned(angle) } }
        solid += turnedAll(SnowGeometry.arm(bare))
        for (place in 0 until count) {
            val survived = survives.getOrNull(index)?.getOrNull(place) == true
            val branch = draft.getOrNull(place)
            if (survived) {
                solid += turnedAll(SnowGeometry.growth(arm.branches[place], place, count))
            } else if (place in draft.indices && branch != null && branch != SnowBranch.NONE) {
                chosen += turnedAll(SnowGeometry.growth(branch, place, count))
            } else if (place in draft.indices && branch == null) {
                marks += SnowPoint(0.0, SnowGeometry.places(count)[place]).turned(angle)
            }
        }
    }
    draw(solid, frame, edge)
    for (shape in chosen) {
        val path = frame.path(shape)
        drawPath(path, IceEdge.copy(alpha = 0.55f))
        drawPath(path, Color.White, style = Stroke(1.5f * dash, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * dash, 3 * dash))))
    }
    for (point in marks) mark(point, 0.075, frame, dash)
}

private fun DrawScope.hidden(frame: Frame, dash: Float) {
    val outline = frame.path(SnowGeometry.core.map { SnowPoint(it.x * 4.5, it.y * 4.5) })
    drawPath(outline, IceBack.copy(alpha = 0.5f))
    drawPath(outline, Color.White, style = Stroke(2 * dash, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * dash, 6 * dash))))
    drawQuestion(frame.centre, frame.scale * 0.55f)
}

/** Back face, then the sides, then the front face. */
private fun DrawScope.solid(shapes: List<SnowPolygon>, pose: SnowPose, frame: Frame, edge: Float) {
    val front = shapes.map { shape -> shape.map { frame.point(pose.project(it, front = true).point) } }
    val back = shapes.map { shape -> shape.map { frame.point(pose.project(it, front = false).point) } }
    for (points in back) drawPath(pathOf(points), IceBack)
    for ((near, far) in front.zip(back)) {
        for (index in near.indices) {
            val following = (index + 1) % near.size
            drawPath(pathOf(listOf(near[index], near[following], far[following], far[index])), IceSide)
        }
    }
    for (points in front) drawPath(pathOf(points), IceEdge, style = Stroke(edge * 2))
    for (points in front) drawPath(pathOf(points), IceColor)
}

/** One arm on its own, pointing up: a choice to pick. */
@Composable
private fun ArmIcon(arm: SnowArm, modifier: Modifier) {
    Canvas(modifier) {
        // The arm reaches from about 0.12 to 1.07 and at most 0.29 to each side.
        val scale = min(size.height / 1.0f, size.width / 0.62f)
        val bottom = (size.height + scale * 0.95f) / 2
        val paths = SnowGeometry.arm(arm).map { shape ->
            pathOf(shape.map { Offset(size.width / 2 + it.x.toFloat() * scale, bottom - (it.y.toFloat() - 0.12f) * scale) })
        }
        for (path in paths) drawPath(path, IceEdge, style = Stroke(3.dp.toPx()))
        for (path in paths) drawPath(path, IceColor)
    }
}

// The bar

/** Above the plate: pause, which crystal, lives, the puzzle's time (Usta) and how many are finished. */
@Composable
private fun Hud(session: SnowflakeSession) {
    session.revision
    val palette = LocalPalette.current
    val engine = session.engine
    val count = SnowPuzzle.entries.size
    val number = engine.puzzle.ordinal + 1
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SkyPauseButton(enabled = session.stage == SkyRoundStage.PLAYING) { session.pause() }
                SkyHudChip("Kristal $number / $count: ${engine.puzzle.title}") {
                    Text("$number/$count · ${engine.puzzle.title}", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
                progress = { engine.solved.toFloat() / count },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "" },
                color = palette.accent,
                trackColor = Color.White.copy(alpha = 0.6f),
            )
        }
    }
}

// Panel and cards

/** Below the plate: the puzzle and its buttons, or the finished crystal's lesson. */
@Composable
private fun Panel(session: SnowflakeSession) {
    session.revision
    val palette = LocalPalette.current
    val engine = session.engine
    val audio = session.world.audio
    val density = LocalDensity.current
    // When this step appeared: the second tap of a double tap must not act on the button that took its place.
    var shownAt by remember { mutableStateOf(System.nanoTime()) }
    remember(engine.phase, engine.puzzle) { shownAt = System.nanoTime() }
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
        val lines = session.hintLines
        if (lines.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("💡", fontSize = 16.sp)
                Text(lines.joinToString(" "), color = palette.ink, fontSize = 15.sp, textAlign = TextAlign.Center)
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
            SnowPhase.LOOKING -> {
                spoken(SkyWorldTexts.SNOW_LOOK_PROMPT, 17, FontWeight.SemiBold)
                session.lookSecondsLeft?.let { Text("$it saniye", color = palette.ink, fontSize = 14.sp) }
                hint()
                AdventureButton("Hazırım", Modifier.fillMaxWidth()) { settled { session.ready() } }
            }
            SnowPhase.PUZZLE -> {
                spoken(session.prompt, 17, FontWeight.SemiBold)
                if (engine.puzzle == SnowPuzzle.RINGS && session.linksRings && SkyWorldTexts.SNOW_LINKED_RINGS !in audio.captionLines) {
                    Text(SkyWorldTexts.SNOW_LINKED_RINGS, color = palette.ink, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
                hint()
                when (engine.puzzle) {
                    SnowPuzzle.MISSING_ARM, SnowPuzzle.MEMORY -> ArmChoices(session, tapOnly = density.fontScale >= 1.3f) { index -> settled { session.pick(index) } }
                    SnowPuzzle.RINGS -> RingButtons(session)
                    SnowPuzzle.SYMMETRY -> PlaceButtons(session)
                }
            }
            SnowPhase.EXPLANATION -> {
                spoken(SkyWorldTexts.snowFactLine(engine.puzzle), 16, FontWeight.Normal)
                Text("Kristali çevir", color = palette.ink, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TurnButton("←", "Kristali sola çevir", Modifier.weight(1f)) { session.turnCrystal(-15.0, 0.0) }
                    TurnButton("→", "Kristali sağa çevir", Modifier.weight(1f)) { session.turnCrystal(15.0, 0.0) }
                    TurnButton("↑", "Kristali yukarı eğ", Modifier.weight(1f)) { session.turnCrystal(0.0, -15.0) }
                    TurnButton("↓", "Kristali aşağı eğ", Modifier.weight(1f)) { session.turnCrystal(0.0, 15.0) }
                }
                AdventureButton("Devam", Modifier.fillMaxWidth()) { settled { session.next() } }
            }
            SnowPhase.FINISHED -> Unit
        }
    }
}

/** A bordered button of the panel: [content] is its face, [description] what a screen reader says. */
@Composable
private fun PanelButton(
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .border(BorderStroke(1.5.dp, palette.accent), shape)
            .semantics(mergeDescendants = true) { contentDescription = description; role = Role.Button }
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

@Composable
private fun TurnButton(symbol: String, description: String, modifier: Modifier, onClick: () -> Unit) {
    PanelButton(description, modifier, onClick = onClick) {
        Text(symbol, color = LocalPalette.current.ink, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** The arms to choose from: a tap, or the arm carried up to the crystal. A tried wrong arm stays, faded and crossed. */
@Composable
private fun ArmChoices(session: SnowflakeSession, tapOnly: Boolean, choose: (Int) -> Unit) {
    session.revision // read, so the buttons follow the engine
    val engine = session.engine
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        engine.options.forEachIndexed { index, arm ->
            val ruledOut = index in engine.ruledOut
            var drag by remember(index, engine.puzzle, engine.options) { mutableStateOf(Offset.Zero) }
            val words = "${index + 1}. kol${if (ruledOut) ", yanlış" else ""}: ${arm.summary}"
            Box(
                Modifier
                    .weight(1f)
                    .zIndex(if (drag != Offset.Zero) 1f else 0f)
                    .semantics(mergeDescendants = true) {
                        contentDescription = words
                        role = Role.Button
                        onClick { choose(index); true }
                    }
                    .pointerInput(index, engine.puzzle, tapOnly) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            var moved = Offset.Zero
                            while (true) {
                                val change = awaitPointerEventChangeFor(down.id) ?: break
                                moved = change.position - down.position
                                if (!change.pressed) break
                                if (!tapOnly) drag = moved
                                change.consume()
                            }
                            drag = Offset.Zero
                            // A tap, or the arm carried up to the crystal.
                            if (hypot(moved.x, moved.y) < 12.dp.toPx() || (!tapOnly && moved.y < -60.dp.toPx())) choose(index)
                        }
                    },
            ) {
                Column(
                    Modifier
                        .offset { IntOffset(drag.x.toInt(), drag.y.toInt()) }
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(PlateColor)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    ArmIcon(arm, Modifier.fillMaxWidth().size(104.dp).alpha(if (ruledOut) 0.35f else 1f))
                    Text(if (ruledOut) "✕" else "○", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

private fun ringName(count: Int, ring: Int): String {
    val names = if (count <= 2) listOf("İç", "Dış") else listOf("İç", "Orta", "Dış")
    return names.getOrElse(ring) { "" }
}

// No degrees: the arms repeat every 60°, so "45° one way" looks like "15° the other".
private fun ringState(turns: List<Int>, ring: Int): String =
    if (ring !in turns.indices) "" else if (turns[ring] == 0) "yerinde" else "kaymış"

@Composable
private fun RingButtons(session: SnowflakeSession) {
    session.revision // read, so the buttons follow the engine
    val engine = session.engine
    val palette = LocalPalette.current
    val audio = session.world.audio
    val count = engine.turns.size
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (ring in engine.turns.indices) {
            PanelButton(
                description = "${ringName(count, ring)} halkayı çevir, ${ringState(engine.turns, ring)}",
                modifier = Modifier.weight(1f),
                onClick = {
                    session.turnRing(ring)
                    // A linked ring moves too, so all of them are told.
                    audio.announce(session.engine.turns.indices.joinToString(", ") { "${ringName(count, it)} halka ${ringState(session.engine.turns, it)}" })
                },
            ) {
                Text("↺", color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text("${ringName(count, ring)} halka", color = palette.ink, fontSize = 15.sp, maxLines = 1)
                Text(ringState(engine.turns, ring), color = palette.inkSecondary, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PlaceButtons(session: SnowflakeSession) {
    session.revision // read, so the buttons follow the engine
    val engine = session.engine
    val palette = LocalPalette.current
    val audio = session.world.audio
    val names = SnowArm.placeNames(engine.draft.size).map { name -> name.replaceFirstChar { if (it == 'i') 'İ' else it.uppercaseChar() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (place in engine.draft.indices) {
                val chosen = engine.draft[place]?.displayName ?: "?"
                PanelButton(
                    description = "${names[place]}: ${engine.draft[place]?.displayName ?: "seçilmedi"}. Değiştir",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        session.cycle(place)
                        audio.announce(session.engine.draft[place]?.displayName ?: "")
                    },
                ) {
                    Text(names[place], color = palette.inkSecondary, fontSize = 13.sp, maxLines = 1)
                    Text(chosen, color = palette.ink, fontSize = 15.sp, maxLines = 1)
                }
            }
        }
        val ready = engine.isDraftFilled && !engine.checked
        AdventureButton("Kontrol et", Modifier.fillMaxWidth(), prominent = ready) { if (ready) session.check() }
    }
}

// Cards

@Composable
private fun Overlay(session: SnowflakeSession, onExit: () -> Unit) {
    when (session.stage) {
        SkyRoundStage.INTRO -> Box(Modifier.fillMaxSize(), Alignment.Center) { IntroCard(session, onExit) }
        SkyRoundStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { SkyPauseCard({ session.resume() }, onExit) }
        SkyRoundStage.FINISHED -> if (session.result != null) Box(Modifier.fillMaxSize(), Alignment.Center) { ResultCard(session, onExit) }
        SkyRoundStage.COUNTDOWN, SkyRoundStage.PLAYING -> Unit
    }
}

/** The rules before the workshop. */
@Composable
private fun IntroCard(session: SnowflakeSession, onExit: () -> Unit) {
    SkyCard {
        SkyTitle(SkyGame.SNOWFLAKE_WORKSHOP.title)
        SkyCaptionText("Mod: ${session.difficulty.title}")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkyWorldTexts.snowRules.forEach { SkyRule(it) }
            if (!session.difficulty.canLoseLives) SkyRule("Bu modda can kaybetmezsin; acele etme.") { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
            SkyScoreGoal.goal(SkyGame.SNOWFLAKE_WORKSHOP, session.difficulty)?.let { goal ->
                SkyRule(SkyWorldTexts.goalRule(goal)) { glyphTarget(Color(0.36f, 0.32f, 0.82f)) }
            }
        }
        AdventureButton("Başla", Modifier.fillMaxWidth()) { session.begin() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** The end of the workshop: what Pofuduk says, the numbers, anything new that was earned, one small fact about snow. */
@Composable
private fun ResultCard(session: SnowflakeSession, onExit: () -> Unit) {
    val result = session.result
    val audio = session.world.audio
    SkyCard {
        SkyTitle(if (result?.completed == true) "Atölye tamam!" else "Güzel deneme!")
        AdventureSpokenText(session.resultLines, audio.track, 16.sp)
        SkyBody("Puan: ${result?.score ?: 0}", bold = true)
        SkyBody("Tamamlanan kristal: ${session.engine.solved} / ${SnowPuzzle.entries.size}")
        session.reward?.let { SkyRewardLines(it, maxOf(session.bestBefore, result?.score ?: 0), result) }
        SkyInfoCardBox(session.infoCard)
        AdventureButton(SkyWorldTexts.PLAY_AGAIN, Modifier.fillMaxWidth()) { session.restart() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}
