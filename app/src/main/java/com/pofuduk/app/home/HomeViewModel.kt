package com.pofuduk.app.home

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pofuduk.app.AppClock
import com.pofuduk.app.BuildConfig
import com.pofuduk.core.provider.UrlConnectionHttpClient
import com.pofuduk.app.graph
import com.pofuduk.app.minigame.AdventureDebug
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.share.ClipStudio
import com.pofuduk.app.skyworld.SkyWorldCoordinator
import com.pofuduk.app.skyworld.SkyWorldHub
import com.pofuduk.app.speech.ScreenVoice
import com.pofuduk.core.clip.ClipForecast
import com.pofuduk.core.notification.MorningBriefingEngine
import com.pofuduk.app.speech.SpeechListener
import com.pofuduk.app.speech.SpeechRecognitionService
import com.pofuduk.app.speech.SpeechService
import com.pofuduk.app.longrange.LongRangeUiState
import com.pofuduk.app.rainmap.DemoRainMapProvider
import com.pofuduk.app.rainmap.clearMapCache
import com.pofuduk.core.provider.OpenMeteoProvider
import com.pofuduk.core.rainmap.RainMapProviding
import com.pofuduk.core.conversation.ConversationManager
import com.pofuduk.core.conversation.PlaceMention
import com.pofuduk.core.conversation.ResolvedQuery
import com.pofuduk.core.conversation.WeatherTopic
import com.pofuduk.core.longrange.LongRangeError
import com.pofuduk.core.longrange.LongRangeForecastService
import com.pofuduk.core.longrange.LongRangeForecasting
import com.pofuduk.core.longrange.LongRangeNarration
import com.pofuduk.core.conversation.TravelWeatherService
import com.pofuduk.core.conversation.WeatherQueryService
import com.pofuduk.app.speech.VoiceOption
import com.pofuduk.app.widget.WidgetUpdater
import com.pofuduk.core.engine.TravelSummary
import java.time.LocalDate
import java.time.ZoneId
import com.pofuduk.core.data.bundled
import com.pofuduk.core.matchday.Club
import com.pofuduk.core.matchday.ClubCatalog
import com.pofuduk.core.matchday.MatchDayController
import com.pofuduk.core.matchday.MatchDayService
import com.pofuduk.core.matchday.demoMatchDayService
import com.pofuduk.core.mock.DemoWeatherRepository
import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.engine.ClothingRecommendation
import com.pofuduk.core.engine.ClothingRecommendationEngine
import com.pofuduk.core.engine.LastKnownLocationRetry
import com.pofuduk.core.engine.WeatherAnalysis
import com.pofuduk.core.engine.WeatherSummaryEngine
import com.pofuduk.core.minigame.WeatherAdventureController
import com.pofuduk.core.minigame.WeatherAdventureStage
import com.pofuduk.core.minigame.WeatherAdventureTexts
import com.pofuduk.core.mock.MockWeatherData
import com.pofuduk.core.model.Briefing
import com.pofuduk.core.model.BriefingAction
import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.IntroductionStore
import com.pofuduk.core.model.LocationIssue
import com.pofuduk.core.model.LocationPermission
import com.pofuduk.core.model.LocationResolution
import com.pofuduk.core.model.LocationSource
import com.pofuduk.core.model.Place
import com.pofuduk.core.model.TapReaction
import com.pofuduk.core.model.TapReactionPlayback
import com.pofuduk.core.model.UserPreferences
import com.pofuduk.core.model.VoiceTone
import com.pofuduk.core.model.WeatherSnapshot
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.provider.WeatherException
import com.pofuduk.core.provider.renewedSnapshot
import com.pofuduk.core.quiz.QuizController
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SpeechPace
import com.pofuduk.core.speech.SpokenWordCue
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.update.AppVersion
import com.pofuduk.core.update.UpdateNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

sealed interface LocationPrompt {
    data object Explanation : LocationPrompt
    data class Issue(val issue: LocationIssue) : LocationPrompt
}

sealed interface LoadState {
    data object Loading : LoadState
    data object Loaded : LoadState
    data class Failed(val reason: String) : LoadState
    data class NeedsLocation(val prompt: LocationPrompt) : LoadState
}

/** What "Konum seç" found for the typed text, and what becomes of the place that was tapped. */
data class PlacePickerState(
    val results: List<Place> = emptyList(),
    /** More may still be found: nobody is told yet that there is nothing. */
    val isSearching: Boolean = false,
    /** The tapped place abroad, until its time zone is known. */
    val loading: Place? = null,
    /** The time zone could not be had: the picker stays open and says so. */
    val loadFailed: Boolean = false,
)

/** The screens with "Pofuduk anlatsın". */
enum class TellingScreen { MATCH_DAY, LONG_RANGE, TRAVEL, CLOTHING }

data class HomeUiState(
    val loadState: LoadState = LoadState.Loading,
    /** Non-null = labelled demo mode with built-in sample data. */
    val demoScenario: MockWeatherData.Scenario? = null,
    val snapshot: WeatherSnapshot? = null,
    /** The place of this screen, known as soon as it is found: its forecast may still be loading, or could not be loaded. */
    val homePlace: Place? = null,
    val analysis: WeatherAnalysis? = null,
    val clothing: ClothingRecommendation? = null,
    /** Advice bullets of the briefing (kept while answers are spoken). */
    val advice: List<String> = emptyList(),
    /** What is being (or was last) said: the briefing, an answer or a status message. */
    val message: Briefing = Briefing(emptyList(), CharacterMood.THINKING, WeatherTheme.CLOUDY),
    val track: SubtitleTrack = SubtitleTrack(),
    /** A long answer ("Detaylı hava analizini anlat.") is told in parts: the parts still to come. */
    val pendingParts: List<Briefing> = emptyList(),
    /** The screen whose "Pofuduk anlatsın" started what he tells; null when it was started anywhere else. */
    val toldFrom: TellingScreen? = null,
    val restingMood: CharacterMood = CharacterMood.THINKING,
    val isSpeaking: Boolean = false,
    val speechCue: SpokenWordCue? = null,
    val tapReaction: TapReactionPlayback? = null,
    val soundOn: Boolean = true,
    /** Personalization (style, length, speech rate, voice, subtitle size), stored on device. */
    val preferences: UserPreferences = UserPreferences(),
    val showTravel: Boolean = false,
    val travel: TravelUiState = TravelUiState(),
    val showLongRange: Boolean = false,
    /**
     * Set while the long-range screen was opened by an answer about another place ("Kars'ta kar ne zaman yağacak?");
     * null = the place on the home screen.
     */
    val longRangePlace: Place? = null,
    val longRange: LongRangeUiState = LongRangeUiState.Loading,
    val showRainMap: Boolean = false,
    val showMatchDay: Boolean = false,
    /** He can be heard; null while TextToSpeech is starting, unless the realistic voice is there. */
    val speechAvailable: Boolean? = null,
    /** The phone has a Turkish voice of its own; null while TextToSpeech is starting. */
    val hasPhoneVoice: Boolean? = null,
    /** Something is about to be said, but nothing is heard yet: the realistic voice needs a moment. */
    val isPreparingSpeech: Boolean = false,
    /** In the morning he is still asleep for a moment before he speaks. */
    val isWaking: Boolean = false,
    /** "Gerçekçi ses" is on but cannot be used: the phone's own voice speaks. */
    val realisticVoiceFailed: Boolean = false,
    val lastQuestion: String? = null,
    /** Topic of the previous question: its own suggestion is not offered again. */
    val lastTopic: WeatherTopic? = null,
    /** The last question could not be matched to anything: the suggestions stay visible under the answer then. */
    val lastQuestionNotUnderstood: Boolean = false,
    val isRefreshing: Boolean = false,
    val showLocationPicker: Boolean = false,
    val showSettings: Boolean = false,
    /** The quiz covers the screen; the home voice stays quiet while it does. */
    val showQuiz: Boolean = false,
    val placePicker: PlacePickerState = PlacePickerState(),
    /** Question being typed or dictated (partial speech results appear here). */
    val inputText: String = "",
    val isListening: Boolean = false,
    val isThinking: Boolean = false,
    /** Microphone status/disclosure shown above the ask bar. */
    val microphoneMessage: String? = null,
    /** "Ne Giysem?" detail, and the day it shows (0 = today, 1 = tomorrow). */
    val showClothing: Boolean = false,
    val clothingDay: Int = 1,
) {
    val theme: WeatherTheme get() = analysis?.theme ?: WeatherTheme.CLOUDY

    val appearance: CharacterAppearance
        get() {
            if (isWaking) return CharacterAppearance(CharacterMood.SLEEPING, theme, isMorningGreeting = true)
            val mood = when {
                tapReaction != null && !isListening -> CharacterMood.CELEBRATING // laughing eyes and sparkles
                isSpeaking -> CharacterMood.SPEAKING
                isListening -> CharacterMood.LISTENING
                isThinking -> CharacterMood.THINKING
                loadState is LoadState.Loading -> CharacterMood.THINKING
                loadState is LoadState.Failed -> CharacterMood.ERROR
                loadState is LoadState.NeedsLocation -> CharacterMood.LISTENING
                else -> restingMood
            }
            return CharacterAppearance(mood, theme, speechCue = speechCue, tapReaction = tapReaction)
        }

    /**
     * He is about to speak, speaks, is paused, or takes a breath between two parts: the screens over the home screen have the
     * [SpeechBar] then.
     */
    val isTelling: Boolean
        get() = isPreparingSpeech || track.isActive || track.status == PlaybackStatus.FINISHED && pendingParts.isNotEmpty()

    /** What a question that names no place is about. */
    val currentPlace: Place? get() = snapshot?.place ?: homePlace

    val isStale: Boolean get() = snapshot?.isStale(AppClock.now()) == true

    /** Not marked as old yet, but coming back to the app brings a newer one. */
    val isWorthRenewing: Boolean get() = snapshot?.isWorthRenewing(AppClock.now()) == true

    /** The device couldn't get a fix; the last GPS place (≤ 12 h) is shown. Pull to refresh tries again. */
    val isLastKnownLocation: Boolean get() = snapshot?.place?.source == LocationSource.LAST_KNOWN

    fun withoutForecast(): HomeUiState = copy(snapshot = null, analysis = null, clothing = null, advice = emptyList())

    /** [message] is about to be said. */
    fun preparing(message: Briefing, question: String?): HomeUiState = copy(
        message = message, track = SubtitleTrack.load(message.sentences),
        restingMood = if (loadState == LoadState.Loaded) message.restingMood else restingMood,
        lastQuestion = question, speechCue = null, isSpeaking = false, isPreparingSpeech = true, isWaking = false,
    )

    /** Nothing further is told. */
    fun withoutNarration(): HomeUiState = copy(pendingParts = emptyList(), toldFrom = null)

    /** Silent fallback in the middle of a narration: what was said and what was still to come, all on screen. */
    fun withoutAudio(): HomeUiState {
        val rest = pendingParts.flatMap { it.sentences }
        val sentences = track.sentences + rest
        val whole = if (rest.isEmpty()) track else SubtitleTrack.load(sentences)
        return withoutNarration().copy(
            track = whole.showAllWithoutAudio(), message = message.copy(sentences = sentences),
            isSpeaking = false, isPreparingSpeech = false, speechCue = null,
        )
    }

    /** He cannot be heard, or not any more: the words are on the home screen, so the screen that asked for them closes. */
    fun withTextAtHome(): HomeUiState {
        val shown = withoutAudio()
        return when (toldFrom) {
            TellingScreen.MATCH_DAY -> shown.copy(showMatchDay = false)
            TellingScreen.LONG_RANGE -> shown.copy(showLongRange = false, longRangePlace = null)
            TellingScreen.TRAVEL -> shown.copy(showTravel = false)
            TellingScreen.CLOTHING -> shown.copy(showClothing = false)
            null -> shown
        }
    }
}

/**
 * Home screen state machine: location (explanation before any system prompt) → forecast (Open-Meteo, cached)
 * → engines → speech. All wording comes from core; this class only wires it to speech and UI.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application), SpeechListener {
    private val preferences get() = _state.value.preferences
    private val summary = WeatherSummaryEngine()
    private val clothingEngine = ClothingRecommendationEngine()
    private val conversation = ConversationManager()
    private val personality get() = CharacterPersonalityEngine(preferences.style, preferences.briefingLength)

    private val graph = application.graph
    private val location = graph.location
    private val repository = graph.repository
    val notifications = graph.notifications
    private val introduction = IntroductionStore(
        graph.keyValue, knowsUser = location.preference.let { it.lastPlace != null || it.manualPlace != null },
    )

    /** "Pofuduk'un yeni sürümü var." */
    val update = UpdateCardState(
        UpdateNotice(AppVersion.ofCode(BuildConfig.VERSION_CODE), graph.keyValue), graph.storeVersions, now = { AppClock.now() },
    )

    private var tapCount = 0
    private var pendingAutoSpeak = false
    /** Whatever arrives after the app was left (the forecast, an answer) is only shown, never spoken. */
    var isOnScreen = true
    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var placeJob: Job? = null
    private var listenTimeout: Job? = null
    private val recognizer = SpeechRecognitionService(application)
    /** The ask bar already says why nothing was heard. */
    private var recognitionFailed = false

    /** Questions use the same data as the screen: live repository, or the demo scenario in demo mode. */
    private fun queryService(): WeatherQueryService = WeatherQueryService(
        _state.value.demoScenario?.let { DemoWeatherRepository(it, AppClock.now) } ?: repository,
        longRangeService(), AppClock.now,
    )

    private val _state = MutableStateFlow(
        HomeUiState(preferences = graph.userPreferences.load(), soundOn = graph.keyValue.getString(SOUND_KEY) != "0"),
    )
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** null on phones that cannot run it: Settings does not offer it then. */
    val realisticVoice = graph.realisticVoice

    private val speech = SpeechService(
        application, this, _state.value.preferences.voiceName, _state.value.preferences.voiceTone.pitchMultiplier,
        realisticVoice, _state.value.preferences.realisticVoice, ::isScreenReaderOn,
    )

    /** Speed of the voice, learned from its words (the mouth's time per letter). Only for [onWord]. */
    private var speechPace = SpeechPace()

    /** The mini game's sounds and vibration; the screen tells it which view it is on. */
    val adventureFeedback = AdventureFeedback(application)

    /** "Pofuduk'un Hava Macerası". It speaks with a synthesizer of its own, made only when it is opened. */
    val adventure = WeatherAdventureController(
        scoreStore = graph.adventureScores,
        makeVoice = { ScreenVoice(application).start(preferences) },
        feedback = adventureFeedback,
        scope = viewModelScope,
        isSoundOn = { _state.value.soundOn },
        isScreenReaderOn = ::isScreenReaderOn,
        configuration = AdventureDebug.configuration,
    )

    /** "Pofuduk'un Gökyüzü Dünyası", while it is open (it covers the home screen). */
    var skyWorld: SkyWorldHub? by mutableStateOf(null)
        private set

    /** The picture shown over the home screen between "Hadi keşfedelim!" and the world. */
    var showsSkyLoading by mutableStateOf(false)
        private set

    /** Through his laugh and the loading picture the invitation stays, so the weather card does not flash back. */
    var isOpeningSkyWorld by mutableStateOf(false)
        private set
    private var skyOpening: Job? = null

    /** The weather as it was last told on this screen: the speech card goes back to it after the game. */
    private var weatherBriefing: Briefing? = null

    /** When [weatherBriefing] is the morning greeting: the moment it was made. */
    private var greetedAt: Instant? = null

    /**
     * The bubble holds something of its own (an answer, a match, clothing advice): "Tekrar dinle" tells that again, and a
     * forecast that arrives meanwhile leaves it alone. False for the weather and for the words around the games (iOS `spoken`).
     */
    private var holdsNarration = false

    /** Whether that is about the home place, and which one that was: see [settleNarration]. */
    private var isAboutHome = true
    private var toldHome: Place? = null
    private val travelService get() = TravelWeatherService(_state.value.demoScenario?.let { DemoWeatherRepository(it, AppClock.now) } ?: repository, AppClock.now)
    private var travelSearchJob: Job? = null
    private var longRangeJob: Job? = null

    /** "Maç Günü": the favourite club's next match and the weather at its ground. */
    val matchDay = MatchDayController(viewModelScope, ::matchDayService)

    /**
     * Starts the next one of [HomeUiState.pendingParts] after a short pause (cancelled by stopping, a new answer, reloading or
     * turning the sound off).
     */
    private var nextPartJob: Job? = null

    /** With "Son bilinen konum" on screen the device fix is tried once more by itself (iOS 60f615c). */
    private val locationRetry = LastKnownLocationRetry(
        scope = viewModelScope,
        resolve = { location.resolve() },
        shownPlace = { _state.value.takeIf { it.loadState == LoadState.Loaded && it.demoScenario == null }?.snapshot?.place },
        // Same place: only the badge goes away, here and on the widget; a briefing being spoken goes on.
        onSamePlace = { _ ->
            _state.update { s -> s.copy(snapshot = s.snapshot?.let { it.copy(place = it.place.copy(source = LocationSource.GPS)) }) }
            _state.value.snapshot?.let { shown ->
                viewModelScope.launch(Dispatchers.Default) {
                    WidgetUpdater.publish(getApplication(), shown) { _state.value.snapshot?.place == shown.place }
                }
            }
        },
        // The weather he was about to tell has not begun: he tells the one of the right place instead.
        onOtherPlace = { _ -> load(autoSpeak = isWeatherUnheard, isRetry = true) },
    )

    /** "Pofuduk'tan Video Gönder"; null on phones without his voice. */
    val clips: ClipStudio? = realisticVoice?.let { voice ->
        ClipStudio(application, viewModelScope, voice, ClipForecast(OpenMeteoProvider(UrlConnectionHttpClient())), keepsVoice = { preferences.realisticVoice })
    }

    /** On the main thread, so that it never comes in the middle of TextToSpeech's own start. */
    private val voiceListener: () -> Unit = { viewModelScope.launch { showRealisticVoice(); speech.reportReady() } }

    /** The forecast could have been tried again, but he was occupied: Android says only once that the connection is back. */
    private var recoveryWaits = false

    /** The old forecast could have been loaded again, but he was occupied: made up for as soon as he is free. */
    private var staleReloadWaits = false

    /** It was tried without success: once more when the connection is back. */
    private var staleReloadFailed = false

    /** Quick settings are often closed seconds before the connection is really there. */
    private val connection = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch {
                // Also said at every start: a load that is under way uses the connection by itself.
                if (isOnScreen && (_state.value.loadState is LoadState.Failed || staleReloadFailed)) recover()
            }
        }
    }

    init {
        // Some phones refuse this in spite of the permission (seen with WorkManager): then only opening the app loads again.
        runCatching { application.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(connection) }
            .onFailure { Log.w(TAG, "no news about the connection: ${it.javaClass.simpleName}") }
        // Not Main.immediate: between two steps of one tap ("Şimdi değil", then his answer) he only seems to be free.
        viewModelScope.launch(Dispatchers.Main) {
            combine(
                _state, adventure.state, snapshotFlow { skyWorld != null || isOpeningSkyWorld }, clips?.state ?: flowOf(null),
            ) { _, _, _, _ -> isOccupied() }.distinctUntilChanged().collect { occupied ->
                // Only for what waited, so that a server that is down is not asked forever.
                if (!occupied && isOnScreen) if (recoveryWaits) recover() else if (staleReloadWaits) reloadIfStale()
            }
        }
        realisticVoice?.usableListeners?.add(voiceListener)
        showRealisticVoice()
        speech.reportReady() // "Gerçekçi ses" does not wait for TextToSpeech
        restoreFavouriteClub()
        load(autoSpeak = true, isStart = true)
    }

    // Loading

    /**
     * [isRetry]: nobody asked for it (the location or the forecast was tried again), so it does not cut off a match being told,
     * and a failure is shown without a word ([failsSilently]). [isStart]: the app was just opened, in the morning he is still
     * asleep then. [keepsForecast]: a failure is not even shown, the old forecast stays, and so does the answer in the bubble
     * ([reloadIfStale]).
     */
    private fun load(
        autoSpeak: Boolean, forceRefresh: Boolean = false, isRetry: Boolean = false, failsSilently: Boolean = isRetry,
        isStart: Boolean = false, keepsForecast: Boolean = false,
    ) {
        loadJob?.cancel()
        locationRetry.cancel()
        recoveryWaits = false
        staleReloadWaits = false
        staleReloadFailed = false
        val goesOn = isRetry && holdsNarration && (!isAboutHome || keepsForecast && !autoSpeak)
        if (!goesOn) {
            cancelNarration()
            speech.stop()
            holdsNarration = false
            if (adventure.stage == WeatherAdventureStage.INVITATION) showWeatherAgain() // its buttons go
        }
        adventure.decline()
        matchDay.load(forceRefresh) // its own answer in its own time: it needs neither the home place nor its forecast
        loadJob = viewModelScope.launch {
            _state.update {
                val loading = it.copy(loadState = LoadState.Loading, isWaking = false)
                // The forecast of before and its words stay on screen until there is a new answer.
                if (goesOn || it.snapshot != null) loading else loading.copy(isSpeaking = false, speechCue = null, track = SubtitleTrack())
            }
            val demo = _state.value.demoScenario
            val started = System.currentTimeMillis()
            val place: Place = if (demo != null) {
                MockWeatherData.istanbul
            } else {
                val r = location.resolve().also { Log.d(TAG, "location: ${System.currentTimeMillis() - started} ms") }
                val shown = _state.value
                val keeps = keepsForecast && shown.snapshot != null
                when (r) {
                    is LocationResolution.Resolved -> r.place
                    LocationResolution.NeedsPermissionExplanation ->
                        return@launch if (keeps && !shown.isStale) keepOldForecast() else enterNeedsLocation(LocationPrompt.Explanation)
                    is LocationResolution.NeedsUserChoice -> {
                        // No fix right now. A missing permission is the user's to decide, so that is shown once the forecast is old.
                        val isPassing = r.issue == LocationIssue.GPS_UNAVAILABLE || r.issue == LocationIssue.IP_UNAVAILABLE
                        if (keeps && (isPassing || !shown.isStale)) return@launch keepOldForecast()
                        return@launch enterNeedsLocation(LocationPrompt.Issue(r.issue))
                    }
                }
            }
            _state.update { it.copy(homePlace = place) }
            val now = AppClock.now()
            val loaded = try {
                if (demo != null) MockWeatherData.snapshot(demo, now, place)
                else repository.renewedSnapshot(place, forceRefresh, now, patienceMillis = if (keepsForecast) null else 5_000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (keepsForecast && _state.value.snapshot != null) return@launch keepOldForecast()
                val reason = ((e as? WeatherException)?.error ?: WeatherError.NETWORK).turkishExplanation
                val briefing = personality.unavailableBriefing(reason)
                weatherBriefing = briefing
                greetedAt = null
                settleNarration(place)
                _state.update { it.withoutForecast().copy(loadState = LoadState.Failed(reason), isRefreshing = false).showing(briefing) }
                if (autoSpeak && !failsSilently) {
                    tellWeather(briefing, wakes = isStart && MorningBriefingEngine().isWakeUpTime(now, place.timeZone))
                } else if (!holdsNarration) {
                    _state.update { it.copy(track = it.track.showBeginningWithoutAudio()) }
                }
                return@launch
            }
            val kept = if (keepsForecast) _state.value.snapshot?.keptInsteadOf(loaded) else null
            staleReloadFailed = kept != null
            val snapshot = kept ?: loaded
            Log.d(TAG, "forecast ready: ${System.currentTimeMillis() - started} ms (${snapshot.source})")
            val analysis = summary.analyze(snapshot, now)
            val clothing = clothingEngine.recommend(snapshot, now = now)
            val zone = snapshot.place.timeZone
            // "Pofuduk Günaydın": once per day, from the chosen time until noon (real forecasts only). Off screen nobody would hear
            // it, nor over a question that is about to be answered: onResume then greets.
            settleNarration(place, isLoaded = true)
            val morning = demo == null && isOnScreen && !holdsNarration && !_state.value.isThinking &&
                notifications.shouldGreet(zone, now)
            val briefing = if (morning) {
                notifications.markGreeted(zone, now)
                MorningBriefingEngine().briefing(snapshot, analysis, clothing = clothing, now = now, introducing = !introduction.isDone)
            } else {
                personality.briefing(analysis, clothing = clothing, introducing = !introduction.isDone)
            }
            weatherBriefing = briefing
            greetedAt = now.takeIf { morning }
            if (demo == null) {
                notifications.refresh(snapshot) // notifications are planned only from real forecasts
                launch(Dispatchers.Default) { WidgetUpdater.publish(getApplication(), snapshot) { isActive } } // the widget shows only those, too
            }
            val before = _state.value
            _state.update {
                it.copy(
                    loadState = LoadState.Loaded, snapshot = snapshot, analysis = analysis, clothing = clothing,
                    advice = briefing.advice, isRefreshing = false,
                ).showing(briefing)
            }
            lookForUpdate()
            // The 16-day report was opened for the home place, and that is another one now.
            if (before.showLongRange && before.longRangePlace == null && before.snapshot?.place?.displayName != snapshot.place.displayName) {
                loadLongRange()
            }
            if (snapshot.place.source == LocationSource.LAST_KNOWN) locationRetry.schedule()
            if (autoSpeak) {
                tellWeather(
                    briefing, wakes = morning || isStart && MorningBriefingEngine().isWakeUpTime(now, zone),
                    aloud = !morning || notifications.state.value.morning.speaksAutomatically,
                )
            }
        }
    }

    /** The quiet reload brought nothing: the forecast of before stays, marked as old once it is, and he says nothing. */
    private fun keepOldForecast() {
        staleReloadFailed = true
        val told = weatherBriefing
        _state.update {
            val kept = it.copy(homePlace = it.snapshot?.place, loadState = LoadState.Loaded, isRefreshing = false)
            // "Tekrar dinle" during the load goes on: its words are still right.
            if (told == null || it.track.isActive || it.isPreparingSpeech) kept else kept.showing(told.withoutRepeatedIntroduction())
        }
    }

    /**
     * What a load has brought, unless something else is being told or about to be answered. [wakes]: he sleeps for a moment
     * first. Not [aloud]: a greeting that is only shown.
     */
    private suspend fun tellWeather(briefing: Briefing, wakes: Boolean, aloud: Boolean = true) {
        if (holdsNarration || _state.value.isThinking) return
        if (wakes) {
            _state.update { it.copy(isWaking = true, track = it.track.showBeginningWithoutAudio()) }
            delay(WAKING_MILLIS)
            if (!_state.value.isWaking) return // something else was said meanwhile
            _state.update { it.copy(isWaking = false, track = it.track.showAllWithoutAudio()) }
        }
        if (aloud) speakWhenReady(briefing)
    }

    /**
     * Something told while the weather was loading goes on undisturbed ("Maç Günü" needs no home forecast), unless it was
     * about another home place or about none: "Önce bir konum seçmen gerekiyor." must not stay under a found city. The old
     * weather ("Tekrar dinle" during the load) ends, too: the bubble is about to get other words. [isLoaded]: so does
     * "Üzgünüm, … ulaşamadım" about the home place, now that its weather is here after all.
     */
    private fun settleNarration(home: Place?, isLoaded: Boolean = false) {
        val isSameHome = toldHome?.name == home?.name && toldHome?.district == home?.district
        val isOutdated = isLoaded && _state.value.message.restingMood == CharacterMood.ERROR
        val goesOn = holdsNarration && (!isAboutHome || (isSameHome && !isOutdated))
        if (goesOn) return
        holdsNarration = false
        cancelNarration()
        if (with(_state.value) { track.isActive || isPreparingSpeech }) speech.stop() // not his laugh
    }

    /** The weather, or why there is none, in the bubble, if it is free (see [settleNarration]). */
    private fun HomeUiState.showing(briefing: Briefing): HomeUiState = if (holdsNarration) {
        copy(restingMood = if (loadState == LoadState.Loaded) message.restingMood else briefing.restingMood)
    } else {
        copy(
            message = briefing, track = SubtitleTrack.load(briefing.sentences).showAllWithoutAudio(),
            restingMood = briefing.restingMood, lastQuestion = null,
        )
    }

    /** No weather is shown or spoken until the user decides how to share their location. */
    private fun enterNeedsLocation(prompt: LocationPrompt) {
        val briefing = personality.locationNeededBriefing(introducing = !introduction.isDone)
        weatherBriefing = briefing
        greetedAt = null
        settleNarration(home = null)
        _state.update {
            it.withoutForecast().copy(homePlace = null, loadState = LoadState.NeedsLocation(prompt), isRefreshing = false).showing(briefing)
        }
    }

    private fun speakWhenReady(briefing: Briefing) {
        // Not into the open microphone, nor over a question that is about to be answered; the text is already shown.
        if (_state.value.isListening || _state.value.isThinking) return
        when (_state.value.speechAvailable) {
            null -> pendingAutoSpeak = true
            true -> say(briefing, question = null, repeats = false)
            false -> Unit // text is already shown
        }
    }

    /** Told or shown again, the weather does not say a second time who he is. */
    private fun Briefing.withoutRepeatedIntroduction(): Briefing = if (introduction.isDone) onceKnown else this

    // User actions

    /** Pull to refresh / retry: an explicit request → Pofuduk tells the updated weather. */
    fun refresh() {
        _state.update { it.copy(isRefreshing = true) }
        load(autoSpeak = true, forceRefresh = true)
    }

    /** Called with the result of the system prompt, which is shown only after Pofuduk's explanation. */
    fun onPermissionResult() {
        location.permissionAnswered()
        closeLocationPicker()
        resetConversation()
        load(autoSpeak = true)
    }

    /**
     * The geocoder tells no time zone abroad. Without it the days and hours of the forecast would be wrong, so the place is
     * kept only once it is known; the picker stays open until then.
     */
    fun selectPlace(place: Place) {
        forgetTappedPlace()
        if (place.timeZoneIdentifier.isNotEmpty()) return showWeatherOf(place)
        _state.update { it.copy(placePicker = it.placePicker.copy(loading = place)) }
        placeJob = viewModelScope.launch {
            val complete = graph.placeLookup.withTimeZone(place)
            ensureActive()
            if (complete != null) return@launch showWeatherOf(complete)
            _state.update { it.copy(placePicker = it.placePicker.copy(loading = null, loadFailed = true)) }
        }
    }

    private fun showWeatherOf(place: Place) {
        location.selectManual(place)
        resetConversation()
        searchJob?.cancel()
        _state.update { it.copy(showLocationPicker = false, placePicker = PlacePickerState()) }
        load(autoSpeak = true, forceRefresh = true)
    }

    /** Something else was typed or chosen in the picker. */
    fun forgetTappedPlace() {
        placeJob?.cancel()
        _state.update { it.copy(placePicker = it.placePicker.copy(loading = null, loadFailed = false)) }
    }

    /** Something opens over this screen: the microphone's button is out of sight then, so he listens no more (as on iOS). */
    private fun cover(change: (HomeUiState) -> HomeUiState) {
        endListening(sendQuestion = false)
        _state.update(change)
    }

    fun openSettings() = cover { it.copy(showSettings = true) }
    fun closeSettings() = _state.update { it.copy(showSettings = false) }

    fun openQuiz() {
        stop()
        prepareVoice()
        _state.update { it.copy(showQuiz = true) }
    }

    fun closeQuiz() = _state.update { it.copy(showQuiz = false) }

    fun openLocationPicker() = cover { it.copy(showLocationPicker = true, placePicker = PlacePickerState()) }

    fun closeLocationPicker() {
        searchJob?.cancel()
        placeJob?.cancel()
        _state.update { it.copy(showLocationPicker = false, placePicker = PlacePickerState()) }
    }

    /** District/city search (debounced by the caller's typing; previous search is cancelled), then places abroad. */
    fun search(query: String) {
        searchJob?.cancel()
        forgetTappedPlace()
        if (query.trim().length < 2) {
            _state.update { it.copy(placePicker = PlacePickerState()) }
            return
        }
        _state.update { it.copy(placePicker = it.placePicker.copy(isSearching = true)) }
        searchJob = viewModelScope.launch {
            delay(350)
            graph.placePicker.results(query).collect { found ->
                _state.update { it.copy(placePicker = it.placePicker.copy(results = found)) }
            }
            ensureActive()
            _state.update { it.copy(placePicker = it.placePicker.copy(isSearching = false)) }
        }
    }

    /**
     * Back from system settings (permissions may have changed), reopened in the morning (daily greeting), with an old
     * forecast (quietly loaded again) or with the last known place on screen (the device fix is tried again).
     */
    fun onResume() {
        notifications.refreshPermission()
        matchDay.load() // silent; "Yarın" may have become "Bugün"
        lookForUpdate()
        speech.reviveIfLost()
        val current = _state.value
        clips?.renewIfOld()
        if (!isClipScreenOpen) prepareVoice() // a quiz or a game goes on with it, too
        // Nothing starts talking over a quiz, the game, a video or the rain map.
        if (current.showQuiz || current.showRainMap || skyWorld != null || adventure.stage.isPanelOpen || isClipScreenOpen) {
            reloadIfStale() // he is occupied: only remembered
            return
        }
        // A better voice may have been downloaded in the TTS engine meanwhile: re-pick (cheap, no speech).
        if (current.preferences.voiceName == null && !current.isSpeaking) speech.setVoice(null)
        val zone = current.snapshot?.place?.timeZone
        if (current.loadState == LoadState.Loaded && current.demoScenario == null && zone != null && notifications.shouldGreet(zone)) {
            load(autoSpeak = true)
            return
        }
        // Looks for the place again too, so it comes before the last known one.
        if (current.loadState == LoadState.Loaded && current.demoScenario == null && current.isWorthRenewing) {
            reloadIfStale()
            if (!staleReloadWaits) return
        }
        if (current.loadState == LoadState.Loaded && current.demoScenario == null && current.isLastKnownLocation) {
            locationRetry.retryNow() // the badge says the last fix failed: coming back is a good moment to try again
            return
        }
        recover()
    }

    /**
     * Opened again with the forecast of before: quietly a new one, as the widget's "Dokun, bakayım." promises. Only the greeting of the
     * morning is spoken, when it is still due (the app was opened behind the rain map, for example).
     */
    private fun reloadIfStale() {
        val s = _state.value
        val zone = s.snapshot?.place?.timeZone ?: return
        if (!isOnScreen || s.demoScenario != null || s.loadState != LoadState.Loaded || !s.isWorthRenewing) return
        staleReloadWaits = isBusy(countsPausedAnswer = false) || s.isPreparingSpeech
        if (!staleReloadWaits) load(autoSpeak = notifications.shouldGreet(zone), isRetry = true, keepsForecast = true)
    }

    /**
     * Without a forecast on screen, or with an old one that could not be replaced ([staleReloadFailed]): loads again when
     * what was missing may be back, the connection or the location. Called
     * when the user returns to the app, when the [connection] is back, and when only the window was covered: quick settings do
     * not pause the app. Closing a dialog comes here too, so nothing happens in any other state.
     */
    fun recover() {
        if (staleReloadFailed) return reloadIfStale()
        val s = _state.value.loadState
        val canLocate = s is LoadState.NeedsLocation && s.prompt is LocationPrompt.Issue &&
            location.permission == LocationPermission.AUTHORIZED
        if (s !is LoadState.Failed && !canLocate) return
        val isUnheard = isWeatherUnheard
        recoveryWaits = if (isUnheard) isBusy() else isOccupied()
        // Unheard, a failure is still to be told; so is the first one after the location was found.
        if (!recoveryWaits) load(autoSpeak = true, isRetry = true, failsSilently = s is LoadState.Failed && !isUnheard)
    }

    /** Once the forecast is on screen, and quietly: the store is asked at most once a day ([UpdateNotice]), never with sample weather. */
    private fun lookForUpdate() {
        val s = _state.value
        if (s.demoScenario != null || !isOnScreen || s.loadState != LoadState.Loaded) return
        viewModelScope.launch { update.refresh() }
    }

    /** The card about a newer version: not over sample weather. */
    fun showsUpdate(state: HomeUiState): Boolean = update.isSample || update.isDue && state.demoScenario == null

    /** What he is about to say about the weather, or why there is none, has not begun: something newer may take its place. */
    private val isWeatherUnheard: Boolean
        get() = with(_state.value) { isPreparingSpeech || isWaking || pendingAutoSpeak } && !holdsNarration

    /**
     * Nothing may start by itself now: something is open or loading, he listens, speaks, thinks or waits for the answer to
     * his invitation, or what the user asked for waits for "Devam et".
     */
    private fun isOccupied(): Boolean = isBusy() || _state.value.isPreparingSpeech

    /**
     * The same, apart from words that are about to begin. An answer that waits for "Devam et" does not hold up the quiet reload
     * (not [countsPausedAnswer]): it stays in the bubble as it is.
     */
    private fun isBusy(countsPausedAnswer: Boolean = true): Boolean = with(_state.value) {
        loadState == LoadState.Loading || showSettings || showLocationPicker || showQuiz || showClothing || showTravel ||
            showRainMap || showMatchDay || showLongRange || isClipScreenOpen || skyWorld != null || isOpeningSkyWorld ||
            adventure.stage != WeatherAdventureStage.NORMAL_HOME || isListening || isThinking ||
            isSpeaking || holdsNarration && (track.isActive || pendingParts.isNotEmpty()) &&
            (countsPausedAnswer || track.status != PlaybackStatus.PAUSED)
    }

    /**
     * Forgets what "Peki akşam?" would refer to, the suggestion state that went with it, and the home place: another one was
     * chosen, or none is left.
     */
    private fun resetConversation() {
        conversation.reset()
        _state.update { it.copy(lastTopic = null, lastQuestionNotUnderstood = false, homePlace = null) }
    }

    fun setDemo(scenario: MockWeatherData.Scenario?) {
        resetConversation()
        _state.update {
            // Sample weather never stands on the screen of the real one, nor the other way round.
            val kept = if ((scenario == null) == (it.demoScenario == null)) it else it.withoutForecast()
            kept.copy(demoScenario = scenario, lastQuestion = null)
        }
        matchDay.restart()
        load(autoSpeak = true)
    }

    fun playBriefing() {
        val s = _state.value
        val now = AppClock.now()
        val snapshot = s.snapshot
        val greets = snapshot != null && greetedAt?.let { MorningBriefingEngine().canRepeat(it, now, snapshot.place.timeZone) } == true
        val briefing = if (snapshot != null && !greets) { // also while a newer forecast is on its way
            personality.briefing(summary.analyze(snapshot, now), clothing = s.clothing, introducing = !introduction.isDone)
        } else {
            (weatherBriefing ?: s.message).withoutRepeatedIntroduction()
        }
        if (briefing.sentences.isEmpty()) return // still loading for the first time
        say(briefing, question = null, repeats = false)
    }

    /**
     * The speech card's play button. The realistic voice goes on where it was. TextToSpeech cannot pause, so pausing stops it and
     * keeps the sentence; going on starts that sentence again.
     */
    fun togglePause() {
        endListening(sendQuestion = false) // asking to hear him wins over the open microphone
        val s = _state.value
        val track = s.track
        when (track.status) {
            PlaybackStatus.SPEAKING -> fallSilent { it.didPause() }
            PlaybackStatus.PAUSED -> {
                if (s.soundOn && speech.resume()) {
                    _state.update {
                        val resumed = it.track.didResume()
                        it.copy(track = resumed, isSpeaking = resumed.status == PlaybackStatus.SPEAKING)
                    }
                    return
                }
                val spoken = s.soundOn && speech.speak(track.sentences, preferences.clampedSpeechRate, track.currentIndex ?: 0)
                if (!spoken) showTextAtHome()
            }
            else -> when {
                // Between two parts of a long narration the rest still follows, so not say(), which would drop it.
                holdsNarration -> speakNow(s.message, s.lastQuestion)
                // Its card has no such button, but TalkBack's action on him is always there.
                adventure.stage == WeatherAdventureStage.INVITATION -> inviteToPlay()
                else -> playBriefing()
            }
        }
    }

    /** Quiet until "Devam et", or for good when nothing was heard yet: [paused] says what the subtitles are then. */
    private fun fallSilent(paused: (SubtitleTrack) -> SubtitleTrack) {
        val spoken = _state.value.track
        val hasPaused = speech.pause()
        if (!hasPaused) speech.stop()
        _state.update {
            // A word may still have come before the pause; stopping has changed the subtitles already.
            it.copy(track = paused(if (hasPaused) it.track else spoken), isSpeaking = false, isPreparingSpeech = false, speechCue = null)
        }
    }

    /**
     * Never keep talking in the background. What he was saying waits for "Devam et", as on iOS, also when a ringing phone had
     * paused him before the call covered the app.
     */
    fun appDidLeave() {
        nextPartJob?.cancel()
        fallSilent { it.wasInterrupted(moreToCome = _state.value.pendingParts.isNotEmpty()) }
        endListening(sendQuestion = false)
    }

    // Clothing

    /** Advice for today (0) or tomorrow (1); null when the hourly forecast does not reach that day. */
    fun clothing(dayOffset: Int): ClothingRecommendation? =
        _state.value.snapshot?.let { clothingEngine.recommend(it, dayOffset = dayOffset, now = AppClock.now()) }

    fun openClothing(dayOffset: Int) = cover { it.copy(showClothing = true, clothingDay = dayOffset) }
    fun selectClothingDay(dayOffset: Int) = _state.update { it.copy(clothingDay = dayOffset) }
    fun closeClothing() = _state.update { it.copy(showClothing = false) }

    fun speakClothing(recommendation: ClothingRecommendation) = say(
        Briefing(recommendation.sentences, CharacterMood.HAPPY, _state.value.theme), question = null, from = TellingScreen.CLOTHING,
    )

    /** Stops speaking and listening. */
    fun stop() {
        cancelNarration()
        speech.stop()
        endListening(sendQuestion = false)
    }

    fun toggleSound() {
        val on = !_state.value.soundOn
        if (!on) {
            speech.stop()
            if (_state.value.pendingParts.isNotEmpty()) showEverythingWithoutAudio() else cancelNarration()
        }
        _state.update { it.copy(soundOn = on) }
        graph.keyValue.putString(SOUND_KEY, if (on) "1" else "0")
    }

    /** The field grows to 3 lines, so the Return key inserts "\n": treat it as "send" (like iOS). */
    fun onInputChange(text: String) {
        if (text.contains('\n')) {
            _state.update { it.copy(inputText = text.replace("\n", "")) }
            send()
        } else {
            _state.update { it.copy(inputText = text) }
        }
    }

    /** Sends the typed (or dictated) question. */
    fun send() {
        val text = _state.value.inputText
        _state.update { it.copy(inputText = "") }
        ask(text)
    }

    /** Typed or spoken question → answer for the place it names (or the current place), then spoken. */
    fun ask(text: String) {
        val question = text.trim()
        if (question.isEmpty() || _state.value.isThinking) return
        endListening(sendQuestion = false) // typed while he listens: that one is asked, not both
        cancelNarration()
        speech.stop()
        val query = conversation.interpret(question, AppClock.now())
        _state.update {
            it.copy(
                isThinking = true, isWaking = false, lastQuestion = question,
                microphoneMessage = it.microphoneMessage.takeIf { m -> m != HEARD_NOTHING },
                lastQuestionNotUnderstood = query.topic == WeatherTopic.UNKNOWN,
                lastTopic = if (query.topic.isSmallTalk) it.lastTopic else query.topic,
            )
        }
        viewModelScope.launch {
            val (asked, missing) = conversation.lookUp(query, graph.placeLookup::find)
            if (missing == null && asked.needsCurrentPlace) awaitHomePlace()
            val home = _state.value.currentPlace
            val answer = when {
                missing != null -> queryService().placeNotFound(missing)
                asked.topic == WeatherTopic.LONG_RANGE -> longRangeAnswer(asked, currentPlace = home)
                else -> queryService().answer(asked, currentPlace = home)
            }
            _state.update { it.copy(isThinking = false) }
            say(answer, question, aboutHome = missing == null && asked.province == null && asked.namedPlace == null, home = home)
        }
    }

    /** While the home place is still being looked for: until it is found, the load ends without one, or it takes too long. */
    private suspend fun awaitHomePlace() {
        withTimeoutOrNull(HOME_PLACE_WAIT_MILLIS) {
            _state.first { it.currentPlace != null || it.loadState != LoadState.Loading }
        }
    }

    // Microphone (permission is requested by the UI only when the user taps the mic)

    fun toggleListening(start: () -> Unit) {
        if (_state.value.isListening) finishListening() else start()
    }

    /** Called once RECORD_AUDIO is granted. Listens for one question, at most 10 s. */
    fun startListening() {
        if (!recognizer.isAvailable) {
            _state.update { it.copy(microphoneMessage = "Bu cihazda konuşma tanıma bulunamadı. Yazarak sorabilirsin.") }
            return
        }
        cancelNarration()
        speech.stop()
        recognitionFailed = false
        _state.update {
            it.copy(
                isListening = true, isWaking = false, inputText = "",
                microphoneMessage = if (recognizer.isOnDeviceSupported) null else SpeechRecognitionService.SERVER_NOTICE,
            )
        }
        recognizer.start(
            onResult = { text, isFinal ->
                if (!_state.value.isListening) return@start
                if (text.isNotEmpty()) _state.update { it.copy(inputText = text) }
                if (isFinal) endListening(sendQuestion = true)
            },
            onError = { message ->
                recognitionFailed = true
                _state.update { it.copy(microphoneMessage = message) }
            },
            onNotice = { message -> _state.update { it.copy(microphoneMessage = message) } },
        )
        listenTimeout?.cancel()
        listenTimeout = viewModelScope.launch {
            delay(10_000)
            finishListening()
            delay(3_000) // grace period for the final result of what was already said
            endListening(sendQuestion = true)
        }
    }

    fun microphoneDenied() = _state.update {
        it.copy(microphoneMessage = "Sesli soru için mikrofon izni gerekiyor. Yazarak da sorabilirsin.")
    }

    /** User tapped the mic again: stop recording; the final result is then sent. */
    private fun finishListening() {
        if (_state.value.isListening) recognizer.finishListening()
    }

    private fun endListening(sendQuestion: Boolean) {
        if (!_state.value.isListening) return
        listenTimeout?.cancel()
        recognizer.stop()
        _state.update { it.copy(isListening = false) }
        if (!sendQuestion) return
        if (_state.value.inputText.isNotBlank()) {
            send()
        } else if (!recognitionFailed) {
            _state.update { it.copy(microphoneMessage = HEARD_NOTHING) }
        }
    }

    /**
     * Tapping Pofuduk: he invites you to a game, also in the middle of what he is saying. Tapped again while the
     * invitation is up (or while he is busy), he just has fun.
     */
    fun onCharacterTap() {
        val s = _state.value
        val isBusy = s.isWaking || s.loadState == LoadState.Loading || s.isListening || s.isThinking
        if (adventure.stage == WeatherAdventureStage.NORMAL_HOME && !isBusy) inviteToPlay() else reactToTap()
    }

    private fun inviteToPlay() {
        _state.update { it.copy(tapReaction = null) }
        say(Briefing(SkyWorldTexts.invitation, CharacterMood.HAPPY, _state.value.theme), question = null, repeats = false)
        adventure.invite()
    }

    /** "Şimdi değil." */
    fun declineGame() {
        if (adventure.stage != WeatherAdventureStage.INVITATION) return
        say(Briefing(SkyWorldTexts.declined, CharacterMood.HAPPY, _state.value.theme), question = null, repeats = false)
    }

    /** "Hadi keşfedelim!": Pofuduk cheers, then the Sky World opens over the home screen, which stays as it was. */
    fun acceptSkyWorld() {
        if (adventure.stage != WeatherAdventureStage.INVITATION) return
        stop()
        showWeatherAgain()
        adventure.decline()
        reactToTap()
        prepareVoice() // he greets as soon as the world is open
        isOpeningSkyWorld = true
        skyOpening?.cancel()
        skyOpening = viewModelScope.launch {
            delay(800) // his laugh
            showsSkyLoading = true
            // The loading picture has to be on screen before the world is made, and long enough to be seen on a fast phone too.
            delay(900)
            openSkyWorld()
        }
    }

    fun openSkyWorld() {
        skyOpening?.cancel()
        skyOpening = null
        if (skyWorld != null) return
        stop()
        val coordinator = SkyWorldCoordinator(
            store = graph.skyWorldProgress,
            feedback = adventureFeedback,
            makeVoice = { ScreenVoice(getApplication()).start(preferences) },
            isScreenReaderOn = { isScreenReaderOn() },
            speechRate = { preferences.clampedSpeechRate },
            homeSoundOn = { _state.value.soundOn },
        )
        skyWorld = SkyWorldHub(coordinator, onClose = ::closeSkyWorld)
        isOpeningSkyWorld = false
        showsSkyLoading = false
    }

    fun closeSkyWorld() {
        skyOpening?.cancel()
        skyOpening = null
        isOpeningSkyWorld = false
        showsSkyLoading = false
        skyWorld = null
    }

    fun isScreenReaderOn(): Boolean =
        getApplication<Application>().getSystemService(AccessibilityManager::class.java)
            ?.let { it.isEnabled && it.isTouchExplorationEnabled } == true

    /** The speech card goes back to the start of the weather (what the invitation had replaced). */
    private fun showWeatherAgain() {
        holdsNarration = false
        val weather = weatherBriefing?.withoutRepeatedIntroduction()
        _state.update {
            val still = it.copy(tapReaction = null, isSpeaking = false, speechCue = null)
            if (weather == null) {
                still
            } else {
                still.copy(
                    message = weather, track = SubtitleTrack.load(weather.sentences).showBeginningWithoutAudio(),
                    restingMood = weather.restingMood, lastQuestion = null,
                )
            }
        }
    }

    /** "Hadi oynayalım!": the home voice stops and the speech card goes back to the start of the weather. */
    fun acceptGame() {
        if (adventure.stage != WeatherAdventureStage.INVITATION) return
        stop()
        showWeatherAgain()
        adventure.accept(preferences.clampedSpeechRate)
    }

    /** A just-for-fun reaction with a giggle (spoken when sound is on and he is quiet; subtitles untouched). */
    private fun reactToTap() {
        val s = _state.value
        val reaction = TapReaction.choose(s.theme, s.restingMood)
        val playback = TapReactionPlayback(reaction, TapReaction.laugh(tapCount++), Instant.now())
        _state.update { it.copy(tapReaction = playback) }
        if (s.soundOn && !s.isListening) speech.speakAside(playback.laugh, preferences.clampedSpeechRate) // not into an open microphone
        viewModelScope.launch {
            delay((TapReaction.DURATION * 1000).toLong())
            _state.update { if (it.tapReaction == playback) it.copy(tapReaction = null) else it }
        }
    }

    /**
     * Speaks a message through the subtitle/speech pipeline. A message with follow-ups is told part by part; without
     * sound or a voice its whole text is shown at once, like any other answer. [repeats]: see [holdsNarration].
     * [aboutHome]: false when it does not depend on the home place (a match and a named city have a place of their own).
     * [home]: the home place it was made for. [from]: the screen that asked for this. It stays open while he is heard, and closes
     * when he is not ([showTextAtHome]).
     */
    private fun say(
        message: Briefing, question: String?, repeats: Boolean = true, aboutHome: Boolean = true,
        home: Place? = _state.value.currentPlace, from: TellingScreen? = null,
    ) {
        cancelNarration()
        holdsNarration = repeats
        isAboutHome = aboutHome
        toldHome = home
        val s = _state.value
        var first = message.copy(followUps = emptyList())
        var parts = message.followUps
        if (parts.isNotEmpty() && !(s.soundOn && s.speechAvailable == true)) {
            first = first.copy(sentences = message.sentences + parts.flatMap { it.sentences })
            parts = emptyList()
        }
        _state.update { it.copy(pendingParts = parts, toldFrom = from) }
        speakNow(first, question)
    }

    private fun cancelNarration() {
        nextPartJob?.cancel()
        nextPartJob = null
        _state.update { it.withoutNarration() }
    }

    /** The part just finished, so after a short pause the next one is told (unless something else started meanwhile). */
    private fun scheduleNextPart(sentences: List<String>) {
        if (_state.value.pendingParts.isEmpty()) return
        nextPartJob?.cancel()
        nextPartJob = viewModelScope.launch {
            delay(PAUSE_BETWEEN_PARTS_MILLIS)
            val s = _state.value
            if (s.pendingParts.isEmpty() || s.track.status != PlaybackStatus.FINISHED || s.track.sentences != sentences) return@launch
            _state.update { it.copy(pendingParts = s.pendingParts.drop(1)) }
            speakNow(s.pendingParts.first(), s.lastQuestion)
        }
    }

    /** [HomeUiState.withoutAudio]: the user turned the sound off. */
    private fun showEverythingWithoutAudio() {
        nextPartJob?.cancel()
        _state.update { it.withoutAudio() }
    }

    /** [HomeUiState.withTextAtHome]: no voice, or it broke off. */
    private fun showTextAtHome() {
        nextPartJob?.cancel()
        _state.update { it.withTextAtHome() }
    }

    private fun speakNow(message: Briefing, question: String?) {
        pendingAutoSpeak = false // anything said now replaces a briefing still waiting for TTS
        adventure.decline() // and takes the place of an invitation to play
        val s = _state.value
        _state.update { it.preparing(message, question) }
        // Not behind another screen (the rain map is looked at, not listened to), nor into the open microphone.
        val spoken = s.soundOn && isOnScreen && !s.showQuiz && skyWorld == null && !adventure.stage.isPanelOpen && !isClipScreenOpen &&
            !s.showRainMap && !s.isListening && speech.speak(message.sentences, preferences.clampedSpeechRate)
        if (!spoken) {
            speech.stop() // also what was paused: it is not on the card any more
            showTextAtHome()
        }
    }

    // Personalization

    fun updatePreferences(change: (UserPreferences) -> UserPreferences) {
        val old = _state.value.preferences
        val new = change(old)
        _state.update { it.copy(preferences = new) }
        graph.userPreferences.save(new)
        if (new.voiceName != old.voiceName) speech.setVoice(new.voiceName)
        if (new.voiceTone != old.voiceTone) speech.setPitch(new.voiceTone.pitchMultiplier)
        if (new.realisticVoice != old.realisticVoice) switchRealisticVoice(new.realisticVoice)
        if (new.style != old.style || new.briefingLength != old.briefingLength) rewordWeather()
    }

    /** The weather in the new style and length, with the same facts; at once when the bubble holds nothing else and he is quiet. */
    private fun rewordWeather() {
        val s = _state.value
        val analysis = s.analysis ?: return
        if (s.loadState != LoadState.Loaded || greetedAt != null) return // the greeting has a wording of its own
        val briefing = personality.briefing(analysis, clothing = s.clothing, introducing = !introduction.isDone)
        weatherBriefing = briefing
        val isFree = !holdsNarration && !s.track.isActive && !s.isPreparingSpeech && !s.isWaking &&
            adventure.stage == WeatherAdventureStage.NORMAL_HOME
        _state.update {
            val reworded = it.copy(advice = briefing.advice)
            if (isFree) reworded.showing(briefing) else reworded
        }
    }

    private fun prepareVoice() {
        if (preferences.realisticVoice && _state.value.soundOn && !isScreenReaderOn()) realisticVoice?.prepare()
    }

    private fun switchRealisticVoice(on: Boolean) {
        speech.stop() // what is being said belongs to the other voice
        speech.setRealistic(on)
        showRealisticVoice()
    }

    private fun showRealisticVoice() = _state.update {
        it.copy(realisticVoiceFailed = it.preferences.realisticVoice && realisticVoice?.isUsable == false)
    }

    fun availableVoices(): List<VoiceOption> = speech.availableVoices()

    /** Only a basic Turkish voice is in use: Settings explains how to get a more natural one. */
    fun canImproveVoice(): Boolean = speech.canImproveVoice()

    fun previewVoice() = say(
        Briefing(
            listOf("Merhaba! Ben Pofuduk.", "Sesim ve konuşma hızım şimdi böyle."), _state.value.restingMood, _state.value.theme,
        ),
        question = null, repeats = false,
    )

    /**
     * "Verilerimi sil": location choice, cached forecasts, notification + morning settings, personalization, context,
     * the quiz history and its voice switches, and the mini game's best score.
     */
    fun deleteAllData() {
        cancelNarration()
        loadJob?.cancel() // it would bring back the place
        longRangeJob?.cancel()
        matchDay.reset()
        graph.matchDay?.clear()
        clips?.erase()
        speech.stop()
        notifications.reset()
        location.reset()
        graph.userPreferences.clear()
        graph.keyValue.remove(SOUND_KEY)
        introduction.reset()
        update.erase()
        graph.quizHistory.clear()
        closeSkyWorld()
        graph.skyWorldProgress.erase()
        adventure.quit()
        graph.adventureScores.clear()
        adventure.reloadBestScore()
        graph.keyValue.remove(QuizController.READ_KEY)
        graph.keyValue.remove(QuizController.FEEDBACK_KEY)
        resetConversation()
        speech.setVoice(null)
        speech.setPitch(VoiceTone.POFUDUK.pitchMultiplier)
        speech.setRealistic(false) // its files go
        speech.setRealistic(UserPreferences().realisticVoice)
        clearMapCache(getApplication())
        _state.update {
            it.withoutForecast().copy(
                loadState = LoadState.Loading,
                preferences = UserPreferences(), soundOn = true, showSettings = false, lastQuestion = null,
                inputText = "", travel = TravelUiState(), showLongRange = false, longRangePlace = null,
                longRange = LongRangeUiState.Loading, showRainMap = false, showMatchDay = false, realisticVoiceFailed = false,
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.Default) { WidgetUpdater.clear(getApplication()) }
            graph.cache.removeAll()
            graph.longRange.removeAll()
            load(autoSpeak = false, forceRefresh = true)
        }
    }

    // Travel ("Seyahat Hava Durumu")

    fun openTravel() = cover {
        val today = AppClock.now().atZone(ZoneId.systemDefault()).toLocalDate()
        // A departure left in the past (app kept open over days) moves to tomorrow.
        val travel = if (it.travel.departure.isBefore(today)) it.travel.copy(departure = today.plusDays(1), returnDate = null) else it.travel
        it.copy(showTravel = true, travel = travel)
    }
    fun closeTravel() = _state.update { it.copy(showTravel = false) }

    /** Destination search, all over the world ([com.pofuduk.core.conversation.DestinationResolver]). */
    fun travelQuery(text: String) {
        _state.update { it.copy(travel = it.travel.copy(query = text, destination = null, summary = null, error = null)) }
        travelSearchJob?.cancel()
        if (text.trim().length < 2) {
            _state.update { it.copy(travel = it.travel.copy(candidates = emptyList(), isSearching = false)) }
            return
        }
        _state.update { it.copy(travel = it.travel.copy(isSearching = true)) }
        travelSearchJob = viewModelScope.launch {
            delay(350)
            graph.destinations.candidates(text).collect { found ->
                _state.update { it.copy(travel = it.travel.copy(candidates = found)) }
            }
            _state.update { it.copy(travel = it.travel.copy(isSearching = false)) }
        }
    }

    fun selectDestination(place: Place) {
        travelSearchJob?.cancel() // what it still finds must not open the list again
        _state.update {
            it.copy(
                travel = it.travel.copy(
                    destination = place, query = place.displayName, candidates = emptyList(), isSearching = false, summary = null,
                ),
            )
        }
    }

    fun setTravelDates(departure: LocalDate, returnDate: LocalDate?) = _state.update {
        it.copy(travel = it.travel.copy(departure = departure, returnDate = returnDate?.takeIf { r -> !r.isBefore(departure) }, summary = null))
    }

    fun showTravelWeather() {
        val t = _state.value.travel
        val picked = t.destination ?: return
        _state.update { it.copy(travel = it.travel.copy(isLoading = true, error = null)) }
        viewModelScope.launch {
            // Without the time zone of a place abroad the days would be wrong: no forecast then.
            val destination = graph.placeLookup.withTimeZone(picked)
            val result = if (destination == null) {
                TravelWeatherService.Result.Failure(WeatherError.NETWORK)
            } else {
                val zone = destination.timeZone
                travelService.summary(
                    destination, t.departure.atTime(12, 0).atZone(zone).toInstant(),
                    t.returnDate?.atTime(12, 0)?.atZone(zone)?.toInstant(), origin = _state.value.snapshot?.place,
                )
            }
            _state.update {
                val travel = it.travel.copy(isLoading = false)
                // Another place or other dates were chosen meanwhile: this forecast is not theirs.
                if (travel.destination != picked || travel.departure != t.departure || travel.returnDate != t.returnDate) {
                    return@update it.copy(travel = travel)
                }
                when (result) {
                    is TravelWeatherService.Result.Success -> it.copy(travel = travel.copy(destination = destination, summary = result.summary))
                    is TravelWeatherService.Result.Failure ->
                        it.copy(travel = travel.copy(summary = null, error = result.error.turkishExplanation))
                }
            }
        }
    }

    /** "Pofuduk anlatsın": the travel summary through the same speech/subtitle pipeline. */
    fun speakTravel() {
        val summary = _state.value.travel.summary ?: return
        say(summary.briefing, question = null, from = TellingScreen.TRAVEL)
    }

    // Long range ("Önümüzdeki Günlerde Hava Nasıl?")

    /** The real sources, or in demo mode synthetic data (the snowy sample for the snowy scenario). */
    private fun longRangeService(): LongRangeForecasting {
        val demo = _state.value.demoScenario ?: return graph.longRange
        val fixed = AppClock.now()
        return LongRangeForecastService.demo(now = { fixed }, snowy = demo == MockWeatherData.Scenario.SNOWY)
    }

    // Match day ("Maç Günü")

    /**
     * Hidden until there is a fixtures service. The sample match is for development only: in a released app it would
     * promise something that is not there.
     */
    fun offersMatchDay(demo: Boolean): Boolean = graph.matchDay != null || (demo && BuildConfig.DEBUG)

    private fun matchDayService(): MatchDayService? {
        val demo = _state.value.demoScenario ?: return graph.matchDay
        if (!offersMatchDay(demo = true)) return null
        return demoMatchDayService(DemoWeatherRepository(demo, AppClock.now), now = AppClock.now)
    }

    /** Reading the club list takes a moment on a slow phone: not on the main thread. */
    private fun restoreFavouriteClub() {
        val id = preferences.favouriteClubId ?: return
        viewModelScope.launch {
            val club = withContext(Dispatchers.Default) { ClubCatalog.bundled.club(id) }
            if (preferences.favouriteClubId != id) return@launch // chosen or deleted meanwhile
            matchDay.show(club)
            matchDay.load()
        }
    }

    /** The favourite club; null removes it. */
    fun chooseClub(club: Club?) {
        updatePreferences { it.copy(favouriteClubId = club?.id) }
        matchDay.show(club)
        matchDay.load()
    }

    /** Debug builds only (`--es matchDayClub`): by name, without keeping it. */
    fun showClubForScreenshot(name: String) {
        matchDay.show(ClubCatalog.bundled.match(name))
        matchDay.load()
    }

    fun openMatchDay() {
        cover { it.copy(showMatchDay = true) }
        matchDay.load()
    }

    fun closeMatchDay() = _state.update { it.copy(showMatchDay = false) }

    /** A clip tells a real forecast, so not in demo mode, and of a place that others know too. */
    fun offersClips(state: HomeUiState): Boolean =
        clips?.isAvailable == true && state.demoScenario == null && state.snapshot?.let { PlaceMention.hasName(it.place) } == true

    private val isClipScreenOpen get() = clips?.state?.value != null

    fun openClips() {
        val home = _state.value.snapshot ?: return
        stop()
        clips?.open(home)
    }

    /** "Pofuduk anlatsın": tells the match. */
    fun narrateMatchDay() {
        val briefing = matchDay.briefing() ?: return
        say(briefing, question = null, aboutHome = false, from = TellingScreen.MATCH_DAY)
    }

    /** "Yağış Haritası": sample showers in demo mode, otherwise the published images. */
    val rainMap: RainMapProviding
        get() = if (_state.value.demoScenario == null) graph.rainMap else DemoRainMapProvider

    fun openRainMap() {
        stop() // the map is looked at, not listened to
        _state.update { it.copy(showRainMap = true) }
    }

    fun closeRainMap() = _state.update { it.copy(showRainMap = false) }

    fun openLongRange() = openLongRange(place = null)

    private fun openLongRange(place: Place?) {
        cover { it.copy(showLongRange = true, longRangePlace = place) }
        loadLongRange()
    }

    /** The button under an answer was tapped. */
    fun performAnswerAction() {
        when (val action = _state.value.message.action) {
            is BriefingAction.OpenLongRange -> openLongRange(action.place)
            null -> Unit
        }
    }

    fun closeLongRange() {
        longRangeJob?.cancel()
        _state.update { it.copy(showLongRange = false, longRangePlace = null) }
    }

    /** The analysis for the place of the answer that opened the screen, or else the one on the home screen. The load to wait for. */
    fun loadLongRange(): Job? {
        val place = _state.value.longRangePlace ?: _state.value.currentPlace
        if (place == null) {
            _state.update { it.copy(longRange = LongRangeUiState.Failed("Önce bir konum seçmelisin.")) }
            return null
        }
        // Keep what is on screen while refreshing the same place.
        val shown = (_state.value.longRange as? LongRangeUiState.Loaded)?.analysis
        if (shown?.placeName != place.displayName) _state.update { it.copy(longRange = LongRangeUiState.Loading) }
        longRangeJob?.cancel()
        val service = longRangeService()
        longRangeJob = viewModelScope.launch {
            val result = try {
                LongRangeUiState.Loaded(withContext(Dispatchers.Default) { service.analysis(place) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: LongRangeError) {
                LongRangeUiState.Failed(e.turkishMessage)
            } catch (e: Exception) {
                LongRangeUiState.Failed(LONG_RANGE_FAILURE)
            }
            _state.update { it.copy(longRange = result) }
        }
        return longRangeJob
    }

    /** "Pofuduk anlatsın": tells the report part by part. */
    fun narrateLongRange() {
        val analysis = (_state.value.longRange as? LongRangeUiState.Loaded)?.analysis ?: return
        val briefing = LongRangeNarration(analysis).briefing(WeatherTheme.CLOUDY) ?: return
        say(briefing, question = null, from = TellingScreen.LONG_RANGE)
    }

    /** "Detaylı hava analizini anlat." → the long-range report of the named or current place, told in parts. */
    private suspend fun longRangeAnswer(query: ResolvedQuery, currentPlace: Place?): Briefing {
        val place = query.namedPlace ?: query.province?.place ?: currentPlace
            ?: return Briefing(
                listOf("Önce bir konum seçmen gerekiyor.", "İstersen sorunda bir il adı da söyleyebilirsin."),
                CharacterMood.IDLE, WeatherTheme.CLOUDY,
            )
        return try {
            val analysis = withContext(Dispatchers.Default) { longRangeService().analysis(place) }
            LongRangeNarration(analysis).briefing(WeatherTheme.CLOUDY) ?: personality.unavailableBriefing(LONG_RANGE_FAILURE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LongRangeError) {
            personality.unavailableBriefing(e.turkishMessage)
        } catch (e: Exception) {
            personality.unavailableBriefing(LONG_RANGE_FAILURE)
        }
    }

    // SpeechListener (binder thread → atomic StateFlow updates)

    override fun onReady(available: Boolean, hasPhoneVoice: Boolean?) {
        _state.update { it.copy(speechAvailable = available, hasPhoneVoice = hasPhoneVoice) }
        if (pendingAutoSpeak) {
            pendingAutoSpeak = false
            val s = _state.value
            if (available && (s.loadState == LoadState.Loaded || s.loadState is LoadState.Failed)) speakWhenReady(s.message)
        }
    }

    override fun onSentenceStart(index: Int) {
        _state.update { it.copy(track = it.track.didStart(index), isSpeaking = true, isPreparingSpeech = false, speechCue = null) }
        // Heard: not with the sound off or behind another screen, then it waits for the next time.
        if (index == 0 && _state.value.message.introduces) introduction.markDone()
    }

    override fun onWord(index: Int, start: Int, end: Int) {
        val sentence = _state.value.track.sentences.getOrNull(index) ?: return
        if (start < 0 || end > sentence.length || start >= end) return
        // The mouth keeps pace with the real voice: the gap between two words of one sentence tells its speed (a cue left over from
        // another sentence, a pause or a stop is cleared, so it never counts).
        val now = Instant.now()
        speechPace = speechPace.withRate(preferences.clampedSpeechRate)
        _state.value.speechCue?.let { speechPace = speechPace.observe(it.word, startedAt = it.startedAt, nextStartedAt = now) }
        val cue = SpokenWordCue(sentence.substring(start, end), now, speechPace.secondsPerLetter)
        _state.update { it.copy(track = it.track.willSpeak(TextRange(start, end - start), index), speechCue = cue) }
    }

    override fun onSentenceDone(index: Int) {
        _state.update {
            val track = it.track.didFinish(index)
            val finished = track.status == PlaybackStatus.FINISHED
            it.copy(track = track, isSpeaking = !finished && it.isSpeaking, speechCue = if (finished) null else it.speechCue)
        }
        val track = _state.value.track
        if (track.status == PlaybackStatus.FINISHED) viewModelScope.launch { scheduleNextPart(track.sentences) }
    }

    override fun onVoiceLost() = showTextAtHome()

    /** The parts still to come are kept: they follow once "Devam et" or "Tekrar dinle" was tapped. */
    override fun onInterrupted() {
        nextPartJob?.cancel()
        _state.update {
            it.copy(
                track = it.track.wasInterrupted(moreToCome = it.pendingParts.isNotEmpty()),
                isSpeaking = false, isPreparingSpeech = false, speechCue = null,
            )
        }
    }

    override fun onStopped() {
        _state.update { it.copy(track = it.track.didStop(), isSpeaking = false, isPreparingSpeech = false, speechCue = null) }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(connection) }
        adventure.quit()
        skyWorld?.close()
        recognizer.stop()
        realisticVoice?.usableListeners?.remove(voiceListener)
        speech.shutdown()
    }

    private companion object {
        /** Timing only — never coordinates or place names. */
        const val TAG = "Pofuduk"
        const val SOUND_KEY = "pofuduk.soundOn"
        const val PAUSE_BETWEEN_PARTS_MILLIS = 1_000L
        const val WAKING_MILLIS = 1_300L
        const val HOME_PLACE_WAIT_MILLIS = 10_000L
        const val HEARD_NOTHING = "Seni duyamadım. Tekrar dener misin? Yazarak da sorabilirsin."
        const val LONG_RANGE_FAILURE = "Analizi hazırlayamadım. Biraz sonra tekrar dene."
    }
}

data class TravelUiState(
    val query: String = "",
    val candidates: List<Place> = emptyList(),
    val isSearching: Boolean = false,
    val destination: Place? = null,
    val departure: LocalDate = AppClock.now().atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1),
    val returnDate: LocalDate? = null,
    val isLoading: Boolean = false,
    val summary: TravelSummary? = null,
    val error: String? = null,
)
