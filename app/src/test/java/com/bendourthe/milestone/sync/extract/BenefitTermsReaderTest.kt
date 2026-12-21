package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.BenefitTerms
import com.bendourthe.milestone.domain.CardKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Read-only benefit terms (v0.10.0 Phase 5): where a terms page may be, what text is kept, and how it is matched. */
class BenefitTermsReaderTest {
    private val spec = StaticCatalogRepository.AMEX_BENEFITS
    private val viewAll = "https://global.americanexpress.com/card-benefits/view-all?account_key=x"
    private val termsPage = "https://global.americanexpress.com/card-benefits/terms/platinum"
    private fun parse(json: String, url: String) = BridgeProtocol.parse(json, "n1", pageUrl = url, benefits = spec)
    private val viewAllJson = """{"type":"benefits","nonce":"n1","lastDigits":"71008","page":"viewAll","trackers":[],"listed":[]}"""

    @Test fun onlyAFixedPathWithAPlainSlugIsATermsPage() {
        assertEquals("platinum", BenefitTermsReader.productSlug("/card-benefits/terms/platinum"))
        assertEquals("delta-gold", BenefitTermsReader.productSlug("/card-benefits/terms/delta-gold/"))
        listOf("/card-benefits/terms/", "/card-benefits/terms/Platinum", "/card-benefits/terms/a/b", "/card-benefits/terms/x?y=1",
            "/card-benefits/terms/" + "a".repeat(81), "/card-benefits/detail/platinum", "https://evil.example/card-benefits/terms/x", null)
            .forEach { assertNull(it, BenefitTermsReader.productSlug(it)) }
        assertEquals("/card-benefits/terms/platinum", BenefitTermsReader.pathOf("platinum"))
        assertNull(BenefitTermsReader.pathOf("../rewards"))
    }

    @Test fun storedTermsNeverHoldTheCardsLastDigits() {
        val text = "Earn up to \$200 a year.\nCard ending 71008 qualifies.\n\n\n\nTerms apply."
        val cleaned = BenefitTermsReader.clean(text, "71008")!!
        assertFalse(cleaned.contains("71008"))
        assertEquals("Earn up to \$200 a year.\n\nTerms apply.", cleaned)
        assertNull("Nothing left is stored as nothing", BenefitTermsReader.clean("Ending 71008", "71008"))
        assertEquals(BenefitTerms.MAX_CHARS, BenefitTermsReader.clean("x".repeat(BenefitTerms.MAX_CHARS + 50), null)!!.length)
    }

    @Test fun termsAreKeyedByTitleAndTheFirstOfAKeyWins() {
        val keyed = BenefitTermsReader.keyed(listOf("Hotel Credit" to "First", "\$200 Hotel Credit" to "Second", "" to "No title",
            "Lounge Access" to " "), "71008")
        assertEquals(mapOf("hotel" to "First"), keyed)
    }

    @Test fun aBenefitFindsItsTermsByExactKeyOrOneContainingKey() {
        val card = CardKey("amex", "71008")
        fun terms(vararg keys: String) = keys.map { BenefitTerms(card, it, "terms for $it", 1) }
        assertEquals("hotel", BenefitTerms.find(terms("hotel", "airline fee"), "\$200 Hotel Credit")?.termsKey)
        assertEquals("Contained in a longer heading", "uber cash platinum", BenefitTerms.find(terms("uber cash platinum"), "Uber Cash")?.termsKey)
        assertNull("Two containing headings: nothing is guessed", BenefitTerms.find(terms("clear plus member", "clear plus family"), "CLEAR Plus"))
        assertNull("A short key matches only exactly", BenefitTerms.find(terms("saks fifth"), "Saks"))
        assertNull(BenefitTerms.find(terms("hotel"), "Lounge Access"))
    }

    @Test fun aBenefitsPageCarriesOnlyAValidTermsLink() {
        fun withPath(path: String) = viewAllJson.replace("\"listed\":[]", "\"listed\":[],\"termsPath\":\"$path\"")
        assertEquals("platinum", (parse(withPath("/card-benefits/terms/platinum"), viewAll) as BridgeMessage.Benefits).termsSlug)
        assertNull("A path outside the terms prefix is ignored", (parse(withPath("/rewards"), viewAll) as BridgeMessage.Benefits).termsSlug)
        val rewardsJson = withPath("/card-benefits/terms/platinum").replace("\"page\":\"viewAll\"", "\"page\":\"rewards\"")
        assertEquals("A Rewards page may carry it too", "platinum",
            (parse(rewardsJson, "https://global.americanexpress.com/rewards") as BridgeMessage.Benefits).termsSlug)
    }

    @Test fun termsMessagesAreBoundedAndOnlyFromBenefitPages() {
        fun termsJson(title: String, terms: String) = """{"type":"benefitTerms","nonce":"n1","title":"$title","terms":"$terms"}"""
        assertEquals("terms page", BridgeMessage.BenefitTerms("Hotel Credit", "Body"), parse(termsJson("Hotel Credit", "Body"), termsPage))
        assertEquals("terms", spec.kindOf(termsPage))
        assertNull(parse(termsJson("x".repeat(201), "Body"), termsPage))
        assertNull(parse(termsJson("Hotel", "x".repeat(BenefitTerms.MAX_CHARS + 1)), termsPage))
        assertNull(parse(termsJson("Hotel", "Body"), "https://evil.example/card-benefits/terms/platinum"))
        assertNull(parse(termsJson("Hotel", "Body").replace("\"terms\"", "\"extra\":1,\"terms\""), termsPage))
        assertEquals(BridgeMessage.TermsDone(82), parse("""{"type":"termsDone","nonce":"n1","headings":82}""", termsPage))
        assertNull(parse("""{"type":"termsDone","nonce":"n1","headings":${BridgeProtocol.MAX_TERMS_HEADINGS + 1}}""", termsPage))
        assertTrue("A terms message never prints its text", !BridgeMessage.BenefitTerms("Hotel", "secret-free body").toString().contains("body"))
    }
}
