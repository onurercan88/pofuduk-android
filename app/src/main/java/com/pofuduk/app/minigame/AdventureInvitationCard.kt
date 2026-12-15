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

/**
 * Pofuduk's invitation, in the place and look of the speech card, with the answers inside it. By default the arcade
 * game's own invitation; the home screen gives the Sky World's and keeps the arcade game as a quick third choice.
 */
@Composable
fun AdventureInvitationCard(
    track: SubtitleTrack,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    sentences: List<String> = WeatherAdventureTexts.invitation,
    acceptTitle: String = WeatherAdventureTexts.ACCEPT_BUTTON,
    declineTitle: String = WeatherAdventureTexts.DECLINE_BUTTON,
    quickGameTitle: String? = null,
    onQuickGame: () -> Unit = {},
) {
    SpeechBubble(modifier) {
        AdventureSpokenText(sentences, track, fontSize, Modifier.fillMaxWidth(), TextAlign.Start)
        if (quickGameTitle != null || LocalDensity.current.fontScale >= 1.5f) {
            AdventureButton(acceptTitle, Modifier.fillMaxWidth(), onClick = onAccept)
            AdventureButton(declineTitle, Modifier.fillMaxWidth(), prominent = false, onClick = onDecline)
            if (quickGameTitle != null) AdventureButton(quickGameTitle, Modifier.fillMaxWidth(), prominent = false, onClick = onQuickGame)
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AdventureButton(acceptTitle, Modifier.weight(1f).fillMaxHeight(), onClick = onAccept)
                AdventureButton(declineTitle, Modifier.weight(1f).fillMaxHeight(), prominent = false, onClick = onDecline)
            }
        }
    }
}
