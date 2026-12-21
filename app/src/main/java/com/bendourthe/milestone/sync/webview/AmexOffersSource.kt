package com.bendourthe.milestone.sync.webview

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.OffersSource
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BindingHasher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Imports Added to Card from the same profile and card inventory used by Amex Benefits. */
internal class AmexOffersSource(
    private val profiles: WebViewProfileBackend,
    private val connected: suspend () -> Boolean,
    private val links: OfferCardLinkRepository,
    private val store: OfferStore,
    private val keys: () -> BindingHasher,
    private val intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val onStage: (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val onCardReading: (CardKey?, String?) -> Unit = { _, _ -> },
) : OffersSource {
    private val discoverySerial = java.util.concurrent.atomic.AtomicLong()
    private val lastInventory = java.util.concurrent.atomic.AtomicReference<AmexEnrollmentInventory?>()

    fun takeInventory(host: WebViewHost): AmexEnrollmentInventory? {
        val current = lastInventory.get() ?: return null
        return current.takeIf { it.host === host && lastInventory.compareAndSet(it, null) }
    }

    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) =
        import(program, host, budgetMs, null, false) {}

    override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long, onStored: (OfferRead) -> Unit) =
        import(program, host, budgetMs, null, true, onStored)

    override suspend fun finishManualCleanup(reads: Collection<OfferRead>, progress: (Int, Int) -> Unit) =
        store.finishManualCleanup(reads, java.time.LocalDate.now().toEpochDay(), progress)

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) =
        import(program, host, budgetMs, card, false) {}

    private suspend fun import(program: Program, host: WebViewHost, budget: Long, only: CardKey?, deferCleanup: Boolean, onStored: (OfferRead) -> Unit) {
        val serial = discoverySerial.incrementAndGet()
        lastInventory.set(null)
        onStage("profile")
        if (program.programId != "amex" || !profiles.supportsProfiles || !connected()) {
            DiagnosticLog.i("MileStoneOffers", "amex discovery skipped: profiles=${profiles.supportsProfiles}")
            return
        }
        withTimeoutOrNull(budget) {
            host.withAttachedWebView { view ->
                val profile = ConnectionSessions.profileName("amex")
                WebViewConfig.configure(view, profile)
                profiles.register(profile, view)
                try {
                    val document = Document(view, intercept, onStage)
                    onStage("open added list")
                    val first = document.loadSelected() ?: run {
                        DiagnosticLog.i("MileStoneOffers", "amex discovery: initial card unavailable")
                        return@withAttachedWebView
                    }
                    val reader = document.reader
                    onStage("discover cards")
                    val fullPicker = reader.openPicker(first)
                    val choices = if (fullPicker) awaitReady { reader.options() }
                        ?: run {
                            DiagnosticLog.i("MileStoneOffers", "amex discovery: picker options unavailable")
                            return@withAttachedWebView
                        } else listOf(first)
                    DiagnosticLog.i("MileStoneOffers", "amex discovery: cards=${choices.size} fullPicker=$fullPicker")
                    val hasher = keys()
                    val inventories = mutableListOf<AmexEnrollmentInventory.CardOffers>()
                    val uniqueEndings = choices.groupingBy { it.ending }.eachCount()
                    for ((index, choice) in choices.withIndex()) {
                        if (uniqueEndings[choice.ending] != 1 || only != null && only != CardKey("amex", choice.ending)) {
                            if (uniqueEndings[choice.ending] != 1) DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: skipped duplicate ending")
                            continue
                        }
                        if (!connected()) break
                        onStage("verify selection")
                        if (!document.onCard(choice, available = false, alreadyLoaded = (index == 0))) {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: added-page card selection failed")
                            continue
                        }
                        onStage("read added rows")
                        val addedList = awaitReady { reader.addedList(choice) }
                        val added = addedList?.rows
                        if (!connected() || reader.selected()?.sameCard(choice) != true) break
                        onStage("match product")
                        val product = CardProducts.match("amex", choice.product) ?: run {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: product match unavailable")
                            continue
                        }
                        val source = OfferSourceKey("amex", OfferSourceKind.AMEX_CARD,
                            hasher.hash("amex:offers-card", product.name + ":" + choice.ending))
                        val time = now().coerceAtLeast(1)
                        val observation = PendingOfferCard(source, time, time, choice.product, choice.ending)
                        if (links.recordSource(observation) != OfferSourceWrite.APPLIED) {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: source record rejected")
                            continue
                        }
                        onStage("resolve saved card")
                        val card = links.resolve(source)?.card ?: run {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: saved card unresolved")
                            continue
                        }
                        onCardReading(card, product.name)
                        val alreadyAdded = added.orEmpty().map { it.stored(card, hasher, OfferEnrollment.ADDED) }
                        val addedIds = added.orEmpty().mapTo(hashSetOf()) { it.id }
                        // Either list can load independently. Only a verified list contributes rows.
                        val read = OfferRead(source, card, time, time, OfferReadStatus.PARTIAL, alreadyAdded, deferCleanup = deferCleanup)
                        onStage("save rows")
                        if (added != null) {
                            if (store.applyRead(read) != OfferWrite.APPLIED) continue
                            onStored(read)
                        }
                        if (!connected()) break
                        onStage("read available offers")
                        if (!document.onCard(choice, available = true)) {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: added=${added?.size ?: -1} available=card-switch-failed")
                            continue
                        }
                        val available = awaitReady { reader.available(choice) } ?: run {
                            DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: added=${added?.size ?: -1} available=unreadable")
                            continue
                        }
                        if (!connected() || reader.selected()?.sameCard(choice) != true) break
                        val unadded = available.rows.filterNot { it.id in addedIds }.map { it.stored(card, hasher, OfferEnrollment.NOT_ADDED) }
                        // Amex sends no total count, so a list is whole when it reports no further page and every
                        // data row matched a visible marker (owner report 2026-12-19: every card "partially read").
                        val complete = addedList != null && !addedList.partial && available.complete &&
                            available.rows.none { it.id in addedIds }
                        val combined = OfferRead(source, card, time, now().coerceAtLeast(time + 1),
                            if (complete) OfferReadStatus.COMPLETE else OfferReadStatus.PARTIAL,
                            alreadyAdded + unadded, deferCleanup = deferCleanup)
                        if (unadded.isNotEmpty() || complete) {
                            if (store.applyRead(combined) != OfferWrite.APPLIED) continue
                            onStored(combined)
                        }
                        DiagnosticLog.i("MileStoneOffers", "amex card ${index + 1}/${choices.size}: added=${added?.size ?: -1} addedAll=${addedList?.countedAll} available=${available.rows.size} availableComplete=${available.complete} complete=$complete")
                        if (addedList != null && !addedList.partial && available.complete) inventories +=
                            AmexEnrollmentInventory.CardOffers(choice, if (unadded.isEmpty()) read else combined, product.name)
                    }
                    DiagnosticLog.i("MileStoneOffers", "amex discovery done: inventories=${inventories.size}/${choices.size}")
                    if (only == null && fullPicker && inventories.size == choices.size && discoverySerial.get() == serial)
                        lastInventory.set(AmexEnrollmentInventory(host, inventories.toList()))
                } finally {
                    view.stopLoading()
                    profiles.unregister(profile, view)
                }
            }
        }
    }

    private fun AmexOffersPageReader.Card.sameCard(other: AmexOffersPageReader.Card) =
        label == other.label && product == other.product && ending == other.ending

    internal class Document(private val view: WebView,
        private val intercept: ((WebResourceRequest) -> WebResourceResponse?)?, private val stage: (String) -> Unit = {}) : WebViewClient() {
        private var expectedAvailable = false
        private var generation = 0L
        private var finished = false
        val reader = AmexOffersPageReader(view) { generation }

        init {
            view.settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            view.webViewClient = this
        }

        private fun matchesExpected(url: String?, available: Boolean): Boolean {
            if (url == null || HostPolicy.httpsHost(url) != "global.americanexpress.com") return false
            val path = runCatching { Uri.parse(url).path?.trimEnd('/') }.getOrNull() ?: return false
            return if (available) path == "/offers" || path == "/offers/eligible" else path == "/offers/enrolled"
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            intercept?.invoke(request)

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            request.isForMainFrame && HostPolicy.httpsHost(request.url.toString()) != "global.americanexpress.com"

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            generation++
            finished = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            finished = matchesExpected(url, expectedAvailable) && view.url == url
        }

        suspend fun onCard(target: AmexOffersPageReader.Card, available: Boolean, alreadyLoaded: Boolean = false): Boolean {
            fun matches(card: AmexOffersPageReader.Card?) = card?.label == target.label &&
                card.product == target.product && card.ending == target.ending
            val current = (if (alreadyLoaded) reader.selected() else null) ?: loadSelected(available) ?: return false
            if (matches(current)) return true
            reader.markBeforeSwitch(available)
            val beforeGeneration = generation
            if (reader.options() == null && !reader.openPicker(current)) {
                DiagnosticLog.i("MileStoneOffers", "amex onCard failed: available=$available reason=open-picker-failed")
                return false
            }
            if (awaitReady { reader.options() } == null || !reader.select(current, target)) {
                DiagnosticLog.i("MileStoneOffers", "amex onCard failed: available=$available reason=select-click-failed")
                return false
            }
            if (awaitReady { reader.selected()?.takeIf(::matches) } == null) {
                DiagnosticLog.i("MileStoneOffers", "amex onCard failed: available=$available reason=selection-confirm-timeout")
                return false
            }
            // Wait for Amex's SPA to replace the previous card's list in-place (or navigate),
            // without forcing a full reload that resets live Amex back to its default card.
            var idlePolls = 0
            val switchedInPlace = withTimeoutOrNull(12_000) {
                while (true) {
                    if (generation > beforeGeneration && finished && matches(reader.selected())) return@withTimeoutOrNull true
                    when (reader.switchState(target, available)) {
                        "changed" -> return@withTimeoutOrNull true
                        "unchanged" -> {
                            idlePolls++
                            if (idlePolls >= 15) return@withTimeoutOrNull false
                        }
                        else -> idlePolls = 0
                    }
                    delay(100)
                }
                false
            } == true
            if (switchedInPlace) return true
            // Fallback for session-persisted reloads (e.g. synthetic fixtures where the DOM only updates on reload).
            return matches(loadSelected(available))
        }

        suspend fun loadSelected(available: Boolean = false): AmexOffersPageReader.Card? {
            val url = if (available) "https://global.americanexpress.com/offers" else "https://global.americanexpress.com/offers/enrolled"
            expectedAvailable = available
            val previous = generation
            finished = false
            if (view.url == url) view.reload() else view.loadUrl(url)
            return awaitReady(timeoutMs = 20_000) { if (generation > previous && finished) reader.selected() else null } ?: run {
                val reason = when {
                    generation == previous -> "page navigation did not start"
                    !finished -> "page navigation did not finish"
                    else -> "selected card unavailable on loaded page"
                }
                val currentHost = view.url?.let { HostPolicy.httpsHost(it) } ?: "none"
                val currentPath = view.url?.let { runCatching { Uri.parse(it).path }.getOrNull() } ?: "none"
                DiagnosticLog.i("MileStoneOffers", "amex loadSelected failed: available=$available reason=$reason host=$currentHost path=$currentPath finished=$finished")
                stage(reason)
                null
            }
        }
    }

    internal companion object {
        private val expiryFormats = listOf("uuuu-MM-dd", "M/d/uuuu", "MMM d, uuuu", "MMMM d, uuuu").map {
            java.time.format.DateTimeFormatter.ofPattern(it, java.util.Locale.US)
                .withResolverStyle(java.time.format.ResolverStyle.STRICT)
        }
        private val expiryPrefix = Regex("""^(?:expires(?: on)?|ends(?: on)?)\s+""", RegexOption.IGNORE_CASE)
        internal fun expiryDay(label: String?): Long? {
            val date = label?.trim()?.replaceFirst(expiryPrefix, "") ?: return null
            return expiryFormats.firstNotNullOfOrNull { format ->
                runCatching { java.time.LocalDate.parse(date, format).toEpochDay() }.getOrNull()
            }
        }

        suspend fun <T : Any> awaitReady(timeoutMs: Long = 15_000, read: suspend () -> T?): T? = withTimeoutOrNull(timeoutMs) {
            var value = read()
            while (value == null) {
                delay(100)
                value = read()
            }
            value
        }
    }
}
