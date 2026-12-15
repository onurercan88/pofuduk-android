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
import com.pofuduk.core.skyworld.WaterCycleEngine
import com.pofuduk.core.skyworld.WaterCycleTuning
import com.pofuduk.core.skyworld.WaterEvent
import com.pofuduk.core.skyworld.WaterOption
import com.pofuduk.core.skyworld.WaterOutcome
import com.pofuduk.core.skyworld.WaterPhase
import com.pofuduk.core.skyworld.WaterSpot
import com.pofuduk.core.skyworld.WaterStep
import com.pofuduk.core.speech.PlaybackStatus
import kotlin.math.ceil

/**
 * "Su Döngüsü Macerası": the journey's state for the screen. The rules are the core's [WaterCycleEngine]; this turns its
 * events into Pofuduk's words, sounds and moods, and hands the finished journey to the rewards. Nothing here moves
 * fast, so (unlike the flying games) Pofuduk reads every question aloud. The engine is plain data: [revision] moves with
 * every change, and the screen reads it first so it redraws.
 */
class WaterCycleSession(world: SkyWorldCoordinator) :
    SkyGameSession(world, SkyGame.WATER_CYCLE, world.difficulty) {

    // `timed` is off for a screen reader, so no question runs out while it is being read.
    private val tuning = WaterCycleTuning.make(difficulty, world.easyControls, timed = !world.audio.usesScreenReader)
    var engine = WaterCycleEngine(tuning, world.gameSeed)
        private set

    var revision by mutableIntStateOf(0)
        private set
    var secondsLeft: Int? by mutableStateOf(null)
        private set

    /** The caption already said a second time after a pause. */
    private var replayed: Int? = null

    val maxLives: Int get() = tuning.lives ?: 0
    val hasLives: Boolean get() = tuning.lives != null
    val infoCard: SkyInfoCard get() = SkyWorldTexts.waterFact(factsSeen + attempt)

    val shownMood: CharacterMood
        get() {
            if (mood != CharacterMood.IDLE) return mood
            return when (engine.phase) {
                WaterPhase.EXPLANATION -> CharacterMood.HAPPY
                WaterPhase.FINISHED -> if (engine.outcome == WaterOutcome.COMPLETED) CharacterMood.CELEBRATING else CharacterMood.HAPPY
                else -> CharacterMood.IDLE
            }
        }

    private fun changed() {
        revision += 1
        val seconds = engine.timeLeft?.let { ceil(it).toInt() }
        if (seconds != secondsLeft) secondsLeft = seconds
    }

    // Round

    override fun begin() {
        audio.prepareEffects()
        startClock(withCountdown = false)
        audio.play(WeatherAdventureSound.START)
        audio.say(listOf(engine.question.prompt))
        changed()
    }

    override fun restart() {
        attempt += 1
        engine = WaterCycleEngine(tuning, attemptSeed)
        restartClock()
        replayed = null
        begin()
    }

    override fun resume() {
        super.resume()
        // What the pause cut off is said again and the question's clock waits for him, but only once per line: pausing
        // over and over must not hold the time for good.
        if (audio.track.status == PlaybackStatus.FINISHED || audio.captionLines.isEmpty() || audio.captionCount == replayed) return
        audio.say(audio.captionLines)
        replayed = audio.captionCount
    }

    /** Called once per frame with real seconds. */
    fun step(dt: Double) {
        val gameTime = tickClock(dt)
        // The question's clock waits while Pofuduk is still reading it out.
        if (gameTime > 0 && audio.track.status != PlaybackStatus.SPEAKING && engine.timeLeft != null) {
            engine.tick(gameTime)
            react()
            changed()
        }
        expireMood()
    }

    // Playing

    fun choose(option: WaterOption) {
        if (!isPlaying) return
        engine.choose(option.id)
        react()
        changed()
    }

    fun perform(moveId: Int) {
        if (!isPlaying) return
        engine.perform(moveId)
        react()
        changed()
    }

    /** A dragged piece is let go: carried if it is near enough to its place. */
    fun release(moveId: Int, at: WaterSpot, width: Double, height: Double) {
        val landed = engine.landing(moveId, at, width, height) ?: return
        perform(landed)
    }

    /** "Devam" under an explanation. */
    fun next() {
        if (!isPlaying || engine.phase != WaterPhase.EXPLANATION) return
        engine.next()
        audio.say(listOf(if (engine.phase == WaterPhase.ORDERING) SkyWorldTexts.WATER_ORDER_PROMPT else engine.question.prompt))
        changed()
    }

    fun place(step: WaterStep) {
        if (!isPlaying) return
        engine.place(step)
        react()
        changed()
        // A right card says nothing aloud, so TalkBack is told where it went.
        val at = engine.placedSteps.indexOf(step)
        if (engine.phase == WaterPhase.ORDERING && at >= 0) audio.announce("${step.title}, ${at + 1}. sırada")
    }

    // Events

    private fun react() {
        for (event in engine.drainEvents()) {
            when (event) {
                WaterEvent.Correct -> {
                    audio.play(WeatherAdventureSound.STAR)
                    audio.haptic(WeatherAdventureHaptic.COLLECT)
                    setMood(CharacterMood.CELEBRATING, 1.2)
                    audio.say(listOf(SkyWorldTexts.WATER_CORRECT, engine.stage.instruction))
                }
                is WaterEvent.Miss -> {
                    audio.play(WeatherAdventureSound.HIT)
                    audio.haptic(WeatherAdventureHaptic.DAMAGE)
                    setMood(CharacterMood.THINKING, 1.5)
                    engine.hint?.let { if (engine.outcome == null) audio.say(listOf(it)) }
                }
                WaterEvent.Moved -> {
                    audio.play(WeatherAdventureSound.TICK)
                    audio.haptic(WeatherAdventureHaptic.COLLECT)
                }
                WaterEvent.ActionDone -> {
                    audio.play(WeatherAdventureSound.SUN)
                    audio.haptic(WeatherAdventureHaptic.SUCCESS)
                    audio.say(listOf(engine.stage.explanation))
                }
                WaterEvent.OrderStep -> {
                    audio.play(WeatherAdventureSound.STAR)
                    audio.haptic(WeatherAdventureHaptic.COLLECT)
                    setMood(CharacterMood.HAPPY, 0.8)
                }
                is WaterEvent.Finished -> finish(event.outcome == WaterOutcome.COMPLETED)
            }
        }
    }

    private fun finish(completed: Boolean) {
        val finished = engine.result(difficulty) ?: return
        finishRound(finished, SkyWorldTexts.waterResult(completed, finished.tier))
    }
}
