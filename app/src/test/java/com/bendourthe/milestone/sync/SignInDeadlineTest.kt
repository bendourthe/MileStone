package com.bendourthe.milestone.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.0 Phase 2 (ADR-0012): code and approval waits pause the active clock; the hard cap still holds. */
class SignInDeadlineTest {
    private var now = 0L
    private fun deadline() = SignInDeadline(activeMs = 180_000, hardCapMs = 360_000) { now }

    @Test
    fun activeWorkAloneExpiresAtItsBudget() {
        val d = deadline()
        now = 179_999
        assertFalse(d.expired())
        now = 180_000
        assertTrue(d.expired())
    }

    @Test
    fun threeMethodWaitsFitWithinTheHardCap() {
        val d = deadline()
        now = 20_000
        listOf(60_000L, 90_000L, 120_000L).forEach { limit ->
            d.beginWait(SignInDeadline.Wait.CODE, limit)
            now += limit
            assertFalse("a wait at its limit is not yet over", d.expired())
            d.endWait()
            now += 10_000
        }
        // 20 s + 3 x 10 s of page work and 270 s of waits: 320 s elapsed, 50 s active. The 6-minute cap leaves 40 s.
        assertEquals(40_000, d.remainingActiveMs())
        assertFalse(d.expired())
    }

    @Test
    fun aWaitThatOverrunsItsOwnLimitExpires() {
        val d = deadline()
        d.beginWait(SignInDeadline.Wait.APPROVAL, 120_000)
        now = 120_001
        assertTrue(d.expired())
    }

    @Test
    fun theHardCapHoldsEvenWhileWaiting() {
        val d = deadline()
        repeat(4) {
            d.beginWait(SignInDeadline.Wait.CODE, 120_000)
            now += 100_000
            d.endWait()
        }
        assertTrue(d.expired())
        assertEquals(0, d.remainingActiveMs())
    }

    @Test
    fun aSecondWaitClosesTheFirst() {
        val d = deadline()
        d.beginWait(SignInDeadline.Wait.CODE, 60_000)
        now = 30_000
        d.beginWait(SignInDeadline.Wait.APPROVAL, 120_000)
        now = 100_000
        d.endWait()
        assertEquals(180_000, d.remainingActiveMs())
    }
}
