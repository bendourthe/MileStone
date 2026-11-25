package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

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
    private class Armed(val page: ChaseOffersPageReader.Page, val rawId: String, val command: OfferCommand,
                        val frame: OfferCommandFrame, val expected: JSONObject)

    suspend fun arm(page: ChaseOffersPageReader.Page, rawId: String, command: OfferCommand,
                    frame: OfferCommandFrame, expected: ChaseOffersEnvelope): Boolean {
        if (armed != null || command.action != OfferAction.ADD_OFFER || rawId !in page.data.ids ||
            ChaseOffersEnvelope.localId(keys, rawId) != command.offer ||
            !currentPage(page) || current()?.let { OfferCommandGuard.denial(command, it, frame) == null } != true) return false
        if (expected.ids.toSet() != page.data.ids.toSet() || expected.accounts.toSet() != page.data.accounts.toSet() ||
            expected.accountsComplete != page.data.accountsComplete) return false
        val witness = expected.actionWitness(rawId) ?: return false
        val target = Armed(page, rawId, command, frame, witness)
        val ok = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine<Boolean> { continuation ->
                view.evaluateJavascript(script(target, "arm")) { result ->
                    if (continuation.isActive) continuation.resume(result == "true" && currentPage(page) &&
                        current()?.let { OfferCommandGuard.denial(command, it, frame) == null } == true)
                }
            }
        } == true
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
            .put("offer", target.rawId).put("expected", target.expected)
        val readRequest = JSONObject().put("version", 1).put("nonce", target.command.nonce)
            .put("mode", "rows").put("ids", JSONArray().put(target.rawId))
        val projection = read.replace("__MILESTONE_OFFERS_REQUEST__", readRequest.toString()).trim().removeSuffix(";")
        // One substitution pass: issuer values containing placeholder text remain inert JSON strings.
        return Regex("__MILESTONE_OFFER_(ACTION|READ)__").replace(action) { match ->
            if (match.groupValues[1] == "ACTION") request.toString() else "() => ($projection)"
        }
    }
}
