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
     * Debug only (owner decision 2026-12-19: open offers in the background to read their terms). Seventh probe, after
     * phone 2026-12-20 15:20: the details call `.../digital-customer-targeted-offers/v#/customer-offers` returns no text
     * of 100+ characters and no terms-named field, so an offer without list terms may have no terms of its own. Opens
     * two such offers in turn and reports for each `second,found|sameBlock|merchantInView|merchantInBlock|lengthBucket`
     * for the leaf of 200+ characters naming terms: a block that is the same for both and names neither merchant is a
     * shared disclaimer. The block's fingerprint stays in the page; no text is logged.
     */
    suspend fun detailsProbe(page: ChaseOffersPageReader.Page, first: Pair<String, String>, second: Pair<String, String>?): String? {
        if (!current(page)) return null
        val opened = openDetails(first.first) ?: return null
        if (opened != "ok") return opened
        val one = awaitBlock(first.second, first = true)
        val two = if (second == null) "no-second" else {
            evaluate("(function(){history.back();return 'ok';})()")
            var again: String? = null
            for (attempt in 1..6) {
                delay(1_000)
                again = openDetails(second.first)
                if (again == "ok") break
            }
            if (again != "ok") "back-${again ?: "unreadable"}" else awaitBlock(second.second, first = false)
        }
        return "ok|$one|second|$two"
    }

    private suspend fun awaitBlock(merchant: String, first: Boolean): String {
        val name = org.json.JSONObject.quote(merchant.replace(Regex("\\s+"), " ").trim().lowercase().take(40))
        val script = """(function(){var merchant=$name;var first=$first;var all=[];(function walk(r){Array.from(r.querySelectorAll('*')).forEach(function(e){
              if(all.length<8000)all.push(e);if(e.shadowRoot)walk(e.shadowRoot);});})(document);
            function n(s){return (s||'').replace(/\s+/g,' ').trim().toLowerCase();}
            var named=merchant!==''&&all.some(function(e){return e.children.length===0&&n(e.textContent).indexOf(merchant)>=0;})?1:0;
            var block=all.filter(function(e){return e.children.length===0&&/terms/i.test(e.textContent||'')&&(e.textContent||'').trim().length>=200;})[0];
            if(!block)return '0|-|'+named+'|0|0';
            var t=n(block.textContent),h=0;for(var i=0;i<t.length;i++)h=(h*31+t.charCodeAt(i))|0;
            var same;if(first){window.__msHash=h;same='first';}else same=window.__msHash===undefined?'-':window.__msHash===h?'same':'different';
            var L=t.length;return '1|'+same+'|'+named+'|'+(merchant!==''&&t.indexOf(merchant)>=0?1:0)+'|'+(L<1000?2:L<5000?3:4);})()""".trimIndent()
        val shape = Regex("\"[01]\\|(first|same|different|-)\\|[01]\\|[01]\\|[0-4]\"")
        var last = "unreadable"
        for (second in 1..6) {
            delay(1_000)
            val result = evaluate(script)?.takeIf { shape.matches(it) }?.trim('"') ?: continue
            last = "$second,$result"
            if (result.startsWith("1|")) break
        }
        return last
    }

    /**
     * Taps one already-added offer's tile: `ok`, `none` (no single tile) or `add` (the tile can add an offer). Before
     * the tap it wraps fetch and XHR in the page, so calls naming offer made after the tap are kept for [detailsProbe].
     */
    private suspend fun openDetails(rawId: String): String? {
        val id = org.json.JSONObject.quote(rawId)
        val script = """(function(){if(!window.__msCapHooked){window.__msCapHooked=true;window.__msCap=[];window.__msArm=false;
            var rec=function(c){if(window.__msArm&&/offer/i.test(c.url)&&window.__msCap.length<6)window.__msCap.push(c);};
            var f=window.fetch;if(f)window.fetch=function(i,o){var c={url:String(typeof i==='string'?i:i&&i.url||''),
              method:String(o&&o.method||i&&i.method||'GET'),body:!!(o&&o.body),bodyText:o&&typeof o.body==='string'?o.body:'',headers:[]};
              try{var h=o&&o.headers;if(h){if(Array.isArray(h))h.forEach(function(p){c.headers.push(String(p[0]));});
                else if(typeof h.forEach==='function')h.forEach(function(v,k){c.headers.push(String(k));});
                else Object.keys(h).forEach(function(k){c.headers.push(k);});
                c.headerText=JSON.stringify(Array.isArray(h)?h:typeof h.forEach==='function'?Array.from(h.entries?h.entries():[]):h);}}catch(e){}
              var p=f.apply(this,arguments);p.then(function(r){c.status=r.status;return r.clone().text();})
                .then(function(t){c.text=t;rec(c);},function(){rec(c);});return p;};
            var op=XMLHttpRequest.prototype.open,sh=XMLHttpRequest.prototype.setRequestHeader,se=XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open=function(m,u){this.__ms={url:String(u),method:String(m),headers:[],body:false,bodyText:''};return op.apply(this,arguments);};
            XMLHttpRequest.prototype.setRequestHeader=function(k,v){if(this.__ms){this.__ms.headers.push(String(k));this.__ms.headerText=(this.__ms.headerText||'')+String(v);}return sh.apply(this,arguments);};
            XMLHttpRequest.prototype.send=function(b){var x=this,c=x.__ms;if(c){c.body=b!=null;c.bodyText=typeof b==='string'?b:'';
              x.addEventListener('loadend',function(){c.status=x.status;try{c.text=(x.responseType===''||x.responseType==='text')?x.responseText:'';}catch(e){c.text='';}rec(c);});}
              return se.apply(this,arguments);};}
            var id=$id;var grids=document.querySelectorAll('.offerTileGridSectionContainer');
            var tile=grids.length===1?Array.from(grids[0].querySelectorAll('[data-testid="commerce-tile"]')).filter(function(t){return t.getAttribute('id')===id;}):[];
            if(tile.length!==1)return 'none';tile=tile[0];
            if(tile.querySelectorAll('[data-testid="commerce-tile-button"]').length>0)return 'add';
            window.__msCap=[];window.__msArm=true;tile.click();return 'ok';})()""".trimIndent()
        return evaluate(script)?.takeIf { Regex("\"(ok|none|add)\"").matches(it) }?.trim('"')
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
