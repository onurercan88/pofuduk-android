package com.pofuduk.core.minigame

import com.pofuduk.core.minigame.WeatherAdventureEvent.Countdown
import com.pofuduk.core.minigame.WeatherAdventureEvent.Damaged
import com.pofuduk.core.minigame.WeatherAdventureEvent.Finished
import com.pofuduk.core.minigame.WeatherAdventureEvent.ShieldUsed
import com.pofuduk.core.minigame.WeatherAdventureEvent.Started
import com.pofuduk.core.minigame.WeatherAdventureEvent.WindPushed
import com.pofuduk.core.store.InMemoryKeyValueStore
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class MemoryScoreStore(var best: Int = 0) : WeatherAdventureScoreStore {
    override fun bestScore() = best
    override fun save(bestScore: Int) {
        best = bestScore
    }

    override fun clear() {
        best = 0
    }
}

/** The path through the game (invitation → countdown → playing → result), the fairness of the sky, the best score. */
class WeatherAdventureFlowTest {
    private val none = emptyList<WeatherAdventureEvent>()
    private fun countdown(label: String) = listOf<WeatherAdventureEvent>(Countdown(label))

    private fun playingSession(
        configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration(),
    ): WeatherAdventureSession {
        val session = WeatherAdventureSession(configuration)
        session.invite()
        session.accept()
        session.start(1.5, seed = 3)
        session.advance(3.1)
        return session
    }

    @Test fun fromTapToPlaying() {
        val session = WeatherAdventureSession()
        assertEquals(WeatherAdventureStage.NORMAL_HOME, session.stage)
        assertTrue(session.invite())
        assertFalse(session.invite(), "a second tap invites nobody")
        assertTrue(session.accept())
        assertEquals(WeatherAdventureStage.GAME_READY, session.stage)
        assertTrue(session.stage.isPanelOpen)
        assertNull(session.engine, "no game before \"Başla\"")
        assertEquals(WeatherAdventureCharacterState.READY, session.characterState)

        assertEquals(countdown("3"), session.start(1.5))
        assertEquals(none, session.start(1.5), "no second game on top of the first")
        assertEquals(countdown("2"), session.advance(0.8))
        assertEquals(countdown("1"), session.advance(0.8))
        assertEquals(countdown("BAŞLA!"), session.advance(0.8))
        assertEquals(0.0, session.engine?.elapsed, "the clock waits for the countdown")
        assertFalse(session.move(1), "no moving during the countdown")
        assertFalse(session.drag(acrossFieldBy = 0.1), "nor with a finger")
        assertEquals(listOf<WeatherAdventureEvent>(Started), session.advance(0.6))
        assertEquals(WeatherAdventureStage.PLAYING, session.stage)
        // A tenth of the field is 0.3 lanes of finger, a little more for Pofuduk.
        assertTrue(session.drag(acrossFieldBy = -0.1))
        assertEquals(0.625, session.engine?.target ?: 0.0, 1e-9)
        assertTrue(session.move(1))
    }

    @Test fun notNowGoesBackToTheNormalScreen() {
        val session = WeatherAdventureSession()
        session.invite()
        assertTrue(session.decline())
        assertEquals(WeatherAdventureStage.NORMAL_HOME, session.stage)
        assertFalse(session.accept())
        assertFalse(session.stage.isPanelOpen)
    }

    @Test fun pauseStopsTheClockAndResumeCountsDownAgain() {
        val session = playingSession()
        session.advance(2.0)
        val elapsed = session.engine!!.elapsed
        val score = session.engine!!.score.total
        assertTrue(session.pause())
        // Whatever happens meanwhile (the app away for an hour), nothing moves.
        assertEquals(none, session.advance(3600.0))
        assertFalse(session.move(1))
        assertEquals(elapsed, session.engine!!.elapsed)
        assertEquals(score, session.engine!!.score.total)

        assertEquals(countdown("3"), session.resume())
        assertEquals(countdown("DEVAM!"), session.advance(2.4))
        assertEquals(elapsed, session.engine!!.elapsed)
        assertEquals(listOf<WeatherAdventureEvent>(Started), session.advance(0.6))
        session.advance(1.0)
        assertEquals(elapsed + 1, session.engine!!.elapsed, 0.001)
    }

    @Test fun pausingTheFirstCountdownStillStartsAFreshGame() {
        val session = WeatherAdventureSession()
        session.invite()
        session.accept()
        session.start(1.5)
        assertTrue(session.pause())
        session.resume()
        assertEquals(countdown("BAŞLA!"), session.advance(2.4))
    }

    @Test fun winningOpensTheVictoryResultAndANewGameStartsFromZero() {
        val session = playingSession(WeatherAdventureConfiguration(duration = 2.0))
        val events = session.advance(3.0)
        assertEquals(Finished(WeatherAdventureOutcome.VICTORY), events.last())
        assertEquals(WeatherAdventureStage.VICTORY, session.stage)
        assertEquals(WeatherAdventureOutcome.VICTORY, session.result?.outcome)
        assertEquals(2, session.result?.survivedSeconds)
        assertEquals(3, session.result?.livesLeft)
        assertFalse(session.pause(), "a finished game can't be paused")

        assertEquals(countdown("3"), session.start(1.5))
        assertEquals(2, session.engine?.secondsLeft)
        assertEquals(3, session.engine?.lives)
        assertEquals(0, session.engine?.score?.total)
        assertEquals(false, session.engine?.hasShield)
        assertNull(session.result)
    }

    @Test fun losingOpensTheGameOverResult() {
        val session = playingSession()
        // Standing still in the middle: sooner or later three things hit.
        repeat(900) { if (session.stage == WeatherAdventureStage.PLAYING) session.advance(0.05) }
        assertEquals(WeatherAdventureStage.GAME_OVER, session.stage)
        assertEquals(0, session.result?.livesLeft)
        assertEquals(3, session.result?.livesLost)
    }

    @Test fun leavingTheGameFromAnywhere() {
        val session = playingSession()
        session.pause()
        assertTrue(session.quit())
        assertEquals(WeatherAdventureStage.NORMAL_HOME, session.stage)
        assertNull(session.engine)
        assertFalse(session.quit())
        assertTrue(session.invite(), "it can be played again later")
    }

    // Difficulty and fairness

    @Test fun theGameGetsHarderInThreeSteps() {
        val configuration = WeatherAdventureConfiguration()
        assertEquals(WeatherAdventureLevel.EASY, configuration.level(0.0))
        assertEquals(WeatherAdventureLevel.EASY, configuration.level(14.9))
        assertEquals(WeatherAdventureLevel.MEDIUM, configuration.level(15.0))
        assertEquals(WeatherAdventureLevel.HARD, configuration.level(30.0))
        assertEquals(WeatherAdventureLevel.HARD, configuration.level(45.0))
        var last = configuration.difficulty(0.0)
        for (second in 1..45) {
            val next = configuration.difficulty(second.toDouble())
            assertTrue(next.fallSpeed >= last.fallSpeed - 1e-9, "second $second")
            assertTrue(next.rowInterval <= last.rowInterval + 1e-9, "second $second")
            last = next
        }
        assertNull(configuration.difficulty(5.0).windInterval)
        assertNotNull(configuration.difficulty(20.0).windInterval)
    }

    private fun wholeSky(seed: Long, aspect: Double): WeatherAdventurePlan =
        WeatherAdventureSpawner(WeatherAdventureConfiguration(), WeatherAdventureCollision(aspect), seed).plan(46.0)

    @Test fun noRowBlocksAllThreeLanesAndRewardsLieInTheGaps() {
        val collision = WeatherAdventureCollision(1.5)
        for (seed in 1L..40L) {
            val sky = wholeSky(seed, 1.5)
            val hazards = sky.objects.filter { it.kind.isHazard }
            for (row in hazards.groupBy { it.arrival }.values) {
                assertTrue(row.map { it.lane }.toSet().size <= 2, "seed $seed")
            }
            for (reward in sky.objects.filter { !it.kind.isHazard }) {
                assertFalse(hazards.any { it.arrival == reward.arrival && it.lane == reward.lane }, "seed $seed")
            }
            val umbrellas = sky.objects.filter { it.kind == WeatherAdventureKind.UMBRELLA }.map { it.arrival }.sorted()
            for ((first, second) in umbrellas.zipWithNext()) assertTrue(second - first >= 14, "seed $seed")
            assertTrue(sky.objects.all { it.appearsAt > -0.5 }, "nothing starts in mid-air, seed $seed")
            for (wind in sky.winds) {
                for (hazard in hazards) {
                    val window = collision.dangerWindow(hazard)
                    assertFalse(
                        wind.time > hazard.arrival - window.before && wind.time < hazard.arrival + window.after,
                        "a gust while an obstacle passes, seed $seed",
                    )
                }
            }
        }
    }

    @Test fun thingsComeFasterAndOftenerTowardsTheEnd() {
        var early = 0
        var late = 0
        var earlySpeed = 0.0
        var lateSpeed = 0.0
        for (seed in 1L..20L) {
            for (thing in wholeSky(seed, 1.5).objects.filter { it.kind.isHazard }) {
                if (thing.arrival < 15) {
                    early++
                    earlySpeed += thing.speed
                }
                if (thing.arrival >= 30 && thing.arrival < 45) {
                    late++
                    lateSpeed += thing.speed
                }
            }
        }
        assertTrue(late > early * 1.5)
        assertTrue(lateSpeed / late > earlySpeed / early * 1.3)
    }

    /** A player who only starts to react after one row has passed (and after a gust) never has to be hit. */
    @Test fun thereIsAlwaysAWayThrough() {
        for (aspect in listOf(1.1, 1.5, 2.0)) {
            for (seed in 1L..40L) {
                val engine = WeatherAdventureEngine(aspect = aspect, seed = seed)
                val reaction = engine.configuration.reactionTime * 0.9
                var currentRow = -1.0
                var reactAt = 0.0
                var lastMove = -1.0
                var hits = 0
                while (engine.outcome == null) {
                    val ahead = engine.visibleObjects.filter {
                        it.kind.isHazard && it.arrival + engine.collision.dangerWindow(it).after >= engine.elapsed
                    }
                    val next = ahead.minOfOrNull { it.arrival }
                    if (next != null) {
                        if (next != currentRow) {
                            currentRow = next
                            reactAt = maxOf(reactAt, engine.elapsed + reaction)
                        }
                        val blocked = ahead.filter { it.arrival == next }.map { it.lane }.toSet()
                        if (engine.lane in blocked && engine.elapsed >= reactAt &&
                            engine.elapsed - lastMove >= engine.configuration.laneChangeDuration
                        ) {
                            (0..2).filter { it !in blocked }.minByOrNull { abs(it - engine.lane) }?.let {
                                engine.move(it - engine.lane)
                                lastMove = engine.elapsed
                            }
                        }
                    }
                    for (event in engine.advance(1.0 / 60)) {
                        if (event is Damaged || event is ShieldUsed) hits++
                        if (event is WindPushed) reactAt = engine.elapsed + reaction
                    }
                }
                assertEquals(0, hits, "aspect $aspect, seed $seed")
                assertEquals(WeatherAdventureOutcome.VICTORY, engine.outcome, "aspect $aspect, seed $seed")
            }
        }
    }

    @Test fun theSameSeedGivesTheSameSky() {
        assertEquals(wholeSky(9, 1.5).objects, wholeSky(9, 1.5).objects)
        assertNotEquals(wholeSky(9, 1.5).objects, wholeSky(10, 1.5).objects)
    }

    // Best score, words, sounds

    private fun result(score: Int) = WeatherAdventureResult(
        WeatherAdventureOutcome.VICTORY, score, stars = 0, suns = 0, livesLeft = 3, livesLost = 0, shieldsUsed = 0,
        survivedSeconds = 45,
    )

    @Test fun onlyABetterScoreBecomesTheRecord() {
        val manager = WeatherAdventureScoreManager(MemoryScoreStore())
        var recorded = manager.record(result(240))
        assertTrue(recorded.isNewRecord)
        assertEquals(240, recorded.bestScore)
        recorded = manager.record(result(100))
        assertFalse(recorded.isNewRecord)
        assertEquals(240, recorded.bestScore)
        assertFalse(manager.record(result(240)).isNewRecord, "an equal score is no record")
        assertEquals(240, manager.bestScore)
        assertFalse(WeatherAdventureScoreManager(MemoryScoreStore()).record(result(0)).isNewRecord)
    }

    @Test fun theRecordIsKeptOnTheDeviceAndCanBeErased() {
        val keyValue = InMemoryKeyValueStore()
        val store = KeyValueWeatherAdventureScoreStore(keyValue)
        assertEquals(0, store.bestScore())
        store.save(310)
        assertEquals(310, KeyValueWeatherAdventureScoreStore(keyValue).bestScore())
        store.save(-4)
        assertEquals(0, store.bestScore())
        store.save(20)
        store.clear()
        assertEquals(0, store.bestScore())
    }

    @Test fun theEndingsSayTheirOwnWords() {
        assertEquals(
            "Ahh! Bu kez fırtına beni yakaladı. Bir daha deneyelim mi?",
            WeatherAdventureTexts.resultMessage(WeatherAdventureOutcome.GAME_OVER).joinToString(" "),
        )
        assertEquals(
            "Başardık! Gökyüzünü birlikte fethettik. Harika oynadın!",
            WeatherAdventureTexts.resultMessage(WeatherAdventureOutcome.VICTORY).joinToString(" "),
        )
        // Only one "Harika!" on the way into the game.
        assertEquals(2, WeatherAdventureTexts.ready.joinToString(" ").split("Harika!").size)
        assertEquals(
            "Yıldırım: sol şerit",
            WeatherAdventureTexts.announcement(WeatherAdventureEvent.LightningWarning(0, 1)),
        )
        assertEquals("Çarptın! 2 can kaldı", WeatherAdventureTexts.announcement(Damaged(2, 1)))
    }

    @Test fun everySoundIsAWavFileMadeInTheApp() {
        for (sound in WeatherAdventureSound.entries) {
            val data = sound.wavData()
            assertTrue(data.size > 44, "$sound")
            assertEquals("RIFF", String(data, 0, 4))
            val size = (43 downTo 40).fold(0) { total, i -> (total shl 8) or (data[i].toInt() and 0xFF) }
            assertEquals(data.size - 44, size, "$sound")
            assertTrue(data.size < 60_000, "short effects only")
        }
    }
}
