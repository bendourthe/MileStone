package com.bendourthe.milestone.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.domain.CardKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * A page refresh that was running in the background when MileStone's process ended (ADR-0013, D2). [programs] are the
 * programs the refresh meant to update, in order; [done] those it finished. A Benefits or Offers read covers a whole
 * program's cards at once, so a program is the unit a refresh can continue from.
 */
data class PendingPageRefresh(
    val page: RefreshPage,
    val target: RefreshTarget,
    val programs: List<String>,
    val done: Set<String> = emptySet(),
) {
    val remaining: List<String> get() = programs.filter { it !in done }

    /** The prompt's text, such as "Your Benefits refresh did not finish (1 of 3 programs)." */
    val message: String get() = "Your ${page.label} refresh did not finish (${done.count { it in programs }} of ${programs.size} " +
        "${if (programs.size == 1) "program" else "programs"})."

    /**
     * The record as it may still be offered: null when the page is already refreshing again or nothing is left to do.
     * A program removed since the record was written is dropped.
     */
    fun resolve(currentPrograms: Set<String>, pageRefreshing: Boolean): PendingPageRefresh? {
        if (pageRefreshing) return null
        val kept = copy(programs = programs.filter { it in currentPrograms }, done = done.filter { it in currentPrograms }.toSet())
        return kept.takeIf { it.remaining.isNotEmpty() && (target.programId == null || target.programId in currentPrograms) }
    }

    internal fun encode(): String = listOf(VERSION, target.programId.orEmpty(), target.card?.cardId.orEmpty(),
        programs.joinToString(","), done.joinToString(",")).joinToString("|")

    companion object {
        private const val VERSION = "1"

        /** Reads a stored record; an unreadable or outdated one is null, so it is discarded without a prompt. */
        internal fun decode(page: RefreshPage, value: String): PendingPageRefresh? = runCatching {
            val parts = value.split("|")
            if (parts.size != 5 || parts[0] != VERSION) return null
            val programId = parts[1].ifEmpty { null }
            val card = parts[2].ifEmpty { null }?.let { CardKey(requireNotNull(programId), it) }
            val programs = parts[3].split(",").filter { it.isNotEmpty() }
            if (programs.isEmpty()) return null
            PendingPageRefresh(page, RefreshTarget(programId, card), programs, parts[4].split(",").filter { it.isNotEmpty() }.toSet())
        }.getOrNull()

        private val RefreshPage.label: String get() = when (this) {
            RefreshPage.PROGRAMS -> "Programs"
            RefreshPage.BENEFITS -> "Benefits"
            RefreshPage.OFFERS -> "Offers"
        }
    }
}

/** Keeps [PendingPageRefresh] records, one per page, in their own DataStore file; nothing here names a balance. */
class PendingPageRefreshStore(private val store: DataStore<Preferences>) {
    /** Every readable record by page; an unreadable one is left out and cleared by the next [clear] or [start]. */
    val pending: Flow<Map<RefreshPage, PendingPageRefresh>> = store.data
        .map { prefs -> RefreshPage.entries.mapNotNull { page -> prefs[key(page)]?.let { PendingPageRefresh.decode(page, it) } }.associateBy { it.page } }
        .catch { error -> DiagnosticLog.w(TAG, "Unfinished refresh records unreadable: ${error.javaClass.simpleName}"); emit(emptyMap()) }

    suspend fun start(record: PendingPageRefresh) = write { it[key(record.page)] = record.encode() }

    /** Records that the refresh on [page] finished [programId]. */
    suspend fun markDone(page: RefreshPage, programId: String) = write { prefs ->
        val record = prefs[key(page)]?.let { PendingPageRefresh.decode(page, it) } ?: return@write
        prefs[key(page)] = record.copy(done = record.done + programId).encode()
    }

    suspend fun clear(page: RefreshPage) = write { it.remove(key(page)) }

    private suspend fun write(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        try {
            store.edit(change)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A record that cannot be written only loses the offer to continue; the refresh itself goes on.
            DiagnosticLog.w(TAG, "Unfinished refresh record not written: ${e.javaClass.simpleName}")
        }
    }

    private fun key(page: RefreshPage) = stringPreferencesKey("pending_${page.name.lowercase()}")

    companion object {
        const val STORE_NAME = "pending_page_refresh"
        private const val TAG = "MileStoneSync"
    }
}
