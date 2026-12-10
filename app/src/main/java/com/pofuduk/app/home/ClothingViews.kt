package com.pofuduk.app.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.core.engine.ClothingRecommendation
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme

/** Home card for tomorrow; the screen it opens has both days. */
@Composable
fun ClothingHomeCard(title: String, recommendation: ClothingRecommendation, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    HomeCard(Modifier.clickable(onClickLabel = "Ayrıntılı kıyafet önerisini aç", role = Role.Button, onClick = onOpen)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
            Text("›", color = palette.inkSecondary, fontSize = 24.sp, modifier = Modifier.clearAndSetSemantics {})
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.clearAndSetSemantics {}) {
            recommendation.items.take(5).forEach { Text(it.symbol, fontSize = 22.sp) }
        }
        Text(recommendation.briefingSentence, color = palette.ink, fontSize = 15.sp)
    }
}

/** "Ne Giysem?": today or tomorrow, the items and the reasons behind them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClothingDialog(
    theme: WeatherTheme,
    day: Int,
    recommendation: ClothingRecommendation?,
    onSelectDay: (Int) -> Unit,
    onSpeak: (ClothingRecommendation) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalPalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.surfaceStrong.copy(alpha = 1f))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Ne Giysem?", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Kapat", color = palette.accent) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Bugün", "Yarın").forEachIndexed { offset, name ->
                    FilterChip(
                        selected = day == offset,
                        onClick = { onSelectDay(offset) },
                        label = { Text(name, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            labelColor = palette.ink, selectedLabelColor = palette.inkInverse, selectedContainerColor = palette.accent,
                        ),
                    )
                }
            }
            if (recommendation == null) {
                Text("Bu gün için saatlik tahmin henüz yok, bu yüzden kıyafet önerisi veremiyorum.", color = palette.inkSecondary)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CharacterView(CharacterAppearance(CharacterMood.HAPPY, theme), size = 84.dp, showsEffects = false)
                    Text(recommendation.summary, color = palette.ink, modifier = Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recommendation.items.forEach {
                        Text(
                            "${it.symbol} ${it.name}", color = palette.ink,
                            modifier = Modifier
                                .background(palette.accent.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                HomeCard {
                    Text("Neden bu öneri?", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    recommendation.reasons.forEach { Text("• $it", color = palette.ink, fontSize = 15.sp) }
                }
                Button(
                    onClick = { onSpeak(recommendation) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.inkInverse),
                ) { Text("🔊 Pofuduk anlatsın") }
            }
            Text(
                "Öneriler yalnızca hava tahminine dayanır; kendi ihtiyaçlarına ve sağlık durumuna göre karar vermeyi unutma.",
                color = palette.inkSecondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }
}
