package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.app.AppClock
import com.pofuduk.app.minigame.AdventureFeedback
import com.pofuduk.app.speech.ScreenVoice
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyDailyBoard
import com.pofuduk.core.skyworld.SkyDailyTask
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyGameResult
import com.pofuduk.core.skyworld.SkyIsland
import com.pofuduk.core.skyworld.SkyOutfit
import com.pofuduk.core.skyworld.SkyRewardEngine
import com.pofuduk.core.skyworld.SkyRewardOutcome
import com.pofuduk.core.skyworld.SkyWorldProgress
import com.pofuduk.core.skyworld.SkyWorldProgressStoring
import java.time.ZoneId

/** One entry of today's mini task list. */
data class DailyTaskStatus(val task: SkyDailyTask, val isDone: Boolean)

/**
 * Owns what the Sky World needs while it is open: the progress (saved on this device after every change), the rewards,
 * the voice and the sounds. It is made when the world opens and let go when it closes. Port of the iOS
 * `SkyWorldCoordinator` with its progress, reward and difficulty managers.
 */
class SkyWorldCoordinator(
    private val store: SkyWorldProgressStoring,
    feedback: AdventureFeedback,
    makeVoice: () -> ScreenVoice,
    isScreenReaderOn: () -> Boolean,
    speechRate: () -> Double,
    /** The home screen's speaker button: the world is silent too while it is off. */
    val homeSoundOn: () -> Boolean,
    /** Fixes the games' random rounds (tests, screenshots); null: every round is new. */
    val gameSeed: Long? = null,
) {
    var progress: SkyWorldProgress by mutableStateOf(store.load())
        private set

    val audio = GameAudio(feedback, makeVoice, { progress.isSoundOn && homeSoundOn() }, isScreenReaderOn, speechRate)

    val difficulty: SkyDifficulty get() = progress.difficulty
    val easyControls: Boolean get() = progress.easyControls

    fun update(change: (SkyWorldProgress) -> SkyWorldProgress) {
        progress = change(progress).also(store::save)
    }

    /** Every finished round goes through here: stars, badges, accessories and the daily list, by the core's one rule set. */
    fun record(result: SkyGameResult): SkyRewardOutcome {
        val application = SkyRewardEngine.apply(result, progress, today())
        progress = application.progress.also(store::save)
        return application.outcome
    }

    /** Today's tasks with their state (a new day starts empty, nothing is carried over). */
    fun dailyTasks(): List<DailyTaskStatus> {
        val done = if (progress.dailyDay == today()) progress.dailyDone else emptySet()
        return SkyDailyTask.entries.map { DailyTaskStatus(it, it in done) }
    }

    private fun today(): String = SkyDailyBoard.dayKey(AppClock.now(), ZoneId.systemDefault())

    /** What Pofuduk wears: the player's picks, with the island's outfit over them while he is on that island. */
    fun outfit(island: SkyIsland?): List<SkyAccessory> = SkyOutfit.resolve(progress.equippedAccessories, island)

    /** The world is closed: voice and sounds are let go. */
    fun shutDown() = audio.close()
}
