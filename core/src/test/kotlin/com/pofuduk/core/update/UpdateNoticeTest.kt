package com.pofuduk.core.update

import com.pofuduk.core.TestClock
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Pofuduk'un yeni sürümü var.": the versions, and when the card is shown (iOS `UpdateNoticeTests`; its App Store part has no twin). */
class UpdateNoticeTest {
    private val phone = InMemoryKeyValueStore()
    private val start: Instant = TestClock.date(9)
    private val hour: Duration = Duration.ofHours(1)
    private fun days(n: Long): Duration = Duration.ofDays(n)

    private fun version(text: String): AppVersion = AppVersion.parse(text)!!

    // Versions

    @Test fun versionsAreComparedNumberByNumber() {
        val ascending = listOf("0.9", "1", "1.0.1", "1.0.9", "1.0.10", "1.0.27", "1.0.30", "1.1", "1.10", "2", "10.0.1")
        ascending.forEachIndexed { i, a ->
            ascending.forEachIndexed { j, b ->
                assertEquals(i < j, version(a) < version(b), "$a < $b")
                assertEquals(i == j, version(a) == version(b), "$a == $b")
            }
        }
        assertTrue(AppVersion.ofCode(35)!! < AppVersion.ofCode(36)!!, "Google Play's version codes")
    }

    @Test fun zerosAtTheEndMakeNoOtherVersion() {
        assertEquals(version("1"), version("1.0"))
        assertEquals(version("17"), version("17.0.0"))
        assertEquals(version("0"), version("0.0"))
        assertNotEquals(version("1"), version("10"))
        for (text in listOf("1.0.27", "1.0", "0", "35", "2.0.1")) assertEquals(version(text), AppVersion.parse(version(text).text))
    }

    @Test fun anythingElseIsNoVersion() {
        val odd = listOf(
            "", " ", ".", "1.", ".1", "1..2", "1.0.27 ", "v1.0", "1.0b", "1.0-2", "-1", "+1.0", "1,0", "1.0.27 (97)", "١.٢",
            "1.99999999999999999999",
        )
        for (text in odd) assertNull(AppVersion.parse(text), text)
    }

    // The card

    private class Source(var newest: String?) : StoreVersionSource {
        var failure: Exception? = null
        var questions = 0
            private set

        override suspend fun newestVersion(): AppVersion? {
            questions++
            failure?.let { throw it }
            return newest?.let(AppVersion::parse)
        }
    }

    private fun notice(installed: String? = "1.0.27") = UpdateNotice(installed?.let(AppVersion::parse), phone)

    @Test fun aNewerVersionIsShownUntilItIsInstalled() = runTest {
        val source = Source("1.0.30")
        assertFalse(notice().isShown(start))
        notice().ask(source, start)
        assertTrue(notice().isShown(start))
        assertTrue(notice().isShown(start + days(30)), "also when the app is opened again without a connection")
        assertFalse(notice("1.0.30").isShown(start + hour), "updated")
        assertFalse(notice("1.0.31").isShown(start + hour), "a test build is ahead of the store")
        assertTrue(notice("1.0.9").isShown(start + hour))
    }

    @Test fun theSameVersionIsNoNews() = runTest {
        notice().ask(Source("1.0.27"), start)
        assertFalse(notice().isShown(start))
    }

    @Test fun theStoreIsAskedOnceADay() = runTest {
        val source = Source("1.0.27")
        notice().ask(source, start)
        notice().ask(source, start + hour)
        notice().ask(source, start + days(1) - Duration.ofSeconds(1))
        assertEquals(1, source.questions)
        source.newest = "1.0.30"
        notice().ask(source, start + days(1))
        assertEquals(2, source.questions)
        assertTrue(notice().isShown(start + days(1)))
    }

    @Test fun aQuestionWithoutAnAnswerCountsAndForgetsNothing() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start)
        source.failure = IOException()
        notice().ask(source, start + days(1))
        notice().ask(source, start + days(1) + hour)
        assertEquals(2, source.questions)
        assertTrue(notice().isShown(start + days(1) + hour))
    }

    @Test fun aCancelledQuestionStaysCancelled() = runTest {
        val source = Source("1.0.30").apply { failure = CancellationException("the screen is gone") }
        assertFailsWith<CancellationException> { notice().ask(source, start) }
    }

    @Test fun aVersionTheStoreNoLongerHasIsForgotten() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start)
        source.newest = null
        notice().ask(source, start + days(1))
        assertFalse(notice().isShown(start + days(1)))
    }

    @Test fun laterHidesTheCardForSevenDays() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start)
        notice().putOff(start + hour)
        assertFalse(notice().isShown(start + hour))
        notice().ask(source, start + days(3))
        assertFalse(notice().isShown(start + days(3)), "the same version again")
        assertFalse(notice().isShown(start + hour + days(7) - Duration.ofSeconds(1)))
        assertTrue(notice().isShown(start + hour + days(7)))
        notice().putOff(start + days(8))
        assertFalse(notice().isShown(start + days(14)), "put off once more")
        assertTrue(notice().isShown(start + days(15)))
    }

    @Test fun aStillNewerVersionDoesNotWait() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start)
        notice().putOff(start)
        source.newest = "1.0.31"
        notice().ask(source, start + days(1))
        assertTrue(notice().isShown(start + days(1)))
        notice().putOff(start + days(1))
        source.newest = "1.0.30"
        notice().ask(source, start + days(2))
        assertFalse(notice().isShown(start + days(2)), "taken back: an older one than the one put off is no news")
    }

    /** The clock was a year ahead once, and is right again. */
    @Test fun aClockSetBackSilencesNothing() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start + days(365))
        notice().putOff(start + days(365))
        assertTrue(notice().isShown(start))
        notice().ask(source, start)
        assertEquals(2, source.questions)
    }

    @Test fun withoutAVersionOfItsOwnTheAppAsksNothing() = runTest {
        val source = Source("1.0.30")
        notice(installed = null).ask(source, start)
        assertEquals(0, source.questions)
        assertFalse(notice(installed = null).isShown(start))
    }

    @Test fun deletingTheDataForgetsEverything() = runTest {
        val source = Source("1.0.30")
        notice().ask(source, start)
        notice().putOff(start)
        notice().erase()
        assertFalse(notice().isShown(start + days(30)))
        notice().ask(source, start + hour)
        assertEquals(2, source.questions)
        assertTrue(notice().isShown(start + hour))
    }

    @Test fun theWords() {
        assertEquals("Pofuduk'un yeni sürümü var.", UpdateTexts.SENTENCE)
        assertEquals(listOf("Güncelle", "Sonra"), listOf(UpdateTexts.UPDATE, UpdateTexts.LATER))
    }
}
