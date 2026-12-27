package com.pofuduk.core.speech.voice

import com.pofuduk.core.engine.CharacterPersonalityEngine
import com.pofuduk.core.provider.WeatherError
import com.pofuduk.core.speech.SpokenWords
import com.pofuduk.core.speech.voice.VoiceRun.Step
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.tanh
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The on-device voice's maths against its reference: `tools/voice/golden.py` in the iOS repository runs the model card's own host
 * loop and writes `voice-maths.json` (copied here). The Swift twin reads the same file.
 */
class RealisticVoiceTest {
    @Serializable private class Chunk(val text: String, val speed: Double, val pieces: List<JsonArray>)
    @Serializable private class Timeline(
        val text: String, val ids: List<Int>, val durations: List<Float>, val speed: Double, val wordFrames: List<Int>,
        val letterPositions: List<Float>, val framePositions: List<Float>, val letters: Int, val frames: Int,
        val allowRows: List<Int>, val allowColumns: List<Int>,
    )
    @Serializable private class Noise(val seed: Int, val count: Int, val first: List<Float>, val last: List<Float>)
    @Serializable private class Windows(val frames: Int, val windows: List<List<Int>>)
    @Serializable private class Masks(val frames: Int, val bucket: Int, val full: List<Int>, val real: List<Int>)
    @Serializable private class Sentence(
        val text: String, val rate: Double, val frames: List<Int>, val samples: Int, val at: List<Int>, val values: List<Int>,
        val words: List<List<Int>>,
    )
    @Serializable private class Golden(
        val chunks: List<Chunk>, val unsupported: List<String>, val timelines: List<Timeline>, val noise: List<Noise>,
        val windows: List<Windows>, val masks: List<Masks>, val buckets: List<List<Int>>, val sentences: List<Sentence>,
    )

    private val golden: Golden =
        Json.decodeFromString(checkNotNull(javaClass.getResourceAsStream("/voice/voice-maths.json")).reader().readText())

    private fun assertClose(a: List<Float>, b: FloatArray, message: String) {
        assertEquals(a.size, b.size, message)
        assertTrue(a.indices.all { abs(a[it] - b[it]) < 2e-4 }, message)
    }

    /** Made-up graphs with the real shapes, the same formulas as in golden.py. */
    private open class FormulaGraphs : VoiceGraphs {
        var calls = 0
        override fun text(ids: IntArray, mask: FloatArray, letters: Int): VoiceGraphs.Read {
            calls++
            assertEquals(letters to letters, ids.size to mask.size)
            return VoiceGraphs.Read(
                FloatArray(letters * 224) { (((ids[it / 224] * 31 + it % 224 * 7) % 97) / 97.0 - 0.5).toFloat() },
                FloatArray(letters) { (1 + 0.4 * (ids[it] % 5)).toFloat() },
            )
        }

        override fun align(
            features: FloatArray, letterPositions: FloatArray, framePositions: FloatArray, allow: FloatArray, letters: Int, frames: Int,
        ): FloatArray {
            calls++
            assertEquals(listOf(letters * 224, letters, frames, letters * frames), listOf(features, letterPositions, framePositions, allow).map { it.size })
            val out = FloatArray(frames * 224)
            for (t in 0 until frames) {
                val seen = (0 until letters).filter { allow[t * letters + it] > 0 }
                val base = 0.01f * framePositions[t] + 0.001f * letterPositions[t % letters]
                for (d in 0 until 224) {
                    var sum = 0f
                    for (l in seen) sum += features[l * 224 + d]
                    out[t * 224 + d] = base + sum / maxOf(1, seen.size)
                }
            }
            return out
        }

        override fun step(x: FloatArray, condition: FloatArray, bc: FloatArray, sg: FloatArray, bias: FloatArray, frames: Int): FloatArray {
            calls++
            assertEquals(listOf(frames * 64, frames * 224, 1_344, 448, frames), listOf(x, condition, bc, sg, bias).map { it.size })
            return FloatArray(x.size) {
                val t = it / 64
                val c = it % 64
                0.5f * x[it] + condition[t * 224 + 3 * c] + 0.01f * bc[5 * c] + 0.01f * sg[c] + 1e-6f * bias[t]
            }
        }

        override fun decode(latents: FloatArray, masks: List<FloatArray>, frames: Int): FloatArray {
            calls++
            assertEquals(64 * frames to 7, latents.size to masks.size)
            return FloatArray(frames * 1_920) { n ->
                0.3f * tanh(latents[n % 64 * frames + n / 1_920]) * masks[0][n / 1_920] * masks[6][n]
            }
        }
    }

    private fun formulaTable(): VoiceStepTable {
        val values = VoiceSampler.times.toList() +
            (0 until 4).flatMap { k -> (0 until 1_344).map { ((1_344 * k + it) % 101 / 101.0).toFloat() } } +
            (0 until 4).flatMap { k -> (0 until 448).map { ((448 * k + it) % 89 / 89.0).toFloat() } }
        val bytes = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        values.forEach(bytes::putFloat)
        return checkNotNull(VoiceStepTable.of(bytes.array()))
    }

    @Test fun chunks() {
        for (c in golden.chunks) {
            val pieces = VoiceChunker.pieces(c.text, c.speed)
            assertEquals(c.pieces.map { it[0].jsonPrimitive.content to it[1].jsonPrimitive.int }, pieces.map { it.text to it.pauseSamples })
            for (p in pieces) assertTrue(c.text.startsWith(p.text.dropLast(1), p.start), "${p.start} ${p.text}")
        }
        for (text in golden.unsupported) assertEquals(emptyList(), VoiceChunker.pieces(text, 1.0))
    }

    @Test fun timelines() {
        for (t in golden.timelines) {
            assertContentEquals(t.ids.toIntArray(), VoiceAlphabet.ids(t.text))
            val line = VoiceTimeline(t.text, t.durations.toFloatArray(), t.speed)
            assertContentEquals(t.wordFrames.toIntArray(), line.wordFrames, t.text)
            assertEquals(t.wordFrames.sum(), line.frames)
            assertEquals(t.wordFrames.runningFold(0, Int::plus).dropLast(1), line.wordStarts.toList())
            assertClose(t.letterPositions, line.letterPositions, t.text)
            assertClose(t.framePositions, line.framePositions, t.text)
            val allow = line.allow(t.letters, t.frames)
            assertEquals(t.allowRows, List(t.frames) { f -> (0 until t.letters).sumOf { allow[f * t.letters + it].toInt() } })
            assertEquals(t.allowColumns, List(t.letters) { l -> (0 until t.frames).sumOf { allow[it * t.letters + l].toInt() } })
        }
        assertNull(VoiceAlphabet.ids("7"))
    }

    @Test fun noiseIsTorchs() {
        for (n in golden.noise) {
            val own = VoiceNoise.normal(n.seed, n.count)
            assertClose(n.first, own.copyOf(64), "seed ${n.seed}")
            assertClose(n.last, own.copyOfRange(own.size - 16, own.size), "seed ${n.seed}")
        }
    }

    @Test fun sizes() {
        for (w in golden.windows) assertEquals(w.windows, VoiceBuckets.windows(w.frames).map { listOf(it.from, it.to, it.keepFrom, it.keepTo) })
        for (m in golden.masks) {
            assertEquals(m.bucket, VoiceBuckets.DECODER)
            val masks = VoiceBuckets.masks(m.frames)
            assertEquals(m.full, masks.map { it.size })
            assertEquals(m.real, masks.map { it.sum().toInt() })
            assertTrue(masks.all { mask -> (1 until mask.size).all { mask[it - 1] >= mask[it] } })
        }
        for (b in golden.buckets) assertEquals(VoiceBuckets.Size(b[2], b[3]), VoiceBuckets.sound(b[0], b[1]))
        assertNull(VoiceBuckets.sound(20, 513))
        assertEquals(listOf(32, 32, 64, 256, 256, null), listOf(1, 32, 33, 200, 256, 257).map(VoiceBuckets::text))
    }

    @Test fun wholeSentencesWithMadeUpGraphs() {
        for (s in golden.sentences) {
            val own = VoiceSynthesizer(FormulaGraphs(), formulaTable()).sentence(SpokenWords.spoken(s.text), s.rate) { false }
            assertEquals(s.samples, own.samples.size, s.text)
            assertEquals(s.words, own.words.map { listOf(it.sample, it.subtitle.location, it.subtitle.length) }, s.text)
            assertTrue(s.at.indices.all { abs(own.samples[s.at[it]] - s.values[it]) <= 3 }, s.text)
        }
    }

    @Test fun stopsAtTheNextGraph() {
        val graphs = FormulaGraphs()
        val voice = VoiceSynthesizer(graphs, formulaTable())
        assertEquals(
            VoiceException.Kind.CANCELLED,
            assertFailsWith<VoiceException> { voice.sentence(SpokenWords.spoken("Merhaba!"), 1.0) { graphs.calls >= 3 } }.kind,
        )
        assertEquals(3, graphs.calls)
        assertEquals(
            VoiceException.Kind.UNSUPPORTED_TEXT,
            assertFailsWith<VoiceException> { voice.sentence(SpokenWords.spoken("\uD83D\uDCA8"), 1.0) { false } }.kind,
        )
    }

    @Test fun silenceIsNoVoice() {
        val silent = object : FormulaGraphs() {
            override fun decode(latents: FloatArray, masks: List<FloatArray>, frames: Int) = FloatArray(frames * 1_920)
        }
        val broken = object : FormulaGraphs() {
            override fun decode(latents: FloatArray, masks: List<FloatArray>, frames: Int) = FloatArray(frames * 1_920) { Float.NaN }
        }
        for (graphs in listOf(silent, broken)) {
            val error = assertFailsWith<VoiceException> {
                VoiceSynthesizer(graphs, formulaTable()).sentence(SpokenWords.spoken("Merhaba!"), 1.0) { false }
            }
            assertEquals(VoiceException.Kind.BAD_OUTPUT, error.kind)
        }
    }

    @Test fun stepTable() {
        assertNull(VoiceStepTable.of(ByteArray(28_688)), "all zeros are not the table")
        assertNull(VoiceStepTable.of(ByteArray(10)))
        assertEquals((1_344 % 101 / 101.0).toFloat(), formulaTable().bc(1).first())
        assertEquals(448, formulaTable().sg(3).size)
    }

    @Test fun playedSamples() {
        val quiet = FloatArray(1_000) { 0.1f }
        val own = VoicePlayback.samples(quiet + floatArrayOf(2f, -2f) + quiet)
        assertEquals(listOf<Short>(0, 5_964, 32_767, -32_767, 0), listOf(own.first(), own[500], own[1_000], own[1_001], own.last()))
        assertEquals(0, VoicePlayback.samples(FloatArray(0)).size)
        assertEquals(0.822, VoicePlayback.modelSpeed(1.0), 0.001)
        assertEquals(VoicePlayback.modelSpeed(1.25), VoicePlayback.modelSpeed(9.0))
    }

    // Order, health, cache

    @Test fun runPlaysInOrder() {
        val run = VoiceRun(2)
        assertEquals(Step.Wait, run.next(2.4))
        run.rendered(1)
        assertEquals(Step.Wait, run.next(2.4), "the second one does not jump the queue")
        run.rendered(0)
        assertEquals(Step.Play(0), run.next(9.0), "ready beats late")
        run.played(0)
        assertEquals(Step.Play(1), run.next(0.0))
        run.played(1)
        assertEquals(Step.Done, run.next(0.0))
        assertEquals(Step.Done, VoiceRun(0).next(0.0))
    }

    @Test fun runGivesUp() {
        val run = VoiceRun(4)
        assertEquals(Step.System(0, late = true), run.next(2.5))
        run.failed(1)
        run.rendered(0)
        run.played(0)
        assertEquals(Step.System(1, late = false), run.next(0.0))
        assertFalse(VoiceRun(4).mayRender(3))
        val second = VoiceRun(4, first = 1)
        assertEquals(listOf(false, true, true, true, false), (0..4).map(second::mayRender))
        second.rendered(1)
        second.played(1)
        assertEquals(Step.Wait, second.next(1.4))
        assertEquals(Step.System(2, late = true), second.next(1.5))
    }

    @Test fun runWaitsForTheModel() {
        val run = VoiceRun(2)
        assertEquals(Step.Wait, run.next(2.6, isLoading = true))
        assertEquals(Step.Wait, run.next(5.0, isLoading = true))
        assertEquals(Step.Wait, run.next(7.4), "loaded at 5: now the sentence has its own time")
        assertEquals(Step.System(0, late = true), run.next(7.5))
        run.rendered(0)
        run.played(0)
        assertEquals(Step.System(1, late = true), run.next(1.5, isLoading = true), "only before the first one")
        val never = VoiceRun(1)
        assertEquals(Step.Wait, never.next(7.9, isLoading = true))
        assertEquals(Step.System(0, late = true), never.next(8.0, isLoading = true))
    }

    /** What he says at once when the app opens without a forecast or a place. */
    @Test fun theVoiceKnowsTheWordsForNoForecast() {
        val personality = CharacterPersonalityEngine()
        val texts = WeatherError.entries.flatMap { personality.unavailableBriefing(it.turkishExplanation).sentences } +
            personality.locationNeededBriefing(introducing = true).sentences
        for (text in texts) {
            val pieces = VoiceChunker.pieces(SpokenWords.spoken(text).text, VoicePlayback.modelSpeed(1.0))
            assertTrue(pieces.isNotEmpty() && pieces.all { VoiceAlphabet.ids(it.text) != null }, text)
        }
    }

    @Test fun health() {
        val h = VoiceHealth()
        h.late(); h.onTime(); h.late()
        assertTrue(h.isUsable)
        h.late()
        assertFalse(h.isUsable)
        h.reset()
        assertFalse(h.warmedUp(1.9))
        assertTrue(h.warmedUp(2.1), "measured once more")
        assertTrue(h.isUsable)
        assertFalse(h.warmedUp(2.1))
        assertFalse(h.isUsable)
        h.reset()
        h.failed()
        assertFalse(h.isUsable)
    }

    @Test fun guardStopsACrashLoop() {
        /** One launch in which the voice starts to work and the app then ends. */
        fun launch(stored: String?, crash: Boolean?) = VoiceGuard(stored, crash).apply { begin() }
        val first = launch(null, null)
        val second = launch(first.stored, null)
        assertTrue(second.isUsable, "once can be anything")
        assertFalse(launch(second.stored, true).isUsable)
        assertTrue(launch(launch(first.stored, false).stored, false).isUsable, "swiped away by the user")
        val good = launch(first.stored, true).apply { end() }
        assertTrue(launch(good.stored, true).isUsable, "nothing was running")
        good.proven()
        assertEquals("0 0", good.stored)
        val off = VoiceGuard("2 0", null)
        assertFalse(off.isUsable)
        off.reset()
        assertTrue(off.isUsable)
        for (broken in listOf("", "x", "1", "-3 1", "1 2 3")) assertEquals("0 0", VoiceGuard(broken, true).stored)
    }

    @Test fun guardRemembersASlowPhone() {
        /** One launch in which the phone is too slow. */
        fun slowLaunch(stored: String?) = VoiceGuard(stored, null).apply {
            begin(); end()
            tooSlow(); tooSlow()
        }
        var last = slowLaunch(null)
        assertEquals("0 0 1", last.stored, "once in a launch")
        for (n in 2 until VoiceGuard.SLOW_LAUNCHES) {
            last = slowLaunch(last.stored)
            assertEquals("0 0 $n", last.stored)
            assertTrue(last.isUsable, "the phone may have been busy")
            assertFalse(last.hasCrashed)
        }
        val good = VoiceGuard("1 0 4", null)
        good.inTime()
        assertEquals("1 0", good.stored, "in a row; a crash is forgiven only after everything was heard")
        good.tooSlow()
        assertEquals("1 0 1", good.stored)
        last = slowLaunch(last.stored)
        assertFalse(last.isUsable)
        val next = VoiceGuard(last.stored, null)
        assertFalse(next.isUsable, "not tried at the next launch either")
        next.reset()
        assertEquals("0 0", next.stored)
        val crashed = VoiceGuard("0 1 2", true)
        assertTrue(crashed.hasCrashed)
        assertEquals("1 0 2", crashed.stored)
    }

    @Test fun cacheDropsTheOldest() {
        fun sentence(n: Int) = VoiceSentence(ShortArray(n), emptyList())
        val cache = VoiceCache()
        cache.store(sentence(3_000_000), "a", 1.0)
        cache.store(sentence(900_000), "b", 1.0)
        assertNotNull(cache.sentence("a", 1.0))
        assertNull(cache.sentence("a", 1.1))
        cache.store(sentence(200_000), "c", 1.0)
        assertNull(cache.sentence("a", 1.0))
        assertNotNull(cache.sentence("b", 1.0))
        cache.store(sentence(4_000_001), "huge", 1.0)
        assertNull(cache.sentence("huge", 1.0))
        cache.clear()
        assertNull(cache.sentence("b", 1.0))
    }
}
