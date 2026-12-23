package com.bendourthe.milestone.ui.auth

import android.annotation.SuppressLint
import android.os.SystemClock
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Swipes in the sign-in browser on a real WebView (ADR-0012, D8): back, forward only after back, sliders, robot checks. */
@RunWith(AndroidJUnit4::class)
class SwipeNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(InstrumentationRegistry.getInstrumentation().context)).build()
    private lateinit var webView: WebView
    private var challenge by mutableStateOf(false)
    private var canBack by mutableStateOf(false)
    private var canForward by mutableStateOf(false)

    @SuppressLint("SetJavaScriptEnabled")
    private fun show() {
        rule.runOnUiThread {
            webView = WebView(rule.activity).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(request.url)
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                        canBack = view.canGoBack()
                        canForward = view.canGoForward()
                    }
                }
            }
        }
        rule.setContent {
            SwipeNavigation(webView, canBack, canForward, challenge, onBack = { webView.goBack() }, onForward = { webView.goForward() }) {
                AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize().testTag("page"))
            }
        }
        load("swipe-1.html")
        load("swipe-2.html")
        rule.runOnIdle { assertTrue("The first page is in the history", canBack) }
    }

    private fun load(page: String) {
        rule.runOnUiThread { webView.loadUrl("https://$HOST/assets/fixtures/$page") }
        awaitPage(page)
    }

    private fun js(script: String): String = runBlocking {
        val result = CompletableDeferred<String>()
        rule.runOnUiThread { webView.evaluateJavascript(script) { result.complete(it) } }
        withTimeout(5_000) { result.await() }
    }

    private fun awaitPage(page: String) = runBlocking {
        val started = SystemClock.elapsedRealtime()
        try { awaitLoaded(page) } finally { step("page $page", started) }
        rule.waitForIdle()
    }

    /** One line per step, so a CI failure shows which step was slow (MT-3). */
    private fun step(name: String, startedMs: Long) = Log.i(TAG, "$name took ${SystemClock.elapsedRealtime() - startedMs} ms")

    /**
     * Three times the slowest passing run: 6.662 s for the whole back-and-forward test in 8 saved CI runs of #61, #63 and
     * #65 (workflow runs 50755896594, 50927638065, 50983277555, 50996813772 and 51007456971).
     *
     * The address comes from the document itself: `webView.url` already names the requested page while the blank first
     * document still answers "complete", and a page requested before the first one loads replaces it in the history.
     */
    private suspend fun awaitLoaded(page: String) {
        withTimeout(20_000) {
            while (true) {
                if (js("document.readyState + ' ' + location.pathname") == "\"complete /assets/fixtures/$page\"") break
                delay(100)
            }
        }
    }

    private fun currentPage(): String { var url: String? = null; rule.runOnUiThread { url = webView.url }; return url.orEmpty().substringAfterLast('/') }

    /** A horizontal swipe across the middle of the page, away from the system gesture zones and the slider. */
    private fun swipe(right: Boolean, y: Float = 0.1f) {
        val started = SystemClock.elapsedRealtime()
        rule.onNodeWithTag("page").performTouchInput {
            val from = Offset(width * (if (right) 0.25f else 0.75f), height * y)
            swipe(from, Offset(from.x + (if (right) 1 else -1) * width * 0.5f, from.y), durationMillis = 400)
        }
        rule.waitForIdle()
        step(if (right) "swipe right" else "swipe left", started)
        Thread.sleep(1_000)
    }

    @Test
    fun aRightSwipeMovesBackAndALeftSwipeMovesForwardOnlyAfterBack() {
        show()
        swipe(right = false)
        assertEquals("No history ahead: a left swipe stays", "swipe-2.html", currentPage())
        swipe(right = true)
        awaitPage("swipe-1.html")
        swipe(right = false)
        awaitPage("swipe-2.html")
    }

    @Test
    fun aSwipeOnTheSliderMovesTheSliderNotThePage() {
        show()
        val before = js("document.getElementById('slider').value")
        val rect = js("(function(){var r=document.getElementById('slider').getBoundingClientRect();return (r.top+r.height/2)/window.innerHeight})()")
        swipe(right = true, y = rect.toFloat())
        assertEquals("swipe-2.html", currentPage())
        assertNotEquals(before, js("document.getElementById('slider').value"))
    }

    @Test
    fun swipesDoNothingWhileARobotCheckIsShown() {
        show()
        challenge = true
        rule.waitForIdle()
        swipe(right = true)
        assertEquals("swipe-2.html", currentPage())
    }

    private companion object {
        const val HOST = "appassets.androidplatform.net"
        const val TAG = "SwipeNavigationTest"
    }
}
