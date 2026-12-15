package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyInfoCard
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.SnowEvent
import com.pofuduk.core.skyworld.SnowOutcome
import com.pofuduk.core.skyworld.SnowPhase
import com.pofuduk.core.skyworld.SnowPose
import com.pofuduk.core.skyworld.SnowPuzzle
import com.pofuduk.core.skyworld.SnowflakeEngine
import com.pofuduk.core.skyworld.SnowflakeTuning
import com.pofuduk.core.speech.PlaybackStatus
import kotlin.math.ceil

/**
 * "Kar Tanesi Atölyesi": the workshop's state for the screen. The rules are the core's [SnowflakeEngine]; this turns its
 * events into Pofuduk's words, sounds and moods, and hands the finished round to the rewards. Nothing here moves fast,
 * so Pofuduk reads every puzzle aloud. The engine is plain data: [revision] moves with every change, and the screen
 * reads it first so it redraws.
 */
class SnowflakeSession(world: SkyWorldCoordinator) :
    SkyGameSession(world, SkyGame.SNOWFLAKE_WORKSHOP, world.difficulty) {

    // `timed` is off for a screen reader, so nothing runs out while it is being read.
    private val tuning = SnowflakeTuning.make(difficulty, world.easyControls, timed = !world.audio.usesScreenReader)
    var engine = SnowflakeEngine(tuning, world.gameSeed)
        private set

    var revision by mutableIntStateOf(0)
        private set
    var secondsLeft: Int? by mutableStateOf(null)
        private set
    var lookSecondsLeft: Int? by mutableStateOf(null)
        private set

    /** How the finished crystal is being held. */
    var pose by mutableStateOf(SnowPose())
        private set

    /** The caption already said a second time after a pause. */
    private var replayed: Int? = null

    val maxLives: Int get() = tuning.lives ?: 0
    val hasLives: Boolean get() = tuning.lives != null
    val linksRings: Boolean get() = tuning.linksRings
    val infoCard: SkyInfoCard get() = SkyWorldTexts.snowFact(factsSeen + attempt)

    /** What Pofuduk asks now. */
    val prompt: String
        get() = if (engine.phase == SnowPhase.LOOKING) SkyWorldTexts.SNOW_LOOK_PROMPT else SkyWorldTexts.snowPrompt(engine.puzzle)

    val shownMood: CharacterMood
        get() {
            if (mood != CharacterMood.IDLE) return mood
            return when (engine.phase) {
                SnowPhase.LOOKING -> CharacterMood.THINKING
                SnowPhase.EXPLANATION -> CharacterMood.HAPPY
                SnowPhase.FINISHED -> if (engine.outcome == SnowOutcome.COMPLETED) CharacterMood.CELEBRATING else CharacterMood.HAPPY
                SnowPhase.PUZZLE -> CharacterMood.IDLE
            }
        }

    /** The hint, with why the answer was wrong in Rahat Keşif: shown and said alike. */
    val hintLines: List<String>
        get() {
            val hint = engine.hint ?: return emptyList()
            return if (difficulty.explainsMistakes) listOf(hint, SkyWorldTexts.snowWhy(engine.puzzle)) else listOf(hint)
        }

    private fun changed() {
        revision += 1
        val seconds = engine.timeLeft?.let { ceil(it).toInt() }
        if (seconds != secondsLeft) secondsLeft = seconds
        val look = engine.lookLeft?.let { ceil(it).toInt() }
        if (look != lookSecondsLeft) lookSecondsLeft = look
    }

    // Round

    override fun begin() {
        audio.prepareEffects()
        startClock(withCountdown = false)
        audio.play(WeatherAdventureSound.START)
        sayPrompt()
        changed()
    }

    override fun restart() {
        attempt += 1
        engine = SnowflakeEngine(tuning, attemptSeed)
        restartClock()
        pose = SnowPose()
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
        // Neither the look at the crystal nor the puzzle's time runs while Pofuduk is still talking.
        if (gameTime > 0 && audio.track.status != PlaybackStatus.SPEAKING && (engine.timeLeft != null || engine.lookLeft != null)) {
            engine.tick(gameTime)
            react()
            changed()
        }
        expireMood()
    }

    // Playing

    fun pick(index: Int) {
        if (!isPlaying) return
        engine.pick(index)
        react()
        changed()
    }

    fun turnRing(ring: Int, by: Int = 1) {
        if (!isPlaying) return
        engine.turnRing(ring, by)
        react()
        changed()
    }

    fun cycle(place: Int) {
        if (!isPlaying) return
        engine.cycle(place)
        react()
        changed()
    }

    fun check() {
        if (!isPlaying) return
        engine.check()
        react()
        changed()
    }

    /** "Hazırım": the crystal has been looked at. */
    fun ready() {
        if (!isPlaying) return
        engine.ready()
        react()
        changed()
    }

    /** "Devam" under a finished crystal. */
    fun next() {
        if (!isPlaying || engine.phase != SnowPhase.EXPLANATION) return
        engine.next()
        pose = SnowPose()
        if (engine.phase == SnowPhase.FINISHED) react() else sayPrompt()
        changed()
    }

    fun turnCrystal(yaw: Double, pitch: Double) {
        pose = pose.turned(yaw, pitch)
    }

    fun hold(newPose: SnowPose) {
        pose = newPose
    }

    // Events

    private fun sayPrompt() {
        val lines = mutableListOf(prompt)
        if (engine.puzzle == SnowPuzzle.RINGS && tuning.linksRings) lines += SkyWorldTexts.SNOW_LINKED_RINGS
        audio.say(lines)
    }

    private fun react() {
        for (event in engine.drainEvents()) {
            when (event) {
                is SnowEvent.Miss -> {
                    audio.play(WeatherAdventureSound.HIT)
                    audio.haptic(WeatherAdventureHaptic.DAMAGE)
                    setMood(CharacterMood.THINKING, 1.5)
                    if (hintLines.isNotEmpty() && engine.outcome == null) audio.say(hintLines)
                }
                SnowEvent.Moved -> {
                    audio.play(WeatherAdventureSound.TICK)
                    audio.haptic(WeatherAdventureHaptic.COLLECT)
                }
                is SnowEvent.Solved -> {
                    audio.play(WeatherAdventureSound.SUN)
                    audio.haptic(WeatherAdventureHaptic.SUCCESS)
                    setMood(CharacterMood.CELEBRATING, 1.2)
                    audio.say(listOf(SkyWorldTexts.SNOW_CORRECT, SkyWorldTexts.snowFactLine(engine.puzzle)))
                }
                SnowEvent.Hidden -> sayPrompt()
                is SnowEvent.Finished -> finish(event.outcome == SnowOutcome.COMPLETED)
            }
        }
    }

    private fun finish(completed: Boolean) {
        val finished = engine.result(difficulty) ?: return
        finishRound(finished, SkyWorldTexts.snowResult(completed, finished.tier))
    }

    /** Debug only, for pictures: finishes the puzzle on screen the right way. */
    fun solveForScreenshot() {
        when (engine.puzzle) {
            SnowPuzzle.MISSING_ARM, SnowPuzzle.MEMORY -> {
                ready()
                val index = engine.options.indexOf(engine.arm)
                if (index >= 0) pick(index)
            }
            SnowPuzzle.RINGS -> for (ring in engine.turns.indices) {
                while (engine.phase == SnowPhase.PUZZLE && engine.turns[ring] != 0) turnRing(ring)
            }
            SnowPuzzle.SYMMETRY -> {
                for (place in engine.draft.indices) {
                    while (engine.phase == SnowPhase.PUZZLE && engine.draft[place] != engine.arm.branches[place]) cycle(place)
                }
                check()
            }
        }
    }
}
