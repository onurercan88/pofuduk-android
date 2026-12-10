package com.pofuduk.core.minigame

/** How many lanes the sky has. */
const val WEATHER_ADVENTURE_LANES = 3

enum class WeatherAdventureLevel { EASY, MEDIUM, HARD }

/** How hard the game is at one moment. */
data class WeatherAdventureDifficulty(
    /** Fall speed of an average object, field heights per second. */
    val fallSpeed: Double,
    /** Wanted time between two rows of obstacles. */
    val rowInterval: Double,
    /** Chance that a row blocks two lanes instead of one. */
    val doubleLaneChance: Double,
    /** Time between wind gusts; null = no wind. */
    val windInterval: Double?,
    /** Relative frequency of the obstacles. */
    val lightning: Double,
    val hail: Double,
    val stormCloud: Double,
    val ice: Double,
) {
    internal fun blended(other: WeatherAdventureDifficulty, progress: Double): WeatherAdventureDifficulty {
        fun mix(a: Double, b: Double) = a + (b - a) * progress
        return copy(
            fallSpeed = mix(fallSpeed, other.fallSpeed),
            rowInterval = mix(rowInterval, other.rowInterval),
            doubleLaneChance = mix(doubleLaneChance, other.doubleLaneChance),
        )
    }
}

/** One third of a game. Values move evenly from [start] to [end] inside it. */
data class WeatherAdventurePhase(
    val level: WeatherAdventureLevel,
    /** Share of the game's duration at which the phase begins (0 ... 1). */
    val from: Double,
    val start: WeatherAdventureDifficulty,
    val end: WeatherAdventureDifficulty,
) {
    companion object {
        val standard = listOf(
            WeatherAdventurePhase(
                WeatherAdventureLevel.EASY, 0.0,
                start = WeatherAdventureDifficulty(0.34, 1.75, 0.0, null, 0.18, 0.42, 0.40, 0.0),
                end = WeatherAdventureDifficulty(0.40, 1.50, 0.12, null, 0.18, 0.42, 0.40, 0.0),
            ),
            WeatherAdventurePhase(
                WeatherAdventureLevel.MEDIUM, 1.0 / 3,
                start = WeatherAdventureDifficulty(0.45, 1.35, 0.28, 8.0, 0.22, 0.34, 0.24, 0.20),
                end = WeatherAdventureDifficulty(0.52, 1.15, 0.40, 8.0, 0.22, 0.34, 0.24, 0.20),
            ),
            WeatherAdventurePhase(
                WeatherAdventureLevel.HARD, 2.0 / 3,
                start = WeatherAdventureDifficulty(0.60, 1.00, 0.50, 6.5, 0.26, 0.30, 0.20, 0.24),
                end = WeatherAdventureDifficulty(0.68, 0.85, 0.65, 6.5, 0.26, 0.30, 0.20, 0.24),
            ),
        )
    }
}

/**
 * "Pofuduk'un Hava Macerası": every number the game is played with (the iOS `WeatherAdventureConfiguration`). Times are
 * seconds, vertical distances are fractions of the field's height (0 = top), widths and object sizes are lane widths.
 */
data class WeatherAdventureConfiguration(
    val duration: Double = 45.0,
    val maxLives: Int = 3,
    /** After a collision nothing else can take a life for this long. */
    val invulnerability: Double = 1.2,
    val starPoints: Int = 10,
    val sunPoints: Int = 25,
    val pointsPerSecond: Int = 5,
    /** Time to slide from one lane to the next. */
    val laneChangeDuration: Double = 0.12,
    /** The same behind a finger, which has to feel attached. */
    val dragFollowDuration: Double = 0.04,
    /** How far Pofuduk goes for the finger's way: a little more than 1, so a thumb reaches both edges. */
    val dragSensitivity: Double = 1.25,
    /** Fairness: after one row of obstacles has passed, this much time to react stays before the next. */
    val reactionTime: Double = 0.4,
    val countdownStepDuration: Double = 0.8,
    val goDuration: Double = 0.6,
    /** Where Pofuduk flies. */
    val playerLine: Double = 0.83,
    /** Where falling things appear, just above the field. */
    val spawnLine: Double = -0.12,
    val firstArrival: Double = 3.0,
    val lightningWarning: Double = 1.1,
    val lightningStrike: Double = 0.3,
    val windWarning: Double = 0.9,
    val rowRewardChance: Double = 0.55,
    val betweenRewardChance: Double = 0.45,
    /** Share of the rewards that are suns (the rest are stars). */
    val sunShare: Double = 0.2,
    val shieldEarliest: Double = 8.0,
    val shieldMinimumInterval: Double = 14.0,
    val shieldChance: Double = 0.12,
    val phases: List<WeatherAdventurePhase> = WeatherAdventurePhase.standard,
) {
    fun level(time: Double): WeatherAdventureLevel = phaseAt(time).first.level

    fun difficulty(time: Double): WeatherAdventureDifficulty {
        val (phase, progress) = phaseAt(time)
        return phase.start.blended(phase.end, progress)
    }

    private fun phaseAt(time: Double): Pair<WeatherAdventurePhase, Double> {
        require(phases.isNotEmpty()) { "a game needs a difficulty" }
        val share = if (duration > 0) (time / duration).coerceIn(0.0, 1.0) else 0.0
        val index = phases.indexOfLast { share >= it.from - 1e-9 }.coerceAtLeast(0)
        val phase = phases[index]
        val end = phases.getOrNull(index + 1)?.from ?: 1.0
        val progress = if (end > phase.from) ((share - phase.from) / (end - phase.from)).coerceIn(0.0, 1.0) else 0.0
        return phase to progress
    }
}
