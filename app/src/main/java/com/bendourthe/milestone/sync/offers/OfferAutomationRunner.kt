package com.bendourthe.milestone.sync.offers

import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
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
) {
    private val running = Mutex()
    suspend fun run(maxTargets: Int = 20, budgetMs: Long = 30_000) {
        require(maxTargets in 1..250 && budgetMs in 1..120_000) { "Invalid automation budget" }
        if (!running.tryLock()) return
        try {
            withContext(dispatcher) {
                if (!foreground()) return@withContext
                ledger.recover(clock())
                withTimeoutOrNull(budgetMs) {
                    val started = elapsed()
                    // Advance the durable cursor only when this target can receive its turn. Prefetching
                    // a whole batch would starve its later targets whenever the first exhausts the budget.
                    val visited = mutableSetOf<Long>()
                    for (index in 0 until maxTargets) {
                        ensureActive()
                        if (!foreground() || elapsed() - started >= budgetMs) break
                        val work = ledger.next(1).singleOrNull() ?: break
                        if (!visited.add(work.id)) break
                        visit(work)
                    }
                }
            }
        } finally { running.unlock() }
    }
    private suspend fun visit(work: OfferActionWork) {
        val request = requestId()
        try {
            port.withSession(work, request) { active -> visitSession(work, request, active) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Opening errors retain pending work and never expose issuer values. */ }
    }
    private suspend fun visitSession(work: OfferActionWork, request: String, active: OfferActionSession) {
        var attempted = false
        var pendingReason = OfferPendingReason.SOURCE_UNVERIFIED
        try {
            if (work.state == OfferActionState.UNKNOWN) {
                active.confirm()?.let { ledger.reconcile(work.id, it, clock()) }
                return
            }
            val reservation = ledger.reserve(work.id, request, active.restriction, clock())
            if (reservation is OfferReservation.AwaitConfirmation) {
                active.confirm()?.let { ledger.reconcile(work.id, it, clock()) }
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
            currentCoroutineContext().ensureActive()
            if (controls.revision != reservedRevision || !ledger.verifyAttempt(work.id, request, reservedRevision, clock())) return
            val current = context() ?: return
            // No suspension from this last document/policy check through the enqueue.
            if (!foreground() || OfferCommandGuard.denial(command, current, active.frame) != null) return
            active.dispatchNow(command)
            active.confirm()?.let { ledger.reconcile(work.id, it, clock()) }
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
