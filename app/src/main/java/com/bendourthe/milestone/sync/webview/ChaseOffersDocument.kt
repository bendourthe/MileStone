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
        private var expectedPage: String? = null
        private var expectedAccount: String? = null
        private var expectedGeneration = 0L
        init {
            view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            view.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    generation++; finishedPage = null; navigations++
                    // Resource interception can precede the UI page-start callback. Preserve only
                    // the native planned document's pre-armed evidence; redirects/reloads invalidate it.
                    if (url != expectedPage || expectedAccount == null || generation != expectedGeneration)
                        freshness.invalidate()
                    expectedGeneration = 0
                    if (url == null || url != "about:blank" && !HostPolicy.isAllowed(url, setOf("chase.com")) || navigations > 1500) {
                        failed = true; view.stopLoading()
                    }
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (url != null && url == view.url) finishedPage = url
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !HostPolicy.isAllowed(request.url.toString(), setOf("chase.com"))
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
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
        private fun traceDocument(state: String) {
            if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
                "chase document navigation: $state")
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
            freshness.invalidate(); expectedPage = null; expectedAccount = null; expectedGeneration = 0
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

    /** Chase fills its offer grid after the first manifest. Re-read until the list is complete, within the poll
     * deadline (10 seconds at most), and return the latest accepted snapshot even when it never completes. */
    suspend fun awaitCompleteManifest(page: ChaseOffersPageReader.Page): ChaseOffersPageReader.Page {
        val end = pollDeadline()
        var latest = page
        while (!latest.data.complete && !failed && SystemClock.elapsedRealtime() < end) {
            delay(200)
            latest = refreshManifest(latest) ?: break
        }
        return latest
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

    /**
     * One already-added offer's terms from its details view, then back to the list (owner decision 2026-12-19: open
     * offers in the background to read their terms; owner screenshot 2026-12-20: the terms are the last paragraph under
     * "Offer details", after the description). [ChaseOfferTerms.listed] is false when the list did not come back, which
     * ends terms reading on this page. Never logs the text.
     */
    suspend fun readTerms(page: ChaseOffersPageReader.Page, rawId: String): ChaseOfferTerms {
        if (!current(page)) return ChaseOfferTerms(null, listed = false)
        if (openDetails(rawId) != "ok") return ChaseOfferTerms(null, listed = current(page))
        var terms: String? = null
        val opened = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - opened < DETAILS_WAIT_MS) {
            delay(250)
            val read = evaluate(TERMS_SCRIPT)?.let(::parseTermsRead) ?: continue
            terms = read.second
            // The description shows first; the terms paragraph follows it.
            if (read.first >= 2) break
        }
        evaluate("(function(){history.back();return 'ok';})()")
        val back = SystemClock.elapsedRealtime()
        while (SystemClock.elapsedRealtime() - back < DETAILS_WAIT_MS) {
            delay(250)
            if (evaluate(LIST_SCRIPT) == "\"1\"" && current(page)) return ChaseOfferTerms(terms, listed = true)
        }
        return ChaseOfferTerms(terms, listed = false)
    }

    /** Taps one already-added offer's tile: `ok`, `none` (no single tile) or `add` (the tile can add an offer). */
    private suspend fun openDetails(rawId: String): String? {
        val id = org.json.JSONObject.quote(rawId)
        val script = """(function(){var id=$id;var grids=document.querySelectorAll('.offerTileGridSectionContainer');
            var tile=grids.length===1?Array.from(grids[0].querySelectorAll('[data-testid="commerce-tile"]')).filter(function(t){return t.getAttribute('id')===id;}):[];
            if(tile.length!==1)return 'none';tile=tile[0];
            if(tile.querySelectorAll('[data-testid="commerce-tile-button"]').length>0)return 'add';
            window.__msList=location.href;tile.click();return 'ok';})()""".trimIndent()
        return evaluate(script)?.takeIf { Regex("\"(ok|none|add)\"").matches(it) }?.trim('"')
    }

    private companion object {
        const val DETAILS_WAIT_MS = 6_000L

        /** The paragraphs under the "Offer details" heading, and the last one when there are at least two. */
        val TERMS_SCRIPT = """(function(){var all=[];(function walk(r){Array.from(r.querySelectorAll('*')).forEach(function(e){
              if(all.length<8000)all.push(e);if(e.shadowRoot)walk(e.shadowRoot);});})(document);
            function n(s){return (s||'').replace(/\s+/g,' ').trim();}
            var heading=all.filter(function(e){return e.children.length===0&&n(e.textContent).toLowerCase()==='offer details';})[0];
            if(!heading)return null;
            var section=heading.parentElement;
            for(var k=0;section&&k<6&&n(section.innerText).length<=20;k++)section=section.parentElement;
            if(!section)return null;
            var lines=(section.innerText||'').split(/\n+/).map(n).filter(function(s){return s!=='';});
            var start=-1;for(var i=0;i<lines.length;i++)if(lines[i].toLowerCase()==='offer details'){start=i;break;}
            var body=start<0?[]:lines.slice(start+1);
            return JSON.stringify({paragraphs:body.length,last:body.length>=2?body[body.length-1].slice(0,6000):''});})()""".trimIndent()

        /** The offer list is back: its address is the one before the tap and its grid shows tiles. */
        val LIST_SCRIPT = """(function(){var grids=document.querySelectorAll('.offerTileGridSectionContainer');
            return (window.__msList===undefined||location.href===window.__msList)&&grids.length===1&&
              grids[0].querySelectorAll('[data-testid="commerce-tile"]').length>0?'1':'0';})()""".trimIndent()
    }

    private suspend fun evaluate(script: String): String? = withTimeoutOrNull(2_000) {
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(script) { result -> if (continuation.isActive) continuation.resume(result) }
        }
    }

    suspend fun rows(page: ChaseOffersPageReader.Page, ids: List<String>): ChaseOffersEnvelope? = reader.rows(page, ids)
    fun state(accountHash: String): ChaseOffersFreshnessState = freshness.state(generation, accountHash, SystemClock.elapsedRealtime())
    fun current(page: ChaseOffersPageReader.Page): Boolean = !failed && generation == page.generation && view.url == page.url
    fun markMutationAttempted() = freshness.invalidate()
    fun close() = freshness.invalidate()
}

/** An offer's terms from its details view ([text] null when none were found) and whether the list came back. */
internal data class ChaseOfferTerms(val text: String?, val listed: Boolean) {
    override fun toString() = "ChaseOfferTerms(found=${text != null}, listed=$listed)"
}

/** Parses [TERMS_SCRIPT]'s result: the paragraph count and the last paragraph when it reads as terms. */
internal fun parseTermsRead(raw: String): Pair<Int, String?>? {
    val json = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
    val read = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return null
    val paragraphs = read.optInt("paragraphs", -1).takeIf { it >= 0 } ?: return null
    val last = read.optString("last").trim()
    val terms = last.takeIf { paragraphs >= 2 && it.length in 40..6000 && chaseTermsWords.containsMatchIn(it) }
    return paragraphs to terms
}

/** True when two terms texts are the same once tags, entities, spacing and case are set aside. */
internal fun sameChaseTerms(read: String?, listed: String?): Boolean {
    fun plain(text: String) = text.replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace("&amp;", "&")
        .replace("&#39;", "'").replace("&quot;", "\"").replace(Regex("\\s+"), " ").trim().lowercase()
    val a = read?.let(::plain)?.takeIf { it.length >= 40 } ?: return false
    val b = listed?.let(::plain)?.takeIf { it.length >= 40 } ?: return false
    return a.take(80) == b.take(80) || a.contains(b.take(80)) || b.contains(a.take(80))
}

private val chaseTermsWords = Regex("\\b(offer|valid|expires?|purchases?|statement credits?|terms|limit|excluded?)\\b", RegexOption.IGNORE_CASE)
