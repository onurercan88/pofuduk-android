package com.pofuduk.app.quiz

import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.pofuduk.app.ui.squish
import com.pofuduk.app.ui.accentBrush
import com.pofuduk.app.ui.IconLabel
import com.pofuduk.app.ui.PofudukIcons
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.quiz.QuizQuestion
import com.pofuduk.core.quiz.QuizResultViewModel
import com.pofuduk.core.quiz.QuizTimerUrgency
import com.pofuduk.core.quiz.QuizUiState
import com.pofuduk.core.speech.TextRange
import kotlin.math.sin

/**
 * Colours of right, wrong and "hurry up", readable on the light and the dark cards.
 * Always paired with an icon and words: colour alone never carries the meaning.
 */
object QuizColors {
    val success: Color @Composable get() = pick(Color(0.05f, 0.42f, 0.19f), Color(0.48f, 0.88f, 0.58f))
    val warning: Color @Composable get() = pick(Color(0.60f, 0.32f, 0.0f), Color(1.0f, 0.72f, 0.30f))
    val danger: Color @Composable get() = pick(Color(0.70f, 0.07f, 0.09f), Color(1.0f, 0.55f, 0.52f))

    @Composable
    private fun pick(light: Color, dark: Color) = if (LocalPalette.current.isDark) dark else light
}

/** From this font scale on, things side by side go under each other. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** The main action of a screen. */
@Composable
fun QuizPrimaryButton(text: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Button(
        onClick = onClick,
        interactionSource = interaction,
        modifier = Modifier
            .fillMaxWidth()
            .squish(interaction, pressedScale = 0.97f)
            .heightIn(min = 50.dp)
            .shadow(6.dp, shape, ambientColor = palette.accent, spotColor = palette.accent)
            .background(accentBrush(palette.accent), shape),
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = palette.inkInverse),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) { Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
fun QuizSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val palette = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().squish(interaction, pressedScale = 0.97f).heightIn(min = 48.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.5.dp, palette.accent),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.surfaceStrong, contentColor = palette.ink,
            disabledContainerColor = palette.surfaceStrong, disabledContentColor = palette.ink,
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** [text] with the word Pofuduk is saying marked (the home screen's marking). */
@Composable
fun quizMarked(text: String, word: TextRange?): AnnotatedString {
    val highlight = LocalPalette.current.highlight.copy(alpha = 0.55f)
    return buildAnnotatedString {
        append(text)
        if (word != null && word.location >= 0 && word.location + word.length <= text.length) {
            addStyle(SpanStyle(background = highlight), word.location, word.location + word.length)
        }
    }
}

enum class QuizMark { PLAIN, CORRECT, WRONG }

/** One option: its letter and text, and after the answer whether it was right. */
@Composable
fun QuizOptionRow(
    letter: String,
    text: String,
    mark: QuizMark = QuizMark.PLAIN,
    /** Pofuduk is reading this option: an outline, and the word being said. */
    isBeingRead: Boolean = false,
    spokenWord: TextRange? = null,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalPalette.current
    val color = if (mark == QuizMark.CORRECT) QuizColors.success else QuizColors.danger
    val spoken = "$letter şıkkı: $text" + when (mark) {
        QuizMark.PLAIN -> ""
        QuizMark.CORRECT -> ". Doğru cevap"
        QuizMark.WRONG -> ". Senin cevabın, yanlış"
    }
    // The outline is drawn inside the row: reading must not move anything under the player's finger.
    val outline = when {
        mark != QuizMark.PLAIN -> BorderStroke(3.dp, color)
        isBeingRead -> BorderStroke(2.5.dp, palette.accent)
        else -> BorderStroke(1.dp, palette.surfaceStroke)
    }
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        shape = shape,
        color = palette.surfaceStrong,
        border = outline,
    ) {
        Row(
            Modifier.padding(12.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.defaultMinSize(34.dp, 34.dp).background(palette.ink, CircleShape).padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) { Text(letter, color = palette.inkInverse, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(quizMarked(text, spokenWord), color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (mark != QuizMark.PLAIN) {
                    IconLabel(
                        if (mark == QuizMark.CORRECT) PofudukIcons.Check else PofudukIcons.Cross,
                        if (mark == QuizMark.CORRECT) "Doğru cevap" else "Senin cevabın (yanlış)",
                        color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/** The short scientific explanation and where it comes from. */
@Composable
fun QuizExplanationCard(question: QuizQuestion, spokenWord: TextRange? = null) {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current
    HomeCard {
        IconLabel(
            PofudukIcons.Bulb, "Neden?", palette.ink, Modifier.semantics(mergeDescendants = true) { heading() },
            fontSize = 17.sp, iconColor = QuizColors.warning,
        )
        Text(quizMarked(question.explanation, spokenWord), color = palette.ink, fontSize = 16.sp, lineHeight = 22.sp)
        question.sourceLink?.let { link ->
            QuizSourceLink(question.sourceName) { runCatching { uri.openUri(link.toString()) } }
        }
    }
}

@Composable
fun QuizSourceLink(sourceName: String, onClick: () -> Unit) {
    val accent = LocalPalette.current.accent
    Row(
        Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Kaynak: $sourceName", color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
        Icon(PofudukIcons.External, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
    }
}

/** Words of Pofuduk's that are nowhere else on the screen (the joker, the champion). */
@Composable
fun QuizMessageCard(text: String, spokenWord: TextRange? = null) {
    HomeCard {
        Text(
            quizMarked(text, spokenWord), color = LocalPalette.current.ink, fontSize = 16.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * The seconds left, large, with a bar and a warning in words and an icon as they run out. [slim]: the same in a low bar,
 * for the place above the page.
 */
@Composable
fun QuizCountdown(state: QuizUiState, slim: Boolean = false) {
    val palette = LocalPalette.current
    val urgency = state.urgency
    val color = when (urgency) {
        QuizTimerUrgency.CALM -> palette.accent
        QuizTimerUrgency.HALFWAY, QuizTimerUrgency.ATTENTION -> QuizColors.warning
        QuizTimerUrgency.CRITICAL -> QuizColors.danger
    }
    val (icon, warning) = when {
        state.isCountdownWaiting -> PofudukIcons.SpeakerOn to "Okuma bitince başlar"
        urgency == QuizTimerUrgency.CALM -> PofudukIcons.Stopwatch to "saniye"
        urgency == QuizTimerUrgency.HALFWAY -> PofudukIcons.Hourglass to "Sürenin yarısı geçti"
        urgency == QuizTimerUrgency.ATTENTION -> PofudukIcons.Exclamation to "Son 10 saniye!"
        else -> PofudukIcons.Warning to "Son 5 saniye!"
    }
    val urgent = urgency >= QuizTimerUrgency.ATTENTION
    val fraction by animateFloatAsState(
        state.fractionLeft.toFloat(), if (rememberReduceMotion()) snap() else tween(200, easing = LinearEasing), label = "time",
    )
    if (slim) {
        SlimCountdown(state, fraction, color, icon, warning)
        return
    }
    // The warnings grow, the card does not: the options must not move while the player aims at one. The hidden
    // texts hold the room of the largest digits and the longest, largest warning.
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text("00", fontSize = 56.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.alpha(0f).clearAndSetSemantics {})
            Text(
                "${state.secondsLeft}",
                color = color, fontSize = if (urgency == QuizTimerUrgency.CRITICAL) 56.sp else 46.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "Kalan süre ${state.secondsLeft} saniye" },
            )
        }
        Box(Modifier.fillMaxWidth().height(12.dp).background(palette.ink.copy(alpha = 0.15f), CircleShape)) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(color, CircleShape))
        }
        Box(contentAlignment = Alignment.Center) {
            // The hidden line holds the room of the largest warning.
            CountdownLine(
                PofudukIcons.Hourglass, "Sürenin yarısı geçti", Color.Transparent, 17.sp, FontWeight.Bold,
                Modifier.alpha(0f).clearAndSetSemantics {},
            )
            CountdownLine(
                icon, warning,
                if (urgency >= QuizTimerUrgency.HALFWAY) color else palette.inkSecondary,
                if (urgent) 17.sp else 13.sp,
                if (urgent) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = warning
                    // TalkBack says the last ten and five seconds by itself.
                    if (urgent) liveRegion = LiveRegionMode.Assertive
                },
            )
        }
    }
}

/** Its text grows only so far that the bar stays low: with large text the question and the options need the room. */
@Suppress("DEPRECATION")
@Composable
private fun SlimCountdown(state: QuizUiState, fraction: Float, color: Color, icon: ImageVector, warning: String) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    val view = LocalView.current
    val calm = state.urgency == QuizTimerUrgency.CALM
    val urgent = state.urgency >= QuizTimerUrgency.ATTENTION
    val time = "Kalan süre ${state.secondsLeft} saniye"
    // TalkBack says the last ten and five seconds by itself. As a live region this one element would say every second.
    LaunchedEffect(urgent, warning) { if (urgent) view.announceForAccessibility(warning) }
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .clearAndSetSemantics { contentDescription = if (calm && !state.isCountdownWaiting) time else "$time. $warning" }
                .background(palette.surfaceStrong.copy(alpha = 1f), RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                // Holds the room of two digits, so that nothing moves at 9.
                Text("00", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.alpha(0f))
                Text("${state.secondsLeft}", color = color, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(10.dp).background(palette.ink.copy(alpha = 0.15f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(color, CircleShape))
                }
                CountdownLine(
                    icon, warning, if (calm) palette.inkSecondary else color, 13.sp,
                    if (urgent) FontWeight.Bold else FontWeight.Medium, Modifier, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CountdownLine(
    icon: ImageVector,
    text: String,
    color: Color,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(
            text, color = color, fontSize = fontSize, fontWeight = fontWeight, textAlign = TextAlign.Center,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Pofuduk in the quiz: restless in the last ten seconds, more so in the last five. */
@Composable
fun QuizMascot(
    appearance: CharacterAppearance,
    size: Dp,
    description: String,
    urgency: QuizTimerUrgency = QuizTimerUrgency.CALM,
) {
    val critical = urgency == QuizTimerUrgency.CRITICAL
    val swing = when {
        rememberReduceMotion() -> 0f
        critical -> 11f
        urgency == QuizTimerUrgency.ATTENTION -> 4f
        else -> 0f
    }
    Box(Modifier.clearAndSetSemantics { contentDescription = description; role = Role.Image }) {
        // A new swing starts its own animation.
        key(swing) {
            val angle = if (swing == 0f) {
                0f
            } else {
                val transition = rememberInfiniteTransition(label = "swing")
                val value by transition.animateFloat(
                    -swing, swing, infiniteRepeatable(tween(if (critical) 140 else 400), RepeatMode.Reverse), label = "angle",
                )
                value
            }
            CharacterView(
                appearance,
                Modifier.graphicsLayer {
                    rotationZ = angle
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    val grown = if (critical && angle > 0) 1.08f else 1f
                    scaleX = grown
                    scaleY = grown
                },
                size = size,
                showsEffects = false,
            )
        }
        val marks = when (urgency) {
            QuizTimerUrgency.CRITICAL -> 2
            QuizTimerUrgency.ATTENTION -> 1
            else -> 0
        }
        val danger = QuizColors.danger
        Row(Modifier.align(Alignment.TopEnd)) {
            repeat(marks) {
                Icon(PofudukIcons.Exclamation, contentDescription = null, tint = danger, modifier = Modifier.size(size * 0.22f))
            }
        }
    }
}

/**
 * Falling confetti for a won game and a right final answer. With "remove animations" there is none: standing still,
 * the pieces would stay on top of the text.
 */
@Composable
fun QuizConfetti(modifier: Modifier = Modifier) {
    if (rememberReduceMotion()) return
    var time by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { time = it / 1000.0 } }
    val colors = listOf(Color.Yellow, Color(0xFFFF2D55), Color(0xFF00C7BE), Color(0xFFFF9500), Color(0xFF32ADE6), Color(0xFFAF52DE))
    Canvas(modifier.clearAndSetSemantics {}) {
        val width = maxOf(1f, size.width)
        val height = maxOf(1f, size.height)
        for (i in 0 until 70) {
            val speed = (40 + (i * 37) % 70) * density
            val x = (i * 61 * density) % width + sin(time * 1.5 + i).toFloat() * 12 * density
            val y = ((i * 97 * density + time * speed) % height).toFloat()
            withTransform({
                translate(x, y)
                rotate(((time * 2 + i) * 57.2958 % 360).toFloat(), Offset.Zero)
            }) {
                drawRect(colors[i % colors.size].copy(alpha = 0.9f), Offset(-4 * density, -2.5f * density), Size(8 * density, 5 * density))
            }
        }
    }
}

/** Name and value pairs; the value goes under the name with large text. */
@Composable
fun QuizStatRows(rows: List<QuizResultViewModel.Row>) {
    val palette = LocalPalette.current
    val large = isLargeText()
    HomeCard {
        rows.forEach { row ->
            val merged = Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics(mergeDescendants = true) {}
            if (large) {
                Column(merged) {
                    Text(row.title, color = palette.ink, fontSize = 16.sp)
                    Text(row.value, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Row(merged, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.title, color = palette.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(row.value, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
