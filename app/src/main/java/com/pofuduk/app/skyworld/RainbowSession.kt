package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.skyworld.RainbowClue
import com.pofuduk.core.skyworld.RainbowColor
import com.pofuduk.core.skyworld.RainbowEngine
import com.pofuduk.core.skyworld.RainbowEvent
import com.pofuduk.core.skyworld.RainbowOutcome
import com.pofuduk.core.skyworld.RainbowPhase
import com.pofuduk.core.skyworld.RainbowStage
import com.pofuduk.core.skyworld.RainbowTuning
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyInfoCard
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.speech.PlaybackStatus
import kotlin.math.ceil

/**
 * "Gökkuşağını Kurtar": the rescue's state for the screen. The rules are the core's [RainbowEngine]; this turns its
 * events into Pofuduk's words, sounds and moods, and hands the finished round to the rewards. Nothing here moves fast,
 * so Pofuduk reads every puzzle aloud. The engine is plain data: [revision] moves with every change, and the screen
 * reads it first so it redraws.
 */
class RainbowSession(world: SkyWorldCoordinator) :
    SkyGameSession(world, SkyGame.RAINBOW_RESCUE, world.difficulty) {

    // `timed` is off for a screen reader, so nothing runs out while it is being read.
    private val tuning = RainbowTuning.make(difficulty, world.easyControls, timed = !world.audio.usesScreenReader)
    var engine = RainbowEngine(tuning, world.gameSeed)
        private set

    var revision by mutableIntStateOf(0)
        private set
    var secondsLeft: Int? by mutableStateOf(null)
        private set
    var lookSecondsLeft: Int? by mutableStateOf(null)
        private set

    /** The caption already said a second time after a pause. */
    private var replayed: Int? = null

    /** A clue is being heard again: that must not stop the clock. */
    private var isRepeating = false

    val maxLives: Int get() = tuning.lives ?: 0
    val hasLives: Boolean get() = tuning.lives != null
    val showsShape: Boolean get() = tuning.showsShape
    val isSecondBow: Boolean get() = tuning.secondBow
    val infoCard: SkyInfoCard get() = SkyWorldTexts.rainbowFact(factsSeen + attempt)

    /** What Pofuduk asks now. */
    val prompt: String
        get() = if (engine.phase == RainbowPhase.LOOKING) SkyWorldTexts.RAINBOW_LOOK_PROMPT else SkyWorldTexts.rainbowPrompt(engine.stage)

    /** What has to be known besides the question. */
    val note: String?
        get() {
            if (engine.phase != RainbowPhase.PUZZLE) return null
            if (engine.stage == RainbowStage.MISSING && tuning.secondBow) return SkyWorldTexts.RAINBOW_SECOND_BOW
            if (engine.stage == RainbowStage.CLUES && engine.clues.any { it is RainbowClue.Before }) return SkyWorldTexts.RAINBOW_BESIDE_NOTE
            return null
        }

    val shownMood: CharacterMood
        get() {
            if (mood != CharacterMood.IDLE) return mood
            return when (engine.phase) {
                RainbowPhase.LOOKING -> CharacterMood.THINKING
                RainbowPhase.EXPLANATION -> CharacterMood.HAPPY
                RainbowPhase.FINISHED -> if (engine.outcome == RainbowOutcome.COMPLETED) CharacterMood.CELEBRATING else CharacterMood.HAPPY
                RainbowPhase.PUZZLE -> CharacterMood.IDLE
            }
        }

    /** The hint, with why the answer was wrong in Rahat Keşif: shown and said alike. */
    val hintLines: List<String>
        get() {
            val hint = engine.hint ?: return emptyList()
            return if (difficulty.explainsMistakes) listOf(hint, SkyWorldTexts.rainbowWhy(engine.stage)) else listOf(hint)
        }

    private fun changed() {
        revision += 1
        val seconds = engine.timeLeft?.let { ceil(it).toInt() }
        if (seconds != secondsLeft) secondsLeft = seconds
        val look = engine.lookLeft?.let { ceil(it).toInt() }
        if (look != lookSecondsLeft) lookSecondsLeft = look
    }

    // Round

    /** The rules card shows the whole rainbow and Pofuduk names its colours. */
    fun tellStory() {
        if (stage != SkyRoundStage.INTRO) return
        audio.say(listOf(SkyWorldTexts.RAINBOW_STORY))
    }

    override fun begin() {
        audio.prepareEffects()
        startClock(withCountdown = false)
        audio.play(WeatherAdventureSound.START)
        sayPrompt(listOf(SkyWorldTexts.RAINBOW_STORM))
        changed()
    }

    override fun restart() {
        attempt += 1
        engine = RainbowEngine(tuning, attemptSeed)
        restartClock()
        replayed = null
        audio.clearCaption()
        begin()
    }

    override fun resume() {
        super.resume()
        // What the pause cut off is said again and the puzzle's clock waits for him, but only once per line: pausing
        // over and over must not hold the time for good.
        if (audio.track.status == PlaybackStatus.FINISHED || audio.captionLines.isEmpty() || audio.captionCount == replayed) return
        audio.say(audio.captionLines)
        replayed = audio.captionCount
    }

    /** Called once per frame with real seconds. */
    fun step(dt: Double) {
        val gameTime = tickClock(dt)
        // Neither the look at the row nor the puzzle's time runs while Pofuduk is still putting the question.
        val isAsking = audio.track.status == PlaybackStatus.SPEAKING && !isRepeating
        if (gameTime > 0 && !isAsking && (engine.timeLeft != null || engine.lookLeft != null)) {
            engine.tick(gameTime)
            react()
            changed()
        }
        expireMood()
    }

    // Playing

    fun pick(color: RainbowColor) {
        if (!isPlaying) return
        engine.pick(color)
        react()
        changed()
    }

    fun takeBack(index: Int) {
        if (!isPlaying) return
        engine.takeBack(index)
        react()
        changed()
    }

    fun check() {
        if (!isPlaying) return
        engine.check()
        react()
        changed()
    }

    /** "Hazırım": the row has been looked at. */
    fun ready() {
        if (!isPlaying) return
        engine.ready()
        react()
        changed()
    }

    /** "Devam" under a repaired quarter. */
    fun next() {
        if (!isPlaying || engine.phase != RainbowPhase.EXPLANATION) return
        engine.next()
        if (engine.phase == RainbowPhase.FINISHED) react() else sayPrompt()
        changed()
    }

    /** A tap on a clue reads it again. */
    fun hear(clue: RainbowClue) {
        if (!isPlaying) return
        isRepeating = true
        audio.say(listOf(clue.text))
    }

    // Events

    private fun say(lines: List<String>) {
        isRepeating = false
        audio.say(lines)
    }

    private fun sayPrompt(opening: List<String> = emptyList()) {
        val lines = (opening + prompt).toMutableList()
        note?.let { lines += it }
        // Read out too, for players who cannot read yet.
        if (engine.stage == RainbowStage.CLUES) lines += engine.clues.map { it.text }
        say(lines)
    }

    private fun react() {
        for (event in engine.drainEvents()) {
            when (event) {
                is RainbowEvent.Miss -> {
                    audio.play(WeatherAdventureSound.HIT)
                    audio.haptic(WeatherAdventureHaptic.DAMAGE)
                    setMood(CharacterMood.THINKING, 1.5)
                    if (hintLines.isNotEmpty() && engine.outcome == null) say(hintLines)
                }
                is RainbowEvent.Placed, RainbowEvent.TakenBack -> {
                    audio.play(WeatherAdventureSound.TICK)
                    audio.haptic(WeatherAdventureHaptic.COLLECT)
                }
                is RainbowEvent.Solved -> {
                    audio.play(WeatherAdventureSound.SUN)
                    audio.haptic(WeatherAdventureHaptic.SUCCESS)
                    setMood(CharacterMood.CELEBRATING, 1.2)
                    say(listOf(SkyWorldTexts.RAINBOW_CORRECT, SkyWorldTexts.rainbowFactLine(engine.stage)))
                }
                RainbowEvent.Hidden -> sayPrompt()
                is RainbowEvent.Finished -> finish(event.outcome == RainbowOutcome.COMPLETED)
            }
        }
    }

    private fun finish(completed: Boolean) {
        val finished = engine.result(difficulty) ?: return
        finishRound(finished, SkyWorldTexts.rainbowResult(completed, finished.tier))
    }
}
