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
     * Debug only (owner decision 2026-12-19: open offers in the background to read their terms). Opens the details of
     * one already-added offer, which cannot add anything, and reports counts and field names only, never text:
     * `tile,clickables,clicked|dialogs,urlChanged,termsHeadings,textBucket,matches|names`. Ends the page's use for reads.
     */
    suspend fun detailsProbe(page: ChaseOffersPageReader.Page, rawId: String): String? {
        if (!current(page)) return null
        val id = org.json.JSONObject.quote(rawId)
        val click = """(function(){var id=$id;var grids=document.querySelectorAll('.offerTileGridSectionContainer');
            var tile=grids.length===1?Array.from(grids[0].querySelectorAll('[data-testid="commerce-tile"]')).filter(function(t){return t.getAttribute('id')===id;}):[];
            if(tile.length!==1)return '0,0,none';tile=tile[0];
            if(tile.querySelectorAll('[data-testid="commerce-tile-button"]').length>0)return '1,0,add';
            var own=Array.from(tile.querySelectorAll('a,button,[role="button"],[role="link"]')).filter(function(e){return !e.closest('[data-testid="commerce-tile-icon"]');});
            window.__msBefore=location.href;window.__msRequests=performance.getEntriesByType('resource').length;
            if(own.length===1){own[0].click();return '1,1,child';}tile.click();return '1,'+Math.min(own.length,99)+',tile';})()""".trimIndent()
        val clicked = evaluate(click)?.takeIf { Regex("\"[01],[0-9]{1,2},(none|add|child|tile)\"").matches(it) } ?: return null
        if (!clicked.endsWith("child\"") && !clicked.endsWith("tile\"")) return clicked.trim('"') + "|-|-"
        // Second probe (phone 2026-12-19 20:28: the tap changed the URL and showed no dialog, no terms heading and no
        // offer data after 4 s): wait up to 12 s, look inside shadow roots and for terms data in any shape.
        // Result: `change,second|shadowRoots,termsTexts,termsObjects,textBucket,requests,detailRequests|names`.
        val inspect = """(function(){var before=window.__msBefore;
            var change=before===undefined?'reload':location.href===before?'same':location.href.split('#')[0]===before.split('#')[0]?'hash':'path';
            var elements=[],roots=0;(function walk(r){Array.from(r.querySelectorAll('*')).forEach(function(e){if(elements.length<8000)elements.push(e);
              if(e.shadowRoot){roots++;walk(e.shadowRoot);}});})(document);
            var texts=0,length=(document.body&&document.body.innerText||'').length,names={},objects=0,seen=new WeakSet(),nodes=0;
            elements.forEach(function(e){if(/^(H[1-6]|BUTTON|A|SUMMARY|SPAN|P|DIV)$/.test(e.tagName)&&e.children.length===0&&/terms/i.test(e.textContent||''))texts++;});
            function look(v,d){if(!v||typeof v!=='object'||d>8||seen.has(v)||++nodes>40000)return;seen.add(v);
              var t=Object.prototype.hasOwnProperty.call(v,'termsAndConditionsText')?v.termsAndConditionsText:null;
              if(typeof t==='string'&&t.trim()!==''){objects++;Object.keys(v).slice(0,80).forEach(function(k){var x=v[k];
                if(typeof x==='string'&&x.trim()!==''&&/^[A-Za-z_]{1,40}$/.test(k))names[k]=1;});}
              var items=Array.isArray(v)?v.slice(0,300):Object.keys(v).slice(0,80).filter(function(k){return k!=='_owner'&&k!=='return'&&k!=='child'&&k!=='sibling'&&k!=='stateNode';}).map(function(k){return v[k];});
              items.forEach(function(x){look(x,d+1);});}
            elements.slice(0,6000).forEach(function(e){Object.getOwnPropertyNames(e).filter(function(k){return /^__react(Fiber|Props)\$/.test(k);}).forEach(function(k){var f=e[k];
              look(k.indexOf('Props')>0?f:f&&f.memoizedProps,0);if(k.indexOf('Fiber')>0&&f&&f.memoizedState)look(f.memoizedState,0);});});
            var entries=performance.getEntriesByType('resource').slice(window.__msRequests||0).filter(function(r){return r.initiatorType==='fetch'||r.initiatorType==='xmlhttprequest';});
            var detail=entries.filter(function(r){return /detail/i.test(r.name);}).length;
            var bucket=length===0?0:length<500?1:length<2000?2:length<8000?3:4;
            return change+'|'+[Math.min(roots,999),Math.min(texts,99),Math.min(objects,999),bucket,Math.min(entries.length,99),Math.min(detail,99)].join(',')+'|'+Object.keys(names).sort().slice(0,40).join(',');})()""".trimIndent()
        val shape = Regex("\"(reload|same|hash|path)\\|[0-9]{1,3},[0-9]{1,2},[0-9]{1,3},[0-4],[0-9]{1,2},[0-9]{1,2}\\|([A-Za-z_]{1,40}(,[A-Za-z_]{1,40}){0,39})?\"")
        var found: String? = null
        for (second in 1..12) {
            delay(1_000)
            val result = evaluate(inspect)?.takeIf { shape.matches(it) }?.trim('"') ?: continue
            val counts = result.split('|')[1].split(',')
            found = result.replaceFirst("|", ",$second|")
            if (counts[1] != "0" || counts[2] != "0") break
        }
        val base = clicked.trim('"') + "|" + (found ?: "unreadable|-")
        if (found == null || found.split('|')[1].split(',')[1] == "0") return base
        return base + "|" + (termsControlProbe() ?: "unreadable")
    }

    /**
     * Third probe (phone 2026-12-20 10:12: the tap moved to a hash route and one leaf naming terms appeared within
     * 1 s, with no request and no terms data). Describes up to 3 such leaves as `kind:expanded:lengthBucket`, taps the
     * first control among them (never a link to another site), then polls 5 s:
     * `hits|clicked-or-none|second,longAfter,longBefore,textDelta,requests`. Counts and buckets only, never text.
     */
    private suspend fun termsControlProbe(): String? {
        val walk = """var all=[];(function walk(r){Array.from(r.querySelectorAll('*')).forEach(function(e){if(all.length<8000)all.push(e);
            if(e.shadowRoot)walk(e.shadowRoot);});})(document);
            var long=all.filter(function(e){return e.children.length<=2&&(e.innerText||'').trim().length>=200;}).length;"""
        val describe = """(function(){$walk
            var hits=all.filter(function(e){return e.children.length===0&&/terms/i.test(e.textContent||'');}).slice(0,3);
            function bucket(n){return n===0?0:n<40?1:n<200?2:n<1000?3:4;}
            var target=null;
            var out=hits.map(function(e){var c=e.closest('button,a,summary,[role="button"],[role="link"],[aria-expanded]');
              var external=c&&c.tagName==='A'&&c.href&&c.href.indexOf(location.origin)!==0&&c.getAttribute('href').charAt(0)!=='#';
              var kind=!c?(/^H[1-6]$/.test(e.tagName)?'heading':'text'):external?'extlink':c.tagName==='A'?'link':c.tagName==='SUMMARY'?'summary':'button';
              var x=c&&c.getAttribute('aria-expanded');var expanded=x==='true'?'true':x==='false'?'false':'none';
              if(!target&&c&&!external)target=c;
              return kind+':'+expanded+':'+bucket((e.textContent||'').trim().length);});
            window.__msLong=long;window.__msLen=(document.body&&document.body.innerText||'').length;
            window.__msReq2=performance.getEntriesByType('resource').length;
            if(target){target.click();return out.join(';')+'|clicked';}return out.join(';')+'|none';})()""".trimIndent()
        val hits = evaluate(describe)?.takeIf {
            Regex("\"((extlink|link|summary|button|heading|text):(true|false|none):[0-4](;(extlink|link|summary|button|heading|text):(true|false|none):[0-4]){0,2})?\\|(clicked|none)\"").matches(it)
        }?.trim('"') ?: return null
        if (hits.endsWith("|none")) return "$hits|-"
        val after = """(function(){$walk
            var d=(document.body&&document.body.innerText||'').length-(window.__msLen||0);
            var delta=d<=0?0:d<200?1:d<1000?2:d<5000?3:4;
            var requests=performance.getEntriesByType('resource').slice(window.__msReq2||0).filter(function(r){return r.initiatorType==='fetch'||r.initiatorType==='xmlhttprequest';}).length;
            return [Math.min(long,99),Math.min(window.__msLong||0,99),delta,Math.min(requests,99)].join(',');})()""".trimIndent()
        var last: String? = null
        for (second in 1..5) {
            delay(1_000)
            val counts = evaluate(after)?.takeIf { Regex("\"[0-9]{1,2},[0-9]{1,2},[0-4],[0-9]{1,2}\"").matches(it) }?.trim('"') ?: continue
            last = "$second,$counts"
            if (counts.split(',')[2] != "0") break
        }
        return "$hits|" + (last ?: "unreadable")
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
