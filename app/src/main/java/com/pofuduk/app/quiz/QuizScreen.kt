package com.pofuduk.app.quiz

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.CloseButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pofuduk.app.home.HomeCard
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukTheme
import com.pofuduk.app.ui.theme.backgroundGradient
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.quiz.QuizController
import com.pofuduk.core.quiz.QuizPhase
import com.pofuduk.core.quiz.QuizResultViewModel
import com.pofuduk.core.quiz.QuizTexts
import com.pofuduk.core.quiz.QuizUiState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Pofuduk Meteoroloji Bilgi Yarışması". Full screen; leaving a round is always asked first. */
@Composable
fun QuizDialog(controller: QuizController, onClose: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    var showsHistory by rememberSaveable { mutableStateOf(false) }
    var confirmsLeaving by rememberSaveable { mutableStateOf(false) }
    val close = { if (controller.state.value.isMidGame) confirmsLeaving = true else onClose() }
    val back = { if (showsHistory) showsHistory = false else close() }
    // The final question and what follows it are played at night.
    val night = state.session?.isFinalQuestion == true

    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        PofudukTheme(forceDark = night) {
            val palette = LocalPalette.current
            val theme = if (night) WeatherTheme.NIGHT else WeatherTheme.CLOUDY
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(backgroundGradient(theme, palette.isDark)))
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                val closing = if (showsHistory) "‹ Geri" else "Kapat"
                val title: @Composable (Modifier) -> Unit = { modifier ->
                    Text(
                        if (showsHistory) "İstatistiklerim" else QuizTexts.CARD_TITLE,
                        color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = modifier.semantics { heading() },
                    )
                }
                if (isLargeText()) {
                    // In the middle of the screen it would run into the button.
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CloseButton(back, text = closing)
                        title(Modifier.weight(1f))
                    }
                } else {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        CloseButton(back, Modifier.align(Alignment.CenterStart), text = closing)
                        title(Modifier.align(Alignment.Center).padding(horizontal = 88.dp))
                    }
                }

                val session = state.session
                when {
                    session == null && showsHistory -> QuizHistoryScreen(controller, state, onReset = { showsHistory = false })
                    session == null -> QuizStartScreen(controller, state, onHistory = { showsHistory = true })
                    else -> when (session.phase) {
                        QuizPhase.Asking -> key(session.current.id) { QuizQuestionScreen(controller, state, session) }
                        is QuizPhase.Correct -> key("correct-${session.current.id}") { QuizCorrectScreen(controller, state, session) }
                        QuizPhase.Failed -> QuizFailureScreen(controller, state, session)
                        QuizPhase.Completed -> QuizSuccessScreen(controller, state, session)
                    }
                }
            }
            if (confirmsLeaving) {
                AlertDialog(
                    onDismissRequest = { confirmsLeaving = false },
                    title = { Text("Turdan çıkmak istiyor musun?") },
                    // True while the question is still being read too, when the countdown has not started.
                    text = { Text("Bu turun puanı kaybolur. Bu pencere süreyi durdurmaz.") },
                    confirmButton = {
                        TextButton(onClick = { confirmsLeaving = false; onClose() }) { Text("Turdan Çık", color = Color(0xFFD32F2F)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmsLeaving = false }) { Text("Devam Et") } },
                )
            }
        }
    }
}

/** The quiz's start screen: the rules, the voice switches and a look at past games. */
@Composable
private fun QuizStartScreen(controller: QuizController, state: QuizUiState, onHistory: () -> Unit) {
    val palette = LocalPalette.current
    QuizPage {
        QuizMascot(state.appearance, size = 130.dp, description = "Pofuduk yarışmaya hazır")
        Text(
            QuizTexts.GAME_TITLE, color = palette.ink, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
        )
        HomeCard {
            QuizTexts.rules.forEach {
                Text("•  $it", color = palette.ink, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
        if (controller.isAvailable) {
            QuizPrimaryButton("Oyuna Başla", controller::startGame)
        } else {
            Text("Sorular yüklenemedi. Uygulamayı kapatıp yeniden aç.", color = palette.ink, textAlign = TextAlign.Center)
        }
        HomeCard {
            SwitchRow("Soruları sesli oku", state.readsQuestions, controller::setReadsQuestions)
            SwitchRow("Sesli geri bildirim", state.givesVoiceFeedback, controller::setGivesVoiceFeedback)
        }
        val history = state.history
        if (history.completedGames > 0 || history.lastPlayedAt != null) {
            QuizStatRows(
                listOf(
                    QuizResultViewModel.Row("Biten tur", "${history.completedGames}"),
                    QuizResultViewModel.Row("Başarılı tur", "${history.successfulGames}"),
                    QuizResultViewModel.Row("En yüksek puan", QuizTexts.number(history.bestScore)),
                    QuizResultViewModel.Row("En iyi başarı", "%${history.bestPercentage}"),
                ),
            )
            QuizSecondaryButton("Tüm istatistiklerim", onHistory, icon = PofudukIcons.BarChart)
        }
    }
}

@Composable
private fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = palette.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = palette.accent))
    }
}

/** Everything the quiz remembers, the missed questions with their answers, and a way to erase it. */
@Composable
private fun QuizHistoryScreen(controller: QuizController, state: QuizUiState, onReset: () -> Unit) {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current
    val history = state.history
    var confirmsReset by rememberSaveable { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val row = { title: String, value: String -> QuizResultViewModel.Row(title, value) }
    QuizPage {
        SectionTitle("Turlar")
        QuizStatRows(
            listOfNotNull(
                row("Biten tur", "${history.completedGames}"),
                row("Başarılı tur", "${history.successfulGames}"),
                row("Sıfırlanan tur", "${history.resetGames}"),
                row("En yüksek başarılı puan", QuizTexts.number(history.bestScore)),
                row("En iyi başarı", "%${history.bestPercentage}"),
                history.lastPlayedAt?.let {
                    row("Son oyun", DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("tr-TR")).format(it.atZone(ZoneId.systemDefault())))
                },
            ),
        )
        SectionTitle("Cevaplar")
        QuizStatRows(
            listOf(
                row("Toplam doğru", "${history.totalCorrect}"),
                row("Toplam yanlış", "${history.totalWrong}"),
                row("Süresi dolan soru", "${history.timedOutQuestions}"),
                row("Kullanılan joker", "${history.jokersUsed}"),
            ),
        )
        val missed = controller.missedQuestions(history)
        if (missed.isNotEmpty()) {
            SectionTitle("Kaçırdığın sorular")
            missed.forEach { question ->
                val open = openId == question.id
                HomeCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { openId = if (open) null else question.id }
                            .semantics(mergeDescendants = true) { stateDescription = if (open) "açık" else "kapalı" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            if (open) PofudukIcons.ChevronDown else PofudukIcons.ChevronRight,
                            contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp),
                        )
                        Text(question.question, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (open) {
                        Text(QuizTexts.spokenCorrectAnswer(question), color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(question.explanation, color = palette.ink, fontSize = 15.sp, lineHeight = 21.sp)
                        question.sourceLink?.let { link ->
                            QuizSourceLink(question.sourceName) { runCatching { uri.openUri(link.toString()) } }
                        }
                    }
                }
            }
        }
        QuizSecondaryButton("Yarışma geçmişini sıfırla", onClick = { confirmsReset = true })
        Text("Yarışma kayıtları yalnızca bu cihazda tutulur.", color = palette.inkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
    if (confirmsReset) {
        AlertDialog(
            onDismissRequest = { confirmsReset = false },
            title = { Text("Yarışma geçmişi silinsin mi?") },
            confirmButton = {
                TextButton(onClick = { confirmsReset = false; controller.resetHistory(); onReset() }) {
                    Text("Geçmişi Sil", color = Color(0xFFD32F2F))
                }
            },
            dismissButton = { TextButton(onClick = { confirmsReset = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, color = LocalPalette.current.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.fillMaxWidth().semantics { heading() },
    )
}
