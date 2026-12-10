package com.pofuduk.core.minigame

import com.pofuduk.core.minigame.WeatherAdventureEvent.Collected
import com.pofuduk.core.minigame.WeatherAdventureEvent.Damaged
import com.pofuduk.core.minigame.WeatherAdventureEvent.Finished
import com.pofuduk.core.minigame.WeatherAdventureEvent.LightningWarning
import com.pofuduk.core.minigame.WeatherAdventureEvent.ShieldGained
import com.pofuduk.core.minigame.WeatherAdventureEvent.ShieldUsed
import com.pofuduk.core.minigame.WeatherAdventureEvent.WindPushed
import com.pofuduk.core.minigame.WeatherAdventureEvent.WindWarning
import com.pofuduk.core.model.CharacterMood
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lives, shield, points, clock and movement of "Pofuduk'un Hava Macerası", on an empty sky with things placed by hand. */
class WeatherAdventureRulesTest {
    private val aspect = 1.5
    private val none = emptyList<WeatherAdventureEvent>()

    private fun emptyGame(configuration: WeatherAdventureConfiguration = WeatherAdventureConfiguration()) =
        WeatherAdventureEngine(configuration, aspect, seed = 1).also { it.clearSky() }

    private fun thing(kind: WeatherAdventureKind, id: Int, at: Double, lane: Int = 1, speed: Double = 0.5) =
        WeatherAdventureObject(id, kind, lane, arrival = at, speed = speed, appearsAt = 0.0)

    @Test fun aGameStartsWithFullTimeThreeLivesAndNoPoints() {
        val engine = WeatherAdventureEngine(aspect = aspect, seed = 1)
        assertEquals(45, engine.secondsLeft)
        assertEquals(3, engine.lives)
        assertEquals(0, engine.score.total)
        assertFalse(engine.hasShield)
        assertEquals(1, engine.lane)
        assertNull(engine.outcome)
    }

    @Test fun survivingFortyFiveSecondsIsAWinWorthFivePointsASecond() {
        val engine = emptyGame()
        engine.advance(44.5)
        assertNull(engine.outcome)
        assertEquals(1, engine.secondsLeft)
        assertEquals(listOf<WeatherAdventureEvent>(Finished(WeatherAdventureOutcome.VICTORY)), engine.advance(5.0))
        assertEquals(WeatherAdventureOutcome.VICTORY, engine.outcome)
        assertEquals(45.0, engine.elapsed)
        assertEquals(0, engine.secondsLeft)
        assertEquals(45, engine.score.survivedSeconds)
        assertEquals(225, engine.score.total)
        assertEquals(none, engine.advance(5.0))
        assertFalse(engine.move(1))
    }

    @Test fun aHitTakesOneLifeAndAnObstacleInAnotherLaneDoesNothing() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.HAIL, 1, 1.0, lane = 0))
        engine.place(thing(WeatherAdventureKind.HAIL, 2, 3.0, lane = 1))
        assertEquals(none, engine.advance(2.0))
        assertEquals(3, engine.lives)
        assertEquals(listOf<WeatherAdventureEvent>(Damaged(2, 2)), engine.advance(2.0))
        assertEquals(2, engine.lives)
        assertEquals(1, engine.livesLost)
    }

    @Test fun afterAHitNothingElseHurtsForALittleOverASecond() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.HAIL, 1, 1.0))
        engine.place(thing(WeatherAdventureKind.ICE, 2, 1.5))
        engine.advance(1.6)
        assertEquals(2, engine.lives)
        engine.place(thing(WeatherAdventureKind.HAIL, 3, 2.8))
        engine.advance(1.5)
        assertEquals(1, engine.lives)
    }

    @Test fun oneObstacleNeverTakesTwoLives() {
        // A strike that lasts far longer than the protection after a hit.
        val engine = emptyGame(WeatherAdventureConfiguration(lightningStrike = 1.0, invulnerability = 0.1))
        engine.place(thing(WeatherAdventureKind.LIGHTNING, 1, 1.0))
        engine.advance(3.0)
        assertEquals(2, engine.lives)
    }

    @Test fun lightningIsAnnouncedBeforeItStrikesAndOnlyStrikesItsLane() {
        val engine = emptyGame()
        engine.place(
            WeatherAdventureObject(7, WeatherAdventureKind.LIGHTNING, 1, arrival = 2.0, speed = 0.5, appearsAt = 0.9),
        )
        assertEquals(listOf<WeatherAdventureEvent>(LightningWarning(1, 7)), engine.advance(1.5))
        assertEquals(3, engine.lives)
        assertTrue(engine.move(1))
        engine.advance(1.5)
        assertEquals(3, engine.lives)
    }

    @Test fun threeHitsEndTheGameAtOnce() {
        val engine = emptyGame()
        for ((id, time) in listOf(1 to 1.0, 2 to 3.0, 3 to 5.0)) {
            engine.place(thing(WeatherAdventureKind.STORM_CLOUD, id, time))
        }
        val events = engine.advance(20.0)
        assertEquals(Finished(WeatherAdventureOutcome.GAME_OVER), events.last())
        assertEquals(0, engine.lives)
        assertEquals(WeatherAdventureOutcome.GAME_OVER, engine.outcome)
        assertTrue(engine.elapsed < 6)
        assertEquals(WeatherAdventureCharacterState.GAME_OVER, engine.characterState)
        assertEquals(3, engine.result?.livesLost)
    }

    @Test fun theUmbrellaTakesOneHitInsteadOfALife() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.UMBRELLA, 1, 1.0))
        engine.place(thing(WeatherAdventureKind.HAIL, 2, 2.0))
        engine.place(thing(WeatherAdventureKind.HAIL, 3, 4.0))
        assertEquals(listOf<WeatherAdventureEvent>(ShieldGained(1)), engine.advance(1.3))
        assertTrue(engine.hasShield)
        assertEquals(listOf<WeatherAdventureEvent>(ShieldUsed(2)), engine.advance(1.5))
        assertFalse(engine.hasShield)
        assertEquals(3, engine.lives)
        assertEquals(1, engine.shieldsUsed)
        engine.advance(2.0)
        assertEquals(2, engine.lives)
    }

    @Test fun umbrellasDoNotStack() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.UMBRELLA, 1, 1.0))
        engine.place(thing(WeatherAdventureKind.UMBRELLA, 2, 2.0))
        engine.place(thing(WeatherAdventureKind.HAIL, 3, 3.0))
        engine.place(thing(WeatherAdventureKind.HAIL, 4, 5.0))
        engine.advance(7.0)
        assertEquals(1, engine.shieldsUsed)
        assertEquals(2, engine.lives)
    }

    @Test fun aStarIsTenPointsAndASunTwentyFive() {
        val engine = emptyGame(WeatherAdventureConfiguration(pointsPerSecond = 0))
        engine.place(thing(WeatherAdventureKind.STAR, 1, 1.0))
        engine.place(thing(WeatherAdventureKind.SUN, 2, 2.0))
        assertEquals(listOf<WeatherAdventureEvent>(Collected(WeatherAdventureKind.STAR, 10, 1)), engine.advance(1.2))
        assertEquals(10, engine.score.total)
        assertEquals(WeatherAdventureCharacterState.HAPPY, engine.characterState)
        assertEquals(listOf<WeatherAdventureEvent>(Collected(WeatherAdventureKind.SUN, 25, 2)), engine.advance(1.2))
        assertEquals(35, engine.score.total)
        assertEquals(1, engine.score.stars)
        assertEquals(1, engine.score.suns)
        assertTrue(engine.visibleObjects.isEmpty(), "a collected star is gone")
    }

    @Test fun theScoreOnlyGoesUp() {
        val score = WeatherAdventureScore()
        score.survive(12)
        score.survive(-3)
        score.survive(4)
        assertEquals(12, score.survivedSeconds)
        assertEquals(0, score.collect(WeatherAdventureKind.HAIL))
        score.collect(WeatherAdventureKind.STAR)
        assertEquals(12 * 5 + 10, score.total)
        val other = WeatherAdventureScore(WeatherAdventureConfiguration(starPoints = -50))
        other.collect(WeatherAdventureKind.STAR)
        assertEquals(0, other.total)
    }

    @Test fun pofudukStaysInThreeLanesAndSlidesBetweenThem() {
        val engine = emptyGame()
        assertTrue(engine.move(-1))
        assertFalse(engine.move(-1), "already at the left edge")
        assertEquals(0, engine.lane)
        assertEquals(1.0, engine.playerX, "he slides, he doesn't jump")
        engine.advance(0.06)
        assertEquals(0.5, engine.playerX, 0.08)
        assertEquals(WeatherAdventureCharacterState.MOVING_LEFT, engine.characterState)
        // Quick taps in the middle of a slide: he always ends in the lane asked for.
        for (direction in listOf(1, 1, 1, -1, 1, -1)) engine.move(direction)
        assertEquals(1, engine.lane)
        var last = engine.playerX
        repeat(60) {
            engine.advance(1.0 / 60)
            assertTrue(abs(engine.playerX - last) < 0.2)
            assertTrue(engine.playerX in 0.0..2.0)
            last = engine.playerX
        }
        assertEquals(1.0, engine.playerX)
        assertEquals(WeatherAdventureCharacterState.IDLE, engine.characterState)
    }

    @Test fun aFingerMovesPofudukExactlyAsFarAsItGoes() {
        val engine = emptyGame()
        assertTrue(engine.drag(-0.3))
        assertEquals(0.7, engine.target, 1e-9)
        engine.advance(0.02)
        assertEquals(0.7, engine.playerX, 1e-9, "he stays on the finger")
        assertEquals(WeatherAdventureCharacterState.MOVING_LEFT, engine.characterState)
        engine.advance(0.2)
        assertEquals(0.7, engine.playerX, 1e-9, "no snapping into a lane afterwards")
        assertEquals(WeatherAdventureCharacterState.IDLE, engine.characterState)
        assertTrue(engine.drag(-5.0))
        assertEquals(0.0, engine.target)
        assertFalse(engine.drag(-0.1), "already at the left edge")
        assertFalse(engine.drag(Double.NaN))
    }

    @Test fun theFastestFingerGoesThroughAThingNotOverIt() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.HAIL, 1, 1.0))
        assertTrue(engine.drag(1.0))
        engine.advance(1.0)
        assertEquals(3, engine.lives)
        assertTrue(engine.drag(-2.0))
        engine.advance(0.1)
        assertEquals(2, engine.lives)
    }

    @Test fun theArrowsGoToTheNextLaneFromBetweenTwo() {
        val engine = emptyGame()
        engine.drag(0.4)
        assertTrue(engine.move(1))
        assertEquals(2.0, engine.target)
        engine.drag(-0.6)
        assertTrue(engine.move(-1))
        assertEquals(1.0, engine.target)
    }

    @Test fun draggingOutOfTheWayOfAnObstacleIsADodge() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.HAIL, 1, 0.5))
        engine.drag(0.3)
        assertNotEquals(WeatherAdventureCharacterState.DODGING, engine.characterState, "still under it")
        engine.drag(0.3)
        assertEquals(WeatherAdventureCharacterState.DODGING, engine.characterState)
    }

    @Test fun leavingTheLaneOfAnIncomingObstacleIsADodge() {
        val engine = emptyGame()
        engine.place(thing(WeatherAdventureKind.HAIL, 1, 0.5))
        engine.move(1)
        assertEquals(WeatherAdventureCharacterState.DODGING, engine.characterState)
    }

    @Test fun aGustPushesOneLaneAndTheControlsKeepWorking() {
        val engine = emptyGame()
        engine.blow(WeatherAdventureWind(1, 1, 2.0))
        assertEquals(listOf(WindWarning(1), WindPushed(1)), engine.advance(2.1))
        assertEquals(2, engine.lane)
        assertTrue(engine.move(-1))
        assertEquals(1, engine.lane)
    }

    @Test fun nothingHappensWithoutTimeAndBadTimeIsIgnored() {
        val engine = emptyGame()
        assertEquals(none, engine.advance(0.0))
        assertEquals(none, engine.advance(-10.0))
        assertEquals(none, engine.advance(Double.POSITIVE_INFINITY))
        assertEquals(0.0, engine.elapsed)
    }

    @Test fun everyCharacterStateHasAFaceOfTheExistingCharacter() {
        assertEquals(CharacterMood.SURPRISED, WeatherAdventureCharacterState.HIT.mood)
        assertEquals(CharacterMood.HAPPY, WeatherAdventureCharacterState.HAPPY.mood)
        assertEquals(CharacterMood.SAD, WeatherAdventureCharacterState.GAME_OVER.mood)
        assertEquals(CharacterMood.CELEBRATING, WeatherAdventureCharacterState.VICTORY.mood)
    }

    // Scaling

    @Test fun theFieldScalesWithThePhone() {
        for ((width, height) in listOf(343.0 to 430.0, 370.0 to 560.0, 406.0 to 660.0)) {
            val layout = WeatherAdventureLayout(width, height)
            assertEquals(width / 2, layout.x(1.0), 0.001)
            assertEquals(width / 6, layout.x(0.0), 0.001)
            assertEquals(width * 5 / 6, layout.x(2.0), 0.001)
            assertEquals(width / 6, layout.pixels(0.5), 0.001)
            assertEquals(0.0, layout.y(0.0))
            assertEquals(height, layout.y(1.0))
            // Pofuduk's whole hit box stays inside the field in the outer lanes.
            val half = layout.pixels(WeatherAdventureCollision.playerSize.width) / 2
            assertTrue(layout.x(0.0) - half >= 0)
            assertTrue(layout.x(2.0) + half <= width)
        }
    }

    @Test fun collisionFollowsTheShapeOfTheField() {
        val short = WeatherAdventureCollision(1.2)
        val tall = WeatherAdventureCollision(2.0)
        val hail = thing(WeatherAdventureKind.HAIL, 1, 5.0)
        // On a tall field the same cloud is a smaller part of the height, so it is dangerous for a shorter time.
        assertTrue(short.dangerWindow(hail).before > tall.dangerWindow(hail).before)
        assertTrue(short.touches(hail, 5.0, 1.0))
        assertFalse(short.touches(hail, 5.0, 0.0), "the neighbouring lane is safe")
        assertFalse(tall.touches(hail, 4.0, 1.0))
        assertEquals(1.5, WeatherAdventureCollision(Double.NaN).aspect)
    }

    @Test fun everyObstacleLeavesTheNeighbouringLaneSafe() {
        for (kind in WeatherAdventureKind.entries.filter { it.isHazard }) {
            for (isLarge in listOf(false, true)) {
                val reach = (kind.size(isLarge).width + WeatherAdventureCollision.playerSize.width) / 2
                assertTrue(reach + 0.07 < 1, "$kind with a storm cloud's sway")
            }
        }
    }

    @Test fun iceHasSlidIntoItsLaneBeforeItReachesPofuduk() {
        val ice = WeatherAdventureObject(
            1, WeatherAdventureKind.ICE, 2, arrival = 3.0, speed = 0.4, appearsAt = 0.0, startLane = 1,
        )
        assertEquals(1.0, ice.x(0.8, 0.83), 0.001)
        assertEquals(2.0, ice.x(2.0, 0.83), 0.001)
        assertEquals(2.0, ice.x(3.0, 0.83), 0.001)
    }
}
