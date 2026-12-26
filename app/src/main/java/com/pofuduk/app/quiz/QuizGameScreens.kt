package com.pofuduk.app.quiz

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.pofuduk.app.ui.IconLabel
import com.pofuduk.app.ui.PofudukIcons
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.character.rememberReduceMotion
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.quiz.QuizController
import com.pofuduk.core.quiz.QuizPhase
import com.pofuduk.core.quiz.QuizResult
import com.pofuduk.core.quiz.QuizResultViewModel
import com.pofuduk.core.quiz.QuizScoringEngine
import com.pofuduk.core.quiz.QuizSession
import com.pofuduk.core.quiz.QuizSpokenLine
import com.pofuduk.core.quiz.QuizTexts
import com.pofuduk.core.quiz.QuizUiState

/** One screen of the quiz: centred and scrollable. [above] keeps its place while the rest scrolls. */
@Composable
fun QuizPage(above: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        above?.invoke()
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** The big line of a result screen, led by its symbol. */
@Composable
private fun QuizTitle(icon: ImageVector, text: String, color: Color, fontSize: TextUnit) {
    Row(
        Modifier.semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
        Text(
            text, color = color, fontSize = fontSize, lineHeight = fontSize * 1.2f, fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** A question being asked: Pofuduk, the countdown, the four options and the joker. */
@Composable
fun QuizQuestionScreen(controller: QuizController, state: QuizUiState, session: QuizSession) {
    val palette = LocalPalette.current
    // On screen: read aloud, or else counted down at once (a redraw restarts neither).
    LaunchedEffect(session.current.id) { controller.questionAppeared() }
    // With large text the page is long: the seconds stay above it, so that they are in sight while the options are read.
    val large = isLargeText()
    QuizPage(above = if (large) { { QuizCountdown(state, slim = true) } } else null) {
        QuizHeader(session)
        if (session.isFinalQuestion) QuizFinalBanner()

        val mascot = @Composable {
            QuizMascot(state.appearance, size = 96.dp, description = "Pofuduk cevabını bekliyor", urgency = state.urgency)
        }
        if (large) {
            mascot()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                mascot()
                // On a card: the warning colours are too pale for small text on the bare background.
                HomeCard(Modifier.weight(1f)) { QuizCountdown(state) }
            }
        }

        HomeCard {
            // Read aloud, the words are marked here and in the options; nothing is written twice.
            Text(
                quizMarked(session.current.question, state.mark(session.current.question, QuizSpokenLine.Place.Question)),
                color = palette.ink, fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().semantics { heading() },
            )
        }

        session.current.options.forEachIndexed { position, option ->
            if (option.id !in session.removedOptionIds) {
                val place = QuizSpokenLine.Place.Option(option.id)
                QuizOptionRow(
                    QuizTexts.letter(position), option.text,
                    isBeingRead = state.isReading(place),
                    spokenWord = state.mark(option.text, place),
                    onClick = { controller.choose(option.id) },
                )
            }
        }

        QuizSecondaryButton(
            if (session.jokerUsed) QuizTexts.JOKER_SPENT else QuizTexts.JOKER_AVAILABLE,
            icon = if (session.jokerUsed) PofudukIcons.Check else PofudukIcons.HalfCircle,
            onClick = controller::useJoker,
            enabled = session.canUseJoker,
            modifier = Modifier.alpha(if (session.jokerUsed) 0.65f else 1f),
        )

        // Last on the screen, so that its going away moves nothing.
        if (session.jokerUsed && (state.isCheeringJoker || state.isReading(QuizSpokenLine.Place.Message))) {
            QuizMessageCard(QuizTexts.JOKER_MESSAGE, state.mark(QuizTexts.JOKER_MESSAGE, QuizSpokenLine.Place.Message))
        }
    }
}

/** "Soru 4 / 15", the level and the points of this round. */
@Composable
private fun QuizHeader(session: QuizSession) {
    val palette = LocalPalette.current
    val number = "Soru ${session.number} / ${session.questions.size}"
    val score = "Puan: ${QuizTexts.number(session.score)}"
    val level = session.current.difficultyLevel
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isLargeText()) {
            Text(number, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(score, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        } else {
            Row(Modifier.fillMaxWidth()) {
                Text(number, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(score, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        IconLabel(
            if (session.isFinalQuestion) PofudukIcons.Star else PofudukIcons.BarChart,
            "${level.turkishName} · ${QuizTexts.number(QuizScoringEngine.points(level))} puan",
            palette.inkInverse,
            Modifier.background(palette.accent, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

/** The last question looks like an occasion. */
@Composable
private fun QuizFinalBanner() {
    val scale = if (rememberReduceMotion()) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "final")
        val value by transition.animateFloat(
            1f, 1.07f, infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "scale",
        )
        value
    }
    val gold = Color(0.14f, 0.10f, 0.02f)
    Row(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(Color(1.0f, 0.84f, 0.36f), RoundedCornerShape(22.dp))
            .padding(horizontal = 26.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = "Final sorusu"; heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(PofudukIcons.Sparkles, contentDescription = null, tint = gold, modifier = Modifier.size(24.dp))
        Text("FİNAL", color = gold, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Icon(PofudukIcons.Sparkles, contentDescription = null, tint = gold, modifier = Modifier.size(24.dp))
    }
}

/** After a right answer: the points, the explanation and the way on. */
@Composable
fun QuizCorrectScreen(controller: QuizController, state: QuizUiState, session: QuizSession) {
    val palette = LocalPalette.current
    val points = (session.phase as? QuizPhase.Correct)?.points ?: 0
    Box(Modifier.fillMaxSize()) {
        QuizPage {
            QuizHeader(session)
            QuizMascot(state.appearance, size = if (session.isFinalQuestion) 160.dp else 120.dp, description = "Pofuduk seviniyor")
            QuizTitle(PofudukIcons.Check, if (session.isFinalQuestion) "Final doğru!" else "Doğru!", QuizColors.success, 32.sp)
            Text("+${QuizTexts.number(points)} puan", color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)

            if (session.result?.isSuccess == true) {
                QuizMessageCard(QuizTexts.SUCCESS_MESSAGE, state.mark(QuizTexts.SUCCESS_MESSAGE, QuizSpokenLine.Place.Message))
            }
            session.current.correctAnswer?.let { answer ->
                QuizOptionRow(QuizTexts.letter(session.current.options.indexOf(answer)), answer.text, mark = QuizMark.CORRECT)
            }
            QuizExplanationCard(session.current, state.mark(session.current.explanation, QuizSpokenLine.Place.Explanation))

            QuizPrimaryButton(if (session.isLastQuestion) "Sonucu Gör" else "Sonraki Soru", controller::next)
        }
        if (session.isFinalQuestion) QuizConfetti(Modifier.fillMaxSize())
    }
}

/** Wrong answer or out of time: the right answer, why, and that the round's points are gone. */
@Composable
fun QuizFailureScreen(controller: QuizController, state: QuizUiState, session: QuizSession) {
    val palette = LocalPalette.current
    val result = session.result ?: return
    val text = QuizResultViewModel(result)
    val timedOut = result.outcome == QuizResult.Outcome.TIMED_OUT
    QuizPage {
        QuizMascot(state.appearance, size = 130.dp, description = if (timedOut) "Pofuduk şaşırdı" else "Pofuduk üzüldü")
        QuizTitle(if (timedOut) PofudukIcons.Stopwatch else PofudukIcons.Cross, text.title, QuizColors.danger, 28.sp)
        HomeCard {
            val center = Modifier.fillMaxWidth()
            Text(
                quizMarked(text.message, state.mark(text.message, QuizSpokenLine.Place.Message)),
                color = palette.ink, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = center,
            )
            if (session.expiredWhileAway) {
                Text(
                    QuizTexts.EXPIRED_WHILE_AWAY, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = center,
                )
            }
            Text(
                "Tur puanın sıfırlandı. Puan: ${text.scoreText}", color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, modifier = center,
            )
            Text(
                "Doğru bildiğin soru: ${result.correctCount} / ${session.questions.size}", color = palette.ink, fontSize = 16.sp,
                textAlign = TextAlign.Center, modifier = center,
            )
        }

        Text(session.current.question, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        session.current.options.forEachIndexed { position, option ->
            if (option.id == session.current.correctOptionId) {
                QuizOptionRow(
                    QuizTexts.letter(position), option.text, mark = QuizMark.CORRECT,
                    spokenWord = state.mark(option.text, QuizSpokenLine.Place.Option(option.id)),
                )
            } else if (option.id == session.selectedOptionId) {
                QuizOptionRow(QuizTexts.letter(position), option.text, mark = QuizMark.WRONG)
            }
        }
        QuizExplanationCard(session.current, state.mark(session.current.explanation, QuizSpokenLine.Place.Explanation))

        QuizPrimaryButton("Yeniden Oyna", controller::startGame)
        QuizSecondaryButton("Başlangıca Dön", controller::backToStart)
    }
}

/** All 15 right. */
@Composable
fun QuizSuccessScreen(controller: QuizController, state: QuizUiState, session: QuizSession) {
    val palette = LocalPalette.current
    val result = session.result ?: return
    val text = QuizResultViewModel(result)
    Box(Modifier.fillMaxSize()) {
        QuizPage {
            QuizMascot(state.appearance, size = 170.dp, description = "Pofuduk kutlama yapıyor")
            QuizTitle(PofudukIcons.Trophy, text.title, palette.ink, 28.sp)
            Text(text.message, color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            QuizStatRows(text.rows)
            QuizPrimaryButton("Yeniden Oyna", controller::startGame)
            QuizSecondaryButton("Başlangıca Dön", controller::backToStart)
        }
        QuizConfetti(Modifier.fillMaxSize())
    }
}
