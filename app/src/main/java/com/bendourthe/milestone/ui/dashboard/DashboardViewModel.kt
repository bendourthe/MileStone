package com.bendourthe.milestone.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.SettingsRepository
import com.bendourthe.milestone.domain.SortMode
import com.bendourthe.milestone.domain.usecase.DashboardEntry
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.DataStoreHeldBalances
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshTarget
import com.bendourthe.milestone.sync.RefreshProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

data class TileUiState(
    val programId: String,
    val displayName: String,
    val monogram: String,
    val logoKey: String?,
    val brandColorArgb: Long,
    val unitLabel: String,
    val formattedBalance: String,
    val lastUpdatedLabel: String,
    /** What a running sync is doing, such as "Signing in..."; null when idle. */
    val syncStatus: String?,
    val needsReconnect: Boolean,
    val errorReason: FailureReason?,
    val canSync: Boolean,
    val isConnected: Boolean,
    val hasSavedSignIn: Boolean = false,
    val typeLabel: String = "",
    val categoryLabel: String = "",
    /** The sign-in waits for the user to approve in the issuer's app; the tile offers Cancel (ADR-0012). */
    val awaitingApproval: Boolean = false,
    /** The program texts codes and reading them is off; Retry's dialog suggests turning it on (D7). */
    val suggestTextReading: Boolean = false,
    /** False when a paused sign-in was stored without its reason; the label then names none. */
    val pauseReasonRecorded: Boolean = true,
    /** The phone lost the key to the saved sign-in, so the user has to save it again. */
    val saveSignInAgain: Boolean = false,
    /** Says that a large drop was confirmed by a second read and applied (ADR-0014). */
    val balanceNotice: String? = null,
) {
    val isSyncing: Boolean get() = syncStatus != null

    /** Only app approval remains: the tile offers "Approve sign-in", one tap that sends one push. */
    val canApprove: Boolean get() = !isSyncing && errorReason == FailureReason.ApprovalNeeded
}

data class DashboardUiState(
    val isLoading: Boolean = true,
    val sortMode: SortMode = SortMode.BY_CATEGORY,
    val tiles: List<TileUiState> = emptyList(),
) {
    val isEmpty: Boolean get() = !isLoading && tiles.isEmpty()
    val canReorder: Boolean get() = sortMode == SortMode.CUSTOM

    /** The section a tile sits under in the grouped sorts, or null when the list has no sections. */
    fun sectionOf(tile: TileUiState): String? = when (sortMode) {
        SortMode.BY_CATEGORY -> tile.categoryLabel
        SortMode.BY_TYPE -> tile.typeLabel
        SortMode.ALPHABETICAL, SortMode.CUSTOM -> null
    }
    val isRefreshing: Boolean get() = tiles.any { it.isSyncing }
    val canRefresh: Boolean get() = tiles.any { it.canSync }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val catalog: CatalogRepository,
    observeDashboard: ObserveDashboard,
    private val settings: SettingsRepository,
    private val accounts: AccountRepository,
    syncState: StateFlow<Map<String, ProgramSyncState>>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val locale: Locale = Locale.getDefault(),
    private val signOut: suspend (programId: String) -> Unit = {},
    /** Removal signs out every sign-in of the program, the additional ones included. */
    private val signOutAll: suspend (programId: String) -> Unit = signOut,
    private val requestRefreshAll: () -> Unit = {},
    openRefreshes: Flow<Set<String>> = emptyFlow(),
    private val requestRefresh: (programId: String) -> Unit = {},
    /** Programs with a saved sign-in: a session that ended for one of them signs in again by itself, so it needs no prompt. */
    savedSignIns: Flow<Set<String>> = flowOf(emptySet()),
    /** Programs whose saved sign-in reads texted codes; Retry suggests turning it on for the others (D7). */
    textReadingOn: Flow<Set<String>> = flowOf(emptySet()),
    /** Programs whose saved sign-in this phone can no longer open. */
    lostSignIns: Flow<Set<String>> = flowOf(emptySet()),
    /** When each program's last confirmed large drop was applied (ADR-0014). */
    appliedDrops: Flow<Map<String, Long>> = flowOf(emptyMap()),
    /** Reads a program again without signing in: Retry's Continue after a timeout (D7). */
    private val requestReadAgain: (programId: String) -> Unit = {},
    /** Records the user's tap for a program, so the sign-in it starts may choose app approval (ADR-0012, D5). */
    private val recordPresence: (programId: String) -> Unit = {},
    private val requestPageRefresh: ((RefreshPage) -> Unit)? = null,
    val refreshingPages: StateFlow<Set<RefreshPage>> = MutableStateFlow(emptySet()),
    private val requestScopedPageRefresh: ((RefreshPage, RefreshTarget) -> Unit)? = null,
    private val requestStopPage: (RefreshPage) -> Unit = {},
    val refreshProgress: StateFlow<Map<RefreshPage, RefreshProgress>> = MutableStateFlow(emptyMap()),
    val offersRefreshResult: StateFlow<com.bendourthe.milestone.sync.OffersRefreshResult?> = MutableStateFlow(null),
    val dismissOffersRefreshResult: () -> Unit = {},
) : ViewModel() {
    fun refreshAll() = requestRefreshAll()

    fun refreshPage(page: RefreshPage, target: RefreshTarget = RefreshTarget()) {
        requestScopedPageRefresh?.let { it(page, target); return }
        if (target.programId == null) requestPageRefresh?.let { it(page) } ?: if (page == RefreshPage.PROGRAMS) requestRefreshAll() else Unit
    }

    fun stopPage(page: RefreshPage) = requestStopPage(page)

    fun refresh(programId: String) = requestRefresh(programId)

    fun readAgain(programId: String) = requestReadAgain(programId)

    fun markPresent(programId: String) = recordPresence(programId)

    private val dragOrder = MutableStateFlow<List<TileUiState>?>(null)
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private class SignInFacts(val saved: Set<String>, val readsTexts: Set<String>, val lost: Set<String>)

    private val signInFacts = combine(savedSignIns, textReadingOn, lostSignIns, ::SignInFacts)

    private val live: Flow<DashboardUiState> = settings.sortMode.flatMapLatest { mode ->
        combine(observeDashboard(mode), syncState, signInFacts, appliedDrops) { entries, sync, facts, drops ->
            DashboardUiState(isLoading = false, sortMode = mode, tiles = entries.map { entry ->
                val id = entry.program.programId
                entry.toTile(sync[id], id in facts.saved, id in facts.readsTexts).copy(
                    saveSignInAgain = id in facts.lost && (sync[id] == null || sync[id] == ProgramSyncState.Idle),
                    balanceNotice = DROP_APPLIED.takeIf { drops[id]?.let { clock() - it in 0 until DataStoreHeldBalances.NOTICE_MS } == true },
                )
            })
        }
    }

    init {
        viewModelScope.launch {
            openRefreshes.collect { refreshed -> openSummary(live.first().tiles, refreshed)?.let { messageChannel.send(it) } }
        }
    }

    val uiState: StateFlow<DashboardUiState> = combine(live, dragOrder) { state, held -> if (held == null) state else state.copy(tiles = held) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    fun setSortMode(mode: SortMode) {
        viewModelScope.launch { settings.setSortMode(mode) }
    }

    fun onMove(from: Int, to: Int) {
        val state = uiState.value
        if (!state.canReorder) return
        val current = (dragOrder.value ?: state.tiles).toMutableList()
        if (from !in current.indices || to !in current.indices || from == to) return
        current.add(to, current.removeAt(from))
        dragOrder.value = current
    }

    fun onDragEnd() {
        val held = dragOrder.value ?: return
        viewModelScope.launch {
            try {
                accounts.reorder(held.map { it.programId })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messageChannel.send("Could not save the new order")
            } finally {
                dragOrder.value = null
            }
        }
    }

    fun remove(programId: String) {
        viewModelScope.launch {
            signOutAll(programId)
            accounts.removeAccount(programId)
        }
    }

    private fun DashboardEntry.toTile(sync: ProgramSyncState?, hasSavedSignIn: Boolean, readsTexts: Boolean = false) = TileUiState(
        programId = program.programId,
        displayName = program.displayName,
        monogram = program.monogram,
        logoKey = program.logoKey,
        brandColorArgb = program.brandColorArgb,
        unitLabel = program.unitLabel,
        formattedBalance = account.balance?.let { program.formatBalance(it, locale) } ?: "--",
        lastUpdatedLabel = lastUpdatedLabel(account.lastUpdatedEpochMs, clock()),
        syncStatus = when (sync) {
            ProgramSyncState.Syncing -> if (account.status == AccountStatus.CONNECTED) "Syncing..." else "Connecting..."
            ProgramSyncState.WaitingToSignIn -> "Waiting to sign in"
            ProgramSyncState.SigningIn -> "Signing in..."
            ProgramSyncState.AwaitingCode -> "Waiting for the texted code..."
            ProgramSyncState.AwaitingApproval -> "Approve in your ${program.approvalAppName ?: program.displayName} app"
            ProgramSyncState.Idle, null -> null
        },
        awaitingApproval = sync == ProgramSyncState.AwaitingApproval,
        // The inventory of offered methods is not stored, so a program that can text codes stands in for one that offered a text.
        suggestTextReading = hasSavedSignIn && !readsTexts && program.textKeywords.isNotEmpty() &&
            account.lastError in setOf(FailureReason.CodeMissing, FailureReason.VerificationRequired, FailureReason.SignInUnfinished),
        needsReconnect = account.status == AccountStatus.NEEDS_RECONNECT && !hasSavedSignIn && (sync == null || sync == ProgramSyncState.Idle),
        hasSavedSignIn = hasSavedSignIn,
        errorReason = account.lastError.takeIf { account.status == AccountStatus.ERROR && (sync == null || sync == ProgramSyncState.Idle) },
        pauseReasonRecorded = account.pauseReasonRecorded,
        canSync = program.canSync,
        isConnected = account.status == AccountStatus.CONNECTED,
        typeLabel = program.balanceUnit.typeLabel,
        categoryLabel = program.category.label,
    )

    companion object {
        const val DROP_APPLIED = "Balance re-checked and updated"

        /** After the refresh on opening MileStone: which of the [refreshed] programs are still not connected, and why. */
        fun openSummary(tiles: List<TileUiState>, refreshed: Set<String>): String? = tiles
            .filter { it.programId in refreshed && it.canSync && (it.needsReconnect || it.errorReason != null) }
            .takeIf { it.isNotEmpty() }
            ?.joinToString(prefix = "Couldn't reconnect: ") { "${it.displayName} (${it.errorReason?.note(it.pauseReasonRecorded)?.label ?: "Sign in needed"})" }

        fun lastUpdatedLabel(epochMs: Long?, nowEpochMs: Long): String =
            age(epochMs, nowEpochMs)?.let { "Last updated: $it" } ?: "Never"

        /** How long ago [epochMs] was, such as "just now" or "5 min ago"; null when never. */
        fun age(epochMs: Long?, nowEpochMs: Long): String? {
            if (epochMs == null) return null
            val minutes = (nowEpochMs - epochMs) / 60_000
            return when {
                minutes < 1 -> "just now"
                minutes < 60 -> "$minutes min ago"
                minutes < 24 * 60 -> "${minutes / 60} h ago"
                else -> "${minutes / (24 * 60)} d ago"
            }
        }
    }
}
