package com.pofuduk.app.skyworld

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.cloudBodyPath
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.AdventureSpokenText
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.RainbowClue
import com.pofuduk.core.skyworld.RainbowColor
import com.pofuduk.core.skyworld.RainbowPhase
import com.pofuduk.core.skyworld.RainbowStage
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val STILL_TIME = 1.0

private fun RainbowColor.fill(): Color = when (this) {
    RainbowColor.RED -> Color(0.84f, 0.14f, 0.18f)
    RainbowColor.ORANGE -> Color(0.98f, 0.56f, 0.10f)
    RainbowColor.YELLOW -> Color(1f, 0.85f, 0.16f)
    RainbowColor.GREEN -> Color(0.30f, 0.76f, 0.36f)
    RainbowColor.BLUE -> Color(0.10f, 0.44f, 0.84f)
    RainbowColor.INDIGO -> Color(0.24f, 0.22f, 0.66f)
    RainbowColor.VIOLET -> Color(0.56f, 0.25f, 0.70f)
}

/** Dark on the light colours, white on the deep ones. */
private fun RainbowColor.ink(): Color = when (this) {
    RainbowColor.ORANGE, RainbowColor.YELLOW, RainbowColor.GREEN -> Color(0.10f, 0.12f, 0.22f)
    else -> Color.White
}

private fun RainbowColor.words(): String = "$title, $shapeName"

/**
 * The Gökkuşağı Adası game screen: the great rainbow with Pofuduk under it, the bar above, and below it the puzzle or
 * what the repaired part teaches. Everything is done by tapping.
 */
@Composable
fun RainbowGame(session: RainbowSession, feedback: AdventureFeedback, onExit: () -> Unit) {
    val world = session.world
    val reducesMotion = rememberReduceMotion() || world.progress.reducesCameraMotion
    SkyFrameLoop { session.step(it) }
    AnnounceCaptions(world.audio)
    session.revision // read, so every change of the rescue is drawn
    SkyGameFrame(session, feedback, onExit) {
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) { backdrop(if (reducesMotion) 0.0 else session.clockNow) }
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) { Hud(session) }
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
                        .alpha(if (session.stage == SkyRoundStage.INTRO || (session.stage == SkyRoundStage.FINISHED && session.result != null)) 0f else 1f),
                ) { Picture(session, reducesMotion) }
                if (session.stage == SkyRoundStage.PLAYING) {
                    // The clues need more room, so "Kontrol et" shows on a small phone.
                    val share = if (session.engine.stage == RainbowStage.CLUES) 0.7f else 0.62f
                    val limit = (LocalConfiguration.current.screenHeightDp * share).dp
                    Box(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) { Panel(session, limit) }
                }
            }
            Overlay(session, reducesMotion, onExit)
        }
    }
}

// Backdrop

/** A bright sky with drifting clouds and small floating platforms with crystals. */
private fun DrawScope.backdrop(time: Double) {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color(0.55f, 0.75f, 0.98f), Color(0.93f, 0.90f, 0.99f))))
    for ((index, height) in listOf(0.13f, 0.27f, 0.56f).withIndex()) {
        val x = ((index * 0.37 + 0.1 + time * (0.008 + 0.003 * index)) % 1.3) - 0.15
        cloud(Offset((w * x).toFloat(), h * height), w * 0.26f)
    }
    val bob = sin(time * 0.9).toFloat() * 4.dp.toPx()
    platform(Offset(w * 0.1f, h * 0.2f + bob), w * 0.17f, RainbowColor.BLUE)
    platform(Offset(w * 0.91f, h * 0.18f - bob), w * 0.14f, RainbowColor.VIOLET)
}

private fun DrawScope.cloud(at: Offset, width: Float) {
    // One shape, filled once: see-through circles filled one by one show their seams.
    val puffs = Path()
    for ((x, y, scale) in listOf(Triple(-0.28f, 0.04f, 0.4f), Triple(0f, -0.1f, 0.52f), Triple(0.28f, 0.04f, 0.4f))) {
        val side = width * scale
        puffs.addOval(Rect(at.x + width * x - side / 2, at.y + width * y - side / 2, at.x + width * x + side / 2, at.y + width * y + side / 2))
    }
    drawPath(puffs, Color.White.copy(alpha = 0.8f))
}

private fun DrawScope.platform(at: Offset, width: Float, crystal: RainbowColor) {
    drawPath(
        Path().apply {
            moveTo(at.x - width / 2, at.y)
            lineTo(at.x, at.y + width * 0.45f)
            lineTo(at.x + width / 2, at.y)
            close()
        },
        Color(0.60f, 0.52f, 0.72f),
    )
    drawOval(Color.White, Offset(at.x - width / 2, at.y - width * 0.12f), Size(width, width * 0.24f))
    val gem = Path().apply {
        moveTo(at.x, at.y - width * 0.45f)
        lineTo(at.x + width * 0.13f, at.y - width * 0.2f)
        lineTo(at.x, at.y - width * 0.01f)
        lineTo(at.x - width * 0.13f, at.y - width * 0.2f)
        close()
    }
    drawPath(gem, crystal.fill())
    drawPath(gem, Color.White, style = Stroke(1.5.dp.toPx()))
}

// Picture

/** The great rainbow in four parts, repaired from left to right. [veiled]: the colours are asked for, so it shines white. */
private fun DrawScope.rainbowArch(repaired: Int, veiled: Boolean, time: Double) {
    val radius = max(0f, min(size.width / 2 * 0.94f, size.height * 0.9f))
    if (radius <= 0f) return
    val centre = Offset(size.width / 2, size.height / 2 + radius / 2)
    val band = radius * 0.07f
    for (quarter in 0 until 4) {
        val start = 180f + 45f * quarter
        // Painted parts reach a hair into each other, or a seam shows between them.
        fun arc(r: Float, color: Color, width: Float, overlap: Float = 0f, dash: Boolean = false) {
            drawArc(
                color, start - overlap, 45f + 2 * overlap, false, Offset(centre.x - r, centre.y - r), Size(r * 2, r * 2),
                style = Stroke(width, pathEffect = if (dash) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null),
            )
        }
        val middle = radius - band * 3.5f
        if (quarter >= repaired) {
            // Not repaired yet: pale, with a dashed edge.
            arc(middle, Color.White.copy(alpha = 0.45f), band * 7)
            for (edge in listOf(radius, radius - band * 7)) arc(edge, Color(0.35f, 0.45f, 0.70f), 1.5.dp.toPx(), dash = true)
        } else if (veiled) {
            arc(middle, Color.White.copy(alpha = 0.95f), band * 7, overlap = 0.4f)
        } else {
            for (color in RainbowColor.entries) arc(radius - band * (color.ordinal + 0.5f), color.fill(), band + 0.5f, overlap = 0.4f)
        }
        if (quarter < repaired) {
            // A sparkle on each repaired part: it is not told by colour alone.
            val angle = (start + 22.5f) * PI / 180
            val spot = Offset(centre.x + (cos(angle) * radius).toFloat(), centre.y + (sin(angle) * radius).toFloat())
            sparkle(spot, band * (1.4f + 0.3f * sin(time * 3 + quarter * 1.7).toFloat()))
        }
    }
}

private fun DrawScope.sparkle(at: Offset, size: Float) {
    val star = Path()
    for (index in 0 until 8) {
        val angle = index * PI / 4
        val reach = if (index % 2 == 0) size else size * 0.28f
        val corner = Offset(at.x + (cos(angle) * reach).toFloat(), at.y + (sin(angle) * reach).toFloat())
        if (index == 0) star.moveTo(corner.x, corner.y) else star.lineTo(corner.x, corner.y)
    }
    star.close()
    drawPath(star, Color.White)
    drawPath(star, Color(0.95f, 0.70f, 0.10f), style = Stroke(1.5.dp.toPx()))
}

@Composable
private fun Picture(session: RainbowSession, reducesMotion: Boolean) {
    session.revision // read, so every change of the rescue is drawn here too
    val engine = session.engine
    val cloud = remember { cloudBodyPath() }
    val outfit = session.world.outfitFor(SkyGame.RAINBOW_RESCUE)
    val count = RainbowStage.entries.size
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Gökkuşağı: $count parçadan ${engine.solved} tanesi onarıldı." }) {
        val time = if (reducesMotion) 0.0 else session.clockNow
        rainbowArch(engine.solved, engine.stage == RainbowStage.MISSING && engine.phase == RainbowPhase.PUZZLE, time)
        // The same numbers as the arch, so Pofuduk stands inside it.
        val radius = max(0f, min(size.width / 2 * 0.94f, size.height * 0.9f))
        val figure = min(80.dp.toPx(), radius * 0.5f)
        drawPofudukAt(
            center = Offset(size.width / 2, size.height / 2 + radius / 2 - figure / 2), size = figure,
            mood = session.shownMood, theme = WeatherTheme.SUNNY, time = if (reducesMotion) STILL_TIME else session.clockNow,
            cloud = cloud, worn = outfit,
        )
    }
}

// The bar

/** Above the rainbow: pause, which puzzle, lives, the puzzle's time (Usta) and how many parts are repaired. */
@Composable
private fun Hud(session: RainbowSession) {
    session.revision
    val palette = LocalPalette.current
    val engine = session.engine
    val count = RainbowStage.entries.size
    val number = engine.stage.ordinal + 1
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SkyPauseButton(enabled = session.stage == SkyRoundStage.PLAYING) { session.pause() }
                SkyHudChip("Bulmaca $number / $count: ${engine.stage.title}") {
                    Text("$number/$count · ${engine.stage.title}", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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

// Crystals

/** The shape of a colour, drawn at [at] with [r] as its reach. */
private fun DrawScope.drawShape(color: RainbowColor, at: Offset, r: Float, tint: Color, filled: Boolean = true) {
    val path: Path = when (color) {
        RainbowColor.RED -> Path().apply {
            moveTo(at.x, at.y + r * 0.9f)
            cubicTo(at.x - r * 1.5f, at.y - r * 0.1f, at.x - r * 0.6f, at.y - r * 1.0f, at.x, at.y - r * 0.3f)
            cubicTo(at.x + r * 0.6f, at.y - r * 1.0f, at.x + r * 1.5f, at.y - r * 0.1f, at.x, at.y + r * 0.9f)
            close()
        }
        RainbowColor.ORANGE -> Path().apply {
            moveTo(at.x, at.y - r)
            lineTo(at.x + r, at.y + r * 0.8f)
            lineTo(at.x - r, at.y + r * 0.8f)
            close()
        }
        RainbowColor.YELLOW -> starPath(at.x, at.y, r)
        RainbowColor.GREEN -> Path().apply {
            moveTo(at.x - r, at.y + r * 0.8f)
            quadraticTo(at.x - r * 0.9f, at.y - r, at.x + r, at.y - r * 0.9f)
            quadraticTo(at.x + r * 0.9f, at.y + r, at.x - r, at.y + r * 0.8f)
            close()
        }
        RainbowColor.BLUE -> Path().apply {
            moveTo(at.x, at.y - r)
            cubicTo(at.x + r * 0.2f, at.y - r * 0.5f, at.x + r * 0.8f, at.y - r * 0.1f, at.x + r * 0.8f, at.y + r * 0.2f)
            arcTo(Rect(at.x - r * 0.8f, at.y - r * 0.6f, at.x + r * 0.8f, at.y + r), 0f, 180f, false)
            cubicTo(at.x - r * 0.8f, at.y - r * 0.1f, at.x - r * 0.2f, at.y - r * 0.5f, at.x, at.y - r)
            close()
        }
        RainbowColor.INDIGO -> Path.combine(
            PathOperation.Difference,
            Path().apply { addOval(Rect(at.x - r, at.y - r, at.x + r, at.y + r)) },
            Path().apply {
                val c = Offset(at.x + r * 0.55f, at.y - r * 0.25f)
                addOval(Rect(c.x - r * 0.85f, c.y - r * 0.85f, c.x + r * 0.85f, c.y + r * 0.85f))
            },
        )
        RainbowColor.VIOLET -> Path().apply {
            moveTo(at.x, at.y - r)
            lineTo(at.x + r * 0.8f, at.y)
            lineTo(at.x, at.y + r)
            lineTo(at.x - r * 0.8f, at.y)
            close()
        }
    }
    if (filled) drawPath(path, tint) else drawPath(path, tint, style = Stroke(2.dp.toPx()))
}

/** One colour crystal: its colour, its shape and its name. */
@Composable
private fun Crystal(color: RainbowColor, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .heightIn(min = 50.dp)
            .background(color.fill(), shape)
            .border(BorderStroke(2.dp, Color.White.copy(alpha = 0.9f)), shape)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        val ink = color.ink()
        Canvas(Modifier.size(20.dp)) { drawShape(color, center, 9.dp.toPx(), ink) }
        Text(color.displayName, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Items in equal columns: seven stand four and three, so their names can be read and a finger finds them. */
@Composable
private fun Grid(count: Int, item: @Composable (Int) -> Unit) {
    val perRow = if (LocalDensity.current.fontScale >= 1.5f) 2 else if (count <= 5) max(count, 1) else if (count == 6) 3 else 4
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (start in 0 until count step perRow) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in start until start + perRow) {
                    Box(Modifier.weight(1f)) { if (index < count) item(index) }
                }
            }
        }
    }
}

// Panel

/** Below the rainbow: the puzzle and its crystals, or what the repaired part teaches. */
@Composable
private fun Panel(session: RainbowSession, limit: androidx.compose.ui.unit.Dp) {
    session.revision
    val palette = LocalPalette.current
    val engine = session.engine
    val audio = session.world.audio
    // When this step appeared: the second tap of a double tap must not act on the button that took its place.
    var shownAt by remember { mutableStateOf(System.nanoTime()) }
    remember(engine.phase, engine.stage) { shownAt = System.nanoTime() }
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
            .heightIn(max = limit)
            .background(palette.surfaceStrong, RoundedCornerShape(18.dp))
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (engine.phase) {
            RainbowPhase.LOOKING -> {
                // First, so large text cannot push it out of sight while the look is timed.
                RowToRemember(session)
                spoken(SkyWorldTexts.RAINBOW_LOOK_PROMPT, 17, FontWeight.SemiBold)
                session.lookSecondsLeft?.let { Text("$it saniye", color = palette.ink, fontSize = 14.sp) }
                hint()
                AdventureButton("Hazırım", Modifier.fillMaxWidth()) { settled { session.ready() } }
            }
            RainbowPhase.PUZZLE -> {
                // With clues the question is only spoken, so the clues and the crystals fit.
                if (engine.stage != RainbowStage.CLUES) spoken(session.prompt, 17, FontWeight.SemiBold)
                session.note?.let { note ->
                    if (note !in audio.captionLines || engine.stage == RainbowStage.CLUES) {
                        Text(note, color = palette.ink, fontSize = 14.sp, textAlign = TextAlign.Center)
                    }
                }
                hint()
                when (engine.stage) {
                    RainbowStage.ORDER -> {
                        Text("Dıştan içe: 1 en dışta.", color = palette.ink, fontSize = 14.sp)
                        Places(session)
                    }
                    RainbowStage.MISSING -> {
                        Text(if (session.isSecondBow) "İkinci gökkuşağı, dıştan içe" else "Dıştan içe", color = palette.ink, fontSize = 14.sp)
                        Places(session)
                    }
                    RainbowStage.MEMORY -> Places(session)
                    RainbowStage.CLUES -> {
                        ClueList(session)
                        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
                            Text("sol", color = palette.inkSecondary, fontSize = 13.sp)
                            Box(Modifier.weight(1f), Alignment.Center) {
                                if (engine.slots.any { it != null }) {
                                    Text("geri almak için kristale dokun", color = palette.inkSecondary, fontSize = 13.sp, maxLines = 1)
                                }
                            }
                            Text("sağ", color = palette.inkSecondary, fontSize = 13.sp)
                        }
                        Places(session)
                    }
                }
                HorizontalDivider(color = palette.inkSecondary.copy(alpha = 0.3f))
                Tray(session) { color -> settled { session.pick(color) } }
                if (engine.stage == RainbowStage.CLUES) {
                    val ready = engine.isRowFull && !engine.checked
                    AdventureButton("Kontrol et", Modifier.fillMaxWidth(), prominent = ready) { if (ready) session.check() }
                }
            }
            RainbowPhase.EXPLANATION -> {
                spoken(SkyWorldTexts.rainbowFactLine(engine.stage), 16, FontWeight.Normal)
                AdventureButton("Devam", Modifier.fillMaxWidth()) { settled { session.next() } }
            }
            RainbowPhase.FINISHED -> Unit
        }
    }
}

@Composable
private fun RowToRemember(session: RainbowSession) {
    session.revision
    val row = session.engine.target
    // One sentence for TalkBack: from crystal to crystal the look would be over before the row is heard.
    val words = "Sıra, soldan sağa: " + row.joinToString(", ") { "${it.displayName} ${it.shapeName}" }
    Box(Modifier.clearAndSetSemantics { contentDescription = words }) {
        Grid(row.size) { index -> if (index in row.indices) Crystal(row[index], Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun Places(session: RainbowSession) {
    session.revision
    val engine = session.engine
    val palette = LocalPalette.current
    Grid(engine.slots.size) { index ->
        if (index !in engine.slots.indices) return@Grid
        val color = engine.slots[index]
        val isNext = engine.nextSlot == index
        // Rahat Keşif draws the wanted shape in the next place, so it is said too.
        val wanted = if (engine.stage == RainbowStage.ORDER && session.showsShape && index in engine.target.indices) ", ${engine.target[index].shapeName} şekli" else ""
        val state = color?.words() ?: if (isNext) "boş, sırada$wanted" else "boş"
        val takesBack = engine.stage == RainbowStage.CLUES && color != null
        val label = "${index + 1}. yer: $state${if (takesBack) ". Geri almak için dokun" else ""}"
        val click = if (takesBack) Modifier.clickable { session.takeBack(index) } else Modifier
        Box(Modifier.fillMaxWidth().then(click).semantics(mergeDescendants = true) { contentDescription = label; if (takesBack) role = Role.Button }) {
            if (color != null) {
                Crystal(color, Modifier.fillMaxWidth())
            } else {
                // An empty place with its number; the one being filled is marked.
                val dashColor = if (isNext) palette.accent else palette.inkSecondary
                val line = if (isNext) 2.5.dp else 1.dp
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .background(palette.accent.copy(alpha = if (isNext) 0.16f else 0.05f), RoundedCornerShape(12.dp))
                        .drawBehind {
                            drawRoundRect(
                                dashColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                                style = Stroke(line.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (isNext && engine.stage == RainbowStage.ORDER && session.showsShape && index in engine.target.indices) {
                        // Rahat Keşif: the shape that belongs here.
                        Canvas(Modifier.size(20.dp)) { drawShape(engine.target[index], center, 8.dp.toPx(), palette.ink, filled = false) }
                    } else if (isNext) {
                        Text("?", color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("${index + 1}", color = palette.inkSecondary, fontSize = 13.sp)
                }
            }
        }
    }
}

/** The crystals to choose from: a used or wrong one stays, faded and marked: not told by colour alone. */
@Composable
private fun Tray(session: RainbowSession, pick: (RainbowColor) -> Unit) {
    session.revision
    val engine = session.engine
    val palette = LocalPalette.current
    val choices = engine.choices
    Grid(choices.size) { index ->
        if (index !in choices.indices) return@Grid
        val color = choices[index]
        val placed = engine.isPlaced(color)
        val tried = color in engine.tried
        val off = placed || tried
        val label = color.words() + if (tried) ", yanlış" else if (placed) ", yerinde" else ""
        Box(
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button }
                .then(if (off) Modifier else Modifier.clickable { pick(color) }),
        ) {
            Crystal(color, Modifier.fillMaxWidth().alpha(if (off) 0.35f else 1f))
            if (off) {
                Text(
                    if (tried) "✕" else "✓", color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.TopEnd).background(Color.White, CircleShape).padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ClueList(session: RainbowSession) {
    session.revision
    val engine = session.engine
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        engine.clues.forEach { clue ->
            val broken = engine.broken == clue
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clip(shape)
                    .background(palette.accent.copy(alpha = if (broken) 0.22f else 0.07f))
                    .then(if (broken) Modifier.border(BorderStroke(2.dp, palette.ink), shape) else Modifier)
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (broken) "Tutmuyor: ${clue.text}" else clue.text
                        role = Role.Button
                    }
                    .clickable { session.hear(clue) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    clue.colors.forEach { color ->
                        Canvas(Modifier.size(22.dp).background(color.fill(), CircleShape)) { drawShape(color, center, 6.dp.toPx(), color.ink()) }
                    }
                }
                Text(clue.text, color = palette.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(if (broken) "✕" else "🔊", color = palette.ink, fontSize = 14.sp)
            }
        }
    }
}

// Cards

@Composable
private fun Overlay(session: RainbowSession, reducesMotion: Boolean, onExit: () -> Unit) {
    when (session.stage) {
        SkyRoundStage.INTRO -> Box(Modifier.fillMaxSize(), Alignment.Center) { IntroCard(session, onExit) }
        SkyRoundStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { SkyPauseCard({ session.resume() }, onExit) }
        SkyRoundStage.FINISHED -> if (session.result != null) Box(Modifier.fillMaxSize(), Alignment.Center) { ResultCard(session, reducesMotion, onExit) }
        SkyRoundStage.COUNTDOWN, SkyRoundStage.PLAYING -> Unit
    }
}

/** Before the storm: the whole rainbow, its colours in order, and the rules. */
@Composable
private fun IntroCard(session: RainbowSession, onExit: () -> Unit) {
    val audio = session.world.audio
    LaunchedEffect(Unit) { session.tellStory() }
    SkyCard {
        SkyTitle(SkyGame.RAINBOW_RESCUE.title)
        SkyCaptionText("Mod: ${session.difficulty.title}")
        Canvas(Modifier.fillMaxWidth().size(90.dp).clearAndSetSemantics { }) { rainbowArch(RainbowStage.entries.size, false, 0.0) }
        if (SkyWorldTexts.RAINBOW_STORY in audio.captionLines) {
            AdventureSpokenText(audio.captionLines, audio.track, 16.sp)
        } else {
            SkyBody(SkyWorldTexts.RAINBOW_STORY)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SkyWorldTexts.rainbowRules.forEach { SkyRule(it) }
            if (!session.difficulty.canLoseLives) SkyRule("Bu modda can kaybetmezsin; acele etme.") { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
            SkyScoreGoal.goal(SkyGame.RAINBOW_RESCUE, session.difficulty)?.let { goal ->
                SkyRule(SkyWorldTexts.goalRule(goal)) { glyphTarget(Color(0.36f, 0.32f, 0.82f)) }
            }
        }
        AdventureButton("Başla", Modifier.fillMaxWidth()) { session.begin() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** The end of the rescue: what Pofuduk says, the numbers, anything new that was earned, one small fact about rainbows. */
@Composable
private fun ResultCard(session: RainbowSession, reducesMotion: Boolean, onExit: () -> Unit) {
    val result = session.result
    val audio = session.world.audio
    SkyCard {
        SkyTitle(if (result?.completed == true) "Gökkuşağı kurtuldu!" else "Güzel deneme!")
        if (result?.completed == true) {
            Canvas(Modifier.fillMaxWidth().size(90.dp).clearAndSetSemantics { }) {
                rainbowArch(RainbowStage.entries.size, false, if (reducesMotion) 0.0 else session.clockNow)
            }
        }
        AdventureSpokenText(session.resultLines, audio.track, 16.sp)
        SkyBody("Puan: ${result?.score ?: 0}", bold = true)
        SkyBody("Onarılan parça: ${session.engine.solved} / ${RainbowStage.entries.size}")
        session.reward?.let { SkyRewardLines(it, maxOf(session.bestBefore, result?.score ?: 0), result) }
        SkyInfoCardBox(session.infoCard)
        AdventureButton(SkyWorldTexts.PLAY_AGAIN, Modifier.fillMaxWidth()) { session.restart() }
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}
