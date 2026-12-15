package com.pofuduk.core.skyworld

enum class SkyRoundStage {
    /** The rules card; nothing moves. */
    INTRO,

    /** "3, 2, 1, Başla!" — the field is shown but time does not run for the game. */
    COUNTDOWN,
    PLAYING,

    /** The player's pause, or the app being away. No game time passes. */
    PAUSED,
    FINISHED,
}

/**
 * The stage machine every timed mini game shares: rules → countdown → playing ⇄ paused → finished. It decides how much
 * of a time step belongs to the game itself, so a pause, the countdown or a call while the app was away never costs
 * the player any game time.
 */
class SkyRoundClock {
    var stage = SkyRoundStage.INTRO
        private set

    /** Seconds into the countdown (0 ... steps × step + go). */
    var countdownElapsed = 0.0
        private set
    private var resumeStage = SkyRoundStage.PLAYING

    private val countdownTotal: Double get() = COUNTDOWN_STEPS * STEP_DURATION + GO_DURATION

    /** "3", "2", "1", then "BAŞLA!" while the countdown runs; null otherwise. */
    val countdownLabel: String?
        get() {
            if (stage != SkyRoundStage.COUNTDOWN) return null
            val step = (countdownElapsed / STEP_DURATION).toInt()
            return if (step < COUNTDOWN_STEPS) (COUNTDOWN_STEPS - step).toString() else "BAŞLA!"
        }

    fun start() {
        if (stage != SkyRoundStage.INTRO) return
        stage = SkyRoundStage.COUNTDOWN
        countdownElapsed = 0.0
    }

    /** A puzzle has nothing to count down to: play begins at once. */
    fun startWithoutCountdown() {
        if (stage != SkyRoundStage.INTRO) return
        stage = SkyRoundStage.PLAYING
    }

    fun pause() {
        if (stage != SkyRoundStage.PLAYING && stage != SkyRoundStage.COUNTDOWN) return
        resumeStage = stage
        stage = SkyRoundStage.PAUSED
    }

    fun resume() {
        if (stage != SkyRoundStage.PAUSED) return
        stage = resumeStage
    }

    fun finish() { stage = SkyRoundStage.FINISHED }

    fun restart() {
        stage = SkyRoundStage.INTRO
        countdownElapsed = 0.0
    }

    /**
     * Feeds real time in; returns the part that is game time (zero unless playing; the part of a step that goes past
     * the end of the countdown counts as game time).
     */
    fun tick(dt: Double): Double {
        if (dt <= 0) return 0.0
        return when (stage) {
            SkyRoundStage.PLAYING -> dt
            SkyRoundStage.COUNTDOWN -> {
                countdownElapsed += dt
                if (countdownElapsed < countdownTotal) return 0.0
                val surplus = countdownElapsed - countdownTotal
                stage = SkyRoundStage.PLAYING
                surplus
            }
            SkyRoundStage.INTRO, SkyRoundStage.PAUSED, SkyRoundStage.FINISHED -> 0.0
        }
    }

    companion object {
        const val COUNTDOWN_STEPS = 3
        const val STEP_DURATION = 0.8
        const val GO_DURATION = 0.6
    }
}
