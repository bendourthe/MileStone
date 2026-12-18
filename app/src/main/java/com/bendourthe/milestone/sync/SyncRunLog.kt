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
     * A claim whose run never finished is given to the next caller: the process that held it ended mid-run. The
     * caller makes sure no scheduled run of its own process is still active.
     */
    suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean = { false }): Boolean

    /** Records that the run holding the claim for [periodStart] ended, so no later caller in the period runs it again. */
    suspend fun finishPeriod(periodStart: Long) {}

    /** Whether the period starting at [periodStart] was claimed by a run that finished; reading never claims. */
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
                    claimed < periodStart -> false
                    // Claimed but never finished: Android ended the process that ran it, so this caller runs it.
                    else -> prefs[FINISHED] == claimed
                }
                if (!taken) {
                    prefs[CLAIMED] = periodStart
                    prefs.remove(FINISHED)
                } else if (claimed == null) {
                    // Every account was tried this period before the log existed: the period counts as run.
                    prefs[CLAIMED] = periodStart
                    prefs[FINISHED] = periodStart
                }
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

    override suspend fun finishPeriod(periodStart: Long) {
        try {
            store.edit { prefs -> if (prefs[CLAIMED] == periodStart) prefs[FINISHED] = periodStart }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The claim stays unfinished, so the next app open runs the period once more.
            DiagnosticLog.w(TAG, "Scheduled refresh end not recorded: ${e.javaClass.simpleName}")
        }
    }

    override suspend fun isClaimed(periodStart: Long, now: Long): Boolean {
        val prefs = try { store.data.first() } catch (e: CancellationException) { throw e } catch (_: Exception) { return false }
        val claimed = prefs[CLAIMED] ?: return false
        return claimed <= now + MAX_CLOCK_BACK_MS && (claimed > now || (claimed >= periodStart && prefs[FINISHED] == claimed))
    }

    companion object {
        const val STORE_NAME = "sync_run_log"
        private const val TAG = "MileStoneSync"
        private val CLAIMED = longPreferencesKey("scheduled_period_claimed")
        private val FINISHED = longPreferencesKey("scheduled_period_finished")

        /** Longer than the longest schedule period (a month): a claim further ahead than this came from a wrong clock. */
        const val MAX_CLOCK_BACK_MS = 32L * 24 * 60 * 60 * 1000
    }
}
