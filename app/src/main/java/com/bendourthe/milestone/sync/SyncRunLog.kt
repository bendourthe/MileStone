package com.bendourthe.milestone.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.bendourthe.milestone.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Decides, once per schedule period, whether the scheduled refresh (the alarm or the app-open catch-up) runs
 * (ADR-0013). Only the first claim of a period wins; every other caller starts nothing.
 */
interface SyncRunLog {
    /**
     * Claims the period starting at [periodStart]. [coveredWithoutClaim] answers, for a first run after an upgrade
     * with no stored claim, whether every account was already tried in this period; then the period counts as claimed.
     */
    suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean = { false }): Boolean

    /** Whether the period starting at [periodStart] was already claimed; reading never claims. */
    suspend fun isClaimed(periodStart: Long, now: Long): Boolean

    companion object {
        /** No record: every claim succeeds. For tests and callers that do not limit scheduled runs. */
        val UNLIMITED = object : SyncRunLog {
            override suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean) = true
            override suspend fun isClaimed(periodStart: Long, now: Long) = false
        }
    }
}

/** [SyncRunLog] in its own DataStore file, separate from the user's settings; one `edit` decides each claim. */
class DataStoreSyncRunLog(private val store: DataStore<Preferences>) : SyncRunLog {
    override suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean): Boolean {
        // Read before the edit: the transform must stay free of suspending reads of other stores.
        val covered = if (store.data.first()[CLAIMED] == null) coveredWithoutClaim() else false
        var won = false
        return try {
            store.edit { prefs ->
                val claimed = prefs[CLAIMED]
                val taken = when {
                    claimed == null -> covered
                    // A claim more than the longest period ahead was made under a wrong clock: it is replaced.
                    claimed > now + MAX_CLOCK_BACK_MS -> false
                    // A claim later than now means the clock moved back: the period counts as claimed.
                    claimed > now -> true
                    else -> claimed >= periodStart
                }
                prefs[CLAIMED] = if (taken) maxOf(claimed ?: periodStart, periodStart) else periodStart
                won = !taken
            }
            won
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A write that failed starts no run; the next opportunity tries to claim again.
            DiagnosticLog.w(TAG, "Scheduled refresh not claimed: ${e.javaClass.simpleName}")
            false
        }
    }

    override suspend fun isClaimed(periodStart: Long, now: Long): Boolean {
        val claimed = try { store.data.first()[CLAIMED] } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return claimed != null && claimed <= now + MAX_CLOCK_BACK_MS && (claimed > now || claimed >= periodStart)
    }

    companion object {
        const val STORE_NAME = "sync_run_log"
        private const val TAG = "MileStoneSync"
        private val CLAIMED = longPreferencesKey("scheduled_period_claimed")

        /** Longer than the longest schedule period (a month): a claim further ahead than this came from a wrong clock. */
        const val MAX_CLOCK_BACK_MS = 32L * 24 * 60 * 60 * 1000
    }
}
