package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyGuide
import com.pofuduk.core.skyworld.SkyWorldTexts

/**
 * What the two flying games (Güneş Adası, Fırtına Vadisi) share beyond every game: the flash after a bump, the way said
 * aloud to a TalkBack player, and how a bump is put into words.
 */
abstract class SkyArcadeSession(world: SkyWorldCoordinator, game: SkyGame, difficulty: SkyDifficulty) :
    SkyGameSession(world, game, difficulty) {

    protected var hitUntil = 0.0

    /** TalkBack: which way the next gap lies. The count moves even when the words repeat. */
    var guidance by mutableStateOf("")
        private set
    var guidanceCount by mutableIntStateOf(0)
        private set
    private var lastAdvice: SkyGuide.Advice? = null
    private var guidedAt = 0.0
    private var bumpSaidAt = -60.0

    val guidesByVoice: Boolean get() = audio.usesScreenReader
    val isHitFlashing: Boolean get() = clockNow < hitUntil

    protected fun resetArcade() {
        hitUntil = 0.0
        lastAdvice = null
        bumpSaidAt = -60.0
    }

    /** Says the way when it changes, and again after a moment while there is still a step to take. */
    protected fun guide(advice: SkyGuide.Advice?) {
        if (!audio.usesScreenReader || clockNow - captionAt <= 1.5) return // let a sentence be heard
        if (advice == null) return
        val overdue = advice.steer != SkyGuide.Steer.STAY && clockNow - guidedAt > 2
        if (advice == lastAdvice && !overdue) return
        lastAdvice = advice
        guidedAt = clockNow
        guidance = advice.steer.words
        guidanceCount += 1
        audio.announce(guidance)
    }

    /**
     * A bump is also put into words (TalkBack reads them; with the sound off they are what is noticed). A lost life is
     * always told; without lives not more often than every few seconds. The last one is told by the result.
     */
    protected fun sayBump(words: List<String>, livesLeft: Int?) {
        if (livesLeft != null) {
            if (livesLeft <= 0) return
            caption(words + SkyWorldTexts.livesLeft(livesLeft))
        } else if (clockNow - bumpSaidAt > 8) {
            caption(words)
        } else {
            return
        }
        bumpSaidAt = clockNow
    }
}
