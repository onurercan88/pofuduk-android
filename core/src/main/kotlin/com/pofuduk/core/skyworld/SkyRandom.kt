package com.pofuduk.core.skyworld

import kotlin.random.Random

/**
 * The random source of the Sky World planners. A seed makes a whole round repeatable (the tests rely on it); without
 * one every round is different. The numbers differ from the iOS generator, the rules and fairness do not.
 */
class SkyRandom(seed: Long? = null) {
    private val random: Random = if (seed != null) Random(seed) else Random(Random.Default.nextLong())

    /** A number in `low..high` (an empty range gives `low`). */
    fun uniform(low: Double, high: Double): Double =
        if (high <= low) low else low + random.nextDouble() * (high - low)

    /** An integer in `range` (both ends included). */
    fun int(range: IntRange): Int = random.nextInt(range.first, range.last + 1)

    fun bool(probability: Double = 0.5): Boolean = random.nextDouble() < probability

    fun nextLong(): Long = random.nextLong()

    /** The Fisher-Yates shuffle of `items`. */
    fun <T> shuffled(items: List<T>): List<T> = items.shuffled(random)

    fun <T> pick(items: List<T>): T = items[random.nextInt(items.size)]
}
