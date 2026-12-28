package com.pofuduk.core.quiz

import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import com.pofuduk.core.speech.PlaybackStatus
import com.pofuduk.core.speech.SpeechLoss
import com.pofuduk.core.speech.SpeechPace
import com.pofuduk.core.speech.SpokenWordCue
import com.pofuduk.core.speech.SubtitleTrack
import com.pofuduk.core.speech.TextRange
import com.pofuduk.core.speech.voice.VoiceRun
import com.pofuduk.core.store.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.random.Random

/** The voice of the quiz. Its events come back through [QuizController.onSpeech], on the controller's thread. */
interface QuizVoice {
    /** null while the engine is still starting; false without a Turkish voice. */
    val isAvailable: Boolean?

    /** Replaces whatever is being said; that is not reported as a stop. */
    fun speak(sentences: List<String>, rate: Double)

    /** Silences; no event follows. */
    fun stop()
}

sealed interface QuizSpeechEvent {
    /** [QuizVoice.isAvailable] is known now. */
    data object Ready : QuizSpeechEvent
    data class Started(val sentence: Int) : QuizSpeechEvent
    data class Word(val sentence: Int, val start: Int, val end: Int) : QuizSpeechEvent
    data class Finished(val sentence: Int) : QuizSpeechEvent

    /** Cut short by the system or the engine, never by the quiz itself. */
    data object Stopped : QuizSpeechEvent
}

data class QuizUiState(
    /** null = the start screen. */
    val session: QuizSession? = null,
    val secondsLeft: Int = 0,
    val fractionLeft: Double = 1.0,
    val urgency: QuizTimerUrgency = QuizTimerUrgency.CALM,
    val history: QuizHistory = QuizHistory(),
    /** What Pofuduk is saying right now: the progress of the voice through [lines]. */
    val track: SubtitleTrack = SubtitleTrack(),
    /** The sentences being said and where each stands on screen. */
    val lines: List<QuizSpokenLine> = emptyList(),
    val speechCue: SpokenWordCue? = null,
    /** Pofuduk's short happy moment after the joker. */
    val isCheeringJoker: Boolean = false,
    val readsQuestions: Boolean = true,
    val givesVoiceFeedback: Boolean = true,
) {
    /** Pofuduk is still reading the question. */
    val isCountdownWaiting: Boolean get() = session?.isCountdownWaiting == true

    /** Leaving now would lose a round. */
    val isMidGame: Boolean
        get() = session != null && session.result == null &&
            (session.phase == QuizPhase.Asking || session.phase is QuizPhase.Correct)

    val appearance: CharacterAppearance
        get() {
            val speaking = track.status == PlaybackStatus.SPEAKING
            val game = session
                ?: return CharacterAppearance(if (speaking) CharacterMood.SPEAKING else CharacterMood.HAPPY, WeatherTheme.CLOUDY)
            val mood = when (game.phase) {
                is QuizPhase.Correct, QuizPhase.Completed -> CharacterMood.CELEBRATING
                QuizPhase.Failed ->
                    if (game.result?.outcome == QuizResult.Outcome.TIMED_OUT) CharacterMood.SURPRISED else CharacterMood.SAD
                QuizPhase.Asking -> when {
                    urgency == QuizTimerUrgency.CRITICAL -> CharacterMood.WARNING
                    urgency == QuizTimerUrgency.ATTENTION -> CharacterMood.SURPRISED
                    isCheeringJoker -> CharacterMood.HAPPY
                    speaking -> CharacterMood.SPEAKING
                    else -> CharacterMood.IDLE
                }
            }
            val theme = if (game.isFinalQuestion) WeatherTheme.NIGHT else WeatherTheme.CLOUDY
            return CharacterAppearance(mood, theme, speechCue = speechCue.takeIf { mood == CharacterMood.SPEAKING })
        }

    private val spokenLine: QuizSpokenLine?
        get() = track.currentIndex?.takeIf { track.isActive }?.let { lines.getOrNull(it) }

    /** Pofuduk is reading what stands at [place]. */
    fun isReading(place: QuizSpokenLine.Place): Boolean = spokenLine?.place == place

    /** The word of [shown] (the text at [place]) being said right now. */
    fun mark(shown: String, place: QuizSpokenLine.Place): TextRange? {
        val line = spokenLine ?: return null
        val word = track.wordRange ?: return null
        if (line.place != place || track.status != PlaybackStatus.SPEAKING) return null
        return line.mark(word, shown)
    }
}

/**
 * One visit to the quiz: runs the countdown, the voice and the statistics (the iOS `QuizViewModel`). The rules are
 * [QuizSession]. Every method is called on the thread of [scope].
 */
class QuizController(
    private val bank: MeteorologyQuestionBank?,
    historyStore: QuizHistoryStore,
    private val voice: QuizVoice,
    private val settings: KeyValueStore,
    private val scope: CoroutineScope,
    /** The app's sound switch: until the player chooses, the quiz follows it. */
    soundOn: Boolean,
    private val speechRate: Double = 1.0,
    /** The real clock: the demo mode's frozen time must not freeze the countdown (nor the mouth). */
    private val now: () -> Instant = Instant::now,
    private val isScreenReaderOn: () -> Boolean = { false },
    private val random: Random = Random.Default,
) {
    private val engine = bank?.let(::MeteorologyQuizEngine)
    private val manager = QuizHistoryManager(historyStore)
    private var ticker: Job? = null
    private var cheer: Job? = null
    private var readingGuard: Job? = null

    /** [QuizUiState.lines] wait for the voice to finish starting. */
    private var isSpeechPending = false

    /** Speed of the voice, learned from its words (the mouth's time per letter). */
    private var pace = SpeechPace.of(speechRate)

    private val _state = MutableStateFlow(
        QuizUiState(
            history = manager.history,
            readsQuestions = flag(READ_KEY) ?: soundOn,
            givesVoiceFeedback = flag(FEEDBACK_KEY) ?: soundOn,
        ),
    )
    val state: StateFlow<QuizUiState> = _state.asStateFlow()

    private val session: QuizSession? get() = _state.value.session

    val isAvailable: Boolean get() = engine != null

    /** The missed questions, newest first (questions no longer in the bank are left out). */
    fun missedQuestions(history: QuizHistory): List<QuizQuestion> = history.missedQuestionIds.mapNotNull { bank?.question(it) }

    fun setReadsQuestions(on: Boolean) {
        settings.putString(READ_KEY, if (on) "1" else "0")
        _state.update { it.copy(readsQuestions = on) }
        if (!on) silence()
    }

    fun setGivesVoiceFeedback(on: Boolean) {
        settings.putString(FEEDBACK_KEY, if (on) "1" else "0")
        _state.update { it.copy(givesVoiceFeedback = on) }
        if (!on) silence()
    }

    // Playing

    fun startGame() {
        val engine = engine ?: return
        silence()
        val plan = engine.makeGame(manager.history.seenQuestionIds, random)
        manager.forget(plan.forgottenIds)
        _state.update { it.copy(session = QuizSession(plan.questions)) }
        resetClock()
    }

    /**
     * The whole question is on screen. Silent, its countdown starts now; read aloud, when the reading ends. A redraw
     * restarts neither.
     */
    fun questionAppeared() {
        val game = session ?: return
        val reads = _state.value.readsQuestions
        val (next, events) = game.questionAppeared(now(), beingRead = canSpeak(reads))
        if (events.isEmpty()) return
        silence()
        _state.update { it.copy(session = next) }
        apply(events)
        refreshClock()
        if (next.isCountdownWaiting) watchReading() else startTicker()
        say(QuizNarration.question(next.number, next.current, next.visibleOptions), reads)
    }

    private fun startCountdown() {
        val game = session?.takeIf { it.isCountdownWaiting } ?: return
        readingGuard?.cancel()
        _state.update { it.copy(session = game.startCountdown(now())) }
        refreshClock()
        startTicker()
    }

    /**
     * A voice that falls silent without saying so (no events at all) must not hold the countdown for good. The
     * patience leaves room for the phone's voice when the realistic one does not come.
     */
    private fun watchReading() {
        readingGuard?.cancel()
        val patience = SpeechLoss.patienceMillis(_state.value.track.currentSentence.orEmpty()) + (VoiceRun.START_PATIENCE * 1_000).toLong()
        readingGuard = scope.launch {
            delay(patience)
            startCountdown()
        }
    }

    fun choose(optionId: String) = change { it.answer(optionId, now()) }

    fun useJoker() {
        val game = session ?: return
        val (next, events) = game.useJoker(now(), random)
        if (events.isEmpty()) return
        readingGuard?.cancel()
        _state.update { it.copy(session = next) }
        apply(events)
        // The joker ends a reading that was still going on: the countdown runs.
        refreshClock()
        startTicker()
        say(QuizNarration.joker, _state.value.givesVoiceFeedback)
        _state.update { it.copy(isCheeringJoker = true) }
        cheer?.cancel()
        cheer = scope.launch {
            delay(3_000)
            _state.update { it.copy(isCheeringJoker = false) }
        }
    }

    fun next() {
        val game = session ?: return
        silence()
        val next = game.advance()
        _state.update { it.copy(session = next) }
        if (next.phase == QuizPhase.Asking) resetClock()
    }

    fun backToStart() {
        stopTimers()
        _state.update { it.copy(session = null, history = manager.history) }
        silence()
    }

    fun resetHistory() {
        manager.reset()
        _state.update { it.copy(history = manager.history) }
    }

    // Clock

    /** Called a few times a second while a question is open; the time itself comes from the clock. */
    fun tick() {
        change { it.tick(now()) }
        refreshClock()
    }

    /** Nothing runs or talks in the background; the countdown itself is a start time and goes on. */
    fun appDidLeave() {
        stopTimers()
        _state.update { it.copy(session = it.session?.appDidLeave(now()), isCheeringJoker = false) }
        stopVoice()
    }

    fun appDidReturn() {
        change { it.appDidReturn(now()) }
        refreshClock()
        // Leaving may have started a countdown that was waiting for the reading.
        if (session?.phase == QuizPhase.Asking && session?.timer?.isRunning == true) startTicker()
    }

    private fun stopTimers() {
        ticker?.cancel()
        cheer?.cancel()
        readingGuard?.cancel()
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                delay(200)
                if (session?.phase != QuizPhase.Asking) return@launch
                tick()
            }
        }
    }

    private fun resetClock() {
        _state.update {
            it.copy(
                isCheeringJoker = false, urgency = QuizTimerUrgency.CALM, fractionLeft = 1.0,
                secondsLeft = it.session?.timer?.limit?.toInt() ?: 0,
            )
        }
    }

    private fun refreshClock() {
        val timer = session?.timer ?: return
        val time = now()
        _state.update {
            it.copy(
                secondsLeft = timer.remainingSeconds(time), fractionLeft = timer.fractionRemaining(time),
                urgency = timer.urgency(time),
            )
        }
    }

    // Events and voice

    private fun change(step: (QuizSession) -> QuizStep) {
        val game = session ?: return
        val (next, events) = step(game)
        _state.update { it.copy(session = next) }
        if (events.isEmpty()) return
        apply(events)
        stopTimers()
        _state.update { it.copy(isCheeringJoker = false) }
        refreshClock()
        announceOutcome(next)
    }

    private fun apply(events: List<QuizEvent>) {
        manager.record(events, now())
        _state.update { it.copy(history = manager.history) }
    }

    private fun announceOutcome(game: QuizSession) {
        val feedback = _state.value.givesVoiceFeedback
        when (val phase = game.phase) {
            is QuizPhase.Correct ->
                say(QuizNarration.correct(phase.points, game.result?.isSuccess == true, game.current), feedback)
            QuizPhase.Failed -> {
                val timedOut = game.result?.outcome == QuizResult.Outcome.TIMED_OUT
                val message = if (timedOut) QuizTexts.TIMEOUT_MESSAGE else QuizTexts.WRONG_MESSAGE
                say(QuizNarration.failure(message, game.current), feedback)
            }
            QuizPhase.Asking, QuizPhase.Completed -> Unit
        }
    }

    /** Silent when switched off, without a Turkish voice, or while the screen reader (TalkBack) is reading. */
    private fun canSpeak(wanted: Boolean): Boolean = wanted && voice.isAvailable != false && !isScreenReaderOn()

    /** Speaks, marking the words on screen. */
    private fun say(lines: List<QuizSpokenLine>, wanted: Boolean) {
        if (!canSpeak(wanted)) {
            silence()
            return
        }
        val sentences = lines.map { it.text }
        _state.update { it.copy(lines = lines, track = SubtitleTrack.load(sentences), speechCue = null) }
        isSpeechPending = voice.isAvailable == null
        if (!isSpeechPending) voice.speak(sentences, speechRate)
    }

    fun silence() {
        isSpeechPending = false
        voice.stop()
        _state.update { it.copy(lines = emptyList(), track = SubtitleTrack(), speechCue = null) }
    }

    private fun stopVoice() {
        isSpeechPending = false
        voice.stop()
        _state.update { it.copy(track = it.track.didStop(), speechCue = null) }
    }

    fun onSpeech(event: QuizSpeechEvent) {
        when (event) {
            QuizSpeechEvent.Ready -> if (isSpeechPending) {
                isSpeechPending = false
                if (voice.isAvailable == true) {
                    voice.speak(_state.value.lines.map { it.text }, speechRate)
                } else {
                    silence()
                    startCountdown()
                }
                return
            }
            is QuizSpeechEvent.Started -> _state.update { it.copy(track = it.track.didStart(event.sentence)) }
            is QuizSpeechEvent.Word -> {
                val sentence = _state.value.track.sentences.getOrNull(event.sentence)
                if (sentence != null && event.start >= 0 && event.end <= sentence.length && event.start < event.end) {
                    val time = now()
                    _state.value.speechCue?.let { pace = pace.observe(it.word, startedAt = it.startedAt, nextStartedAt = time) }
                    val cue = SpokenWordCue(sentence.substring(event.start, event.end), time, pace.secondsPerLetter)
                    _state.update {
                        it.copy(track = it.track.willSpeak(TextRange(event.start, event.end - event.start), event.sentence), speechCue = cue)
                    }
                }
            }
            is QuizSpeechEvent.Finished -> _state.update { it.copy(track = it.track.didFinish(event.sentence), speechCue = null) }
            QuizSpeechEvent.Stopped -> _state.update { it.copy(track = it.track.didStop(), speechCue = null) }
        }
        if (_state.value.isCountdownWaiting) followReading(event)
    }

    /** The countdown runs once the voice is done with the question: finished, stopped, interrupted or missing. */
    private fun followReading(event: QuizSpeechEvent) {
        when (event) {
            is QuizSpeechEvent.Started, is QuizSpeechEvent.Word -> watchReading()
            is QuizSpeechEvent.Finished ->
                if (_state.value.track.status == PlaybackStatus.FINISHED) startCountdown() else watchReading()
            QuizSpeechEvent.Stopped -> startCountdown()
            QuizSpeechEvent.Ready -> Unit
        }
    }

    private fun flag(key: String): Boolean? = settings.getString(key)?.let { it == "1" }

    companion object {
        const val READ_KEY = "pofuduk.quiz.readQuestions"
        const val FEEDBACK_KEY = "pofuduk.quiz.voiceFeedback"
    }
}
