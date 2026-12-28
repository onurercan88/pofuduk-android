package com.pofuduk.app.skyworld

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pofuduk.core.skyworld.PofudukAnimation
import com.pofuduk.core.skyworld.PofudukClipPlayer
import com.pofuduk.core.skyworld.PofudukPose
import com.pofuduk.core.skyworld.SkyAccessory
import com.pofuduk.core.skyworld.SkyBadge
import com.pofuduk.core.skyworld.SkyDifficulty
import com.pofuduk.core.skyworld.SkyFlight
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

    /** The square's clock in seconds; it stands still while a game covers the square. Read while drawing only. */
    var squareTime by mutableDoubleStateOf(0.0)
        private set
    private val clips = PofudukClipPlayer()

    /** Set by the screen from the system's "remove animations" (together with the player's own switch). */
    var systemReducesMotion = false
    val reducesMotion: Boolean get() = systemReducesMotion || progress.reducesCameraMotion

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

    /** The world opens: Pofuduk is excited and greets the player. */
    fun begin() {
        if (started) return
        started = true
        audio.prepareEffects()
        val first = !progress.hasSeenWelcome
        world.update { it.copy(hasSeenWelcome = true) }
        clips.play(PofudukAnimation.EXCITED, 2.4, squareTime)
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

    // Pofuduk in the square

    /** One frame of [seconds] on the square. */
    fun tick(seconds: Double) {
        squareTime += seconds
        clips.update(squareTime)
    }

    /** What he does right now; calmer when the player asked for less movement. Read while drawing. */
    fun pose(): PofudukPose = clips.pose(squareTime, if (reducesMotion) 0.35 else 1.0)

    /** The voice started or finished: his mouth moves meanwhile. */
    fun voiceChanged(speaking: Boolean) =
        clips.rest(if (speaking) PofudukAnimation.TALKING else PofudukAnimation.IDLE, squareTime)

    /** He flies to a chosen island (null: home to the square) and is glad to be there. */
    private fun fly(to: SkyIsland?) {
        if (to == selected) return
        val seconds = SkyFlight.duration(reducesMotion)
        when {
            seconds > 0 -> clips.play(PofudukAnimation.FLYING, seconds, PofudukAnimation.HAPPY, 1.2, squareTime)
            // With reduced motion he is simply there.
            to != null -> clips.play(PofudukAnimation.HAPPY, 1.6, squareTime)
        }
    }

    // Islands

    /** From the list or a tap on an island: its card opens. */
    fun select(island: SkyIsland) {
        if (isPlaying) return
        fly(island)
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
        fly(null)
        selected = null
        audio.say(SkyWorldTexts.backToSquare)
    }

    fun tapPofuduk() {
        if (isPlaying || sheet != null) return
        clips.play(TAP_CLIPS[taps % TAP_CLIPS.size], 1.8, squareTime)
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
        val won = session?.wasCompleted
        val played = session?.wasStarted ?: false
        session = null
        audio.stopSpeaking()
        audio.clearCaption()
        if (selected == null) return
        // How the round went still shows on him when the square comes back.
        when (won) {
            true -> clips.play(PofudukAnimation.VICTORY, 2.6, PofudukAnimation.DANCING, 1.8, squareTime)
            false -> clips.play(PofudukAnimation.SAD, 1.8, PofudukAnimation.HAPPY, 1.8, squareTime)
            null -> Unit
        }
        if (played) audio.say(SkyWorldTexts.afterGame)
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
        /** Each tap on him shows something else. */
        val TAP_CLIPS = listOf(PofudukAnimation.HAPPY, PofudukAnimation.JUMPING, PofudukAnimation.DANCING, PofudukAnimation.SURPRISED)

        /** Games that can be played now. */
        val PLAYABLE = setOf(SkyGame.STAR_CATCHER, SkyGame.STORM_ESCAPE, SkyGame.WATER_CYCLE, SkyGame.SNOWFLAKE_WORKSHOP, SkyGame.RAINBOW_RESCUE)
    }
}
