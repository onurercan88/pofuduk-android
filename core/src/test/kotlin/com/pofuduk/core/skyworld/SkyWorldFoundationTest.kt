package com.pofuduk.core.skyworld

import com.pofuduk.core.speech.SentenceSegmenter
import com.pofuduk.core.store.InMemoryKeyValueStore
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkyWorldFoundationTest {
    // Islands

    @Test
    fun fiveIslandsEachWithItsOwnGameBadgeAndLook() {
        assertEquals(5, SkyIsland.entries.size)
        assertEquals(5, SkyIsland.entries.map { it.displayName }.toSet().size)
        assertEquals(5, SkyIsland.entries.map { it.game }.toSet().size)
        assertEquals(5, SkyIsland.entries.map { it.badge }.toSet().size)
        assertEquals(5, SkyIsland.entries.map { it.atmosphere }.toSet().size)
        for (island in SkyIsland.entries) {
            assertEquals(island, island.game.island)
            assertFalse(island.themedAccessories.isEmpty())
        }
        assertEquals(listOf(SkyAccessory.SUNGLASSES), SkyIsland.SUN.themedAccessories)
        assertEquals(listOf(SkyAccessory.SCARF, SkyAccessory.BEANIE), SkyIsland.SNOW.themedAccessories)
        assertEquals(listOf(SkyAccessory.UMBRELLA, SkyAccessory.STORM_SHIELD), SkyIsland.STORM.themedAccessories)
    }

    @Test
    fun everyIslandIsOpenFromTheStart() {
        // No lock anywhere: a fresh player owns no stars and can still play every game.
        assertEquals(0, SkyWorldProgress().totalStars)
        for (game in SkyGame.entries) assertFalse(game.title.isEmpty())
    }

    // Difficulty

    @Test
    fun difficultyModes() {
        assertEquals(SkyDifficulty.ADVENTURE, SkyDifficulty.DEFAULT)
        assertEquals(listOf("Rahat Keşif", "Macera", "Usta"), SkyDifficulty.entries.map { it.title })
        assertFalse(SkyDifficulty.EASY.hasTimePressure)
        assertNull(SkyDifficulty.EASY.lives)
        assertEquals(3, SkyDifficulty.ADVENTURE.lives)
        assertTrue(SkyDifficulty.EASY.explainsMistakes)
        assertFalse(SkyDifficulty.MASTER.offersHints)
        assertTrue(SkyDifficulty.EASY.speedFactor < SkyDifficulty.ADVENTURE.speedFactor)
        assertTrue(SkyDifficulty.ADVENTURE.speedFactor < SkyDifficulty.MASTER.speedFactor)
    }

    @Test
    fun lowQualityDrawsFewerEffectsAndLowPowerModeLowersAutomatic() {
        assertTrue(SkyGraphicsQuality.HIGH.effectDensity(false) > SkyGraphicsQuality.LOW.effectDensity(false))
        assertTrue(SkyGraphicsQuality.AUTOMATIC.effectDensity(true) < SkyGraphicsQuality.AUTOMATIC.effectDensity(false))
    }

    // Progress storage

    @Test
    fun progressSurvivesSavingAndLoading() {
        val kv = InMemoryKeyValueStore()
        val store = StoredSkyWorldProgressStore(kv)
        val progress = SkyWorldProgress(
            totalStars = 12, difficulty = SkyDifficulty.MASTER, isSoundOn = false,
            badges = setOf(SkyBadge.SUN), unlockedAccessories = setOf(SkyAccessory.SUNGLASSES),
            lastPlayed = SkyGame.STORM_ESCAPE,
        ).equipping(SkyAccessory.SUNGLASSES)!!
        store.save(progress)
        assertEquals(progress, StoredSkyWorldProgressStore(kv).load())
        store.erase()
        assertEquals(SkyWorldProgress(), store.load())
    }

    @Test
    fun unreadableOrOlderDataNeverBlocksTheWorld() {
        val kv = InMemoryKeyValueStore()
        kv.putString(StoredSkyWorldProgressStore.KEY, "not json")
        assertEquals(SkyWorldProgress(), StoredSkyWorldProgressStore(kv).load())
        // An older save with only two fields keeps them, everything else takes its default.
        kv.putString(StoredSkyWorldProgressStore.KEY, """{"totalStars":7,"difficulty":"easy"}""")
        val loaded = StoredSkyWorldProgressStore(kv).load()
        assertEquals(7, loaded.totalStars)
        assertEquals(SkyDifficulty.EASY, loaded.difficulty)
        assertTrue(loaded.isSoundOn)
    }

    @Test
    fun bestScoreIsPerDifficultyAndOverall() {
        val base = SkyWorldProgress()
        val progress = base.copy(
            bestScores = mapOf(
                base.bestKey(SkyGame.STORM_ESCAPE, SkyDifficulty.EASY) to 80,
                base.bestKey(SkyGame.STORM_ESCAPE, SkyDifficulty.MASTER) to 200,
            ),
        )
        assertEquals(80, progress.bestScore(SkyGame.STORM_ESCAPE, SkyDifficulty.EASY))
        assertEquals(0, progress.bestScore(SkyGame.STORM_ESCAPE, SkyDifficulty.ADVENTURE))
        assertEquals(200, progress.bestScore(SkyGame.STORM_ESCAPE))
    }

    // Rewards

    /** A player's progress that changes as rounds are applied (the Swift tests pass it `inout`). */
    private class Play(var progress: SkyWorldProgress = SkyWorldProgress()) {
        fun apply(result: SkyGameResult, day: String = "d"): SkyRewardOutcome {
            val applied = SkyRewardEngine.apply(result, progress, day)
            progress = applied.progress
            return applied.outcome
        }
    }

    private fun result(
        game: SkyGame,
        completed: Boolean = true,
        tier: SkyTier = SkyTier.BRONZE,
        score: Int = 100,
        difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE,
        metrics: SkyGameMetrics = SkyGameMetrics(),
    ) = SkyGameResult.of(game, difficulty, score, completed, tier, metrics)

    @Test
    fun finishingAGameGivesStarsTheIslandBadgeAndTheFirstFinishBonus() {
        val play = Play()
        val first = play.apply(result(SkyGame.STORM_ESCAPE, tier = SkyTier.GOLD, score = 300), "2026-12-11")
        assertEquals(3 + SkyRewardEngine.FIRST_COMPLETION_BONUS, first.starsEarned)
        assertEquals(listOf(SkyBadge.STORM_MASTER), first.newBadges)
        assertTrue(first.isNewBest)
        assertEquals(SkyGame.STORM_ESCAPE, play.progress.lastPlayed)
        val second = play.apply(result(SkyGame.STORM_ESCAPE, tier = SkyTier.SILVER, score = 150), "2026-12-11")
        assertEquals(2, second.starsEarned, "no bonus the second time")
        assertTrue(second.newBadges.isEmpty())
        assertFalse(second.isNewBest)
        assertEquals(300, play.progress.bestScore(SkyGame.STORM_ESCAPE, SkyDifficulty.ADVENTURE))
    }

    @Test
    fun aFailedRoundTakesNothingAway() {
        val play = Play()
        play.apply(result(SkyGame.STORM_ESCAPE, tier = SkyTier.GOLD))
        val before = play.progress
        val outcome = play.apply(result(SkyGame.STORM_ESCAPE, completed = false, tier = SkyTier.NONE, score = 10))
        assertEquals(0, outcome.starsEarned)
        assertEquals(before.totalStars, play.progress.totalStars)
        assertEquals(before.badges, play.progress.badges)
        assertEquals(before.unlockedAccessories, play.progress.unlockedAccessories)
    }

    @Test
    fun theSameRoundEarnsTheSameOnEveryDifficulty() {
        val a = Play().apply(result(SkyGame.RAINBOW_RESCUE, tier = SkyTier.SILVER, difficulty = SkyDifficulty.EASY))
        val b = Play().apply(result(SkyGame.RAINBOW_RESCUE, tier = SkyTier.SILVER, difficulty = SkyDifficulty.MASTER))
        assertEquals(a.starsEarned, b.starsEarned)
    }

    @Test
    fun accessoriesAreEarnedNeverBought() {
        val play = Play()
        val outcome = play.apply(result(SkyGame.STAR_CATCHER, tier = SkyTier.GOLD))
        assertEquals(listOf(SkyAccessory.SUNGLASSES), outcome.newAccessories)
        val worn = play.progress.equipping(SkyAccessory.SUNGLASSES)
        assertNotNull(worn)
        play.progress = worn
        assertNull(play.progress.equipping(SkyAccessory.WINGS), "not earned yet")
        for (game in SkyGame.entries) play.apply(result(game, tier = SkyTier.GOLD))
        assertTrue(SkyAccessory.WINGS in play.progress.unlockedAccessories, "all five badges")
        assertEquals(5, play.progress.badges.size)
        for (item in SkyAccessory.entries) assertFalse(item.howToEarn.isEmpty())
    }

    @Test
    fun onlyOwnedAccessoriesCountAsWorn() {
        var progress = SkyWorldProgress(equipped = mapOf(SkyAccessorySlot.FACE.raw to SkyAccessory.SUNGLASSES.raw))
        assertTrue(progress.equippedAccessories.isEmpty(), "a hand-edited save cannot wear what is not earned")
        progress = progress.copy(unlockedAccessories = setOf(SkyAccessory.SUNGLASSES))
        assertEquals(mapOf(SkyAccessorySlot.FACE to SkyAccessory.SUNGLASSES), progress.equippedAccessories)
    }

    @Test
    fun islandOutfitIsWornOverThePlayersChoiceOnlyForItsSlots() {
        val worn = SkyOutfit.resolve(
            mapOf(
                SkyAccessorySlot.FACE to SkyAccessory.SUNGLASSES,
                SkyAccessorySlot.NECK to SkyAccessory.SCARF,
                SkyAccessorySlot.HEAD to SkyAccessory.RAINBOW_HAT,
            ),
            SkyIsland.STORM,
        )
        assertTrue(SkyAccessory.UMBRELLA in worn && SkyAccessory.STORM_SHIELD in worn)
        assertTrue(SkyAccessory.SUNGLASSES in worn && SkyAccessory.SCARF in worn && SkyAccessory.RAINBOW_HAT in worn)
        val onSnow = SkyOutfit.resolve(mapOf(SkyAccessorySlot.HEAD to SkyAccessory.RAINBOW_HAT), SkyIsland.SNOW)
        assertTrue(SkyAccessory.BEANIE in onSnow && SkyAccessory.RAINBOW_HAT !in onSnow, "the island's hat wins its slot")
        assertEquals(emptyList(), SkyOutfit.resolve(emptyMap(), null))
    }

    @Test
    fun levelsFollowTheStars() {
        assertEquals(1, SkyPlayerLevel.level(0))
        assertEquals(1, SkyPlayerLevel.level(9))
        assertEquals(2, SkyPlayerLevel.level(10))
        assertEquals(3, SkyPlayerLevel.level(30))
        assertEquals(30, SkyPlayerLevel.starsForNextLevel(10))
    }

    // Daily tasks

    @Test
    fun dailyTasksAreOptionalHaveNoStreakAndResetEachDay() {
        val play = Play()
        val done = play.apply(
            result(SkyGame.STORM_ESCAPE, completed = false, tier = SkyTier.NONE, metrics = SkyGameMetrics(secondsSurvived = 31)),
            "2026-12-11",
        )
        assertEquals(listOf(SkyDailyTask.SURVIVE_STORM), done.completedTasks, "30 s counts even when the round was not won")
        assertEquals(SkyRewardEngine.TASK_BONUS, done.starsEarned)
        val again = play.apply(
            result(SkyGame.STORM_ESCAPE, completed = false, tier = SkyTier.NONE, metrics = SkyGameMetrics(secondsSurvived = 40)),
            "2026-12-11",
        )
        assertTrue(again.completedTasks.isEmpty(), "once a day")
        val stars = play.progress.totalStars
        play.progress = SkyDailyBoard.refresh(play.progress, "2026-12-12")
        assertTrue(play.progress.dailyDone.isEmpty())
        assertEquals(stars, play.progress.totalStars, "a new day takes nothing away")
    }

    @Test
    fun eachDailyTaskHasItsOwnCondition() {
        fun met(task: SkyDailyTask, r: SkyGameResult) = task.isMet(r)
        assertTrue(met(SkyDailyTask.COLLECT_STARS, result(SkyGame.STAR_CATCHER, completed = false, tier = SkyTier.NONE, metrics = SkyGameMetrics(starsCollected = 5))))
        assertFalse(met(SkyDailyTask.COLLECT_STARS, result(SkyGame.STAR_CATCHER, metrics = SkyGameMetrics(starsCollected = 4))))
        assertTrue(
            met(SkyDailyTask.COLLECT_STARS, result(SkyGame.STORM_ESCAPE, metrics = SkyGameMetrics(starsCollected = 9))),
            "stars collected in the storm count too",
        )
        assertTrue(met(SkyDailyTask.WATER_CYCLE, result(SkyGame.WATER_CYCLE)))
        assertFalse(met(SkyDailyTask.WATER_CYCLE, result(SkyGame.WATER_CYCLE, completed = false, tier = SkyTier.NONE)))
        assertTrue(met(SkyDailyTask.SNOWFLAKE, result(SkyGame.SNOWFLAKE_WORKSHOP, completed = false, tier = SkyTier.NONE, metrics = SkyGameMetrics(puzzlesSolved = 1))))
        assertTrue(met(SkyDailyTask.RESTORE_RAINBOW, result(SkyGame.RAINBOW_RESCUE)))
        assertEquals(5, SkyDailyTask.entries.size)
    }

    @Test
    fun dayKeyUsesTheCalendarsOwnDay() {
        val zone = ZoneId.of("Europe/Istanbul")
        val late = ZonedDateTime.of(2026, 12, 11, 23, 50, 0, 0, zone).toInstant()
        assertEquals("2026-12-11", SkyDailyBoard.dayKey(late, zone))
    }

    // Text tone

    @Test
    fun nothingPofudukSaysShamesOrOverclaims() {
        val banned = listOf("aptal", "salak", "beceriksiz", "yetersiz", "berbat", "rezil", "başarısız", "kaybettin")
        val overclaims = listOf("tamamen benzersiz", "hiçbir iki", "asla aynı", "kesinlikle")
        val spoken = SkyWorldTexts.allSpoken + SkyWorldTexts.stormInfoCards.map { it.title }
        assertTrue(spoken.size > 40)
        for (line in spoken) {
            val lower = line.lowercase()
            for (word in banned + overclaims) assertFalse(lower.contains(word), "\"$line\" contains $word")
            assertFalse(line.trim().isEmpty())
        }
    }

    @Test
    fun invitationMatchesTheSpecAndIsSplitIntoSentences() {
        assertEquals(
            "Hey! Sana göstermek istediğim çok güzel bir yer var. Benimle Gökyüzü Dünyası'nı keşfetmek ister misin?",
            SkyWorldTexts.invitation.joinToString(" "),
        )
        assertEquals(SkyWorldTexts.invitation, SkyWorldTexts.invitation.flatMap { SentenceSegmenter.split(it) })
        assertEquals("Hadi keşfedelim!", SkyWorldTexts.ACCEPT_BUTTON)
        assertEquals("Şimdi değil", SkyWorldTexts.DECLINE_BUTTON)
    }

    @Test
    fun stormTextsSayTheLightningIsMakeBelieve() {
        assertTrue(SkyWorldTexts.STORM_DISCLAIMER.contains("kurgusal"))
        assertTrue(SkyWorldTexts.STORM_DISCLAIMER.contains("uyarısı değildir"))
        assertEquals(5, SkyWorldTexts.stormInfoCards.size)
        assertEquals(SkyWorldTexts.stormInfoCards.last().id, SkyWorldTexts.stormFact(-1).id)
    }

    @Test
    fun roundClockNeverGivesGameTimeOutsidePlaying() {
        val clock = SkyRoundClock()
        assertEquals(0.0, clock.tick(5.0), "rules card")
        clock.start()
        assertEquals("3", clock.countdownLabel)
        assertEquals(0.0, clock.tick(0.85))
        assertEquals("2", clock.countdownLabel)
        clock.pause()
        assertEquals(0.0, clock.tick(10.0), "paused")
        clock.resume()
        assertEquals(SkyRoundStage.COUNTDOWN, clock.stage)
        assertEquals(0.05, clock.tick(2.2), 1e-9, "only what goes past the countdown is game time")
        assertEquals(SkyRoundStage.PLAYING, clock.stage)
        assertEquals(0.5, clock.tick(0.5))
        clock.pause()
        assertEquals(0.0, clock.tick(3.0))
        clock.resume()
        assertEquals(SkyRoundStage.PLAYING, clock.stage)
        clock.finish()
        assertEquals(0.0, clock.tick(1.0))
    }
}
