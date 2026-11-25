package com.bendourthe.milestone.ui.auth

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@RunWith(AndroidJUnit4::class)
class ChaseFrameCaptureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val parent = "https://secure.chase.com/web/auth/dashboard"
    private val child = "https://chaseoffers.chase.com/fixture"
    private var lastIssue: CaptureIssue? = null

    private fun exercise(body: String, frameBody: String = "<div class='offerTileGridSectionContainer'>FRAME_CONTENT</div>", stale: Boolean = false, save: Boolean = false,
        check: (ChaseFrameCapture.Result, WebView) -> Unit) {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var view: WebView
            lateinit var capture: ChaseFrameCapture
            var generation = 0L
            val loaded = CountDownLatch(1)
            val completed = CountDownLatch(1)
            val directory = context.filesDir.resolve("captures")
            val before = directory.listFiles().orEmpty().filter { it.name.startsWith("synthetic-frame-save-") }.toSet()
            var result: ChaseFrameCapture.Result = ChaseFrameCapture.Result.Failed
            scenario.onActivity { activity ->
                view = WebView(activity)
                view.settings.javaScriptEnabled = true
                capture = ChaseFrameCapture(view) { generation }
                capture.install()
                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                        val html = when (request.url.toString()) { parent -> "<html><body>$body</body></html>"; child -> "<html><body>$frameBody</body></html>"; else -> "<html><body>OTHER_ORIGIN</body></html>" }
                        return WebResourceResponse("text/html", "utf-8", html.byteInputStream())
                    }
                    override fun onPageFinished(view: WebView, url: String) { if (url == parent) loaded.countDown() }
                }
                activity.setContentView(view)
                view.loadUrl(parent)
            }
            try {
                assertTrue("Synthetic parent and frame loaded", loaded.await(20, TimeUnit.SECONDS))
                scenario.onActivity {
                    if (save) capturePage(context, view, "synthetic-frame-save", capture) { success ->
                        val file = directory.listFiles().orEmpty().singleOrNull { it.name.startsWith("synthetic-frame-save-") && it !in before }
                        result = if (success && file != null) ChaseFrameCapture.Result.Snapshot(file.readText()) else ChaseFrameCapture.Result.Failed
                        completed.countDown()
                    } else capture.capture { result = it; lastIssue = capture.lastFailure; completed.countDown() }
                    if (stale) generation++
                }
                assertTrue("Capture completed", completed.await(10, TimeUnit.SECONDS))
                check(result, view)
            } finally {
                scenario.onActivity { capture.close(); view.destroy() }
                directory.listFiles().orEmpty().filter { it.name.startsWith("synthetic-frame-save-") && it !in before }.forEach { it.delete() }
            }
        }
    }

    @Test fun capturesOnlyTheAllowedFrameWithoutClicksOrFormSecrets() {
        val html = """<div class="offerTileGridSectionContainer">FRAME_CONTENT</div>
            <input type="password" value="PRIVATE_CANARY"><textarea>PRIVATE_CANARY</textarea>
            <span id="activity" data-clicks="0"></span>
            <button onclick="document.getElementById('activity').setAttribute('data-clicks','1')">Add</button>
            <script>window.addEventListener('message',function(){parent.postMessage('BANK_WINDOW_MESSAGE','https://secure.chase.com');});</script>"""
        val parentBody = """<p>OUTER_ONLY</p><script>window.bankEvents=0;window.addEventListener('message',function(e){if(e.data==='BANK_WINDOW_MESSAGE')window.bankEvents++;});</script><iframe src='$child'></iframe>"""
        exercise(parentBody, html) { result, view ->
            val snapshot = (result as? ChaseFrameCapture.Result.Snapshot)?.html
            assertNotNull("Allowed frame returned a snapshot", snapshot)
            assertTrue(snapshot!!.contains("FRAME_CONTENT"))
            assertFalse(snapshot.contains("OUTER_ONLY"))
            assertFalse(snapshot.contains("PRIVATE_CANARY"))
            assertFalse(snapshot.contains("onclick"))
            assertTrue(snapshot.contains("data-clicks=\"0\""))
            val checked = CountDownLatch(1)
            var mainHasNoBridge = false
            instrumentation.runOnMainSync { view.evaluateJavascript("typeof window.MileStoneCaptureFrame==='undefined' && window.bankEvents===0") { mainHasNoBridge = it == "true"; checked.countDown() } }
            assertTrue(checked.await(5, TimeUnit.SECONDS))
            assertTrue("Frame bridge is not injected into the parent", mainHasNoBridge)
        }
    }

    @Test fun actualSaveFlowWritesVerifiedFrameContextInsteadOfTheOuterPage() {
        exercise("<p>OUTER_ONLY</p><iframe src='$child'></iframe>", save = true) { result, _ ->
            val html = (result as? ChaseFrameCapture.Result.Snapshot)?.html
            assertNotNull(html)
            assertTrue(html!!.contains("FRAME_CONTENT"))
            assertTrue(html.contains("data-milestone-capture-origin=\"https://chaseoffers.chase.com\""))
            assertTrue(html.contains("data-milestone-capture-context=\"chase-offers-frame\""))
            assertFalse(html.contains("OUTER_ONLY"))
            assertFalse(html.contains("data-milestone-route-account-tag"))
            val receipt = Json.parseToJsonElement(context.filesDir.resolve(CaptureAttempt.FILE_NAME).readText()).jsonObject
            assertEquals("SAVED_FRAME", receipt["status"]!!.jsonPrimitive.content)
            assertFalse(receipt.containsKey("issue"))
        }
    }

    @Test fun absentAndOtherOriginFramesDoNotProduceAnOffersSnapshot() {
        for (body in listOf("<p>No frame</p>", "<iframe src='https://untrusted.invalid/fixture'></iframe>")) {
            exercise(body) { result, _ -> assertSame(ChaseFrameCapture.Result.Absent, result) }
        }
    }

    @Test fun ambiguousOrStaleFramesFailWithoutPartialResults() {
        exercise("<iframe src='$child'></iframe><iframe src='$child'></iframe>") { result, _ ->
            assertSame(ChaseFrameCapture.Result.Failed, result)
            assertEquals(CaptureIssue.AMBIGUOUS, lastIssue)
        }
        exercise("<iframe src='$child'></iframe>", stale = true) { result, _ ->
            assertSame(ChaseFrameCapture.Result.Failed, result)
            assertEquals(CaptureIssue.STALE, lastIssue)
        }
    }
}
