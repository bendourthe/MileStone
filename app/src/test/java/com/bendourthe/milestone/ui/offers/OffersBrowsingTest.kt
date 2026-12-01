package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

class OffersBrowsingTest {
    private val first = CardKey("chase", "c_0000000000000001")
    @Test fun currentProjectionHidesKnownExpiredAndUnlistedButPreservesUnknownExpiryAndHistory() = runBlocking {
        val card = Card("chase", "1008", "Fixture card", 0, null, null, cardId = first.cardId)
        val base = MerchantOffer(first, "today", "Merchant", "Title", expiryEpochDay = 100, enrollment = OfferEnrollment.ADDED)
        val saved = listOf(base, base.copy(id = "expired", expiryEpochDay = 99), base.copy(id = "future", expiryEpochDay = 101),
            base.copy(id = "unknown", expiryEpochDay = null, eligibility = OfferEligibility.UNKNOWN, sourceFresh = false),
            base.copy(id = "unlisted", presence = OfferPresence.NO_LONGER_LISTED))
        val snapshot = OfferSnapshot(first, OfferReadStatus.COMPLETE, saved)
        val groups = listOf(OffersProgramUi(program, listOf(OffersViewModel.card(card, program, snapshot))))
        val current = OffersBrowsing.rowsInBackground(groups, currentOnly = true, today = 100)
        assertEquals(listOf("today", "future", "unknown"), current.map { it.offer.id })
        assertEquals(5, OffersBrowsing.rowsInBackground(groups).size)
        assertEquals(saved, snapshot.offers)
    }

    @Test fun expirationUsesReadableIssuerDatesInsteadOfMachineTimestamps() {
        val offer = MerchantOffer(first, "fixture", "Merchant", "Title", expiryLabel = "2026-12-31T05:00:00.000Z")
        assertEquals("Ends Dec 31, 2026", OffersBrowsing.expiryText(offer, java.util.Locale.US))
        assertEquals("Ends Dec 31, 2026", OffersBrowsing.expiryText(offer.copy(expiryLabel = "2026-12-31"), java.util.Locale.US))
        assertEquals("Ends Dec 31, 2026", OffersBrowsing.expiryText(offer.copy(expiryLabel = "1798675200000"), java.util.Locale.US))
        assertEquals("Through the end of the month", OffersBrowsing.expiryText(offer.copy(expiryLabel = "Through the end of the month")))
        assertNull(OffersBrowsing.expiryText(offer.copy(expiryLabel = null)))
    }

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

    @Test fun flatOffersDefaultToMerchantAlphabeticalOrderAcrossCards() {
        val rows = listOf(row(first.cardId, "z", "Zulu", 100),
            row("c_0000000000000002", "a", "Alpha", 200), row(first.cardId, "b", "Bravo", 99))
        val sorted = OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.ALL, 0, flat = true)
        assertEquals(1, sorted.size)
        assertEquals(listOf("a", "b", "z"), sorted.single().rows.map { it.offer.id })
        assertEquals(rows.map { it.key }.toSet(), sorted.single().rows.map { it.key }.toSet())
        assertEquals(listOf("b", "z", "a"), OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.ALL, 0,
            order = OfferSort.CARD, flat = true).single().rows.map { it.offer.id })
        assertEquals(listOf("b", "z", "a"), OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.ALL, 0,
            order = OfferSort.EXPIRY, flat = true).single().rows.map { it.offer.id })
        assertEquals(listOf("b"), OffersBrowsing.groups(rows, OfferGrouping.CARD, "bravo", OfferFilter.ALL, 0,
            order = OfferSort.EXPIRY, flat = true).single().rows.map { it.offer.id })
    }

    @Test fun cardOfferSortDefaultsAlphabeticallyAndRetainsUnknownExpiryAtTheEnd() = runBlocking {
        val offers = listOf(row(first.cardId, "z", "Zulu", 100).offer,
            row(first.cardId, "a", "Alpha").offer, row(first.cardId, "b", "Bravo", 99).offer)
        assertEquals(listOf("a", "b", "z"), OffersBrowsing.sortedCardOffers(offers, OfferSort.ALPHABETICAL).map { it.id })
        assertEquals(listOf("b", "z", "a"), OffersBrowsing.sortedCardOffers(offers, OfferSort.EXPIRY).map { it.id })
        assertEquals(listOf("z", "a", "b"), offers.map { it.id })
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

    @Test fun repeatedQueriesSearchEveryOriginalFieldAndCopiedRowsUseNewContent() {
        val original = row(first.cardId, "fields", merchant = "Caf\u00e9", category = "Dining")
        val enriched = original.copy(offer = original.offer.copy(description = "Exclusive description"))
        for (query in listOf("cafe script", "exclusive description", "dining", enriched.card.title, program.displayName)) {
            assertEquals(listOf(enriched.key), OffersBrowsing.groups(listOf(enriched), OfferGrouping.MERCHANT, query,
                OfferFilter.ALL, 100).single().rows.map { it.key })
        }
        val changed = enriched.copy(offer = enriched.offer.copy(merchant = "Replacement", description = "Revised details"))
        assertTrue(OffersBrowsing.groups(listOf(changed), OfferGrouping.MERCHANT, "exclusive", OfferFilter.ALL, 100).isEmpty())
        assertEquals("Replacement", OffersBrowsing.groups(listOf(changed), OfferGrouping.MERCHANT, "revised",
            OfferFilter.ALL, 100).single().title)
        assertEquals("Caf\u00e9", OffersBrowsing.groups(listOf(enriched), OfferGrouping.MERCHANT, "exclusive",
            OfferFilter.ALL, 100).single().title)
    }

    @Test fun backgroundGroupingStopsDuringAnActiveRowScanWhenCancelled() = runBlocking {
        val fixture = row(first.cardId, "cancel")
        val worker = Job()
        var visited = 0
        val many = object : AbstractList<StoredOfferRow>() {
            override val size = 10_000
            override fun get(index: Int): StoredOfferRow {
                visited++
                if (visited == 50) worker.cancel()
                return fixture
            }
        }
        try {
            withContext(worker) { OffersBrowsing.groupsInBackground(many, OfferGrouping.CARD, "cafe", OfferFilter.ALL, 100) }
            fail("Cancelled grouping must not publish a result")
        } catch (_: CancellationException) {
            assertTrue("The scan must stop before consuming the inventory", visited in 50..51)
        } finally {
            worker.cancel()
        }
    }

    @Test fun cancellationIsCheckedWhileSortingOneLargeGroup() {
        val rows = (100 downTo 1).map { row(first.cardId, "row$it", expiry = it.toLong()) }
        var checks = 0
        try {
            OffersBrowsing.groups(rows, OfferGrouping.CARD, "", OfferFilter.ALL, 0) {
                checks++
                if (checks > rows.size + 2) throw CancellationException("Stop sorting")
            }
            fail("Sorting must honor cancellation")
        } catch (_: CancellationException) {
            assertEquals(rows.size + 3, checks)
        }
    }
}
