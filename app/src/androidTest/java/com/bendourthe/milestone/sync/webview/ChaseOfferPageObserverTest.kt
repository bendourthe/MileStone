package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ChaseOfferPageObserverTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private lateinit var view: WebView
    private val url = "https://secure.chase.com/web/auth/dashboard?accountId=fixture-account-alpha"
    private val body = """<div class="offerTileGridSectionContainer"><a data-testid="commerce-tile" onclick="window.enrolled++">Offer</a></div>
        <ul role="listbox"><li role="option" aria-selected="true"><img alt="Fixture card"></li></ul>"""

    private fun load(content: String = body, page: String = url) {
        val loaded = CountDownLatch(1)
        activity.scenario.onActivity { host ->
            view = WebView(host)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(webView: WebView, url: String) { loaded.countDown() }
            }
            host.setContentView(view)
            view.loadDataWithBaseURL(page, "<html><body>$content<script>window.enrolled=0</script></body></html>", "text/html", "UTF-8", page)
        }
        assertTrue("Fixture loaded", loaded.await(30, TimeUnit.SECONDS))
    }

    private fun read(generation: () -> Long = { 1L }) = runBlocking {
        withContext(Dispatchers.Main) { ChaseOfferPageObserver(view).read(generation) }
    }

    @After fun close() {
        if (::view.isInitialized) InstrumentationRegistry.getInstrumentation().runOnMainSync { view.destroy() }
    }

    @Test fun readsNativeAccountAndSelectedDisplayWithoutClickingAnyOffer() {
        load()
        activity.scenario.onActivity {
            assertNotNull("Native fixture route has an account", com.bendourthe.milestone.sync.extract.ChaseOfferAccount.fromPage(view.url))
        }
        val scriptChecked = CountDownLatch(1)
        val nonce = "a".repeat(32)
        activity.scenario.onActivity {
            val script = view.context.assets.open("chase-offers-observe.js").bufferedReader().use { it.readText() }
            view.evaluateJavascript(script.replace("__MILESTONE_NONCE__", "\"$nonce\"")) { raw ->
                val decoded = runCatching { kotlinx.serialization.json.Json.decodeFromString<String>(raw) }.getOrNull()
                assertNotNull("DOM script returned a string", decoded)
                assertNotNull("Native parser accepts DOM result", decoded?.let { com.bendourthe.milestone.sync.extract.ChaseOfferObservation.decode(it, nonce) })
                scriptChecked.countDown()
            }
        }
        assertTrue("DOM callback arrived", scriptChecked.await(30, TimeUnit.SECONDS))
        val result = read()
        assertNotNull(result)
        assertEquals("Fixture card", result?.context?.label)
        val checked = CountDownLatch(1)
        activity.scenario.onActivity { view.evaluateJavascript("window.enrolled") { assertEquals("0", it); checked.countDown() } }
        assertTrue(checked.await(5, TimeUnit.SECONDS))
    }

    @Test fun rejectsOtherOriginsMissingGridAndAmbiguousGrids() {
        load(page = "https://example.com/web/auth/dashboard?accountId=fixture-account-alpha")
        assertNull(read())
        activity.scenario.onActivity { view.destroy() }
        load(content = "<p>Other page</p>")
        assertNull(read())
        activity.scenario.onActivity { view.destroy() }
        load(content = body + "<div class=offerTileGridSectionContainer></div>")
        assertNull(read())
    }

    @Test fun ambiguousSelectionKeepsContextMissingAndNavigationInvalidatesRead() {
        load(content = body + "<li role=option aria-selected=true><img alt='Other fixture card'></li>")
        assertNotNull(read())
        assertNull(read()?.context?.label)
        var generation = 0L
        assertNull(read { ++generation })
    }

    @Test fun readsOpenShadowRootWithoutReadingUnrelatedAccountText() {
        load(content = """<div id="root"></div><script>document.getElementById('root').attachShadow({mode:'open'}).innerHTML='<div class="offerTileGridSectionContainer"></div>';</script><p>Unrelated account text</p>""")
        assertNotNull(read())
        assertNull(read()?.context?.label)
    }

    @Test fun emptyImageAltUsesOnlyDedicatedNameSlotAndRejectsMoney() {
        load(content = """<div class=offerTileGridSectionContainer></div><ul><li role=option aria-selected=true><div data-testid=user-account-option-1-media-asset><img alt=""></div><div>Fixture card (...1008)</div></li></ul><p>Unrelated account text</p>""")
        assertEquals("Fixture card (...1008)", read()?.context?.label)
        activity.scenario.onActivity { view.destroy() }
        load(content = """<div class=offerTileGridSectionContainer></div><li role=option aria-selected=true><div data-testid=user-account-option-1-media-asset></div><div>Balance $12</div></li>""")
        assertNull(read()?.context?.label)
    }
}
