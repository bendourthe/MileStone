package com.bendourthe.milestone.ui.search

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class ConfirmedOfferSearchTest {
    @Test fun searchOnlyPublishesAddedOffersAndWithdrawsAChangedEnrollmentDestination() {
        val program = StaticCatalogRepository().program("chase")!!
        val card = Card("chase", "1008", "Fixture card", 0, null, null, cardId = "c_0000000000000001")
        val added = MerchantOffer(card.key, "added", "Fixture merchant", "Offer", enrollment = OfferEnrollment.ADDED)
        val rows = listOf(added, added.copy(id = "pending", enrollment = OfferEnrollment.NOT_ADDED),
            added.copy(id = "unchecked", enrollment = OfferEnrollment.UNKNOWN), added.copy(id = "expired", expiryEpochDay = -1),
            added.copy(id = "gone", presence = OfferPresence.NO_LONGER_LISTED))
        val input = SearchInput(listOf(SearchProgramSource(program, 1, AccountStatus.CONNECTED)), mapOf(card to emptyList()),
            emptyMap(), mapOf(card.key to SearchOfferSource(OfferReadStatus.PARTIAL, rows, 1)))
        val factory = SearchSnapshotFactory({ 0 }, ZoneId.of("UTC"), Locale.US)
        val snapshot = factory.build(input)
        val entries = snapshot.entries.filter { it.kind == SearchKind.OFFER }
        assertEquals(listOf("added"), entries.map { (it.target as SearchTarget.OfferTarget).offerId })
        val changed = input.copy(offers = mapOf(card.key to SearchOfferSource(OfferReadStatus.PARTIAL,
            listOf(added.copy(enrollment = OfferEnrollment.NOT_ADDED)), 2)))
        assertFalse(factory.contains(changed, entries.single().target))
    }
}
