package com.bendourthe.milestone.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.bendourthe.milestone.data.credentials.AutoSignInStatus
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SignInFlowRecoveryTest {
    private val preferences = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("fixture-flow-${UUID.randomUUID()}", Context.MODE_PRIVATE)
    private val account = LoyaltyAccount("amex", null, null, null, 1, 3, 0, AccountStatus.ERROR, FailureReason.SignInUnfinished)
    private val blocked = mapOf("amex" to AutoSignInStatus(true, true, true))

    @Test fun aCurrentDeltaCredentialStopIsNotReleasedByTheSessionOnlyUpgrade() = runBlocking {
        preferences.edit().putInt("delta", 4).commit()
        val stopped = account.copy(programId = "delta", lastError = FailureReason.SignInUnfinished)
        val statuses = mapOf("delta" to AutoSignInStatus(true, true, true))
        val calls = mutableListOf<String>()
        val recovered = SignInFlowRecovery(preferences).prepare(listOf(stopped), statuses) { calls += it }
        assertTrue("A session-only update cannot retry a current credential stop", recovered.isEmpty())
        assertTrue("Credential unblock must not be invoked", calls.isEmpty())
        assertEquals(5, preferences.getInt("delta", 0))
    }

    @Test fun anOlderDeltaCredentialFlowRetainsItsPreviouslyQualifiedRecovery() = runBlocking {
        preferences.edit().putInt("delta", 3).commit()
        val stopped = account.copy(programId = "delta", lastError = FailureReason.SignInUnfinished)
        val statuses = mapOf("delta" to AutoSignInStatus(true, true, true))
        val calls = mutableListOf<String>()
        val recovery = SignInFlowRecovery(preferences)
        assertEquals(setOf("delta"), recovery.prepare(listOf(stopped), statuses) { calls += it })
        assertTrue(recovery.prepare(listOf(stopped), statuses) { calls += it }.isEmpty())
        assertEquals(listOf("delta"), calls)
    }

    @Test fun anOlderDeltaTimeoutGetsOneSessionProbeWithoutReleasingCredentials() = runBlocking {
        preferences.edit().putInt("delta", 4).commit()
        val delta = account.copy(programId = "delta", lastError = FailureReason.Timeout)
        val statuses = mapOf("delta" to AutoSignInStatus(true, false, false))
        val recovery = SignInFlowRecovery(preferences)
        assertEquals(setOf("delta"), recovery.prepare(listOf(delta), statuses) { error("No credential stop may be cleared") })
        assertTrue(recovery.prepare(listOf(delta), statuses) { error("No credential stop may be cleared") }.isEmpty())
        assertEquals(5, preferences.getInt("delta", 0))
    }

    @Test fun theDeltaTimeoutUpdateDoesNotReleaseBlockedOrUnrelatedTimeouts() = runBlocking {
        val delta = account.copy(programId = "delta", lastError = FailureReason.Timeout)
        val other = account.copy(lastError = FailureReason.Timeout)
        val recovery = SignInFlowRecovery(preferences)
        val statuses = mapOf("delta" to AutoSignInStatus(true, true, true), "amex" to AutoSignInStatus(true, false, false))
        val calls = mutableListOf<String>()
        assertTrue(recovery.prepare(listOf(delta, other), statuses) { calls += it }.isEmpty())
        assertTrue("Blocked and unrelated timeouts must not release credentials", calls.isEmpty())
        assertTrue(recovery.prepare(listOf(delta), mapOf("delta" to AutoSignInStatus(true, false, false))) { calls += it }.isEmpty())
        assertTrue("A claimed revision must not release credentials later", calls.isEmpty())
    }

    @Test fun healthyDeltaAndPasswordRefusalsDoNotBecomeUpdateRetries() = runBlocking {
        val recovery = SignInFlowRecovery(preferences)
        val statuses = mapOf("delta" to AutoSignInStatus(true, false, false))
        val healthy = account.copy(programId = "delta", status = AccountStatus.CONNECTED, lastError = null)
        val calls = mutableListOf<String>()
        assertTrue(recovery.prepare(listOf(healthy), statuses) { calls += it }.isEmpty())
        assertTrue(recovery.prepare(listOf(healthy.copy(status = AccountStatus.ERROR, lastError = FailureReason.PasswordRefused)), statuses) { calls += it }.isEmpty())
        assertTrue("Healthy sessions and password refusals must not release credentials", calls.isEmpty())
    }

    @Test fun anOlderAeroplanAccountAttentionGetsOneQualifiedSessionRecovery() = runBlocking {
        preferences.edit().putInt("aeroplan", 4).commit()
        val aeroplan = account.copy(programId = "aeroplan", lastError = FailureReason.NeedsAttention)
        val statuses = mapOf("aeroplan" to AutoSignInStatus(true, false, true))
        val recovery = SignInFlowRecovery(preferences)
        assertEquals(setOf("aeroplan"), recovery.prepare(listOf(aeroplan), statuses) { error("No stop may be cleared") })
        assertTrue(recovery.prepare(listOf(aeroplan), statuses) { error("No stop may be cleared") }.isEmpty())
        assertEquals(5, preferences.getInt("aeroplan", 0))
    }

    @Test fun theAeroplanUpgradeDoesNotReleaseCredentialStopsOrOtherProgramsAttention() = runBlocking {
        val stopped = account.copy(programId = "aeroplan", lastError = FailureReason.NeedsAttention)
        val other = account.copy(lastError = FailureReason.NeedsAttention)
        val statuses = blocked + ("aeroplan" to AutoSignInStatus(true, true, true))
        val recovery = SignInFlowRecovery(preferences)
        assertTrue(recovery.prepare(listOf(stopped, other), statuses) { error("No stop may be cleared") }.isEmpty())
        assertTrue(recovery.prepare(listOf(stopped), mapOf("aeroplan" to AutoSignInStatus(true, false, true))) { error("No stop may be cleared") }.isEmpty())
    }

    @Test fun anOlderUnfinishedStopIsReleasedOnlyOnce() = runBlocking {
        val calls = mutableListOf<String>(); val recovery = SignInFlowRecovery(preferences)
        recovery.prepare(listOf(account), blocked) { calls += it }
        recovery.prepare(listOf(account), blocked) { calls += it }
        assertEquals(listOf("amex"), calls)
    }
    @Test fun passwordRefusalsAreNeverReleasedAndCannotBecomeAnUpgradeRetryLater() = runBlocking {
        val calls = mutableListOf<String>(); val recovery = SignInFlowRecovery(preferences)
        recovery.prepare(listOf(account.copy(lastError = FailureReason.PasswordRefused)), blocked) { calls += it }
        recovery.prepare(listOf(account), blocked) { calls += it }
        assertTrue(calls.isEmpty())
    }
    @Test fun healthyOrUnsavedSignInsAreNotUnblocked() = runBlocking {
        val calls = mutableListOf<String>(); val recovery = SignInFlowRecovery(preferences)
        recovery.prepare(listOf(account), mapOf("amex" to AutoSignInStatus(false, true, true))) { calls += it }
        recovery.prepare(listOf(account.copy(status = AccountStatus.CONNECTED, lastError = null)), blocked) { calls += it }
        recovery.prepare(listOf(account), blocked) { calls += it }
        assertTrue(calls.isEmpty())
    }
    @Test fun aFailedRecoveryIsNotRepeatedAndANewerRevisionIsNotDowngraded() = runBlocking {
        var calls = 0; val recovery = SignInFlowRecovery(preferences)
        recovery.prepare(listOf(account), blocked) { calls++; error("Synthetic storage failure") }
        recovery.prepare(listOf(account), blocked) { calls++ }
        assertEquals(1, calls)
        preferences.edit().putInt("amex", 9).commit()
        recovery.prepare(listOf(account), blocked) { calls++ }
        assertEquals(1, calls); assertEquals(9, preferences.getInt("amex", 0))
    }
    @Test fun theCurrentFlowReturnsAnOlderUnfinishedStopOnlyOnce() = runBlocking {
        preferences.edit().putInt("amex", 2).commit()
        val calls = mutableListOf<String>()
        val recovery = SignInFlowRecovery(preferences)
        assertEquals(setOf("amex"), recovery.prepare(listOf(account), blocked) { calls += it })
        assertTrue(recovery.prepare(listOf(account), blocked) { calls += it }.isEmpty())
        assertEquals(listOf("amex"), calls)
        assertEquals(4, preferences.getInt("amex", 0))
    }

    @Test fun anOlderUnblockedUnfinishedStateGetsOneUpdatedAttemptWithoutClearingAnotherStop() = runBlocking {
        preferences.edit().putInt("amex", 3).commit()
        val recovery = SignInFlowRecovery(preferences)
        val statuses = mapOf("amex" to AutoSignInStatus(true, false, false))
        assertEquals(setOf("amex"), recovery.prepare(listOf(account), statuses) { error("Already unblocked") })
        assertTrue(recovery.prepare(listOf(account), statuses) { error("Already unblocked") }.isEmpty())
    }

}
