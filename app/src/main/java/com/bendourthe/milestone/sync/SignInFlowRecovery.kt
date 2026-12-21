package com.bendourthe.milestone.sync

import android.content.SharedPreferences
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.data.credentials.AutoSignInStatus
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One recovery after a qualified flow revision; never resets an issuer password refusal or an ongoing stop. */
internal class SignInFlowRecovery(private val preferences: SharedPreferences, private val revision: Int = 4) {
    suspend fun prepare(accounts: List<LoyaltyAccount>, statuses: Map<String, AutoSignInStatus>,
                        unblock: suspend (String) -> Unit): Set<String> = withContext(Dispatchers.IO) {
        val recovered = mutableSetOf<String>()
        for (account in accounts) {
            val status = statuses[account.programId]?.takeIf { it.saved } ?: continue
            try {
                // Qualified Aeroplan and Delta session checks do not grant a password retry.
                val flowRevision = if (account.programId == "aeroplan" || account.programId == "delta") maxOf(revision, 5) else revision
                val accountAttention = account.programId == "aeroplan" &&
                    account.lastError == FailureReason.NeedsAttention && !status.blocked
                val deltaTimeout = account.programId == "delta" &&
                    account.lastError == FailureReason.Timeout && !status.blocked
                // Claim before releasing a stop; overlapping openings and failed attempts cannot repeat this revision.
                val previousRevision = synchronized(claimLock) {
                    val previous = preferences.getInt(account.programId, 0)
                    if (previous >= flowRevision) null
                    else if (preferences.edit().putInt(account.programId, flowRevision).commit()) previous else null
                } ?: continue
                val unfinishedUpdate = account.lastError == FailureReason.SignInUnfinished &&
                    (account.programId != "delta" || previousRevision < revision)
                // A pause for a refused password, a robot check or a rejected code is never lifted here (ADR-0012).
                val protectedPause = status.blocked && account.pauseReason != SignInStopReason.UNFINISHED
                if (account.status == AccountStatus.ERROR && !protectedPause && (unfinishedUpdate || accountAttention || deltaTimeout)) {
                    if (status.blocked) unblock(account.programId)
                    recovered += account.programId
                    DiagnosticLog.i("MileStoneSignIn", if (accountAttention || deltaTimeout) "${account.programId} startup selection: flow-update"
                        else "${account.programId} unfinished sign-in enabled once after flow update")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { DiagnosticLog.w("MileStoneSignIn", "${account.programId} flow-update recovery unavailable") }
        }
        recovered.toSet()
    }

    private companion object { val claimLock = Any() }
}
