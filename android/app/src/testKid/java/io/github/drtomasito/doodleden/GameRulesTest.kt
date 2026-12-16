package io.github.drtomasito.doodleden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** M13: the game's turns, dots, undo, passing and ending; the log and the replay's timing; its words and permissions. */
class GameRulesTest {
    @Test
    fun threeDotsEmptyAsYouDraw() {
        val r = GameRules(3)
        assertEquals(listOf(true, true, true), r.dots())
        assertTrue(r.drew(0))
        assertEquals(listOf(true, true, false), r.dots())
        assertTrue(r.drew(0))
        assertTrue(r.drew(0))
        assertTrue(r.full)
        assertEquals(listOf(false, false, false), r.dots())
        // no fourth
        assertFalse(r.drew(0))
    }

    @Test
    fun onlyThePlayerWhoseTurnItIsDraws() {
        val r = GameRules(2)
        assertFalse(r.canDraw(1))
        assertFalse(r.drew(1))
        assertTrue(r.canDraw(0))
    }

    @Test
    fun undoIsYourOwnStrokesOnYourTurnOnly() {
        val r = GameRules(3)
        assertFalse(r.canUndo(0)) // nothing drawn yet
        r.drew(0)
        assertFalse(r.canUndo(1))
        assertTrue(r.undid(0))
        assertEquals(3, r.left)
        r.drew(0)
        r.pass(0)
        // the turn passed: the other's strokes can't be taken back, nor the last turn's
        assertFalse(r.canUndo(0))
        assertFalse(r.canUndo(1))
    }

    @Test
    fun passingNeedsAStrokeAndGivesTheTurnOver() {
        val r = GameRules(3)
        assertFalse(r.canPass(0))
        r.drew(0)
        assertTrue(r.canPass(0))
        assertFalse(r.pass(1))
        assertTrue(r.pass(0))
        assertEquals(1, r.turnSeat)
        assertEquals(2, r.turn)
        assertEquals(3, r.left)
    }

    @Test
    fun strokesPerTurnAreOneToFive() {
        assertEquals(1, GameRules(0).strokesPerTurn)
        assertEquals(5, GameRules(9).strokesPerTurn)
        assertEquals(3, GameRules(GameRules.START_STROKES).strokesPerTurn)
    }

    @Test
    fun whatTheOtherTabletDidIsTakenAsItCame() {
        val r = GameRules(3)
        // their stroke came while this tablet thought it was its own turn: it is their turn now
        r.drewThere(1)
        assertEquals(1, r.turnSeat)
        assertEquals(1, r.used)
        r.undidThere(1)
        assertEquals(0, r.used)
        r.drewThere(1)
        r.passThere(1)
        assertEquals(0, r.turnSeat)
    }

    @Test
    fun afterTheEndNothingIsDrawn() {
        val r = GameRules(3)
        r.end()
        assertFalse(r.canDraw(0))
        assertFalse(r.drew(0))
        assertFalse(r.pass(0))
    }

    private fun s(t: Int = 100, n: Int = 3) = GameStroke("pencil", 0, 0.5f, false, 10f, true, List(n) { GamePoint(it.toFloat(), 0f, 1f, t = it * t / (n - 1).coerceAtLeast(1)) })

    @Test
    fun theLogKeepsTheTurnsInOrder() {
        val log = GameLog()
        log.add(0, 1, s())
        log.add(0, 1, s())
        log.add(1, 2, s())
        log.add(0, 3, s())
        val turns = log.turns()
        assertEquals(listOf(0, 1, 0), turns.map { it.seat })
        assertEquals(listOf(1, 2, 3), turns.map { it.number })
        assertEquals(listOf(2, 1, 1), turns.map { it.strokes.size })
    }

    @Test
    fun aTurnWhoseStrokesWereAllTakenBackIsLeftOut() {
        val log = GameLog()
        log.add(0, 1, s())
        log.add(1, 2, s())
        assertTrue(log.takeBack(1))
        log.add(0, 3, s())
        assertEquals(listOf(0, 0), log.turns().map { it.seat })
        assertEquals(listOf(1, 2), log.turns().map { it.number })
    }

    @Test
    fun onlyTheLastStrokesPlayerTakesItBack() {
        val log = GameLog()
        log.add(0, 1, s())
        assertFalse(log.takeBack(1))
        assertTrue(log.takeBack(0))
        assertFalse(log.takeBack(0))
    }

    @Test
    fun theReplayDrawsEachStrokeInTurn() {
        val log = GameLog()
        log.add(0, 1, s(400))
        log.add(1, 2, s(200))
        val plan = ReplayPlan(log.turns(), speed = 2f)
        assertEquals(2, plan.parts.size)
        val first = plan.parts[0]
        assertEquals(ReplayPlan.TURN_GAP_MS, first.start)
        assertEquals(200L, first.end - first.start) // twice as fast
        // before it: nothing drawn, its turn named
        val before = plan.at(10)
        assertEquals(0, before.done)
        assertNull(before.drawing)
        assertEquals(0, before.turn?.seat)
        // half way through the first stroke: part of it
        val half = plan.at(first.start + 100)
        assertEquals(first.stroke, half.drawing)
        assertTrue(half.points in 1..3)
        // between the turns: the first done, the second's turn named
        val between = plan.at(first.end + 50)
        assertEquals(1, between.done)
        assertEquals(1, between.turn?.seat)
        // the end
        val end = plan.at(plan.length + 1)
        assertEquals(2, end.done)
        assertTrue(end.over)
    }

    @Test
    fun aVeryLongStrokeIsShortInTheReplay() {
        val log = GameLog()
        log.add(0, 1, s(60_000))
        val p = ReplayPlan(log.turns()).parts.single()
        assertEquals(ReplayPlan.STROKE_MOST_MS, p.end - p.start)
    }

    @Test
    fun anEmptyGameReplaysAsOver() {
        assertTrue(ReplayPlan(emptyList()).at(0).over)
    }

    @Test
    fun namesAndWords() {
        assertEquals("Me", GameWords.name("", mine = true))
        assertEquals("You", GameWords.name("  ", mine = false))
        assertEquals("Dad", GameWords.name(" Dad ", mine = false))
        assertEquals("Your turn!", GameWords.banner(practice = false, mine = true, name = "Me"))
        assertEquals("Dad is drawing…", GameWords.banner(practice = false, mine = false, name = "Dad"))
        assertEquals("The other tablet is drawing…", GameWords.banner(practice = false, mine = false, name = "You"))
        assertEquals("Turn: You", GameWords.banner(practice = true, mine = true, name = "You"))
        assertEquals("Passing to Dad…", GameWords.passing("Dad", practice = false, nextIsHere = false))
        assertEquals("Passing to the other tablet…", GameWords.passing("You", practice = false, nextIsHere = false))
        assertEquals("Now it's You's turn…", GameWords.passing("You", practice = true, nextIsHere = true))
        assertEquals("Join Dad's game", GameWords.joinLabel("Dad", 0, 1))
        assertEquals("Join the game", GameWords.joinLabel("", 0, 1))
        assertEquals("Join game 2", GameWords.joinLabel("", 1, 2))
    }

    @Test
    fun thePermissionsAskedDependOnTheAndroidVersion() {
        // Android 13 to 16 (the tablets): Bluetooth and nearby Wi-Fi, never location
        val now = GamePermissions.needed(36)
        assertEquals(4, now.size)
        assertTrue(now.contains("android.permission.NEARBY_WIFI_DEVICES"))
        assertTrue(now.none { it.contains("LOCATION") })
        assertEquals(now, GamePermissions.needed(33))
        // Android 12: Bluetooth and location
        val twelve = GamePermissions.needed(31)
        assertTrue(twelve.contains("android.permission.BLUETOOTH_SCAN"))
        assertTrue(twelve.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(twelve.contains("android.permission.NEARBY_WIFI_DEVICES"))
        // older: location only
        assertEquals(listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"), GamePermissions.needed(29))
        assertEquals(listOf("android.permission.ACCESS_COARSE_LOCATION"), GamePermissions.needed(26))
        // a plain sentence for each, the Bluetooth three once
        assertEquals(2, GamePermissions.sentences(now).size)
        for (p in now + twelve) assertFalse(GamePermissions.sentence(p).startsWith("android."))
    }
}
