package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test

class OffersPresentationTest {
    private val program = StaticCatalogRepository().program("chase")!!
    private fun card(id: String, segment: CardSegment? = null, name: String = "Unfamiliar product") =
        Card("chase", "1008", name, 0, null, null, cardId = id, segment = segment)

    @Test fun projectionPreservesUnknownClassificationAndOpaqueIdentityWithSameEnding() {
        val a = card("c_0000000000000001")
        val b = card("c_0000000000000002", CardSegment.BUSINESS)
        val first = OffersViewModel.card(a, program, OfferSnapshot(a.key))
        val second = OffersViewModel.card(b, program, OfferSnapshot(b.key))
        assertNull(first.card.segment)
        assertEquals(CardSegment.BUSINESS, second.card.segment)
        assertNotEquals(first.card.key, second.card.key)
        assertEquals(first.card.lastDigits, second.card.lastDigits)
        assertEquals("Not checked", first.summary)
    }

    @Test fun catalogNamesAreUsedWithoutChangingTheStoredCard() {
        val stored = card("c_0000000000000003", CardSegment.PERSONAL, "CHASE SAPPHIRE")
        assertEquals("Sapphire Preferred", OffersViewModel.card(stored, program, OfferSnapshot(stored.key)).title)
        assertEquals("CHASE SAPPHIRE", stored.name)
    }

    @Test fun incompleteOrFailedEmptyStateNeverSaysNoOffers() {
        val card = card("c_0000000000000004")
        for (status in listOf(OfferReadStatus.NOT_CHECKED, OfferReadStatus.PARTIAL, OfferReadStatus.FAILED)) {
            val projected = OffersViewModel.card(card, program, OfferSnapshot(card.key, status))
            assertFalse(projected.summary.contains("0 offers"))
            assertFalse(projected.message == "No offers")
        }
        assertEquals("No offers", OffersViewModel.card(card, program, OfferSnapshot(card.key, OfferReadStatus.COMPLETE)).message)
        val history = MerchantOffer(card.key, "fixture-history", "Fixture merchant", "Fixture offer",
            enrollment = OfferEnrollment.ADDED, presence = OfferPresence.NO_LONGER_LISTED)
        for (status in listOf(OfferReadStatus.PARTIAL, OfferReadStatus.FAILED)) {
            assertTrue(OffersViewModel.card(card, program, OfferSnapshot(card.key, status, listOf(history))).summary.startsWith("1 saved offer"))
        }
        val complete = OffersViewModel.card(card, program, OfferSnapshot(card.key, OfferReadStatus.COMPLETE, listOf(history)))
        assertEquals("0 offers", complete.summary)
        assertEquals("No current offers. Saved history is retained.", complete.message)
    }
}
