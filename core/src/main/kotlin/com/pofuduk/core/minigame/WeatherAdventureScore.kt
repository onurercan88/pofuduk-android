package com.pofuduk.core.minigame

import com.pofuduk.core.store.KeyValueStore

/** The points of one game. Counts only ever go up, so a score can't be negative or run backwards. */
class WeatherAdventureScore(configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration()) {
    private val starPoints = maxOf(0, configuration.starPoints)
    private val sunPoints = maxOf(0, configuration.sunPoints)
    private val pointsPerSecond = maxOf(0, configuration.pointsPerSecond)

    var stars = 0
        private set
    var suns = 0
        private set
    var survivedSeconds = 0
        private set

    val total: Int get() = stars * starPoints + suns * sunPoints + survivedSeconds * pointsPerSecond

    /** Returns the points just won (0 for anything that isn't a reward). */
    fun collect(kind: WeatherAdventureKind): Int = when (kind) {
        WeatherAdventureKind.STAR -> {
            stars++
            starPoints
        }
        WeatherAdventureKind.SUN -> {
            suns++
            sunPoints
        }
        else -> 0
    }

    /** Whole seconds survived so far; a smaller value is ignored. */
    fun survive(seconds: Int) {
        if (seconds > survivedSeconds) survivedSeconds = seconds
    }
}

/** The end of a game, as the result screen shows it. */
data class WeatherAdventureResult(
    val outcome: WeatherAdventureOutcome,
    val score: Int,
    val stars: Int,
    val suns: Int,
    val livesLeft: Int,
    val livesLost: Int,
    val shieldsUsed: Int,
    val survivedSeconds: Int,
    val bestScore: Int = 0,
    val isNewRecord: Boolean = false,
)

/** The best score stays on the device. */
interface WeatherAdventureScoreStore {
    fun bestScore(): Int
    fun save(bestScore: Int)
    fun clear()
}

class KeyValueWeatherAdventureScoreStore(private val store: KeyValueStore) : WeatherAdventureScoreStore {
    override fun bestScore(): Int = maxOf(0, store.getString(KEY)?.toIntOrNull() ?: 0)
    override fun save(bestScore: Int) = store.putString(KEY, maxOf(0, bestScore).toString())
    override fun clear() = store.remove(KEY)

    private companion object {
        const val KEY = "pofuduk.adventureBestScore"
    }
}

class WeatherAdventureScoreManager(private val store: WeatherAdventureScoreStore) {
    val bestScore: Int get() = store.bestScore()

    /** Stores the score if it beats the best one and fills in the record fields of the result. */
    fun record(result: WeatherAdventureResult): WeatherAdventureResult {
        val previous = store.bestScore()
        if (result.score > previous) store.save(result.score)
        return result.copy(bestScore = maxOf(previous, result.score), isNewRecord = result.score > previous)
    }
}
