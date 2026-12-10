package com.pofuduk.app.home

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pofuduk.app.settings.subtitleFontSize
import com.pofuduk.app.ui.theme.LocalPalette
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
    if (track.sentences.isEmpty()) return
    HomeCard {
        state.lastQuestion?.let { Text("Sen: “$it”", color = palette.inkSecondary, fontSize = 14.sp) }
        val sentence = track.currentSentence ?: track.sentences.first()
        val range = track.wordRange
        val text = buildAnnotatedString {
            if (range != null && range.location + range.length <= sentence.length) {
                append(sentence.substring(0, range.location))
                withStyle(SpanStyle(background = palette.highlight.copy(alpha = 0.6f), color = palette.ink)) {
                    append(sentence.substring(range.location, range.location + range.length))
                }
                append(sentence.substring(range.location + range.length))
            } else {
                append(sentence)
            }
        }
        Text(
            text, color = palette.ink, fontSize = subtitleFontSize(state.preferences.subtitleSize),
            lineHeight = subtitleFontSize(state.preferences.subtitleSize) * 1.4f, fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        val transcript = @Composable {
            if (track.sentences.size > 1) {
                Text(
                    if (showAll) "Metni gizle" else "Tüm metin",
                    color = palette.accent, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { showAll = !showAll }
                        .padding(vertical = 12.dp),
                )
            }
        }
        // At large text each part gets a row of its own.
        if (LocalDensity.current.fontScale >= 1.5f) {
            PlaybackButtons(track, onStop, onTogglePause)
            transcript()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaybackButtons(track, onStop, onTogglePause)
                ProgressDots(track, Modifier.weight(1f))
                transcript()
            }
        }
        if (showAll && track.sentences.size > 1) Text(track.transcript, color = palette.inkSecondary, fontSize = 16.sp, lineHeight = 22.sp)
        if (state.speechAvailable == false) MissingVoice()
    }
}

@Composable
private fun PlaybackButtons(track: SubtitleTrack, onStop: () -> Unit, onTogglePause: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundButton("Durdur", prominent = false, enabled = track.isActive, onClick = onStop) { drawStop(it) }
        when (track.status) {
            PlaybackStatus.SPEAKING -> RoundButton("Duraklat", onClick = onTogglePause) { drawPause(it) }
            PlaybackStatus.PAUSED -> RoundButton("Devam et", onClick = onTogglePause) { drawPlay(it) }
            else -> RoundButton("Tekrar dinle", onClick = onTogglePause) { drawReplay(it) }
        }
    }
}

@Composable
private fun RoundButton(
    label: String,
    prominent: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: DrawScope.(Color) -> Unit,
) {
    val palette = LocalPalette.current
    val color = if (prominent) palette.inkInverse else palette.ink
    Box(
        Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(if (prominent) palette.accent else palette.accent.copy(alpha = 0.14f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) { icon(color) }
    }
}

private fun DrawScope.drawStop(color: Color) {
    drawRoundRect(color, Offset(size.width * 0.14f, size.height * 0.14f), size * 0.72f, CornerRadius(size.width * 0.12f))
}

private fun DrawScope.drawPause(color: Color) {
    val bar = Size(size.width * 0.24f, size.height * 0.76f)
    drawRoundRect(color, Offset(size.width * 0.18f, size.height * 0.12f), bar, CornerRadius(size.width * 0.08f))
    drawRoundRect(color, Offset(size.width * 0.58f, size.height * 0.12f), bar, CornerRadius(size.width * 0.08f))
}

private fun DrawScope.drawPlay(color: Color) {
    drawPath(
        Path().apply {
            moveTo(size.width * 0.22f, size.height * 0.10f)
            lineTo(size.width * 0.90f, size.height * 0.50f)
            lineTo(size.width * 0.22f, size.height * 0.90f)
            close()
        },
        color,
    )
}

/** A circle open at the top, with an arrowhead: "once more". */
private fun DrawScope.drawReplay(color: Color) {
    val inset = size.width * 0.14f
    val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
    drawArc(color, -60f, 300f, useCenter = false, Offset(inset, inset), arc, style = Stroke(size.width * 0.13f, cap = StrokeCap.Round))
    drawPath(
        Path().apply {
            moveTo(size.width * 0.50f, size.height * -0.08f)
            lineTo(size.width * 0.20f, size.height * 0.18f)
            lineTo(size.width * 0.54f, size.height * 0.36f)
            close()
        },
        color,
    )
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
