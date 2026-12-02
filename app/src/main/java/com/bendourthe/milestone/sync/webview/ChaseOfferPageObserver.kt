package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.sync.extract.ChaseOfferAccount
import com.bendourthe.milestone.sync.extract.ChaseOfferObservation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.coroutines.resume
import java.security.SecureRandom

/** Observes the current main document only. Owns no navigation, enrollment or complete-inventory claim. */
internal class ChaseOfferPageObserver(private val webView: WebView) {
    private val script by lazy { webView.context.assets.open("chase-offers-observe.js").bufferedReader().use { it.readText() } }
    private val random = SecureRandom()

    class Read(val account: ChaseOfferAccount, val context: ChaseOfferObservation) {
        override fun toString() = "ChaseOffersPageRead(<redacted>)"
    }

    suspend fun read(documentGeneration: () -> Long): Read? {
        val generation = documentGeneration()
        val url = webView.url ?: return null
        val account = ChaseOfferAccount.fromPage(url) ?: return null
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        return withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { continuation ->
                webView.evaluateJavascript(script.replace("__MILESTONE_NONCE__", "\"$nonce\"")) { result ->
                    if (!continuation.isActive) return@evaluateJavascript
                    val value = if (documentGeneration() != generation || webView.url != url || result.length > 8192) null else runCatching {
                        (Json.parseToJsonElement(result).takeIf { it != JsonNull } as? JsonPrimitive)?.contentOrNull
                    }.getOrNull()
                    continuation.resume(value?.let { ChaseOfferObservation.decode(it, nonce) }?.let { Read(account, it) })
                }
            }
        }
    }
}
