package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitsAdapter
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.Connection
import com.bendourthe.milestone.domain.ConnectionInventory
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.SourceCard
import com.bendourthe.milestone.sync.BenefitsRead
import com.bendourthe.milestone.sync.extract.BenefitTermsReader
import com.bendourthe.milestone.sync.BenefitsSource
import com.bendourthe.milestone.sync.BenefitsStop
import com.bendourthe.milestone.sync.RefreshDetail
import com.bendourthe.milestone.sync.RefreshStep
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BenefitsCoverage
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeMessage
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import com.bendourthe.milestone.sync.extract.ChaseCardOption
import com.bendourthe.milestone.sync.extract.SecondPageKind
import com.bendourthe.milestone.sync.extract.SecondPageOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads Chase cards and benefits (ADR-0009) through every signed-in connection, one at a time, within one shared
 * budget. Each connection uses its own profile; the page follows the owner's path to Benefits, lists the card-selector
 * sheet, then reads each card it has not already read through an earlier connection. Never signs in: a sign-in form
 * stops that connection only. Raw card control ids stay in memory for the read and are stored only as binding hashes.
 * Logs hosts, counts, and fixed outcomes only.
 */
class ChaseBenefitsSource(
    private val profiles: WebViewProfileBackend,
    private val sessions: SessionStore,
    private val connections: suspend (Program) -> List<Connection>,
    private val hasher: () -> BindingHasher,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val onCardReading: (String, String) -> Unit = { _, _ -> },
    /** Program, card name (when known) and the card's position and outcome, numbered across the read's connections. */
    private val onReadProgress: (String, String?, RefreshDetail) -> Unit = { _, _, _ -> },
) : BenefitsSource {
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead = read(program, host, budgetMs, inventoryOnly = false)

    override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead = read(program, host, budgetMs, inventoryOnly = true)

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead =
        if (card.programId == program.programId && bindings.isNotEmpty()) read(program, host, budgetMs, inventoryOnly = false, onlyBindings = bindings)
        else BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)

    private suspend fun read(program: Program, host: WebViewHost, budgetMs: Long, inventoryOnly: Boolean, onlyBindings: Set<String>? = null): BenefitsRead {
        val spec = program.benefits?.takeIf { it.adapter == BenefitsAdapter.CHASE }
            ?: return BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            return BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)
        }
        val deadline = SystemClock.elapsedRealtime() + budgetMs - SCRIPT_MARGIN_MS
        val keys = hasher()
        val inventories = mutableListOf<ConnectionInventory>()
        val read = linkedMapOf<String, List<BenefitDraft>>()
        val readTerms = linkedMapOf<String, Map<String, String>>()
        var stop: BenefitsStop? = null
        // Cards decided so far in this read; each connection reads only cards no earlier connection read.
        var decided = 0
        val report = { name: String?, outcome: String? ->
            onReadProgress(program.programId, name,
                if (outcome == null) RefreshDetail(RefreshStep.READING_CARD, decided + 1)
                else RefreshDetail.cardOutcome(outcome, ++decided, null))
        }
        for (connection in connections(program)) {
            if (sessions.get(connection.connectionId) == null) continue
            val left = deadline - SystemClock.elapsedRealtime()
            if (left < MIN_CONNECTION_MS) {
                stop = BenefitsStop.BUDGET
                break
            }
            // Cards earlier connections decided, so this connection's list adds to the program's found count.
            val before = decided
            val result = host.withAttachedWebView { webView ->
                val run = Run(webView, program, spec, connection, keys, read.keys.toSet(), SystemClock.elapsedRealtime() + left, inventoryOnly, onlyBindings, report) { count ->
                    onReadProgress(program.programId, null, RefreshDetail(RefreshStep.CARDS_FOUND, before + count))
                }
                try {
                    run.start()
                    withTimeoutOrNull(left.coerceAtLeast(1_000)) { run.done.await() } ?: run.result(BenefitsStop.BUDGET)
                } finally {
                    run.destroy()
                    val cancelled = !currentCoroutineContext().isActive
                    DiagnosticLog.i(TAG, "${program.programId} benefits connection=${connection.sortOrder} read: ${run.summary(cancelled)}")
                }
            }
            result.inventory?.let(inventories::add)
            read.putAll(result.benefits)
            readTerms.putAll(result.terms)
            // A stopped sign-in (page limit, renderer loss, or its own time) leaves later sign-ins to the shared
            // deadline, which the loop checks before starting each one.
            if (result.stop == BenefitsStop.BUDGET) stop = BenefitsStop.BUDGET
            if (result.stop == BenefitsStop.SIGNED_OUT) stop = stop ?: BenefitsStop.SIGNED_OUT
        }
        return BenefitsRead(null, emptyMap(), stop = stop, inventories = inventories, bindingBenefits = read, bindingTerms = readTerms)
    }

    /** What one connection's read produced. */
    private class ConnectionResult(val inventory: ConnectionInventory?, val benefits: Map<String, List<BenefitDraft>>, val stop: BenefitsStop?,
        val terms: Map<String, Map<String, String>> = emptyMap())

    /** One connection's read; every method runs on the main thread. */
    private inner class Run(
        private val webView: WebView,
        private val program: Program,
        private val spec: BenefitsSpec,
        private val connection: Connection,
        private val keys: BindingHasher,
        private val alreadyRead: Set<String>,
        private val deadline: Long,
        private val inventoryOnly: Boolean,
        private val onlyBindings: Set<String>?,
        /** Card name and outcome ("read" or "failed"); a null outcome means the card is being read. */
        private val report: (String?, String?) -> Unit,
        /** How many cards this connection will read, once its card list arrived. */
        private val found: (Int) -> Unit = {},
    ) {
        val done = CompletableDeferred<ConnectionResult>()
        private val profileName = ConnectionSessions.profileName(connection.connectionId)
        private val script = webView.context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }
        private val origins = program.allowedHosts.map { "https://$it" }.toSet()
        private var nonce: String? = null
        private var reply: JavaScriptReplyProxy? = null
        private var cards: List<ChaseCardOption>? = null
        private var complete = false
        private var target: String? = null
        private val benefits = linkedMapOf<String, List<BenefitDraft>>()
        /** Each read card's terms (v0.10.0 Phase 5), and the terms the current card's page sent before its result. */
        private val terms = linkedMapOf<String, Map<String, String>>()
        private val pendingTerms = mutableListOf<Pair<String, String>>()
        private val failed = linkedSetOf<String>()
        private var pages = 0
        private var unreadable: String? = null
        private val startedAt = SystemClock.elapsedRealtime()
        private var destroyed = false
        private var retried = false
        private val readCounter = readsStarted.incrementAndGet()
        private var cardsLogged = 0

        /** The home page's grouping for this read: card ending to true when listed under a business. Memory only. */
        private val homeGroups = mutableMapOf<String, Boolean>()

        fun start() {
            WebViewConfig.configure(webView, profileName)
            profiles.register(profileName, webView)
            WebViewCompat.addWebMessageListener(webView, BridgeProtocol.JS_OBJECT_NAME, origins) { view, message, _, isMainFrame, proxy ->
                if (!isMainFrame || done.isCompleted) return@addWebMessageListener
                if (message.data == READY) {
                    pages++
                    // A page that keeps reloading stops this connection. The limit grows with the listed cards, since a
                    // site may reload the page for each card; after the list, stopping leaves the rest unread (BUDGET).
                    if (pages > BASE_PAGES + PAGES_PER_CARD * (cards?.size ?: 0)) {
                        unreadable = "navigation"
                        return@addWebMessageListener finish(if (cards == null) null else BenefitsStop.BUDGET)
                    }
                    reply = proxy
                    sendConfig()
                    return@addWebMessageListener
                }
                onMessage(BridgeProtocol.parse(message.data, nonce, pageUrl = view.url, benefits = spec))
            }
            WebViewCompat.addDocumentStartJavaScript(webView, script, origins)
            webView.webViewClient = Client()
            webView.webChromeClient = WebViewConfig.DenyingChromeClient()
            webView.loadUrl(spec.entryUrl)
        }

        private fun sendConfig() {
            val fresh = newNonce()
            nonce = fresh
            val timeout = (deadline - SystemClock.elapsedRealtime()).coerceIn(1_000, PAGE_TIMEOUT_MS)
            reply?.postMessage(BridgeProtocol.chaseBenefitsConfig(spec, fresh, timeout, listCards = cards == null, targetControl = target))
        }

        private fun onMessage(message: BridgeMessage?) {
            when (message) {
                is BridgeMessage.ChaseKinds -> homeGroups.putAll(message.business)
                is BridgeMessage.ChaseCards -> {
                    cards = message.cards
                    complete = message.complete
                    if (inventoryOnly) { finish(null); return }
                    found(message.cards.count { option ->
                        val hash = keys.hash(program.programId, option.control)
                        hash !in alreadyRead && (onlyBindings == null || hash in onlyBindings)
                    })
                    // The page goes on to read the card it shows; when an earlier connection already read that card,
                    // move straight to the next card instead (a new config replaces the page's current run).
                    val shown = message.cards.firstOrNull { it.selected }
                    if (shown != null && (keys.hash(program.programId, shown.control) in alreadyRead ||
                            onlyBindings != null && keys.hash(program.programId, shown.control) !in onlyBindings)) next()
                    else shown?.let { onCardReading(program.programId, it.name); report(it.name, null) }
                }
                is BridgeMessage.BenefitTerms -> if (pendingTerms.size < BridgeProtocol.MAX_TERMS_HEADINGS) pendingTerms += message.title to message.terms
                is BridgeMessage.ChaseBenefits -> {
                    val known = cards?.any { it.control == message.control } == true &&
                        (onlyBindings == null || keys.hash(program.programId, message.control) in onlyBindings)
                    val expected = target == null || message.control == target
                    if (known && expected) {
                        val hash = keys.hash(program.programId, message.control)
                        benefits[hash] = message.drafts
                        // The page sent this card's terms just before its result; lines with its ending are dropped.
                        val digits = cards?.firstOrNull { it.control == message.control }?.lastDigits
                        BenefitTermsReader.keyed(pendingTerms, digits).takeIf { it.isNotEmpty() }?.let { terms[hash] = it }
                    }
                    else target?.let(failed::add)
                    pendingTerms.clear()
                    report(cards?.firstOrNull { it.control == message.control }?.name, if (known && expected) "read" else "failed")
                    DiagnosticLog.i(TAG, "${program.programId} benefits card: outcome=${if (known && expected) "read" else "mismatch"} rows=${message.rows} trackers=${message.trackers} credits=${message.credits} used=${message.used} opened=${message.opened} missed=${message.missed} expanded=${message.expanded} ${message.visitFacts} termsPanels=${message.termsPanels}")
                    cardsLogged++
                    // Chase shows a card's benefits on one page, so there is never a second page to report.
                    if (BuildConfig.DEBUG) DiagnosticLog.i(TAG, BenefitsCoverage.of(program.programId, cardsLogged, readCounter,
                        if (known && expected) message.drafts else emptyList(), SecondPageKind.NONE, SecondPageOutcome.NONE).toLogLine())
                    next()
                }
                is BridgeMessage.ChaseUnreadable -> {
                    DiagnosticLog.i(TAG, "${program.programId} benefits page unreadable (${message.why}${message.step?.let { " at $it" }.orEmpty()})" +
                        message.counts?.let {
                            if (message.step == "page") " counts (sheets,pages,pagesVisible,benefitIdsVisible)=$it"
                            else " counts (sheets,listItems,labelled,labelledVisible,labelledByAttribute)=$it"
                        }.orEmpty())
                    if (cards == null) {
                        // The path to Benefits sometimes stalls on a slow page: start it over once from the dashboard.
                        // A card-only read returns incomplete if the issuer exposes no control.
                        // Reopening that same dashboard can delay Offers without yielding a new route.
                        val retryable = message.why in RETRYABLE_PATH && !(inventoryOnly && message.why == "noControl")
                        if (!retried && retryable && deadline - SystemClock.elapsedRealtime() >= MIN_CONNECTION_MS) {
                            retried = true
                            DiagnosticLog.i(TAG, "${program.programId} benefits path started over")
                            webView.loadUrl(spec.entryUrl)
                            return
                        }
                        unreadable = message.why
                        return finish(null)
                    }
                    target?.let { control ->
                        failed += control
                        report(cards?.firstOrNull { it.control == control }?.name, "failed")
                    }
                    next()
                }
                is BridgeMessage.Event -> if (message.event == BridgeEvent.LoginRequired) finish(BenefitsStop.SIGNED_OUT)
                else -> Unit
            }
        }

        /** The next card this connection lists and nobody has read yet, or finish; past the budget the rest stay unread. */
        private fun next() {
            pendingTerms.clear()
            val waiting = cards.orEmpty().filter { option ->
                val hash = keys.hash(program.programId, option.control)
                hash !in benefits && hash !in alreadyRead && option.control !in failed && (onlyBindings == null || hash in onlyBindings)
            }
            if (waiting.isEmpty()) return finish(null)
            if (deadline - SystemClock.elapsedRealtime() < MIN_CARD_MS) return finish(BenefitsStop.BUDGET)
            target = waiting.first().control
            onCardReading(program.programId, waiting.first().name)
            report(waiting.first().name, null)
            sendConfig()
        }

        private fun finish(stop: BenefitsStop?) {
            if (!done.isCompleted) done.complete(result(stop))
        }

        fun result(stop: BenefitsStop?): ConnectionResult {
            val listed = cards
            val inventory = listed?.let { options ->
                // A home-page group applies only to an ending that appears once in the list, so it cannot reach the wrong card.
                val unique = options.mapNotNull { it.lastDigits }.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
                fun segmentOf(digits: String?) = digits?.takeIf { it in unique }?.let(homeGroups::get)
                    ?.let { business -> if (business) CardSegment.BUSINESS else CardSegment.PERSONAL }
                ConnectionInventory(
                    program.programId,
                    connection.connectionId,
                    options.map { SourceCard(keys.hash(program.programId, it.control), it.name, it.lastDigits, segmentOf(it.lastDigits)) },
                    complete = complete && stop == null,
                )
            }
            return ConnectionResult(inventory, benefits.toMap(), stop, terms.toMap())
        }

        /** [cancelled] marks a read stopped from outside (MileStone left the screen, Sign out), not by its own budget. */
        fun summary(cancelled: Boolean): String =
            "pages=$pages cards=${cards?.size ?: "none"} complete=$complete read=${benefits.size} failed=${failed.size} " +
                "unreadable=${unreadable ?: "none"} total=${SystemClock.elapsedRealtime() - startedAt}ms " +
                "stop=${if (done.isCompleted) done.getCompleted().stop ?: "none" else if (cancelled) "cancelled" else "budget"}"

        fun destroy() {
            if (destroyed) return
            destroyed = true
            reply = null
            profiles.unregister(profileName, webView)
            webView.stopLoading()
        }

        private inner class Client : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                if (HostPolicy.isAllowed(url, program.allowedHosts)) return false
                DiagnosticLog.i(TAG, "${program.programId} benefits navigation blocked to ${HostPolicy.httpsHost(url) ?: request.url.scheme}")
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) onMessage(BridgeMessage.ChaseUnreadable("timeout", null))
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                interceptor?.invoke(request)

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                DiagnosticLog.w(TAG, "Renderer gone during the ${program.programId} benefits read")
                finish(BenefitsStop.BUDGET)
                return true
            }
        }
    }

    companion object {
        private const val TAG = "MileStoneBenefits"
        private const val SCRIPT_ASSET = "extract.js"
        private const val READY = """{"type":"ready"}"""
        private const val SCRIPT_MARGIN_MS = 2_000L

        /** Numbers each connection read, so two reads of one card are told apart in the log without naming the card. */
        private val readsStarted = AtomicInteger()
        private const val PAGE_TIMEOUT_MS = 30_000L
        /** A connection or a card is started only with at least this much budget left. */
        private const val MIN_CONNECTION_MS = 20_000L
        private const val MIN_CARD_MS = 8_000L

        /** Path failures before the card list that one fresh start from the dashboard may fix. */
        private val RETRYABLE_PATH = setOf("navigation", "noControl", "timeout")
        /** Page loads (ready messages) one connection may use before its card list: dashboard, card, Benefits, plus slack. */
        private const val BASE_PAGES = 8

        /**
         * Extra page loads allowed per listed card: its own page, plus opening and leaving each credit page the script
         * may visit (at most 8 per card, `CHASE_MAX_VISITS` in extract.js). The shared deadline still bounds the read.
         */
        private const val PAGES_PER_CARD = 2 + 2 * 8

        private val random = java.security.SecureRandom()

        private fun newNonce(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    }
}
