package com.bendourthe.milestone.sync

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.sync.extract.BenefitTermsReader
import com.bendourthe.milestone.sync.extract.BridgeMessage
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real `extract.js` benefit terms mode (v0.10.0 Phase 5) on a synthetic Amex-shaped terms page that holds an
 * Enroll button, an Activate expander and a menu expander. The read must report each benefit's terms, strip footnote
 * markers from titles, and click nothing.
 */
@RunWith(AndroidJUnit4::class)
class BenefitTermsFixtureTest {
    private val testAssets = InstrumentationRegistry.getInstrumentation().context
    private val appAssets = InstrumentationRegistry.getInstrumentation().targetContext
    private val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(testAssets)).build()
    private val scenario = ActivityScenario.launch(ComponentActivity::class.java)
    private val messages = Channel<Pair<String, String?>>(Channel.UNLIMITED)
    private lateinit var webView: WebView

    private val spec = BenefitsSpec(
        entryUrl = "https://$HOST/assets/fixtures/benefit-terms.html",
        host = HOST,
        paths = setOf("/assets/fixtures"),
        selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf("termsPath" to "/assets/fixtures/benefit-terms"),
    )

    @After
    fun tearDown() {
        scenario.onActivity { webView.destroy() }
        scenario.close()
    }

    private fun load() {
        val script = appAssets.assets.open("extract.js").bufferedReader().use { it.readText() }
        val config = BridgeProtocol.benefitTermsConfig(spec, NONCE, timeoutMs = 15_000)
        scenario.onActivity { activity ->
            webView = WebView(activity).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        loader.shouldInterceptRequest(request.url)
                }
            }
            val origins = setOf("https://$HOST")
            WebViewCompat.addWebMessageListener(webView, BridgeProtocol.JS_OBJECT_NAME, origins) { view, message, _, isMainFrame, reply ->
                val data = message.data ?: return@addWebMessageListener
                if (!isMainFrame) return@addWebMessageListener
                if (data == """{"type":"ready"}""") reply.postMessage(config) else messages.trySend(data to view.url)
            }
            WebViewCompat.addDocumentStartJavaScript(webView, script, origins)
            activity.setContentView(webView)
            webView.loadUrl(spec.entryUrl)
        }
    }

    private suspend fun next(): BridgeMessage {
        val (data, url) = withTimeout(30_000) { messages.receive() }
        return BridgeProtocol.parse(data, NONCE, pageUrl = url, benefits = spec) ?: error("rejected message")
    }

    private suspend fun attribute(name: String): String {
        val result = CompletableDeferred<String>()
        scenario.onActivity { webView.evaluateJavascript("document.body.getAttribute('$name')") { result.complete(it) } }
        return withTimeout(5_000) { result.await() }
    }

    @Test
    fun readsEachBenefitsTermsAndClicksNothing() = runBlocking {
        load()
        val read = mutableListOf<BridgeMessage.BenefitTerms>()
        while (true) {
            when (val message = next()) {
                is BridgeMessage.BenefitTerms -> read += message
                is BridgeMessage.TermsDone -> { assertEquals(2, message.headings); break }
                else -> error("unexpected message")
            }
        }
        assertEquals("Footnote markers are not part of a title", listOf("Hotel Credit", "Airline Fee Credit"), read.map { it.title })
        assertTrue(read[0].terms.contains("Earn up to \$200 back each year"))
        assertTrue(read[0].terms.contains("- Enrollment is not required."))
        assertFalse("Button labels are not terms text", read[1].terms.contains("Enroll"))
        assertTrue(read[1].terms.contains("Incidental fees only."))

        val stored = BenefitTermsReader.keyed(read.map { it.title to it.terms }, "71008")
        assertEquals(setOf("hotel", "airline fee"), stored.keys)
        assertFalse("Stored terms never hold the card's last digits", stored.values.any { it.contains("71008") })

        delay(2_000)
        assertEquals("The Enroll button was never clicked", "null", attribute("data-enrolled"))
        assertEquals("The Activate expander was never clicked", "null", attribute("data-activated"))
        assertEquals("No other expander was clicked", "null", attribute("data-menu"))
    }

    private companion object {
        const val HOST = "appassets.androidplatform.net"
        const val NONCE = "terms-fixture"
    }
}
