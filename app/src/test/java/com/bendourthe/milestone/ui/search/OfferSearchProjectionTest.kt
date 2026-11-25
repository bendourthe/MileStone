package com.bendourthe.milestone.ui.search

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class OfferSearchProjectionTest {
    private val program = StaticCatalogRepository().program("chase")!!
    private val first = Card("chase", "1008", "Fixture first", 0, null, null, cardId = "c_0000000000000001")
    private val second = Card("chase", "1008", "Fixture second", 1, null, null, cardId = "c_0000000000000002")
    private fun offer(card: Card = first, version: String? = null) = MerchantOffer(card.key, "private-source-key", "Caf\u00e9", "Literal <script> offer", sourceVersion = version)
    private fun input(offers: Map<CardKey, SearchOfferSource> = mapOf(
        first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer()), 10),
        second.key to SearchOfferSource(OfferReadStatus.PARTIAL, listOf(offer(second)), 10),
    )) = SearchInput(listOf(SearchProgramSource(program, 1, AccountStatus.CONNECTED)), mapOf(first to emptyList(), second to emptyList()), emptyMap(), offers)
    private fun factory() = SearchSnapshotFactory({ 0 }, ZoneId.of("UTC"), Locale.US)

    @Test fun repeatedMerchantAndCampaignProduceIndependentExactCardTargets() {
        val snapshot = factory().build(input())
        val results = GlobalSearch.match("cafe", snapshot.prepared)
        assertEquals(2, results.count(SearchTab.OFFERS))
        assertEquals(0, results.count(SearchTab.BENEFITS))
        assertEquals(0, results.count(SearchTab.REWARDS))
        assertEquals(SearchTab.OFFERS, results.initialTab)
        val targets = results.groups(SearchTab.OFFERS).flatMap { it.hits }.map { it.entry.target as SearchTarget.OfferTarget }
        assertEquals(setOf(first.key, second.key), targets.map { it.card }.toSet())
        assertEquals(1, targets.map { it.offerId }.toSet().size)
    }

    @Test fun accentedAndLiteralTextMatchWhilePrivateKeysAndCardEndingsDoNot() {
        val snapshot = factory().build(input())
        assertEquals(2, GlobalSearch.match("CAF\u00c9", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(2, GlobalSearch.match("script", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(0, GlobalSearch.match("private-source-key", snapshot.prepared).count)
        assertEquals(0, GlobalSearch.match("1008", snapshot.prepared).count)
        assertEquals(2, GlobalSearch.match("unclassified", snapshot.prepared).count(SearchTab.OFFERS))
    }

    @Test fun partialUnknownRowsDoNotInventEligibilityOrConfirmedEnrollment() {
        val snapshot = factory().build(input())
        val entries = snapshot.entries.filter { it.kind == SearchKind.OFFER }
        assertTrue(entries.all { it.enrollment == "Needs attention" })
        assertEquals("Offers list incomplete", entries.single { (it.target as SearchTarget.OfferTarget).card == second.key }.freshnessNote)
        assertEquals(2, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(1, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.REWARDS))
        assertEquals(2, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.BENEFITS))
    }

    @Test fun versionChangeAndCardRemovalRejectTheOldExactDestination() {
        val factory = factory()
        val original = input(mapOf(first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer(version = "v1")), 10)))
        val snapshot = factory.build(original)
        val target = snapshot.entries.single { it.kind == SearchKind.OFFER }.target
        assertTrue(factory.contains(original, target))
        val changed = input(mapOf(first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer(version = "v2")), 20)))
        assertFalse(factory.contains(changed, target))
        assertNotSame(snapshot.revision, factory.build(changed).revision)
        assertFalse(factory.contains(original.copy(cards = emptyMap()), target))
        assertEquals(0, factory.build(original.copy(cards = emptyMap())).entries.count { it.kind == SearchKind.OFFER })
    }
}
