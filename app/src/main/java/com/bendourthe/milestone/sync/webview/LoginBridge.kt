package com.bendourthe.milestone.sync.webview

import android.graphics.Bitmap
import android.net.http.SslError
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.BuildConfig
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Drives one unused [webView] for one program, isolated in that program's session profile. The same
 * navigation policy and message listener serve the interactive sign-in and the [headless] refresh.
 */
class LoginBridge(
    val webView: WebView,
    private val program: Program,
    private val profiles: WebViewProfileBackend,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    headless: Boolean = false,
    scriptTimeoutMs: Long = BridgeProtocol.DEFAULT_TIMEOUT_MS,
    private val autoSignIn: AutoSignInSupport = AutoSignInSupport.NONE,
    private val clock: () -> Long = System::currentTimeMillis,
    startAtLogin: Boolean = false,
    /** Whose session this is: the program itself, or one of its additional sign-ins (ADR-0009). */
    sessionKey: String = program.programId,
    remainingScriptTimeoutMs: () -> Long = { scriptTimeoutMs },
    /** Read-only pending-card discovery; omitted for Capture and headless balance reads. */
    private val onChaseOffersPage: (suspend (com.bendourthe.milestone.sync.extract.ChaseOfferAccount,
        com.bendourthe.milestone.sync.extract.ChaseOfferObservation) -> Unit)? = null,
    /** The sign-in's time budget; code waits pause it (ADR-0012). Null for visible sign-ins and session reads. */
    private val deadline: com.bendourthe.milestone.sync.SignInDeadline? = null,
    /** Whether app approval may be chosen right now (presence, ADR-0012). */
    approvalAllowedNow: () -> Boolean = { false },
    /** Records that MileStone is signing in to this program, so its code texts read as MileStone's. */
    private val signInActivity: com.bendourthe.milestone.sync.mfa.SignInActivity? = null,
    /** How long an app approval is waited for. */
    private val approvalWaitMs: Long = APPROVAL_WAIT_MS,
) {
    private val session = BridgeSession(program, headless, scriptTimeoutMs, autoSignIn = autoSignIn.plan,
        startAtLogin = startAtLogin, remainingScriptTimeoutMs = remainingScriptTimeoutMs, approvalAllowedNow = approvalAllowedNow)

    /** The verification method that led to the balance, once one did. */
    val succeededMethod get() = session.succeededMethod

    /** When MileStone last chose a verification method; a code for it counts only from then. */
    private var methodChosenAtMs: Long? = null

    /** The running approval window, cancelled when the sign-in ends (ADR-0012). */
    private var approvalTimer: kotlinx.coroutines.Job? = null

    private fun startApprovalWait(timeoutMs: Long, reply: JavaScriptReplyProxy) {
        if (approvalTimer?.isActive == true) return
        deadline?.beginWait(com.bendourthe.milestone.sync.SignInDeadline.Wait.APPROVAL, timeoutMs)
        autoSignIn.approvalStarted()
        DiagnosticLog.i(TAG, "${program.programId} waiting for app approval up to ${timeoutMs / 1000} s")
        approvalTimer = scope.launch {
            kotlinx.coroutines.delay(timeoutMs)
            deadline?.endWait()
            handle(session.approvalExpired(), reply)
            session.drainLogs().forEach { DiagnosticLog.i(TAG, "${program.programId} $it") }
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var signInSubmittedAtMs: Long? = null
    private val profileName = SessionProfiles.profileName(sessionKey)
    private val script = webView.context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }
    private val _events = Channel<BridgeEvent>(Channel.BUFFERED)
    private val _externalLinks = Channel<String>(Channel.CONFLATED)
    private val _host = MutableStateFlow<String?>(null)
    private val _progress = MutableStateFlow(0)
    private val _canGoBack = MutableStateFlow(false)
    private val _canGoForward = MutableStateFlow(false)
    private var signingIn = false

    /** Once per bridge: MileStone typed the password, expects a texted code, or shows its sign-in window. */
    private fun markSigningIn() {
        if (signingIn) return
        signingIn = true
        signInActivity?.begin(program.programId)
    }
    private val _challengeShown = MutableStateFlow(false)
    private var destroyed = false
    private var profileConfigured = false
    private var documentGeneration = 0L
    internal val captureGeneration get() = documentGeneration
    private var loggedSignInErrors = 0
    private var serverErrorReloads = 0

    val events: Flow<BridgeEvent> = _events.receiveAsFlow()

    /** Off-site https links the user may choose to open in their browser. */
    val externalLinks: Flow<String> = _externalLinks.receiveAsFlow()
    val host: StateFlow<String?> = _host.asStateFlow()
    val progress: StateFlow<Int> = _progress.asStateFlow()
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    /** True only after the user moved back, as in a browser (D8). */
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    /** A robot check is on the visible page; swipe navigation is off while it shows (D8). */
    val challengeShown: StateFlow<Boolean> = _challengeShown.asStateFlow()

    fun start(beforeLoad: () -> Unit = {}) {
        // The visible sign-in window is MileStone's too: a code it brings is not a stranger's.
        if (!session.headless) markSigningIn()
        WebViewConfig.configure(webView, profileName)
        profileConfigured = true
        profiles.register(profileName, webView)
        if (!session.isSupported ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            _events.trySend(BridgeEvent.Unsupported)
            return
        }
        WebViewCompat.addWebMessageListener(webView, BridgeProtocol.JS_OBJECT_NAME, session.originRules) { _, message, sourceOrigin, isMainFrame, reply ->
            handle(session.onMessage(message.data, sourceOrigin.toString(), isMainFrame), reply)
            if (session.textCodeExpected) markSigningIn()
            session.drainLogs().forEach { DiagnosticLog.i(TAG, "${program.programId} $it") }
            _challengeShown.value = session.challengeShown
        }
        WebViewCompat.addDocumentStartJavaScript(webView, script, session.originRules)
        webView.webViewClient = Client()
        webView.webChromeClient = object : WebViewConfig.DenyingChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                _progress.value = newProgress
            }
        }
        beforeLoad()
        webView.loadUrl(session.firstUrl)
        if (program.programId == "chase" && onChaseOffersPage != null) scope.launch {
            val observer = ChaseOfferPageObserver(webView)
            var lastUrl: String? = null
            var lastLabel: String? = null
            while (!destroyed) {
                try {
                    val read = observer.read { documentGeneration }
                    if (read != null && (lastUrl != webView.url || read.context.label != null && read.context.label != lastLabel)) {
                        onChaseOffersPage.invoke(read.account, read.context)
                        lastUrl = webView.url
                        lastLabel = read.context.label
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) {
                    DiagnosticLog.w(TAG, "${program.programId} Offers observation stopped")
                    break
                }
                kotlinx.coroutines.delay(1_500)
            }
        }
    }

    /** Opens a copied sign-in link when it belongs to this program; returns false otherwise. */
    fun openPastedLink(text: CharSequence?): Boolean {
        val url = session.pastedLink(text) ?: return false
        webView.loadUrl(url)
        return true
    }

    fun goBack() {
        if (!webView.canGoBack()) return
        session.onHistoryMove()
        webView.goBack()
    }

    fun goForward() {
        if (!webView.canGoForward()) return
        session.onHistoryMove()
        webView.goForward()
    }

    /**
     * Writes this program's cookies to disk now. WebView keeps session cookies across app restarts only
     * once they are written, and its own periodic write is lost when the process is killed first.
     */
    private fun flushCookies() {
        if (!profileConfigured) return
        val manager = if (WebViewConfig.supportsProfiles) {
            ProfileStore.getInstance().getProfile(profileName)?.cookieManager
        } else {
            CookieManager.getInstance()
        }
        manager?.flush()
    }

    internal fun inspectSubmissionShape(onResult: (String) -> Unit) {
        webView.evaluateJavascript(SUBMIT_SHAPE_JS) { onResult(it) }
    }

    internal fun inspectFormReadiness(onResult: (String) -> Unit) {
        webView.evaluateJavascript(FORM_READINESS_SHAPE_JS) {
            onResult(it?.takeIf(FORM_READINESS_PATTERN::matches) ?: "unavailable")
        }
    }

    private fun diagnosticArray(encoded: String?, fields: Int): JSONArray? =
        encoded?.takeIf { it.length <= 4_096 }?.let {
            runCatching { JSONArray(it).takeIf { values -> values.length() == fields } }.getOrNull()
        }

    private fun countMetadata(value: String?, fields: Int): String =
        value?.takeIf { it.length <= fields * 8 && Regex("\\d{1,7}(?:,\\d{1,7}){${fields - 1}}").matches(it) }
            ?.let(JSONObject::quote) ?: "unavailable"

    private fun stopDiagnostics(event: BridgeEvent.AutoSignInStopped) {
        val scripts = listOf(SIGN_IN_SHAPE_JS, TEXT_FIELDS_JS, ERROR_MARKERS_JS, SUBMIT_SHAPE_JS) +
            if (BuildConfig.DEBUG) listOf(FORM_READINESS_SHAPE_JS) else emptyList()
        // A hung page may never answer the diagnostics script; the stop (a refused password above all) is delivered
        // anyway after a short wait, so it can never turn into a retryable timeout (G22).
        var delivered = false
        val fallback = scope.launch {
            kotlinx.coroutines.delay(STOP_DIAGNOSTICS_WAIT_MS)
            if (delivered) return@launch
            delivered = true
            DiagnosticLog.i(TAG, "${program.programId} sign-in stopped (${event.why}); diagnostics unavailable: the page did not answer")
            deliver(event)
        }
        webView.evaluateJavascript(scripts.joinToString(",", "[", "]")) { encoded ->
            fallback.cancel()
            if (delivered) return@evaluateJavascript
            delivered = true
            val values = diagnosticArray(encoded, scripts.size)
            val shape = countMetadata(values?.optString(0), 11)
            val fields = values?.optString(1)?.takeIf { it.length <= 1_024 && TEXT_FIELD_PATTERN.matches(it) }
                ?.let(JSONObject::quote) ?: "unavailable"
            DiagnosticLog.i(TAG, "${program.programId} sign-in stopped (${event.why}); filled ${session.filledFields}; shape (passwords,texts,codes,radios,checkboxes,buttons,textOption,maskedOption,sendCode,saveDevice,appOption): $shape")
            DiagnosticLog.i(TAG, "${program.programId} text boxes (type/autocomplete/maxlength/inputmode): $fields")
            DiagnosticLog.i(TAG, "${program.programId} error markers (alertShown,alertHidden,liveShown,liveHidden,invalidPasswords,invalidOthers): ${countMetadata(values?.optString(2), 6)}")
            DiagnosticLog.i(TAG, "${program.programId} submit shape (password,form,formCandidates,formMatches,globalMatches,target,submitTarget,sameForm,buttonTypeControls,invalidVisibleInputs): ${countMetadata(values?.optString(3), 10)}")
            if (BuildConfig.DEBUG) DiagnosticLog.i(TAG, "${program.programId} form readiness (password,form,controls,disabled,submitCandidates,invalidVisible,invalidHidden,busy,requestSubmit,readOnlyPassword): ${countMetadata(values?.optString(4), 10)}")
            deliver(event)
        }
    }

    private fun handle(action: BridgeAction?, reply: JavaScriptReplyProxy) {
        when (action) {
            is BridgeAction.Reply -> reply.postMessage(action.config)
            is BridgeAction.Emit -> if (session.headless && action.event is BridgeEvent.Failed) {
                webView.evaluateJavascript(PAGE_SHAPE_JS) { counts ->
                    DiagnosticLog.i(TAG, "${program.programId} page shape (elements,frames,lists,rewardTiles,listItems,inputs,buttons,state,readableFrames): $counts")
                    deliver(action.event)
                }
            } else if (session.headless && action.event is BridgeEvent.AutoSignInStopped) {
                stopDiagnostics(action.event)
            } else {
                deliver(action.event)
            }
            BridgeAction.NavigateToDashboard -> webView.loadUrl(program.dashboardUrl)
            BridgeAction.NavigateToLogin -> webView.loadUrl(program.loginUrl)
            BridgeAction.FillCredentials -> scope.launch {
                val saved = autoSignIn.credentials()
                if (saved == null) {
                    handle(session.credentialsUnavailable(), reply)
                } else {
                    session.fillCommand(saved.username, saved.password, saved.lastName)?.let {
                        signInSubmittedAtMs = clock()
                        if (BuildConfig.DEBUG) DiagnosticLog.i(TAG,
                            "${program.programId} saved field availability (username,password,lastName): " +
                                listOf(saved.username, saved.password, saved.lastName).joinToString(",") { value -> if (value.isNotBlank()) "1" else "0" })
                        DiagnosticLog.i(TAG, "${program.programId} automatic sign-in fields requested on ${_host.value}")
                        markSigningIn()
                        reply.postMessage(it)
                    }
                }
            }
            is BridgeAction.UseMethod -> {
                methodChosenAtMs = clock()
                DiagnosticLog.i(TAG, "${program.programId} method=${action.method} chosen")
                reply.postMessage(action.command)
                if (action.method == com.bendourthe.milestone.sync.mfa.VerificationMethod.APP_APPROVAL) {
                    startApprovalWait(approvalWaitMs, reply)
                }
            }
            is BridgeAction.AwaitApproval -> startApprovalWait(minOf(action.timeoutMs, approvalWaitMs), reply)
            is BridgeAction.AwaitCode -> scope.launch {
                // A code counts only from when its method was chosen, or from this session's own password submission.
                // A verification page resumed with nothing submitted here keeps the short lookback for a code
                // that was sent just before (sign-in recovery handbook, "Step Detection").
                val since = methodChosenAtMs ?: signInSubmittedAtMs ?: (clock() - CODE_LOOKBACK_MS)
                deadline?.beginWait(com.bendourthe.milestone.sync.SignInDeadline.Wait.CODE, action.timeoutMs)
                val code = try {
                    autoSignIn.awaitCode(com.bendourthe.milestone.sync.mfa.CodeRequest(action.source, action.timeoutMs, since))
                } finally {
                    deadline?.endWait()
                }
                if (code == null) {
                    DiagnosticLog.i(TAG, "${program.programId} no verification code arrived source=${action.source}")
                    handle(session.codeUnavailable(), reply)
                } else {
                    session.codeCommand(code)?.let {
                        DiagnosticLog.i(TAG, "${program.programId} verification code entered")
                        reply.postMessage(it)
                    }
                }
            }
            is BridgeAction.Log -> DiagnosticLog.i(TAG, "${program.programId} ${action.line}")
            null -> Unit
        }
    }

    /** Stop bridge work; a lending host remains responsible for destroying its borrowed view. */
    fun destroy(destroyWebView: Boolean = true) {
        if (destroyed) return
        destroyed = true
        if (signingIn) signInActivity?.end(program.programId)
        if (session.headless && BuildConfig.DEBUG) {
            DiagnosticLog.i(TAG, "${program.programId} headless closed on ${_host.value}, pages=${session.readyCount} generation=$documentGeneration progress=${_progress.value} finished=${session.finished} ${session.lastTimeout ?: "no-page-timeout"}")
        }
        scope.cancel()
        flushCookies()
        profiles.unregister(profileName, webView)
        webView.stopLoading()
        if (destroyWebView) {
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.destroy()
        }
    }

    private fun deliver(event: BridgeEvent) {
        approvalTimer?.cancel()
        if (deadline?.waiting == true) deadline.endWait()
        if (event is BridgeEvent.Extracted) flushCookies()
        if (session.headless && event !is BridgeEvent.Extracted) {
            DiagnosticLog.i(TAG, "${program.programId} headless $event on ${_host.value}, pages=${session.readyCount}, ${session.lastTimeout}")
        } else if (session.headless) {
            DiagnosticLog.i(TAG, "${program.programId} headless balance read on ${_host.value}")
        }
        _events.trySend(event)
    }

    private fun fail(reason: FailureReason) {
        (session.fail(reason) as? BridgeAction.Emit)?.let { deliver(it.event) }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            if (session.staysInWebView(url)) return false
            val mode = if (session.headless) "headless" else "interactive"
            DiagnosticLog.i(TAG, "${program.programId} $mode navigation blocked to ${HostPolicy.httpsHost(url) ?: request.url.scheme}")
            if (!session.headless && HostPolicy.httpsHost(url) != null) _externalLinks.trySend(url)
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = navigated(view, url)

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = navigated(view, url)

        override fun onPageFinished(view: WebView, url: String) {
            flushCookies()
            if (!session.headless || !BuildConfig.DEBUG || destroyed || !HostPolicy.isAllowed(url, program.allowedHosts)) return
            val generation = documentGeneration
            webView.evaluateJavascript("[$PAGE_SHAPE_JS,$FORM_READINESS_SHAPE_JS]") { encoded ->
                if (!destroyed && generation == documentGeneration) {
                    val values = diagnosticArray(encoded, 2)
                    val counts = values?.optString(0)?.let(JSONObject::quote)?.takeIf(PAGE_SHAPE_PATTERN::matches) ?: "unavailable"
                    val readiness = countMetadata(values?.optString(1), 10)
                    DiagnosticLog.i(TAG, "${program.programId} loaded page shape (elements,frames,lists,rewardTiles,listItems,inputs,buttons,state,readableFrames): $counts")
                    DiagnosticLog.i(TAG, "${program.programId} loaded form readiness (password,form,controls,disabled,submitCandidates,invalidVisible,invalidHidden,busy,requestSubmit,readOnlyPassword): $readiness")
                }
            }
        }

        private fun navigated(view: WebView, url: String) {
            documentGeneration++
            session.onNavigated(url)
            _host.value = HostPolicy.httpsHost(url) ?: url.toUri().host
            _canGoBack.value = view.canGoBack()
            _canGoForward.value = view.canGoForward()
            _challengeShown.value = session.challengeShown
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            DiagnosticLog.w(TAG, "TLS error on ${HostPolicy.httpsHost(error.url)}")
            fail(FailureReason.Tls)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            val url = request.url.toString()
            if (request.isForMainFrame && response.statusCode >= 400 && session.isDashboard(url)) {
                DiagnosticLog.w(TAG, "HTTP ${response.statusCode} on ${HostPolicy.httpsHost(url)}")
                // A bot check answers 429 with a page that verifies the browser and reloads itself (Hyatt), so the
                // page keeps its normal time limit instead of failing at once.
                // A server error on the balance page is often momentary (Hilton's 500s), so the page is loaded once more.
                if (response.statusCode >= HTTP_SERVER_ERROR && serverErrorReloads < MAX_SERVER_ERROR_RELOADS) {
                    serverErrorReloads++
                    view.postDelayed({ if (!destroyed) view.loadUrl(url) }, SERVER_ERROR_RELOAD_DELAY_MS)
                } else if (response.statusCode != HTTP_TOO_MANY_REQUESTS) {
                    fail(FailureReason.Network(response.statusCode))
                }
            } else if (session.signInSubmitted && response.statusCode >= 400) {
                // Tells a refused password (401) from a bot check that rejected the submit (403, 429).
                session.onSignInHttpStatus(response.statusCode, request.method)
                if (loggedSignInErrors++ < MAX_SIGN_IN_ERROR_LOGS) {
                    DiagnosticLog.i(TAG, "${program.programId} HTTP ${response.statusCode} ${request.method} on ${HostPolicy.httpsHost(url)} after sign-in")
                }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) fail(FailureReason.Network(null))
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            DiagnosticLog.w(TAG, "Renderer gone for ${program.programId}")
            destroy()
            fail(FailureReason.RendererGone)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            interceptor?.invoke(request)
    }

    private companion object {
        const val TAG = "MileStoneBridge"

        /** How long a stopped sign-in waits for its diagnostics before it is delivered without them (G22). */
        const val STOP_DIAGNOSTICS_WAIT_MS = 3_000L
        private val FORM_READINESS_PATTERN = Regex("\"\\d{1,7}(?:,\\d{1,7}){9}\"")
        private val PAGE_SHAPE_PATTERN = Regex("\"\\d{1,7}(?:,\\d{1,7}){6},(?:loading|interactive|complete),\\d{1,7}\"")
        private const val TEXT_FIELD_TOKEN = "[a-z?-]{1,20}/[a-z?-]{1,20}/-?\\d{1,10}/[a-z?-]{1,20}"
        private val TEXT_FIELD_PATTERN = Regex("(?:$TEXT_FIELD_TOKEN(?: $TEXT_FIELD_TOKEN){0,11})?")
        const val SCRIPT_ASSET = "extract.js"
        const val HTTP_TOO_MANY_REQUESTS = 429
        const val HTTP_SERVER_ERROR = 500
        const val MAX_SERVER_ERROR_RELOADS = 1
        const val SERVER_ERROR_RELOAD_DELAY_MS = 3_000L
        const val MAX_SIGN_IN_ERROR_LOGS = 8

        /** A text sent just before the form was submitted, such as one the bank sent on the previous page, still counts. */
        const val CODE_LOOKBACK_MS = 60_000L

        /** Counts only, across open shadow roots; never text, values, or URLs. */
        const val PAGE_SHAPE_JS = "(function(){function q(s){var n=0;(function v(r){n+=r.querySelectorAll(s).length;" +
            "var a=r.querySelectorAll('*');for(var i=0;i<a.length;i++)if(a[i].shadowRoot)v(a[i].shadowRoot)})(document);return n}" +
            "return [q('*'),q('iframe'),q('mds-list'),q('[data-testid=\"rewards-multi-navigation-tile-TileListId\"]')," +
            "q('mds-list-item'),q('input'),q('button'),document.readyState," +
            "Array.prototype.filter.call(document.querySelectorAll('iframe'),function(f){try{return !!f.contentDocument}catch(e){return false}}).length" +
            "].join(',')})()"

        /**
         * Visible sign-in controls after a stopped automatic sign-in: counts, and whether any short control label
         * matches each delivery or confirmation pattern. Never text, values, or URLs.
         */
        const val SIGN_IN_SHAPE_JS = "(function(){var all=[];(function v(r){var a=r.querySelectorAll('*');" +
            "for(var i=0;i<a.length;i++){all.push(a[i]);if(a[i].shadowRoot)v(a[i].shadowRoot);" +
            "if(a[i].tagName==='IFRAME'){var d=null;try{d=a[i].contentDocument}catch(e){}if(d)v(d)}}})(document);" +
            "function vis(e){if(!e.getClientRects().length)return false;var s=(e.ownerDocument.defaultView||window).getComputedStyle(e);" +
            "return s.visibility!=='hidden'&&s.display!=='none'}" +
            "function n(sel){return all.filter(function(e){return e.matches&&e.matches(sel)&&!e.disabled&&vis(e)})}" +
            "function lab(e){var t=(e.getAttribute('aria-label')||(e.labels&&e.labels[0]&&e.labels[0].textContent)||e.textContent||'')" +
            ".replace(/\\s+/g,' ').trim();return t.length<=80?t:''}" +
            "var c=n('button,[role=button],[role=radio],input[type=radio],label,a[href]').map(lab);" +
            "function any(re){return c.some(function(t){return re.test(t)})?1:0}" +
            "return [n('[type=password]').length,n('input:not([type]),input[type=text],input[type=tel],input[type=number],input[type=email]').length," +
            "n('[autocomplete=one-time-code]').length,n('input[type=radio],[role=radio]').length,n('input[type=checkbox]').length," +
            "n('button,[role=button],input[type=submit]').length,any(/\\b(text( message)?|sms)\\b/i),any(/([*\\u2022x]{2,}|\\d{4}\\b)/i)," +
            "any(/^(continue|next|send( (the |my )?code)?|get (a )?code|text me( the code)?|send text)$/i)," +
            "any(/(save|trust|remember).{0,12}(device|browser|computer)/i),any(/\\b(app|notification|push)\\b/i)].join(',')})()"

        /** Submission structure only: no field values, control text, or URLs leave the page. */
        const val SUBMIT_SHAPE_JS = "(function(){var all=[];(function v(r){var a=r.querySelectorAll('*');" +
            "for(var i=0;i<a.length;i++){all.push(a[i]);if(a[i].shadowRoot)v(a[i].shadowRoot);" +
            "if(a[i].tagName==='IFRAME'){var d=null;try{d=a[i].contentDocument}catch(e){}if(d)v(d)}}})(document);" +
            "function vis(e){if(e.disabled||!e.getClientRects().length)return false;var s=(e.ownerDocument.defaultView||window).getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none'}" +
            "function lab(e){var t=e.getAttribute('aria-label')||(e.labels&&e.labels[0]&&e.labels[0].textContent)||(e.closest('label')&&e.closest('label').textContent)||e.textContent||'';t=t.replace(/\\s+/g,' ').trim();return t.length<=60?t:''}" +
            "var submit=/^(sign in( with password)?|sign on|log in|log on|login|continue|next|submit|verify|confirm|done)$/i,reveal=/^(show|hide|reveal|view)( (the |your )?password)?$|^toggle .*password/i;" +
            "var p=all.filter(function(e){return e.matches('input[type=password]')&&vis(e)})[0],f=p&&(p.form||p.closest('form'));" +
            "var b=f?all.filter(function(e){return e.matches('button,input[type=submit],input[type=button],[role=button]')&&(e.form===f||f.contains(e))&&vis(e)&&!reveal.test(lab(e))&&(submit.test(lab(e))||e.matches('button[type=submit],input[type=submit],button:not([type])'))}):[];" +
            "var own=b.filter(function(e){return submit.test(lab(e))}),global=all.filter(function(e){return e.matches('button,input[type=submit],input[type=button],[role=button],a[href]')&&vis(e)&&submit.test(lab(e))});" +
            "var target=own.filter(function(e){return e.type==='submit'})[0]||own[0]||b.filter(function(e){return e.type==='submit'})[0]||b[0]||global[0];return [p?1:0,f?1:0,b.length,own.length,global.length,target?1:0,target&&target.type==='submit'?1:0,target&&f&&(target.form===f||f.contains(target))?1:0," +
            "all.filter(function(e){return e.matches('button[type=button]')&&vis(e)}).length,all.filter(function(e){return e.matches('input')&&vis(e)&&e.validity&&!e.validity.valid}).length].join(',')})()"

        /** Fixed readiness counts include controls the submit selector omits; no text, values, or URLs leave the page. */
        const val FORM_READINESS_SHAPE_JS = """(function(){
            var all=[];(function visit(root){var nodes=root.querySelectorAll('*');for(var i=0;i<nodes.length;i++){var e=nodes[i];all.push(e);if(e.shadowRoot)visit(e.shadowRoot);if(e.tagName==='IFRAME'){try{if(e.contentDocument)visit(e.contentDocument)}catch(_){}}}})(document);
            function visible(e){if(!e.getClientRects().length)return false;var s=(e.ownerDocument.defaultView||window).getComputedStyle(e);return s.visibility!=='hidden'&&s.display!=='none'}
            var p=all.filter(function(e){return e.matches('input[type=password]')&&visible(e)})[0],f=p&&(p.form||p.closest('form')),fields=f?Array.prototype.slice.call(f.elements):[];
            var controls=f?all.filter(function(e){return e.matches('button,input[type=submit],input[type=button],[role=button]')&&(e.form===f||f.contains(e))&&visible(e)}):[];
            var submit=/^(sign in( with password)?|sign on|log in|log on|login|continue|next|submit|verify|confirm|done)$/i;
            function candidate(e){var t=(e.getAttribute('aria-label')||e.textContent||'').replace(/\s+/g,' ').trim();return submit.test(t)||e.matches('button[type=submit],input[type=submit],button:not([type])')}
            function invalid(e){return !e.disabled&&e.validity&&!e.validity.valid}
            var busy=!!(f&&f.closest('[aria-busy=true]'))||fields.some(function(e){return !!e.closest('[aria-busy=true]')});
            return [p?1:0,f?1:0,controls.length,controls.filter(function(e){return e.disabled||e.getAttribute('aria-disabled')==='true'}).length,controls.filter(candidate).length,fields.filter(function(e){return invalid(e)&&visible(e)}).length,fields.filter(function(e){return invalid(e)&&!visible(e)}).length,busy?1:0,f&&f.requestSubmit?1:0,p&&p.readOnly?1:0].join(',')
        })()"""

        /** Attribute tokens of the visible text boxes, at most 12; never names, labels, or values. */
        const val TEXT_FIELDS_JS = "(function(){var all=[];(function v(r){var a=r.querySelectorAll('input');" +
            "for(var i=0;i<a.length;i++)all.push(a[i]);var s=r.querySelectorAll('*');for(var j=0;j<s.length;j++){" +
            "if(s[j].shadowRoot)v(s[j].shadowRoot);if(s[j].tagName==='IFRAME'){var d=null;try{d=s[j].contentDocument}catch(e){}if(d)v(d)}}})(document);" +
            "function t(x){return /^[a-z-]{0,20}$/i.test(x||'')?(x||'-'):'?'}" +
            "return all.filter(function(e){return /^(|text|tel|number|email|password)$/.test(e.getAttribute('type')||'')&&!e.disabled&&e.getClientRects().length})" +
            ".slice(0,12).map(function(e){return [t(e.getAttribute('type')),t(e.getAttribute('autocomplete')),e.maxLength,t(e.getAttribute('inputmode'))].join('/')}).join(' ')})()"

        /**
         * Counts of the error markers extract.js weighs at a stop: alerts and assertive live regions with text, split by
         * whether they are on screen or screen-reader only (1 px), and fields marked invalid. Never text or values.
         */
        const val ERROR_MARKERS_JS = "(function(){var all=[];(function v(r){var a=r.querySelectorAll('*');" +
            "for(var i=0;i<a.length;i++){all.push(a[i]);if(a[i].shadowRoot)v(a[i].shadowRoot);" +
            "if(a[i].tagName==='IFRAME'){var d=null;try{d=a[i].contentDocument}catch(e){}if(d)v(d)}}})(document);" +
            "function vis(e){if(!e.getClientRects().length)return false;var s=(e.ownerDocument.defaultView||window).getComputedStyle(e);" +
            "return s.visibility!=='hidden'&&s.display!=='none'}" +
            "function on(e){var b=e.getBoundingClientRect();return b.width>1&&b.height>1}" +
            "function said(sel){return all.filter(function(e){return e.matches(sel)&&vis(e)&&(e.textContent||'').trim().length>0})}" +
            "var al=said('[role=alert]'),li=said('[aria-live=assertive]'),bad=all.filter(function(e){return e.matches('[aria-invalid=true]')&&vis(e)});" +
            "function n(l,f){return l.filter(f).length}" +
            "return [n(al,on),n(al,function(e){return !on(e)}),n(li,on),n(li,function(e){return !on(e)})," +
            "n(bad,function(e){return e.type==='password'}),n(bad,function(e){return e.type!=='password'})].join(',')})()"
    }
}
