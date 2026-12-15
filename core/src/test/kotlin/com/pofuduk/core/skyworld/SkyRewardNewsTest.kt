package com.pofuduk.core.skyworld

import com.pofuduk.core.model.CharacterAppearance
import com.pofuduk.core.model.CharacterMood
import com.pofuduk.core.model.WeatherTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Pofuduk says about new rewards, the record the cards show and Usta's score goals. */
class SkyRewardNewsTest {
    private fun result(game: SkyGame, score: Int, difficulty: SkyDifficulty = SkyDifficulty.ADVENTURE) =
        SkyGameResult.of(game, difficulty, score, completed = true, tier = SkyTier.GOLD)

    private class Play(var progress: SkyWorldProgress = SkyWorldProgress()) {
        fun apply(result: SkyGameResult, day: String = "d"): SkyRewardOutcome {
            val applied = SkyRewardEngine.apply(result, progress, day)
            progress = applied.progress
            return applied.outcome
        }
    }

    @Test
    fun newThingsAreSaidAndNothingIsSaidWithoutThem() {
        val play = Play()
        val first = result(SkyGame.STAR_CATCHER, 100)
        val outcome = play.apply(first)
        val lines = SkyWorldTexts.rewardNews(outcome, first)
        assertTrue(SkyWorldTexts.newBadge(SkyBadge.SUN)[0] in lines)
        assertTrue(SkyWorldTexts.newAccessory(SkyAccessory.SUNGLASSES)[0] in lines)
        val again = play.apply(result(SkyGame.STAR_CATCHER, 50))
        assertFalse(again.leveledUp)
        assertTrue(SkyWorldTexts.rewardNews(again, result(SkyGame.STAR_CATCHER, 50)).isEmpty())
    }

    @Test
    fun severalAccessoriesShareOneWardrobeSentenceAndALevelIsNamed() {
        val outcome = SkyRewardOutcome(
            newAccessories = listOf(SkyAccessory.SUNGLASSES, SkyAccessory.BEANIE), levelBefore = 1, levelAfter = 2,
        )
        assertEquals(
            listOf(
                SkyWorldTexts.newAccessory(SkyAccessory.SUNGLASSES)[0], SkyWorldTexts.newAccessory(SkyAccessory.BEANIE)[0],
                SkyWorldTexts.newAccessory(SkyAccessory.BEANIE)[1],
            ) + SkyWorldTexts.levelUp(2),
            SkyWorldTexts.rewardNews(outcome, result(SkyGame.STAR_CATCHER, 1)),
        )
    }

    @Test
    fun aNewBestMeansTheRecordTheCardsShow() {
        val play = Play()
        play.apply(result(SkyGame.STORM_ESCAPE, 500, SkyDifficulty.MASTER))
        val easier = play.apply(result(SkyGame.STORM_ESCAPE, 100, SkyDifficulty.EASY))
        assertFalse(easier.isNewBest, "500 is still the record on the island card")
        assertEquals(100, play.progress.bestScore(SkyGame.STORM_ESCAPE, SkyDifficulty.EASY), "kept for its own difficulty too")
        val better = play.apply(result(SkyGame.STORM_ESCAPE, 510, SkyDifficulty.EASY))
        assertTrue(better.isNewBest)
    }

    @Test
    fun theFlatPofudukDoesNotWearTwiceWhatHisWeatherLookShows() {
        val all = SkyAccessory.entries.toList()

        fun drawn(theme: WeatherTheme): Set<SkyAccessory> =
            SkyOutfit.drawn(all, CharacterAppearance(mood = CharacterMood.HAPPY, theme = theme)).toSet()
        assertEquals(all.toSet(), drawn(WeatherTheme.CLOUDY))
        assertEquals(all.toSet() - SkyAccessory.SUNGLASSES, drawn(WeatherTheme.SUNNY))
        assertEquals(all.toSet() - SkyAccessory.SCARF, drawn(WeatherTheme.SNOWY))
        assertEquals(all.toSet() - SkyAccessory.UMBRELLA, drawn(WeatherTheme.RAINY))
        assertEquals(all.toSet() - setOf(SkyAccessory.UMBRELLA, SkyAccessory.BEANIE, SkyAccessory.RAINBOW_HAT), drawn(WeatherTheme.STORMY))
    }

    @Test
    fun onlyUstaHasAScoreGoal() {
        for (game in SkyGame.entries) {
            assertNull(SkyScoreGoal.goal(game, SkyDifficulty.EASY))
            assertNull(SkyScoreGoal.goal(game, SkyDifficulty.ADVENTURE))
            val goal = SkyScoreGoal.master(game)
            assertTrue(goal > 0)
            assertTrue(SkyScoreGoal.isReached(result(game, goal, SkyDifficulty.MASTER)))
            assertFalse(SkyScoreGoal.isReached(result(game, goal - 1, SkyDifficulty.MASTER)))
            assertFalse(SkyScoreGoal.isReached(result(game, goal + 1000)))
            val lines = SkyWorldTexts.rewardNews(SkyRewardOutcome(), result(game, goal, SkyDifficulty.MASTER))
            assertEquals(listOf(SkyWorldTexts.GOAL_REACHED_LINE), lines)
        }
    }

    @Test
    fun thePuzzleGoalsAllowOneSecondTryButNotTwo() {
        for (game in listOf(SkyGame.WATER_CYCLE, SkyGame.SNOWFLAKE_WORKSHOP, SkyGame.RAINBOW_RESCUE)) {
            val perfect = SkyScoreGoal.bestPuzzleScore(game)
            val oneSecondTry = perfect - SnowflakeEngine.FLAWLESS_BONUS - (SnowflakeEngine.FIRST_TRY_POINTS - SnowflakeEngine.LATER_TRY_POINTS)
            assertEquals(oneSecondTry, SkyScoreGoal.master(game))
            assertTrue(SkyScoreGoal.master(game) > oneSecondTry - SnowflakeEngine.LATER_TRY_POINTS)
        }
    }

    @Test
    fun theArcadeGoalsCanBeReachedInAnUstaRound() {
        var starShort = 0
        var stormShort = 0
        for (seed in 1L..300L) {
            val stars = StarCatcherPlanner.make(StarCatcherTuning.make(SkyDifficulty.MASTER), seed)
            val starBest = 50 + stars.pickups.sumOf {
                when (it.kind) {
                    StarPickupKind.STAR -> 10
                    StarPickupKind.SUN -> 25
                    else -> 20
                }.toInt()
            }
            if (starBest < SkyScoreGoal.master(SkyGame.STAR_CATCHER)) starShort += 1
            val tuning = StormEscapeTuning.make(SkyDifficulty.MASTER)
            val storm = StormEscapePlanner.make(tuning, seed)
            val stormBest = 50 + tuning.duration.toInt() * 2 + storm.pickups.sumOf {
                when (it.kind) {
                    StormPickupKind.STAR -> 10
                    StormPickupKind.SUN -> 25
                    else -> 0
                }.toInt()
            }
            if (stormBest < SkyScoreGoal.master(SkyGame.STORM_ESCAPE)) stormShort += 1
        }
        assertEquals(0, starShort)
        assertTrue(stormShort <= 3, "almost every round offers enough ($stormShort short)")
    }
}
