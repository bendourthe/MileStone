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
import kotlinx.coroutines.delay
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
        private var loaded = false
        private var navigations = 0
        private val reader = ChaseOffersPageReader(view) { generation }
        private val freshness = ChaseOffersFreshness(keys)
        private var expectedPage: String? = null
        private var expectedAccount: String? = null
        private var expectedGeneration = 0L
        init {
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    generation++; loaded = false; navigations++
                    // Resource interception can precede the UI page-start callback. Preserve only
                    // the native planned document's pre-armed evidence; redirects/reloads invalidate it.
                    if (url != expectedPage || expectedAccount == null || generation != expectedGeneration)
                        freshness.invalidate()
                    expectedGeneration = 0
                    if (url == null || url != "about:blank" && !HostPolicy.isAllowed(url, setOf("chase.com")) || navigations > 1500) {
                        failed = true; view.stopLoading()
                    }
                }
                override fun onPageFinished(view: WebView, url: String?) { loaded = true }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !HostPolicy.isAllowed(request.url.toString(), setOf("chase.com"))
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    freshness.observe(request)
                    return interceptor?.invoke(request)
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { failed = true; return true }
            }
        }
        private suspend fun <T> poll(probe: suspend () -> T?): T? {
            val end = minOf(deadline, SystemClock.elapsedRealtime() + 10_000)
            while (!failed && SystemClock.elapsedRealtime() < end) {
                if (loaded) probe()?.let { return it }
                delay(200)
            }
            return null
        }
        private suspend fun navigate(url: String, accountHash: String): Boolean {
            freshness.invalidate(); expectedPage = null; expectedAccount = null; expectedGeneration = 0
            generation++; loaded = false
            // Wait for the blank document to commit. Two immediate loadUrl calls may cancel the first,
            // leaving the SPA alive while only its fragment changes.
            view.loadUrl("about:blank")
            val blank = withTimeoutOrNull(2_000) {
                while (!failed && !(view.url == "about:blank" && loaded)) delay(50)
                !failed && view.url == "about:blank"
            } == true
            if (!blank) return false
            expectedPage = url; expectedAccount = accountHash
            generation++; loaded = false
            expectedGeneration = generation + 1
            freshness.begin(expectedGeneration, accountHash, SystemClock.elapsedRealtime(), view.settings.cacheMode)
            view.loadUrl(url)
            return true
        }
    suspend fun accounts(): ChaseOffersAccounts? {
        view.loadUrl(ChaseOffersAccount.ENTRY)
        return poll { reader.accounts()?.takeIf { it.complete } }
    }
    suspend fun open(account: ChaseOffersAccount): ChaseOffersPageReader.Page? {
        if (!navigate(account.pageUrl(), account.hash(keys))) { failed = true; return null }
        return poll { reader.manifest()?.takeIf { it.account.bindingHash(keys) == account.hash(keys) } }
    }
    suspend fun rows(page: ChaseOffersPageReader.Page, ids: List<String>): ChaseOffersEnvelope? = reader.rows(page, ids)
    fun state(accountHash: String): ChaseOffersFreshnessState = freshness.state(generation, accountHash, SystemClock.elapsedRealtime())
    fun current(page: ChaseOffersPageReader.Page): Boolean = !failed && generation == page.generation && view.url == page.url
    fun markMutationAttempted() { freshness.invalidate() }
}
