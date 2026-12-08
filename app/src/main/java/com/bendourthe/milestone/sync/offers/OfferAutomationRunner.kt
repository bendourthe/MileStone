package com.bendourthe.milestone.sync.offers

import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.first
import com.bendourthe.milestone.sync.OfferAddPass
import com.bendourthe.milestone.sync.RefreshDetail
import com.bendourthe.milestone.sync.RefreshStep
import org.json.JSONObject
import java.util.UUID

/** Native adapter owns one isolated profile and its document for the whole session.
 * open never enrolls; confirmation must use a fresh, cache-independent issuer read and store it.
 */
internal fun interface OfferActionPort {
    suspend fun open(work: OfferActionWork, requestId: String): OfferActionSession?
    /** Lending hosts must keep their page alive until execution and session cleanup both finish. */
    suspend fun withSession(work: OfferActionWork, requestId: String, block: suspend (OfferActionSession) -> Unit) {
        open(work, requestId)?.let { block(it) }
    }
}
internal interface OfferActionSession : AutoCloseable {
    val restriction: OfferRestriction
    val frame: OfferCommandFrame
    fun currentContext(): OfferCommandContext?
    /** Enqueue exactly one qualified control synchronously on the UI thread, without suspension. */
    fun dispatchNow(command: OfferCommand)
    suspend fun confirm(): OfferEnrollmentConfirmation?
}

/** One bounded foreground pass. This class cannot grant issuer permission to its adapter. */
internal class OfferAutomationRunner(
    private val ledger: OfferActionLedger,
    private val port: OfferActionPort,
    private val foreground: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = android.os.SystemClock::elapsedRealtime,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val requestId: () -> String = { "r_" + UUID.randomUUID().toString().replace("-", "") },
    private val onTarget: (CardKey) -> Unit = {},
    private val onProgress: ((CardKey, RefreshDetail) -> Unit)? = null,
) {
    private val running = Mutex()
    /** One user-owned pass through the queue present at start. Each issuer session has its own deadline. */
    suspend fun drain(programId: String, shouldReconcile: (OfferActionTarget) -> Boolean = { true },
        scopeCards: Set<CardKey>? = null, defer: (OfferActionTarget) -> Boolean = { false },
        shouldInspect: (OfferActionTarget) -> Boolean = { true }): OfferAddPass {
        fun selected(work: OfferActionWork): Boolean =
            if (work.state == OfferActionState.UNKNOWN) shouldReconcile(work.target) else shouldInspect(work.target)
        if (scopeCards != null) return runPass(0, onlyCard = null, budgetMs = null,
            scopeCards = scopeCards, defer = defer, admitted = ::selected)
        val counts = ledger.observeCounts(programId).first()
        return runPass(counts.pending + counts.unknown, onlyCard = null, budgetMs = null, admitted = ::selected)
    }

    suspend fun run(maxTargets: Int = 20, budgetMs: Long = 30_000, onlyCard: CardKey? = null) {
        require(maxTargets in 1..250 && budgetMs in 1..120_000) { "Invalid automation budget" }
        runPass(maxTargets, onlyCard, budgetMs) { true }
    }

    private suspend fun runPass(maxTargets: Int, onlyCard: CardKey?, budgetMs: Long?,
        scopeCards: Set<CardKey>? = null, defer: (OfferActionTarget) -> Boolean = { false },
        admitted: (OfferActionWork) -> Boolean): OfferAddPass {
        if (!running.tryLock()) return OfferAddPass()
        try {
            return withContext(dispatcher) {
                if (!foreground()) return@withContext OfferAddPass()
                ledger.recoverForProgram("chase", clock())
                // A confirmed refresh owns an exact snapshot. Advancing the shared cursor can
                // visit an older cycle and repeat an unrelated entry before reaching this batch.
                val candidates = scopeCards?.flatMap { ledger.observeCardWork(it).first() }?.distinctBy { it.id }
                    ?.filter { it.state in setOf(OfferActionState.PENDING, OfferActionState.UNKNOWN) && admitted(it) }
                val batch = candidates?.filterNot { it.state == OfferActionState.PENDING && defer(it.target) }
                suspend fun visitQueue(): OfferAddPass {
                    val started = elapsed()
                    val manual = budgetMs == null
                    // Advance the durable cursor only when this target can receive its turn. Prefetching
                    // a whole batch would starve its later targets whenever the first exhausts the budget.
                    val visited = mutableSetOf<Long>()
                    val progressByCard = mutableMapOf<CardKey, Pair<Int, Int?>>()
                    val confirmations = mutableSetOf<OfferActionTarget>()
                    var pending = 0
                    var admittedCount = 0
                    for (index in 0 until (batch?.size ?: maxTargets)) {
                        ensureActive()
                        if (!foreground() || budgetMs != null && elapsed() - started >= budgetMs) break
                        val work = batch?.get(index)
                            ?: (if (onlyCard == null) ledger.nextForProgram("chase", 1) else ledger.nextForCard(onlyCard, 1)).singleOrNull() ?: break
                        if (onlyCard != null && work.target.card != onlyCard) break
                        if (!visited.add(work.id)) break
                        if (manual && batch == null && !admitted(work)) continue
                        admittedCount++
                        if (!manual) onTarget(work.target.card)
                        val detail = onProgress?.let { callback ->
                            val key = work.target.card
                            val previous = progressByCard[key]
                            val count = when {
                                batch != null -> batch.size
                                previous != null -> previous.second
                                manual -> ledger.observeCardWork(key).first().count { queued ->
                                    queued.state in setOf(OfferActionState.PENDING, OfferActionState.UNKNOWN) && admitted(queued)
                                }
                                else -> ledger.pendingCount(key)
                            }
                            val position = if (batch != null) admittedCount else (previous?.first ?: 0) + 1
                            // A changed queue cannot turn an old count into an invented total.
                            val total = count?.takeIf { it >= position }
                            progressByCard[key] = position to total
                            val step = if (manual) RefreshStep.PROCESSING_OFFER else RefreshStep.CHECKING_OFFER
                            RefreshDetail(step, position, total, confirmations.size, pending).also { callback(key, it) }
                        }
                        if (manual) {
                            val added = withTimeoutOrNull(30_000L) { visit(work, detail) } == true
                            if (added) confirmations += work.target else pending++
                            detail?.let { onProgress?.invoke(work.target.card, it.copy(confirmed = confirmations.size, pending = pending)) }
                        } else visit(work, detail)
                    }
                    if (candidates != null) pending = candidates.size - confirmations.size
                    if (manual && com.bendourthe.milestone.BuildConfig.DEBUG) {
                        com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                            "chase refresh additions: scanned=${visited.size} selected=$admittedCount confirmed=${confirmations.size} pending=$pending deferred=${candidates?.size?.minus(batch?.size ?: 0) ?: 0} elapsedMs=${elapsed() - started}")
                    }
                    return OfferAddPass(confirmations.size, pending, confirmations.toSet())
                }
                if (budgetMs == null) visitQueue()
                else withTimeoutOrNull(budgetMs) { visitQueue() } ?: OfferAddPass()
            }
        } finally { running.unlock() }
    }
    private suspend fun visit(work: OfferActionWork, detail: RefreshDetail?): Boolean {
        val request = requestId()
        var confirmed = false
        try {
            if (work.state != OfferActionState.UNKNOWN) {
                val controls = ledger.controls(work.target.card)
                if (!controls.enabled || !controls.cardEnabled) return false
            }
            port.withSession(work, request) { active ->
                visitSession(work, request, active, detail) { confirmed = true }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Opening errors retain pending work and never expose issuer values. */ }
        return confirmed
    }

    private suspend fun visitSession(work: OfferActionWork, request: String, active: OfferActionSession,
        detail: RefreshDetail?, onConfirmed: () -> Unit) {
        var attempted = false
        var pendingReason = OfferPendingReason.SOURCE_UNVERIFIED
        suspend fun confirm() {
            val proof = active.confirm() ?: return
            val applied = ledger.reconcile(work.id, proof, clock())
            if (applied && proof.enrollment == OfferEnrollment.ADDED) onConfirmed()
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase action confirmation: enrollment=${proof.enrollment.name} applied=$applied")
        }
        try {
            if (work.state == OfferActionState.UNKNOWN) {
                confirm()
                return
            }
            val reservation = ledger.reserve(work.id, request, active.restriction, clock())
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase action reservation: " + when (reservation) {
                    is OfferReservation.Pending -> reservation.reason.name
                    is OfferReservation.Reserved -> "RESERVED"
                    OfferReservation.AlreadyAdded -> "ADDED"
                    OfferReservation.AwaitConfirmation -> "NEEDS_CONFIRMATION"
                })
            if (reservation is OfferReservation.AwaitConfirmation) {
                confirm()
                return
            }
            if (reservation == OfferReservation.AlreadyAdded) {
                // History may remember an addition that the current issuer page did not confirm.
                if (detail?.step == RefreshStep.PROCESSING_OFFER &&
                    active.confirm()?.enrollment == OfferEnrollment.ADDED) onConfirmed()
                return
            }
            if (reservation !is OfferReservation.Reserved) return
            var controls = ledger.controls(work.target.card)
            val reservedRevision = controls.revision
            fun context(): OfferCommandContext? = active.currentContext()?.let { native -> native.copy(
                globalEnabled = native.globalEnabled && controls.enabled, cardEnabled = native.cardEnabled && controls.cardEnabled) }
            val native = context() ?: return
            val command = OfferCommand.decode(JSONObject().put("version", 1).put("action", "add_offer")
                .put("requestId", request).put("connection", work.target.source.connectionId)
                .put("program", work.target.card.programId).put("card", work.target.card.cardId)
                .put("generation", work.target.generation).put("nonce", native.nonce)
                .put("offer", work.target.key.offerId).toString()) ?: return
            val gate = OfferCommandGate(::context)
            val claim = gate.claim(command.encode(), active.frame)
            if (claim is OfferCommandClaim.Rejected) {
                if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                    "chase action claim: ${claim.reason.name}")
                pendingReason = when (claim.reason) {
                    OfferCommandDenial.PAUSED -> OfferPendingReason.PAUSED
                    OfferCommandDenial.BINDING, OfferCommandDenial.FRAME -> OfferPendingReason.IDENTITY_CHANGED
                    OfferCommandDenial.SOURCE -> if (native.readAdmitted && !native.enrollmentAdmitted)
                        OfferPendingReason.ROLE_UNVERIFIED else OfferPendingReason.SOURCE_UNVERIFIED
                    else -> OfferPendingReason.SOURCE_UNVERIFIED
                }
                return
            }
            if (!foreground()) return
            if (!ledger.markAttempted(work.id, request, reservedRevision, clock())) return
            attempted = true
            controls = ledger.controls(work.target.card)
            if (detail?.step == RefreshStep.CHECKING_OFFER) onProgress?.invoke(work.target.card, detail.copy(step = RefreshStep.ADDING_OFFER))
            currentCoroutineContext().ensureActive()
            if (controls.revision != reservedRevision || !ledger.verifyAttempt(work.id, request, reservedRevision, clock())) return
            val current = context() ?: return
            // No suspension from this last document/policy check through the enqueue.
            if (!foreground() || OfferCommandGuard.denial(command, current, active.frame) != null) return
            active.dispatchNow(command)
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers", "chase action dispatch: issued")
            confirm()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Raw issuer/transport exceptions must not enter logs or durable action records.
        } finally {
            withContext(NonCancellable) {
                try {
                    if (attempted) ledger.markUnknown(work.id, request, clock())
                    else ledger.releaseBeforeDispatch(work.id, request, pendingReason, clock())
                } finally {
                    try { active.close() } catch (_: Exception) { /* No issuer details in diagnostics. */ }
                }
            }
        }
    }
}
