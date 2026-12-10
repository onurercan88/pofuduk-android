package com.pofuduk.core.minigame

/** Every state of the game on the home screen. */
enum class WeatherAdventureStage {
    NORMAL_HOME, INVITATION, GAME_READY, COUNTDOWN, PLAYING, PAUSED, GAME_OVER, VICTORY;

    /** The character area has turned into the game. */
    val isPanelOpen: Boolean get() = this != NORMAL_HOME && this != INVITATION
}

/**
 * The path from tapping Pofuduk to the result screen and back. Every method says whether it was allowed, so a double
 * tap can't start a second game.
 */
class WeatherAdventureSession(
    val configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration(),
) {
    var stage = WeatherAdventureStage.NORMAL_HOME
        private set
    var engine: WeatherAdventureEngine? = null
        private set
    private var countdownElapsed = 0.0

    /** The countdown is the one after a pause. */
    private var isResuming = false

    fun invite(): Boolean = go(setOf(WeatherAdventureStage.NORMAL_HOME), WeatherAdventureStage.INVITATION)

    fun decline(): Boolean = go(setOf(WeatherAdventureStage.INVITATION), WeatherAdventureStage.NORMAL_HOME)

    fun accept(): Boolean = go(setOf(WeatherAdventureStage.INVITATION), WeatherAdventureStage.GAME_READY)

    /** A fresh game (from the start screen or "Tekrar Oyna"): full time and lives, no points, no shield. */
    fun start(aspect: Double, seed: Long? = null): List<WeatherAdventureEvent> {
        val from = setOf(WeatherAdventureStage.GAME_READY, WeatherAdventureStage.GAME_OVER, WeatherAdventureStage.VICTORY)
        if (!go(from, WeatherAdventureStage.COUNTDOWN)) return emptyList()
        engine = WeatherAdventureEngine(configuration, aspect, seed)
        countdownElapsed = 0.0
        isResuming = false
        return countdownEvent()
    }

    fun advance(seconds: Double): List<WeatherAdventureEvent> {
        if (seconds <= 0) return emptyList()
        return when (stage) {
            WeatherAdventureStage.COUNTDOWN -> {
                val before = countdownLabel
                countdownElapsed += seconds
                if (countdownElapsed >= 3 * configuration.countdownStepDuration + configuration.goDuration - 1e-9) {
                    stage = WeatherAdventureStage.PLAYING
                    listOf(WeatherAdventureEvent.Started)
                } else {
                    if (countdownLabel != before) countdownEvent() else emptyList()
                }
            }
            WeatherAdventureStage.PLAYING -> {
                val game = engine ?: return emptyList()
                val events = game.advance(seconds)
                game.outcome?.let {
                    stage = if (it == WeatherAdventureOutcome.VICTORY) WeatherAdventureStage.VICTORY
                    else WeatherAdventureStage.GAME_OVER
                }
                events
            }
            else -> emptyList()
        }
    }

    fun move(direction: Int): Boolean =
        stage == WeatherAdventureStage.PLAYING && engine?.move(direction) == true

    /** The finger moved across the field by this share of its width (negative = left). */
    fun drag(acrossFieldBy: Double): Boolean {
        if (stage != WeatherAdventureStage.PLAYING) return false
        val lanes = acrossFieldBy * WEATHER_ADVENTURE_LANES * configuration.dragSensitivity
        return engine?.drag(lanes) == true
    }

    fun pause(): Boolean =
        go(setOf(WeatherAdventureStage.COUNTDOWN, WeatherAdventureStage.PLAYING), WeatherAdventureStage.PAUSED)

    /** Back from a pause through a new countdown, so nothing hits before the eyes are back on the field. */
    fun resume(): List<WeatherAdventureEvent> {
        if (!go(setOf(WeatherAdventureStage.PAUSED), WeatherAdventureStage.COUNTDOWN)) return emptyList()
        countdownElapsed = 0.0
        isResuming = (engine?.elapsed ?: 0.0) > 0
        return countdownEvent()
    }

    /** Back to the normal home screen from anywhere. */
    fun quit(): Boolean {
        if (stage == WeatherAdventureStage.NORMAL_HOME) return false
        stage = WeatherAdventureStage.NORMAL_HOME
        engine = null
        return true
    }

    /** "3", "2", "1", "BAŞLA!" while counting down. */
    val countdownLabel: String?
        get() {
            if (stage != WeatherAdventureStage.COUNTDOWN) return null
            val step = (countdownElapsed / maxOf(configuration.countdownStepDuration, 0.01) + 1e-9).toInt()
            if (step < 3) return (3 - step).toString()
            return if (isResuming) WeatherAdventureTexts.RESUME_GO else WeatherAdventureTexts.GO
        }

    val characterState: WeatherAdventureCharacterState
        get() = when (stage) {
            WeatherAdventureStage.GAME_READY, WeatherAdventureStage.COUNTDOWN -> WeatherAdventureCharacterState.READY
            WeatherAdventureStage.NORMAL_HOME, WeatherAdventureStage.INVITATION -> WeatherAdventureCharacterState.IDLE
            WeatherAdventureStage.PLAYING, WeatherAdventureStage.PAUSED, WeatherAdventureStage.GAME_OVER,
            WeatherAdventureStage.VICTORY,
            -> engine?.characterState ?: WeatherAdventureCharacterState.IDLE
        }

    val result: WeatherAdventureResult? get() = engine?.result

    private fun countdownEvent(): List<WeatherAdventureEvent> =
        countdownLabel?.let { listOf(WeatherAdventureEvent.Countdown(it)) } ?: emptyList()

    private fun go(allowed: Set<WeatherAdventureStage>, next: WeatherAdventureStage): Boolean {
        if (stage !in allowed) return false
        stage = next
        return true
    }
}
