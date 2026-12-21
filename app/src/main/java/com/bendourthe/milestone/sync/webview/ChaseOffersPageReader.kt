package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.DiagnosticLog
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

internal enum class ChaseRowRejection { TARGETS, DOCUMENT, CALLBACK, CALLBACK_SIZE, TRANSPORT, DECODE, IDS, ACCOUNT_COVERAGE, ACCOUNTS, ROWS }

/** Main-document read only. Does not navigate, invoke issuer callbacks or dispatch enrollment. */
internal class ChaseOffersPageReader(private val view: WebView, private val generation: () -> Long) {
    private val script by lazy { view.context.assets.open("chase-offers-read.js").bufferedReader(Charsets.UTF_8).use { it.readText() } }
    private val random = SecureRandom()
    @Volatile var lastRowRejection: ChaseRowRejection? = null
        private set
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
        lastRowRejection = null
        if (ids.size > 250 || ids.toSet().size != ids.size || !page.data.ids.toSet().containsAll(ids)) return@withContext rejected(ChaseRowRejection.TARGETS)
        val data = read(page.url, page.generation, "rows", ids, ChaseOffersEnvelope::decode) ?: return@withContext null
        if (data.ids.toSet() != page.data.ids.toSet()) return@withContext rejected(ChaseRowRejection.IDS)
        if (data.accountsComplete != page.data.accountsComplete) return@withContext rejected(ChaseRowRejection.ACCOUNT_COVERAGE)
        if (data.accounts.toSet() != page.data.accounts.toSet()) return@withContext rejected(ChaseRowRejection.ACCOUNTS)
        if (data.rowIds != ids.toSet()) return@withContext rejected(ChaseRowRejection.ROWS)
        if (BuildConfig.DEBUG && data.facts.isNotEmpty()) DiagnosticLog.i("MileStoneOffers",
            "chase row facts: " + data.facts.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" })
        data
    }

    private suspend fun <T> read(url: String, epoch: Long, mode: String, ids: List<String> = emptyList(), decode: (String, String) -> T?): T? {
        if (view.url != url || generation() != epoch) return rejected(ChaseRowRejection.DOCUMENT, mode)
        val nonce = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val request = JSONObject().put("version", 1).put("nonce", nonce).put("mode", mode)
        if (mode == "rows") request.put("ids", JSONArray(ids))
        // Debug builds ask for count-only facts (status names, failed checks) to explain unknown offer states.
        if (mode == "rows" && BuildConfig.DEBUG) request.put("diagnostics", true)
        val encoded = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript(script.replace("__MILESTONE_OFFERS_REQUEST__", request.toString())) { result ->
                    if (continuation.isActive) continuation.resume(when {
                        result.length > 8_388_608 -> rejected(ChaseRowRejection.CALLBACK_SIZE, mode)
                        view.url != url || generation() != epoch -> rejected(ChaseRowRejection.DOCUMENT, mode)
                        else -> result
                    })
                }
            }
        } ?: return rejected(ChaseRowRejection.CALLBACK, mode)
        val data = withContext(Dispatchers.Default) {
            val value = runCatching { Json.parseToJsonElement(encoded) as? JsonPrimitive }.getOrNull()
            val payload = value?.takeIf { it.isString }?.content ?: return@withContext rejected(ChaseRowRejection.TRANSPORT, mode)
            runCatching { decode(payload, nonce) }.getOrNull() ?: rejected(ChaseRowRejection.DECODE, mode)
        } ?: return null
        return if (view.url == url && generation() == epoch) data else rejected(ChaseRowRejection.DOCUMENT, mode)
    }

    private fun rejected(reason: ChaseRowRejection, mode: String = "rows"): Nothing? {
        if (mode == "rows") lastRowRejection = reason
        if (BuildConfig.DEBUG && mode == "rows") DiagnosticLog.i("MileStoneOffers", "chase row rejection: ${reason.name}")
        return null
    }
}
