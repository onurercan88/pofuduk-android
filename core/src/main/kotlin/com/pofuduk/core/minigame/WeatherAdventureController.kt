package com.pofuduk.core.minigame

import com.pofuduk.core.quiz.QuizSpeechEvent
import com.pofuduk.core.quiz.QuizVoice
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WeatherAdventureHaptic { COLLECT, SHIELD, DAMAGE, SUCCESS, FAILURE }

/** Sound effects, vibration and screen reader announcements of the game (a stand-in records them in tests). */
interface WeatherAdventureFeedback {
    /** Before a game starts. */
    fun prepare() {}
    fun play(sound: WeatherAdventureSound)
    fun haptic(haptic: WeatherAdventureHaptic)

    /** Called only while a screen reader is on. */
    fun announce(words: String)

    /** The game is closed. */
    fun close() {}
}

/** The game's own voice: made when it first has something to say, released when the game closes. */
interface WeatherAdventureVoice : QuizVoice {
    var onEvent: (QuizSpeechEvent) -> Unit
    /** There will be something to say soon. */
    fun prepare() {}
    fun shutdown()
}

data class WeatherAdventureUiState(
    val stage: WeatherAdventureStage = WeatherAdventureStage.NORMAL_HOME,
    // What the bar above the field shows.
    val secondsLeft: Int = 0,
    val lives: Int = 0,
    val maxLives: Int = 3,
    val score: Int = 0,
    val hasShield: Boolean = false,
    val countdownLabel: String? = null,
    val result: WeatherAdventureResult? = null,
    val bestScore: Int = 0,
    /** Progress of the voice through the start screen's or the result's sentences. */
    val track: SubtitleTrack = SubtitleTrack(),
) {
    val isPanelOpen: Boolean get() = stage.isPanelOpen
    val isSpeaking: Boolean get() = track.status == PlaybackStatus.SPEAKING
}

/**
 * "Pofuduk'un Hava Macerası" on the home screen: the one place that holds its state (the iOS
 * `WeatherAdventureViewModel`). The rules are [WeatherAdventureSession]; this runs the clock, the voice, the effects
 * and the best score. Every method is called on the thread of [scope].
 */
class WeatherAdventureController(
    scoreStore: WeatherAdventureScoreStore,
    private val makeVoice: () -> WeatherAdventureVoice,
    private val feedback: WeatherAdventureFeedback,
    private val scope: CoroutineScope,
    /** The app's sound switch. */
    private val isSoundOn: () -> Boolean,
    private val isScreenReaderOn: () -> Boolean = { false },
    configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration(),
    private val seed: Long? = null,
    /** Pause between the closing jingle and Pofuduk's words, in milliseconds. */
    private val resultSpeechDelay: Long = 900,
) {
    private var session = WeatherAdventureSession(configuration)
    private val scores = WeatherAdventureScoreManager(scoreStore)
    private var voice: WeatherAdventureVoice? = null
    private var speechRate = 1.0
    private var pendingSpeech: List<String>? = null
    private var lastFrameTime: Double? = null
    private var resultSpeech: Job? = null

    /** Width and height of the field on screen: its shape decides how fast things pass. */
    private var fieldWidth = 360.0
    private var fieldHeight = 540.0

    /** The screen's effects: what has just happened, and "a new game, clear the sky". */
    var onEvents: (List<WeatherAdventureEvent>) -> Unit = {}
    var onReset: () -> Unit = {}

    private val _state = MutableStateFlow(
        WeatherAdventureUiState(
            lives = session.configuration.maxLives,
            maxLives = session.configuration.maxLives,
            secondsLeft = session.configuration.duration.toInt(),
            bestScore = scores.bestScore,
        ),
    )
    val state: StateFlow<WeatherAdventureUiState> = _state.asStateFlow()

    val stage: WeatherAdventureStage get() = session.stage
    val engine: WeatherAdventureEngine? get() = session.engine
    val characterState: WeatherAdventureCharacterState get() = session.characterState
    val playerLine: Double get() = session.configuration.playerLine

    // Invitation

    fun invite(): Boolean {
        if (!session.invite()) return false
        sync()
        return true
    }

    fun decline() {
        if (session.decline()) sync()
    }

    /** "Hadi oynayalım!": the character area becomes the game, on its start screen. */
    fun accept(rate: Double) {
        if (!session.accept()) return
        speechRate = rate
        _state.update { it.copy(bestScore = scores.bestScore, result = null) }
        onReset()
        sync()
        say(WeatherAdventureTexts.ready)
    }

    // Playing

    /** "Başla" and "Tekrar Oyna". */
    fun play() {
        val aspect = WeatherAdventureLayout(fieldWidth, fieldHeight).aspect
        val events = session.start(aspect, seed)
        if (session.stage != WeatherAdventureStage.COUNTDOWN) return
        silence()
        feedback.prepare()
        if (isSoundOn() && !isScreenReaderOn()) voice?.prepare() // for the result
        _state.update { it.copy(result = null) }
        lastFrameTime = null
        onReset()
        handle(events)
        sync()
    }

    fun move(direction: Int) {
        if (session.move(direction)) sync()
    }

    /** A finger on the field went [points] further across. The scene draws it on its next frame. */
    fun drag(points: Double) {
        if (fieldWidth > 0) session.drag(acrossFieldBy = points / fieldWidth)
    }

    fun pause() {
        if (!session.pause()) return
        lastFrameTime = null
        sync()
    }

    fun resume() {
        val events = session.resume()
        if (session.stage != WeatherAdventureStage.COUNTDOWN) return
        feedback.prepare()
        lastFrameTime = null
        handle(events)
        sync()
    }

    /** Back to the normal home screen: the game's voice and effects are let go. */
    fun quit() {
        if (!session.quit()) return
        silence()
        voice?.shutdown()
        voice = null
        feedback.close()
        _state.update { it.copy(result = null, track = SubtitleTrack()) }
        onReset()
        sync()
    }

    /** The app leaves the foreground, or something else covers the game. */
    fun appBecameInactive() {
        if (stage == WeatherAdventureStage.COUNTDOWN || stage == WeatherAdventureStage.PLAYING) {
            pause()
        } else if (stage.isPanelOpen) {
            silence()
        }
    }

    fun fieldChanged(width: Double, height: Double) {
        if (width <= 1 || height <= 1) return
        fieldWidth = width
        fieldHeight = height
    }

    /** "Verilerimi sil" took the record away. */
    fun reloadBestScore() = _state.update { it.copy(bestScore = scores.bestScore) }

    // Clock

    /** Called for every frame, in seconds. A long gap (the app was away) counts as one short frame at most. */
    fun frame(time: Double) {
        val seconds = lastFrameTime?.let { (time - it).coerceIn(0.0, 0.1) } ?: 0.0
        lastFrameTime = time
        advance(seconds)
    }

    fun advance(seconds: Double) {
        if (stage != WeatherAdventureStage.COUNTDOWN && stage != WeatherAdventureStage.PLAYING) return
        handle(session.advance(seconds))
        sync()
    }

    private fun handle(events: List<WeatherAdventureEvent>) {
        if (events.isEmpty()) return
        for (event in events) {
            when (event) {
                is WeatherAdventureEvent.Countdown -> play(WeatherAdventureSound.TICK)
                WeatherAdventureEvent.Started -> play(WeatherAdventureSound.START)
                is WeatherAdventureEvent.Collected -> {
                    play(if (event.kind == WeatherAdventureKind.SUN) WeatherAdventureSound.SUN else WeatherAdventureSound.STAR)
                    feedback.haptic(WeatherAdventureHaptic.COLLECT)
                }
                is WeatherAdventureEvent.ShieldGained -> {
                    play(WeatherAdventureSound.SHIELD)
                    feedback.haptic(WeatherAdventureHaptic.SHIELD)
                }
                is WeatherAdventureEvent.ShieldUsed -> {
                    play(WeatherAdventureSound.SHIELD)
                    feedback.haptic(WeatherAdventureHaptic.DAMAGE)
                }
                is WeatherAdventureEvent.Damaged -> {
                    play(WeatherAdventureSound.HIT)
                    feedback.haptic(WeatherAdventureHaptic.DAMAGE)
                }
                is WeatherAdventureEvent.Finished -> finish(event.outcome)
                is WeatherAdventureEvent.LightningWarning, is WeatherAdventureEvent.WindWarning,
                is WeatherAdventureEvent.WindPushed,
                -> Unit
            }
            val words = WeatherAdventureTexts.announcement(event)
            if (words != null && isScreenReaderOn()) feedback.announce(words)
        }
        onEvents(events)
    }

    private fun finish(outcome: WeatherAdventureOutcome) {
        val won = outcome == WeatherAdventureOutcome.VICTORY
        play(if (won) WeatherAdventureSound.VICTORY else WeatherAdventureSound.GAME_OVER)
        feedback.haptic(if (won) WeatherAdventureHaptic.SUCCESS else WeatherAdventureHaptic.FAILURE)
        session.result?.let { finished ->
            val recorded = scores.record(finished)
            _state.update { it.copy(result = recorded, bestScore = recorded.bestScore) }
        }
        val lines = WeatherAdventureTexts.resultMessage(outcome)
        _state.update { it.copy(track = SubtitleTrack.load(lines)) }
        resultSpeech?.cancel()
        resultSpeech = scope.launch {
            delay(resultSpeechDelay)
            if (stage == WeatherAdventureStage.GAME_OVER || stage == WeatherAdventureStage.VICTORY) say(lines)
        }
    }

    private fun sync() {
        val engine = session.engine
        _state.update {
            it.copy(
                stage = session.stage,
                secondsLeft = engine?.secondsLeft ?: session.configuration.duration.toInt(),
                lives = engine?.lives ?: session.configuration.maxLives,
                score = engine?.score?.total ?: 0,
                hasShield = engine?.hasShield ?: false,
                countdownLabel = session.countdownLabel,
            )
        }
    }

    // Sound and voice

    private fun play(sound: WeatherAdventureSound) {
        if (isSoundOn()) feedback.play(sound)
    }

    /** Speaks and marks the words; silent without sound, a Turkish voice, or while TalkBack is reading. */
    private fun say(lines: List<String>) {
        pendingSpeech = null
        voice?.stop()
        _state.update { it.copy(track = SubtitleTrack.load(lines)) }
        if (!isSoundOn() || isScreenReaderOn()) return
        val speaker = voice ?: makeVoice().also {
            it.onEvent = ::onSpeech
            voice = it
        }
        when (speaker.isAvailable) {
            true -> speaker.speak(lines, speechRate)
            null -> pendingSpeech = lines // the engine is still starting
            false -> Unit
        }
    }

    fun silence() {
        resultSpeech?.cancel()
        pendingSpeech = null
        voice?.stop()
        _state.update { it.copy(track = it.track.didStop()) }
    }

    private fun onSpeech(event: QuizSpeechEvent) {
        when (event) {
            QuizSpeechEvent.Ready -> {
                val lines = pendingSpeech ?: return
                pendingSpeech = null
                if (voice?.isAvailable == true) voice?.speak(lines, speechRate)
            }
            is QuizSpeechEvent.Started -> _state.update { it.copy(track = it.track.didStart(event.sentence)) }
            is QuizSpeechEvent.Word -> _state.update {
                val sentence = it.track.sentences.getOrNull(event.sentence)
                if (sentence == null || event.start < 0 || event.end > sentence.length || event.start >= event.end) {
                    it
                } else {
                    val word = TextRange(event.start, event.end - event.start)
                    it.copy(track = it.track.willSpeak(word, event.sentence))
                }
            }
            is QuizSpeechEvent.Finished -> _state.update { it.copy(track = it.track.didFinish(event.sentence)) }
            QuizSpeechEvent.Stopped -> _state.update { it.copy(track = it.track.didStop()) }
        }
    }
}
