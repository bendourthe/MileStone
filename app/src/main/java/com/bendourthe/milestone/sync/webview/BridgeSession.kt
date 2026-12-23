package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeMessage
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import com.bendourthe.milestone.sync.extract.PageSignals
import com.bendourthe.milestone.sync.extract.PageState
import com.bendourthe.milestone.sync.extract.PageStateClassifier
import com.bendourthe.milestone.sync.extract.SignInStop
import com.bendourthe.milestone.sync.mfa.CodeSource
import com.bendourthe.milestone.sync.mfa.RouterChoice
import com.bendourthe.milestone.sync.mfa.SignInMethodRouter
import com.bendourthe.milestone.sync.mfa.VerificationMethod
import com.bendourthe.milestone.sync.webview.AutoSignInSupport.Companion.CODE_WAIT_MS
import com.bendourthe.milestone.sync.webview.AutoSignInSupport.Companion.EMAIL_WAIT_MS
import com.bendourthe.milestone.sync.webview.AutoSignInSupport.Companion.SMS_WAIT_WITH_FALLBACK_MS
import java.security.SecureRandom

/** How long a sign-in waits for the user to approve in the issuer's app (ADR-0012). */
const val APPROVAL_WAIT_MS = 120_000L

sealed interface BridgeAction {
    data class Reply(val config: String) : BridgeAction
    data class Emit(val event: BridgeEvent) : BridgeAction
    data object NavigateToDashboard : BridgeAction

    /** Open the program's sign-in page, for a balance page that stays signed out without offering a form. */
    data object NavigateToLogin : BridgeAction

    /** Look up the saved sign-in and answer with [BridgeSession.fillCommand]. */
    data object FillCredentials : BridgeAction

    /**
     * Wait up to [timeoutMs] for a code from [source], then answer with [BridgeSession.codeCommand] or call
     * [BridgeSession.codeUnavailable].
     */
    data class AwaitCode(val source: CodeSource = CodeSource.SMS, val timeoutMs: Long = CODE_WAIT_MS) : BridgeAction

    /** Send [command] to the page to act on [method]. */
    data class UseMethod(val method: VerificationMethod, val command: String) : BridgeAction

    /**
     * Wait up to [timeoutMs] for the user to approve in the issuer's app, pressing nothing; call
     * [BridgeSession.approvalExpired] if no account page appears by then.
     */
    data class AwaitApproval(val timeoutMs: Long = APPROVAL_WAIT_MS) : BridgeAction

    /** Write [line] to the diagnostics log: fixed words, enum names and counts only, never page text. */
    data class Log(val line: String) : BridgeAction
}

/**
 * What MileStone may do on the user's behalf in one session. [readMail] allows emailed codes (Phase 6); [preferred] is
 * the program's last successful verification method, tried first (ADR-0012).
 */
data class AutoSignInPlan(
    val canFill: Boolean,
    val readTexts: Boolean,
    val readMail: Boolean = false,
    val preferred: VerificationMethod? = null,
) {
    companion object {
        val NONE = AutoSignInPlan(canFill = false, readTexts = false)
    }
}

/**
 * The decisions of one bridge page session, kept free of WebView types. Interactive sessions wait
 * while the user logs in; [headless] sessions end at the first login page or unrecognized page, unless
 * [autoSignIn] lets MileStone submit the saved sign-in once and enter one texted code.
 */
class BridgeSession(
    private val program: Program,
    val headless: Boolean = false,
    private val scriptTimeoutMs: Long = BridgeProtocol.DEFAULT_TIMEOUT_MS,
    private val autoSignIn: AutoSignInPlan = AutoSignInPlan.NONE,
    startAtLogin: Boolean = false,
    private val remainingScriptTimeoutMs: () -> Long = { scriptTimeoutMs },
    /** Whether app approval may be chosen right now; read at each choice (ADR-0012, presence). */
    private val approvalAllowedNow: () -> Boolean = { false },
    private val newNonce: () -> String = ::randomNonce,
) {
    /**
     * A hidden sign-in opens the sign-in page directly instead of first waiting on a balance page that, signed out,
     * may show neither a balance nor a form (Delta's home page).
     */
    private val spec = (program.syncCapability as? SyncCapability.Automatic)?.spec as? ExtractionSpec.Selector
    private val startsAtLogin = headless && program.loginUrl != program.dashboardUrl &&
        ((startAtLogin && autoSignIn.canFill) || spec?.checkSessionAtLogin == true)

    /** The first page this session loads. */
    val firstUrl: String get() = if (!headless || startsAtLogin) program.loginUrl else program.dashboardUrl

    /** True once MileStone submitted any part of the saved sign-in in this session. */
    var signInSubmitted = false
        private set

    /** True once a submitted page carried the password; before that, a username-only step may be answered once more. */
    private var passwordSubmitted = false

    /** A POST after the submit got 403 or 429: a bot check rejected it, so the site never judged the password. */
    private var submitBlocked = false

    /**
     * Hears the HTTP error status of a request made after the saved sign-in was submitted. Only a POST counts: a
     * blocked image or tracker says nothing about the sign-in.
     */
    fun onSignInHttpStatus(status: Int, method: String) {
        if (signInSubmitted && method.equals("POST", ignoreCase = true) &&
            (status == HTTP_FORBIDDEN || status == HTTP_TOO_MANY_REQUESTS)
        ) submitBlocked = true
    }
    private var fills = 0

    /** Which sign-in fields each page filled, such as "username,lastName then password", for the stop log; never their values. */
    var filledFields = "none"
        private set
    private val codeRequested = mutableSetOf<CodeSource>()
    private var awaitingCode = false
    private var awaitingApproval = false
    private val readsCodes get() = autoSignIn.readTexts && program.textKeywords.isNotEmpty()
    private val readsMail get() = autoSignIn.readMail && program.textKeywords.isNotEmpty()

    // ---- Verification routing (ADR-0012) ----
    private val tried = mutableListOf<VerificationMethod>()
    private var navigations = 0
    private var methodInProgress: VerificationMethod? = null

    /**
     * True once this sign-in led the issuer to text a code: MileStone chose a texted code, the page reported one sent,
     * or a code box appeared that is not an emailed code. Stays true even when the sign-in then stops, because the
     * text still arrives (owner request 2026-12-21: tell the user a texted code came from MileStone).
     */
    var textCodeExpected = false
        private set
    private var lastInventory: BridgeMessage.MethodsOffered? = null

    /** Diagnostics lines (names and counts only) waiting to be written by the bridge; see [drainLogs]. */
    private val pendingLogs = mutableListOf<String>()

    /** Returns and forgets the diagnostics lines gathered while handling messages. */
    fun drainLogs(): List<String> = pendingLogs.toList().also { pendingLogs.clear() }

    /** A robot check is on the page; swipe navigation stays off until the next page (ADR-0012, D8). */
    var challengeShown = false
        private set

    /**
     * The user moved back or forward in the visible browser: the page reached that way is handled fresh, so a sign-in
     * form there is filled as a new one and a stale code or method wait does not carry over (D8).
     */
    fun onHistoryMove() {
        signInSubmitted = false
        passwordSubmitted = false
        submitBlocked = false
        fills = 0
        awaitingCode = false
        awaitingApproval = false
        methodInProgress = null
        challengeShown = false
    }

    /** The method that led to the balance in this session, recorded only after a balance was read. */
    var succeededMethod: VerificationMethod? = null
        private set

    private val allowedMethods: Set<VerificationMethod>
        get() = buildSet {
            if (readsCodes) add(VerificationMethod.SMS_CODE)
            if (readsMail) add(VerificationMethod.EMAIL_CODE)
            add(VerificationMethod.APP_APPROVAL)
        }

    /** Exact `https://host` origins the script and listener are limited to. */
    val originRules: Set<String> = program.allowedHosts.map { "https://$it" }.toSet()

    private val navigableHosts = program.allowedHosts + program.identityProviderHosts
    private var nonce: String? = null
    private var currentUrl: String? = null
    private var loginSeenOnPage = false
    private var redirectedToDashboard = false
    private var openedLogin = startsAtLogin

    var finished = false
        private set

    /** For host-only diagnostics: how many pages ran the script, and what the last timeout saw. */
    var readyCount = 0
        private set
    var lastTimeout: String? = null
        private set

    val isSupported: Boolean get() = spec != null

    fun onNavigated(url: String) {
        currentUrl = url
        challengeShown = false
    }

    fun staysInWebView(url: String): Boolean = HostPolicy.isAllowed(url, navigableHosts)

    /** The copied text as a link this session may open, such as an emailed sign-in link, or null. */
    fun pastedLink(text: CharSequence?): String? =
        text?.toString()?.trim()?.takeIf { !headless && !finished && staysInWebView(it) }

    fun onMessage(data: String?, sourceOrigin: String, isMainFrame: Boolean): BridgeAction? {
        if (finished || spec == null || !isMainFrame || !HostPolicy.isAllowed(sourceOrigin, program.allowedHosts)) return null
        return when (val message = BridgeProtocol.parse(data, nonce, program.balanceUnit)) {
            // The balance session passes no benefits spec, so parse never returns benefits messages here.
            null, is BridgeMessage.Cards, is BridgeMessage.Benefits, is BridgeMessage.BenefitsUnreadable,
            is BridgeMessage.ChaseCards, is BridgeMessage.ChaseKinds, is BridgeMessage.ChaseBenefits, is BridgeMessage.ChaseUnreadable,
            is BridgeMessage.BenefitTerms, is BridgeMessage.TermsDone -> null
            BridgeMessage.Ready -> {
                readyCount++
                loginSeenOnPage = false
                arm(spec)
            }
            is BridgeMessage.Prepared -> { filledFields = message.fields; null }
            is BridgeMessage.Event -> onEvent(message.event)
            is BridgeMessage.Timeout -> if (awaitingCode || awaitingApproval) arm(spec) else onTimeout(spec, message.awaitingInput)
            BridgeMessage.CodeRequested -> onCodeRequested()
            // An emailed or authenticator code field: waited for only when an emailed code is the method in progress.
            BridgeMessage.VerificationRequired -> when {
                awaitingCode -> null
                methodInProgress == VerificationMethod.EMAIL_CODE && readsMail && CodeSource.MAIL !in codeRequested ->
                    requestCode(CodeSource.MAIL)
                headless -> finish(BridgeEvent.AutoSignInStopped(SignInStop.VERIFICATION_REQUIRED))
                else -> null
            }
            BridgeMessage.Refused -> when {
                !headless || !passwordSubmitted -> onEvent(BridgeEvent.LoginRequired)
                // The page shows its error after a bot check rejected the submit too; a refusal would pause the saved
                // sign-in at once, so this counts as unfinished and pauses only after repeats (ADR-0012).
                submitBlocked -> {
                    pendingLogs += "error shown after a blocked submit: counted as unfinished"
                    finish(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED))
                }
                else -> finish(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED))
            }
            is BridgeMessage.MethodsOffered -> onMethodsOffered(message)
            is BridgeMessage.CodeSent -> onCodeSent(message)
            // The site already sent a push: wait for the approval without pressing anything (ADR-0012, D4).
            BridgeMessage.ApprovalPending -> when {
                !headless || awaitingApproval || awaitingCode -> BridgeAction.Log("approval-pending")
                else -> {
                    awaitingApproval = true
                    methodInProgress = VerificationMethod.APP_APPROVAL
                    if (VerificationMethod.APP_APPROVAL !in tried) tried += VerificationMethod.APP_APPROVAL
                    BridgeAction.AwaitApproval()
                }
            }
            BridgeMessage.UnknownStep ->
                if (headless) finish(BridgeEvent.AutoSignInStopped(SignInStop.UNKNOWN_STEP)) else BridgeAction.Log("unknown-step")
            is BridgeMessage.MethodStarted -> BridgeAction.Log("method=${message.method} started")
            is BridgeMessage.MethodResult -> onMethodResult(message)
            BridgeMessage.AnotherWayMissing -> if (headless) finish(exhaustedStop()) else null
            // A hidden sign-in stops at the first visible robot check; the user can solve it in the visible sign-in.
            BridgeMessage.Challenge -> {
                challengeShown = true
                if (headless) finish(BridgeEvent.AutoSignInStopped(SignInStop.CHALLENGE)) else null
            }
            BridgeMessage.PressedAgain -> {
                filledFields = "$filledFields then pressed again"
                null
            }
            is BridgeMessage.Filled -> {
                message.fields?.let { filledFields = if (filledFields == "none" || filledFields == it) it else "$filledFields then $it" }
                if (message.submitted && message.fields.orEmpty().split(',').contains("password")) passwordSubmitted = true
                if (!message.submitted && headless) finish(BridgeEvent.AutoSignInStopped(SignInStop.NOT_FILLED)) else null
            }
        }
    }

    /** The fill command for the current page; null once the session ended. */
    fun fillCommand(username: String, password: String, lastName: String = ""): String? =
        nonce?.takeIf { !finished }?.let { BridgeProtocol.fillCommand(it, username, password, lastName) }

    /** The saved sign-in vanished between the decision and the lookup. */
    fun credentialsUnavailable(): BridgeAction? = if (headless) finish(BridgeEvent.LoginRequired) else null

    /** A sign-in is saved but the phone could not open it, which says nothing about the program's session. */
    fun vaultUnavailable(): BridgeAction? =
        if (headless) finish(BridgeEvent.Failed(com.bendourthe.milestone.domain.FailureReason.VaultUnavailable)) else null

    fun codeCommand(code: String): String? {
        awaitingCode = false
        return nonce?.takeIf { !finished }?.let { BridgeProtocol.codeCommand(it, code) }
    }

    /**
     * No matching code arrived in time. A hidden sign-in that may still try another method presses the page's own
     * "another way" control; otherwise it stops, and the user must finish this sign-in.
     */
    fun codeUnavailable(): BridgeAction? {
        awaitingCode = false
        if (!headless) return null
        val failed = methodInProgress
        methodInProgress = null
        val nonceNow = nonce
        return if (failed != null && nonceNow != null && navigations < SignInMethodRouter.MAX_NAVIGATIONS &&
            tried.size < SignInMethodRouter.MAX_METHODS && remainingAllowed().isNotEmpty()
        ) {
            navigations++
            BridgeAction.Reply(BridgeProtocol.anotherWayCommand(nonceNow, 0))
        } else {
            finish(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE))
        }
    }

    /** Allowed methods the last inventory offered that were not tried yet. */
    private fun remainingAllowed(): List<VerificationMethod> {
        val offered = lastInventory?.counts.orEmpty()
        return SignInMethodRouter.DEFAULT_ORDER.filter {
            it !in tried && offered[it] == 1 && it in allowedMethods && (it != VerificationMethod.APP_APPROVAL || approvalAllowedNow())
        }
    }

    private fun requestCode(source: CodeSource): BridgeAction {
        codeRequested += source
        awaitingCode = true
        val timeout = when (source) {
            CodeSource.MAIL -> EMAIL_WAIT_MS
            CodeSource.SMS -> if (remainingAllowed().isNotEmpty()) SMS_WAIT_WITH_FALLBACK_MS else CODE_WAIT_MS
        }
        return BridgeAction.AwaitCode(source, timeout)
    }

    private fun onCodeRequested(): BridgeAction? {
        if (awaitingCode) return null
        // A code field after MileStone chose an emailed code waits for mail; any other code field is a texted code.
        if (methodInProgress == VerificationMethod.EMAIL_CODE) {
            return when {
                readsMail && CodeSource.MAIL !in codeRequested -> requestCode(CodeSource.MAIL)
                headless -> finish(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE))
                else -> null
            }
        }
        textCodeExpected = true
        return when {
            readsCodes && CodeSource.SMS !in codeRequested -> {
                if (methodInProgress == null) {
                    methodInProgress = VerificationMethod.SMS_CODE
                    if (VerificationMethod.SMS_CODE !in tried) tried += VerificationMethod.SMS_CODE
                }
                requestCode(CodeSource.SMS)
            }
            headless -> finish(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE))
            else -> null
        }
    }

    private fun inventoryLine(m: BridgeMessage.MethodsOffered) =
        "methods=" + m.counts.entries.sortedBy { it.key.ordinal }.joinToString(",") { "${it.key}:${it.value}" }.ifEmpty { "none" } +
            " another=${if (m.anotherWay) 1 else 0} inventory=${m.inventoryId}"

    /** The page's offer settled; choose the next method, or stop. Visible sign-ins only log it. */
    private fun onMethodsOffered(m: BridgeMessage.MethodsOffered): BridgeAction? {
        if (!headless || awaitingCode || awaitingApproval) return BridgeAction.Log(inventoryLine(m))
        pendingLogs += inventoryLine(m)
        // A new offer while a chosen method is still in progress means that method did not lead anywhere.
        methodInProgress = null
        lastInventory = m
        val nonceNow = nonce ?: return null
        val choice = SignInMethodRouter.next(m.counts, m.anotherWay, allowedMethods, approvalAllowedNow(), tried, navigations, autoSignIn.preferred)
        return when (choice) {
            is RouterChoice.Use -> {
                tried += choice.method
                methodInProgress = choice.method
                if (choice.method == VerificationMethod.SMS_CODE) textCodeExpected = true
                if (choice.method == VerificationMethod.APP_APPROVAL) awaitingApproval = true
                BridgeAction.UseMethod(choice.method, BridgeProtocol.useMethodCommand(nonceNow, choice.method, m.inventoryId))
            }
            RouterChoice.NavigateAnotherWay -> {
                navigations++
                BridgeAction.Reply(BridgeProtocol.anotherWayCommand(nonceNow, m.inventoryId))
            }
            is RouterChoice.Stop -> finish(
                if (choice.reason == RouterChoice.Reason.UNKNOWN_STEP) BridgeEvent.AutoSignInStopped(SignInStop.UNKNOWN_STEP) else exhaustedStop(),
            )
        }
    }

    /**
     * Why a sign-in with no method left stops: app approval that needs the user present, a texted or emailed code that
     * could not be read, or an unfinished sign-in.
     */
    private fun exhaustedStop(): BridgeEvent.AutoSignInStopped {
        val offered = lastInventory?.counts.orEmpty()
        val last = tried.lastOrNull()
        val why = when {
            VerificationMethod.APP_APPROVAL in offered && VerificationMethod.APP_APPROVAL !in tried -> SignInStop.APPROVAL_NEEDED
            last == VerificationMethod.SMS_CODE || last == VerificationMethod.EMAIL_CODE -> SignInStop.NO_CODE
            // Several destinations for one method need the user's choice; one text destination needs text reading.
            tried.isEmpty() && offered.values.any { it > 1 } -> SignInStop.VERIFICATION_REQUIRED
            tried.isEmpty() && offered[VerificationMethod.SMS_CODE] == 1 -> SignInStop.NO_CODE
            tried.isEmpty() -> SignInStop.VERIFICATION_REQUIRED
            else -> SignInStop.UNFINISHED
        }
        return BridgeEvent.AutoSignInStopped(why)
    }

    /** The page already sent a code: wait on the first channel MileStone may read. */
    private fun onCodeSent(m: BridgeMessage.CodeSent): BridgeAction? {
        val line = "code-sent channels=" + m.channels.sortedBy { it.ordinal }.joinToString(",")
        if (VerificationMethod.SMS_CODE in m.channels) textCodeExpected = true
        // The report settles after the code box appeared, so a channel already requested here is only logged.
        val alreadyRequested = m.channels.any { (it == VerificationMethod.SMS_CODE && CodeSource.SMS in codeRequested) ||
            (it == VerificationMethod.EMAIL_CODE && CodeSource.MAIL in codeRequested) }
        if (!headless || awaitingCode || alreadyRequested) return BridgeAction.Log(line)
        val source = when {
            VerificationMethod.SMS_CODE in m.channels && readsCodes && CodeSource.SMS !in codeRequested -> CodeSource.SMS
            VerificationMethod.EMAIL_CODE in m.channels && readsMail && CodeSource.MAIL !in codeRequested -> CodeSource.MAIL
            else -> return finish(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE))
        }
        val method = if (source == CodeSource.SMS) VerificationMethod.SMS_CODE else VerificationMethod.EMAIL_CODE
        methodInProgress = method
        if (method !in tried) tried += method
        return requestCode(source)
    }

    private fun onMethodResult(m: BridgeMessage.MethodResult): BridgeAction? = when (m.outcome) {
        // A rejected code is never retried: banks lock code entry after repeated wrong codes.
        BridgeMessage.MethodOutcome.REJECTED -> if (headless) finish(BridgeEvent.AutoSignInStopped(SignInStop.CODE_REJECTED)) else null
        // A denied approval is never sent again by this sign-in; the tile offers another tap (push limits apply).
        BridgeMessage.MethodOutcome.DENIED -> {
            awaitingApproval = false
            methodInProgress = null
            pendingLogs += "method=${m.method} outcome=DENIED"
            if (headless) finish(BridgeEvent.AutoSignInStopped(SignInStop.APPROVAL_NEEDED)) else null
        }
    }

    /**
     * No account page appeared within the approval window. Another allowed method may still be tried through the
     * page's own "another way" control; otherwise the tile offers "Approve sign-in" again.
     */
    fun approvalExpired(): BridgeAction? {
        if (!awaitingApproval || finished) return null
        awaitingApproval = false
        methodInProgress = null
        pendingLogs += "method=APP_APPROVAL outcome=EXPIRED"
        val nonceNow = nonce
        return if (headless && nonceNow != null && navigations < SignInMethodRouter.MAX_NAVIGATIONS &&
            tried.size < SignInMethodRouter.MAX_METHODS && remainingAllowed().isNotEmpty()
        ) {
            navigations++
            BridgeAction.Reply(BridgeProtocol.anotherWayCommand(nonceNow, 0))
        } else {
            finish(BridgeEvent.AutoSignInStopped(SignInStop.APPROVAL_NEEDED))
        }
    }

    private fun arm(spec: ExtractionSpec.Selector): BridgeAction {
        val fresh = newNonce().also { nonce = it }
        return BridgeAction.Reply(
            BridgeProtocol.config(
                spec.strategy, spec.expression, fresh, minOf(scriptTimeoutMs, remainingScriptTimeoutMs()).coerceAtLeast(1),
                watchCodes = headless || readsCodes,
                afterSignIn = headless && passwordSubmitted,
                openSignIn = headless && autoSignIn.canFill && !passwordSubmitted,
                reveal = spec.revealSelector,
                signedOutSelector = if (headless) spec.signedOutSelector else null,
                handleVerification = headless,
                allowTextDelivery = readsCodes,
            ),
        )
    }

    /** A page-level failure reported by the WebView client; only the first terminal event counts. */
    fun fail(reason: FailureReason): BridgeAction? = finish(BridgeEvent.Failed(reason))

    fun isDashboard(url: String): Boolean =
        PageStateClassifier.classify(url, PageSignals(hasVisiblePasswordField = false), program) == PageState.DASHBOARD

    private fun onEvent(event: BridgeEvent): BridgeAction? = when (event) {
        BridgeEvent.LoginRequired -> {
            loginSeenOnPage = true
            when {
                autoSignIn.canFill && !passwordSubmitted && fills < MAX_FILLS -> {
                    signInSubmitted = true
                    fills++
                    BridgeAction.FillCredentials
                }
                headless -> finish(if (signInSubmitted) BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED) else event)
                else -> BridgeAction.Emit(event)
            }
        }
        else -> {
            if (event is BridgeEvent.Extracted) succeededMethod = methodInProgress ?: tried.lastOrNull()
            finish(event)
        }
    }

    /**
     * An interactive session never closes on a timeout: sign-in steps such as a texted code can share the dashboard
     * URL and sit where the script cannot see them, so it keeps watching until a balance, a sign-in failure, or Close.
     */
    private fun onTimeout(spec: ExtractionSpec.Selector, awaitingInput: Boolean): BridgeAction? {
        if (!headless && awaitingInput) return arm(spec)
        val url = currentUrl ?: return if (headless) finish(BridgeEvent.Failed(FailureReason.NeedsAttention)) else arm(spec)
        val state = PageStateClassifier.classify(url, PageSignals(loginSeenOnPage), program)
        lastTimeout = "state=$state awaitingInput=$awaitingInput loginSeen=$loginSeenOnPage"
        if (headless) {
            // A balance-page entry can show neither data nor a form while signed out.
            if (state == PageState.DASHBOARD && autoSignIn.canFill && !signInSubmitted && !openedLogin && program.loginUrl != program.dashboardUrl) {
                openedLogin = true
                return BridgeAction.NavigateToLogin
            }
            // Started at the sign-in page but it showed no form and nothing was typed: the session may still be alive
            // on a sign-in address that does not move on, so the balance page gets one look.
            if (startsAtLogin && !signInSubmitted && !loginSeenOnPage && !redirectedToDashboard) {
                redirectedToDashboard = true
                return BridgeAction.NavigateToDashboard
            }
            // A page after the password that asks for nothing and is not the balance page (Delta's landing page) is
            // usually a signed-in page that does not show the balance, so the balance page opens once.
            if (passwordSubmitted && !awaitingInput && state == PageState.OTHER && !redirectedToDashboard && HostPolicy.isAllowed(url, program.allowedHosts)) {
                redirectedToDashboard = true
                return BridgeAction.NavigateToDashboard
            }
            // The balance page right after the password can load before its signed-in parts (Marriott, whose search
            // fields count as input), so it is loaded once more before the sign-in reports a timeout.
            if (passwordSubmitted && state == PageState.DASHBOARD && !redirectedToDashboard && HostPolicy.isAllowed(url, program.allowedHosts)) {
                redirectedToDashboard = true
                return BridgeAction.NavigateToDashboard
            }
            // Navigation and code waiting have their own observable transitions. An unchanged page does not
            // receive repeated full windows merely because a password was submitted earlier.
            return finish(
                when {
                    signInSubmitted && state != PageState.DASHBOARD -> BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED)
                    state == PageState.LOGIN && autoSignIn.canFill -> BridgeEvent.AutoSignInStopped(SignInStop.NOT_FILLED)
                    state == PageState.LOGIN -> BridgeEvent.LoginRequired
                    state == PageState.DASHBOARD -> BridgeEvent.Failed(FailureReason.Timeout)
                    else -> BridgeEvent.Failed(FailureReason.NeedsAttention)
                },
            )
        }
        return if (state == PageState.OTHER && !redirectedToDashboard && HostPolicy.isAllowed(url, program.allowedHosts)) {
            redirectedToDashboard = true
            BridgeAction.NavigateToDashboard
        } else {
            arm(spec)
        }
    }

    private fun finish(event: BridgeEvent): BridgeAction? {
        if (finished) return null
        finished = true
        return BridgeAction.Emit(event)
    }

    private companion object {
        /** A username-only step, then the password step. */
        const val MAX_FILLS = 2
        const val HTTP_FORBIDDEN = 403
        const val HTTP_TOO_MANY_REQUESTS = 429
        val random = SecureRandom()

        fun randomNonce(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    }
}
