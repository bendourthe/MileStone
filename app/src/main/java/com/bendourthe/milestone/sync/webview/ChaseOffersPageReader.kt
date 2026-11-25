package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.sync.extract.ChaseOffersAccounts
import com.bendourthe.milestone.sync.extract.ChaseOfferAccount
import com.bendourthe.milestone.sync.extract.ChaseOffersEnvelope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import kotlin.coroutines.resume

/** Main-document read only. Does not navigate, invoke issuer callbacks or dispatch enrollment. */
internal class ChaseOffersPageReader(private val view: WebView, private val generation: () -> Long) {
    private val script by lazy { view.context.assets.open("chase-offers-read.js").bufferedReader(Charsets.UTF_8).use { it.readText() } }
    private val random = SecureRandom()
    class Page internal constructor(internal val url: String, internal val generation: Long,
                                   val account: ChaseOfferAccount, val data: ChaseOffersEnvelope) {
        override fun toString() = "ChaseOffersPage(<redacted>)"
    }

    suspend fun accounts(): ChaseOffersAccounts? = withContext(Dispatchers.Main.immediate) {
        val url = view.url ?: return@withContext null
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return@withContext null
        if (HostPolicy.httpsHost(url) != "secure.chase.com" || uri.path != "/web/auth/dashboard") return@withContext null
        read(url, generation(), "accounts", decode = ChaseOffersAccounts::decode)
    }

    suspend fun manifest(): Page? = withContext(Dispatchers.Main.immediate) {
        val url = view.url ?: return@withContext null
        val account = ChaseOfferAccount.fromPage(url) ?: return@withContext null
        val epoch = generation()
        val data = read(url, epoch, "manifest", decode = ChaseOffersEnvelope::decode) ?: return@withContext null
        if (data.rowIds.isNotEmpty()) return@withContext null
        Page(url, epoch, account, data)
    }

    suspend fun rows(page: Page, ids: List<String>): ChaseOffersEnvelope? = withContext(Dispatchers.Main.immediate) {
        if (ids.size > 250 || ids.toSet().size != ids.size || !page.data.ids.toSet().containsAll(ids)) return@withContext null
        val data = read(page.url, page.generation, "rows", ids, ChaseOffersEnvelope::decode) ?: return@withContext null
        if (data.ids.toSet() != page.data.ids.toSet() || data.accountsComplete != page.data.accountsComplete ||
            data.accounts.toSet() != page.data.accounts.toSet() || data.rowIds != ids.toSet()) return@withContext null
        data
    }

    private suspend fun <T> read(url: String, epoch: Long, mode: String, ids: List<String> = emptyList(), decode: (String, String) -> T?): T? {
        if (view.url != url || generation() != epoch) return null
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val request = JSONObject().put("version", 1).put("nonce", nonce).put("mode", mode)
        if (mode == "rows") request.put("ids", JSONArray(ids))
        val encoded = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript(script.replace("__MILESTONE_OFFERS_REQUEST__", request.toString())) { result ->
                    if (continuation.isActive) continuation.resume(result.takeIf { it.length <= 8_388_608 && view.url == url && generation() == epoch })
                }
            }
        } ?: return null
        val data = withContext(Dispatchers.Default) {
            runCatching {
                val value = Json.parseToJsonElement(encoded) as? JsonPrimitive
                value?.takeIf { it.isString }?.content?.let { decode(it, nonce) }
            }.getOrNull()
        }
        return data?.takeIf { view.url == url && generation() == epoch }
    }
}
