package com.bendourthe.milestone.domain

import org.junit.Assert.*
import org.junit.Test

class OfferCardReconciliationTest {
    private fun card(id: Int, name: String = "Chase Sapphire Preferred", ending: String? = "1008") =
        Card("chase", ending, name, 0, 1, 1, cardId = "c_" + id.toString().padStart(16, '0'))
    private fun source(id: Char = 'a', name: String? = "CHASE SAPPHIRE", ending: String? = "1008", connection: String = "chase") =
        PendingOfferCard(OfferSourceKey(connection, OfferSourceKind.CHASE_ACCOUNT, id.toString().repeat(64)), 1, 1, name, ending)

    @Test fun catalogAliasAndEndingReuseTheExistingCardKey() {
        val source = source(); val card = card(1)
        assertEquals(mapOf(source.key to card.key), OfferCardReconciliation.matches(listOf(source), listOf(card), true))
    }
    @Test fun namesOrEndingsAloneNeverMatch() {
        assertTrue(OfferCardReconciliation.matches(listOf(source()), listOf(card(1, ending = "1009")), true).isEmpty())
        assertTrue(OfferCardReconciliation.matches(listOf(source()), listOf(card(1, name = "Chase Sapphire Reserve")), true).isEmpty())
        assertTrue(OfferCardReconciliation.matches(listOf(source(name = "Unknown nickname")), listOf(card(1)), true).isEmpty())
        assertTrue(OfferCardReconciliation.matches(listOf(source(ending = null)), listOf(card(1)), true).isEmpty())
    }
    @Test fun duplicateStoredProductAndEndingRemainUnresolved() {
        assertTrue(OfferCardReconciliation.matches(listOf(source()), listOf(card(1), card(2)), true).isEmpty())
    }
    @Test fun duplicateIssuerProductAndEndingRemainUnresolved() {
        assertTrue(OfferCardReconciliation.matches(listOf(source('a'), source('b')), listOf(card(1)), true).isEmpty())
    }
    @Test fun partialInventoriesAndMixedConnectionsNeverMatch() {
        assertTrue(OfferCardReconciliation.matches(listOf(source()), listOf(card(1)), false).isEmpty())
        assertTrue(OfferCardReconciliation.matches(listOf(source(), source('b', connection = "chase_other")), listOf(card(1)), true).isEmpty())
    }
    @Test fun orderAndInventorySizeDoNotDetermineTheAssociation() {
        val cards = (1..7).map { card(it, ending = (2000 + it).toString()) }
        val sources = cards.mapIndexed { i, card -> source(('0'.code + i).toChar(), ending = card.lastDigits) }
        val matches = OfferCardReconciliation.matches(sources.reversed(), cards.shuffled(), true)
        assertEquals(sources.zip(cards).associate { (source, card) -> source.key to card.key }, matches)
    }
}
