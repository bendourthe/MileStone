package com.bendourthe.milestone.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.0 Phase 3 (ADR-0012, D5): presence only from a tap, and limits on app-approval pushes. */
class PresenceGateTest {
    private var now = 1_000_000L
    private var day = 20_000L
    private val saved = mutableListOf<Triple<String, Long, Int>>()
    private val gate = ApprovalPresence(elapsed = { now }, epochDay = { day }, onPush = { id, d, count, _ -> saved += Triple(id, d, count) })

    @Test
    fun onlyATapForThatProgramMakesItPresentForTwoMinutes() {
        assertFalse(gate.isPresent("amex"))
        gate.recordTap("amex")
        assertTrue(gate.isPresent("amex"))
        assertFalse("a tap for one program gives no presence to another", gate.isPresent("chase"))
        now += ApprovalPresence.WINDOW_MS
        assertTrue(gate.isPresent("amex"))
        now += 1
        assertFalse(gate.isPresent("amex"))
    }

    @Test
    fun aPushUsesUpItsTapAndTheNextNeedsTenMinutesAndANewTap() {
        gate.recordTap("amex")
        gate.recordPush("amex")
        assertFalse("another push needs another tap", gate.isPresent("amex"))
        now += 60_000
        gate.recordTap("amex")
        assertFalse("within ten minutes of the last push", gate.isPresent("amex"))
        now += ApprovalPresence.MIN_GAP_MS
        gate.recordTap("amex")
        assertTrue(gate.isPresent("amex"))
    }

    @Test
    fun atMostThreePushesADayAndANewDayStartsOver() {
        repeat(3) {
            gate.recordTap("amex"); gate.recordPush("amex"); now += ApprovalPresence.MIN_GAP_MS
        }
        gate.recordTap("amex")
        assertFalse(gate.isPresent("amex"))
        assertEquals(listOf(1, 2, 3), saved.map { it.third })
        day += 1
        assertTrue(gate.isPresent("amex"))
    }

    @Test
    fun aRestartRestoresTheDaysCountAndIgnoresAMonotonicTimeFromBeforeIt() {
        val restarted = ApprovalPresence(elapsed = { now }, epochDay = { day })
        // Saved before a reboot: the monotonic clock now reads less than the saved time.
        restarted.restore("amex", day, 3, lastElapsed = now + 5_000_000)
        restarted.recordTap("amex")
        assertFalse("three pushes already counted today", restarted.isPresent("amex"))
        val other = ApprovalPresence(elapsed = { now }, epochDay = { day })
        other.restore("amex", day, 1, lastElapsed = now + 5_000_000)
        other.recordTap("amex")
        assertTrue("the ten-minute gap does not survive a reboot", other.isPresent("amex"))
    }
}
