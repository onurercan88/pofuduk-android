package com.pofuduk.app.minigame

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.pofuduk.app.home.SpeechBubble
import com.pofuduk.core.minigame.WeatherAdventureTexts
import com.pofuduk.core.speech.SubtitleTrack

/** Pofuduk's invitation, in the place and look of the speech card, with the two answers inside it. */
@Composable
fun AdventureInvitationCard(
    track: SubtitleTrack,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    SpeechBubble(modifier) {
        AdventureSpokenText(WeatherAdventureTexts.invitation, track, fontSize, Modifier.fillMaxWidth(), TextAlign.Start)
        if (LocalDensity.current.fontScale >= 1.5f) {
            AdventureButton(WeatherAdventureTexts.ACCEPT_BUTTON, Modifier.fillMaxWidth(), onClick = onAccept)
            AdventureButton(WeatherAdventureTexts.DECLINE_BUTTON, Modifier.fillMaxWidth(), prominent = false, onClick = onDecline)
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdventureButton(WeatherAdventureTexts.ACCEPT_BUTTON, Modifier.weight(1f).fillMaxHeight(), onClick = onAccept)
                AdventureButton(WeatherAdventureTexts.DECLINE_BUTTON, Modifier.weight(1f).fillMaxHeight(), prominent = false, onClick = onDecline)
            }
        }
    }
}
