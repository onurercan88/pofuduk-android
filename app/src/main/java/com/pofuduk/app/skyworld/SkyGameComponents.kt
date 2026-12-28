package com.pofuduk.app.skyworld

import com.pofuduk.app.minigame.AdventureSpokenText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Shadow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.drawPofuduk
import com.pofuduk.app.minigame.AdventureButton
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.minigame.PortraitWhileShown
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukTheme
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.skyworld.PofudukPose
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyGameResult
import com.pofuduk.core.skyworld.SkyInfoCard
import com.pofuduk.core.skyworld.SkyOutfit
import com.pofuduk.core.skyworld.SkyRewardOutcome
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyScoreGoal
import com.pofuduk.core.skyworld.SkyWorldTexts
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The pieces the island games' screens share.

/** The frame loop of a game: [onFrame] gets the real seconds since the last picture (at most a twentieth). */
@Composable
internal fun SkyFrameLoop(onFrame: (Double) -> Unit) {
    val current by rememberUpdatedState(onFrame)
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) current(((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.05))
                last = now
            }
        }
    }
}

/**
 * What every island game sits in: the upright screen, the sound and the haptics on this view, the light theme (the
 * game's sky is always light, and so is what sits on it), and "back" that pauses a running round.
 */
@Composable
internal fun SkyGameFrame(
    session: SkyGameSession,
    feedback: AdventureFeedback,
    onExit: () -> Unit,
    content: @Composable () -> Unit,
) {
    // Back pauses a running round; from the pause card it closes the card; elsewhere it leaves the game.
    BackHandler {
        when (session.stage) {
            SkyRoundStage.COUNTDOWN, SkyRoundStage.PLAYING -> session.pause()
            SkyRoundStage.PAUSED -> session.resume()
            else -> onExit()
        }
    }
    PortraitWhileShown()
    val view = LocalView.current
    DisposableEffect(feedback, view) {
        feedback.attach(view)
        onDispose { feedback.attach(null) }
    }
    PofudukTheme(forceLight = true) { content() }
}

/** The card the rules, pause and result screens sit on; scrolls only when it has to (small phone, large text). */
@Composable
internal fun SkyCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Surface(
        modifier = modifier.padding(12.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surfaceStrong,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun SkyTitle(text: String) {
    Text(
        text, color = LocalPalette.current.ink, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun SkyBody(text: String, modifier: Modifier = Modifier, bold: Boolean = false) {
    Text(
        text, modifier = modifier, color = LocalPalette.current.ink, fontSize = 16.sp, textAlign = TextAlign.Center,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
internal fun SkyCaptionText(text: String) {
    Text(
        text, color = LocalPalette.current.inkSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
    )
}

/** One rounded value in the bar above a game. */
@Composable
internal fun SkyHudChip(label: String, content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .background(palette.surfaceStrong, RoundedCornerShape(50))
            .padding(horizontal = 8.dp)
            .clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) { content() }
}

@Composable
internal fun SkyHudNumber(text: String, minWidth: Int = 20) {
    Text(
        text, color = LocalPalette.current.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.widthIn(min = minWidth.dp),
    )
}

/**
 * Above a flying game: pause, time (not in Rahat Keşif), lives, the collected stars and suns, the wind, and the rainbow
 * when there is one. The bar has to fit on one line above the field: larger text would push the pause button off a
 * small screen.
 */
@Composable
internal fun SkyArcadeHud(
    canPause: Boolean,
    onPause: () -> Unit,
    showsTime: Boolean,
    secondsLeft: Int,
    hasLives: Boolean,
    maxLives: Int,
    lives: Int?,
    stars: Int,
    suns: Int,
    sunWord: String,
    progress: Float,
    wind: Int,
    rainbow: Boolean = false,
) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SkyPauseButton(enabled = canPause, onClick = onPause)
                if (showsTime) {
                    SkyHudChip("Kalan süre $secondsLeft saniye") {
                        SkyGlyph { glyphTimer(palette.ink) }
                        SkyHudNumber("$secondsLeft", 20)
                    }
                }
                SkyHudChip(if (hasLives) "Can: ${lives ?: 0}" else "Can yok, rahat keşif") {
                    if (hasLives) {
                        repeat(maxLives) { index ->
                            SkyGlyph { glyphHeart(Color(0.82f, 0.16f, 0.34f), filled = index < (lives ?: 0)) }
                        }
                    } else {
                        SkyGlyph { glyphLeaf(Color(0.30f, 0.62f, 0.34f)) }
                        Text("Rahat", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                SkyHudChip("$stars yıldız, $suns $sunWord") {
                    SkyGlyph { glyphStar(Color(0.70f, 0.44f, 0f)) }
                    SkyHudNumber("$stars", 18)
                    SkyGlyph { glyphSun(Color(0.80f, 0.34f, 0f)) }
                    SkyHudNumber("$suns", 18)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "" },
                color = palette.accent,
                trackColor = Color.White.copy(alpha = 0.6f),
            )
            if (wind != 0) {
                SkyHudChip(if (wind > 0) "Rüzgâr sağa esiyor" else "Rüzgâr sola esiyor") {
                    SkyGlyph { glyphWind(palette.ink) }
                    Text(if (wind > 0) "Rüzgâr →" else "← Rüzgâr", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (rainbow) {
                SkyHudChip("Gökkuşağı zamanı: puanlar iki kat") {
                    Text("Puan ×2", color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** What Pofuduk says during a round, shown as words in a band (nothing on a card or when nothing is said). */
@Composable
internal fun SkyCaptionBand(audio: GameAudio, stage: SkyRoundStage) {
    if (audio.captionLines.isEmpty() || (stage != SkyRoundStage.PLAYING && stage != SkyRoundStage.COUNTDOWN)) return
    val palette = LocalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .background(palette.surfaceStrong, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        Alignment.Center,
    ) {
        AdventureSpokenText(audio.captionLines, audio.track, 16.sp)
    }
}

/** TalkBack reads the captions itself (Pofuduk's voice stays quiet then). */
@Composable
internal fun AnnounceCaptions(audio: GameAudio) {
    val firstCount = remember { audio.captionCount }
    LaunchedEffect(audio.captionCount) {
        if (audio.captionCount != firstCount && audio.captionLines.isNotEmpty()) audio.announce(audio.captionLines.joinToString(" "))
    }
}

/** The big number or word of the countdown: white, or dark over a light sky. */
@Composable
internal fun SkyCountdown(label: String, onLightSky: Boolean = false) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Text(
            label,
            fontSize = if (label.length > 2) 54.sp else 96.sp, fontWeight = FontWeight.Black,
            color = if (onLightSky) LocalPalette.current.ink else Color.White,
            style = TextStyle(shadow = Shadow(if (onLightSky) Color.White else Color.Black.copy(alpha = 0.35f), blurRadius = 12f)),
            maxLines = 1,
            modifier = Modifier.semantics { contentDescription = if (label == "BAŞLA!") "Başla" else label },
        )
    }
}

@Composable
internal fun SkyGlyph(size: Int = 15, draw: DrawScope.() -> Unit) {
    Canvas(Modifier.size(size.dp)) { scale(this.size.minDimension / 24f, Offset.Zero) { draw() } }
}

/** The round pause button at the start of the bar; paler while there is no running round to pause. */
@Composable
internal fun SkyPauseButton(enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(palette.surfaceStrong)
            .then(
                if (enabled) {
                    Modifier.semantics { contentDescription = "Duraklat"; role = Role.Button; onClick { onClick(); true } }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown()
                                val up = waitForUpOrCancellation()
                                if (up != null) onClick()
                            }
                        }
                } else {
                    Modifier.clearAndSetSemantics {}
                },
            ),
        Alignment.Center,
    ) {
        SkyGlyph(20) { glyphPause(palette.ink.copy(alpha = if (enabled) 1f else 0.35f)) }
    }
}

@Composable
internal fun SkyPauseCard(onResume: () -> Unit, onExit: () -> Unit) {
    SkyCard {
        SkyTitle(SkyWorldTexts.PAUSED)
        AdventureButton(SkyWorldTexts.RESUME, Modifier.fillMaxWidth(), onClick = onResume)
        AdventureButton(SkyWorldTexts.QUIT, Modifier.fillMaxWidth(), prominent = false, onClick = onExit)
    }
}

/** A rule on a game's intro card. */
@Composable
internal fun SkyRule(text: String, draw: DrawScope.() -> Unit = { glyphCheck(Color(0.36f, 0.32f, 0.82f)) }) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 3.dp)) { SkyGlyph(18, draw) }
        Text(text, color = LocalPalette.current.ink, fontSize = 16.sp, textAlign = TextAlign.Start, modifier = Modifier.weight(1f))
    }
}

/** What a finished round earned, line by line. */
@Composable
internal fun SkyRewardLines(reward: SkyRewardOutcome, best: Int, result: SkyGameResult?) {
    val palette = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SkyBody("Kazandığın yıldız: ${reward.starsEarned}")
        if (reward.isNewBest) SkyBody("Yeni en yüksek puan!", bold = true) else SkyBody("${SkyWorldTexts.BEST_SCORE_LABEL}: $best")
        if (result != null) {
            SkyScoreGoal.goal(result.game, result.difficulty)?.let { goal ->
                SkyBody(if (result.score >= goal) SkyWorldTexts.GOAL_REACHED_LINE else SkyWorldTexts.goalRule(goal))
            }
        }
        reward.newBadges.forEach { badge ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SkyGlyph(22) { glyphBadge(badge, palette.accent) }
                SkyBody("Yeni rozet: ${badge.displayName}", Modifier.weight(1f, fill = false), bold = true)
            }
        }
        reward.newAccessories.forEach { SkyBody("Yeni aksesuar: ${it.displayName}", bold = true) }
        if (reward.newAccessories.isNotEmpty()) SkyCaptionText(SkyWorldTexts.WEAR_HINT)
        if (reward.leveledUp) SkyBody("Seviye ${reward.levelAfter}!", bold = true)
        reward.completedTasks.forEach { SkyBody("Görev tamam: ${it.title}") }
    }
}

/** The one small fact after a round. */
@Composable
internal fun SkyInfoCardBox(card: SkyInfoCard) {
    val palette = LocalPalette.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(palette.surface, RoundedCornerShape(14.dp))
            .padding(10.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(card.title, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        SkyCaptionText(card.text)
    }
}

/** A wide button that acts as soon as the finger touches it (the arrows under the sky). [degrees]: 0 points right. */
@Composable
internal fun SkyArrowButton(degrees: Float, label: String, enabled: Boolean, modifier: Modifier = Modifier, action: () -> Unit) {
    val palette = LocalPalette.current
    val act by rememberUpdatedState(action)
    var isDown by remember { mutableStateOf(false) }
    Box(
        modifier
            .height(58.dp)
            .scale(if (isDown) 0.95f else 1f)
            .clip(RoundedCornerShape(50))
            .background(palette.accent)
            .then(
                if (enabled) {
                    Modifier
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown()
                                isDown = true
                                act()
                                waitForUpOrCancellation()
                                isDown = false
                            }
                        }
                        .semantics { contentDescription = label; role = Role.Button; onClick { act(); true } }
                } else {
                    Modifier
                },
            ),
        Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            scale(size.minDimension / 24f, Offset.Zero) { rotate(degrees, Offset(12f, 12f)) { glyphArrow(Color.White) } }
        }
    }
}

// Pofuduk in a game

/** What he wears in the game on screen: the player's picks under the island's outfit. */
internal fun SkyWorldCoordinator.outfitFor(game: SkyGame?): List<SkyAccessory> =
    outfit(game?.island)

/**
 * Draws Pofuduk of the 200 × 200 character grid as a square of [size] around [center], leaning, stretched and see-through
 * as asked. Nothing is drawn under him: he flies.
 */
internal fun DrawScope.drawPofudukAt(
    center: Offset,
    size: Float,
    mood: CharacterMood,
    theme: WeatherTheme,
    time: Double,
    cloud: Path,
    worn: List<SkyAccessory>,
    rotation: Float = 0f,
    stretchX: Float = 1f,
    stretchY: Float = 1f,
    alpha: Float = 1f,
    pose: PofudukPose? = null,
) {
    val appearance = CharacterAppearance(mood, theme)
    val shown = SkyOutfit.drawn(worn, appearance)
    val half = size / 2
    fun draw() = withTransform({
        translate(center.x - half, center.y - half)
        rotate(rotation, Offset(half, half))
        scale(stretchX, stretchY, Offset(half, half))
        scale(size / 200f, size / 200f, Offset.Zero)
    }) { drawPofuduk(appearance, time, cloud, showsShadow = false, worn = shown, pose = pose) }
    if (alpha >= 0.99f) {
        draw()
    } else {
        drawIntoCanvas { canvas ->
            val bounds = Rect(center.x - size, center.y - size, center.x + size, center.y + size)
            canvas.saveLayer(bounds, Paint().apply { this.alpha = alpha })
            draw()
            canvas.restore()
        }
    }
}

// Small symbols, drawn in a 24 × 24 box.

internal fun DrawScope.glyphPause(color: Color) {
    drawRoundRect(color, Offset(5f, 3f), Size(5f, 18f), CornerRadius(2f, 2f))
    drawRoundRect(color, Offset(14f, 3f), Size(5f, 18f), CornerRadius(2f, 2f))
}

internal fun DrawScope.glyphArrow(color: Color) {
    val path = Path().apply { moveTo(3f, 12f); lineTo(21f, 12f); moveTo(13f, 4f); lineTo(21f, 12f); lineTo(13f, 20f) }
    drawPath(path, color, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.glyphCheck(color: Color) {
    drawCircle(color, 10f, Offset(12f, 12f))
    val path = Path().apply { moveTo(7f, 12.5f); lineTo(10.5f, 16f); lineTo(17f, 8.5f) }
    drawPath(path, Color.White, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.glyphTimer(color: Color) {
    drawCircle(color, 9f, Offset(12f, 13f), style = Stroke(2.4f))
    drawLine(color, Offset(12f, 13f), Offset(12f, 7.5f), 2.4f, StrokeCap.Round)
    drawLine(color, Offset(9f, 2f), Offset(15f, 2f), 2.4f, StrokeCap.Round)
}

internal fun DrawScope.glyphHeart(color: Color, filled: Boolean) {
    val path = Path().apply {
        moveTo(12f, 21f)
        cubicTo(4f, 15f, 2f, 12f, 2f, 8.5f)
        cubicTo(2f, 5.5f, 4.3f, 3.5f, 7f, 3.5f)
        cubicTo(9.2f, 3.5f, 11f, 4.8f, 12f, 6.5f)
        cubicTo(13f, 4.8f, 14.8f, 3.5f, 17f, 3.5f)
        cubicTo(19.7f, 3.5f, 22f, 5.5f, 22f, 8.5f)
        cubicTo(22f, 12f, 20f, 15f, 12f, 21f)
        close()
    }
    if (filled) drawPath(path, color)
    drawPath(path, color, style = Stroke(2.2f, join = StrokeJoin.Round))
}

internal fun starPath(cx: Float, cy: Float, outer: Float, inner: Float = 0.44f, points: Int = 5): Path {
    val path = Path()
    for (i in 0 until points * 2) {
        val r = if (i % 2 == 0) outer else outer * inner
        val angle = -PI / 2 + i * PI / points
        val x = cx + (cos(angle) * r).toFloat()
        val y = cy + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

internal fun DrawScope.glyphStar(color: Color) {
    val path = starPath(12f, 13f, 11.5f)
    drawPath(path, color)
    drawPath(path, color, style = Stroke(1.5f, join = StrokeJoin.Round))
}

internal fun DrawScope.glyphSun(color: Color) {
    drawCircle(color, 5f, Offset(12f, 12f))
    for (ray in 0 until 8) {
        val angle = ray * PI / 4
        val from = Offset(12f + (cos(angle) * 8f).toFloat(), 12f + (sin(angle) * 8f).toFloat())
        val to = Offset(12f + (cos(angle) * 11f).toFloat(), 12f + (sin(angle) * 11f).toFloat())
        drawLine(color, from, to, 2.2f, StrokeCap.Round)
    }
}

internal fun DrawScope.glyphLeaf(color: Color) {
    val path = Path().apply {
        moveTo(4f, 20f)
        cubicTo(3f, 9f, 11f, 3f, 21f, 3f)
        cubicTo(21f, 13f, 15f, 21f, 4f, 20f)
        close()
    }
    drawPath(path, color)
    drawLine(Color.White, Offset(6f, 18f), Offset(15f, 9f), 1.6f, StrokeCap.Round)
}

internal fun DrawScope.glyphWind(color: Color) {
    val path = Path().apply {
        moveTo(3f, 9f); lineTo(14f, 9f); cubicTo(18f, 9f, 18f, 4f, 14.5f, 4f)
        moveTo(3f, 14f); lineTo(19f, 14f); cubicTo(23f, 14f, 23f, 19f, 19f, 19f)
        moveTo(3f, 19f); lineTo(10f, 19f)
    }
    drawPath(path, color, style = Stroke(2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.glyphTarget(color: Color) {
    drawCircle(color, 9f, Offset(12f, 12f), style = Stroke(2f))
    drawCircle(color, 4.5f, Offset(12f, 12f), style = Stroke(2f))
    drawCircle(color, 1.6f, Offset(12f, 12f))
}
