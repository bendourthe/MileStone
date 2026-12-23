package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.BenefitsRead
import com.bendourthe.milestone.sync.BenefitsSource
import com.bendourthe.milestone.sync.BenefitsStop
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BenefitsCardReads
import com.bendourthe.milestone.sync.extract.BenefitsCoverage
import com.bendourthe.milestone.sync.extract.BenefitsReadBudget
import com.bendourthe.milestone.sync.extract.BenefitsReader
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeMessage
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import com.bendourthe.milestone.sync.extract.PageDiagnostics
import com.bendourthe.milestone.sync.extract.BenefitTermsReader
import com.bendourthe.milestone.sync.extract.SecondPageKind
import com.bendourthe.milestone.sync.extract.SecondPageOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads a program's cards and their benefits in a hidden WebView that reuses the program's session profile
 * (ADR-0008): the first page lists the cards and reads the card it shows, then each other card is reached by
 * pressing its switcher option. Never signs in: a sign-in form stops the read. Cards not reached before the budget
 * ends are reported as not read, so their stored benefits stay. Logs hosts, counts, and stop reasons only: one line
 * per page from its parsed count-only diagnostics, one per card (elapsed time and pages used), and a run summary.
 */
class HeadlessWebViewBenefitsSource(
    private val profiles: WebViewProfileBackend,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val onCardReading: (CardKey, String?) -> Unit = { _, _ -> },
    private val onReadProgress: (String, CardKey?, String?, com.bendourthe.milestone.sync.RefreshDetail) -> Unit = { _, _, _, _ -> },
) : BenefitsSource {
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead = readSelected(program, host, budgetMs, null)

    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long, termsWanted: Set<String>): BenefitsRead =
        readSelected(program, host, budgetMs, null, termsWanted = termsWanted)

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>, wantTerms: Boolean): BenefitsRead =
        if (card.programId == program.programId && CardKey.isValidLastDigits(card.cardId))
            readSelected(program, host, budgetMs, card.cardId, termsWanted = if (wantTerms) setOf(card.cardId) else emptySet())
        else BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)

    override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead =
        readSelected(program, host, budgetMs, null, inventoryOnly = true)

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead =
        if (card.programId == program.programId && CardKey.isValidLastDigits(card.cardId)) readSelected(program, host, budgetMs, card.cardId)
        else BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)

    private suspend fun readSelected(program: Program, host: WebViewHost, budgetMs: Long, onlyDigits: String?, inventoryOnly: Boolean = false,
        termsWanted: Set<String> = emptySet()): BenefitsRead {
        val spec = program.benefits ?: return BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            return BenefitsRead(null, emptyMap(), stop = BenefitsStop.UNSUPPORTED)
        }
        return host.withAttachedWebView { webView ->
            val run = Run(webView, program, spec, BenefitsReadBudget(SystemClock.elapsedRealtime() + budgetMs - SCRIPT_MARGIN_MS), onlyDigits, inventoryOnly,
                termsWanted.filterTo(mutableSetOf()) { onlyDigits == null || it == onlyDigits })
            try {
                run.start()
                withTimeoutOrNull((budgetMs - SCRIPT_MARGIN_MS).coerceAtLeast(1_000)) { run.done.await() } ?: run.result(BenefitsStop.BUDGET)
            } finally {
                run.destroy()
                DiagnosticLog.i(TAG, "${program.programId} benefits read: ${run.summary()}")
            }
        }
    }

    /** One read; every method runs on the main thread. */
    private inner class Run(
        private val webView: WebView,
        private val program: Program,
        private val spec: BenefitsSpec,
        private val budget: BenefitsReadBudget,
        private val onlyDigits: String?,
        private val inventoryOnly: Boolean,
        /** Cards (last digits) whose terms page is read after every card's progress (v0.10.0 Phase 5). */
        private val termsWanted: Set<String>,
    ) {
        val done = CompletableDeferred<BenefitsRead>()
        /** Each read card's terms page slug, from its view-all page's terms link. */
        private val termsSlugs = mutableMapOf<String, String>()
        private val termsTried = mutableSetOf<String>()
        private val termsByCard = mutableMapOf<String, Map<String, String>>()
        /** The terms page being read now, and what it has reported so far. */
        private var termsSlug: String? = null
        private val termsBuffer = mutableListOf<Pair<String, String>>()
        private var termsWatch = 0
        private val profileName = SessionProfiles.profileName(program.programId)
        private val script = webView.context.assets.open(SCRIPT_ASSET).bufferedReader().use { it.readText() }
        private val origins = program.allowedHosts.map { "https://$it" }.toSet()
        /** Null between a source-driven load and the new page's ready message, so nothing from the old page is accepted. */
        private var nonce: String? = null
        private var cards: CardList? = null
        private val reads = BenefitsCardReads()
        private var viewAllWatch = 0
        private val trackerRevisits = mutableSetOf<String>()
        private var revisitingTrackers: String? = null
        private val failed = linkedSetOf<String>()
        private var target: String? = onlyDigits
        private var pages = 0
        private var destroyed = false
        private val startedAt = SystemClock.elapsedRealtime()
        private var cardsDone = 0
        private var pagesAtCardStart = 0
        private val readCounter = readsStarted.incrementAndGet()
        /** The kind of the page whose ready message came last, so a failure can name the second page it hit. */
        private var currentPageKind: String? = null
        private var activityAllowed = true
        private var viewAllAllowed = true
        private var secondKind = SecondPageKind.NONE
        private var secondOutcome = SecondPageOutcome.NONE

        private fun progress(step: com.bendourthe.milestone.sync.RefreshStep, current: Int? = null, total: Int? = null) {
            val key = target?.let { CardKey(program.programId, it) }
            val name = cards?.cards?.firstOrNull { it.lastDigits == target }?.name
            onReadProgress(program.programId, key, name, com.bendourthe.milestone.sync.RefreshDetail(step, current, total))
        }
        private fun totalCards(): Int? = cards?.cards?.count { onlyDigits == null || it.lastDigits == onlyDigits }

        fun start() {
            progress(com.bendourthe.milestone.sync.RefreshStep.DETECTING_CARDS)
            WebViewConfig.configure(webView, profileName)
            profiles.register(profileName, webView)
            WebViewCompat.addWebMessageListener(webView, BridgeProtocol.JS_OBJECT_NAME, origins) { view, message, _, isMainFrame, reply ->
                if (!isMainFrame || done.isCompleted) return@addWebMessageListener
                val data = message.data
                if (data == READY) {
                    pages++
                    val fresh = newNonce()
                    nonce = fresh
                    val kind = spec.kindOf(view.url)
                    currentPageKind = kind
                    if (kind == "terms") {
                        if (termsSlug != null) reply.postMessage(BridgeProtocol.benefitTermsConfig(spec, fresh,
                            budget.pageTimeoutMs(SystemClock.elapsedRealtime())))
                        return@addWebMessageListener
                    }
                    // A terms address that lands on a benefits page (a redirect) ends that terms page; the card read
                    // already done is not repeated.
                    if (termsSlug != null && kind != null) {
                        termsPageDone(null)
                        return@addWebMessageListener
                    }
                    progress(if (kind == "rewards" || kind == "activity") com.bendourthe.milestone.sync.RefreshStep.READING_TRACKERS
                        else com.bendourthe.milestone.sync.RefreshStep.READING_DETAILS,
                        totalCards()?.let { (cardsDone + 1).coerceAtMost(it) }, totalCards())
                    val now = SystemClock.elapsedRealtime()
                    // Decided per card where it starts (its Rewards page); a second page's own ready message changes nothing.
                    if (kind == "rewards") {
                        val waiting = cardsAfterCurrent()
                        activityAllowed = budget.allowsActivityPage(now, waiting)
                        viewAllAllowed = budget.allowsViewAllPage(now, waiting)
                        if (!activityAllowed || !viewAllAllowed) DiagnosticLog.i(TAG, "${program.programId} benefits cut: card index=${cardsDone + 1} " +
                            "activity=${if (activityAllowed) "kept" else "cut"} viewAll=${if (viewAllAllowed) "kept" else "cut"} left=${budget.timeLeftMs(now)}")
                    }
                    // A card's read loads at most its Rewards page, one second page, a Rewards revisit and its list. More
                    // means an expand press changed the address, so the card's later pages press nothing (ADR-0008, 2026-12-13).
                    val expand = pages - pagesAtCardStart <= MAX_PAGES_PER_CARD
                    if (!expand && pages - pagesAtCardStart == MAX_PAGES_PER_CARD + 1) DiagnosticLog.i(TAG, "${program.programId} benefits expand off: card index=${cardsDone + 1}")
                    reply.postMessage(
                        BridgeProtocol.benefitsConfig(
                            spec, fresh, budget.pageTimeoutMs(now), listCards = cards == null && reads.benefits.isEmpty(), targetDigits = target,
                            activityPage = kind != "rewards" || activityAllowed, viewAllPage = kind != "rewards" || viewAllAllowed,
                            expand = expand,
                        ),
                    )
                    return@addWebMessageListener
                }
                onMessage(BridgeProtocol.parse(data, nonce, pageUrl = view.url, benefits = spec))
            }
            WebViewCompat.addDocumentStartJavaScript(webView, script, origins)
            webView.webViewClient = Client()
            webView.webChromeClient = WebViewConfig.DenyingChromeClient()
            webView.loadUrl(spec.entryUrl)
        }

        private fun onMessage(message: BridgeMessage?) {
            if (done.isCompleted) return
            when (message) {
                is BridgeMessage.Cards -> {
                    cards = message.list
                    progress(com.bendourthe.milestone.sync.RefreshStep.CARDS_FOUND, current = totalCards())
                    if (inventoryOnly) finish(null)
                }
                is BridgeMessage.BenefitTerms -> if (termsSlug != null && termsBuffer.size < BridgeProtocol.MAX_TERMS_HEADINGS)
                    termsBuffer += message.title to message.terms
                is BridgeMessage.TermsDone -> termsPageDone(message.headings)
                is BridgeMessage.Benefits -> {
                    if (inventoryOnly) return
                    message.termsSlug?.let { termsSlugs[message.lastDigits] = it }
                    if (target != null && message.lastDigits != target) {
                        reads.onViewAllFailed()
                        failed += target!!
                        logCard("mismatch")
                        return next()
                    }
                    if (onlyDigits == null || message.lastDigits == onlyDigits)
                        onCardReading(CardKey(program.programId, message.lastDigits), cards?.cards?.firstOrNull { it.lastDigits == message.lastDigits }?.name)
                    logPage(message.ready, null)
                    noteSecondPage(message)
                    when (val step = reads.onBenefits(message, selectedCard = target)) {
                        is BenefitsCardReads.Step.Dropped -> {
                            DiagnosticLog.i(TAG, "${program.programId} benefits message dropped: ${step.why}")
                            if (message.page == "viewAll") {
                                (target ?: message.lastDigits.takeIf { digits -> cards?.cards?.any { it.lastDigits == digits } == true })?.let { failed += it }
                                logCard("failed")
                                next()
                            }
                        }
                        BenefitsCardReads.Step.AwaitingViewAll -> {
                            revisitingTrackers = null
                            watchViewAll()
                        }
                        is BenefitsCardReads.Step.Done -> {
                            if (step.outcome == "mismatch") DiagnosticLog.i(TAG, "${program.programId} benefits view-all page dropped: switchMismatch")
                            if (step.listCapped) DiagnosticLog.i(TAG, "${program.programId} benefits list cap hit: ${BenefitsReader.MAX_LISTED}")
                            val mismatched = target != null && step.lastDigits != target
                            if (!mismatched && reads.sectionsRead[step.lastDigits] == BenefitsRead.LIST_SECTIONS && revisitTrackers(step.lastDigits)) return
                            revisitingTrackers = null
                            viewAllWatch++
                            if (mismatched) failed += target!!
                            logCard(if (mismatched) "mismatch" else step.outcome, step.lastDigits)
                            next()
                        }
                    }
                }
                is BridgeMessage.BenefitsUnreadable -> {
                    if (termsSlug != null) return termsPageDone(null)
                    DiagnosticLog.i(TAG, "${program.programId} benefits page unreadable (${message.why}) on ${HostPolicy.httpsHost(webView.url.orEmpty())}")
                    logPage(message.ready, message.why)
                    if (revisitingTrackers != null) {
                        revisitingTrackers = null
                        viewAllWatch++
                        logCard("listUnread")
                        return next()
                    }
                    // An unreadable view-all page leaves the card's list unread; the card itself was read.
                    reads.onViewAllFailed()?.let { listStep ->
                        logCard(listStep.outcome)
                        return next()
                    }
                    // The first page's card failed: with a card list, the other cards are still read.
                    val current = target
                    if (current != null) failed += current
                    if (current != null || cards != null) logCard("failed")
                    if (current == null && cards == null) finish(null) else next()
                }
                // Every card's progress was read before a terms page, so a sign-in form there only ends the terms tier.
                is BridgeMessage.Event -> if (message.event == BridgeEvent.LoginRequired) {
                    if (termsSlug != null) finish(null) else finish(BenefitsStop.SIGNED_OUT)
                }
                else -> Unit
            }
        }

        /**
         * The terms tier (v0.10.0 Phase 5): after every card's progress pages, each wanted card's product terms page
         * while a whole page's time is left. Cards sharing a product share one page. Ends the read when none is left.
         */
        private fun readTermsOrFinish() {
            if (inventoryOnly) return finish(null)
            val next = termsWanted.filter { it in termsSlugs && reads.contains(it) }.map { termsSlugs.getValue(it) }
                .firstOrNull { it !in termsTried } ?: return finish(null)
            val now = SystemClock.elapsedRealtime()
            if (!budget.allowsTermsPage(now)) {
                DiagnosticLog.i(TAG, "${program.programId} benefits terms cut: left=${budget.timeLeftMs(now)}")
                return finish(null)
            }
            val path = BenefitTermsReader.pathOf(next)?.takeIf { spec.accepts("https://${spec.host}$it") }
                ?: run { termsTried += next; return readTermsOrFinish() }
            termsSlug = next
            // Tried once its load starts, so no page reached from it can open it again.
            termsTried += next
            termsBuffer.clear()
            nonce = null
            progress(com.bendourthe.milestone.sync.RefreshStep.READING_TERMS)
            val token = ++termsWatch
            webView.postDelayed({
                if (token == termsWatch && termsSlug == next && !done.isCompleted) {
                    DiagnosticLog.i(TAG, "${program.programId} benefits terms page timed out")
                    termsPageDone(null)
                }
            }, budget.pageTimeoutMs(now) + VIEW_ALL_GRACE_MS)
            webView.loadUrl("https://${spec.host}$path")
        }

        /** Stores what the current terms page reported for every card of its product; [headings] null means it failed. */
        private fun termsPageDone(headings: Int?) {
            val slug = termsSlug ?: return
            termsWatch++
            termsSlug = null
            termsTried += slug
            var stored = 0
            if (headings != null) termsWanted.filter { termsSlugs[it] == slug }.forEach { digits ->
                val keyed = BenefitTermsReader.keyed(termsBuffer, digits)
                if (keyed.isNotEmpty()) termsByCard[digits] = keyed
                stored = keyed.size
            }
            DiagnosticLog.i(TAG, "${program.programId} benefits terms page: headings=${headings ?: "failed"} stored=$stored elapsed=${elapsedMs()}")
            termsBuffer.clear()
            readTermsOrFinish()
        }

        /** Updates this card's second-page record from one page message; a later page never undoes a read page. */
        private fun noteSecondPage(message: BridgeMessage.Benefits) {
            if (secondOutcome == SecondPageOutcome.READ) return
            val (kind, outcome) = BenefitsCoverage.secondPageOf(message.page, message.next, message.ready, activityAllowed, viewAllAllowed)
            if (kind != SecondPageKind.NONE || secondKind == SecondPageKind.NONE) {
                secondKind = kind
                secondOutcome = outcome
            }
        }

        /** [why] is the fixed unreadable reason, or null for a read page; neither line names a card or a path. */
        private fun logPage(ready: PageDiagnostics?, why: String?) {
            val facts = ready?.logLine() ?: "diagnostics=none"
            DiagnosticLog.i(TAG, "${program.programId} benefits page: $facts${why?.let { " why=$it" }.orEmpty()}")
        }

        /**
         * The card's view-all page must report within its page timeout plus [VIEW_ALL_GRACE_MS]; a page that never
         * does (no navigation, no ready message) leaves the list unread instead of holding the read until the deadline.
         */
        private fun watchViewAll() {
            val token = ++viewAllWatch
            val waitMs = budget.pageTimeoutMs(SystemClock.elapsedRealtime()) + VIEW_ALL_GRACE_MS
            webView.postDelayed({
                if (token != viewAllWatch || done.isCompleted) return@postDelayed
                reads.onViewAllFailed()?.let { listStep ->
                    DiagnosticLog.i(TAG, "${program.programId} benefits view-all page timed out")
                    logCard(listStep.outcome)
                    next()
                }
            }, waitMs)
        }

        /** Follow only a Rewards link already on the current qualified card page, at most once per requested card. */
        private fun revisitTrackers(digits: String): Boolean {
            // The revisit opens a tracker page, so it is held to the activity page's rule.
            if (target != digits || !trackerRevisits.add(digits) || !budget.allowsActivityPage(SystemClock.elapsedRealtime(), cardsAfterCurrent())) return false
            val rewards = spec.selectors["rewardsPath"] ?: return false
            val activity = spec.selectors["activityPath"] ?: return false
            val listed = spec.selectors["viewAllPath"] ?: return false
            revisitingTrackers = digits
            nonce = null
            val token = ++viewAllWatch
            val script = """(function(){var links=document.querySelectorAll('a[href]');for(var i=0;i<links.length;i++){var u;try{u=new URL(links[i].href,location.href);}catch(e){continue;}if(u.origin===location.origin&&u.pathname.indexOf(${org.json.JSONObject.quote(rewards)})===0&&u.pathname.indexOf(${org.json.JSONObject.quote(activity)})!==0&&u.pathname.indexOf(${org.json.JSONObject.quote(listed)})!==0){links[i].click();return true;}}return false;})()"""
            progress(com.bendourthe.milestone.sync.RefreshStep.READING_TRACKERS, cardsDone + 1, totalCards()?.takeIf { it >= cardsDone + 1 })
            fun incomplete() {
                if (done.isCompleted || token != viewAllWatch || revisitingTrackers != digits || target != digits) return
                revisitingTrackers = null
                viewAllWatch++
                logCard("listUnread")
                next()
            }
            webView.evaluateJavascript(script) { clicked -> if (clicked != "true") incomplete() }
            webView.postDelayed({ incomplete() }, budget.pageTimeoutMs(SystemClock.elapsedRealtime()) + VIEW_ALL_GRACE_MS)
            return true
        }

        /** One line per card, by position in the read only: [outcome] is read, listUnread, mismatch, or failed. */
        private fun logCard(outcome: String, digits: String? = target) {
            cardsDone++
            val actualOutcome = if (outcome == "read" && reads.sectionsRead[digits] != BenefitsRead.ALL_SECTIONS) "listUnread" else outcome
            val detail = com.bendourthe.milestone.sync.RefreshDetail.cardOutcome(actualOutcome, cardsDone, totalCards()?.takeIf { it >= cardsDone })
            val key = digits?.let { CardKey(program.programId, it) }
            onReadProgress(program.programId, key, cards?.cards?.firstOrNull { it.lastDigits == digits }?.name, detail)
            DiagnosticLog.i(TAG, "${program.programId} benefits card: index=$cardsDone outcome=$outcome elapsed=${elapsedMs()} pages=${pages - pagesAtCardStart}")
            logCoverage(outcome, digits)
            pagesAtCardStart = pages
        }

        /** The card's count-only coverage line (debug builds only), then a fresh second-page record for the next card. */
        private fun logCoverage(outcome: String, digits: String?) {
            // A card that ended on its second page without reading it failed that page.
            if (outcome != "read" && secondOutcome != SecondPageOutcome.READ && secondOutcome != SecondPageOutcome.CUT_BY_BUDGET) {
                when (currentPageKind) {
                    "activity" -> { secondKind = SecondPageKind.ACTIVITY; secondOutcome = SecondPageOutcome.FAILED }
                    "viewAll" -> { secondKind = SecondPageKind.VIEW_ALL; secondOutcome = SecondPageOutcome.FAILED }
                    else -> if (secondKind != SecondPageKind.NONE && secondOutcome == SecondPageOutcome.NONE) secondOutcome = SecondPageOutcome.FAILED
                }
            }
            if (BuildConfig.DEBUG) {
                val drafts = digits?.let { reads.benefits[it] }.orEmpty()
                DiagnosticLog.i(TAG, BenefitsCoverage.of(program.programId, cardsDone, readCounter, drafts, secondKind, secondOutcome).toLogLine())
            }
            secondKind = SecondPageKind.NONE
            secondOutcome = SecondPageOutcome.NONE
            activityAllowed = true
            viewAllAllowed = true
        }

        private fun elapsedMs(): Long = SystemClock.elapsedRealtime() - startedAt

        /** Listed cards still waiting after the one being read now (0 before the card list arrives). */
        private fun cardsAfterCurrent(): Int =
            cards?.cards?.count { (onlyDigits == null || it.lastDigits == onlyDigits) && !reads.contains(it.lastDigits) && it.lastDigits !in failed && it.lastDigits != target }?.let { if (target == null) it - 1 else it }?.coerceAtLeast(0) ?: 0

        /** Moves to the next listed card not yet read or failed, or finishes; past the deadline's last cut the rest stay unread. */
        private fun next() {
            val waiting = cards?.cards?.map { it.lastDigits }?.filter { (onlyDigits == null || it == onlyDigits) && !reads.contains(it) && it !in failed }.orEmpty()
            if (waiting.isEmpty()) return readTermsOrFinish()
            val now = SystemClock.elapsedRealtime()
            if (!budget.allowsNewCard(now)) {
                DiagnosticLog.i(TAG, "${program.programId} benefits cut: cards unread=${waiting.size} left=${budget.timeLeftMs(now)}")
                return finish(BenefitsStop.BUDGET)
            }
            target = waiting.first()
            progress(com.bendourthe.milestone.sync.RefreshStep.READING_CARD, cardsDone + 1, totalCards()?.takeIf { it >= cardsDone + 1 })
            onCardReading(CardKey(program.programId, target!!), cards?.cards?.firstOrNull { it.lastDigits == target }?.name)
            nonce = null
            webView.loadUrl(spec.entryUrl)
        }

        private fun finish(stop: BenefitsStop?) {
            if (!done.isCompleted) done.complete(result(stop))
        }

        fun result(stop: BenefitsStop?): BenefitsRead {
            val listed = cards?.cards?.map { it.lastDigits }.orEmpty()
            val unread = if (stop == null) emptySet() else listed.filterNot { reads.contains(it) }.toSet()
            val selectedList = cards?.let { list ->
                if (onlyDigits == null) list else list.copy(cards = list.cards.filter { it.lastDigits == onlyDigits })
            }
            return BenefitsRead(selectedList, reads.benefits.filterKeys { onlyDigits == null || it == onlyDigits },
                (failed + unread).filterTo(mutableSetOf()) { onlyDigits == null || it == onlyDigits }, stop, reads.sectionsRead,
                terms = termsByCard.filterKeys { onlyDigits == null || it == onlyDigits },
                partialTrackers = reads.partialTrackers.filterKeys { onlyDigits == null || it == onlyDigits })
        }

        fun summary(): String =
            "pages=$pages cards=${cards?.cards?.size ?: "none"} complete=${cards?.complete} read=${reads.benefits.size} failed=${failed.size} " +
                "benefits=${reads.benefits.values.sumOf { it.size }} dropped=${reads.dropped} total=${elapsedMs()}ms " +
                "stop=${if (done.isCompleted) done.getCompleted().stop ?: "none" else "budget"}"

        fun destroy() {
            if (destroyed) return
            destroyed = true
            // A read that returned at its deadline is over: its listener and watchdogs must not load another page.
            if (!done.isCompleted) done.complete(result(BenefitsStop.BUDGET))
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
                if (request.isForMainFrame) {
                    DiagnosticLog.i(TAG, "${program.programId} benefits page load failed on ${HostPolicy.httpsHost(request.url.toString())}")
                    onMessage(BridgeMessage.BenefitsUnreadable("timeout"))
                }
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                interceptor?.invoke(request)

            /** A crashed renderer ends the read with what was read so far, instead of taking the app down. */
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
        private const val MAX_PAGES_PER_CARD = 4
        private const val SCRIPT_MARGIN_MS = 2_000L

        /** Navigation time a view-all page may add before its own cap starts. */
        private const val VIEW_ALL_GRACE_MS = 5_000L

        private val random = java.security.SecureRandom()

        /** Numbers each read, so two reads of one card are told apart in the log without naming the card. */
        private val readsStarted = AtomicInteger()

        /** A fresh 128-bit nonce per page, so a message from an earlier page or another script is dropped. */
        private fun newNonce(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
    }
}
