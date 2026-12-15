package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyBadge
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyGame
import com.pofuduk.core.skyworld.SkyIsland
import com.pofuduk.core.skyworld.SkyPlayerLevel
import com.pofuduk.core.skyworld.SkyWorldProgress
import com.pofuduk.core.skyworld.SkyWorldTexts

enum class SkyWorldSheet { CHARACTERS, BADGES, DAILY, SETTINGS }

/** What the island list and the island card show for one island. */
data class IslandInfo(val island: SkyIsland, val bestScore: Int, val hasBadge: Boolean, val isPlayable: Boolean) {
    val game: SkyGame get() = island.game

    /** One sentence for TalkBack and for the list row's label. */
    val spokenSummary: String
        get() = buildList {
            add(island.displayName)
            add("oyun: ${game.title}")
            add(if (bestScore > 0) "en yüksek puan $bestScore" else "henüz puan yok")
            if (hasBadge) add("rozet kazanıldı: ${island.badge.displayName}")
            if (!isPlayable) add("oyun çok yakında")
        }.joinToString(", ")
}

/**
 * What the Sky World screen shows and what its buttons do: the square with the island list, the chosen island's card, a
 * game being played, and the small sheets. Port of the iOS `SkyWorldViewModel` (the world is drawn flat).
 */
class SkyWorldHub(val world: SkyWorldCoordinator, private val onClose: () -> Unit) {
    /** The island whose card is shown (null: the square). */
    var selected: SkyIsland? by mutableStateOf(null)
        private set

    /** The game being played (null: the square). */
    var session: SkyGameSession? by mutableStateOf(null)
        private set
    var sheet: SkyWorldSheet? by mutableStateOf(null)
    private var started = false
    private var taps = 0

    val audio: GameAudio get() = world.audio
    val progress: SkyWorldProgress get() = world.progress
    val isPlaying: Boolean get() = session != null
    val outfit: List<SkyAccessory> get() = world.outfit(selected)
    val nextLevelAt: Int get() = SkyPlayerLevel.starsForNextLevel(progress.totalStars)
    val isMutedAtHome: Boolean get() = !world.homeSoundOn()

    val islands: List<IslandInfo>
        get() = SkyIsland.entries.map { info(it) }

    val selectedInfo: IslandInfo? get() = selected?.let { info(it) }

    private fun info(island: SkyIsland) = IslandInfo(
        island, progress.bestScore(island.game), island.badge in progress.badges, isPlayable = isPlayable(island.game),
    )

    private fun isPlayable(game: SkyGame): Boolean = game in PLAYABLE

    // Opening and closing

    /** The world opens: Pofuduk greets the player. */
    fun begin() {
        if (started) return
        started = true
        audio.prepareEffects()
        val first = !progress.hasSeenWelcome
        world.update { it.copy(hasSeenWelcome = true) }
        audio.say(if (first) SkyWorldTexts.welcome else SkyWorldTexts.welcomeBack)
    }

    fun close() {
        session = null
        world.shutDown()
        onClose()
    }

    /** The app goes to the background or the screen is covered: whatever is going on waits. */
    fun pauseForBackground() {
        audio.stopSpeaking()
        session?.pause()
    }

    // Islands

    /** From the list or a tap on an island: its card opens. */
    fun select(island: SkyIsland) {
        if (isPlaying) return
        selected = island
        world.update { it.copy(visited = it.visited + island) }
        audio.say(SkyWorldTexts.islandIntro(island))
    }

    /** What TalkBack reads for the caption on the square. On a newly chosen island it also names the game. */
    val captionAnnouncement: String?
        get() {
            if (audio.captionLines.isEmpty()) return null
            val words = audio.captionLines.joinToString(" ")
            val island = selected
            if (island == null || audio.captionLines != SkyWorldTexts.islandIntro(island)) return words
            return "${island.displayName}. ${island.game.title}. $words Oyna düğmesi aşağıda."
        }

    fun backToSquare() {
        selected = null
        audio.say(SkyWorldTexts.backToSquare)
    }

    fun tapPofuduk() {
        if (isPlaying || sheet != null) return
        taps += 1
        audio.say(listOf(SkyWorldTexts.praise[taps % SkyWorldTexts.praise.size]))
    }

    // Playing

    /** "Oyna" on the island card. */
    fun play() {
        val island = selected ?: return
        val game = island.game
        val next = makeSession(game)
        if (next == null) {
            audio.say(SkyWorldTexts.comingSoon(game))
            return
        }
        audio.stopSpeaking()
        audio.clearCaption()
        world.update { it.copy(lastPlayed = game) }
        session = next
    }

    /** Debug pictures only (see MainActivity): the storm valley with one of everything, standing still. */
    fun debugStormShowcase() {
        session = StormEscapeSession(world).also { it.freezeShowcase() }
    }

    /** The game's "Meydana dön": the island card is still there. */
    fun leaveGame() {
        val played = session?.wasStarted ?: false
        session = null
        audio.stopSpeaking()
        audio.clearCaption()
        if (played && selected != null) audio.say(SkyWorldTexts.afterGame)
    }

    /** A round of [game] from the player's chosen mode; null for a game that is not there yet. */
    private fun makeSession(game: SkyGame): SkyGameSession? = when (game) {
        SkyGame.STAR_CATCHER -> StarCatcherSession(world)
        SkyGame.STORM_ESCAPE -> StormEscapeSession(world)
        SkyGame.WATER_CYCLE -> WaterCycleSession(world)
        SkyGame.SNOWFLAKE_WORKSHOP -> SnowflakeSession(world)
        SkyGame.RAINBOW_RESCUE -> RainbowSession(world)
        else -> null
    }

    // Character, settings

    fun toggleAccessory(item: SkyAccessory) {
        world.update { current ->
            if (current.equippedAccessories[item.slot] == item) current.unequipping(item.slot) else current.equipping(item) ?: current
        }
    }

    fun selectDifficulty(difficulty: SkyDifficulty) = world.update { it.copy(difficulty = difficulty) }

    fun update(change: (SkyWorldProgress) -> SkyWorldProgress) {
        world.update(change)
        // Sound switched off while he is talking: he stops now, not only from the next line on.
        if (!progress.isSoundOn) audio.stopSpeaking()
    }

    val earnedBadges: Set<SkyBadge> get() = progress.badges

    private companion object {
        /** Games that can be played now. */
        val PLAYABLE = setOf(SkyGame.STAR_CATCHER, SkyGame.STORM_ESCAPE, SkyGame.WATER_CYCLE, SkyGame.SNOWFLAKE_WORKSHOP, SkyGame.RAINBOW_RESCUE)
    }
}
