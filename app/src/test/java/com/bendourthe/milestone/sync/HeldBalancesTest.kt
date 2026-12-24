package com.bendourthe.milestone.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.bendourthe.milestone.sync.HeldBalance.Decision
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException

/** The limits of ADR-0014 on applying a read more than 90 percent below the saved balance. */
@RunWith(RobolectricTestRunner::class)
class HeldBalancesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val start = 1_000_000_000L
    private val first = HeldBalance(120, start, "run-1")

    private fun later(ms: Long, value: Long = 120, run: String = "run-2") = HeldBalance(value, start + ms, run)

    private fun held(scope: TestScope) =
        DataStoreHeldBalances(PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { tmp.root.resolve("held.preferences_pb") })

    @Test
    fun theFirstLowReadIsHeld() = assertEquals(Decision.HELD to first, HeldBalance.decide(null, first))

    @Test
    fun theSameValueFromALaterRunIsAppliedOnlyInsideItsWindow() {
        val hour = HeldBalance.MIN_CONFIRM_MS
        val week = HeldBalance.MAX_CONFIRM_MS
        assertEquals(Decision.HELD, HeldBalance.decide(first, later(hour - 1)).first)
        assertEquals(Decision.APPLIED, HeldBalance.decide(first, later(hour)).first)
        assertEquals(Decision.APPLIED, HeldBalance.decide(first, later(week)).first)
        assertEquals(Decision.EXPIRED to later(week + 1), HeldBalance.decide(first, later(week + 1)))
    }

    @Test
    fun anEarlyRepeatKeepsTheFirstReadTimeSoFrequentReadsStillConfirm() {
        assertEquals(first, HeldBalance.decide(first, later(15 * 60_000L)).second)
    }

    @Test
    fun theSameRunNeverConfirmsItself() {
        assertEquals(Decision.HELD, HeldBalance.decide(first, later(HeldBalance.MIN_CONFIRM_MS, run = "run-1")).first)
    }

    @Test
    fun aDifferentValueReplacesTheHold() {
        val other = later(HeldBalance.MIN_CONFIRM_MS, value = 90)
        assertEquals(Decision.HELD to other, HeldBalance.decide(first, other))
    }

    @Test
    fun zeroIsNeverApplied() {
        val zero = first.copy(value = 0)
        assertEquals(Decision.HELD, HeldBalance.decide(zero, later(HeldBalance.MIN_CONFIRM_MS * 2, value = 0)).first)
    }

    @Test
    fun aClockMovedBackStartsTheWaitAgain() {
        val back = later(-1)
        assertEquals(Decision.HELD to back, HeldBalance.decide(first, back))
    }

    @Test
    fun anUnreadableRecordCountsAsNone() {
        for (value in listOf(null, "", "120", "x|1|run", "120|x|run", "120|1|", "1|2|3|4")) assertNull(value, HeldBalance.decode(value))
        assertEquals(first, HeldBalance.decode(first.encode()))
    }

    @Test
    fun anAppliedDropIsRememberedForTheTileUntilTheProgramIsForgotten() = runTest(UnconfinedTestDispatcher()) {
        val held = held(this)
        held.check("p1", first)
        assertEquals(Decision.APPLIED, held.check("p1", later(HeldBalance.MIN_CONFIRM_MS)))
        held.applied("p1", start + 5)
        assertEquals(mapOf("p1" to start + 5), held.appliedAt.first())
        // The hold ended with the write, so the same value is a first read again.
        assertEquals(Decision.HELD, held.check("p1", later(HeldBalance.MIN_CONFIRM_MS * 3)))
        held.forget("p1")
        assertEquals(emptyMap<String, Long>(), held.appliedAt.first())
    }

    @Test
    fun aClearedHoldConfirmsNothing() = runTest(UnconfinedTestDispatcher()) {
        val held = held(this)
        held.check("p1", first)
        held.clear("p1")
        assertEquals(Decision.HELD, held.check("p1", later(HeldBalance.MIN_CONFIRM_MS)))
    }

    @Test
    fun aStoreThatCannotBeWrittenKeepsTheOldBalance() = runTest {
        val broken = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("disk") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = throw IOException("disk")
        }
        val held = DataStoreHeldBalances(broken)
        assertEquals(Decision.HELD, held.check("p1", later(HeldBalance.MIN_CONFIRM_MS)))
        assertEquals(emptyMap<String, Long>(), held.appliedAt.first())
    }
}
