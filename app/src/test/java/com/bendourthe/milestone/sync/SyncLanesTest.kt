package com.bendourthe.milestone.sync

import com.bendourthe.milestone.sync.SyncLanes.Kind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SyncLanesTest {
    private val started = mutableListOf<String>()

    private fun TestScope.lanes() = SyncLanes { testScheduler.currentTime }

    /** Starts one step that records its start and runs for [workMs]. */
    private fun TestScope.step(lanes: SyncLanes, name: String, program: String, kind: Kind, workMs: Long,
        priority: Int = 0, onQueued: () -> Unit = {}): Job = launch {
        lanes.run(program, kind, priority = priority, onQueued = onQueued) {
            started += name
            delay(workMs)
        }
    }

    @Test
    fun sessionReadsAndSignInsStartAtOnceWhileBothLongReadsRunForEightMinutes() = runTest {
        val lanes = lanes()
        step(lanes, "benefits-A", "A", Kind.LONG_READ, 480_000)
        step(lanes, "offers-A", "A", Kind.LONG_READ, 480_000)
        runCurrent()
        step(lanes, "read-B", "B", Kind.SESSION_READ, 1_000)
        step(lanes, "read-C", "C", Kind.SESSION_READ, 1_000)
        step(lanes, "sign-in-D", "D", Kind.SIGN_IN, 1_000)
        step(lanes, "user-E", "E", Kind.USER_SIGN_IN, 1_000)
        runCurrent()
        assertEquals(listOf("benefits-A", "offers-A", "read-B", "read-C", "sign-in-D", "user-E"), started)
        advanceTimeBy(1_001)
        assertEquals(1_001L, testScheduler.currentTime)
    }

    @Test
    fun threeBackgroundSignInsTakeTurnsBesideALongReadAndNeverWaitForIt() = runTest {
        val lanes = lanes()
        val long = step(lanes, "benefits-A", "A", Kind.LONG_READ, 480_000)
        val signIns = listOf("B", "C", "D").map { step(lanes, "sign-in-$it", it, Kind.SIGN_IN, 60_000) }
        signIns.forEach { it.join() }
        assertEquals(180_000L, testScheduler.currentTime)
        assertTrue(long.isActive)
        long.cancel()
    }

    @Test
    fun aUserSignInStartsBeforeQueuedBackgroundSignIns() = runTest {
        val lanes = lanes()
        step(lanes, "bg-B", "B", Kind.SIGN_IN, 60_000)
        step(lanes, "bg-C", "C", Kind.SIGN_IN, 60_000)
        step(lanes, "bg-D", "D", Kind.SIGN_IN, 60_000)
        runCurrent()
        step(lanes, "user-E", "E", Kind.USER_SIGN_IN, 1_000)
        runCurrent()
        // The reserved slot is free: the user's sign-in does not queue behind C and D.
        assertEquals(listOf("bg-B", "user-E"), started)
        step(lanes, "user-F", "F", Kind.USER_SIGN_IN, 1_000)
        advanceTimeBy(1_001)
        // When E ends, the waiting user sign-in F goes before the queued background C.
        assertEquals(listOf("bg-B", "user-E", "user-F"), started)
        advanceUntilIdle()
        assertEquals(listOf("bg-B", "user-E", "user-F", "bg-C", "bg-D"), started)
    }

    @Test
    fun queuedBackgroundSignInsRunTapFreeProgramsFirstThenInArrivalOrder() = runTest {
        val lanes = lanes()
        step(lanes, "first", "A", Kind.SIGN_IN, 1_000)
        runCurrent()
        step(lanes, "approval-B", "B", Kind.SIGN_IN, 1_000, priority = 1)
        step(lanes, "text-C", "C", Kind.SIGN_IN, 1_000)
        step(lanes, "text-D", "D", Kind.SIGN_IN, 1_000)
        advanceUntilIdle()
        assertEquals(listOf("first", "text-C", "text-D", "approval-B"), started)
    }

    @Test
    fun aSignInWaitingForItsOwnProgramsStepHoldsNoSignInSlot() = runTest {
        val lanes = lanes()
        step(lanes, "read-A", "A", Kind.SESSION_READ, 30_000)
        runCurrent()
        var queued = 0
        step(lanes, "sign-in-A", "A", Kind.SIGN_IN, 1_000, onQueued = { queued++ })
        runCurrent()
        // A's sign-in waits for A's read; B's background sign-in still gets the only background slot.
        step(lanes, "sign-in-B", "B", Kind.SIGN_IN, 1_000)
        runCurrent()
        assertEquals(listOf("read-A", "sign-in-B"), started)
        assertEquals(1, queued)
        advanceUntilIdle()
        assertEquals(listOf("read-A", "sign-in-B", "sign-in-A"), started)
    }

    @Test
    fun aCancelledWaiterLeavesItsQueueAndTheSlotPassesOn() = runTest {
        val lanes = lanes()
        step(lanes, "bg-A", "A", Kind.SIGN_IN, 10_000)
        runCurrent()
        val cancelled = step(lanes, "bg-B", "B", Kind.SIGN_IN, 10_000)
        step(lanes, "bg-C", "C", Kind.SIGN_IN, 10_000)
        runCurrent()
        cancelled.cancel()
        advanceUntilIdle()
        assertEquals(listOf("bg-A", "bg-C"), started)
        assertEquals(20_000L, testScheduler.currentTime)
    }

    @Test
    fun everyMixOfStepsAndProgramsFinishesWithoutDeadlock() = runTest {
        val lanes = lanes()
        val kinds = Kind.entries
        val jobs = (0 until 60).map { i ->
            step(lanes, "s$i", listOf("A", "B", "C")[i % 3], kinds[(i * 7) % kinds.size], workMs = 1_000L + (i % 5) * 500,
                priority = i % 2)
        }
        // Cancel a few at different points so permits are also released through cancellation.
        advanceTimeBy(1_500)
        jobs.filterIndexed { i, _ -> i % 11 == 0 }.forEach { it.cancel() }
        advanceUntilIdle()
        assertTrue(jobs.none { it.isActive })
        // Every step that was not cancelled ran.
        assertEquals(60 - jobs.indices.count { it % 11 == 0 && "s$it" !in started }, started.size)
    }
}
