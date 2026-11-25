package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import org.junit.Assert.*
import org.junit.Test

class OffersBrowsingTest {
    private val first = CardKey("chase", "c_0000000000000001")
    @Test fun statesKeepUnknownAndHistoricalRowsOutOfAvailableAndCurrentAdded() {
        val base = MerchantOffer(first, "fixture", "Merchant", "Title", eligibility = OfferEligibility.ELIGIBLE,
            enrollment = OfferEnrollment.NOT_ADDED, sourceFresh = true)
        assertEquals(OfferFilter.AVAILABLE, OffersBrowsing.state(base, 100))
        assertEquals(OfferFilter.ATTENTION, OffersBrowsing.state(base.copy(eligibility = OfferEligibility.UNKNOWN), 100))
        assertEquals(OfferFilter.ATTENTION, OffersBrowsing.state(base.copy(enrollment = OfferEnrollment.UNKNOWN), 100))
        assertEquals(OfferFilter.ATTENTION, OffersBrowsing.state(base.copy(sourceFresh = false, enrollment = OfferEnrollment.ADDED), 100))
        assertEquals(OfferFilter.UNLISTED, OffersBrowsing.state(base.copy(presence = OfferPresence.NO_LONGER_LISTED), 100))
        assertEquals(OfferFilter.EXPIRED, OffersBrowsing.state(base.copy(expiryEpochDay = 99), 100))
        assertEquals(OfferFilter.AVAILABLE, OffersBrowsing.state(base.copy(expiryEpochDay = 100), 100))
        assertEquals(OfferFilter.INELIGIBLE, OffersBrowsing.state(base.copy(eligibility = OfferEligibility.INELIGIBLE), 100))
        assertEquals(OfferFilter.ADDED, OffersBrowsing.state(base.copy(enrollment = OfferEnrollment.ADDED), 100))
    }

    @Test fun accentAndCaseNormalizationDoesNotInterpretMarkupAsInstructions() {
        assertEquals("cafe <script>alert(1)</script>", OffersBrowsing.normalized("CAF\u00c9 <script>alert(1)</script>"))
        assertEquals(OffersBrowsing.normalized("caf\u00e9"), OffersBrowsing.normalized("cafe\u0301"))
    }
    private val program = StaticCatalogRepository().program("chase")!!
    private fun row(cardId: String, id: String, merchant: String = "Caf\u00e9", expiry: Long? = null, category: String? = null): StoredOfferRow {
        val card = Card("chase", "1008", "Fixture card", 0, null, null, cardId = cardId)
        val offer = MerchantOffer(card.key, id, merchant, "Literal <script> offer", category = category, expiryEpochDay = expiry)
        return StoredOfferRow(program, OffersViewModel.card(card, program, OfferSnapshot(card.key, OfferReadStatus.PARTIAL, listOf(offer))), offer)
    }

    @Test fun merchantGroupingKeepsBothExactCardsAndTheirUnknownCategories() {
        val rows = listOf(row(first.cardId, "shared"), row("c_0000000000000002", "shared", merchant = "CAF\u00c9"))
        val grouped = OffersBrowsing.groups(rows, OfferGrouping.MERCHANT, "cafe", OfferFilter.ALL, 100)
        assertEquals(1, grouped.size)
        assertEquals(2, grouped.single().rows.size)
        assertEquals(2, grouped.single().rows.map { it.key }.distinct().size)
        assertEquals(2, OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.ALL, 100).size)
        assertEquals("Unclassified", OffersBrowsing.groups(rows, OfferGrouping.CATEGORY, "", OfferFilter.ALL, 100).single().title)
    }

    @Test fun literalQueryKnownExpiryAndEmptyResultsAreStable() {
        val rows = listOf(row(first.cardId, "late", expiry = 200), row(first.cardId, "unknown"), row(first.cardId, "early", expiry = 101))
        val group = OffersBrowsing.groups(rows, OfferGrouping.CARD, "<SCRIPT>", OfferFilter.ALL, 100).single()
        assertEquals(listOf("early", "late", "unknown"), group.rows.map { it.offer.id })
        assertTrue(OffersBrowsing.groups(rows, OfferGrouping.CARD, "no match", OfferFilter.ALL, 100).isEmpty())
        assertTrue(OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.AVAILABLE, 100).isEmpty())
    }
}
