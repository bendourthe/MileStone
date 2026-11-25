package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.OffersSource
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.*
import com.bendourthe.milestone.sync.offers.OfferReadContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Fixed public UI routes only. Unknown enrollment/eligibility never becomes action permission. */
internal class ChaseOffersSource(
    private val profiles: WebViewProfileBackend,
    private val sessions: SessionStore,
    private val connections: suspend (Program) -> List<Connection>,
    private val links: OfferCardLinkRepository,
    private val store: OfferStore,
    private val cursor: OfferReadContinuation,
    private val hasher: () -> BindingHasher,
    private val clock: () -> Long = System::currentTimeMillis,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
) : OffersSource {
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) {
        if (program.programId != "chase" || budgetMs < 1000 || !profiles.supportsProfiles) return
        val keys = hasher()
        val knownConnections = connections(program).filter { it.programId == "chase" }
        val current = knownConnections.filter { sessions.get(it.connectionId) != null }
            .associateBy { keys.hash("chase:offers-connection", it.connectionId) }
        // All known card snapshots lose freshness at the start of this refresh, including unvisited cards.
        // A later partial/complete result restores only what this run actually observes.
        for (connection in knownConnections) for (known in links.sources(connection.connectionId)) {
            val card = links.resolve(known.key)?.card ?: continue
            store.applyRead(OfferRead(known.key, card, known.generation, clock().coerceAtLeast(1),
                OfferReadStatus.FAILED, emptyList()))
        }
        val deadline = SystemClock.elapsedRealtime() + budgetMs
        val visited = mutableSetOf<String>()
        for (index in 0 until current.size) {
            val hash = cursor.takeConnections("chase", current.keys, 1)?.ids?.singleOrNull() ?: return
            if (!visited.add(hash)) return
            val connection = current[hash] ?: continue
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining < 1000) break
            // Every sign-in gets a bounded turn, including when a preceding card is slow or large.
            val turn = (remaining / (current.size - index)).coerceAtMost(30_000).coerceAtLeast(1)
            withTimeoutOrNull(turn) {
                host.withAttachedWebView { view ->
                    val profile = ConnectionSessions.profileName(connection.connectionId)
                    WebViewConfig.configure(view, profile)
                    profiles.register(profile, view)
                    val run = Run(view, connection, keys, SystemClock.elapsedRealtime() + turn)
                    try { run.read() } finally {
                        profiles.unregister(profile, view)
                        view.stopLoading()
                    }
                }
            }
        }
    }

    private inner class Run(private val view: WebView, private val connection: Connection,
                            private val keys: BindingHasher, private val deadline: Long) {
        private var generation = 0L
        private var failed = false
        private var loaded = false
        private var navigations = 0
        private val reader = ChaseOffersPageReader(view) { generation }
        init {
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    generation++; loaded = false; navigations++
                    if (url == null || url != "about:blank" && !HostPolicy.isAllowed(url, setOf("chase.com")) || navigations > 1500) {
                        failed = true; view.stopLoading()
                    }
                }
                override fun onPageFinished(view: WebView, url: String?) { loaded = true }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !HostPolicy.isAllowed(request.url.toString(), setOf("chase.com"))
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = interceptor?.invoke(request)
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { failed = true; return true }
            }
        }
        private suspend fun <T> poll(probe: suspend () -> T?): T? {
            val end = minOf(deadline, SystemClock.elapsedRealtime() + 10_000)
            while (!failed && SystemClock.elapsedRealtime() < end) {
                if (loaded) probe()?.let { return it }
                delay(200)
            }
            return null
        }
        private suspend fun navigate(url: String): Boolean {
            generation++; loaded = false
            // Wait for the blank document to commit. Two immediate loadUrl calls may cancel the first,
            // leaving the SPA alive while only its fragment changes.
            view.loadUrl("about:blank")
            val blank = withTimeoutOrNull(2_000) {
                while (!failed && !(view.url == "about:blank" && loaded)) delay(50)
                !failed && view.url == "about:blank"
            } == true
            if (!blank) return false
            generation++; loaded = false
            view.loadUrl(url)
            return true
        }
        suspend fun read() {
            // This is a fresh WebView, already assigned to this one connection's profile.
            view.loadUrl(ChaseOffersAccount.ENTRY)
            val manifest = poll { reader.accounts()?.takeIf { it.complete } } ?: return
            val accounts = manifest.accounts.associateBy { it.hash(keys) }
            val visited = mutableSetOf<String>()
            for (index in 0 until accounts.size) {
                val hash = cursor.takeAccounts(connection, accounts.keys, true, 1)?.ids?.singleOrNull() ?: return
                if (!visited.add(hash)) return
                if (failed || SystemClock.elapsedRealtime() >= deadline) return
                val account = accounts[hash] ?: continue
                if (!navigate(account.pageUrl())) return
                val page = poll { reader.manifest()?.takeIf { it.account.bindingHash(keys) == hash } } ?: return
                val source = OfferSourceKey(connection.connectionId, OfferSourceKind.CHASE_ACCOUNT, hash)
                val observed = clock().coerceAtLeast(1)
                if (links.recordSource(PendingOfferCard(source, observed, observed, account.label, account.ending)) != OfferSourceWrite.APPLIED) continue
                val card = page.account.resolveCard(connection, connection.connectionId, keys, links) ?: continue
                val raw = page.data.ids.associateBy { keys.hash("chase:offer-read", it) }
                val selected = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                    raw.size.coerceIn(1, 250)) ?: continue
                val rows = linkedMapOf<String, MerchantOffer>()
                val requested = mutableSetOf<String>()
                var batch = selected
                var intact = true
                while (SystemClock.elapsedRealtime() < deadline) {
                    val ids = batch.ids.mapNotNull(raw::get)
                    val result = reader.rows(page, ids)
                    if (result == null) { intact = false; break }
                    // DOM/cache state, even after navigation, is not fresh server confirmation.
                    result.offers(card, keys, serverReadFresh = false).forEach { rows[it.id] = it }
                    requested.addAll(ids)
                    if (requested.size == raw.size || batch.remaining == 0) break
                    batch = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                        raw.size.coerceIn(1, 250)) ?: break
                }
                val status = if (intact && page.data.complete && requested.size == raw.size) OfferReadStatus.COMPLETE else OfferReadStatus.PARTIAL
                store.applyRead(OfferRead(source, card, observed, clock().coerceAtLeast(observed), status, rows.values.toList()))
            }
        }
    }
}
