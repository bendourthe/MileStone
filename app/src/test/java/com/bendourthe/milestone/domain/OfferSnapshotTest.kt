package com.bendourthe.milestone.domain

import org.junit.Assert.*
import org.junit.Test

class OfferSnapshotTest {
    private val first = CardKey("chase", "c_0000000000000001")
    private val second = CardKey("chase", "c_0000000000000002")
    private fun offer(card: CardKey = first, id: String = "campaign") = MerchantOffer(card, id, "Fixture merchant", "Fixture offer")

    @Test fun onlyACompleteEmptySnapshotCanConfirmNoOffers() {
        OfferReadStatus.entries.forEach { status ->
            assertEquals(status == OfferReadStatus.COMPLETE, OfferSnapshot(first, status).confirmedEmpty)
        }
        assertFalse(OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(offer())).confirmedEmpty)
    }

    @Test fun anOfferDoesNotAssumeEligibilityOrEnrollment() {
        assertEquals(OfferEligibility.UNKNOWN, offer().eligibility)
        assertEquals(OfferEnrollment.UNKNOWN, offer().enrollment)
    }

    @Test fun theSameCampaignRemainsIndependentOnDifferentExactCards() {
        val a = OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(offer()))
        val b = OfferSnapshot(second, OfferReadStatus.COMPLETE, listOf(offer(second)))
        assertNotEquals(a.offers.single().card, b.offers.single().card)
        assertEquals(a.offers.single().id, b.offers.single().id)
        assertThrows(IllegalArgumentException::class.java) { OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(offer(second))) }
        assertThrows(IllegalArgumentException::class.java) { OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(offer(), offer())) }
    }

    @Test fun snapshotDoesNotChangeWhenItsInputListChanges() {
        val rows = mutableListOf(offer())
        val snapshot = OfferSnapshot(first, OfferReadStatus.PARTIAL, rows)
        rows.clear()
        assertEquals(1, snapshot.offers.size)
        assertFalse(snapshot.confirmedEmpty)
    }

    @Test fun notCheckedCannotContainInventedRowsAndDiagnosticsDoNotExposeTextOrIdentity() {
        assertThrows(IllegalArgumentException::class.java) { OfferSnapshot(first, offers = listOf(offer())) }
        assertThrows(IllegalArgumentException::class.java) { offer(id = " ") }
        val snapshot = OfferSnapshot(first, OfferReadStatus.FAILED, listOf(offer()))
        for (text in listOf(snapshot.toString(), offer().toString())) {
            assertFalse(text.contains("Fixture"))
            assertFalse(text.contains("campaign"))
            assertFalse(text.contains(first.cardId))
        }
    }
}
