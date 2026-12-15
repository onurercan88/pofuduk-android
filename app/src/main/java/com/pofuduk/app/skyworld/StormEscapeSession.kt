package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyInfoCard
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.StormEscapeEngine
import com.pofuduk.core.skyworld.StormEscapeOutcome
import com.pofuduk.core.skyworld.StormEscapePlan
import com.pofuduk.core.skyworld.showcase
import com.pofuduk.core.skyworld.StormEscapeTuning
import com.pofuduk.core.skyworld.StormEvent
import com.pofuduk.core.skyworld.advice
import com.pofuduk.core.skyworld.guidedNudge

/** What the bar above the valley shows; a new value only when something in it changed. */
data class StormHud(
    val secondsLeft: Int,
    val lives: Int?,
    val stars: Int,
    val suns: Int,
    /** In hundredths. */
    val progress: Float,
    /** -1 left, 0 none, 1 right. */
    val wind: Int,
    val hasShield: Boolean,
    val isProtected: Boolean,
)

/**
 * "Fırtınadan Kaçış": the round's state for the screen. The rules are the core's [StormEscapeEngine]; this feeds it game
 * time (through the round clock, so pauses and the countdown cost nothing), turns its events into sounds, captions and
 * Pofuduk's moods, and hands the finished round to the rewards.
 */
class StormEscapeSession(world: SkyWorldCoordinator) :
    SkyArcadeSession(world, SkyGame.STORM_ESCAPE, world.difficulty) {

    private val tuning = StormEscapeTuning.make(difficulty, world.easyControls)
    var engine = StormEscapeEngine(tuning, world.gameSeed)
        private set

    /** The lightning's flash over the whole screen. */
    private var flashUntil = 0.0

    var hud by mutableStateOf(makeHud())
        private set

    val maxLives: Int get() = tuning.lives ?: 0
    val hasLives: Boolean get() = tuning.lives != null

    /** Rahat Keşif shows no countdown of seconds, only how far the round has come. */
    val showsTime: Boolean get() = difficulty.hasTimePressure
    val isLightningFlashing: Boolean get() = clockNow < flashUntil
    val infoCard: SkyInfoCard get() = SkyWorldTexts.stormFact(factsSeen + attempt)

    val accessibilitySummary: String
        get() = buildList {
            if (showsTime) add("Kalan süre ${hud.secondsLeft} saniye")
            add("${hud.stars} yıldız")
            add("${hud.suns} güneş")
            hud.lives?.let { add("$it can") }
            if (hud.hasShield) add("şemsiye kalkanı var")
            if (hud.isProtected) add("koruyucu enerji açık")
        }.joinToString(", ")

    /** Debug pictures: one of everything, standing still. */
    private var isFrozen = false

    fun freezeShowcase() {
        engine = StormEscapeEngine(StormEscapePlan.showcase(tuning))
        engine.advance(StormEscapePlan.SHOWCASE_TIME)
        engine.drainEvents()
        isFrozen = true
        startClock(withCountdown = false)
        refreshHud()
    }

    private fun makeHud() = StormHud(
        secondsLeft = engine.secondsLeft,
        lives = engine.lives,
        stars = engine.stars,
        suns = engine.suns,
        progress = (engine.progress * 100).toInt() / 100f,
        wind = engine.activeWind.compareTo(0.0),
        hasShield = engine.hasShield,
        isProtected = engine.isProtected,
    )

    private fun refreshHud() {
        val next = makeHud()
        if (next != hud) hud = next
    }

    // Round

    override fun begin() {
        audio.prepareEffects()
        // Captions only during a round, like the arcade game.
        caption(SkyWorldTexts.stormStart)
        startClock(withCountdown = true)
        audio.play(WeatherAdventureSound.TICK)
    }

    override fun restart() {
        attempt += 1
        engine = StormEscapeEngine(tuning, attemptSeed)
        restartClock()
        flashUntil = 0.0
        resetArcade()
        refreshHud()
        begin()
    }

    /** Called once per frame with real seconds. */
    fun step(dt: Double) {
        val gameTime = tickClock(dt)
        if (gameTime > 0 && engine.outcome == null && !isFrozen) {
            engine.advance(gameTime)
            engine.drainEvents().forEach(::react)
            guide(engine.advice)
            refreshHud()
        }
        expireMood(keep = engine.outcome != null)
        if (engine.outcome != null && stage != SkyRoundStage.FINISHED) finish()
    }

    // Steering

    fun steer(to: Double) {
        if (isPlaying) engine.steer(to)
    }

    fun nudge(direction: Int) {
        if (!isPlaying) return
        if (audio.usesScreenReader) {
            engine.guidedNudge(direction) // the advised way goes all the way into the gap
        } else {
            engine.nudge(direction, if (tuning.assist) 0.6 else 0.5)
        }
    }

    // Events

    private fun react(event: StormEvent) {
        when (event) {
            is StormEvent.LightningWarning -> audio.play(WeatherAdventureSound.TICK)
            is StormEvent.LightningStrike -> flashUntil = clockNow + 0.18
            is StormEvent.Hit -> {
                audio.play(WeatherAdventureSound.HIT)
                audio.haptic(WeatherAdventureHaptic.DAMAGE)
                hitUntil = clockNow + 0.5
                setMood(CharacterMood.SURPRISED, 1.0)
                sayBump(SkyWorldTexts.stormHit, event.livesLeft)
            }
            StormEvent.ShieldBlocked -> {
                audio.play(WeatherAdventureSound.SHIELD)
                audio.haptic(WeatherAdventureHaptic.SHIELD)
                caption(SkyWorldTexts.stormShieldUsed)
                setMood(CharacterMood.HAPPY, 1.0)
            }
            StormEvent.StarCollected -> {
                audio.play(WeatherAdventureSound.STAR)
                audio.haptic(WeatherAdventureHaptic.COLLECT)
                setMood(CharacterMood.HAPPY, 0.6)
            }
            StormEvent.SunCollected -> {
                audio.play(WeatherAdventureSound.SUN)
                audio.haptic(WeatherAdventureHaptic.COLLECT)
                setMood(CharacterMood.CELEBRATING, 0.8)
            }
            StormEvent.ShieldGained -> {
                audio.play(WeatherAdventureSound.SHIELD)
                audio.haptic(WeatherAdventureHaptic.SHIELD)
                caption(SkyWorldTexts.stormShieldGained)
            }
            StormEvent.EnergyGained -> {
                audio.play(WeatherAdventureSound.SUN)
                audio.haptic(WeatherAdventureHaptic.SHIELD)
                caption(SkyWorldTexts.stormEnergyGained)
                setMood(CharacterMood.CELEBRATING, 1.0)
            }
            is StormEvent.Finished -> Unit
        }
    }

    private fun finish() {
        val outcome = engine.outcome ?: return
        val finished = engine.result(difficulty) ?: return
        val completed = outcome == StormEscapeOutcome.COMPLETED
        finishRound(finished, SkyWorldTexts.result(completed, finished.tier))
    }
}
