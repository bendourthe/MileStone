package com.bendourthe.milestone.sync

sealed interface ProgramSyncState {
    data object Idle : ProgramSyncState
    data object Syncing : ProgramSyncState

    /** The saved password is being typed into the program's sign-in form. */
    data object SigningIn : ProgramSyncState

    /** Waiting for the program's texted code. */
    data object AwaitingCode : ProgramSyncState

    /** Waiting for the user to approve the sign-in in the issuer's own app (ADR-0012). */
    data object AwaitingApproval : ProgramSyncState
}
