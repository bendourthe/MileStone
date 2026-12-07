package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost
import org.junit.Assert.*
import org.junit.Test

class AmexEnrollmentInventoryTest {
    private object StubHost : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T =
            error("Inventory unit test uses no WebView")
    }

    private fun cardOffers(ending: String, product: String, offers: List<MerchantOffer>): AmexEnrollmentInventory.CardOffers {
        val card = CardKey("amex", ending)
        val source = OfferSourceKey("amex", OfferSourceKind.AMEX_CARD, ending.padStart(64, 'a'))
        val page = AmexOffersPageReader.Card(product, ending, "$product ending $ending")
        val read = OfferRead(source, card, 1L, 1L, OfferReadStatus.PARTIAL, offers)
        return AmexEnrollmentInventory.CardOffers(page, read, product)
    }

    @Test fun differentMerchantsSharingGenericOfferTitleAreNotMarkedAmbiguous() {
        val c1 = CardKey("amex", "10001")
        val c2 = CardKey("amex", "20002")
        val existing = MerchantOffer(c1, "id-merchant-a", "Merchant A", "Spend \$100 or more, get \$20 back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.UNKNOWN, sourceFresh = true)
        val fresh = MerchantOffer(c2, "id-merchant-b", "Merchant B", "Spend \$100 or more, get \$20 back",
            enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE, sourceFresh = true)
        val analysis = AmexEnrollmentInventory(StubHost, listOf(
            cardOffers("10001", "Platinum Card", listOf(existing)),
            cardOffers("20002", "Business Platinum Card", listOf(fresh)),
        )).analyze(today = 20_000L)
        assertEquals(1, analysis.eligibleRaw)
        assertEquals(0, analysis.filteredAmbiguous)
        assertEquals(listOf("id-merchant-b"), analysis.campaigns.map { it.id })
    }

    @Test fun sameMerchantAndTitleWithDifferentIdsAcrossCardsStaysAmbiguous() {
        val c1 = CardKey("amex", "10001")
        val c2 = CardKey("amex", "20002")
        val o1 = MerchantOffer(c1, "id-1", "Same Merchant", "Spend \$100 or more, get \$20 back",
            enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE, sourceFresh = true)
        val o2 = MerchantOffer(c2, "id-2", "Same Merchant", "Spend \$100 or more, get \$20 back",
            enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE, sourceFresh = true)
        val analysis = AmexEnrollmentInventory(StubHost, listOf(
            cardOffers("10001", "Business Platinum Card", listOf(o1)),
            cardOffers("20002", "Delta Gold Business Card", listOf(o2)),
        )).analyze(today = 20_000L)
        assertEquals(2, analysis.eligibleRaw)
        assertEquals(2, analysis.filteredAmbiguous)
        assertTrue(analysis.campaigns.isEmpty())
    }

    @Test fun alreadyAddedOfferIdOnAnotherCardIsFilteredAsAdded() {
        val c1 = CardKey("amex", "10001")
        val c2 = CardKey("amex", "20002")
        val added = MerchantOffer(c1, "same-id", "Same Merchant", "Spend \$50, get \$10 back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.UNKNOWN, sourceFresh = true)
        val available = MerchantOffer(c2, "same-id", "Same Merchant", "Spend \$50, get \$10 back",
            enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE, sourceFresh = true)
        val analysis = AmexEnrollmentInventory(StubHost, listOf(
            cardOffers("10001", "Platinum Card", listOf(added)),
            cardOffers("20002", "Business Platinum Card", listOf(available)),
        )).analyze(today = 20_000L)
        assertEquals(1, analysis.eligibleRaw)
        assertEquals(1, analysis.filteredAdded)
        assertEquals(0, analysis.filteredAmbiguous)
        assertTrue(analysis.campaigns.isEmpty())
    }
}
