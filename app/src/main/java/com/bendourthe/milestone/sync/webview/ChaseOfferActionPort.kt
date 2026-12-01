package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.*
import com.bendourthe.milestone.sync.offers.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.security.SecureRandom

private enum class ChaseActionReadStage { CONTEXT, OPEN, CARD, OFFER, ROWS, EVIDENCE, PROJECTION, WITNESS }

/** One connection's isolated page is lent through dispatch, fresh confirmation and cleanup.
 * No sign-in, guessed issuer request, merchant destination or Add-all operation exists here.
 */
internal class ChaseOfferActionPort(
    private val host: WebViewHost,
    private val profiles: WebViewProfileBackend,
    private val sessions: SessionStore,
    private val connections: suspend () -> List<Connection>,
    private val links: OfferCardLinkRepository,
    private val store: OfferStore,
    private val ledger: OfferActionLedger,
    private val keys: BindingHasher,
    private val foreground: () -> Boolean,
    private val mode: OfferExecutionMode,
    private val clock: () -> Long = System::currentTimeMillis,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null,
) : OfferActionPort {
    // This port lives for one bounded pass. Cached routing metadata never qualifies an action;
    // each target and confirmation still opens its own uncached, exact-account document.
    private val accountDiscovery = mutableMapOf<String, ChaseOffersAccounts>()

    // A lending host owns destruction; its page must never escape the callback.
    override suspend fun open(work: OfferActionWork, requestId: String): OfferActionSession? = null

    override suspend fun withSession(work: OfferActionWork, requestId: String, block: suspend (OfferActionSession) -> Unit) {
        if (mode != OfferExecutionMode.PRODUCTION || !foreground() || !profiles.supportsProfiles ||
            work.target.source.kind != OfferSourceKind.CHASE_ACCOUNT || work.target.key.sourceVersion != null) return
        val connection = connections().singleOrNull { it.connectionId == work.target.source.connectionId && it.programId == "chase" } ?: return
        if (sessions.get(connection.connectionId) == null || !binding(work)) return
        val deadline = SystemClock.elapsedRealtime() + 30_000
        val accounts = accountDiscovery[connection.connectionId] ?: (withDocument(connection, deadline) { _, document ->
            if (foreground()) document.accounts() else null
        } ?: return).also { accountDiscovery[connection.connectionId] = it }
        val account = accounts.accounts.singleOrNull { it.hash(keys) == work.target.source.accountHash } ?: return
        if (!foreground() || SystemClock.elapsedRealtime() >= deadline) return
        withDocument(connection, deadline) { view, document ->
            if (!foreground()) return@withDocument
            val session = Session(view, document, account, connection, work, requestId, deadline)
            if (session.prepare()) block(session)
        }
    }

    private suspend fun <T> withDocument(connection: Connection, deadline: Long,
        read: suspend (WebView, ChaseOffersDocument) -> T): T = host.withAttachedWebView { view ->
        val profile = ConnectionSessions.profileName(connection.connectionId)
        WebViewConfig.configure(view, profile)
        profiles.register(profile, view)
        var document: ChaseOffersDocument? = null
        try { read(view, ChaseOffersDocument(view, keys, deadline, interceptor).also { document = it }) }
        finally { document?.close(); profiles.unregister(profile, view); view.stopLoading() }
    }

    private suspend fun binding(work: OfferActionWork): Boolean =
        links.sources(work.target.source.connectionId).any { it.key == work.target.source && it.generation == work.target.generation } &&
            links.resolve(work.target.source)?.card == work.target.card

    private inner class Session(private val view: WebView, private val document: ChaseOffersDocument,
        private val account: ChaseOffersAccount, private val connection: Connection,
        private val work: OfferActionWork, private val request: String, private val deadline: Long,
    ) : OfferActionSession {
        private val nonce = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        override val frame = OfferCommandFrame("https://secure.chase.com", true)
        override var restriction: OfferRestriction = OfferRestriction.Unverified
            private set
        private var page: ChaseOffersPageReader.Page? = null
        private var initial: OfferRead? = null
        private var currentOffer: MerchantOffer? = null
        private var projection: ChaseOffersEnvelope? = null
        private var rawId: String? = null
        private var ready = false
        private var preparing = false
        private var attempted = false
        private var closed = false
        private val control = ChaseOfferControl(view, keys, document::current, ::currentContext)
        private fun command() = OfferCommand.decode(JSONObject().put("version", 1).put("action", "add_offer")
            .put("requestId", request).put("connection", connection.connectionId).put("program", "chase")
            .put("card", work.target.card.cardId).put("generation", work.target.generation)
            .put("nonce", nonce).put("offer", work.target.key.offerId).toString())

        suspend fun prepare(): Boolean {
            val read = readFresh() ?: return false
            initial = read
            // Already-added and old Unknown work can reconcile from this new document without a click.
            ledger.enqueueRead(read)
            val offer = currentOffer ?: return false
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase action preparation: enrollment=${offer.enrollment.name} eligibility=${offer.eligibility.name} restriction=" +
                    when (restriction) { OfferRestriction.Ordinary -> "ORDINARY"; OfferRestriction.Unverified -> "UNVERIFIED"; is OfferRestriction.Exclusive -> "EXCLUSIVE" })
            if (work.state == OfferActionState.UNKNOWN || offer.enrollment != OfferEnrollment.NOT_ADDED ||
                offer.eligibility != OfferEligibility.ELIGIBLE || restriction !is OfferRestriction.Ordinary) return true
            val command = command() ?: return false
            preparing = true
            try { ready = control.arm(requireNotNull(page), requireNotNull(rawId), command, frame, requireNotNull(projection)) }
            finally { preparing = false }
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase action armed: ready=$ready")
            return true
        }

        private suspend fun readFresh(sourceDocument: ChaseOffersDocument = document): OfferRead? {
            if (!foreground() || closed || !binding(work)) return unavailableRead(ChaseActionReadStage.CONTEXT, sourceDocument)
            val selected = sourceDocument.open(account) ?: return unavailableRead(ChaseActionReadStage.OPEN, sourceDocument)
            if (selected.account.resolveCard(connection, connection.connectionId, keys, links) != work.target.card) return unavailableRead(ChaseActionReadStage.CARD, sourceDocument)
            val raw = withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                selected.data.ids.singleOrNull { id ->
                    context.ensureActive()
                    ChaseOffersEnvelope.localId(keys, id) == work.target.key.offerId
                }
            } ?: return unavailableRead(ChaseActionReadStage.OFFER, sourceDocument)
            // PageReader.rows revalidates document URL/generation after this off-main private scan.
            val (snapshot, rows) = sourceDocument.qualifiedRow(selected, raw) ?: return unavailableRead(ChaseActionReadStage.ROWS, sourceDocument)
            if (sourceDocument.state(work.target.source.accountHash) != ChaseOffersFreshnessState.QUALIFIED || !binding(work)) return unavailableRead(ChaseActionReadStage.EVIDENCE, sourceDocument)
            var offer = rows.offers(work.target.card, keys, true).singleOrNull() ?: return unavailableRead(ChaseActionReadStage.PROJECTION, sourceDocument)
            val witness = rows.actionWitness(raw) ?: return unavailableRead(ChaseActionReadStage.WITNESS, sourceDocument)
            // The current issuer-granted view and its ordinary Add control provide role/eligibility evidence;
            // the caller's native policy independently decides whether the terms permit an ordinary action.
            val add = witness.optBoolean("add") && !witness.optBoolean("check") && offer.enrollment == OfferEnrollment.NOT_ADDED
            val nextRestriction = ChaseOfferActionPolicy.restriction(offer, add, clock()) { reason ->
                if (com.bendourthe.milestone.BuildConfig.DEBUG && sourceDocument === document)
                    com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers", "chase action restriction reason: ${reason.name}")
            }
            val notExpired = offer.expiryEpochDay?.let { it >= Math.floorDiv(clock(), 86_400_000L) } == true
            if (com.bendourthe.milestone.BuildConfig.DEBUG && sourceDocument === document) {
                val dateState = if (offer.expiryEpochDay == null) "UNPARSED" else if (notExpired) "CURRENT" else "EXPIRED"
                com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers", "chase action date fields: date=" +
                    dateShape(witness.opt("endDate") as? String) + " timestamp=" + dateShape(witness.opt("endTimestamp") as? String) + " parsed=" + dateState)
                com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers", "chase action prerequisites (add,check,date,details): " +
                    listOf(witness.optBoolean("add"), witness.optBoolean("check"), notExpired, !offer.description.isNullOrBlank() || !offer.terms.isNullOrBlank())
                        .joinToString(",") { if (it) "1" else "0" })
            }
            offer = offer.copy(eligibility = if (add && notExpired) OfferEligibility.ELIGIBLE else OfferEligibility.UNKNOWN)
            val observed = clock().coerceAtLeast(1)
            val read = OfferRead(work.target.source, work.target.card, work.target.generation, observed,
                OfferReadStatus.PARTIAL, listOf(offer))
            if (store.applyRead(read) != OfferWrite.APPLIED) return null
            if (sourceDocument === document) {
                page = snapshot; projection = rows; rawId = raw; currentOffer = offer; restriction = nextRestriction
            }
            return read
        }

        private fun unavailableRead(stage: ChaseActionReadStage, sourceDocument: ChaseOffersDocument): OfferRead? {
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase action read unavailable: stage=${stage.name} evidence=${sourceDocument.state(work.target.source.accountHash).name}" +
                    " renderer=${sourceDocument.rendererEvidence()} failed=${sourceDocument.failed}")
            return null
        }

        private fun dateShape(value: String?): String {
            val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return "MISSING"
            return when {
                Regex("\\d{4}-\\d{2}-\\d{2}").matches(text) -> "ISO_DATE"
                Regex("\\d{4}-\\d{2}-\\d{2}T.+").matches(text) -> "ISO_TIME"
                Regex("\\d{1,2}/\\d{1,2}/\\d{2,4}(?:\\s.*)?").matches(text) -> "SLASH_DATE"
                Regex("\\d{10,13}").matches(text) -> "DIGITS"
                else -> "OTHER"
            }
        }

        override fun currentContext(): OfferCommandContext? {
            val selected = page ?: return null
            val offer = currentOffer ?: return null
            if (closed || !foreground() || !document.current(selected)) return null
            val fresh = document.state(work.target.source.accountHash) == ChaseOffersFreshnessState.QUALIFIED
            return OfferCommandContext(work.target.card, connection.connectionId, request, work.target.generation, nonce,
                frame.origin, setOf("secure.chase.com"), bindingVerified = ready || preparing,
                readAdmitted = fresh, enrollmentAdmitted = fresh, mode = mode,
                eligible = offer.eligibility, enrollment = offer.enrollment, offerHandle = offer.id,
                sourceFresh = fresh, requestPending = ready || preparing, restrictionCleared = restriction is OfferRestriction.Ordinary)
        }
        override fun dispatchNow(command: OfferCommand) {
            val context = currentContext() ?: return
            if (attempted || OfferCommandGuard.denial(command, context, frame) != null) return
            control.dispatchNow(command)
            attempted = true; ready = false
            document.markMutationAttempted()
        }
        override suspend fun confirm(): OfferEnrollmentConfirmation? {
            if (!attempted) {
                val read = initial ?: return null
                val offer = read.offers.single()
                return if (offer.enrollment == OfferEnrollment.UNKNOWN) null
                    else OfferEnrollmentConfirmation(work.target, read.observedEpochMs, offer.enrollment)
            }
            // Keep the action document and its requests alive. An unrelated completed request must
            // never authorize navigating it away. Only a separate uncached document can prove Added.
            return host.withAttachedWebView<OfferEnrollmentConfirmation?> { mirrorView ->
                val profile = ConnectionSessions.profileName(connection.connectionId)
                WebViewConfig.configure(mirrorView, profile)
                profiles.register(profile, mirrorView)
                try {
                    // Use the unspent action window; setup, loading and confirmation share its deadline.
                    // The enclosing pass and foreground cancellation still bound the whole attempt.
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) return@withAttachedWebView null
                    withTimeoutOrNull(remaining) {
                        val mirror = ChaseOffersDocument(mirrorView, keys, deadline, interceptor)
                        while (foreground() && !closed) {
                            val read = readFresh(mirror)
                            if (read?.offers?.singleOrNull()?.enrollment == OfferEnrollment.ADDED)
                                return@withTimeoutOrNull OfferEnrollmentConfirmation(work.target, read.observedEpochMs, OfferEnrollment.ADDED)
                            // A negative or unavailable read cannot resolve a still-running attempt.
                            delay(200)
                        }
                        null
                    }
                } finally {
                    profiles.unregister(profile, mirrorView)
                    mirrorView.stopLoading()
                }
            }
        }

        override fun close() { closed = true; ready = false; view.stopLoading() }
    }
}
