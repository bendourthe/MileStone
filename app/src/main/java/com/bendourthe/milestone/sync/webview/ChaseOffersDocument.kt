package com.bendourthe.milestone.sync.webview

import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.ChaseOffersAccount
import com.bendourthe.milestone.sync.extract.ChaseOffersAccounts
import com.bendourthe.milestone.sync.extract.ChaseOffersEnvelope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Read-only document lifecycle shared by discovery and the native action adapter.
 * Navigating never logs in, accepts a contract, or enrolls. Mutating callers must invalidate read
 * evidence before an effect and recreate the document before confirming an enrollment.
 */
internal class ChaseOffersDocument(private val view: WebView, private val keys: BindingHasher,
    private val deadline: Long,
    private val interceptor: ((WebResourceRequest) -> WebResourceResponse?)? = null) {
        private var generation = 0L
        var failed = false
            private set
        private var finishedPage: String? = null
        private var navigations = 0
        private val reader = ChaseOffersPageReader(view) { generation }
        private val freshness = ChaseOffersFreshness(keys)
        private val rendererResources = ChaseRendererResources(view) { documentGeneration ->
            if (!failed) freshness.browserLoadedRenderers(documentGeneration)
        }
        private var expectedPage: String? = null
        private var expectedAccount: String? = null
        private var expectedGeneration = 0L
        private var rendererCallbacks = 0
        private val resourceRequests = AtomicInteger()
        private val resourceLoads = AtomicInteger()
        private val pinnedRequests = AtomicInteger()
        private val pinnedLoads = AtomicInteger()
        private var requestsBeforeBegin = 0
        private var loadsBeforeBegin = 0
        init {
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    generation++; finishedPage = null; navigations++
                    // Resource interception can precede the UI page-start callback. Preserve only
                    // the native planned document's pre-armed evidence; redirects/reloads invalidate it.
                    if (url != expectedPage || expectedAccount == null || generation != expectedGeneration)
                        { freshness.invalidate(); rendererResources.clear() }
                    expectedGeneration = 0
                    if (url == null || url != "about:blank" && !HostPolicy.isAllowed(url, setOf("chase.com")) || navigations > 1500) {
                        failed = true; view.stopLoading()
                    }
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (url != null && url == view.url) finishedPage = url
                }
                override fun onLoadResource(view: WebView, url: String?) {
                    countResource(url, intercepted = false)
                    // Same-document routing can change the URL without changing native generation.
                    if (url != null && HostPolicy.httpsHost(view.url.orEmpty()) == "secure.chase.com")
                        freshness.loadedRenderer(url, generation)
                    traceRendererCallback(url)
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !HostPolicy.isAllowed(request.url.toString(), setOf("chase.com"))
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    countResource(request.url.toString(), intercepted = true)
                    freshness.observe(request)
                    return interceptor?.invoke(request)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        failed = true
                        traceDocument("stage=MAIN_FRAME_ERROR code=${error.errorCode}")
                    }
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    failed = true
                    traceDocument("stage=RENDERER_GONE crashed=${detail.didCrash()}")
                    return true
                }
            }
        }
        /** Callback counts are diagnostic only; they never supply freshness or action permission. */
        private fun countResource(url: String?, intercepted: Boolean) {
            if (!com.bendourthe.milestone.BuildConfig.DEBUG) return
            (if (intercepted) resourceRequests else resourceLoads).incrementAndGet()
            val pinned = url != null && runCatching { android.net.Uri.parse(url).lastPathSegment }
                .getOrNull() in ChaseOffersFreshness.RENDERERS
            if (pinned) (if (intercepted) pinnedRequests else pinnedLoads).incrementAndGet()
        }
        private fun traceDocument(state: String) {
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase document navigation: $state")
        }
        private fun traceRendererCallback(url: String?) {
            if (!com.bendourthe.milestone.BuildConfig.DEBUG || url == null ||
                !HostPolicy.isAllowed(url, setOf("chase.com", "chasecdn.com"))) return
            val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return
            if (uri.rawFragment != null || uri.path?.substringAfterLast('/') !in ChaseOffersFreshness.RENDERERS) return
            rendererCallbacks = minOf(rendererCallbacks + 1, 9_999)
            if (rendererCallbacks <= 4) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase renderer callback: armed=${expectedAccount != null} pending=${expectedGeneration > 0} " +
                    "planned=${view.url == expectedPage} issuer=${HostPolicy.httpsHost(view.url.orEmpty()) == "secure.chase.com"} " +
                    "renderer=${freshness.rendererEvidence()}")
        }
        private fun pollDeadline() = minOf(deadline, SystemClock.elapsedRealtime() + 10_000)
        private suspend fun <T> poll(probe: suspend () -> T?): T? {
            val end = pollDeadline()
            while (!failed && SystemClock.elapsedRealtime() < end) {
                if (finishedPage != null) probe()?.let { return it }
                delay(200)
            }
            return null
        }
        private suspend fun navigate(url: String, accountHash: String): Boolean {
            rendererResources.clear(); freshness.invalidate(); expectedPage = null; expectedAccount = null; expectedGeneration = 0
            generation++; finishedPage = null
            // Wait for the blank document to commit. Two immediate loadUrl calls may cancel the first,
            // leaving the SPA alive while only its fragment changes. An earlier page's
            // completion cannot certify this blank, even when the pending URL already changed.
            val blankStarted = SystemClock.elapsedRealtime()
            view.loadUrl("about:blank")
            val blank = withTimeoutOrNull((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)) {
                while (!failed && !(view.url == "about:blank" && finishedPage == "about:blank")) delay(50)
                !failed && view.url == "about:blank"
            } == true
            traceDocument("stage=BLANK committed=$blank failed=$failed elapsedMs=${SystemClock.elapsedRealtime() - blankStarted}")
            if (!blank) return false
            expectedPage = url; expectedAccount = accountHash
            generation++; finishedPage = null
            expectedGeneration = generation + 1
            freshness.begin(expectedGeneration, accountHash, SystemClock.elapsedRealtime(), view.settings.cacheMode)
            rendererResources.arm(expectedGeneration)
            requestsBeforeBegin = resourceRequests.get()
            loadsBeforeBegin = resourceLoads.get()
            rendererCallbacks = 0
            view.loadUrl(url)
            return true
        }
    suspend fun accounts(): ChaseOffersAccounts? {
        view.loadUrl(ChaseOffersAccount.ENTRY)
        return poll { reader.accounts()?.takeIf { it.complete } }
    }
    suspend fun open(account: ChaseOffersAccount): ChaseOffersPageReader.Page? {
        if (!navigate(account.pageUrl(), account.hash(keys))) { failed = true; return null }
        // Page-finished can precede the issuer's asynchronous list population. No verified empty-state
        // contract exists, so an empty shell must remain unverified rather than ending discovery.
        return poll { reader.manifest()?.takeIf { it.account.bindingHash(keys) == account.hash(keys) && it.data.ids.isNotEmpty() } }
    }
    suspend fun refreshManifest(page: ChaseOffersPageReader.Page): ChaseOffersPageReader.Page? {
        if (!current(page)) return null
        val updated = reader.manifest() ?: return null
        return updated.takeIf { current(page) && current(it) && it.data.ids.isNotEmpty() &&
            it.account.bindingHash(keys) == page.account.bindingHash(keys) }
    }

    /** Use a consistent exact-card snapshot, letting incomplete issuer lists settle within the existing deadline. */
    suspend fun qualifiedOffer(page: ChaseOffersPageReader.Page, offerId: String):
        Triple<ChaseOffersPageReader.Page, String, ChaseOffersEnvelope>? {
        val end = pollDeadline()
        var selected = page
        var rawId: String? = null
        while (!failed && SystemClock.elapsedRealtime() < end && current(selected)) {
            if (rawId == null) {
                rawId = withContext(Dispatchers.Default) {
                    val context = currentCoroutineContext()
                    selected.data.ids.singleOrNull { id ->
                        context.ensureActive()
                        ChaseOffersEnvelope.localId(keys, id) == offerId
                    }
                }
            }
            val id = rawId?.takeIf { it in selected.data.ids }
            if (id == null && selected.data.complete) return null
            if (id != null && selected.data.accountsComplete && selected.data.accounts.isNotEmpty() &&
                state(selected.account.bindingHash(keys)) == ChaseOffersFreshnessState.QUALIFIED) {
                reader.rows(selected, listOf(id))?.let { return Triple(selected, id, it) }
                when (reader.lastRowRejection) {
                    ChaseRowRejection.IDS, ChaseRowRejection.ACCOUNT_COVERAGE, ChaseRowRejection.ACCOUNTS -> Unit
                    else -> return null
                }
            }
            delay(200)
            selected = refreshManifest(selected) ?: return null
        }
        return null
    }

    suspend fun layoutCounts(page: ChaseOffersPageReader.Page): String? {
        if (!current(page)) return null
        val script = """(function(){var grids=Array.from(document.querySelectorAll('.offerTileGridSectionContainer'));
            var tiles=grids.length===1?Array.from(grids[0].querySelectorAll('[data-testid="commerce-tile"]')):[];
            var positions=new Set(),totals=new Set(),invalid=0;tiles.forEach(function(t){var m=/^(\d{1,6}) of (\d{1,6})(?:\s|${'$'})/.exec(t.getAttribute('aria-label')||'');
            if(!m||+m[1]<1||+m[1]>+m[2]||+m[2]>5000)invalid++;else{positions.add(+m[1]);totals.add(+m[2]);}});
            var carousels=Array.from(document.querySelectorAll('.carouselOfferTileContainer'));
            var virtual=Array.from(document.querySelectorAll('.carouselExploreMoreVirtualGridContainer'));
            function visible(e){var s=getComputedStyle(e);return e.getClientRects().length>0&&s.display!=='none'&&s.visibility!=='hidden';}
            return [grids.length,tiles.length,positions.size,totals.size,totals.size===1?Array.from(totals)[0]:0,invalid,carousels.length,
            document.querySelectorAll('.carouselExploreMoreGridContainer').length,virtual.length,virtual.filter(visible).length,
            carousels.reduce(function(n,c){return n+c.querySelectorAll('[data-testid="commerce-tile"]').length;},0)].map(function(n){return Math.min(n,99999);}).join(',');})()""".trimIndent()
        return withTimeoutOrNull(1_000) {
            suspendCancellableCoroutine { continuation ->
                view.evaluateJavascript(script) { result ->
                    if (continuation.isActive) continuation.resume(result.takeIf {
                        current(page) && Regex("\"[0-9]{1,5}(,[0-9]{1,5}){10}\"").matches(it)
                    })
                }
            }
        }
    }

    /** An observed issuer read can populate rows before its renderer callbacks arrive. */
    suspend fun awaitInitialRenderer(page: ChaseOffersPageReader.Page) {
        val end = pollDeadline()
        val account = page.account.bindingHash(keys)
        while (current(page) && SystemClock.elapsedRealtime() < end &&
            state(account) == ChaseOffersFreshnessState.RENDERER) delay(200)
        if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
            "chase document resources (requests,loads,pinnedRequests,pinnedLoads,beforeRequests,beforeLoads): " +
                listOf(resourceRequests.get(), resourceLoads.get(), pinnedRequests.get(), pinnedLoads.get(),
                    requestsBeforeBegin, loadsBeforeBegin).joinToString(",") { it.coerceIn(0, 99_999).toString() })
    }

    suspend fun rows(page: ChaseOffersPageReader.Page, ids: List<String>): ChaseOffersEnvelope? = reader.rows(page, ids)
    fun rendererEvidence(): String = freshness.rendererEvidence()
    fun state(accountHash: String): ChaseOffersFreshnessState = freshness.state(generation, accountHash, SystemClock.elapsedRealtime())
    fun current(page: ChaseOffersPageReader.Page): Boolean = !failed && generation == page.generation && view.url == page.url
    fun markMutationAttempted() { rendererResources.clear(); freshness.invalidate() }
    fun close() { rendererResources.close(); freshness.invalidate() }
}
