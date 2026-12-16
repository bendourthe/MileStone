package com.bendourthe.milestone.domain

import kotlinx.coroutines.flow.Flow

interface CatalogRepository {
    val programs: List<Program>
    fun program(programId: String): Program?
    fun search(query: String): List<Program>
}

interface AccountRepository {
    fun observeAccounts(): Flow<List<LoyaltyAccount>>
    fun observeHistory(programId: String): Flow<List<BalanceSnapshot>>

    /** Returns false when the program is already tracked. */
    suspend fun addAccount(programId: String, status: AccountStatus, nowEpochMs: Long): Boolean
    suspend fun removeAccount(programId: String)

    /**
     * Records an automatic sign-in stop and decides, in one transaction, whether automatic sign-in pauses: a refused
     * password, a robot check or a rejected code at once; an unfinished sign-in on the third in a row. Returns true to pause.
     */
    suspend fun recordSignInStop(programId: String, reason: SignInStopReason): Boolean

    /** Records [method] (a verification method name) as the one tried first next time; written only after a balance was read. */
    suspend fun setPreferredMethod(programId: String, method: String?)

    /**
     * Counts one background sign-in for [epochDay] and returns true, or returns false without counting when [max] were
     * already counted that day; one transaction, so two runs cannot both pass the last slot (ADR-0012).
     */
    suspend fun countBackgroundSignIn(programId: String, epochDay: Long, max: Int): Boolean

    /** Stores the app-approval push count of [epochDay] and the last push time on the monotonic clock (ADR-0012). */
    suspend fun recordApprovalPush(programId: String, epochDay: Long, count: Int, elapsedMs: Long)

    /** Forgets the stop reason, counters and preferred method of a program whose sign-in was removed. */
    suspend fun clearSignInState(programId: String)
    /** With [createIfMissing], a missing account is created as CONNECTED in the same transaction as the result. */
    suspend fun applySyncResult(
        programId: String,
        result: SyncResult,
        completedEpochMs: Long,
        createIfMissing: Boolean = false,
    )
    suspend fun markNeedsReconnect(programId: String)

    /** [orderedProgramIds] must contain exactly the tracked programs. */
    suspend fun reorder(orderedProgramIds: List<String>)
}

interface SettingsRepository {
    val sortMode: Flow<SortMode>
    suspend fun setSortMode(mode: SortMode)
    val refreshInterval: Flow<RefreshInterval>
    suspend fun setRefreshInterval(interval: RefreshInterval)
    val refreshOffersOnOpen: Flow<Boolean>
    suspend fun setRefreshOffersOnOpen(enabled: Boolean)
}
