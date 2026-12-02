package com.bendourthe.milestone.sync.webview

import android.util.JsonReader
import android.util.JsonToken
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.ChaseBenefitsReader
import java.io.StringReader
import java.net.URI

internal enum class ChaseOffersFreshnessState { QUALIFIED, DOCUMENT, ACCOUNT, REQUEST, RENDERER, TIME }

/** Evidence for the pinned renderer's initial read, never action permission by itself.
 * The caller must create a new document, use LOAD_NO_CACHE, and validate its rendered account/rows.
 * No header map, raw account control, nonce or response body is retained or logged.
 */
internal class ChaseOffersFreshness(private val keys: BindingHasher) {
    private var generation = 0L
    private var account: String? = null
    private var started = 0L
    private var requestSeen = false
    private val scripts = mutableSetOf<String>()

    @Synchronized fun begin(documentGeneration: Long, accountHash: String, elapsedMs: Long, cacheMode: Int) {
        require(documentGeneration > 0 && Regex("[0-9a-f]{64}").matches(accountHash) && elapsedMs >= 0)
        if (cacheMode != WebSettings.LOAD_NO_CACHE) { invalidate(); return }
        generation = documentGeneration; account = accountHash; started = elapsedMs
        requestSeen = false; scripts.clear()
    }
    @Synchronized fun invalidate() { generation = 0; account = null; requestSeen = false; scripts.clear() }

    fun observe(request: WebResourceRequest) {
        val url = request.url.toString()
        if (request.isForMainFrame || request.method != "GET") return
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        if (uri.rawUserInfo != null || uri.rawFragment != null || uri.port !in setOf(-1, 443)) return
        recordRenderer(url, uri)
        if (!HostPolicy.isAllowed(url, setOf("secure.chase.com")) || uri.path !in READ_PATHS) return
        // Read this routing field only. Do not inspect cookies, tokens, Authorization or other headers.
        val routes = request.requestHeaders.entries.filter { it.key.equals("path-params", true) }
        val route = routes.singleOrNull()?.value ?: return
        val hash = accountHash(route) ?: return
        synchronized(this) { if (generation > 0 && hash == account) requestSeen = true }
    }
    /** Native load notifications cover resources whose request interception was skipped by WebView. */
    fun loadedRenderer(url: String, documentGeneration: Long) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        if (uri.rawUserInfo != null || uri.rawFragment != null || uri.port !in setOf(-1, 443)) return
        synchronized(this) {
            if (generation > 0 && generation == documentGeneration) recordRenderer(url, uri)
        }
    }
    private fun recordRenderer(url: String, uri: URI) {
        if (!HostPolicy.isAllowed(url, setOf("chase.com", "chasecdn.com"))) return
        val name = uri.path?.substringAfterLast('/') ?: return
        val renderer = RENDERERS.firstOrNull { name == it } ?: return
        synchronized(this) { if (generation > 0) scripts += renderer }
    }
    /** Only the nonce-bound document-start observer may supply this browser-owned evidence.
     * Account request, generation, uncached-document and time requirements remain independent.
     */
    @Synchronized fun browserLoadedRenderers(documentGeneration: Long) {
        if (generation > 0 && generation == documentGeneration) scripts.addAll(RENDERERS)
    }
    /** Fixed resource flags only; never expose routing headers or resource URLs. */
    @Synchronized fun rendererEvidence(): String = RENDERERS.joinToString(",") { if (it in scripts) "1" else "0" }

    fun qualified(documentGeneration: Long, accountHash: String, elapsedMs: Long): Boolean =
        state(documentGeneration, accountHash, elapsedMs) == ChaseOffersFreshnessState.QUALIFIED
    @Synchronized fun state(documentGeneration: Long, accountHash: String, elapsedMs: Long): ChaseOffersFreshnessState = when {
        generation <= 0 || generation != documentGeneration -> ChaseOffersFreshnessState.DOCUMENT
        account != accountHash -> ChaseOffersFreshnessState.ACCOUNT
        !requestSeen -> ChaseOffersFreshnessState.REQUEST
        scripts.size != RENDERERS.size -> ChaseOffersFreshnessState.RENDERER
        elapsedMs < started || elapsedMs - started > 30_000 -> ChaseOffersFreshnessState.TIME
        else -> ChaseOffersFreshnessState.QUALIFIED
    }

    internal fun accountHash(route: String): String? {
        if (route.length > 8192) return null
        return runCatching {
            JsonReader(StringReader(route)).use { reader ->
                reader.isLenient = false
                val fields = mutableSetOf<String>(); var control: String? = null
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName(); require(fields.add(name))
                    when (name) {
                        "enterprisePartyIdentifier" -> { require(reader.peek() == JsonToken.STRING); reader.skipValue() }
                        "primaryDigitalAccountIdentifierList" -> {
                            reader.beginArray(); require(reader.hasNext())
                            val type = reader.peek(); require(type == JsonToken.STRING || type == JsonToken.NUMBER)
                            control = reader.nextString()
                            if (type == JsonToken.NUMBER) require(Regex("[1-9][0-9]{5,255}").matches(requireNotNull(control)))
                            require(!reader.hasNext()); reader.endArray()
                        }
                        else -> error("Unsupported routing field")
                    }
                }
                reader.endObject(); require(reader.peek() == JsonToken.END_DOCUMENT)
                val value = requireNotNull(control)
                require(value.length in 6..256 && ChaseBenefitsReader.isControl(value))
                keys.hash("chase:offers-account", value)
            }
        }.getOrNull()
    }
    companion object {
        // Exact filenames come from the pinned public package map, not a page-supplied URL.
        // Enrollment freshness remains unavailable until both current renderer resources are observed.
        internal val RENDERERS = setOf("1135.0747fd42168d0b222214.js", "8743.565ff64536591b578dcf.js")
        internal val READ_PATHS = setOf(
            "/svc/wr/profile/secure/gateway/ccb/marketing/offer-management/digital-customer-targeted-offers/v3/customer-offers",
            "/svc/gw/mkt/secure/gateway/ccb/marketing/offer-management/digital-customer-targeted-offers/v3/customer-offers",
        )
    }
}
