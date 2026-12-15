package com.pofuduk.core.skyworld

import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.WeatherTheme
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/** The five badges, one per island. Earned only by finishing that island's game. */
@Serializable
enum class SkyBadge(val raw: String) {
    @SerialName("cloudStar") CLOUD_STAR("cloudStar"),
    @SerialName("sun") SUN("sun"),
    @SerialName("rainbow") RAINBOW("rainbow"),
    @SerialName("snowCrystal") SNOW_CRYSTAL("snowCrystal"),
    @SerialName("stormMaster") STORM_MASTER("stormMaster");

    val id: String get() = raw

    val displayName: String
        get() = when (this) {
            CLOUD_STAR -> "Bulut Yıldızı"
            SUN -> "Güneş Rozeti"
            RAINBOW -> "Gökkuşağı Rozeti"
            SNOW_CRYSTAL -> "Kar Kristali Rozeti"
            STORM_MASTER -> "Fırtına Ustası Rozeti"
        }

    val howToEarn: String
        get() = when (this) {
            CLOUD_STAR -> "Yağmur Ormanı'nda su döngüsünü tamamla."
            SUN -> "Güneş Adası'nda Yıldız Avcısı'nı bitir."
            RAINBOW -> "Gökkuşağı Adası'nda gökkuşağını tamamla."
            SNOW_CRYSTAL -> "Karlı Dağlar'da kar tanesi atölyesini bitir."
            STORM_MASTER -> "Fırtına Vadisi'nden güvenle çık."
        }

    /** The iOS SF Symbol of the badge; the Android app draws its own vector for it. */
    val symbolName: String
        get() = when (this) {
            CLOUD_STAR -> "cloud.fill"
            SUN -> "sun.max.fill"
            RAINBOW -> "rainbow"
            SNOW_CRYSTAL -> "snowflake"
            STORM_MASTER -> "bolt.fill"
        }
}

@Serializable
enum class SkyAccessorySlot(val raw: String) {
    @SerialName("face") FACE("face"),
    @SerialName("head") HEAD("head"),
    @SerialName("neck") NECK("neck"),
    @SerialName("body") BODY("body"),
    @SerialName("hand") HAND("hand"),
    @SerialName("back") BACK("back"),
    @SerialName("aura") AURA("aura"),
    @SerialName("trail") TRAIL("trail");

    val title: String
        get() = when (this) {
            FACE -> "Yüz"
            HEAD -> "Baş"
            NECK -> "Boyun"
            BODY -> "Gövde"
            HAND -> "El"
            BACK -> "Sırt"
            AURA -> "Koruma"
            TRAIL -> "Bulut izi"
        }

    companion object {
        fun fromRaw(raw: String): SkyAccessorySlot? = entries.firstOrNull { it.raw == raw }
    }
}

/** What is needed to own an accessory. Always something played, never something bought. */
sealed interface SkyUnlock {
    data class Badge(val badge: SkyBadge) : SkyUnlock
    data class Stars(val count: Int) : SkyUnlock
    data object AllBadges : SkyUnlock
}

/**
 * The collection. Pofuduk can wear what was earned (character screen); on an island he also wears that island's
 * outfit for free.
 */
@Serializable
enum class SkyAccessory(val raw: String) {
    @SerialName("sunglasses") SUNGLASSES("sunglasses"),
    @SerialName("rainCoat") RAIN_COAT("rainCoat"),
    @SerialName("scarf") SCARF("scarf"),
    @SerialName("beanie") BEANIE("beanie"),
    @SerialName("umbrella") UMBRELLA("umbrella"),
    @SerialName("stormShield") STORM_SHIELD("stormShield"),
    @SerialName("rainbowHat") RAINBOW_HAT("rainbowHat"),
    @SerialName("wings") WINGS("wings"),
    @SerialName("cloudTrail") CLOUD_TRAIL("cloudTrail");

    val id: String get() = raw

    val displayName: String
        get() = when (this) {
            SUNGLASSES -> "Güneş gözlüğü"
            RAIN_COAT -> "Yağmurluk"
            SCARF -> "Atkı"
            BEANIE -> "Bere"
            UMBRELLA -> "Şemsiye"
            STORM_SHIELD -> "Koruyucu kalkan"
            RAINBOW_HAT -> "Gökkuşağı şapkası"
            WINGS -> "Küçük kanatlar"
            CLOUD_TRAIL -> "Bulut izi"
        }

    val slot: SkyAccessorySlot
        get() = when (this) {
            SUNGLASSES -> SkyAccessorySlot.FACE
            RAIN_COAT -> SkyAccessorySlot.BODY
            SCARF -> SkyAccessorySlot.NECK
            BEANIE, RAINBOW_HAT -> SkyAccessorySlot.HEAD
            UMBRELLA -> SkyAccessorySlot.HAND
            STORM_SHIELD -> SkyAccessorySlot.AURA
            WINGS -> SkyAccessorySlot.BACK
            CLOUD_TRAIL -> SkyAccessorySlot.TRAIL
        }

    val unlock: SkyUnlock
        get() = when (this) {
            SUNGLASSES -> SkyUnlock.Badge(SkyBadge.SUN)
            RAIN_COAT -> SkyUnlock.Badge(SkyBadge.CLOUD_STAR)
            SCARF -> SkyUnlock.Badge(SkyBadge.SNOW_CRYSTAL)
            BEANIE -> SkyUnlock.Stars(30)
            UMBRELLA -> SkyUnlock.Badge(SkyBadge.STORM_MASTER)
            STORM_SHIELD -> SkyUnlock.Stars(50)
            RAINBOW_HAT -> SkyUnlock.Badge(SkyBadge.RAINBOW)
            WINGS -> SkyUnlock.AllBadges
            CLOUD_TRAIL -> SkyUnlock.Stars(100)
        }

    val howToEarn: String
        get() = when (val u = unlock) {
            is SkyUnlock.Badge -> "${u.badge.displayName} kazan."
            is SkyUnlock.Stars -> "Toplam ${u.count} yıldıza ulaş."
            SkyUnlock.AllBadges -> "Beş rozetin hepsini kazan."
        }

    internal fun isUnlockedBy(progress: SkyWorldProgress): Boolean = when (val u = unlock) {
        is SkyUnlock.Badge -> u.badge in progress.badges
        is SkyUnlock.Stars -> progress.totalStars >= u.count
        SkyUnlock.AllBadges -> progress.badges.size == SkyBadge.entries.size
    }

    companion object {
        fun fromRaw(raw: String): SkyAccessory? = entries.firstOrNull { it.raw == raw }
    }
}

/** What Pofuduk wears: what the player picked, with the island's outfit over it while he is on an island. */
object SkyOutfit {
    fun resolve(equipped: Map<SkyAccessorySlot, SkyAccessory>, island: SkyIsland?): List<SkyAccessory> {
        val bySlot = equipped.toMutableMap()
        if (island != null) {
            for (item in island.themedAccessories) bySlot[item.slot] = item
        }
        return SkyAccessorySlot.entries.mapNotNull { bySlot[it] }
    }

    /**
     * The worn items the flat (2D) Pofuduk still has to draw: what his weather look already shows is left out, and
     * nothing goes on his head where the little storm umbrella sits.
     */
    fun drawn(items: List<SkyAccessory>, appearance: CharacterAppearance): List<SkyAccessory> =
        items.filter { item ->
            when (item) {
                SkyAccessory.SUNGLASSES -> !appearance.wearsSunglasses
                SkyAccessory.SCARF -> appearance.theme != WeatherTheme.SNOWY && appearance.theme != WeatherTheme.WINDY
                SkyAccessory.UMBRELLA -> appearance.theme != WeatherTheme.RAINY && appearance.theme != WeatherTheme.STORMY
                SkyAccessory.BEANIE, SkyAccessory.RAINBOW_HAT -> appearance.theme != WeatherTheme.STORMY
                SkyAccessory.RAIN_COAT, SkyAccessory.STORM_SHIELD, SkyAccessory.WINGS, SkyAccessory.CLOUD_TRAIL -> true
            }
        }
}

/** The player's level follows the stars: 5·n·(n−1) stars for level n (10, 30, 60, 100, ...). */
object SkyPlayerLevel {
    fun level(forStars: Int): Int {
        var level = 1
        while (5 * (level + 1) * level <= forStars) level += 1
        return level
    }

    /** Stars needed for the level after the current one. */
    fun starsForNextLevel(afterStars: Int): Int {
        val next = level(afterStars) + 1
        return 5 * next * (next - 1)
    }
}

/** Declaration order is the order of worth (none < bronze < silver < gold); `raw` is the star count it pays. */
@Serializable
enum class SkyTier(val raw: Int) {
    @SerialName("none") NONE(0),
    @SerialName("bronze") BRONZE(1),
    @SerialName("silver") SILVER(2),
    @SerialName("gold") GOLD(3),
}

/** Counts a game reports about the round, for daily tasks. */
data class SkyGameMetrics(
    val starsCollected: Int = 0,
    val secondsSurvived: Int = 0,
    /** Puzzles solved in the round: snowflakes finished, water-cycle rounds finished, rainbow bands restored. */
    val puzzlesSolved: Int = 0,
)

/** What a finished round hands to the central reward system. Every game reports in this one shape. */
data class SkyGameResult(
    val game: SkyGame,
    val difficulty: SkyDifficulty,
    val score: Int,
    /** The game's goal was reached (not just played). */
    val completed: Boolean,
    val tier: SkyTier,
    val metrics: SkyGameMetrics = SkyGameMetrics(),
) {
    companion object {
        /** Same normalising as the iOS initialiser: no negative score, and a completed round is at least bronze. */
        fun of(
            game: SkyGame, difficulty: SkyDifficulty, score: Int, completed: Boolean, tier: SkyTier,
            metrics: SkyGameMetrics = SkyGameMetrics(),
        ): SkyGameResult = SkyGameResult(
            game = game, difficulty = difficulty, score = maxOf(0, score), completed = completed,
            tier = if (completed) maxOf(tier, SkyTier.BRONZE) else tier, metrics = metrics,
        )
    }
}

data class SkyRewardOutcome(
    val starsEarned: Int = 0,
    val isNewBest: Boolean = false,
    val newBadges: List<SkyBadge> = emptyList(),
    val newAccessories: List<SkyAccessory> = emptyList(),
    val completedTasks: List<SkyDailyTask> = emptyList(),
    val levelBefore: Int = 1,
    val levelAfter: Int = 1,
) {
    val leveledUp: Boolean get() = levelAfter > levelBefore
    val hasNews: Boolean get() = newBadges.isNotEmpty() || newAccessories.isNotEmpty() || leveledUp || completedTasks.isNotEmpty()
}

/** The progress after a round, with what the round changed. */
data class SkyRewardApplication(val progress: SkyWorldProgress, val outcome: SkyRewardOutcome)

/**
 * The one place where a finished round turns into stars, badges, accessories and task ticks. Nothing is random,
 * nothing is taken away, and nothing here depends on the difficulty chosen (an easy round earns the same).
 */
object SkyRewardEngine {
    const val FIRST_COMPLETION_BONUS = 2
    const val TASK_BONUS = 1

    fun apply(result: SkyGameResult, progress: SkyWorldProgress, day: String): SkyRewardApplication {
        val levelBefore = SkyPlayerLevel.level(progress.totalStars)
        var p = SkyDailyBoard.refresh(progress, day)
        val game = result.game

        // "New best" means the record the cards show: the best in any difficulty. Each difficulty keeps its own too.
        val isNewBest = result.score > p.bestScore(game)
        val key = p.bestKey(game, result.difficulty)
        val bestScores = if (result.score > (p.bestScores[key] ?: 0)) p.bestScores + (key to result.score) else p.bestScores
        val timesPlayed = p.timesPlayed + (game.raw to ((p.timesPlayed[game.raw] ?: 0) + 1))

        var stars = result.tier.raw
        var timesCompleted = p.timesCompleted
        var badges = p.badges
        val newBadges = mutableListOf<SkyBadge>()
        if (result.completed) {
            if ((p.timesCompleted[game.raw] ?: 0) == 0) stars += FIRST_COMPLETION_BONUS
            timesCompleted = p.timesCompleted + (game.raw to ((p.timesCompleted[game.raw] ?: 0) + 1))
            if (game.island.badge !in badges) {
                badges = badges + game.island.badge
                newBadges += game.island.badge
            }
        }

        var dailyDone = p.dailyDone
        val completedTasks = mutableListOf<SkyDailyTask>()
        for (task in SkyDailyTask.entries) {
            if (task !in dailyDone && task.isMet(result)) {
                dailyDone = dailyDone + task
                completedTasks += task
                stars += TASK_BONUS
            }
        }

        p = p.copy(
            lastPlayed = game,
            timesPlayed = timesPlayed,
            visited = p.visited + game.island,
            bestScores = bestScores,
            timesCompleted = timesCompleted,
            badges = badges,
            dailyDone = dailyDone,
            totalStars = p.totalStars + stars,
        )

        val newAccessories = mutableListOf<SkyAccessory>()
        var unlocked = p.unlockedAccessories
        for (item in SkyAccessory.entries) {
            if (item !in unlocked && item.isUnlockedBy(p)) {
                unlocked = unlocked + item
                newAccessories += item
            }
        }
        p = p.copy(unlockedAccessories = unlocked)

        return SkyRewardApplication(
            progress = p,
            outcome = SkyRewardOutcome(
                starsEarned = stars,
                isNewBest = isNewBest,
                newBadges = newBadges,
                newAccessories = newAccessories,
                completedTasks = completedTasks,
                levelBefore = levelBefore,
                levelAfter = SkyPlayerLevel.level(p.totalStars),
            ),
        )
    }
}

/**
 * The optional daily tasks. No streak, nothing is lost when one is skipped, and a task done earlier stays done only
 * for its own day.
 */
@Serializable
enum class SkyDailyTask(val raw: String) {
    @SerialName("collectStars") COLLECT_STARS("collectStars"),
    @SerialName("waterCycle") WATER_CYCLE("waterCycle"),
    @SerialName("snowflake") SNOWFLAKE("snowflake"),
    @SerialName("surviveStorm") SURVIVE_STORM("surviveStorm"),
    @SerialName("restoreRainbow") RESTORE_RAINBOW("restoreRainbow");

    val id: String get() = raw

    val title: String
        get() = when (this) {
            COLLECT_STARS -> "5 yıldız topla"
            WATER_CYCLE -> "Su döngüsü bulmacasını tamamla"
            SNOWFLAKE -> "Bir kar tanesi birleştir"
            SURVIVE_STORM -> "Fırtınadan 30 saniye kaç"
            RESTORE_RAINBOW -> "Gökkuşağının tüm renklerini tamamla"
        }

    val game: SkyGame
        get() = when (this) {
            COLLECT_STARS -> SkyGame.STAR_CATCHER
            WATER_CYCLE -> SkyGame.WATER_CYCLE
            SNOWFLAKE -> SkyGame.SNOWFLAKE_WORKSHOP
            SURVIVE_STORM -> SkyGame.STORM_ESCAPE
            RESTORE_RAINBOW -> SkyGame.RAINBOW_RESCUE
        }

    fun isMet(result: SkyGameResult): Boolean {
        // Both flying games report collected stars, and the star task's title names neither.
        if (this != COLLECT_STARS && result.game != game) return false
        return when (this) {
            COLLECT_STARS -> result.metrics.starsCollected >= 5
            WATER_CYCLE -> result.completed
            SNOWFLAKE -> result.metrics.puzzlesSolved >= 1
            SURVIVE_STORM -> result.metrics.secondsSurvived >= 30
            RESTORE_RAINBOW -> result.completed
        }
    }
}

object SkyDailyBoard {
    /** "2026-12-11" in the given time zone's own day. */
    fun dayKey(date: Instant, zone: ZoneId): String {
        val d = date.atZone(zone).toLocalDate()
        return "%04d-%02d-%02d".format(d.year, d.monthValue, d.dayOfMonth)
    }

    /** A new day starts with an empty board; nothing carries over (and nothing is counted). */
    fun refresh(progress: SkyWorldProgress, day: String): SkyWorldProgress =
        if (progress.dailyDay == day) progress else progress.copy(dailyDay = day, dailyDone = emptySet())
}
