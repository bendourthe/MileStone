package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.data.credentials.CredentialVault
import com.bendourthe.milestone.data.credentials.Credentials
import com.bendourthe.milestone.data.credentials.VaultRead
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.sync.mfa.CodeRequest
import com.bendourthe.milestone.sync.mfa.CodeSource
import com.bendourthe.milestone.sync.mfa.OneTimeCodeInbox

/** The phone could not open the saved sign-in: the bridge reports it instead of a signed-out program. */
class VaultUnavailableException : Exception("Saved sign-in unavailable")

/** What a bridge needs to sign in for the user; the password is read only when a sign-in form appears. */
class AutoSignInSupport(
    val plan: AutoSignInPlan,
    /** The saved sign-in, or null when there is none to use; throws [VaultUnavailableException] when it cannot be opened. */
    val credentials: suspend () -> Credentials?,
    val awaitCode: suspend (request: CodeRequest) -> String?,
    /** Told when the sign-in starts waiting for an app approval, for the tile's status. */
    val approvalStarted: () -> Unit = {},
) {
    /** Tells [onStep] when the saved password is typed and when a texted code is awaited, for the tile's status. */
    fun reporting(onStep: (ProgramSyncState) -> Unit): AutoSignInSupport =
        if (this === NONE) {
            this
        } else {
            AutoSignInSupport(
                plan,
                credentials = { onStep(ProgramSyncState.SigningIn); credentials() },
                awaitCode = { request -> onStep(ProgramSyncState.AwaitingCode); awaitCode(request) },
                approvalStarted = { onStep(ProgramSyncState.AwaitingApproval); approvalStarted() },
            )
        }

    /** Leave password entry to the owner while retaining their existing permission to read a texted code. */
    fun forManualSignIn(): AutoSignInSupport = if (this === NONE) this else AutoSignInSupport(
        plan.copy(canFill = false),
        credentials = { null },
        awaitCode = awaitCode,
    )

    companion object {
        val NONE = AutoSignInSupport(AutoSignInPlan.NONE, { null }, { null })
        /** The longest wait for a texted code: used when it is the last method left (ADR-0012). */
        const val CODE_WAIT_MS = 120_000L

        /** A texted code wait when another method remains to fall back to. */
        const val SMS_WAIT_WITH_FALLBACK_MS = 60_000L

        /** An emailed code wait. */
        const val EMAIL_WAIT_MS = 90_000L

        fun forProgram(program: Program, vault: CredentialVault, inbox: OneTimeCodeInbox): AutoSignInSupport {
            val status = vault.statuses.value[program.programId]
            if (status == null || !status.saved || status.blocked) return NONE
            return AutoSignInSupport(
                // Emailed codes are never read (v0.9.0 decision 6.1): they could come only from mail notifications,
                // which the owner keeps off, so readMail stays false and the router never chooses EMAIL_CODE.
                AutoSignInPlan(canFill = true, readTexts = status.readTexts, readMail = false),
                credentials = {
                    when (val read = vault.usable(program.programId)) {
                        is VaultRead.Available -> read.credentials
                        VaultRead.None -> null
                        VaultRead.Unavailable -> throw VaultUnavailableException()
                    }
                },
                awaitCode = { request ->
                    if (request.source != CodeSource.SMS) null
                    else inbox.await(program.textKeywords, request.sinceEpochMs, request.timeoutMs, request.source)
                },
            )
        }
    }
}
