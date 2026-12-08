package com.pofuduk.app.home

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pofuduk.app.AppClock
import com.pofuduk.app.attribution.AppleWeatherAttribution
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.settings.SettingsDialog
import com.pofuduk.app.settings.subtitleFontSize
import com.pofuduk.app.longrange.LongRangeDialog
import com.pofuduk.app.quiz.QuizDialog
import com.pofuduk.app.quiz.QuizViewModel
import com.pofuduk.app.travel.TravelDialog
import com.pofuduk.core.alert.ConfiguredMGMWarningProvider
import com.pofuduk.core.alert.MGMOfficialPage
import com.pofuduk.app.ui.theme.LocalPalette
import com.pofuduk.app.ui.theme.PofudukTheme
import com.pofuduk.app.ui.theme.backgroundGradient
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.pofuduk.app.minigame.AdventureInvitationCard
import com.pofuduk.app.minigame.AdventureScreen
import com.pofuduk.core.minigame.WeatherAdventureStage
import kotlinx.coroutines.delay
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.quiz.QuizTexts
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.util.capitalizedFirstTurkish
import com.pofuduk.core.util.startOfHour
import java.time.Instant
import java.time.ZoneId

private val Scenario.turkishName: String
    get() = when (this) {
        Scenario.SUNNY -> "Güneşli"
        Scenario.RAINY_AFTERNOON -> "Öğleden sonra yağmur"
        Scenario.STORMY -> "Fırtına"
        Scenario.SNOWY -> "Kar"
        Scenario.CLOUDY -> "Bulutlu"
        Scenario.WINDY -> "Rüzgârlı"
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(state: HomeUiState, viewModel: HomeViewModel, quiz: QuizViewModel) {
    val context = LocalContext.current
    // The system prompt is shown only from Pofuduk's own explanation (or the picker's "Konumumu kullan").
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.onPermissionResult() }
    val askLocation = { permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    // Microphone permission only when the user taps the mic (and never for typed questions).
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startListening() else viewModel.microphoneDenied()
    }
    val onMic = { viewModel.toggleListening { micPermission.launch(Manifest.permission.RECORD_AUDIO) } }
    val openSettings = { servicesOff: Boolean ->
        val intent = if (servicesOff) {
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }

    // Needs no weather, place or network, so it is always there.
    val quizCard = @Composable {
        EntryCard("🧠", QuizTexts.CARD_TITLE, QuizTexts.CARD_SUBTITLE) {
            viewModel.openQuiz()
            quiz.open(state.soundOn)
        }
    }

    val theme = state.theme
    val adventure by viewModel.adventure.state.collectAsStateWithLifecycle()
    PofudukTheme(forceDark = theme == WeatherTheme.NIGHT) {
        val palette = LocalPalette.current
        // The mini game takes the character's place (and the room of the cards below) on this screen.
        if (adventure.isPanelOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(backgroundGradient(theme, palette.isDark)))
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                AdventureScreen(viewModel.adventure, adventure, viewModel.adventureFeedback, Modifier.fillMaxSize())
            }
        } else PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(backgroundGradient(theme, palette.isDark))),
        ) {
            val loaded = state.loadState == LoadState.Loaded
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Header(state, onToggleSound = viewModel::toggleSound, onChangePlace = viewModel::openLocationPicker, onSettings = viewModel::openSettings)
                    CharacterView(
                        state.appearance,
                        Modifier.clickable(onClickLabel = "Pofuduk'a dokun", role = Role.Button) { viewModel.onCharacterTap() },
                    )
                    // The weather now sits right under the character, above the fold.
                    if (loaded) NowCard(state)
                    val invited = adventure.stage == WeatherAdventureStage.INVITATION
                    if (invited) Invitation(state, viewModel::acceptGame, viewModel::declineGame) else SubtitleCard(state)
                    when (val load = state.loadState) {
                        is LoadState.NeedsLocation -> LocationPromptCard(load.prompt, askLocation, openSettings, viewModel::openLocationPicker)
                        is LoadState.Failed -> FailedCard(load.reason, viewModel::refresh, viewModel::openLocationPicker)
                        LoadState.Loading -> Text("Hava durumuna bakıyorum…", color = palette.inkSecondary)
                        LoadState.Loaded -> {
                            if (!invited) SpeechControls(state, onPlay = viewModel::playBriefing, onStop = viewModel::stop)
                            if (state.inputText.isEmpty() && !state.isListening) Suggestions(onSuggestion = viewModel::ask)
                            if (state.advice.isNotEmpty()) AdviceCard(state.advice)
                            state.clothing?.let { ClothingCard(it.items.map { i -> "${i.symbol} ${i.name}" }, it.summary) }
                            HourlyCard(state)
                            TomorrowCard(state)
                            EntryCard(
                                "🔭", "Önümüzdeki Günlerde Hava Nasıl?",
                                "Gelecek günleri farklı senaryolarla birlikte inceleyelim.", viewModel::openLongRange,
                            )
                            EntryCard("🧳", "Seyahat Hava Durumu", "Gideceğin yerin havasını öğren", viewModel::openTravel)
                            quizCard()
                            MGMStatusCard()
                        }
                    }
                    if (!loaded) quizCard()
                    state.demoScenario?.let { ScenarioPicker(it, viewModel::setDemo) }
                    Footer(state, onDemo = viewModel::setDemo)
                }
                if (loaded) {
                    // Pinned to the bottom; stays above the keyboard and the navigation bar.
                    AskBar(
                        state, onInput = viewModel::onInputChange, onSend = viewModel::send, onMic = onMic,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.surfaceStrong.copy(alpha = 1f))
                            .drawBehind {
                                drawLine(palette.inkSecondary.copy(alpha = 0.25f), Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                            }
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                } else {
                    Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.safeDrawing))
                }
            }
        }
        if (state.showSettings) {
            val notificationState by viewModel.notifications.state.collectAsStateWithLifecycle()
            SettingsDialog(
                home = state, state = notificationState, viewModel = viewModel,
                onChangePlace = { viewModel.closeSettings(); viewModel.openLocationPicker() },
                onDismiss = viewModel::closeSettings,
            )
        }
        quiz.controller?.let { controller ->
            QuizDialog(controller, onClose = { quiz.close(); viewModel.closeQuiz() })
        }
        if (state.showTravel) {
            TravelDialog(state.travel, viewModel, onDismiss = viewModel::closeTravel)
        }
        if (state.showLongRange) {
            LongRangeDialog(
                state.longRange, onRetry = viewModel::loadLongRange, onNarrate = viewModel::narrateLongRange,
                onDismiss = viewModel::closeLongRange,
            )
        }
        if (state.showLocationPicker) {
            LocationPickerDialog(
                results = state.searchResults,
                onSearch = viewModel::search,
                onSelect = viewModel::selectPlace,
                onUseDevice = askLocation,
                onDismiss = viewModel::closeLocationPicker,
            )
        }
    }
}

@Composable
private fun Header(state: HomeUiState, onToggleSound: () -> Unit, onChangePlace: () -> Unit, onSettings: () -> Unit) {
    val palette = LocalPalette.current
    val place = state.snapshot?.place
    val zone = place?.timeZone ?: ZoneId.systemDefault()
    val canChange = state.demoScenario == null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .then(if (canChange) Modifier.clickable(onClickLabel = "Konumu değiştir", onClick = onChangePlace) else Modifier),
        ) {
            Text(
                (place?.displayName ?: "Pofuduk") + if (canChange) " ▾" else "",
                color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(TurkishFormatting.longDate(AppClock.now(), zone), color = palette.inkSecondary, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (state.demoScenario != null) Badge("Örnek veri")
                if (state.isStale) Badge("Güncel olmayabilir")
            }
            if (state.isLastKnownLocation) {
                Row(Modifier.padding(top = 4.dp)) { Badge("Son bilinen konum · yenilemek için aşağı çek") }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = onToggleSound, modifier = Modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, palette.accent)) {
                Text(if (state.soundOn) "🔊 Ses açık" else "🔇 Ses kapalı", color = palette.ink)
            }
            TextButton(onClick = onSettings, modifier = Modifier.heightIn(min = 48.dp)) { Text("⚙️ Ayarlar", color = palette.ink) }
        }
    }
}

@Composable
private fun Badge(text: String) {
    val palette = LocalPalette.current
    Text(
        text, color = palette.inkInverse, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(palette.accent, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

@Composable
fun HomeCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.surfaceStroke),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** Pofuduk's invitation to the game, scrolled into view: the answers must not stay below the screen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Invitation(state: HomeUiState, onAccept: () -> Unit, onDecline: () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        requester.bringIntoView()
    }
    AdventureInvitationCard(
        state.track, subtitleFontSize(state.preferences.subtitleSize), Modifier.bringIntoViewRequester(requester),
        onAccept = onAccept, onDecline = onDecline,
    )
}

/** The sentence being spoken, with the current word highlighted (subtitles = the spoken strings). */
@Composable
private fun SubtitleCard(state: HomeUiState) {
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
        if (track.sentences.size > 1) {
            Text(
                if (showAll) "Metni gizle" else "Metnin tamamı",
                color = palette.accent, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable { showAll = !showAll }
                    .padding(vertical = 12.dp),
            )
            if (showAll) Text(track.transcript, color = palette.inkSecondary, fontSize = 16.sp, lineHeight = 22.sp)
        }
    }
}

@Composable
private fun SpeechControls(state: HomeUiState, onPlay: () -> Unit, onStop: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val speaking = state.isSpeaking || state.track.status == PlaybackStatus.SPEAKING
    Button(
        onClick = if (speaking) onStop else onPlay,
        modifier = Modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.inkInverse),
    ) { Text(if (speaking) "⏹ Durdur" else "▶ Havayı anlat", fontSize = 16.sp) }
    if (state.speechAvailable == false) {
        HomeCard {
            Text("Bu cihazda Türkçe ses bulunamadı; söylediklerimi yazı olarak gösteriyorum.", color = palette.ink)
            Text(
                "Ses ayarlarını aç",
                color = palette.accent, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable {
                        try {
                            context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: ActivityNotFoundException) {
                        }
                    }
                    .padding(vertical = 12.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(onSuggestion: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SUGGESTIONS.forEach { s ->
            Text(
                s, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(palette.surface, RoundedCornerShape(50))
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onSuggestion(s) }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun AskBar(state: HomeUiState, onInput: (String) -> Unit, onSend: () -> Unit, onMic: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val text = state.inputText
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.microphoneMessage?.let {
            Text(it, color = palette.inkSecondary, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = onInput,
                modifier = Modifier.weight(1f),
                maxLines = 3,
                placeholder = { Text(if (state.isListening) "Dinliyorum…" else "Örn. “Akşam yağmur var mı?”") },
                label = { Text(if (state.isListening) "Dinliyorum…" else "Pofuduk'a sor") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink,
                    focusedContainerColor = palette.surfaceStrong, unfocusedContainerColor = palette.surface,
                    focusedBorderColor = palette.accent, unfocusedBorderColor = if (state.isListening) palette.accent else palette.inkSecondary,
                    focusedLabelColor = palette.accent,
                    unfocusedLabelColor = palette.inkSecondary, unfocusedPlaceholderColor = palette.inkSecondary,
                    focusedPlaceholderColor = palette.inkSecondary,
                ),
            )
            val micColors = if (state.isListening) {
                ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.inkInverse)
            } else {
                ButtonDefaults.buttonColors(containerColor = palette.surfaceStrong, contentColor = palette.ink)
            }
            Button(
                onClick = onMic, colors = micColors,
                // Outlined like the text field, so it stays visible on the pinned bar's surface.
                border = if (state.isListening) null else BorderStroke(1.dp, palette.inkSecondary),
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    contentDescription = if (state.isListening) "Dinlemeyi bitir" else "Sesli sor"
                },
            ) { Text(if (state.isListening) "⏹" else "🎤", fontSize = 18.sp) }
            if (text.isNotBlank() && !state.isListening) {
                Button(
                    onClick = onSend,
                    enabled = !state.isThinking,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.inkInverse),
                ) { Text("Sor") }
            }
        }
    }
}

private val SUGGESTIONS = listOf(
    "Yarın hava nasıl?", "Şemsiye gerekir mi?", "Bugün ne giysem?", "Akşam yağmur var mı?", "Detaylı hava analizini anlat.",
)

@Composable
private fun NowCard(state: HomeUiState) {
    val palette = LocalPalette.current
    val c = state.snapshot?.current ?: return
    val a = state.analysis ?: return
    HomeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(TurkishFormatting.shortTemperature(c.temperature), color = palette.ink, fontSize = 56.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(TurkishFormatting.conditionName(c.condition, c.isDay).capitalizedFirstTurkish(), color = palette.ink, fontSize = 18.sp)
                Text("Hissedilen ${TurkishFormatting.shortTemperature(c.feelsLike)}", color = palette.inkSecondary)
                val lo = a.minTemperature
                val hi = a.maxTemperature
                if (lo != null && hi != null) {
                    Text("En düşük ${TurkishFormatting.shortTemperature(lo)} · En yüksek ${TurkishFormatting.shortTemperature(hi)}", color = palette.inkSecondary)
                }
            }
        }
        Text(
            "Nem %${c.humidity} · Rüzgâr ${c.windSpeedKmh.toInt()} km/sa" + (c.uvIndex?.let { " · UV ${it.toInt()}" } ?: ""),
            color = palette.inkSecondary, fontSize = 14.sp,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdviceCard(advice: List<String>) {
    val palette = LocalPalette.current
    HomeCard {
        Text("Pofuduk'un önerileri", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            advice.forEach {
                Text(
                    it, color = palette.ink, fontSize = 14.sp,
                    modifier = Modifier
                        .background(palette.highlight.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClothingCard(items: List<String>, summary: String) {
    val palette = LocalPalette.current
    HomeCard {
        Text("Ne giysem?", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(summary, color = palette.ink, fontSize = 15.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach {
                Text(
                    it, color = palette.ink, fontSize = 14.sp,
                    modifier = Modifier
                        .background(palette.surfaceStrong, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun HourlyCard(state: HomeUiState) {
    val palette = LocalPalette.current
    val snapshot = state.snapshot ?: return
    val zone = snapshot.place.timeZone
    val from = AppClock.now().startOfHour(zone)
    val hours = snapshot.hourly.filter { !it.time.isBefore(from) }.take(12)
    if (hours.isEmpty()) return
    HomeCard {
        Text("Saatlik", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        val scroll = rememberScrollState()
        Row(
            Modifier
                .fillMaxWidth()
                .edgeFade(fadeStart = scroll.canScrollBackward, fadeEnd = scroll.canScrollForward)
                .horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            hours.forEach { h ->
                val rain = h.precipitationProbability?.takeIf { it >= 30 }
                val night = isNight(h.time, snapshot.daily, zone)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    // Fixed width: the next hour peeks in at the edge, so the row reads as scrollable.
                    modifier = Modifier.widthIn(min = 56.dp).semantics(mergeDescendants = true) {},
                ) {
                    Text(TurkishFormatting.clockTime(h.time, zone), color = palette.inkSecondary, fontSize = 13.sp)
                    WeatherIcon(
                        h.condition, night, Modifier.size(28.dp).semantics {
                            contentDescription = TurkishFormatting.conditionName(h.condition, !night)
                        },
                    )
                    Text(TurkishFormatting.shortTemperature(h.temperature), color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        rain?.let { "%$it" } ?: " ", color = palette.accent, fontSize = 12.sp,
                        modifier = Modifier.semantics { if (rain != null) contentDescription = "yağış ihtimali yüzde $rain" },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScenarioPicker(selected: Scenario, onSelect: (Scenario?) -> Unit) {
    val palette = LocalPalette.current
    HomeCard {
        Text("Örnek hava (demo)", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Scenario.entries.forEach { s ->
                FilterChip(
                    selected = s == selected,
                    onClick = { onSelect(s) },
                    label = { Text(s.turkishName) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        labelColor = palette.ink, selectedLabelColor = palette.inkInverse, selectedContainerColor = palette.accent,
                    ),
                )
            }
        }
    }
}

/** Source attribution (Open-Meteo CC BY 4.0 and Apple Weather both require a visible credit) + demo switch. */
@Composable
private fun Footer(state: HomeUiState, onDemo: (Scenario?) -> Unit) {
    val palette = LocalPalette.current
    val snapshot = state.snapshot
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 16.dp)) {
        if (snapshot != null) {
            val time = TurkishFormatting.clockTime(snapshot.retrievedAt, snapshot.place.timeZone)
            if (snapshot.source == WeatherDataSource.DEMO) {
                Text("Kaynak: örnek veri — gerçek bir tahmin değil.", color = palette.inkSecondary, fontSize = 12.sp)
            } else {
                Text("Tahmin: ${snapshot.source.attribution} · $time itibarıyla", color = palette.inkSecondary, fontSize = 12.sp)
                if (snapshot.source == WeatherDataSource.APPLE_WEATHER) {
                    AppleWeatherAttribution(isPrimarySource = true, modifier = Modifier.padding(top = 4.dp))
                } else if (snapshot.source == WeatherDataSource.OPEN_METEO) {
                    OpenMeteoLink("Weather data by Open-Meteo.com (CC BY 4.0)")
                }
                if (snapshot.crossCheckSource == WeatherDataSource.APPLE_WEATHER) {
                    AppleWeatherAttribution(isPrimarySource = false)
                }
                // Apple forecast whose precipitation was completed from Open-Meteo (shown only when it was used).
                if (snapshot.crossCheckSource == WeatherDataSource.OPEN_METEO) {
                    OpenMeteoLink("Yağış kontrolü: Open-Meteo.com (CC BY 4.0)")
                }
            }
        }
        TextButton(onClick = { onDemo(if (state.demoScenario == null) Scenario.SUNNY else null) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (state.demoScenario == null) "Örnek verilerle göster" else "Canlı tahmine dön", color = palette.accent)
        }
    }
}

/** Open-Meteo credit (CC BY 4.0) linking to its site. */
@Composable
private fun OpenMeteoLink(text: String) {
    val uri = LocalUriHandler.current
    Text(
        text,
        color = LocalPalette.current.accent, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { uri.openUri("https://open-meteo.com/") }
            .padding(vertical = 14.dp),
    )
}

/** Tappable card that opens a secondary screen. */
@Composable
private fun EntryCard(emoji: String, title: String, subtitle: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    HomeCard(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(emoji, fontSize = 28.sp, modifier = Modifier.clearAndSetSemantics {}) // decorative
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.ink, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.inkSecondary, fontSize = 13.sp)
            }
            Text("›", color = palette.inkSecondary, fontSize = 24.sp)
        }
    }
}

/** Official MGM status. Never shows a warning unless it came from an authorized official source (none yet). */
@Composable
private fun MGMStatusCard() {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current
    HomeCard {
        Text("🛡️ Resmi MGM uyarıları", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(ConfiguredMGMWarningProvider.UNAVAILABLE_REASON, color = palette.inkSecondary, fontSize = 14.sp)
        Text(
            "Resmi uyarıları mgm.gov.tr'de kontrol et ↗", color = palette.accent, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { uri.openUri(MGMOfficialPage.WARNINGS) }.padding(vertical = 14.dp),
        )
    }
}
