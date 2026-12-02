package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ConfirmedOffersProjectionTest {
    private val program = StaticCatalogRepository().program("chase")!!
    private val card = Card("chase", "1008", "Fixture card", 0, null, null, cardId = "c_0000000000000001")
    private fun groups(rows: List<MerchantOffer>) = listOf(OffersProgramUi(program, listOf(
        OffersViewModel.card(card, program, OfferSnapshot(card.key, OfferReadStatus.PARTIAL, rows)))))

    @Test fun displayOnlyIncludesCurrentIssuerConfirmedAddedRowsWhilePendingRowsRemainStored() = runBlocking {
        val added = MerchantOffer(card.key, "added", "Merchant", "Offer", enrollment = OfferEnrollment.ADDED, expiryEpochDay = 100)
        val saved = listOf(added, added.copy(id = "cached-added", expiryEpochDay = null, sourceFresh = false),
            added.copy(id = "pending", enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE),
            added.copy(id = "unchecked", enrollment = OfferEnrollment.UNKNOWN),
            added.copy(id = "expired", expiryEpochDay = 99), added.copy(id = "gone", presence = OfferPresence.NO_LONGER_LISTED))
        val source = groups(saved)
        assertEquals(listOf("added", "cached-added"), OffersBrowsing.rowsInBackground(source, currentOnly = true, today = 100).map { it.offer.id })
        assertEquals(saved, source.single().cards.single().snapshot.offers)
        assertEquals(6, OffersBrowsing.rowsInBackground(source).size)
    }

    @Test fun pendingOfferAppearsOnlyAfterConfirmedEnrollment() = runBlocking {
        val pending = MerchantOffer(card.key, "stable-id", "Merchant", "Offer", enrollment = OfferEnrollment.NOT_ADDED,
            eligibility = OfferEligibility.ELIGIBLE)
        assertTrue(OffersBrowsing.rowsInBackground(groups(listOf(pending)), currentOnly = true).isEmpty())
        val confirmed = pending.copy(enrollment = OfferEnrollment.ADDED)
        assertEquals(listOf("stable-id"), OffersBrowsing.rowsInBackground(groups(listOf(confirmed)), currentOnly = true).map { it.offer.id })
    }
}
