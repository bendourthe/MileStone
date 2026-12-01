package com.bendourthe.milestone.sync.webview

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import com.bendourthe.milestone.sync.extract.BindingHasher
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChaseOffersFreshnessTest {
    private val keys = BindingHasher(ByteArray(32) { 3 })
    private val account = "fixture-account-alpha"
    private val hash = keys.hash("chase:offers-account", account)
    private val path = ChaseOffersFreshness.READ_PATHS.first()
    private fun route(control: String = account) =
        """{"enterprisePartyIdentifier":"fixture-party","primaryDigitalAccountIdentifierList":["$control"]}"""
    private fun request(url: String = "https://secure.chase.com$path", method: String = "GET", main: Boolean = false,
                        headers: Map<String, String> = mapOf("path-params" to route())) = object : WebResourceRequest {
        override fun getUrl() = Uri.parse(url)
        override fun getMethod() = method
        override fun isForMainFrame() = main
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getRequestHeaders() = headers
    }
    private fun fresh(): ChaseOffersFreshness = ChaseOffersFreshness(keys).also {
        it.begin(1, hash, 100, WebSettings.LOAD_NO_CACHE)
    }
    private fun renderers(gate: ChaseOffersFreshness) {
        for (name in ChaseOffersFreshness.RENDERERS) gate.observe(request("https://asset.chase.com/web/library/moip/$name"))
    }
    @Test fun browserRendererEvidenceCannotSupplyOrChangeTheNativeAccountRequest() {
        val gate = fresh()
        gate.browserLoadedRenderers(1)
        assertEquals(ChaseOffersFreshnessState.REQUEST, gate.state(1, hash, 101))
        gate.observe(request(headers = mapOf("path-params" to route("fixture-account-beta"))))
        assertEquals(ChaseOffersFreshnessState.REQUEST, gate.state(1, hash, 102))
        gate.observe(request())
        assertTrue(gate.qualified(1, hash, 103))
        assertFalse(gate.qualified(1, keys.hash("chase:offers-account", "fixture-account-beta"), 103))
    }

    @Test fun browserRendererEvidenceCannotOutliveItsGenerationCacheModeOrDeadline() {
        val gate = fresh(); gate.observe(request())
        gate.browserLoadedRenderers(2)
        assertEquals(ChaseOffersFreshnessState.RENDERER, gate.state(1, hash, 101))
        gate.browserLoadedRenderers(1)
        assertTrue(gate.qualified(1, hash, 102))
        assertEquals(ChaseOffersFreshnessState.TIME, gate.state(1, hash, 30_101))
        gate.begin(2, hash, 200, WebSettings.LOAD_NO_CACHE); gate.observe(request()); gate.browserLoadedRenderers(1)
        assertEquals(ChaseOffersFreshnessState.RENDERER, gate.state(2, hash, 201))
        gate.begin(3, hash, 300, WebSettings.LOAD_DEFAULT); gate.observe(request()); gate.browserLoadedRenderers(3)
        assertFalse(gate.qualified(3, hash, 301))
        gate.invalidate(); gate.browserLoadedRenderers(3)
        assertEquals(ChaseOffersFreshnessState.DOCUMENT, gate.state(3, hash, 302))
    }

    @Test fun nativeLoadedResourcesCanSupplyPinnedModulesButNeverTheAccountRequest() {
        val gate = fresh()
        for (name in ChaseOffersFreshness.RENDERERS) gate.loadedRenderer("https://asset.chase.com/web/" + name, 1)
        assertEquals("1,1", gate.rendererEvidence())
        assertEquals(ChaseOffersFreshnessState.REQUEST, gate.state(1, hash, 101))
        gate.observe(request(headers = mapOf("path-params" to route("fixture-account-beta"))))
        assertFalse(gate.qualified(1, hash, 101))
        gate.observe(request())
        assertTrue(gate.qualified(1, hash, 102))
    }

    @Test fun loadedRendererRejectsOtherOriginsVersionsSchemesAndDocumentEpochs() {
        val gate = fresh()
        val name = ChaseOffersFreshness.RENDERERS.first()
        for (url in listOf("https://evil.invalid/" + name, "http://asset.chase.com/" + name,
            "https://asset.chase.com:8443/" + name, "https://user:password@asset.chase.com/" + name,
            "https://asset.chase.com/8743.unknown.js", "https://asset.chase.com/" + name + "#fragment")) {
            gate.loadedRenderer(url, 1)
        }
        gate.loadedRenderer("https://asset.chase.com/" + name, 2)
        assertEquals("0,0", gate.rendererEvidence())
        assertFalse(gate.qualified(1, hash, 101))
    }

    @Test fun loadedRendererEvidenceNeverSurvivesNavigationOrCachedDocumentAdmission() {
        val gate = fresh()
        for (name in ChaseOffersFreshness.RENDERERS) gate.loadedRenderer("https://asset.chase.com/" + name, 1)
        gate.begin(2, hash, 200, WebSettings.LOAD_NO_CACHE)
        gate.observe(request())
        assertEquals(ChaseOffersFreshnessState.RENDERER, gate.state(2, hash, 201))
        gate.begin(3, hash, 300, WebSettings.LOAD_DEFAULT)
        for (name in ChaseOffersFreshness.RENDERERS) gate.loadedRenderer("https://asset.chase.com/" + name, 3)
        assertFalse(gate.qualified(3, hash, 301))
    }

    @Test fun rendererDiagnosticReportsOnlyFixedFlagsAndResetsWithTheDocument() {
        val gate = fresh()
        assertEquals("0,0", gate.rendererEvidence())
        gate.observe(request("https://asset.chase.com/web/" + ChaseOffersFreshness.RENDERERS.first()))
        assertEquals("1,0", gate.rendererEvidence())
        gate.observe(request("https://evil.invalid/" + ChaseOffersFreshness.RENDERERS.last()))
        assertEquals("1,0", gate.rendererEvidence())
        renderers(gate)
        assertEquals("1,1", gate.rendererEvidence())
        gate.invalidate()
        assertEquals("0,0", gate.rendererEvidence())
    }

    @Test fun requiresPinnedRendererAndExactAccountRequestInCurrentUncachedDocument() {
        val gate = fresh(); assertFalse(gate.qualified(1, hash, 101))
        renderers(gate); assertFalse(gate.qualified(1, hash, 102))
        gate.observe(request()); assertTrue(gate.qualified(1, hash, 103))
    }
    @Test fun cachedDocumentNeverQualifies() {
        val gate = fresh(); gate.begin(1, hash, 100, WebSettings.LOAD_DEFAULT)
        renderers(gate); gate.observe(request()); assertFalse(gate.qualified(1, hash, 101))
    }
    @Test fun wrongAccountMethodFrameHostAndPathCannotSupplyReadEvidence() {
        for (bad in listOf(request(headers = mapOf("path-params" to route("fixture-account-beta"))),
            request(method = "POST"), request(main = true), request("https://secure.chase.com.evil.invalid$path"),
            request("http://secure.chase.com$path"), request("https://secure.chase.com/unsupported"),
            request("https://user:password@secure.chase.com$path"))) {
            val gate = fresh(); renderers(gate); gate.observe(bad); assertFalse(gate.qualified(1, hash, 101))
        }
    }
    @Test fun changedRendererAndMissingChunkRemainUnknown() {
        val gate = fresh(); gate.observe(request());
        gate.observe(request("https://asset.chase.com/web/8743.unknown.js"))
        gate.observe(request("https://asset.chase.com/web/" + ChaseOffersFreshness.RENDERERS.first()))
        assertFalse(gate.qualified(1, hash, 101))
    }
    @Test fun navigationAndTimeInvalidatePriorReadEvidence() {
        val gate = fresh(); renderers(gate); gate.observe(request()); assertTrue(gate.qualified(1, hash, 101))
        assertFalse(gate.qualified(2, hash, 102)); assertFalse(gate.qualified(1, hash, 99)); assertFalse(gate.qualified(1, hash, 30_101))
        gate.begin(2, hash, 200, WebSettings.LOAD_NO_CACHE); assertFalse(gate.qualified(2, hash, 201))
        renderers(gate); gate.observe(request()); gate.invalidate(); assertFalse(gate.qualified(2, hash, 202))
    }
    @Test fun routingProjectionRejectsAmbiguousAndUnboundedValues() {
        val gate = fresh()
        val bad = listOf("{}", route() + "{}", route().replace("fixture-account-alpha", "bad"),
            route().replace("[\"$account\"]", "[\"$account\",\"$account\"]"),
            route().replace("[\"$account\"]", "[42]"),
            route().replace("\"enterprisePartyIdentifier\":\"fixture-party\"", "\"unexpected\":true"),
            route().replace("\"enterprisePartyIdentifier\":\"fixture-party\"", "\"enterprisePartyIdentifier\":{}"),
            " ".repeat(8193))
        for (value in bad) assertNull(gate.accountHash(value))
        assertEquals(hash, gate.accountHash(route()))
        assertEquals(keys.hash("chase:offers-account", "123456"), gate.accountHash(route("123456").replace("\"123456\"", "123456")))
    }
    @Test fun ambiguityInHeaderNamesDoesNotQualify() {
        val gate = fresh(); renderers(gate)
        gate.observe(request(headers = mapOf("path-params" to route(), "Path-Params" to route())))
        assertFalse(gate.qualified(1, hash, 101))
    }

    @Test fun onlyTheRoutingHeaderValueIsRead() {
        val routing = route()
        val headers = object : Map<String, String> by emptyMap() {
            override val entries = setOf(object : Map.Entry<String, String> {
                override val key = "Authorization"
                override val value: String get() = error("Authentication header must not be read")
            }, object : Map.Entry<String, String> {
                override val key = "path-params"
                override val value = routing
            })
        }
        val gate = fresh(); renderers(gate); gate.observe(request(headers = headers))
        assertTrue(gate.qualified(1, hash, 101))
    }
}
