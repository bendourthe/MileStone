package com.bendourthe.milestone.sync.background

import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.sync.background.BackgroundSignInPolicy.Decision
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class BackgroundSignInPolicyTest {
    private val sessions = FakeSessions()
    private val accounts = FakeAccounts().apply {
        accounts.value = listOf(LoyaltyAccount("amex", 1_000, null, 1, 1, 0, 0, AccountStatus.CONNECTED, null))
    }
    private var time = LocalDateTime.of(2026, 12, 16, 10, 0)
    private var usable = true
    private var runOpen = true
    private val policy = BackgroundSignInPolicy(sessions, accounts, { usable }, { time }, { runOpen })

    private suspend fun newSession(atMs: Long) = sessions.markConnected("amex", atMs)

    @Test
    fun oneAttemptPerSessionEndThenANewSessionAllowsTheNext() = runTest {
        newSession(1)
        assertEquals(Decision.Allowed, policy.decide("amex"))
        policy.finished("amex", SyncResult.Failure(FailureReason.SignInUnfinished))
        assertEquals(Decision.Refused("already-tried"), policy.decide("amex"))
        newSession(2)
        assertEquals(Decision.Allowed, policy.decide("amex"))
    }

    @Test
    fun aSavedSignInThePhoneCouldNotOpenLeavesTheSessionEndToALaterRun() = runTest {
        newSession(1)
        assertEquals(Decision.Allowed, policy.decide("amex"))
        policy.finished("amex", SyncResult.Failure(FailureReason.VaultUnavailable))
        assertEquals(Decision.Allowed, policy.decide("amex"))
        // The process ended during that second attempt: the password may have been typed, so there is no third.
        assertEquals(Decision.Interrupted, policy.decide("amex"))
        assertEquals(Decision.Refused("already-tried"), policy.decide("amex"))
    }

    @Test
    fun anAttemptThatNeverFinishedIsShownAsInterruptedOnceAndNeverTriedAgain() = runTest {
        newSession(1)
        assertEquals(Decision.Allowed, policy.decide("amex"))
        // The process ended before finished() ran.
        assertEquals(Decision.Interrupted, policy.decide("amex"))
        assertEquals(Decision.Refused("already-tried"), policy.decide("amex"))
    }

    @Test
    fun aFourthAttemptInADayIsRefusedAndTheNextDayStartsOver() = runTest {
        for (session in 1L..3L) {
            newSession(session)
            assertEquals(Decision.Allowed, policy.decide("amex"))
            policy.finished("amex", SyncResult.Success(1_000))
        }
        newSession(4)
        assertEquals(Decision.Refused("daily-cap"), policy.decide("amex"))
        // The capped claim records an outcome, so it never reads as interrupted, and it still holds this session end.
        assertEquals("daily-cap", sessions.records["amex"]?.reSignInOutcome)
        assertEquals(Decision.Refused("daily-cap"), policy.decide("amex"))
        // The next day the same session end may be tried: the cap never used up the attempt.
        time = time.plusDays(1)
        assertEquals(Decision.Allowed, policy.decide("amex"))
    }

    @Test
    fun aSignInThatReachesItsLaneInQuietHoursIsRefusedAndLeftForALaterRun() = runTest {
        newSession(1)
        time = time.withHour(21).withMinute(59)
        assertEquals(Decision.Allowed, policy.decide("amex"))
        time = time.withHour(22).withMinute(0)
        assertEquals(false, policy.stillAllowedAtAdmission("amex"))
        assertEquals(BackgroundSignInPolicy.OUTCOME_LATE, sessions.records["amex"]?.reSignInOutcome)
        // Not interrupted, not used up: the next morning may try this session end.
        time = time.plusDays(1).withHour(8)
        assertEquals(Decision.Allowed, policy.decide("amex"))
    }

    @Test
    fun quietHoursRunFromTenAtNightToSevenInTheMorning() = runTest {
        newSession(1)
        for ((hour, minute) in listOf(22 to 0, 23 to 0, 2 to 30, 6 to 59)) {
            time = time.withHour(hour).withMinute(minute)
            assertEquals("at $hour:$minute", Decision.Refused("quiet-hours"), policy.decide("amex"))
        }
        // Nothing was claimed during quiet hours, so the morning may still try this session end.
        assertNull(sessions.records["amex"]?.reSignInForConnectedAt)
        time = time.withHour(7).withMinute(0)
        assertEquals(Decision.Allowed, policy.decide("amex"))
    }

    @Test
    fun aPausedOrMissingSignInAndALateRunNeverClaimTheSessionEnd() = runTest {
        newSession(1)
        usable = false
        assertEquals(Decision.Refused("no-usable-sign-in"), policy.decide("amex"))
        usable = true
        runOpen = false
        assertEquals(Decision.Refused("run-window"), policy.decide("amex"))
        assertNull(sessions.records["amex"]?.reSignInForConnectedAt)
        runOpen = true
        assertEquals(Decision.Allowed, policy.decide("amex"))
    }

    @Test
    fun aProgramWithoutASessionRecordIsNeverSignedInFromTheBackground() = runTest {
        assertEquals(Decision.Refused("no-session"), policy.decide("amex"))
    }
}
