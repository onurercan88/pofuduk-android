package com.pofuduk.app.home

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.shape.CircleShape
import com.pofuduk.app.share.ClipDialog
import com.pofuduk.app.ui.ActivityBarIcons
import com.pofuduk.app.ui.InfoBadge
import com.pofuduk.app.ui.bottomBar
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import com.pofuduk.core.clip.WeatherClipTexts
import com.pofuduk.core.model.LocationSource
import com.pofuduk.app.ui.squish
import com.pofuduk.app.ui.RoundIconButton
import com.pofuduk.app.ui.PofudukIcons
import com.pofuduk.app.ui.PillButton
import com.pofuduk.app.ui.IconLabel
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ripple
import androidx.compose.material3.Icon
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.pofuduk.app.AppClock
import com.pofuduk.app.attribution.AppleWeatherAttribution
import com.pofuduk.app.character.CharacterView
import com.pofuduk.app.settings.SettingsDialog
import com.pofuduk.app.settings.subtitleFontSize
import com.pofuduk.app.longrange.LongRangeDialog
import com.pofuduk.app.longrange.LongRangeUiState
import com.pofuduk.app.matchday.MatchDayCard
import com.pofuduk.app.matchday.MatchDayDialog
import com.pofuduk.app.rainmap.RainMapDialog
import com.pofuduk.app.quiz.QuizDialog
import com.pofuduk.app.quiz.QuizViewModel
import com.pofuduk.app.travel.TravelDialog
import com.pofuduk.core.engine.DayOutlookEngine
import com.pofuduk.core.engine.HourlyCardDetails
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
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.app.skyworld.SkyWorldHost
import kotlinx.coroutines.delay
import com.pofuduk.core.conversation.QuestionSuggestionEngine
import com.pofuduk.core.datetime.TurkishFormatting
import com.pofuduk.core.matchday.MatchDayState
import com.pofuduk.core.matchday.MatchDayTexts
import com.pofuduk.core.mock.MockWeatherData.Scenario
import com.pofuduk.core.model.WeatherDataSource
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.quiz.QuizTexts
import com.pofuduk.core.util.capitalizedFirstTurkish
import java.time.Instant
import java.time.ZoneId

/** How long the arrow of a refresh is there at least: long enough for a slow phone to have drawn it. */
internal const val SHORTEST_REFRESH_MILLIS = 500L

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

    // The match has a place of its own, so the card does not wait for the home forecast.
    val matchDay by viewModel.matchDay.state.collectAsStateWithLifecycle()
    val matchDayCard = @Composable {
        if (viewModel.offersMatchDay(state.demoScenario != null)) MatchDayCard(matchDay, viewModel::openMatchDay)
    }

    val theme = state.theme
    val adventure by viewModel.adventure.state.collectAsStateWithLifecycle()
    PofudukTheme(forceDark = theme == WeatherTheme.NIGHT) {
        val palette = LocalPalette.current
        ActivityBarIcons(dark = palette.isDark)
        // The arrow only leaves when it was seen to be there: a refresh that is over at once (sample weather, no place) shows it for a
        // moment, too.
        var wasPulled by remember { mutableStateOf(false) }
        LaunchedEffect(wasPulled) {
            if (!wasPulled) return@LaunchedEffect
            delay(SHORTEST_REFRESH_MILLIS)
            wasPulled = false
        }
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
            isRefreshing = state.isRefreshing || wasPulled,
            onRefresh = { wasPulled = true; viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(backgroundGradient(theme, palette.isDark))),
        ) {
            val scroll = rememberScrollState()
            // One clock for the header and the cards: "Şimdi" and "Yarın" must not stay behind it.
            val now = currentMinute()
            val invited = adventure.stage == WeatherAdventureStage.INVITATION
            // The page may have moved up for the invitation's answers: afterwards the place and the date come back.
            var wasInvited by remember { mutableStateOf(false) }
            LaunchedEffect(invited) {
                if (!invited && wasInvited) {
                    delay(150)
                    scroll.animateScrollTo(0)
                }
                wasInvited = invited
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Header(state, now, onToggleSound = viewModel::toggleSound, onChangePlace = viewModel::openLocationPicker, onSettings = viewModel::openSettings)
                    if (viewModel.showsUpdate(state)) UpdateCard(onLater = viewModel.update::putOff)
                    // Today's temperature above Pofuduk, in the order of the iOS home screen.
                    TemperatureHero(state)
                    CharacterView(
                        state.appearance,
                        size = characterSize(),
                        // Not redrawn behind a full screen; where he is told to speak, he talks in the speech bar.
                        isPaused = viewModel.skyWorld != null || state.showQuiz || state.showMatchDay || state.showLongRange ||
                            state.showTravel || state.showClothing,
                        // No ripple: it would draw a grey square behind him, and he answers a touch himself.
                        modifier = Modifier
                            .clickable(null, indication = null, onClickLabel = "Pofuduk'a dokun", role = Role.Button) { viewModel.onCharacterTap() }
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction("Konuşmayı başlat veya duraklat") { viewModel.togglePause(); true },
                                )
                            },
                    )
                    // It stays through his laugh after "Hadi keşfedelim!", so the weather card does not flash back.
                    if (invited || viewModel.isOpeningSkyWorld) Invitation(state, viewModel::acceptSkyWorld, viewModel::declineGame, viewModel::acceptGame) else {
                        SubtitleCard(state, onStop = viewModel::stop, onTogglePause = viewModel::togglePause)
                        // "Kar ne zaman yağacak?" and the like: the answer's summary, and the screen with the detail.
                        state.message.action?.let {
                            PillButton(it.title, viewModel::performAnswerAction, Modifier.fillMaxWidth(), icon = PofudukIcons.Calendar)
                        }
                    }
                    when (val load = state.loadState) {
                        is LoadState.NeedsLocation -> LocationPromptCard(load.prompt, askLocation, openSettings, viewModel::openLocationPicker)
                        is LoadState.Failed -> FailedCard(load.reason, viewModel::refresh, viewModel::openLocationPicker)
                        LoadState.Loading -> if (state.snapshot == null) Text("Hava durumuna bakıyorum…", color = palette.ink)
                        LoadState.Loaded -> Unit
                    }
                    // Also while a newer forecast is on its way: the page stays as it is until then.
                    if (state.snapshot != null) {
                        HourlyCard(state, now)
                        // Like iOS: only where the published images reach (Turkey and its surroundings), not for Düsseldorf.
                        if (com.pofuduk.core.rainmap.RainMap.coverage.contains(state.snapshot.place.coordinate)) {
                            EntryCard("🗺️", "Yağış Haritası", "Yağmur ve kar çevrende nereye gidiyor?", viewModel::openRainMap)
                        }
                        TomorrowCard(state, now)
                        // Tomorrow's advice right under tomorrow's weather; today's is one tap away ("Bugün").
                        val today = now.atZone(state.snapshot.place.timeZone).toLocalDate()
                        val tomorrowWear = remember(state.snapshot, today) { viewModel.clothing(dayOffset = 1) }
                        tomorrowWear?.let { ClothingHomeCard("Yarın Ne Giysem?", it) { viewModel.openClothing(dayOffset = 1) } }
                        if (viewModel.offersClips(state)) {
                            EntryCard("🎬", WeatherClipTexts.CARD_TITLE, WeatherClipTexts.CARD_SUBTITLE, viewModel::openClips)
                        }
                        matchDayCard()
                        EntryCard(
                            "🔭", "Önümüzdeki Günlerde Hava Nasıl?",
                            "Gelecek günleri farklı senaryolarla birlikte inceleyelim.", viewModel::openLongRange,
                        )
                        EntryCard("🧳", "Seyahat Hava Durumu", "Gideceğin yerin havasını öğren", viewModel::openTravel)
                        quizCard()
                        if (state.advice.isNotEmpty()) AdviceCard(state.advice)
                        MGMStatusCard()
                    } else {
                        matchDayCard()
                        quizCard()
                    }
                    state.demoScenario?.let { ScenarioPicker(it, viewModel::setDemo) }
                    val cardSource = (matchDay as? MatchDayState.Loaded)?.report?.uncreditedSnapshot(state.snapshot)
                        ?.takeIf { viewModel.offersMatchDay(state.demoScenario != null) }
                    Footer(state, cardSource, onDemo = viewModel::setDemo)
                }
                // Pinned to the bottom; stays above the keyboard and the navigation bar. Always there: a question that names a place
                // needs no home forecast.
                AskBar(
                    state, onInput = viewModel::onInputChange, onSend = viewModel::send, onMic = onMic, onSuggestion = viewModel::ask,
                    modifier = Modifier.fillMaxWidth().bottomBar(),
                )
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
        // At the bottom of the screens over this one. Not where there is another voice, or none: the quiz, the games, the map, the clip.
        val speechBar = @Composable { SpeechBar(state, onTogglePause = viewModel::togglePause, onStop = viewModel::stop) }
        if (state.showClothing) {
            ClothingDialog(
                theme = theme, day = state.clothingDay,
                recommendation = remember(state.snapshot, state.clothingDay) { viewModel.clothing(state.clothingDay) },
                onSelectDay = viewModel::selectClothingDay, onSpeak = viewModel::speakClothing, onDismiss = viewModel::closeClothing,
                speechBar = speechBar,
            )
        }
        if (state.showTravel) {
            TravelDialog(state.travel, viewModel, onDismiss = viewModel::closeTravel, speechBar = speechBar)
        }
        if (state.showRainMap) {
            RainMapDialog(
                viewModel.rainMap,
                state.snapshot?.place,
                hourly = state.snapshot?.hourly.orEmpty(),
                hourlySource = state.snapshot?.source?.attribution.orEmpty(),
                forecastStale = state.isStale,
                onDismiss = viewModel::closeRainMap,
            )
        }
        viewModel.clips?.let { studio ->
            val clips by studio.state.collectAsStateWithLifecycle()
            clips?.let { ClipDialog(it, studio, playsAtOnce = state.soundOn) }
        }
        if (state.showMatchDay) {
            MatchDayDialog(
                matchDay, onSelect = viewModel::chooseClub, onLoad = viewModel.matchDay::load,
                onNarrate = viewModel::narrateMatchDay, onDismiss = viewModel::closeMatchDay, speechBar = speechBar,
            )
        }
        if (state.showLongRange) {
            LongRangeDialog(
                state.longRange,
                // The first days come from the home place's forecast; another place has only the report's.
                nextDays = remember(state.snapshot, state.longRangePlace, state.longRange) {
                    val report = (state.longRange as? LongRangeUiState.Loaded)?.analysis?.report
                    DayOutlookEngine().daysAfterTomorrow(
                        state.snapshot?.takeIf { state.longRangePlace == null }, AppClock.now(), report = report,
                    )
                },
                onLoad = viewModel::loadLongRange, onNarrate = viewModel::narrateLongRange,
                onDismiss = viewModel::closeLongRange, speechBar = speechBar,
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
        // The Sky World covers the home screen, which stays as it was underneath.
        SkyWorldHost(viewModel.skyWorld, viewModel.showsSkyLoading, viewModel.adventureFeedback)
    }
}

@Composable
private fun Header(state: HomeUiState, now: Instant, onToggleSound: () -> Unit, onChangePlace: () -> Unit, onSettings: () -> Unit) {
    val palette = LocalPalette.current
    val place = state.snapshot?.place
    val zone = place?.timeZone ?: ZoneId.systemDefault()
    val canChange = state.demoScenario == null
    val info = @Composable { modifier: Modifier ->
        Column(
            modifier.then(if (canChange) Modifier.clickable(onClickLabel = "Konumu değiştir", onClick = onChangePlace) else Modifier),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (place != null) {
                    val pin = if (place.source == LocationSource.GPS) PofudukIcons.LocationArrow else PofudukIcons.Pin
                    Icon(pin, contentDescription = null, tint = palette.ink, modifier = Modifier.size(22.dp))
                }
                Text(
                    place?.displayName ?: "Pofuduk", color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                )
                // Tapping the name changes the place.
                if (canChange) {
                    Icon(PofudukIcons.ChevronDown, contentDescription = null, tint = palette.ink, modifier = Modifier.size(14.dp))
                }
            }
            // With the time over there: it may be a city abroad.
            val clock = if (place == null) "" else " · ${TurkishFormatting.clockTime(now, zone)}"
            Text(TurkishFormatting.longDate(now, zone) + clock, color = palette.ink, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (state.demoScenario != null) InfoBadge("Örnek veri")
                if (state.isStale) InfoBadge("Güncel olmayabilir")
            }
            if (state.isLastKnownLocation) {
                Row(Modifier.padding(top = 4.dp)) { InfoBadge("Son bilinen konum · yenilemek için aşağı çek") }
            }
        }
    }
    val buttons = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundIconButton(PofudukIcons.Gear, "Ayarlar", onClick = onSettings)
            RoundIconButton(
                if (state.soundOn) PofudukIcons.SpeakerOn else PofudukIcons.SpeakerOff,
                if (state.soundOn) "Ses açık" else "Ses kapalı",
                onClick = onToggleSound,
            )
        }
    }
    // At large text the buttons get a row of their own, so the place name has the whole width.
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { buttons() }
            info(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            info(Modifier.weight(1f))
            buttons()
        }
    }
}

/** The present moment, renewed with every minute of the clock while the app is on screen. */
@Composable
private fun currentMinute(): Instant {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(AppClock.now()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = AppClock.now()
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
    return now
}

@Composable
fun HomeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(24.dp)
    // A card that opens something springs under the finger, like the buttons.
    val tap = if (onClick == null) {
        Modifier
    } else {
        val interaction = remember { MutableInteractionSource() }
        Modifier
            .squish(interaction, pressedScale = 0.97f)
            .clip(shape)
            .clickable(interaction, ripple(), onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
    }
    Surface(
        modifier = modifier.fillMaxWidth().then(tap),
        shape = shape,
        color = palette.surface,
        border = BorderStroke(1.dp, palette.surfaceStroke),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/**
 * Smaller on short screens (and with large text), so the speech card's play button is not behind the ask bar when
 * the screen opens. 499 dp is what the rest of the page down to that button takes.
 */
@Composable
private fun characterSize(): Dp {
    val room = LocalConfiguration.current.screenHeightDp - 499 - (LocalDensity.current.fontScale - 1f) * 200
    return (room / 1.35f).coerceIn(120f, 220f).dp
}

/** Pofuduk's invitation to the game, scrolled into view: the answers must not stay below the screen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Invitation(state: HomeUiState, onAccept: () -> Unit, onDecline: () -> Unit, onQuickGame: () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        requester.bringIntoView()
    }
    AdventureInvitationCard(
        state.track, subtitleFontSize(state.preferences.subtitleSize), Modifier.bringIntoViewRequester(requester),
        onAccept = onAccept, onDecline = onDecline,
        sentences = SkyWorldTexts.invitation, acceptTitle = SkyWorldTexts.ACCEPT_BUTTON, declineTitle = SkyWorldTexts.DECLINE_BUTTON,
        quickGameTitle = SkyWorldTexts.QUICK_GAME_BUTTON, onQuickGame = onQuickGame,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(suggestions: List<String>, onSuggestion: (String) -> Unit) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        suggestions.forEach { s ->
            Text(
                s, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    // Tinted: these sit on the ask bar, where a card colour would not show.
                    .background(palette.accent.copy(alpha = 0.12f), RoundedCornerShape(50))
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onSuggestion(s) }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskBar(
    state: HomeUiState,
    onInput: (String) -> Unit,
    onSend: () -> Unit,
    onMic: () -> Unit,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val text = state.inputText
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    // The keyboard would hide the answer (like iOS).
    val send = { focus.clearFocus(); onSend() }
    // Closing the keyboard (Back) leaves the field focused; the suggestions would stay behind.
    val keyboardOpen = WindowInsets.isImeVisible
    var keyboardWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardOpen) {
        if (keyboardWasOpen && !keyboardOpen) focus.clearFocus()
        keyboardWasOpen = keyboardOpen
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.microphoneMessage?.let {
            Text(it, color = palette.inkSecondary, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        // Offered while a question is being written, so they take no room from the page otherwise, and after a
        // question that could not be understood (like iOS).
        if ((focused || state.lastQuestionNotUnderstood) && text.isEmpty() && !state.isListening) {
            // Worth asking now: the time of day and the forecast decide.
            val zone = state.snapshot?.place?.timeZone ?: ZoneId.systemDefault()
            val suggestions = QuestionSuggestionEngine().suggestions(AppClock.now(), zone, state.snapshot, state.lastTopic)
            Suggestions(suggestions) { focus.clearFocus(); onSuggestion(it) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val line = palette.inkSecondary.copy(alpha = 0.45f)
            OutlinedTextField(
                value = text,
                onValueChange = onInput,
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                maxLines = 3,
                shape = RoundedCornerShape(28.dp),
                placeholder = {
                    Text(
                        when {
                            state.isListening -> "Dinliyorum…"
                            focused -> "Örn. “Akşam yağmur var mı?”"
                            else -> "Pofuduk'a sor"
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink,
                    focusedContainerColor = palette.surfaceStrong, unfocusedContainerColor = palette.surfaceStrong,
                    focusedBorderColor = palette.accent, unfocusedBorderColor = if (state.isListening) palette.accent else line,
                    unfocusedPlaceholderColor = palette.inkSecondary, focusedPlaceholderColor = palette.inkSecondary,
                ),
            )
            RoundIconButton(
                if (state.isListening) PofudukIcons.Stop else PofudukIcons.Mic,
                if (state.isListening) "Dinlemeyi bitir" else "Sesli sor",
                prominent = state.isListening, compact = !state.isListening, onClick = { focus.clearFocus(); onMic() },
            )
            if (text.isNotBlank() && !state.isListening) {
                RoundIconButton(PofudukIcons.Send, "Sor", prominent = true, enabled = !state.isThinking, onClick = send)
            }
        }
    }
}

@Composable
private fun TemperatureHero(state: HomeUiState) {
    val palette = LocalPalette.current
    val c = state.snapshot?.current ?: return
    // Side by side, one under the other at large text.
    val stacked = LocalDensity.current.fontScale >= 1.5f
    val size = if (LocalConfiguration.current.screenHeightDp < 700) 48.sp else 64.sp
    val temperature = @Composable {
        Text(TurkishFormatting.shortTemperature(c.temperature), color = palette.ink, fontSize = size, fontWeight = FontWeight.SemiBold)
    }
    val words = @Composable {
        Column(horizontalAlignment = if (stacked) Alignment.CenterHorizontally else Alignment.Start) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WeatherIcon(c.condition, night = !c.isDay, Modifier.size(24.dp))
                Text(
                    TurkishFormatting.conditionName(c.condition, c.isDay).capitalizedFirstTurkish(),
                    color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            Text("Hissedilen ${TurkishFormatting.shortTemperature(c.feelsLike)}", color = palette.ink, fontSize = 14.sp)
        }
    }
    val read = Modifier.semantics(mergeDescendants = true) {}
    if (stacked) {
        Column(read, horizontalAlignment = Alignment.CenterHorizontally) {
            temperature()
            words()
        }
    } else {
        Row(read, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            temperature()
            words()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdviceCard(advice: List<String>) {
    val palette = LocalPalette.current
    HomeCard {
        IconLabel(PofudukIcons.Sparkles, "Pofuduk'un önerileri", palette.ink, Modifier.semantics { heading() }, iconColor = palette.accent)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            advice.forEach {
                Text(
                    it, color = palette.ink, fontSize = 14.sp,
                    modifier = Modifier
                        .background(if (palette.isDark) palette.spokenMark else palette.highlight.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun HourlyCard(state: HomeUiState, now: Instant) {
    val palette = LocalPalette.current
    val snapshot = state.snapshot ?: return
    val zone = snapshot.place.timeZone
    val hours = snapshot.upcomingHours(now)
    val details = HourlyCardDetails(snapshot.current, low = state.analysis?.minTemperature, high = state.analysis?.maxTemperature)
    HomeCard {
        Text("Saatlik", color = palette.ink, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        val scroll = rememberScrollState()
        // No line kept for the rain chance on a dry day: the figures below would float away from the hours.
        val anyRain = hours.any { (it.precipitationProbability ?: 0) >= 20 }
        Row(
            Modifier
                .fillMaxWidth()
                .edgeFade(fadeStart = scroll.canScrollBackward, fadeEnd = scroll.canScrollForward)
                .horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            hours.forEachIndexed { i, h ->
                val rain = h.precipitationProbability?.takeIf { it >= 20 }
                val night = isNight(h.time, snapshot.daily, zone)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    // Fixed width: the next hour peeks in at the edge, so the row reads as scrollable.
                    modifier = Modifier.widthIn(min = 56.dp).semantics(mergeDescendants = true) {},
                ) {
                    Text(if (i == 0) "Şimdi" else TurkishFormatting.clockTime(h.time, zone), color = palette.inkSecondary, fontSize = 13.sp)
                    WeatherIcon(
                        h.condition, night, Modifier.size(28.dp).semantics {
                            contentDescription = TurkishFormatting.conditionName(h.condition, !night)
                        },
                    )
                    Text(TurkishFormatting.shortTemperature(h.temperature), color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    if (anyRain) {
                        Text(
                            rain?.let { "%$it" } ?: " ", color = palette.accent, fontSize = 12.sp,
                            modifier = Modifier.semantics { if (rain != null) contentDescription = "yağış ihtimali yüzde $rain" },
                        )
                    }
                }
            }
        }
        Column(
            Modifier.clearAndSetSemantics { contentDescription = details.accessibilityLabel },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (details.range.isNotEmpty()) Text(details.range.joinToString(" · "), color = palette.ink, fontSize = 14.sp)
            Text(details.air.joinToString(" · "), color = palette.inkSecondary, fontSize = 14.sp)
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
                    shape = CircleShape,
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
private fun Footer(state: HomeUiState, matchCardSource: WeatherSnapshot?, onDemo: (Scenario?) -> Unit) {
    val palette = LocalPalette.current
    val snapshot = state.snapshot
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 16.dp)) {
        if (snapshot != null) ForecastSource(snapshot, snapshot.place.timeZone)
        if (matchCardSource != null) {
            Text(MatchDayTexts.CARD_SOURCE, color = palette.ink, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            ForecastSource(matchCardSource, ZoneId.systemDefault())
        }
        if (listOfNotNull(snapshot, matchCardSource).any { it.source != WeatherDataSource.DEMO }) {
            Text(
                "Tahminler bilgilendirme amaçlıdır ve kesinlik garanti edilmez.", color = palette.ink, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            )
        }
        TextButton(onClick = { onDemo(if (state.demoScenario == null) Scenario.SUNNY else null) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(
                if (state.demoScenario == null) "Örnek verilerle göster" else "Canlı tahmine dön",
                color = palette.ink, textDecoration = TextDecoration.Underline,
            )
        }
    }
}

/** Where a forecast comes from and when it was fetched ([clockZone]'s time). For a Column that centres its content. */
@Composable
fun ForecastSource(snapshot: WeatherSnapshot, clockZone: ZoneId) {
    val palette = LocalPalette.current
    val time = TurkishFormatting.clockTime(snapshot.retrievedAt, clockZone)
    if (snapshot.source == WeatherDataSource.DEMO) {
        Text("Kaynak: örnek veri — gerçek bir tahmin değil.", color = palette.ink, fontSize = 12.sp)
        return
    }
    Text("Tahmin: ${snapshot.source.attribution} · $time itibarıyla", color = palette.ink, fontSize = 12.sp)
    if (snapshot.source == WeatherDataSource.APPLE_WEATHER) {
        AppleWeatherAttribution(isPrimarySource = true, modifier = Modifier.padding(top = 4.dp))
    } else if (snapshot.source == WeatherDataSource.OPEN_METEO) {
        OpenMeteoLink("Hava verisi: Open-Meteo.com (CC BY 4.0)")
    }
    if (snapshot.crossCheckSource == WeatherDataSource.APPLE_WEATHER) AppleWeatherAttribution(isPrimarySource = false)
    // Apple forecast whose precipitation was completed from Open-Meteo (shown only when it was used).
    if (snapshot.crossCheckSource == WeatherDataSource.OPEN_METEO) OpenMeteoLink("Yağış kontrolü: Open-Meteo.com (CC BY 4.0)")
}

/** Open-Meteo credit (CC BY 4.0) linking to its site. */
@Composable
fun OpenMeteoLink(text: String) {
    val uri = LocalUriHandler.current
    Text(
        text,
        color = LocalPalette.current.ink, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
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
    HomeCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(emoji, fontSize = 28.sp, modifier = Modifier.clearAndSetSemantics {}) // decorative, as on iOS
            Column(Modifier.weight(1f)) {
                Text(title, color = palette.ink, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.inkSecondary, fontSize = 13.sp)
            }
            Icon(PofudukIcons.ChevronRight, contentDescription = null, tint = palette.inkSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

/** Official MGM status. Never shows a warning unless it came from an authorized official source (none yet). */
@Composable
private fun MGMStatusCard() {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current
    HomeCard {
        IconLabel(PofudukIcons.ShieldCheck, "Resmi MGM uyarıları", palette.ink, Modifier.semantics { heading() }, iconColor = palette.accent)
        Text(ConfiguredMGMWarningProvider.UNAVAILABLE_REASON, color = palette.inkSecondary, fontSize = 14.sp)
        IconLabel(
            PofudukIcons.External, "Resmi uyarıları mgm.gov.tr'de kontrol et", palette.accent,
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { uri.openUri(MGMOfficialPage.WARNINGS) }.padding(vertical = 14.dp),
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}
