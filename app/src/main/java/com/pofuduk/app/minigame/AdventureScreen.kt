package com.pofuduk.app.minigame

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukTheme
import com.pofuduk.core.minigame.WeatherAdventureController
import com.pofuduk.core.minigame.WeatherAdventureLevel
import com.pofuduk.core.minigame.WeatherAdventureResult
import com.pofuduk.core.minigame.WeatherAdventureStage
import com.pofuduk.core.minigame.WeatherAdventureTexts
import com.pofuduk.core.minigame.WeatherAdventureUiState
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack
import kotlin.math.abs

/**
 * The mini game where Pofuduk was: the bar, the field with its cards, and the two arrow buttons. The bar and the
 * buttons keep their space in every state, so the field never changes size mid-game.
 */
@Composable
fun AdventureScreen(
    controller: WeatherAdventureController,
    state: WeatherAdventureUiState,
    feedback: AdventureFeedback,
    modifier: Modifier = Modifier,
) {
    val stage = state.stage
    // Back pauses a running game; from the pause card it closes the card; elsewhere it goes home.
    BackHandler {
        when (stage) {
            WeatherAdventureStage.COUNTDOWN, WeatherAdventureStage.PLAYING -> controller.pause()
            WeatherAdventureStage.PAUSED -> controller.resume()
            else -> controller.quit()
        }
    }
    PortraitWhileShown()
    val view = LocalView.current
    DisposableEffect(feedback, view) {
        feedback.attach(view)
        onDispose { feedback.attach(null) }
    }

    // The game's sky is always light, and so is what sits on it.
    PofudukTheme(forceLight = true) {
        Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hud(controller, state)
            Field(controller, state, Modifier.weight(1f).fillMaxWidth())
            val showsArrows = stage == WeatherAdventureStage.COUNTDOWN || stage == WeatherAdventureStage.PLAYING ||
                stage == WeatherAdventureStage.PAUSED
            Row(
                Modifier
                    .fillMaxWidth()
                    .alpha(if (showsArrows) 1f else 0f)
                    .then(if (showsArrows) Modifier else Modifier.clearAndSetSemantics {}),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LaneButton(-1, "Sola git", enabled = showsArrows, Modifier.weight(1f)) { controller.move(-1) }
                LaneButton(1, "Sağa git", enabled = showsArrows, Modifier.weight(1f)) { controller.move(1) }
            }
        }
    }
}

/** The game is made for an upright phone (as on iOS). */
@Composable
private fun PortraitWhileShown() {
    val activity = LocalContext.current.activity() ?: return
    DisposableEffect(activity) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose {
            // Not while the activity is recreated by this very request: that would turn it back and forth.
            if (!activity.isChangingConfigurations) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

// The field

@Composable
private fun Field(controller: WeatherAdventureController, state: WeatherAdventureUiState, modifier: Modifier) {
    val reducesMotion = rememberReduceMotion()
    val scene = remember(controller) { AdventureScene() }
    DisposableEffect(controller, scene) {
        controller.onReset = scene::reset
        controller.onEvents = { scene.show(it, controller.engine?.playerX ?: 1.0, reducesMotion) }
        onDispose {
            controller.onReset = {}
            controller.onEvents = {}
        }
    }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controller, scene) {
        var last = 0L
        while (true) {
            withFrameNanos { time ->
                val seconds = if (last == 0L) 0.0 else ((time - last) / 1e9).coerceIn(0.0, 0.1)
                last = time
                controller.frame(time / 1e9)
                scene.advance(seconds, controller.stage, controller.engine?.level ?: WeatherAdventureLevel.EASY, reducesMotion)
                frame = time
            }
        }
    }

    val shape = RoundedCornerShape(28.dp)
    var shapeOfField by remember { mutableStateOf<Float?>(null) }
    Box(
        modifier
            .clip(shape)
            .border(2.dp, Color.White.copy(alpha = 0.85f), shape)
            .onSizeChanged { size ->
                if (size.width <= 0 || size.height <= 0) return@onSizeChanged
                controller.fieldChanged(size.width.toDouble(), size.height.toDouble())
                // A window of another shape mid-game (split screen, an unfolded phone): stop and let them look.
                val aspect = size.height.toFloat() / size.width
                if (shapeOfField?.let { abs(aspect - it) / it > 0.05f } == true) controller.pause()
                shapeOfField = aspect
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            frame // read, so every frame is drawn
            with(scene) { draw(controller, state.isSpeaking, reducesMotion) }
        }
        // Swipes: one swipe, one lane.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(controller) {
                    val threshold = 22.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var handled = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val moved = change.position - down.position
                            if (!handled && abs(moved.x) > threshold && abs(moved.x) > abs(moved.y)) {
                                handled = true
                                controller.move(if (moved.x < 0) -1 else 1)
                            }
                            if (handled) change.consume()
                        }
                    }
                }
                .semantics { contentDescription = WeatherAdventureTexts.FIELD_DESCRIPTION },
        )
        // Around Pofuduk a swipe that starts at the screen's edge is a lane change, not the system's "back" (the
        // system lets an app keep at most 200 dp of each edge). Higher up, "back" still pauses the game.
        if (state.stage == WeatherAdventureStage.PLAYING) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp).systemGestureExclusion())
        }
        StageOverlay(controller, state, reducesMotion)
    }
}

@Composable
private fun StageOverlay(controller: WeatherAdventureController, state: WeatherAdventureUiState, reducesMotion: Boolean) {
    when (state.stage) {
        // Pofuduk stays in view below the card.
        WeatherAdventureStage.GAME_READY -> Box(Modifier.fillMaxSize().padding(bottom = 90.dp), Alignment.TopCenter) {
            ReadyCard(controller, state)
        }
        WeatherAdventureStage.COUNTDOWN -> state.countdownLabel?.let { Countdown(it, reducesMotion) }
        WeatherAdventureStage.PAUSED -> Box(Modifier.fillMaxSize(), Alignment.Center) { PauseCard(controller) }
        WeatherAdventureStage.GAME_OVER, WeatherAdventureStage.VICTORY -> state.result?.let {
            Box(Modifier.fillMaxSize(), Alignment.TopCenter) { ResultCard(controller, state, it) }
        }
        WeatherAdventureStage.PLAYING, WeatherAdventureStage.NORMAL_HOME, WeatherAdventureStage.INVITATION -> Unit
    }
}

@Composable
private fun Countdown(label: String, reducesMotion: Boolean) {
    // The size does not follow the font scale: the number is a picture here.
    val size = with(LocalDensity.current) { (if (label.length > 2) 54 else 96).dp.toSp() }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        key(label) {
            val grow = remember { Animatable(if (reducesMotion) 1f else 0.5f) }
            LaunchedEffect(Unit) {
                grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
            }
            Text(
                label,
                modifier = Modifier.scale(grow.value),
                style = TextStyle(
                    fontSize = size, fontWeight = FontWeight.Black, color = AdventureArt.ACCENT,
                    shadow = Shadow(Color.White, blurRadius = 24f),
                ),
                maxLines = 1,
            )
        }
    }
}

// Cards

/** The card the start, pause and result screens sit on; scrolls only when it has to (small phone, large text). */
@Composable
private fun AdventureCard(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Surface(
        modifier = Modifier.padding(12.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = palette.surfaceStrong,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun AdventureButton(title: String, modifier: Modifier = Modifier, prominent: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), // two fit side by side without wrapping
        colors = ButtonDefaults.buttonColors(
            containerColor = if (prominent) palette.accent else palette.accent.copy(alpha = 0.14f),
            contentColor = if (prominent) palette.inkInverse else palette.accent,
        ),
    ) { Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}

/** All sentences at once with the spoken word marked, so nothing moves or changes size while Pofuduk reads. */
@Composable
internal fun AdventureSpokenText(
    sentences: List<String>,
    track: SubtitleTrack,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
) {
    val palette = LocalPalette.current
    val text = sentences.joinToString(" ")
    val index = track.currentIndex
    val word = track.wordRange
    val start = if (track.sentences == sentences && track.status == PlaybackStatus.SPEAKING && index != null && word != null) {
        sentences.take(index).sumOf { it.length + 1 } + word.location
    } else {
        -1
    }
    val shown = buildAnnotatedString {
        val end = start + (word?.length ?: 0)
        if (start < 0 || end <= start || end > text.length) {
            append(text)
        } else {
            append(text.substring(0, start))
            withStyle(SpanStyle(background = palette.highlight.copy(alpha = 0.55f))) { append(text.substring(start, end)) }
            append(text.substring(end))
        }
    }
    Text(
        shown, modifier = modifier, color = palette.ink, fontSize = fontSize, lineHeight = fontSize * 1.35f,
        fontWeight = FontWeight.SemiBold, textAlign = textAlign,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text, color = LocalPalette.current.ink, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
    )
}

/** Start screen: Pofuduk's message and the rules. */
@Composable
private fun ReadyCard(controller: WeatherAdventureController, state: WeatherAdventureUiState) {
    val palette = LocalPalette.current
    AdventureCard {
        CardTitle(WeatherAdventureTexts.TITLE)
        AdventureSpokenText(WeatherAdventureTexts.ready, state.track, 16.sp)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (rule in WeatherAdventureTexts.rules) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Canvas(Modifier.size(18.dp)) {
                        when (rule.icon) {
                            WeatherAdventureTexts.RuleIcon.SWIPE -> swipeIcon(palette.accent)
                            WeatherAdventureTexts.RuleIcon.BOLT -> boltIcon(palette.accent)
                            WeatherAdventureTexts.RuleIcon.STAR -> starIcon(palette.accent)
                            WeatherAdventureTexts.RuleIcon.UMBRELLA -> umbrellaIcon(palette.accent, filled = true)
                            WeatherAdventureTexts.RuleIcon.HEART -> heartIcon(palette.accent, filled = true)
                        }
                    }
                    Text(rule.text, color = palette.ink, fontSize = 15.sp, lineHeight = 20.sp)
                }
            }
        }
        AdventureButton(WeatherAdventureTexts.START_BUTTON, Modifier.fillMaxWidth()) { controller.play() }
        AdventureButton(WeatherAdventureTexts.HOME_BUTTON, Modifier.fillMaxWidth(), prominent = false) { controller.quit() }
    }
}

@Composable
private fun PauseCard(controller: WeatherAdventureController) {
    AdventureCard {
        CardTitle(WeatherAdventureTexts.PAUSE_TITLE)
        AdventureButton(WeatherAdventureTexts.RESUME_BUTTON, Modifier.fillMaxWidth()) { controller.resume() }
        AdventureButton(WeatherAdventureTexts.QUIT_BUTTON, Modifier.fillMaxWidth(), prominent = false) { controller.quit() }
    }
}

/** Short (figures in two columns, buttons side by side), so Pofuduk is seen cheering or sad below it. */
@Composable
private fun ResultCard(controller: WeatherAdventureController, state: WeatherAdventureUiState, result: WeatherAdventureResult) {
    val palette = LocalPalette.current
    val isLarge = LocalDensity.current.fontScale >= 1.5f
    AdventureCard {
        AdventureSpokenText(WeatherAdventureTexts.resultMessage(result.outcome), state.track, 16.sp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Text("${result.score}", color = palette.accent, fontSize = 36.sp, fontWeight = FontWeight.Black)
            Text("Toplam puan", color = palette.inkSecondary, fontSize = 13.sp)
        }
        if (result.isNewRecord) {
            Text(
                "🏆 ${WeatherAdventureTexts.NEW_RECORD}", color = palette.inkInverse, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.background(palette.accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        val figures = listOf(
            "Yıldız" to "${result.stars}",
            "Güneş" to "${result.suns}",
            "Kalan can" to "${result.livesLeft}",
            "Kaybedilen can" to "${result.livesLost}",
            "Kullanılan kalkan" to "${result.shieldsUsed}",
            "Hayatta kalınan süre" to "${result.survivedSeconds} sn",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            for (pair in figures.chunked(if (isLarge) 1 else 2)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((name, value) in pair) Figure(name, value, Modifier.weight(1f))
                }
            }
        }
        Figure("En yüksek skor", "${result.bestScore}", Modifier.fillMaxWidth())
        if (isLarge) {
            AdventureButton(WeatherAdventureTexts.PLAY_AGAIN_BUTTON, Modifier.fillMaxWidth()) { controller.play() }
            AdventureButton(WeatherAdventureTexts.HOME_BUTTON, Modifier.fillMaxWidth(), prominent = false) { controller.quit() }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdventureButton(WeatherAdventureTexts.PLAY_AGAIN_BUTTON, Modifier.weight(1f).fillMaxHeight()) { controller.play() }
                AdventureButton(WeatherAdventureTexts.HOME_BUTTON, Modifier.weight(1f).fillMaxHeight(), prominent = false) { controller.quit() }
            }
        }
    }
}

@Composable
private fun Figure(name: String, value: String, modifier: Modifier) {
    val palette = LocalPalette.current
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(name, color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

// The bar and the buttons

/** Above the field: time, lives, points, shield and the pause button. */
@Composable
private fun Hud(controller: WeatherAdventureController, state: WeatherAdventureUiState) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    // The bar has to fit on one line above the field; the cards below grow with the text size.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Chip("Kalan süre: ${state.secondsLeft} saniye") {
                Canvas(Modifier.size(15.dp)) { timerIcon(palette.ink) }
                Number("${state.secondsLeft}", 20)
            }
            Chip("Can: ${state.lives}") {
                repeat(state.maxLives) { index ->
                    Canvas(Modifier.size(15.dp)) { heartIcon(Color(0.82f, 0.16f, 0.34f), filled = index < state.lives) }
                }
            }
            Chip("Puan: ${state.score}") {
                Canvas(Modifier.size(15.dp)) { starIcon(Color(0.8f, 0.52f, 0f)) }
                Number("${state.score}", 28)
            }
            Chip(if (state.hasShield) "Kalkan: var" else "Kalkan: yok") {
                Canvas(Modifier.size(17.dp)) {
                    umbrellaIcon(if (state.hasShield) palette.accent else palette.inkSecondary, filled = state.hasShield)
                }
            }
            Spacer(Modifier.weight(1f))
            val canPause = state.stage == WeatherAdventureStage.COUNTDOWN || state.stage == WeatherAdventureStage.PLAYING
            // A light disc like the figures', so it can be found on the dark night screen too.
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceStrong)
                    .semantics { contentDescription = "Duraklat"; role = Role.Button }
                    .then(
                        if (canPause) {
                            Modifier
                                .pointerInput(controller) {
                                    awaitEachGesture {
                                        awaitFirstDown()
                                        if (waitForUpOrCancellation() != null) controller.pause()
                                    }
                                }
                                .semantics { onClick { controller.pause(); true } }
                        } else {
                            Modifier
                        },
                    ),
                Alignment.Center,
            ) {
                Canvas(Modifier.size(16.dp)) { pauseIcon(palette.accent.copy(alpha = if (canPause) 1f else 0.35f)) }
            }
        }
    }
}

@Composable
private fun Chip(label: String, content: @Composable () -> Unit) {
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
private fun Number(text: String, minWidth: Int) {
    Text(
        text, color = LocalPalette.current.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.widthIn(min = minWidth.dp),
    )
}

/** A wide arrow button that acts as soon as the finger touches it. */
@Composable
private fun LaneButton(direction: Int, label: String, enabled: Boolean, modifier: Modifier, action: () -> Unit) {
    val palette = LocalPalette.current
    val act by rememberUpdatedState(action)
    var isDown by remember { mutableStateOf(false) }
    Box(
        modifier
            .sizeIn(minHeight = 58.dp)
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
            scale(direction.toFloat(), 1f, center) { arrowIcon(Color.White) }
        }
    }
}

// Small icons, drawn in a 24×24 box.

private fun DrawScope.icon(block: DrawScope.() -> Unit) = scale(size.minDimension / 24f, Offset.Zero) { block() }

private fun DrawScope.arrowIcon(color: Color) = icon {
    val path = Path().apply { moveTo(3f, 12f); lineTo(21f, 12f); moveTo(13f, 4f); lineTo(21f, 12f); lineTo(13f, 20f) }
    drawPath(path, color, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.swipeIcon(color: Color) = icon {
    val path = Path().apply {
        moveTo(3f, 12f); lineTo(21f, 12f)
        moveTo(7f, 7f); lineTo(2f, 12f); lineTo(7f, 17f)
        moveTo(17f, 7f); lineTo(22f, 12f); lineTo(17f, 17f)
    }
    drawPath(path, color, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.pauseIcon(color: Color) = icon {
    drawRoundRect(color, Offset(4f, 2f), Size(6f, 20f), CornerRadius(2f, 2f))
    drawRoundRect(color, Offset(14f, 2f), Size(6f, 20f), CornerRadius(2f, 2f))
}

private fun DrawScope.timerIcon(color: Color) = icon {
    drawCircle(color, 9f, Offset(12f, 13f), style = Stroke(2.4f))
    drawLine(color, Offset(12f, 13f), Offset(12f, 7.5f), 2.4f, StrokeCap.Round)
    drawLine(color, Offset(9f, 2f), Offset(15f, 2f), 2.4f, StrokeCap.Round)
}

private fun DrawScope.heartIcon(color: Color, filled: Boolean) = icon {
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

private fun DrawScope.starIcon(color: Color) = icon {
    val path = AdventureArt.star(12f, 13f, 11.5f, 0.44f)
    drawPath(path, color)
    drawPath(path, color, style = Stroke(1.5f, join = StrokeJoin.Round))
}

private fun DrawScope.boltIcon(color: Color) = icon { drawPath(AdventureArt.boltPath(3f, 1f, 18f, 22f), color) }

private fun DrawScope.umbrellaIcon(color: Color, filled: Boolean) = icon {
    val canopy = Path().apply {
        moveTo(2f, 12f)
        arcTo(Rect(2f, 3f, 22f, 21f), 180f, 180f, forceMoveTo = false)
        close()
    }
    if (filled) drawPath(canopy, color)
    drawPath(canopy, color, style = Stroke(2.2f, join = StrokeJoin.Round))
    val handle = Path().apply { moveTo(12f, 12f); lineTo(12f, 19f); quadraticTo(12f, 22.5f, 8.5f, 20.5f) }
    drawPath(handle, color, style = Stroke(2.2f, cap = StrokeCap.Round))
}
