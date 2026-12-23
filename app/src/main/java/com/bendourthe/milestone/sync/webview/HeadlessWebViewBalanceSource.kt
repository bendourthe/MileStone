package com.bendourthe.milestone.sync.webview

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.sync.BalanceSource
import com.bendourthe.milestone.sync.SignInContext
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.mfa.VerificationMethod
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.SignInStop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Refreshes a connected program in a hidden WebView that reuses the program's session profile. With a saved
 * sign-in it signs in again by itself once; [onAutoSignInStopped] runs when that attempt was refused or unfinished.
 */
class HeadlessWebViewBalanceSource(
    private val profiles: WebViewProfileBackend,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val autoSignIn: (Program, SignInContext?) -> AutoSignInSupport = { _, _ -> AutoSignInSupport.NONE },
    private val onAutoSignInStopped: suspend (programId: String, why: SignInStop) -> Unit = { _, _ -> },
    /** The program's preferred verification method, read once before a sign-in starts. */
    private val preferredMethod: suspend (programId: String) -> VerificationMethod? = { null },
    /** Called when a verification method led to the balance. */
    private val onMethodSucceeded: suspend (programId: String, method: VerificationMethod) -> Unit = { _, _ -> },
    /** Marks the programs a refresh signs in to, so only their code texts are announced as MileStone's. */
    private val signInActivity: com.bendourthe.milestone.sync.mfa.SignInActivity? = null,
) : BalanceSource {
    override suspend fun fetch(program: Program, host: WebViewHost, budgetMs: Long, signIn: Boolean): SyncResult {
        if (!program.canSync) return SyncResult.Unsupported
        val startedAt = System.nanoTime()
        // The sign-in's reason, deadline and presence travel in the coroutine context (ADR-0012).
        val context = if (signIn) currentCoroutineContext()[SignInContext] else null
        val base = if (signIn) autoSignIn(program, context) else AutoSignInSupport.NONE
        val support = if (base === AutoSignInSupport.NONE) base else
            AutoSignInSupport(base.plan.copy(preferred = preferredMethod(program.programId)), base.credentials, base.awaitCode, base.approvalStarted)
        val deadline = context?.deadline
        var succeeded: VerificationMethod? = null
        val event = host.withAttachedWebView { webView ->
            val bridge = LoginBridge(
                webView, program, profiles, interceptor, headless = true,
                scriptTimeoutMs = scriptTimeout(budgetMs), autoSignIn = support, startAtLogin = signIn,
                remainingScriptTimeoutMs = {
                    deadline?.let { (minOf(PAGE_BUDGET_MS, it.remainingActiveMs()) - SCRIPT_MARGIN_MS).coerceAtLeast(1) }
                        ?: remainingScriptTimeout(budgetMs, ((System.nanoTime() - startedAt) / 1_000_000).coerceAtLeast(0))
                },
                deadline = deadline,
                approvalAllowedNow = { context?.presence?.invoke() == true },
                signInActivity = signInActivity.takeIf { signIn },
            )
            try {
                bridge.start()
                bridge.events.first().also {
                    succeeded = bridge.succeededMethod
                    // Recorded even when the refresh is cancelled now, or the refused password would be typed again.
                    if (it is BridgeEvent.AutoSignInStopped) withContext(NonCancellable) { onAutoSignInStopped(program.programId, it.why) }
                }
            } finally {
                bridge.destroy(destroyWebView = false)
            }
        }
        if (event is BridgeEvent.Extracted) succeeded?.let { onMethodSucceeded(program.programId, it) }
        return toSyncResult(event)
    }

    companion object {
        private const val SCRIPT_MARGIN_MS = 2_000L

        /** How long one page may take to show the balance; a longer budget only allows more pages. */
        const val PAGE_BUDGET_MS = 30_000L

        fun scriptTimeout(budgetMs: Long): Long = (minOf(budgetMs, PAGE_BUDGET_MS) - SCRIPT_MARGIN_MS).coerceAtLeast(1_000)

        /** Reserve native delivery time from the actual remaining fetch budget after load or navigation. */
        fun remainingScriptTimeout(budgetMs: Long, elapsedMs: Long): Long =
            (minOf(PAGE_BUDGET_MS, budgetMs - elapsedMs.coerceAtLeast(0)) - SCRIPT_MARGIN_MS).coerceAtLeast(1)

        fun toSyncResult(event: BridgeEvent): SyncResult = when (event) {
            is BridgeEvent.Extracted -> SyncResult.Success(event.balance)
            BridgeEvent.LoginRequired -> SyncResult.NeedsReconnect
            is BridgeEvent.AutoSignInStopped -> SyncResult.Failure(
                when (event.why) {
                    SignInStop.REFUSED -> FailureReason.PasswordRefused
                    SignInStop.NO_CODE -> FailureReason.CodeMissing
                    SignInStop.VERIFICATION_REQUIRED -> FailureReason.VerificationRequired
                    SignInStop.NOT_FILLED, SignInStop.UNFINISHED -> FailureReason.SignInUnfinished
                    SignInStop.CHALLENGE -> FailureReason.ChallengeShown
                    SignInStop.UNKNOWN_STEP -> FailureReason.UnknownStep
                    SignInStop.CODE_REJECTED -> FailureReason.CodeRejected
                    SignInStop.APPROVAL_NEEDED -> FailureReason.ApprovalNeeded
                },
            )
            is BridgeEvent.Failed -> SyncResult.Failure(event.reason)
            BridgeEvent.Unsupported -> SyncResult.Unsupported
        }
    }
}
