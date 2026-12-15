package com.pofuduk.core.skyworld

import java.util.Locale
import kotlin.math.abs

/**
 * The seven colours in the order of the main rainbow, outermost first. Each has a shape too, so nothing is ever told by
 * colour alone.
 */
enum class RainbowColor {
    RED, ORANGE, YELLOW, GREEN, BLUE, INDIGO, VIOLET;

    val id: Int get() = ordinal

    val displayName: String
        get() = when (this) {
            RED -> "kırmızı"
            ORANGE -> "turuncu"
            YELLOW -> "sarı"
            GREEN -> "yeşil"
            BLUE -> "mavi"
            INDIGO -> "lacivert"
            VIOLET -> "mor"
        }

    /** The name at the start of a sentence. */
    val title: String
        get() = displayName.take(1).uppercase(TURKISH) + displayName.drop(1)

    /** "… of the yellow one": "sarının". */
    val genitive: String
        get() = when (this) {
            RED -> "kırmızının"
            ORANGE -> "turuncunun"
            YELLOW -> "sarının"
            GREEN -> "yeşilin"
            BLUE -> "mavinin"
            INDIGO -> "lacivertin"
            VIOLET -> "morun"
        }

    /** "after the yellow one": "sarıdan". */
    val ablative: String
        get() = when (this) {
            RED -> "kırmızıdan"
            ORANGE -> "turuncudan"
            YELLOW -> "sarıdan"
            GREEN -> "yeşilden"
            BLUE -> "maviden"
            INDIGO -> "lacivertten"
            VIOLET -> "mordan"
        }

    val shapeName: String
        get() = when (this) {
            RED -> "kalp"
            ORANGE -> "üçgen"
            YELLOW -> "yıldız"
            GREEN -> "yaprak"
            BLUE -> "damla"
            INDIGO -> "ay"
            VIOLET -> "elmas"
        }

    private companion object {
        val TURKISH: Locale = Locale.forLanguageTag("tr-TR")
    }
}

/** One clue about crystals standing in a row, left to right. */
sealed interface RainbowClue {
    data class First(val a: RainbowColor) : RainbowClue
    data class Last(val a: RainbowColor) : RainbowClue
    data class RightBefore(val a: RainbowColor, val b: RainbowColor) : RainbowClue
    data class Before(val a: RainbowColor, val b: RainbowColor) : RainbowClue
    data class Apart(val a: RainbowColor, val b: RainbowColor) : RainbowClue

    fun holds(row: List<RainbowColor>): Boolean = when (this) {
        is First -> row.firstOrNull() == a
        is Last -> row.lastOrNull() == a
        is RightBefore -> positions(row, a, b)?.let { (x, y) -> y == x + 1 } ?: false
        is Before -> positions(row, a, b)?.let { (x, y) -> x < y } ?: false
        is Apart -> positions(row, a, b)?.let { (x, y) -> abs(x - y) > 1 } ?: false
    }

    /** The colours it speaks of, in the order it names them. */
    val colors: List<RainbowColor>
        get() = when (this) {
            is First -> listOf(a)
            is Last -> listOf(a)
            is RightBefore -> listOf(a, b)
            is Before -> listOf(a, b)
            is Apart -> listOf(a, b)
        }

    val text: String
        get() = when (this) {
            is First -> "${a.title} en solda."
            is Last -> "${a.title} en sağda."
            is RightBefore -> "${a.title}, ${b.genitive} hemen solunda."
            is Before -> "${a.title}, ${b.genitive} solunda bir yerde."
            is Apart -> "${a.title} ile ${b.displayName} yan yana değil."
        }

    val isEnd: Boolean get() = this is First || this is Last
    val isBeside: Boolean get() = this is RightBefore
}

private fun positions(row: List<RainbowColor>, a: RainbowColor, b: RainbowColor): Pair<Int, Int>? {
    val x = row.indexOf(a)
    val y = row.indexOf(b)
    return if (x < 0 || y < 0) null else x to y
}

object RainbowClueMaker {
    /** The most clues a row of this length may have, so they can all be read at a glance. */
    fun limit(count: Int): Int = if (count <= 3) 2 else count

    /** Every order of the colours. */
    fun orders(colors: List<RainbowColor>): List<List<RainbowColor>> {
        if (colors.size <= 1) return listOf(colors)
        return colors.indices.flatMap { index ->
            val rest = colors.toMutableList()
            val head = rest.removeAt(index)
            orders(rest).map { listOf(head) + it }
        }
    }

    /**
     * Clues that are true of `solution`, fit no other order of the same colours, and have none to spare. At most one is
     * about an end and at most one says "right beside", so the row is worked out and not read off. Three crystals (for
     * the youngest) always get one of each.
     */
    fun clues(solution: List<RainbowColor>, random: SkyRandom): List<RainbowClue> {
        if (solution.size == 3) {
            return if (random.bool()) {
                listOf(RainbowClue.First(solution[0]), RainbowClue.RightBefore(solution[1], solution[2]))
            } else {
                listOf(RainbowClue.Last(solution[2]), RainbowClue.RightBefore(solution[0], solution[1]))
            }
        }
        val all = orders(solution)
        val candidates = mutableListOf<RainbowClue>()
        if (solution.isNotEmpty()) {
            candidates += RainbowClue.First(solution.first())
            candidates += RainbowClue.Last(solution.last())
        }
        for (i in solution.indices) {
            for (j in solution.indices) {
                if (j <= i) continue
                candidates += RainbowClue.Before(solution[i], solution[j])
                candidates += if (j == i + 1) RainbowClue.RightBefore(solution[i], solution[j]) else RainbowClue.Apart(solution[i], solution[j])
            }
        }
        fun fits(clues: List<RainbowClue>): Int = all.count { row -> clues.all { it.holds(row) } }

        var best: List<RainbowClue>? = null
        // Several tries; the shortest list wins.
        repeat(40) {
            var chosen = listOf<RainbowClue>()
            var left = all.size
            for (clue in random.shuffled(candidates)) {
                if (left <= 1) continue
                if (clue.isEnd && chosen.any { it.isEnd }) continue
                if (clue.isBeside && chosen.any { it.isBeside }) continue
                val after = fits(chosen + clue)
                if (after < left) {
                    chosen = chosen + clue
                    left = after
                }
            }
            for (clue in chosen.toList()) {
                val without = chosen.filter { it != clue }
                if (fits(without) == 1) chosen = without
            }
            if (chosen.size <= limit(solution.size) && chosen.size < (best?.size ?: Int.MAX_VALUE)) best = chosen
        }
        // A chain of "somewhere to the left of" always pins the row, should no try be short enough.
        return best ?: solution.indices.toList().dropLast(1).map { RainbowClue.Before(solution[it], solution[it + 1]) }
    }
}
