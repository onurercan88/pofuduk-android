package com.pofuduk.app.home

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import com.pofuduk.app.ui.bubble
import com.pofuduk.app.ui.RoundIconButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.IconLabel
import com.pofuduk.app.ui.BubbleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.settings.subtitleFontSize
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukPalette
import com.pofuduk.core.model.SubtitleSize
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack

/**
 * The sentence being spoken, with the current word highlighted (subtitles = the spoken strings), and the speech
 * controls under it, in the same card (like iOS).
 */
@Composable
fun SubtitleCard(state: HomeUiState, onStop: () -> Unit, onTogglePause: () -> Unit) {
    val palette = LocalPalette.current
    val track = state.track
    var showAll by rememberSaveable { mutableStateOf(false) }
    val sentence = track.shownSentence ?: return
    SpeechBubble {
        state.lastQuestion?.let { Text("Sen: “$it”", color = palette.inkSecondary, fontSize = 14.sp) }
        Text(
            highlighted(sentence, track, palette), color = palette.ink, fontSize = subtitleFontSize(state.preferences.subtitleSize),
            lineHeight = subtitleFontSize(state.preferences.subtitleSize) * 1.4f, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        val transcript = @Composable {
            if (track.sentences.size > 1) {
                IconLabel(
                    PofudukIcons.TextLines, if (showAll) "Metni gizle" else "Tüm metin", palette.accent,
                    Modifier
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { showAll = !showAll }
                        .padding(vertical = 12.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        // At large text each part gets a row of its own.
        if (LocalDensity.current.fontScale >= 1.5f) {
            PlaybackButtons(track, state.isPreparingSpeech, onStop, onTogglePause)
            transcript()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaybackButtons(track, state.isPreparingSpeech, onStop, onTogglePause)
                ProgressDots(track, Modifier.weight(1f))
                transcript()
            }
        }
        if (showAll && track.sentences.size > 1) {
            // Like the subtitles in the chosen size; in the normal one it is read as running text.
            val size = state.preferences.subtitleSize.let { if (it == SubtitleSize.STANDARD) 16.sp else subtitleFontSize(it) }
            SelectionContainer {
                Text(track.transcript, color = palette.inkSecondary, fontSize = size, lineHeight = size * 1.4f)
            }
        }
        if (state.speechAvailable == false) MissingVoice()
    }
}

/** The sentence to show: the first one can be read already while the voice is still getting ready. */
val SubtitleTrack.shownSentence: String? get() = currentSentence ?: sentences.firstOrNull()

/** The sentence with the word being spoken marked; also for the speech bar. */
fun highlighted(sentence: String, track: SubtitleTrack, palette: PofudukPalette): AnnotatedString = buildAnnotatedString {
    val range = track.wordRange
    if (range != null && range.location + range.length <= sentence.length) {
        append(sentence.substring(0, range.location))
        withStyle(SpanStyle(background = palette.spokenMark, color = palette.ink)) {
            append(sentence.substring(range.location, range.location + range.length))
        }
        append(sentence.substring(range.location + range.length))
    } else {
        append(sentence)
    }
}

/** The speech bubble: a card with a tail towards Pofuduk and a soft shadow (iOS SubtitleBubble). */
@Composable
fun SpeechBubble(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Column(
        modifier
            .fillMaxWidth()
            .bubble(palette.surfaceStrong, palette.surfaceStroke)
            .padding(start = 18.dp, end = 18.dp, top = 16.dp + BubbleShape.tail, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun PlaybackButtons(track: SubtitleTrack, isPreparing: Boolean, onStop: () -> Unit, onTogglePause: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundIconButton(PofudukIcons.Stop, "Durdur", compact = true, enabled = track.isActive || isPreparing, onClick = onStop)
        val (icon, label) = when (track.status) {
            PlaybackStatus.SPEAKING -> PofudukIcons.Pause to "Duraklat"
            PlaybackStatus.PAUSED -> PofudukIcons.Play to "Devam et"
            else -> PofudukIcons.Replay to "Tekrar dinle"
        }
        RoundIconButton(icon, label, prominent = true, compact = true, onClick = onTogglePause)
    }
}

/** Decorative; left out when the row has no room for them. */
@Composable
private fun ProgressDots(track: SubtitleTrack, modifier: Modifier) {
    val palette = LocalPalette.current
    BoxWithConstraints(modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val count = track.sentences.size
        if (count > 1 && maxWidth >= 11.dp * count + 10.dp) {
            val current = track.currentIndex ?: -1
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(count) { i ->
                    Box(
                        Modifier
                            .width(if (i == current) 16.dp else 6.dp)
                            .height(6.dp)
                            .background(
                                if (i <= current) palette.accent else palette.inkSecondary.copy(alpha = 0.25f),
                                RoundedCornerShape(50),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun MissingVoice() {
    val palette = LocalPalette.current
    val context = LocalContext.current
    Text("Bu cihazda Türkçe ses bulunamadı; söylediklerimi yazı olarak gösteriyorum.", color = palette.inkSecondary, fontSize = 14.sp)
    Text(
        "Ses ayarlarını aç",
        color = palette.accent, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) {
                try {
                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                }
            }
            .padding(vertical = 12.dp),
    )
}
