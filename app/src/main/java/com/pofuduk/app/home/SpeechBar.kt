package com.pofuduk.app.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.RoundIconButton
import com.pofuduk.app.ui.bottomBar
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.speech.PlaybackStatus

/** For the buttons that start him ("Pofuduk anlatsın"). */
const val SPEECH_BAR_HINT = "Altyazı ve Durdur düğmesi ekranın altında görünür. Ses kapalıysa metin ana ekranda açılır."

private const val APPEARING_MILLIS = 300

/**
 * At the bottom of the screens over the home screen, for as long as the home voice is telling something: the sentence being
 * spoken, "Duraklat" and "Durdur" (iOS `SpeechBar`). It slides in and out; with "remove animations" Compose shows it at once.
 */
@Composable
fun SpeechBar(state: HomeUiState, onTogglePause: () -> Unit, onStop: () -> Unit) {
    AnimatedVisibility(
        state.isTelling,
        enter = expandVertically(tween(APPEARING_MILLIS), expandFrom = Alignment.Top) + fadeIn(tween(APPEARING_MILLIS)),
        exit = shrinkVertically(tween(APPEARING_MILLIS), shrinkTowards = Alignment.Top) + fadeOut(tween(APPEARING_MILLIS)),
    ) {
        // Not a live region: he says the sentence himself.
        Column(
            Modifier.fillMaxWidth().bottomBar().semantics { isTraversalGroup = true },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Sentence(state)
            Controls(state, onTogglePause, onStop)
        }
    }
}

@Composable
private fun Sentence(state: HomeUiState) {
    val palette = LocalPalette.current
    val sentence = state.track.shownSentence ?: return
    BasicText(
        highlighted(sentence, state.track, palette),
        style = LocalTextStyle.current.copy(color = palette.ink, fontWeight = FontWeight.Medium, lineHeight = 1.35.em),
        // The screen above needs its room: a very long sentence is written smaller, then cut.
        maxLines = if (LocalDensity.current.fontScale >= 1.5f) 2 else 3,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 15.sp, stepSize = 1.sp),
    )
}

/** A row of their own at every text size: beside them there was room for only half of a usual sentence. */
@Composable
private fun Controls(state: HomeUiState, onTogglePause: () -> Unit, onStop: () -> Unit) {
    val isPaused = state.track.status == PlaybackStatus.PAUSED
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        // The sentence and the buttons say it all.
        Box(Modifier.clearAndSetSemantics {}) { CharacterView(state.appearance, size = 44.dp, showsEffects = false) }
        Spacer(Modifier.weight(1f))
        // Before the first sound and between two parts there is nothing to pause.
        RoundIconButton(
            if (isPaused) PofudukIcons.Play else PofudukIcons.Pause, if (isPaused) "Devam et" else "Duraklat",
            compact = true, enabled = state.track.isActive, onClick = onTogglePause,
        )
        PillButton("Durdur", onStop, icon = PofudukIcons.Stop, horizontalPadding = 16.dp)
    }
}

/**
 * A screen over the home screen with the [speechBar] under its [page], not over it, so that it hides nothing. Not for the screens
 * with a voice of their own, or where he is silent.
 */
@Composable
fun SpeechBarDialog(onDismiss: () -> Unit, speechBar: @Composable () -> Unit, page: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var barHeight by remember { mutableIntStateOf(0) }
        Column(Modifier.fillMaxSize()) {
            // The bar stands on the navigation bar and the keyboard: the page keeps away only from what reaches over the bar.
            val covered = with(LocalDensity.current) { barHeight.toDp() }
            Box(Modifier.weight(1f).consumeWindowInsets(PaddingValues(bottom = covered))) { page() }
            Box(Modifier.onSizeChanged { barHeight = it.height }) { speechBar() }
        }
    }
}
