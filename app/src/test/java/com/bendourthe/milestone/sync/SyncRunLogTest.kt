package com.bendourthe.milestone.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncRunLogTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val period = 1_000_000L
    private val now = period + 3_600_000L

    private fun log(scope: TestScope) =
        DataStoreSyncRunLog(PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { tmp.root.resolve("run.preferences_pb") })

    @Test
    fun onlyTheFirstClaimOfAPeriodWinsAndTheNextPeriodCanBeClaimed() = runTest(UnconfinedTestDispatcher()) {
        val log = log(this)
        assertFalse(log.isClaimed(period, now))
        assertTrue(log.claimPeriod(period, now))
        assertFalse(log.claimPeriod(period, now + 60_000))
        assertTrue(log.isClaimed(period, now))
        val next = period + 86_400_000L
        assertTrue(log.claimPeriod(next, next + 1))
    }

    @Test
    fun twoCallersClaimingAtOnceGetOneSuccess() = runTest(UnconfinedTestDispatcher()) {
        val log = log(this)
        // The alarm and an app-open catch-up asking in the same moment.
        val results = (1..2).map { async { log.claimPeriod(period, now) } }.awaitAll()
        assertEquals(1, results.count { it })
    }

    @Test
    fun anUpgradeWithNoStoredClaimCountsAsClaimedOnlyWhenEveryAccountWasTriedThisPeriod() = runTest(UnconfinedTestDispatcher()) {
        val covered = log(this)
        assertFalse(covered.claimPeriod(period, now) { true })
        assertTrue(covered.isClaimed(period, now))
    }

    @Test
    fun anUpgradeWithAnAccountNotTriedThisPeriodRunsTheCatchUp() = runTest(UnconfinedTestDispatcher()) {
        assertTrue(log(this).claimPeriod(period, now) { false })
    }

    @Test
    fun aClaimLaterThanNowMeansTheClockMovedBackAndCountsAsClaimed() = runTest(UnconfinedTestDispatcher()) {
        val log = log(this)
        assertTrue(log.claimPeriod(period, now))
        // The phone's clock moved back to before the stored claim.
        val earlier = period - 86_400_000L
        assertFalse(log.claimPeriod(earlier, earlier + 1))
        assertTrue(log.isClaimed(earlier, earlier + 1))
    }

    @Test
    fun aClaimMadeUnderAClockMonthsAheadDoesNotBlockLaterPeriods() = runTest(UnconfinedTestDispatcher()) {
        val log = log(this)
        val ahead = period + 90 * 86_400_000L
        assertTrue(log.claimPeriod(ahead, ahead + 1))
        // The clock is corrected: the stored claim is beyond any period, so it came from the wrong clock.
        assertFalse(log.isClaimed(period, now))
        assertTrue(log.claimPeriod(period, now))
        assertTrue(log.isClaimed(period, now))
        assertFalse(log.claimPeriod(period, now))
    }
}
