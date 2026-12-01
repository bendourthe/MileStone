package com.bendourthe.milestone.ui.auth

import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CaptureSnapshotFixtureTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val prefix = "synthetic-snapshot-test"
    private fun saved(programId: String) = context.filesDir.resolve("captures").listFiles().orEmpty().filter { it.name.startsWith("$programId-") }

    private fun exercise(html: String, expected: Boolean, baseUrl: String = "https://snapshot.invalid/", programId: String = prefix, verify: (String, WebView) -> Unit) {
        val before = saved(programId).toSet()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var view: WebView
            val loaded = CountDownLatch(1)
            val captured = CountDownLatch(1)
            var success = !expected
            scenario.onActivity { activity ->
                view = WebView(activity)
                view.settings.javaScriptEnabled = true
                view.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                        WebResourceResponse("text/html", "utf-8", (if (request.url.toString() == baseUrl) html else "").byteInputStream())
                    override fun onPageFinished(view: WebView, url: String) { if (url == baseUrl) loaded.countDown() }
                }
                activity.setContentView(view)
                view.loadUrl(baseUrl)
            }
            try {
                assertTrue("Synthetic snapshot page loaded", loaded.await(20, TimeUnit.SECONDS))
                scenario.onActivity { capturePage(context, view, programId) { success = it; captured.countDown() } }
                assertTrue("Snapshot callback completed", captured.await(20, TimeUnit.SECONDS))
                assertEquals(expected, success)
                val files = saved(programId).filter { it !in before }
                assertEquals(if (expected) 1 else 0, files.size)
                verify(files.singleOrNull()?.readText().orEmpty(), view)
            } finally {
                scenario.onActivity { view.destroy() }
                saved(programId).filter { it !in before }.forEach { it.delete() }
            }
        }
    }

    @Test fun savesOnlyBoundedPublicScriptReferencesWithoutQuerySecretsOrFetches() {
        val html = """<html><body><script>
            var urls=[
              {name:'https://secure.chase.com/assets/offers.js',initiatorType:'script'},
              {name:'https://secure.chase.com/assets/offers.js',initiatorType:'script'},
              {name:'https://static.chasecdn.com/assets/runtime.js',initiatorType:'script'},
              {name:'https://secure.chase.com/assets/private.js?code=PRIVATE_CANARY',initiatorType:'script'},
              {name:'https://secure.chase.com/assets/private.js#PRIVATE_CANARY',initiatorType:'script'},
              {name:'https://PRIVATE_CANARY@secure.chase.com/assets/private.js',initiatorType:'script'},
              {name:'https://secure.chase.com:444/assets/private.js',initiatorType:'script'},
              {name:'https://untrusted.invalid/PRIVATE_CANARY.js',initiatorType:'script'},
              {name:'https://secure.chase.com/assets/PRIVATE_CANARY.js',initiatorType:'img'},
              {name:'http://secure.chase.com/PRIVATE_CANARY.js',initiatorType:'script'}
            ];
            Object.defineProperty(performance,'getEntriesByType',{value:function(){return urls;}});
            </script></body></html>"""
        exercise(html, true, "https://secure.chase.com/web/auth/dashboard", "chase") { snapshot, _ ->
            assertTrue(snapshot.contains("data-milestone-public-script-src=\"https://secure.chase.com/assets/offers.js\""))
            assertTrue(snapshot.contains("data-milestone-public-script-src=\"https://static.chasecdn.com/assets/runtime.js\""))
            assertTrue(snapshot.contains("data-milestone-public-script-count=\"2\""))
            assertFalse(snapshot.contains("PRIVATE_CANARY"))
            assertFalse(snapshot.contains("untrusted.invalid"))
        }
    }

    @Test fun publicScriptReferencesHaveAnExplicitLimitAndStayChaseOnly() {
        val html = """<html><body><script>
            Object.defineProperty(performance,'getEntriesByType',{value:function(){
              return Array.from({length:600},function(_,i){return {name:'https://secure.chase.com/assets/chunk-'+i+'.js',initiatorType:'script'};});
            }});</script></body></html>"""
        exercise(html, true, "https://secure.chase.com/web/auth/dashboard", "chase") { snapshot, _ ->
            assertTrue(snapshot.contains("data-milestone-public-script-count=\"32\""))
            assertTrue(snapshot.contains("data-milestone-public-script-limited=\"true\""))
            assertEquals(32, Regex("data-milestone-public-script-src=").findAll(snapshot).count())
        }
        exercise(html, true) { snapshot, _ ->
            assertFalse(snapshot.contains("data-milestone-public-script"))
        }
    }

    @Test fun savesLiveShadowSelectionWithoutSecretsClicksOrPageChanges() {
        val canary = "CAPTURE_SECRET_SHOULD_NOT_SAVE"
        val html = """<html><body><input id="secret" type="password" value="$canary">
            <textarea>$canary</textarea><button onclick="window.clicks++;">Unadded offer</button>
            <div id="shadow"></div><select><option>First</option><option id="second">Second</option></select>
            <script>window.clicks=0; window.secret='$canary';
            var root=document.getElementById('shadow').attachShadow({mode:'open'});
            root.innerHTML='<input id="synthetic-card" type="radio" value="$canary">';
            root.querySelector('input').checked=true; document.getElementById('second').selected=true;</script>
            </body></html>""".trimIndent()
        exercise(html, true) { snapshot, view ->
            assertTrue(snapshot.contains("data-milestone-shadow-root=\"open\""))
            assertTrue(Regex("<input[^>]*id=\"synthetic-card\"[^>]*checked").containsMatchIn(snapshot))
            assertTrue(Regex("<option[^>]*id=\"second\"[^>]*selected").containsMatchIn(snapshot))
            assertFalse(snapshot.contains(canary))
            assertFalse(snapshot.contains("onclick"))
            assertFalse(snapshot.contains("<script"))
            val checked = CountDownLatch(1)
            var unchanged = false
            instrumentation.runOnMainSync {
                view.evaluateJavascript("window.clicks===0 && document.getElementById('secret').value.length>0 && document.getElementById('shadow').shadowRoot.querySelector('input').checked") {
                    unchanged = it == "true"; checked.countDown()
                }
            }
            assertTrue("Original page checked", checked.await(10, TimeUnit.SECONDS))
            assertTrue("Snapshot did not alter the page or activate an offer", unchanged)
        }
    }

    @Test fun oversizedTreeDoesNotSavePartialEvidence() {
        exercise("""<html><body><script>var f=document.createDocumentFragment();
            for(var i=0;i<50001;i++) f.appendChild(document.createElement('div'));
            document.body.appendChild(f);</script></body></html>""".trimIndent(), false) { _, _ -> }
    }

    @Test fun savesOnlyNativeRouteFieldCountsAndRejectsPageSpoofing() {
        val rawIdentifier = "syntheticAccountABC"
        val code = "SYNTHETIC_CODE_CANARY"
        val html = """<html data-milestone-route-account-fields="forged" data-milestone-route-account-count="999"><body>Fixture</body></html>"""
        exercise(html, true, "https://secure.chase.com/web/auth/dashboard?accountId=$rawIdentifier&code=$code", "chase") { snapshot, _ ->
            assertTrue(snapshot.contains("data-milestone-route-account-fields=\"accountid\""))
            assertTrue(snapshot.contains("data-milestone-route-account-count=\"1\""))
            assertTrue(Regex("data-milestone-route-account-tag=\"[a-f0-9]{64}\"").containsMatchIn(snapshot))
            assertFalse(snapshot.contains(rawIdentifier))
            assertFalse(snapshot.contains(code))
            assertFalse(snapshot.contains("forged"))
            assertFalse(snapshot.contains("data-milestone-route-account-count=\"999\""))
        }
    }

    @Test fun savedTagsMatchAnAccountReturnAndSeparateAnotherAccount() {
        val tags = mutableListOf<String>()
        val sessions = mutableListOf<String>()
        for (account in listOf("syntheticAccountABC", "syntheticAccountXYZ", "syntheticAccountABC")) {
            exercise("<html><body>Synthetic account</body></html>", true,
                "https://secure.chase.com/web/auth/dashboard?accountId=$account", "chase") { snapshot, _ ->
                tags += requireNotNull(Regex("data-milestone-route-account-tag=\"([a-f0-9]{64})\"").find(snapshot)).groupValues[1]
                sessions += requireNotNull(Regex("data-milestone-route-session=\"([a-f0-9]{32})\"").find(snapshot)).groupValues[1]
                assertFalse(snapshot.contains(account))
            }
        }
        assertEquals(tags[0], tags[2])
        assertNotEquals(tags[0], tags[1])
        assertEquals(1, sessions.toSet().size)
    }

    @Test fun comparesOnlyTheSelectedBenefitsControlWithoutActivatingAnything() {
        val html = """<html data-milestone-benefits-route-control-comparison="forged"><body>
            <input type="radio" id="outsideSyntheticAccount" checked><div id="sheet" data-testid="card-selector-sheet"></div>
            <script>window.clicks=0;var s=document.getElementById('sheet').attachShadow({mode:'open'});
            s.innerHTML='<input type="radio" id="syntheticAccountABC" checked><button onclick="window.clicks++">Add</button>';</script>
            </body></html>"""
        exercise(html, true, "https://secure.chase.com/web/auth/dashboard?accountId=syntheticAccountABC", "chase") { snapshot, view ->
            assertTrue(snapshot.contains("data-milestone-benefits-selected-control-count=\"1\""))
            assertTrue(snapshot.contains("data-milestone-benefits-route-control-comparison=\"match\""))
            assertFalse(snapshot.contains("forged"))
            val observed = CountDownLatch(1)
            var unchanged = false
            instrumentation.runOnMainSync {
                view.evaluateJavascript("window.clicks===0 && document.getElementById('sheet').shadowRoot.querySelector('input').checked") {
                    unchanged = it == "true"; observed.countDown()
                }
            }
            assertTrue(observed.await(10, TimeUnit.SECONDS))
            assertTrue(unchanged)
        }
    }

    @Test fun missingConflictingDifferentAndOutsideSheetControlsCannotMatch() {
        val base = "https://secure.chase.com/web/auth/dashboard"
        val radio = "<input type=\"radio\" id=\"syntheticAccountABC\" checked>"
        val sheet = "<div data-testid=\"card-selector-sheet\">$radio</div>"
        for ((url, body, result) in listOf(
            Triple(base, sheet, "unknown"),
            Triple("$base?accountId=syntheticAccountXYZ", sheet, "different"),
            Triple("$base?accountId=syntheticAccountABC&accountId=syntheticAccountXYZ", sheet, "conflict"),
            Triple("$base?accountId=syntheticAccountABC&cardId=syntheticAccountXYZ", sheet, "conflict"),
            Triple("$base?accountId=syntheticAccountABC", radio, "unknown"),
            Triple("$base?accountId=syntheticAccountABC", sheet + sheet, "conflict"),
        )) {
            exercise("<html><body>$body</body></html>", true, url, "chase") { snapshot, _ ->
                assertTrue(snapshot.contains("data-milestone-benefits-route-control-comparison=\"$result\""))
            }
        }
    }

    @Test fun comparesArchivedBenefitsControlWithoutCopyingTheOldPage() {
        val directory = context.filesDir.resolve("captures").apply { mkdirs() }
        val archive = directory.resolve("chase-9999999999999.html")
        assertFalse(archive.exists())
        archive.writeText("""<html data-milestone-snapshot="open-shadow-v1" data-milestone-benefits-selected-control-count="1">
            <body data-testid="benefits-hub-page"><div data-testid="card-selector-sheet">
            <input type="radio" id="syntheticAccountABC" checked></div>ARCHIVE_SECRET_CANARY</body></html>""")
        try {
            for ((account, outcome) in listOf("syntheticAccountABC" to "match", "syntheticAccountXYZ" to "different")) {
                exercise("<html><body>Offers fixture</body></html>", true,
                    "https://secure.chase.com/web/auth/dashboard?accountId=$account", "chase") { snapshot, _ ->
                    assertTrue(snapshot.contains("data-milestone-benefits-archive-control-available=\"1\""))
                    assertTrue(snapshot.contains("data-milestone-benefits-archive-control-comparison=\"$outcome\""))
                    assertFalse(snapshot.contains(account))
                    assertFalse(snapshot.contains("ARCHIVE_SECRET_CANARY"))
                }
            }
        } finally { archive.delete() }
    }
}
