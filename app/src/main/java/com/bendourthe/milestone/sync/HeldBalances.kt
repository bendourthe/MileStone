package com.bendourthe.milestone.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bendourthe.milestone.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** A read more than 90 percent below the saved balance, kept until a later refresh run confirms it (ADR-0014). */
data class HeldBalance(val value: Long, val readAtMs: Long, val runId: String) {
    enum class Decision(val logName: String) {
        /** Kept, or kept waiting: the saved balance stays. */
        HELD("held"),

        /** The older held read was too old to confirm anything; this read starts a new hold. */
        EXPIRED("expired"),
        APPLIED("applied"),
    }

    internal fun encode(): String = "$value|$readAtMs|$runId"

    companion object {
        const val MIN_CONFIRM_MS = 60 * 60_000L
        const val MAX_CONFIRM_MS = 7L * 24 * 60 * 60_000

        /** Null for a missing or unreadable record, which makes the next low read a first one. */
        internal fun decode(value: String?): HeldBalance? {
            val parts = value?.split("|") ?: return null
            if (parts.size != 3 || parts[2].isEmpty()) return null
            return HeldBalance(parts[0].toLongOrNull() ?: return null, parts[1].toLongOrNull() ?: return null, parts[2])
        }

        /** What to do with the low [read] given the [held] one, and the record to keep when it is not applied. */
        fun decide(held: HeldBalance?, read: HeldBalance): Pair<Decision, HeldBalance> {
            if (held == null || held.value != read.value) return Decision.HELD to read
            val age = read.readAtMs - held.readAtMs
            return when {
                // The clock moved back: the held time proves nothing, so waiting starts again.
                age < 0 -> Decision.HELD to read
                age > MAX_CONFIRM_MS -> Decision.EXPIRED to read
                // The first read's time stays, so frequent reads cannot postpone the confirmation for ever.
                age < MIN_CONFIRM_MS || held.runId == read.runId || read.value == 0L -> Decision.HELD to held
                else -> Decision.APPLIED to held
            }
        }
    }
}

/** Keeps [HeldBalance] records and remembers which drops were applied, so the tile can say so (ADR-0014). */
interface HeldBalances {
    /** Records or confirms a low read. [HeldBalance.Decision.APPLIED] only allows the write; [applied] reports it done. */
    suspend fun check(programId: String, read: HeldBalance): HeldBalance.Decision

    /** The confirmed drop was saved as the program's balance. */
    suspend fun applied(programId: String, nowMs: Long)

    /** Drops the held read: a plausible read or an attended sign-in replaced it. */
    suspend fun clear(programId: String)

    /** Forgets everything about the program, for sign-out and removal. */
    suspend fun forget(programId: String)

    companion object {
        /** Holds nothing and never confirms: every low read is refused, as before ADR-0014. */
        val NONE = object : HeldBalances {
            override suspend fun check(programId: String, read: HeldBalance) = HeldBalance.Decision.HELD
            override suspend fun applied(programId: String, nowMs: Long) = Unit
            override suspend fun clear(programId: String) = Unit
            override suspend fun forget(programId: String) = Unit
        }
    }
}

/** [HeldBalances] in its own DataStore file on this phone, separate from the user's settings and never backed up. */
class DataStoreHeldBalances(private val store: DataStore<Preferences>) : HeldBalances {
    /** When each program's last confirmed drop was applied. */
    val appliedAt: Flow<Map<String, Long>> = store.data
        .map { prefs ->
            prefs.asMap().entries.mapNotNull { (key, value) ->
                if (key.name.startsWith(APPLIED) && value is Long) key.name.removePrefix(APPLIED) to value else null
            }.toMap()
        }
        .catch { error -> DiagnosticLog.w(TAG, "Applied drops unreadable: ${error.javaClass.simpleName}"); emit(emptyMap()) }

    override suspend fun check(programId: String, read: HeldBalance): HeldBalance.Decision {
        var decision = HeldBalance.Decision.HELD
        val saved = write(programId) { prefs ->
            val (next, keep) = HeldBalance.decide(HeldBalance.decode(prefs[held(programId)]), read)
            prefs[held(programId)] = keep.encode()
            decision = next
        }
        // Without a saved record nothing can be confirmed, so the old balance stays.
        if (!saved) return HeldBalance.Decision.HELD
        if (decision != HeldBalance.Decision.APPLIED) DiagnosticLog.i(TAG, "$programId large drop ${decision.logName}")
        return decision
    }

    override suspend fun applied(programId: String, nowMs: Long) {
        write(programId) { it.remove(held(programId)); it[appliedKey(programId)] = nowMs }
        DiagnosticLog.i(TAG, "$programId large drop ${HeldBalance.Decision.APPLIED.logName}")
    }

    override suspend fun clear(programId: String) {
        var cleared = false
        write(programId) { cleared = it.remove(held(programId)) != null }
        if (cleared) DiagnosticLog.i(TAG, "$programId large drop cleared")
    }

    override suspend fun forget(programId: String) {
        clear(programId)
        write(programId) { it.remove(appliedKey(programId)) }
    }

    private suspend fun write(programId: String, change: (MutablePreferences) -> Unit): Boolean = try {
        store.edit(change)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DiagnosticLog.w(TAG, "$programId held read not saved: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        const val STORE_NAME = "held_balances"

        /** How long the tile says that a drop was re-checked and applied. */
        const val NOTICE_MS = 24 * 60 * 60_000L
        private const val TAG = "MileStoneSync"
        private const val APPLIED = "applied_"
        private fun held(programId: String) = stringPreferencesKey("held_$programId")
        private fun appliedKey(programId: String) = longPreferencesKey("$APPLIED$programId")
    }
}
