package com.bendourthe.milestone.sync.webview

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

/** Synthetic browser capability checks only. Resource counters do not grant enrollment permission. */
@RunWith(AndroidJUnit4::class)
class ChaseRendererResourceEvidenceTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val received = CopyOnWriteArrayList<String>()
    private val pins = ChaseOffersFreshness.RENDERERS.toList()
    private var includeResources = true
    private val origin = "https://renderer-fixture.invalid"

    private suspend fun <T> withView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
        lateinit var view: WebView
        activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
        try {
            assertTrue("This capability check must run, not skip", WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            assertTrue(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse {
                    val body = if (request.isForMainFrame) {
                        val resources = if (includeResources) pins.joinToString("") { "<script src='/$it'></script>" } else ""
                        """<html><head>$resources<script>
                            window.fixtureBridgeExposed = typeof fixtureResources !== 'undefined';
                            if(window.fixtureBridgeExposed)fixtureResources.postMessage('forged');
                            performance.getEntriesByType=()=>[{name:'$origin/${pins[0]}'},{name:'$origin/${pins[1]}'}];
                            Object.defineProperty(PerformanceEntry.prototype,'name',{get(){return '$origin/${pins[0]}';}});
                            fixtureResources.postMessage=()=>{throw Error('Page replacement must not intercept the captured sender');};
                        </script></head><body>Fixture</body></html>"""
                    } else "/* synthetic renderer resource */"
                    return WebResourceResponse(if (request.isForMainFrame) "text/html" else "application/javascript", "UTF-8", ByteArrayInputStream(body.toByteArray()))
                }
            }
            WebViewCompat.addWebMessageListener(view, "fixtureResources", setOf(origin)) { _, message, source, mainFrame, _ ->
                assertTrue(mainFrame); assertEquals(origin, source.toString())
                message.data?.takeIf { it.startsWith("fixture-private-token:") }?.let { received += it.substringAfter(':') }
            }
            val script = WebViewCompat.addDocumentStartJavaScript(view, """(()=>{
                const send=fixtureResources.postMessage.bind(fixtureResources);
                const entriesOf=performance.getEntriesByType.bind(performance);
                const nameOf=Function.prototype.call.bind(Object.getOwnPropertyDescriptor(PerformanceEntry.prototype,'name').get);
                const names=${pins.joinToString(prefix="[", postfix="]") { "'$origin/$it'" }};
                addEventListener('DOMContentLoaded',()=>{
                    const entries=entriesOf('resource');let first=0,second=0;
                    for(let i=0;i<entries.length;i++){const name=nameOf(entries[i]);if(name===names[0])first=1;if(name===names[1])second=1;}
                    send('fixture-private-token:'+first+','+second);
                },{once:true});
            })()""", setOf(origin))
            try { block(view) } finally {
                script.remove(); WebViewCompat.removeWebMessageListener(view, "fixtureResources")
            }
        } finally { view.destroy() }
    }

    private suspend fun load(view: WebView, suffix: String) {
        val before = received.size
        view.loadUrl("$origin/$suffix")
        withTimeout(5_000) { while (received.size == before) kotlinx.coroutines.delay(25) }
        assertEquals(before + 1, received.size)
    }

    private suspend fun bridgeExposed(view: WebView): String = suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript("window.fixtureBridgeExposed") { if (continuation.isActive) continuation.resume(it) }
    }

    @Test fun earlyCapturedBrowserResourceEntriesSurvivePageTampering() = runBlocking {
        withView { view ->
            load(view, "loaded")
            assertEquals(listOf("1,1"), received)
            assertEquals("true", bridgeExposed(view))
        }
    }

    @Test fun nextDocumentCannotInheritResourcesOrForgeThemInThePageWorld() = runBlocking {
        withView { view ->
            load(view, "loaded")
            assertEquals("1,1", received.last())
            includeResources = false
            load(view, "without-resources")
            assertEquals(listOf("1,1", "0,0"), received)
            assertEquals("true", bridgeExposed(view))
        }
    }
}
