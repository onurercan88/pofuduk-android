package com.pofuduk.core.skyworld

import com.pofuduk.core.store.JsonStore
import com.pofuduk.core.store.KeyValueStore
import kotlinx.serialization.Serializable

/**
 * Everything the Sky World remembers, on this device only (no account, no network). Every field has a default, so an
 * older save with fewer fields keeps what it has and a later version can add fields without losing what was saved.
 */
@Serializable
data class SkyWorldProgress(
    val version: Int = CURRENT_VERSION,
    val totalStars: Int = 0,
    /** Best score per game and difficulty: `"stormEscape.adventure"` (see [bestKey]). */
    val bestScores: Map<String, Int> = emptyMap(),
    val timesPlayed: Map<String, Int> = emptyMap(),
    val timesCompleted: Map<String, Int> = emptyMap(),
    val badges: Set<SkyBadge> = emptySet(),
    val unlockedAccessories: Set<SkyAccessory> = emptySet(),
    /** Slot → accessory, as raw values (stays readable if a case is ever removed). */
    val equipped: Map<String, String> = emptyMap(),
    val difficulty: SkyDifficulty = SkyDifficulty.DEFAULT,
    val isSoundOn: Boolean = true,
    val graphicsQuality: SkyGraphicsQuality = SkyGraphicsQuality.AUTOMATIC,
    /** The player's own "move the camera less" switch, on top of the system's animation scale. */
    val reducesCameraMotion: Boolean = false,
    /** Easier steering in the storm game: a smaller hit area and bigger arrow buttons' steps. */
    val easyControls: Boolean = false,
    /** Draw the world flat (2D) instead of in 3D: for slow devices, or simply because the player prefers it. */
    val prefersFlatView: Boolean = false,
    val lastPlayed: SkyGame? = null,
    val visited: Set<SkyIsland> = emptySet(),
    val hasSeenWelcome: Boolean = false,
    val dailyDay: String? = null,
    val dailyDone: Set<SkyDailyTask> = emptySet(),
) {
    fun bestKey(game: SkyGame, difficulty: SkyDifficulty): String = "${game.raw}.${difficulty.raw}"

    fun bestScore(game: SkyGame, difficulty: SkyDifficulty): Int = bestScores[bestKey(game, difficulty)] ?: 0

    /** The best over all difficulties (the island card's "en yüksek puan" when no difficulty is named). */
    fun bestScore(game: SkyGame): Int = SkyDifficulty.entries.maxOf { bestScore(game, it) }

    val level: Int get() = SkyPlayerLevel.level(totalStars)

    val equippedAccessories: Map<SkyAccessorySlot, SkyAccessory>
        get() {
            val result = mutableMapOf<SkyAccessorySlot, SkyAccessory>()
            for ((slotRaw, itemRaw) in equipped) {
                val slot = SkyAccessorySlot.fromRaw(slotRaw) ?: continue
                val item = SkyAccessory.fromRaw(itemRaw) ?: continue
                if (item !in unlockedAccessories || item.slot != slot) continue
                result[slot] = item
            }
            return result
        }

    /** Puts on an accessory the player owns (one per slot). Null for one not earned yet. */
    fun equipping(item: SkyAccessory): SkyWorldProgress? =
        if (item in unlockedAccessories) copy(equipped = equipped + (item.slot.raw to item.raw)) else null

    fun unequipping(slot: SkyAccessorySlot): SkyWorldProgress = copy(equipped = equipped - slot.raw)

    // Not part of the saved data: only where the save is read back.
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** Where the progress is kept. The app uses SharedPreferences; tests use memory. */
interface SkyWorldProgressStoring {
    fun load(): SkyWorldProgress
    fun save(progress: SkyWorldProgress)

    /** "Verilerimi sil". */
    fun erase()
}

class InMemorySkyWorldProgressStore(initial: SkyWorldProgress? = null) : SkyWorldProgressStoring {
    var stored: SkyWorldProgress? = initial
        private set

    override fun load(): SkyWorldProgress = stored ?: SkyWorldProgress()
    override fun save(progress: SkyWorldProgress) { stored = progress }
    override fun erase() { stored = null }
}

class StoredSkyWorldProgressStore(store: KeyValueStore) : SkyWorldProgressStoring {
    private val json = JsonStore(store, KEY, SkyWorldProgress.serializer())

    /** Unreadable data never crashes or blocks the world: it starts fresh. */
    override fun load(): SkyWorldProgress = json.load() ?: SkyWorldProgress()

    override fun save(progress: SkyWorldProgress) = json.save(progress)

    override fun erase() = json.clear()

    companion object {
        const val KEY = "pofuduk.skyWorld.progress.v1"
    }
}
