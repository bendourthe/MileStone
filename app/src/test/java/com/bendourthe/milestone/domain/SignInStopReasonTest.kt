package com.bendourthe.milestone.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.9.0 Phase 1 (ADR-0012): which stops pause automatic sign-in, and how legacy pauses read. */
class SignInStopReasonTest {
    @Test
    fun onlyConsecutiveUnfinishedStopsCountTowardThePause() {
        assertEquals(1 to false, SignInStopReason.afterStop(0, SignInStopReason.UNFINISHED))
        assertEquals(2 to false, SignInStopReason.afterStop(1, SignInStopReason.UNFINISHED))
        assertEquals(3 to true, SignInStopReason.afterStop(2, SignInStopReason.UNFINISHED))
        // A missing code or a verification step between unfinished stops resets the streak and never pauses.
        assertEquals(0 to false, SignInStopReason.afterStop(2, SignInStopReason.OTHER))
        // A corrupt negative count still starts from zero.
        assertEquals(1 to false, SignInStopReason.afterStop(-4, SignInStopReason.UNFINISHED))
    }

    @Test
    fun aRefusalARobotCheckOrARejectedCodePausesAtOnce() {
        listOf(SignInStopReason.REFUSED, SignInStopReason.CHALLENGE, SignInStopReason.CODE_REJECTED).forEach {
            assertEquals(it.name, 0 to true, SignInStopReason.afterStop(0, it))
        }
    }

    private fun account(lastError: FailureReason?, recorded: SignInStopReason? = null) =
        LoyaltyAccount("amex", null, null, null, null, 1, 0, AccountStatus.ERROR, lastError, signInStopReason = recorded)

    @Test
    fun aLegacyPauseWithoutAReasonReadsAsRefusedUnlessTheErrorSaysOtherwise() {
        assertEquals(SignInStopReason.REFUSED, account(null).pauseReason)
        assertEquals(SignInStopReason.REFUSED, account(FailureReason.PasswordRefused).pauseReason)
        assertEquals(SignInStopReason.REFUSED, account(FailureReason.Timeout).pauseReason)
        assertEquals(SignInStopReason.UNFINISHED, account(FailureReason.SignInUnfinished).pauseReason)
        assertEquals(SignInStopReason.UNFINISHED, account(FailureReason.CodeMissing).pauseReason)
        assertEquals(SignInStopReason.CHALLENGE, account(FailureReason.ChallengeShown).pauseReason)
        // A recorded reason always wins over the last error.
        assertEquals(SignInStopReason.CHALLENGE, account(FailureReason.SignInUnfinished, SignInStopReason.CHALLENGE).pauseReason)
    }

    @Test
    fun theRobotCheckSurvivesTheStoredCodeRoundTrip() {
        assertEquals(FailureReason.ChallengeShown, FailureReason.fromCode(FailureReason.ChallengeShown.code))
        assertEquals(true, FailureReason.ChallengeShown.isSignInStop)
    }
}
