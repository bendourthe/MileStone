package com.bendourthe.milestone.sync.background

import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.data.session.ReSignInClaim
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.SyncResult
import java.time.LocalDateTime

/**
 * Decides whether the keep-alive may sign a program in again after its session read landed on a sign-in page
 * (ADR-0012, D3 and D4). The checks without side effects run first; the session-end claim and the daily count each
 * record what they allow, so a refusal after the claim stores an outcome instead of leaving an attempt that reads as
 * interrupted.
 */
class BackgroundSignInPolicy(
    private val sessions: SessionStore,
    private val accounts: AccountRepository,
    /** A saved sign-in that is usable and not paused; the background never lifts a pause. */
    private val canSignInAutomatically: (programId: String) -> Boolean,
    private val now: () -> LocalDateTime = LocalDateTime::now,
    /** False once the current keep-alive run is past the point where it may start a new sign-in. */
    private val runMayStartSignIns: () -> Boolean = { true },
) {
    sealed interface Decision {
        data object Allowed : Decision

        /** The earlier attempt for this session end never finished; show it instead of trying again. */
        data object Interrupted : Decision

        data class Refused(val why: String) : Decision
    }

    suspend fun decide(programId: String): Decision {
        val decision = evaluate(programId)
        val label = when (decision) {
            Decision.Allowed -> "allowed"
            Decision.Interrupted -> "interrupted"
            is Decision.Refused -> "refused ${decision.why}"
        }
        DiagnosticLog.i(TAG, "$programId background sign-in $label")
        return decision
    }

    private suspend fun evaluate(programId: String): Decision {
        if (!canSignInAutomatically(programId)) return Decision.Refused("no-usable-sign-in")
        val time = now()
        if (isQuietHour(time.hour)) return Decision.Refused("quiet-hours")
        if (!runMayStartSignIns()) return Decision.Refused("run-window")
        var reused = false
        when (val claim = sessions.claimReSignIn(programId)) {
            ReSignInClaim.NoSession -> return Decision.Refused("no-session")
            is ReSignInClaim.AlreadyTried -> when (claim.outcome) {
                null, OUTCOME_STARTED -> {
                    sessions.recordReSignInOutcome(programId, OUTCOME_INTERRUPTED)
                    return Decision.Interrupted
                }
                // A claim that never typed anything (capped, late at admission, or the saved sign-in could not be opened)
                // still holds this session end.
                OUTCOME_CAPPED, OUTCOME_LATE, FailureReason.VaultUnavailable.code -> reused = true
                else -> return Decision.Refused("already-tried")
            }
            ReSignInClaim.Claimed -> Unit
        }
        if (!accounts.countBackgroundSignIn(programId, time.toLocalDate().toEpochDay(), MAX_PER_DAY)) {
            sessions.recordReSignInOutcome(programId, OUTCOME_CAPPED)
            return Decision.Refused("daily-cap")
        }
        // The old outcome would allow yet another attempt if this one is cut off after typing the password.
        if (reused) sessions.recordReSignInOutcome(programId, OUTCOME_STARTED)
        return Decision.Allowed
    }

    /**
     * Re-checked when the sign-in reaches its lane: a wait behind other sign-ins can end in quiet hours or after the
     * run's window. False stores [OUTCOME_LATE], which leaves this session end to a later run (ADR-0012).
     */
    suspend fun stillAllowedAtAdmission(programId: String): Boolean {
        if (!isQuietHour(now().hour) && runMayStartSignIns()) return true
        DiagnosticLog.i(TAG, "$programId background sign-in refused at admission")
        sessions.recordReSignInOutcome(programId, OUTCOME_LATE)
        return false
    }

    /** Stores how an allowed attempt ended. Not called on cancellation, so an attempt cut off stays unfinished. */
    suspend fun finished(programId: String, result: SyncResult) {
        val outcome = when (result) {
            is SyncResult.Success -> "success"
            is SyncResult.Failure -> result.reason.code
            SyncResult.NeedsReconnect -> "signed-out"
            SyncResult.Unsupported -> "unsupported"
        }
        sessions.recordReSignInOutcome(programId, outcome)
    }

    companion object {
        private const val TAG = "MileStoneSync"
        const val MAX_PER_DAY = 3
        const val QUIET_FROM_HOUR = 22
        const val QUIET_UNTIL_HOUR = 7

        /** How long after a keep-alive run starts it may still start a sign-in, below the service time limit. */
        const val RUN_SIGN_IN_WINDOW_MS = 20 * 60_000L
        const val OUTCOME_INTERRUPTED = "interrupted"
        const val OUTCOME_STARTED = "started"
        const val OUTCOME_CAPPED = "daily-cap"
        const val OUTCOME_LATE = "late-at-admission"

        fun isQuietHour(hour: Int): Boolean = hour >= QUIET_FROM_HOUR || hour < QUIET_UNTIL_HOUR
    }
}
