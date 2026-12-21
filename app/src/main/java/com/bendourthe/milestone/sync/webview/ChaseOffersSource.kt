package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.DiagnosticLog
import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.OffersSource
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.*
import com.bendourthe.milestone.sync.offers.OfferReadContinuation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
    private val onCardReading: (CardKey, String?) -> Unit = { _, _ -> },
    /** Terms read from offer details on one card: offers opened and offers missing terms. */
    private val onTermsProgress: (CardKey, Int, Int) -> Unit = { _, _, _ -> },
) : OffersSource {
    private val evidenceCounts = mutableMapOf<ChaseOffersFreshnessState, Int>()
    internal val initialReadEvidence: Map<ChaseOffersFreshnessState, Int> get() = evidenceCounts.toMap()
    override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) = readSelected(program, host, budgetMs, null)

    override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long, onStored: (OfferRead) -> Unit) =
        readSelected(program, host, budgetMs, null, onStored, deferCleanup = true)

    override suspend fun finishManualCleanup(reads: Collection<OfferRead>, progress: (Int, Int) -> Unit): Map<CardKey, Int> =
        store.finishManualCleanup(reads, Math.floorDiv(clock(), 86_400_000L), progress)

    override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) {
        if (card.programId == program.programId) readSelected(program, host, budgetMs, card)
    }

    private suspend fun readSelected(program: Program, host: WebViewHost, budgetMs: Long, onlyCard: CardKey?,
        onStored: (OfferRead) -> Unit = {}, deferCleanup: Boolean = false) {
        if (program.programId != "chase" || budgetMs < 1000) return
        if (!profiles.supportsProfiles) {
            DiagnosticLog.i("MileStoneOffers", "chase discovery: profile-unavailable")
            return
        }
        val keys = hasher()
        val knownConnections = connections(program).filter { it.programId == "chase" }
        val current = knownConnections.filter { sessions.get(it.connectionId) != null }
            .associateBy { keys.hash("chase:offers-connection", it.connectionId) }
        DiagnosticLog.i("MileStoneOffers", "chase discovery: connections=${knownConnections.size} active=${current.size} pending=${links.observePending("chase").first().size}")
        // All known card snapshots lose freshness at the start of this refresh, including unvisited cards.
        // A later partial/complete result restores only what this run actually observes.
        for (connection in knownConnections) for (known in links.sources(connection.connectionId)) {
            val card = links.resolve(known.key)?.card ?: continue
            if (onlyCard != null && card != onlyCard) continue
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
            val turn = chaseOffersConnectionTurn(remaining, current.size - index)
            withTimeoutOrNull(turn) {
                Run(host, connection, keys, SystemClock.elapsedRealtime() + turn, onlyCard, onStored, deferCleanup).read()
            }
        }
    }

    private inner class Run(private val host: WebViewHost, private val connection: Connection,
                            private val keys: BindingHasher, private val deadline: Long, private val onlyCard: CardKey?,
                            private val onStored: (OfferRead) -> Unit, private val deferCleanup: Boolean) {
        /** Whether this refresh's details view showed a control offer's known terms: null until checked. */
        private var termsCalibrated: Boolean? = null
        private suspend fun <T> withDocument(read: suspend (ChaseOffersDocument) -> T): T =
            host.withAttachedWebView { view ->
                val profile = ConnectionSessions.profileName(connection.connectionId)
                WebViewConfig.configure(view, profile)
                profiles.register(profile, view)
                var document: ChaseOffersDocument? = null
                try { read(ChaseOffersDocument(view, keys, deadline, interceptor).also { document = it }) }
                finally { document?.close(); profiles.unregister(profile, view); view.stopLoading() }
            }
        private suspend fun identifiers(page: ChaseOffersPageReader.Page): Map<String, String> = withContext(Dispatchers.Default) {
            buildMap {
                for (id in page.data.ids) {
                    currentCoroutineContext().ensureActive()
                    put(this@Run.keys.hash("chase:offer-read", id), id)
                }
            }
        }

        /** Names why a card's offers were not read, so a card that ends early leaves a line (phone 2026-12-20 10:12). */
        private fun skipped(reason: String) = DiagnosticLog.i("MileStoneOffers", "chase card skipped: $reason")

        /**
         * Fills terms the list lacks from each added offer's details view, once per offer: terms stored by an earlier
         * refresh stay (owner decision 2026-12-19). Before any is kept, one offer whose list terms are known must show
         * them in its details view, so a changed Chase page cannot store the wrong paragraph. Logs counts only.
         */
        private suspend fun fillTerms(document: ChaseOffersDocument, page: ChaseOffersPageReader.Page, card: CardKey,
            raw: Map<String, String>, rows: MutableMap<String, MerchantOffer>, until: Long) {
            val stored = store.observeOffers(card).first().offers.filter { !it.terms.isNullOrBlank() }.mapTo(mutableSetOf()) { it.id }
            val missing = rows.values.filter { it.enrollment == OfferEnrollment.ADDED && it.terms.isNullOrBlank() && it.id !in stored }
            if (missing.isEmpty()) return
            val rawIds = withContext(Dispatchers.Default) { raw.values.associateBy { ChaseOffersEnvelope.localId(keys, it) } }
            if (termsCalibrated == null) {
                val control = rows.values.firstOrNull { it.enrollment == OfferEnrollment.ADDED && !it.terms.isNullOrBlank() && it.id in rawIds }
                if (control == null) {
                    DiagnosticLog.i("MileStoneOffers", "chase terms calibration: no-control")
                    return
                }
                val read = document.readTerms(page, requireNotNull(rawIds[control.id]))
                termsCalibrated = sameChaseTerms(read.text, control.terms)
                DiagnosticLog.i("MileStoneOffers", "chase terms calibration: " +
                    (if (termsCalibrated == true) "matched" else if (read.text == null) "no-terms-found" else "mismatch") + " listed=${read.listed}")
                if (!read.listed) return
            }
            if (termsCalibrated != true) return
            val started = SystemClock.elapsedRealtime()
            var opened = 0
            var found = 0
            onTermsProgress(card, 0, missing.size)
            for (offer in missing) {
                if (SystemClock.elapsedRealtime() >= until) break
                val rawId = rawIds[offer.id] ?: continue
                val read = document.readTerms(page, rawId)
                opened++
                read.text?.let { rows[offer.id] = offer.copy(terms = it); found++ }
                onTermsProgress(card, opened, missing.size)
                if (!read.listed) break
            }
            DiagnosticLog.i("MileStoneOffers", "chase terms read: missing=${missing.size} opened=$opened found=$found " +
                "elapsedMs=${SystemClock.elapsedRealtime() - started}")
        }

        suspend fun read() {
            // Discovery resources cannot stand in for a card document's renderer evidence.
            val manifest = withDocument { it.accounts() } ?: run { DiagnosticLog.i("MileStoneOffers", "chase discovery: account-list-unavailable"); return }
            DiagnosticLog.i("MileStoneOffers", "chase discovery: accounts=${manifest.accounts.size}")
            val accounts = manifest.accounts.filter { account ->
                onlyCard == null || links.resolve(OfferSourceKey(connection.connectionId, OfferSourceKind.CHASE_ACCOUNT, account.hash(keys)))?.card == onlyCard
            }.associateBy { it.hash(keys) }
            val observedAt = clock().coerceAtLeast(1)
            val observations = accounts.map { (hash, account) -> PendingOfferCard(
                OfferSourceKey(connection.connectionId, OfferSourceKind.CHASE_ACCOUNT, hash), observedAt, observedAt, account.label, account.ending) }
            val admitted = observations.filter { links.recordSource(it) == OfferSourceWrite.APPLIED }
            val admittedKeys = admitted.mapTo(mutableSetOf()) { it.key }
            val matched = if (onlyCard == null) links.reconcileIssuerInventory(connection.connectionId, admitted, manifest.complete && admitted.size == observations.size) else 0
            DiagnosticLog.i("MileStoneOffers", "chase discovery: automatically-linked=$matched")
            val visited = mutableSetOf<String>()
            for (index in 0 until accounts.size) {
                val hash = cursor.takeAccounts(connection, accounts.keys, true, 1)?.ids?.singleOrNull() ?: return
                if (!visited.add(hash)) return
                if (SystemClock.elapsedRealtime() >= deadline) return
                val account = accounts[hash] ?: continue
                withDocument { document ->
                    val opened = document.open(account) ?: run { skipped("not-opened"); return@withDocument }
                    var page: ChaseOffersPageReader.Page = opened
                    val source = OfferSourceKey(connection.connectionId, OfferSourceKind.CHASE_ACCOUNT, hash)
                    if (source !in admittedKeys) { skipped("not-admitted"); return@withDocument }
                    val observed = observedAt
                    val card = page.account.resolveCard(connection, connection.connectionId, keys, links) ?: run { DiagnosticLog.i("MileStoneOffers", "chase discovery: card-match-required"); null }
                    if (card == null) return@withDocument
                    onCardReading(card, account.label)
                    if (!document.current(page)) { skipped("page-changed-before-manifest"); return@withDocument }
                    // The first manifest can predate the final grid. Require a fresh complete
                    // manifest and matching complete rows before admitting cleanup.
                    page = document.awaitCompleteManifest(page)
                    var raw = identifiers(page)
                    if (!document.current(page)) { skipped("page-changed-after-manifest"); return@withDocument }
                    val selected = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                        raw.size.coerceIn(1, 250)) ?: run { skipped("no-offer-batch"); return@withDocument }
                    val rows = linkedMapOf<String, MerchantOffer>()
                    val requested = mutableSetOf<String>()
                    var batch = selected
                    var intact = true
                    while (SystemClock.elapsedRealtime() < deadline) {
                        val ids = batch.ids.mapNotNull(raw::get)
                        val result = document.rows(page, ids)
                        if (result == null) {
                            val updated = document.refreshManifest(page)
                            if (updated == null || updated.data.ids.toSet() == page.data.ids.toSet() &&
                                updated.data.accounts.toSet() == page.data.accounts.toSet() && updated.data.complete == page.data.complete &&
                                updated.data.limited == page.data.limited) { intact = false; break }
                            // The issuer changed this account's snapshot, not its native identity or document generation.
                            page = updated
                            raw = identifiers(page)
                            val restarted = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                                raw.size.coerceIn(1, 250), restart = true)
                            if (restarted == null) { intact = false; break }
                            rows.clear(); requested.clear(); intact = true; batch = restarted
                            DiagnosticLog.i("MileStoneOffers", "chase discovery: snapshot-restarted")
                            continue
                        }
                        // A matching DOM snapshot alone is never confirmation. This new document must also
                        // have the pinned renderer and an exact-account uncached initial issuer request.
                        val evidence = document.state(hash)
                        evidenceCounts[evidence] = ((evidenceCounts[evidence] ?: 0) + 1).coerceAtMost(5000)
                        val fresh = evidence == ChaseOffersFreshnessState.QUALIFIED
                        if (com.bendourthe.milestone.BuildConfig.DEBUG) {
                            DiagnosticLog.i("MileStoneOffers", "chase initial read evidence: $evidence")
                        }
                        val converted = withContext(Dispatchers.Default) {
                            val active = currentCoroutineContext()
                            result.offers(card, keys, serverReadFresh = fresh, checkActive = { active.ensureActive() })
                        }
                        if (!document.current(page) || fresh && document.state(hash) != ChaseOffersFreshnessState.QUALIFIED) {
                            intact = false; break
                        }
                        intact = intact && result.complete && !result.limited
                        converted.forEach { rows[it.id] = it }
                        requested.addAll(ids)
                        if (requested.size == raw.size || batch.remaining == 0) break
                        batch = cursor.takeOffers(source, card, raw.keys, page.data.complete,
                            raw.size.coerceIn(1, 250)) ?: break
                    }
                    val status = if (intact && page.data.complete && requested.size == raw.size) OfferReadStatus.COMPLETE else OfferReadStatus.PARTIAL
                    // Terms come last on this page: opening details changes the page. Later cards keep their own time.
                    val left = accounts.size - index - 1
                    val now = SystemClock.elapsedRealtime()
                    fillTerms(document, page, card, raw, rows, now + ((deadline - now - left * CARD_RESERVE_MS - END_RESERVE_MS) / (left + 1)))
                    val read = OfferRead(source, card, observed, clock().coerceAtLeast(observed), status, rows.values.toList(), deferCleanup = deferCleanup)
                    val written = store.applyRead(read)
                    DiagnosticLog.i("MileStoneOffers", "chase discovery: rows=${rows.size} status=$status write=$written")
                    if (com.bendourthe.milestone.BuildConfig.DEBUG) DiagnosticLog.i("MileStoneOffers",
                        "chase content (rows,descriptions,terms,added,notAdded,unknown): " + listOf(rows.size,
                            rows.values.count { !it.description.isNullOrBlank() }, rows.values.count { !it.terms.isNullOrBlank() },
                            rows.values.count { it.enrollment == OfferEnrollment.ADDED },
                            rows.values.count { it.enrollment == OfferEnrollment.NOT_ADDED },
                            rows.values.count { it.enrollment == OfferEnrollment.UNKNOWN }).joinToString(","))
                    if (written == OfferWrite.APPLIED) {
                        onReadStored?.invoke(read)
                        onStored(read)
                    }
                    if (com.bendourthe.milestone.BuildConfig.DEBUG && status == OfferReadStatus.PARTIAL) {
                        document.layoutCounts(page)?.let { counts -> DiagnosticLog.i("MileStoneOffers",
                            "chase layout (grids,tiles,positions,totalKinds,total,invalid,carousels,ordinary,virtual,visibleVirtual,carouselTiles): $counts") }
                    }
                }
            }
        }
    }
}

/** Time kept for each Chase card still to read when terms are read on an earlier card (a card read takes about 4 s). */
private const val CARD_RESERVE_MS = 8_000L
/** Time kept at the end of a refresh so the last card's list is always saved. */
private const val END_RESERVE_MS = 3_000L

internal fun chaseOffersConnectionTurn(remainingMs: Long, connectionsLeft: Int): Long =
    (remainingMs / connectionsLeft).coerceAtLeast(1)
