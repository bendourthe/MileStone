package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

internal enum class ChaseControlRejection {
    NATIVE, COHORT, PROJECTION, CALLBACK, TIMEOUT, REQUEST, READ, PACKET, PACKET_LIMIT, PACKET_LIMIT_GRID_FIBER, PACKET_LIMIT_CAROUSEL_FIBER, PACKET_LIMIT_CHILD_DEPTH,
    PACKET_LIMIT_CHILD_NODES, PACKET_LIMIT_CHILD_ARRAY, PACKET_LIMIT_MULTIPLE, PACKET_ACCOUNTS, PACKET_ROWS, WITNESS, STATE,
    TILE, CONTROL, ANCESTOR, GEOMETRY, MODAL, DISABLED, REPLAY,
}

/** Consumes a native admission through one observed ordinary Add control. No issuer requests are guessed.
 * The caller persists ATTEMPTED first and confirms only through a new uncached document afterwards.
 * No raw issuer identifier or script result may enter diagnostics or durable storage.
 */
internal class ChaseOfferControl(private val view: WebView, private val keys: BindingHasher,
    private val currentPage: (ChaseOffersPageReader.Page) -> Boolean,
    private val current: () -> OfferCommandContext?,
) {
    private val action by lazy { view.context.assets.open("chase-offer-add.js").bufferedReader().use { it.readText() } }
    private val read by lazy { view.context.assets.open("chase-offers-read.js").bufferedReader().use { it.readText() } }
    private var armed: Armed? = null
    internal var lastArmRejection: ChaseControlRejection? = null
        private set
    internal var lastLimitEvidence: String? = null
        private set
    private fun rejected(reason: ChaseControlRejection): Boolean {
        lastArmRejection = reason
        if (BuildConfig.DEBUG) DiagnosticLog.i("MileStoneOffers", "chase control rejected: ${reason.name}")
        return false
    }
    private class Armed(val page: ChaseOffersPageReader.Page, val rawId: String, val command: OfferCommand,
                        val frame: OfferCommandFrame, val expected: JSONObject)

    suspend fun arm(page: ChaseOffersPageReader.Page, rawId: String, command: OfferCommand,
                    frame: OfferCommandFrame, expected: ChaseOffersEnvelope): Boolean {
        lastArmRejection = null
        lastLimitEvidence = null
        if (armed != null || command.action != OfferAction.ADD_OFFER || rawId !in page.data.ids ||
            ChaseOffersEnvelope.localId(keys, rawId) != command.offer ||
            !currentPage(page) || current()?.let { OfferCommandGuard.denial(command, it, frame) == null } != true) return rejected(ChaseControlRejection.NATIVE)
        if (expected.ids.toSet() != page.data.ids.toSet() || expected.accounts.toSet() != page.data.accounts.toSet() ||
            expected.accountsComplete != page.data.accountsComplete) return rejected(ChaseControlRejection.COHORT)
        val witness = expected.actionWitness(rawId) ?: return rejected(ChaseControlRejection.PROJECTION)
        val target = Armed(page, rawId, command, frame, witness)
        val ok = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine<Boolean> { continuation ->
                view.evaluateJavascript(script(target, "arm")) { result ->
                    if (continuation.isActive) {
                        val accepted = result == "true" && currentPage(page) &&
                            current()?.let { OfferCommandGuard.denial(command, it, frame) == null } == true
                        val limits = Regex("\"PACKET_LIMIT_MULTIPLE_([01]{5})\"").matchEntire(result)
                            ?.groupValues?.get(1)?.takeIf { bits -> bits.count { it == '1' } >= 2 }
                        if (limits != null) {
                            lastLimitEvidence = limits.map { it.toString() }.joinToString(",")
                            if (BuildConfig.DEBUG) DiagnosticLog.i("MileStoneOffers",
                                "chase reader limits (gridFiber,carouselFiber,childDepth,childNodes,childArray): $lastLimitEvidence")
                        }
                        if (!accepted) rejected(if (limits != null) ChaseControlRejection.PACKET_LIMIT_MULTIPLE
                            else ChaseControlRejection.entries.firstOrNull { result == "\"${it.name}\"" }
                                ?: if (result == "true") ChaseControlRejection.NATIVE else ChaseControlRejection.CALLBACK)
                        continuation.resume(accepted)
                    }
                }
            }
        } == true
        if (!ok && lastArmRejection == null) rejected(ChaseControlRejection.TIMEOUT)
        if (ok) armed = target
        return ok
    }

    /** UI-thread synchronous enqueue. A callback/true result never means the bank added an offer. */
    fun dispatchNow(command: OfferCommand) {
        val target = armed ?: return
        armed = null
        if (target.command.encode() != command.encode() || !currentPage(target.page) ||
            current()?.let { OfferCommandGuard.denial(command, it, target.frame) == null } != true) return
        view.evaluateJavascript(script(target, "dispatch"), null)
    }

    private fun script(target: Armed, phase: String): String {
        val request = JSONObject().put("phase", phase).put("url", target.page.url)
            .put("nonce", target.command.nonce).put("requestId", target.command.requestId)
            .put("offer", target.rawId).put("expected", target.expected).put("diagnostics", BuildConfig.DEBUG)
        val readRequest = JSONObject().put("version", 1).put("nonce", target.command.nonce)
            .put("mode", "rows").put("ids", JSONArray().put(target.rawId))
        if (BuildConfig.DEBUG) readRequest.put("diagnostics", true)
        val projection = read.replace("__MILESTONE_OFFERS_REQUEST__", readRequest.toString()).trim().removeSuffix(";")
        // One substitution pass: issuer values containing placeholder text remain inert JSON strings.
        return Regex("__MILESTONE_OFFER_(ACTION|READ)__").replace(action) { match ->
            if (match.groupValues[1] == "ACTION") request.toString() else "() => ($projection)"
        }
    }
}
