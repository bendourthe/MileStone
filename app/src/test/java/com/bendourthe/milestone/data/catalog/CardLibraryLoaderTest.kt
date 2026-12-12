package com.bendourthe.milestone.data.catalog

import com.bendourthe.milestone.domain.CapabilityState
import com.bendourthe.milestone.domain.CardLibrary
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.RewardRules
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.RuleCoverage
import java.io.File
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading, validating and atomically applying card library catalogs (ADR-0011). Every record here is synthetic. */
class CardLibraryLoaderTest {
    private val bundled = File("src/main/assets/${CardLibraryLoader.ASSET}").readText()
    private val synthetic = File("src/test/resources/card-library/synthetic-providers.json").readText()

    private fun loaded(text: String): CardLibrary {
        val load = CardLibraryLoader.parse(text)
        check(load is CardLibraryLoad.Loaded) { "rejected: ${(load as CardLibraryLoad.Rejected).reasons}" }
        return load.library
    }

    private fun reasons(text: String): List<String> =
        (CardLibraryLoader.parse(text) as? CardLibraryLoad.Rejected)?.reasons ?: error("accepted: $text")

    @Test
    fun theBundledLibraryLoadsAndMapsEveryLegacyProductExactlyOnce() {
        val library = loaded(bundled)
        CardProducts.all.forEach { legacy ->
            val mapped = library.products.filter { it.legacy?.programId == legacy.programId && it.legacy.name == legacy.name }
            assertEquals(legacy.name, 1, mapped.size)
            assertEquals(legacy.segment, mapped.single().segment)
        }
        assertNotNull(library.category("base"))
    }

    @Test
    fun legacyArtworkRecordsNeverClaimReviewedEarningRules() {
        val library = loaded(bundled)
        library.products.filter { it.legacy != null && it.rules.isEmpty() }.forEach { assertEquals(RuleCoverage.UNKNOWN, it.coverage) }
    }

    @Test
    fun providersFromSeveralRegionsLoadFromDataAlone() {
        val library = loaded(synthetic)
        assertEquals(setOf("US", "CA", "GB"), library.institutions.map { it.country }.toSet())
        val stars = library.product("us.northwind.stars-plus")!!
        assertEquals(BigDecimal("3"), stars.rules.single { it.category == "dining" }.rate)
        assertEquals(BigDecimal("1500.00"), stars.rules.single { it.category == "dining" }.cap!!.amount)
        assertEquals(RewardUnit.CASH, library.program("maple.cash")!!.unit)
        assertEquals("CAD", library.program("maple.cash")!!.currency)
        assertEquals("us.northwind", library.institution("us.northwind-air")!!.brandOf)
        assertEquals(RuleCoverage.UNKNOWN, library.product("gb.harbour.everyday")!!.coverage)
    }

    @Test
    fun aNewProviderAddedAsDataNeedsNoConnectorAndClaimsNoAutomaticCapability() {
        val library = loaded(synthetic)
        val catalog = StaticCatalogRepository()
        val caps = RewardRules.capabilities(library, library.institution("ca.maple")!!, catalog, setOf("amex", "chase"))
        assertEquals(CapabilityState.AVAILABLE, caps.catalog)
        assertEquals(CapabilityState.NOT_AVAILABLE, caps.balance)
        assertEquals(CapabilityState.NOT_AVAILABLE, caps.benefits)
        assertEquals(CapabilityState.NOT_AVAILABLE, caps.offers)
    }

    @Test
    fun existingConnectorsKeepTheirAdapterCapabilities() {
        val library = loaded(bundled)
        val catalog = StaticCatalogRepository()
        val amex = RewardRules.capabilities(library, library.institution("us.amex")!!, catalog, setOf("amex", "chase"))
        assertEquals(CapabilityState.AVAILABLE, amex.balance)
        assertEquals(CapabilityState.AVAILABLE, amex.benefits)
        assertEquals(CapabilityState.AVAILABLE, amex.offers)
        val unknownConnector = library.institution("us.amex")!!.copy(connectorProgramId = "not-a-program")
        assertEquals(CapabilityState.UNKNOWN, RewardRules.capabilities(library, unknownConnector, catalog, emptySet()).balance)
    }

    @Test
    fun recordsCannotCarryHostsSelectorsOrActions() {
        val withHost = synthetic.replace("\"name\": \"Harbour Building Society\"", "\"name\": \"Harbour Building Society\", \"host\": \"bank.example\"")
        assertTrue(reasons(withHost).single().startsWith("catalog is not valid"))
        val withSelector = synthetic.replace("{\"category\": \"base\", \"rate\": \"1\"}", "{\"category\": \"base\", \"rate\": \"1\", \"selector\": \"#x\"}")
        assertTrue(reasons(withSelector).single().startsWith("catalog is not valid"))
    }

    @Test
    fun malformedDecimalsAreRejectedBeforeParsing() {
        listOf("1e3", "NaN", "Infinity", "-1", "1.1234567", "1".repeat(33), "1".repeat(19), " 1", "1,5").forEach { bad ->
            val text = synthetic.replace("\"rate\": \"1.5\"", "\"rate\": \"$bad\"")
            assertTrue(bad, reasons(text).any { it.contains("is not an ordinary decimal") })
        }
        // At most 18 significant digits (plan input bounds): 12 + 6 digits load, 18 + 6 do not.
        assertEquals(BigDecimal("123456789012.123456"), CardLibraryLoader.decimal("123456789012.123456", "x", mutableListOf()))
        val reasons = mutableListOf<String>()
        assertEquals(null, CardLibraryLoader.decimal("123456789012345678.123456", "x", reasons))
        assertEquals(listOf("x is not an ordinary decimal"), reasons)
    }

    @Test
    fun referentialAndRuleErrorsAreAllReported() {
        val broken = synthetic
            .replace("\"rewardProgramId\": \"northwind.stars\"", "\"rewardProgramId\": \"missing.program\"")
            .replace("{\"category\": \"travel\", \"rate\": \"2\"}", "{\"category\": \"travel\", \"rate\": \"2000\"}")
            .replace("\"id\": \"gb.harbour.everyday\"", "\"id\": \"us.northwind.stars-plus\"")
            .replace("https://maple.example.ca/cash", "http://maple.example.ca/cash")
        val issues = reasons(broken)
        assertTrue(issues.toString(), issues.any { "reward program missing.program is unknown" in it })
        assertTrue(issues.toString(), issues.any { "rate must be from 0 to 1000" in it })
        assertTrue(issues.toString(), issues.any { "product id us.northwind.stars-plus is duplicated" in it })
        assertTrue(issues.toString(), issues.any { "source must be an https URL" in it })
    }

    @Test
    fun reviewedCoverageNeedsSourcesReviewAndABaseRule() {
        val noBase = synthetic.replace("{\"category\": \"base\", \"rate\": \"1.5\"}, ", "")
        assertTrue(reasons(noBase).any { "needs a base rule" in it })
        val credentials = synthetic.replace("https://skyline.example.com/business", "https://someone@skyline.example.com/business")
        assertTrue(reasons(credentials).any { "source must be an https URL" in it })
    }

    @Test
    fun aLegacyLinkMustNameAnExistingProduct() {
        val text = bundled.replace("\"name\": \"Slate\"", "\"name\": \"Slate Edge\"")
        check(text != bundled) { "fixture anchor missing" }
        assertTrue(reasons(text).any { "legacy product Slate Edge does not exist" in it })
    }

    @Test
    fun theStoreAppliesWholeNewerRevisionsAndKeepsThePreviousOnRejection() {
        val store = CardLibraryStore()
        assertTrue(store.offer(bundled) is CardLibraryLoad.Loaded)
        val first = store.current
        assertTrue(store.offer("{ not json") is CardLibraryLoad.Rejected)
        assertSame(first, store.current)
        assertTrue(store.offer(synthetic.replace("\"rate\": \"1.5\"", "\"rate\": \"1e9\"")) is CardLibraryLoad.Rejected)
        assertSame(first, store.current)
        assertTrue(store.offer(synthetic) is CardLibraryLoad.Loaded)
        assertEquals(7, store.current.revision)
        assertNull(store.current.product("us.amex.platinum-card"))
        assertTrue(store.offer(bundled) is CardLibraryLoad.Rejected)
        assertEquals(7, store.current.revision)
    }

    @Test
    fun oversizedAndWrongSchemaCatalogsAreRejected() {
        assertTrue(reasons(" ".repeat(CardLibraryLoader.MAX_CHARS + 1)).single().contains("larger than"))
        assertTrue(reasons(synthetic.replace("\"schema\": 1", "\"schema\": 2")).single().contains("schema 2"))
        assertTrue(reasons(synthetic.replace("\"publishedOn\": \"2026-12-01\"", "\"publishedOn\": \"2026-13-01\"")).any { "publishedOn" in it })
    }
}
