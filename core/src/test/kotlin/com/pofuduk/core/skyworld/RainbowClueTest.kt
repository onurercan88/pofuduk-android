package com.pofuduk.core.skyworld

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The logic puzzle's clues: always exactly one answer, nothing to spare, said in good Turkish. */
class RainbowClueTest {
    @Test
    fun everyPuzzleHasExactlyOneAnswerAndNoSpareClue() {
        for (count in 3..5) {
            for (seed in 0L until 150L) {
                val random = SkyRandom(seed)
                val solution = random.shuffled(RainbowColor.entries).take(count)
                val clues = RainbowClueMaker.clues(solution, random)
                val fitting = RainbowClueMaker.orders(solution).filter { row -> clues.all { it.holds(row) } }
                assertEquals(listOf(solution), fitting, "$count items, seed $seed: ${clues.map { it.text }}")
                assertTrue(clues.size <= RainbowClueMaker.limit(count), "$count items, seed $seed: ${clues.map { it.text }}")
                assertTrue(clues.count { it.isEnd } <= 1)
                assertTrue(clues.count { it.isBeside } <= 1)
                for (clue in clues) {
                    val without = clues.filter { it != clue }
                    val still = RainbowClueMaker.orders(solution).filter { row -> without.all { it.holds(row) } }
                    assertTrue(still.size > 1, "spare: ${clue.text}")
                }
            }
        }
    }

    @Test
    fun theCluesAreSaidInWords() {
        assertEquals("Kırmızı en solda.", RainbowClue.First(RainbowColor.RED).text)
        assertEquals("Mor en sağda.", RainbowClue.Last(RainbowColor.VIOLET).text)
        assertEquals("Sarı, yeşilin hemen solunda.", RainbowClue.RightBefore(RainbowColor.YELLOW, RainbowColor.GREEN).text)
        assertEquals("Mor, mavinin solunda bir yerde.", RainbowClue.Before(RainbowColor.VIOLET, RainbowColor.BLUE).text)
        assertEquals("Turuncu ile lacivert yan yana değil.", RainbowClue.Apart(RainbowColor.ORANGE, RainbowColor.INDIGO).text)
    }

    @Test
    fun everyColourHasItsOwnNameAndShape() {
        assertEquals(7, RainbowColor.entries.map { it.displayName }.toSet().size)
        assertEquals(7, RainbowColor.entries.map { it.shapeName }.toSet().size)
        assertEquals(RainbowColor.RED, RainbowColor.entries.first(), "red is the outer band")
        assertEquals(RainbowColor.VIOLET, RainbowColor.entries.last())
    }
}
