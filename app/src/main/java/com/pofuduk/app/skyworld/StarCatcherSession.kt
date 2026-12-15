package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.minigame.WeatherAdventureHaptic
import com.pofuduk.core.minigame.WeatherAdventureSound
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyInfoCard
import com.pofuduk.core.skyworld.SkyRoundStage
import com.pofuduk.core.skyworld.SkyWorldTexts
import com.pofuduk.core.skyworld.StarCatcherEngine
import com.pofuduk.core.skyworld.StarCatcherOutcome
import com.pofuduk.core.skyworld.StarCatcherTuning
import com.pofuduk.core.skyworld.StarEvent
import com.pofuduk.core.skyworld.advice
import com.pofuduk.core.skyworld.guidedNudge

/** What the bar above the sky shows; a new value only when something in it changed, so the bar is not redrawn every frame. */
data class StarHud(
    val secondsLeft: Int,
    val lives: Int?,
    val stars: Int,
    val suns: Int,
    /** In hundredths. */
    val progress: Float,
    /** -1 left, 0 none, 1 right. */
    val wind: Int,
    val rainbow: Boolean,
)

/**
 * "Yıldız Avcısı": the flight's state for the screen. The rules are the core's [StarCatcherEngine]; this feeds it game
 * time (through the round clock, so pauses and the countdown cost nothing), turns its events into sounds, captions and
 * Pofuduk's moods, and hands the finished flight to the rewards.
 */
class StarCatcherSession(world: SkyWorldCoordinator) :
    SkyArcadeSession(world, SkyGame.STAR_CATCHER, world.difficulty) {

    private val tuning = StarCatcherTuning.make(difficulty, world.easyControls)
    var engine = StarCatcherEngine(tuning, world.gameSeed)
        private set

    var hud by mutableStateOf(makeHud())
        private set

    /** Where Pofuduk was when the finger came down. */
    private var dragOrigin: Pair<Double, Double>? = null

    val maxLives: Int get() = tuning.lives ?: 0
    val hasLives: Boolean get() = tuning.lives != null

    /** Rahat Keşif shows no countdown of seconds, only how far the flight has come. */
    val showsTime: Boolean get() = difficulty.hasTimePressure
    val infoCard: SkyInfoCard get() = SkyWorldTexts.starFact(factsSeen + attempt)

    val accessibilitySummary: String
        get() = buildList {
            if (showsTime) add("Kalan süre ${hud.secondsLeft} saniye")
            add("${hud.stars} yıldız")
            add("${hud.suns} güneş parçacığı")
            hud.lives?.let { add("$it can") }
            if (hud.rainbow) add("gökkuşağı zamanı")
        }.joinToString(", ")

    private fun makeHud() = StarHud(
        secondsLeft = engine.secondsLeft,
        lives = engine.lives,
        stars = engine.stars,
        suns = engine.suns,
        progress = (engine.progress * 100).toInt() / 100f,
        wind = engine.activeWind.compareTo(0.0),
        rainbow = engine.isRainbowTime,
    )

    private fun refreshHud() {
        val next = makeHud()
        if (next != hud) hud = next
    }

    // Round

    override fun begin() {
        audio.prepareEffects()
        // Captions only during a flight: the voice has nothing to say on the rules card.
        caption(SkyWorldTexts.starStart)
        startClock(withCountdown = true)
        audio.play(WeatherAdventureSound.TICK)
    }

    override fun restart() {
        attempt += 1
        engine = StarCatcherEngine(tuning, attemptSeed)
        restartClock()
        resetArcade()
        refreshHud()
        dragOrigin = null
        begin()
    }

    override fun pause() {
        if (stage != SkyRoundStage.PLAYING && stage != SkyRoundStage.COUNTDOWN) return
        dragOrigin = null
        super.pause()
    }

    /** Called once per frame with real seconds. */
    fun step(dt: Double) {
        val gameTime = tickClock(dt)
        if (gameTime > 0 && engine.outcome == null) {
            engine.advance(gameTime)
            engine.drainEvents().forEach(::react)
            guide(engine.advice)
            refreshHud()
        }
        expireMood(keep = engine.outcome != null)
        if (engine.outcome != null && stage != SkyRoundStage.FINISHED) finish()
    }

    // Steering

    /**
     * A finger moving on the sky: Pofuduk goes where it goes, counted from where he was (so the finger never has to
     * cover him). Distances are in the sky's own units, up positive.
     */
    fun drag(dx: Double, dy: Double) {
        if (!isPlaying) return
        // Not simply where he is: the wind holds him aside, and a touch must not move where he is heading.
        val origin = dragOrigin ?: (engine.dragStartX to engine.playerY)
        dragOrigin = origin
        engine.steer(origin.first + dx, origin.second + dy)
    }

    fun endDrag() {
        dragOrigin = null
    }

    fun nudge(dx: Int, dy: Int) {
        if (!isPlaying) return
        if (audio.usesScreenReader && dx != 0) {
            engine.guidedNudge(dx) // the advised way goes all the way into the gap
        } else {
            engine.nudge(dx, dy, if (tuning.assist) 0.55 else 0.45)
        }
    }

    // Events

    private fun react(event: StarEvent) {
        when (event) {
            is StarEvent.Hit -> {
                audio.play(WeatherAdventureSound.HIT)
                audio.haptic(WeatherAdventureHaptic.DAMAGE)
                hitUntil = clockNow + 0.5
                setMood(CharacterMood.SURPRISED, 1.0)
                sayBump(SkyWorldTexts.starHit, event.livesLeft)
            }
            StarEvent.StarCollected -> {
                audio.play(WeatherAdventureSound.STAR)
                audio.haptic(WeatherAdventureHaptic.COLLECT)
                setMood(CharacterMood.HAPPY, 0.6)
            }
            StarEvent.SunCollected -> {
                audio.play(WeatherAdventureSound.SUN)
                audio.haptic(WeatherAdventureHaptic.COLLECT)
                setMood(CharacterMood.CELEBRATING, 0.8)
            }
            StarEvent.RainbowStarted -> {
                audio.play(WeatherAdventureSound.SHIELD)
                audio.haptic(WeatherAdventureHaptic.SUCCESS)
                caption(SkyWorldTexts.starRainbow)
                setMood(CharacterMood.CELEBRATING, 1.2)
            }
            is StarEvent.Finished -> Unit
        }
    }

    private fun finish() {
        val outcome = engine.outcome ?: return
        val finished = engine.result(difficulty) ?: return
        val completed = outcome == StarCatcherOutcome.COMPLETED
        finishRound(finished, SkyWorldTexts.starResult(completed, finished.tier))
    }
}
