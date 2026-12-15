package com.pofuduk.core.skyworld

/**
 * Usta's high score goal, one for each game. Nothing hangs on it (stars, badges and accessories are earned the same way
 * in every mode); it is the extra thing to aim for.
 */
object SkyScoreGoal {
    /** What the chosen difficulty asks for; only Usta has a goal. */
    fun goal(game: SkyGame, difficulty: SkyDifficulty): Int? =
        if (difficulty == SkyDifficulty.MASTER) master(game) else null

    fun isReached(result: SkyGameResult): Boolean =
        goal(result.game, result.difficulty)?.let { result.score >= it } ?: false

    /**
     * The arcade goals ask for roughly two thirds of what an Usta round can give. The puzzle goals are a clean round
     * with at most one answer that needed a second try.
     */
    fun master(game: SkyGame): Int = when (game) {
        SkyGame.STAR_CATCHER -> 600
        SkyGame.STORM_ESCAPE -> 230
        SkyGame.WATER_CYCLE -> bestPuzzleScore(SkyGame.WATER_CYCLE) - ALLOWANCE
        SkyGame.SNOWFLAKE_WORKSHOP -> bestPuzzleScore(SkyGame.SNOWFLAKE_WORKSHOP) - ALLOWANCE
        SkyGame.RAINBOW_RESCUE -> bestPuzzleScore(SkyGame.RAINBOW_RESCUE) - ALLOWANCE
    }

    /** The flawless bonus and one answer's second try. */
    internal const val ALLOWANCE = 150

    /** The score of a puzzle round without a single mistake (0 for the two arcade games). */
    internal fun bestPuzzleScore(game: SkyGame): Int = when (game) {
        SkyGame.WATER_CYCLE ->
            WaterStage.entries.size * WaterCycleEngine.FIRST_TRY_POINTS +
                WaterStage.entries.sumOf { it.action.required } * WaterCycleEngine.MOVE_POINTS +
                WaterStep.entries.size * WaterCycleEngine.ORDER_POINTS +
                WaterCycleEngine.FLAWLESS_BONUS
        SkyGame.SNOWFLAKE_WORKSHOP -> SnowPuzzle.entries.size * SnowflakeEngine.FIRST_TRY_POINTS + SnowflakeEngine.FLAWLESS_BONUS
        SkyGame.RAINBOW_RESCUE -> RainbowStage.entries.size * RainbowEngine.FIRST_TRY_POINTS + RainbowEngine.FLAWLESS_BONUS
        SkyGame.STAR_CATCHER, SkyGame.STORM_ESCAPE -> 0
    }
}
