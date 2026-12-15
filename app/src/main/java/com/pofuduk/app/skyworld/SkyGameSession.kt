package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyGameResult
import com.pofuduk.core.skyworld.SkyRewardOutcome
import com.pofuduk.core.skyworld.SkyRoundClock
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyWorldTexts

/**
 * What every island game keeps for its screen: the round clock (rules → countdown → playing ⇄ paused → finished), the
 * result and what it earned, Pofuduk's mood and the caption timing. The rules themselves are the core's engines; a
 * subclass feeds one with game time, turns its events into sounds, captions and moods, and hands the finished round to
 * [finishRound]. Port of the five iOS game view models' common part.
 */
abstract class SkyGameSession(
    val world: SkyWorldCoordinator,
    val game: SkyGame,
    val difficulty: SkyDifficulty,
) {
    protected val audio: GameAudio get() = world.audio
    protected val clock = SkyRoundClock()

    var stage by mutableStateOf(SkyRoundStage.INTRO)
        private set
    var countdownLabel: String? by mutableStateOf(null)
        private set

    /** Real seconds since the screen opened; read while drawing, so the picture redraws with every frame. */
    var clockNow by mutableDoubleStateOf(0.0)
        protected set
    var mood by mutableStateOf(CharacterMood.IDLE)
        protected set
    var attempt by mutableIntStateOf(0)
        protected set

    var result: SkyGameResult? by mutableStateOf(null)
        protected set
    var reward: SkyRewardOutcome? by mutableStateOf(null)
        protected set
    var bestBefore = 0
        private set

    /** What Pofuduk says about the round (without the news, which the card lists). */
    var resultLines: List<String> by mutableStateOf(emptyList())
        protected set

    /** Rounds of this game finished before this screen opened: each visit starts at the next card. */
    val factsSeen: Int = world.progress.timesPlayed[game.raw] ?: 0

    val isPlaying: Boolean get() = stage == SkyRoundStage.PLAYING

    /** Past the rules card: a round was at least begun. */
    val wasStarted: Boolean get() = stage != SkyRoundStage.INTRO

    /** How the finished round went (null: left before the end). */
    val wasCompleted: Boolean? get() = result?.completed

    /** What a round of this attempt is made from: the world's fixed seed moved on by the attempt, or none. */
    protected val attemptSeed: Long? get() = world.gameSeed?.plus(attempt)

    // Caption and mood timing, in [clockNow] seconds.
    private var moodUntil = 0.0
    protected var captionAt = 0.0
        private set
    private var captionUntil: Double? = null

    // Round

    /** The rules card's "Başla". */
    abstract fun begin()

    /** "Tekrar oyna": a new round of the same game. */
    abstract fun restart()

    open fun pause() {
        if (stage != SkyRoundStage.PLAYING && stage != SkyRoundStage.COUNTDOWN) return
        clock.pause()
        syncClock()
        audio.stopSpeaking()
    }

    open fun resume() {
        clock.resume()
        syncClock()
    }

    protected fun startClock(withCountdown: Boolean) {
        if (withCountdown) clock.start() else clock.startWithoutCountdown()
        syncClock()
    }

    protected fun restartClock() {
        clock.restart()
        syncClock()
        result = null
        reward = null
        mood = CharacterMood.IDLE
        audio.clearCaption()
    }

    /**
     * One frame of real seconds: moves the round clock, plays the countdown ticks, keeps the caption and the mood
     * timed. Returns the part of [dt] that is game time (zero during the rules, countdown, pause and result).
     */
    protected fun tickClock(dt: Double): Double {
        val previousLabel = clock.countdownLabel
        val gameTime = clock.tick(dt)
        clockNow += dt
        syncClock()
        val label = clock.countdownLabel
        if (clock.stage == SkyRoundStage.COUNTDOWN && label != previousLabel && label != null) {
            audio.play(if (label == "BAŞLA!") WeatherAdventureSound.START else WeatherAdventureSound.TICK)
        }
        // The pause card hides the words, so they wait.
        if (clock.stage == SkyRoundStage.PAUSED) captionUntil = captionUntil?.plus(dt)
        val until = captionUntil
        if (until != null && clockNow > until) {
            captionUntil = null
            audio.clearCaption()
        }
        return gameTime
    }

    /** Back to idle once a timed mood has run out (not while [keep] says the round is over). */
    protected fun expireMood(keep: Boolean = false) {
        if (!keep && clockNow > moodUntil && mood != CharacterMood.IDLE) mood = CharacterMood.IDLE
    }

    private fun syncClock() {
        if (stage != clock.stage) stage = clock.stage
        if (countdownLabel != clock.countdownLabel) countdownLabel = clock.countdownLabel
    }

    // Words and moods

    /** Shows (and says) the lines as the caption for as long as they take to read. */
    protected fun caption(lines: List<String>) {
        audio.show(lines)
        captionAt = clockNow
        captionUntil = clockNow + SkyWorldTexts.captionSeconds(lines)
    }

    protected fun setMood(new: CharacterMood, seconds: Double) {
        mood = new
        moodUntil = clockNow + seconds
    }

    /** The result's words stay on the card. */
    protected fun holdCaption() {
        captionUntil = null
    }

    // End of a round

    /** The round is over: the clock stops, the result goes to the rewards, Pofuduk reacts and tells how it went. */
    protected fun finishRound(finished: SkyGameResult, lines: List<String>) {
        clock.finish()
        syncClock()
        bestBefore = world.progress.bestScore(game)
        result = finished
        val news = world.record(finished)
        reward = news
        mood = if (finished.completed) CharacterMood.CELEBRATING else CharacterMood.HAPPY
        audio.play(if (finished.completed) WeatherAdventureSound.VICTORY else WeatherAdventureSound.GAME_OVER)
        audio.haptic(if (finished.completed) WeatherAdventureHaptic.SUCCESS else WeatherAdventureHaptic.FAILURE)
        holdCaption()
        resultLines = lines
        audio.say(lines + SkyWorldTexts.rewardNews(news, finished))
    }
}
