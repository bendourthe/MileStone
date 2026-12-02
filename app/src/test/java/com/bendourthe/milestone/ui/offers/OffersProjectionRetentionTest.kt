package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OffersProjectionRetentionTest {
    private val program = StaticCatalogRepository().program("chase")!!
    private val card = Card("chase", "1008", "Fixture Card", 0, null, null, cardId = "c_0000000000000001")
    private val today = LocalDate.now().toEpochDay()
    private val offer = MerchantOffer(card.key, "fixture", "Fixture merchant", "Fixture title",
        description = "Fixture details", terms = "Fixture terms", enrollment = OfferEnrollment.ADDED,
        sourceVersion = "v1", expiryEpochDay = today + 1)
    private fun source(vararg offers: MerchantOffer) = listOf(OffersProgramUi(program,
        listOf(OffersCardUi(card, card.name, OfferSnapshot(card.key, OfferReadStatus.COMPLETE, offers.toList())))))
    private fun previous() = OffersBrowsing.groups(OffersBrowsing.rows(source(offer)), OfferGrouping.CARD, "", OfferFilter.ALL)

    @Test fun metadataOnlyUpdatesRetainTheVisiblePayloadAndUseFreshMetadata() {
        val fresh = offer.copy(sourceFresh = true, eligibility = OfferEligibility.ELIGIBLE, lastConfirmedAddedEpochMs = 10)
        val kept = OffersBrowsing.retainedGroups(previous(), source(fresh), currentOnly = true).single().rows.single()
        assertSame(fresh, kept.offer)
        assertEquals(offer.title, kept.offer.title)
        assertEquals(listOf(fresh), OffersBrowsing.retainedCardOffers(listOf(offer), listOf(fresh)))
    }

    @Test fun withdrawalRemovalExpiryAndNewVersionsCannotReuseAnOldTile() {
        for (fresh in listOf(offer.copy(enrollment = OfferEnrollment.NOT_ADDED),
            offer.copy(enrollment = OfferEnrollment.UNKNOWN), offer.copy(presence = OfferPresence.NO_LONGER_LISTED),
            offer.copy(expiryEpochDay = today - 1), offer.copy(sourceVersion = "v2"))) {
            assertTrue(OffersBrowsing.retainedGroups(previous(), source(fresh), currentOnly = true).isEmpty())
            assertTrue(OffersBrowsing.retainedCardOffers(listOf(offer), listOf(fresh)).isEmpty())
        }
        assertTrue(OffersBrowsing.retainedGroups(previous(), emptyList(), currentOnly = true).isEmpty())
        assertTrue(OffersBrowsing.retainedCardOffers(listOf(offer), emptyList()).isEmpty())
    }

    @Test fun visiblePayloadChangesAndCurrentStateFiltersInvalidateTheOldProjection() {
        assertTrue(OffersBrowsing.retainedGroups(previous(), source(offer.copy(title = "Changed title")), currentOnly = true).isEmpty())
        val fresh = offer.copy(sourceFresh = true)
        assertTrue(OffersBrowsing.retainedGroups(previous(), source(fresh), currentOnly = false,
            filter = OfferFilter.ATTENTION).isEmpty())
        assertEquals(1, OffersBrowsing.retainedGroups(previous(), source(fresh), currentOnly = true).single().rows.size)
    }
}
