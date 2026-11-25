package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.OffersSource
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.*
import com.bendourthe.milestone.sync.offers.OfferReadContinuation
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
    private val onReadStored: (suspend (OfferRead) -> Unit)? = null,
) : OffersSource {
    private val evidenceCounts = mutableMapOf<ChaseOffersFreshnessState, Int>()
    internal val initialReadEvidence: Map<ChaseOffersFreshnessState, Int> get() = evidenceCounts.toMap()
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

    private inner class Run(view: WebView, private val connection: Connection,
                            private val keys: BindingHasher, private val deadline: Long) {
        private val document = ChaseOffersDocument(view, keys, deadline, interceptor)
        suspend fun read() {
            // This is a fresh WebView, already assigned to this one connection's profile.
            val manifest = document.accounts() ?: return
            val accounts = manifest.accounts.associateBy { it.hash(keys) }
            val visited = mutableSetOf<String>()
            for (index in 0 until accounts.size) {
                val hash = cursor.takeAccounts(connection, accounts.keys, true, 1)?.ids?.singleOrNull() ?: return
                if (!visited.add(hash)) return
                if (document.failed || SystemClock.elapsedRealtime() >= deadline) return
                val account = accounts[hash] ?: continue
                val page = document.open(account)
                if (page == null) { if (document.failed) return; continue }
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
                    val result = document.rows(page, ids)
                    if (result == null) { intact = false; break }
                    // A matching DOM snapshot alone is never confirmation. This new document must also
                    // have the pinned renderer and an exact-account uncached initial issuer request.
                    val evidence = document.state(hash)
                    evidenceCounts[evidence] = ((evidenceCounts[evidence] ?: 0) + 1).coerceAtMost(5000)
                    val fresh = evidence == ChaseOffersFreshnessState.QUALIFIED
                    result.offers(card, keys, serverReadFresh = fresh).forEach { rows[it.id] = it }
                    requested.addAll(ids)
                    if (requested.size == raw.size || batch.remaining == 0) break
                    batch = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                        raw.size.coerceIn(1, 250)) ?: break
                }
                val status = if (intact && page.data.complete && requested.size == raw.size) OfferReadStatus.COMPLETE else OfferReadStatus.PARTIAL
                val read = OfferRead(source, card, observed, clock().coerceAtLeast(observed), status, rows.values.toList())
                if (store.applyRead(read) == OfferWrite.APPLIED) onReadStored?.invoke(read)
            }
        }
    }
}
