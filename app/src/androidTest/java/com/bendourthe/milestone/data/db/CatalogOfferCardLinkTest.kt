package com.bendourthe.milestone.data.db

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

class CatalogOfferCardLinkTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var cards: RoomCardRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private val card = CardKey("chase", "c_0000000000000001")
    private val sourceKey = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))
    private fun source(generation: Long = 11, name: String = "CHASE SAPPHIRE") =
        PendingOfferCard(sourceKey, generation, generation, name, "1008")

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, MileStoneDatabase::class.java).build()
        cards = RoomCardRepository(db); links = RoomOfferCardLinkRepository(db)
        RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
        cards.addConnection(Connection("chase", "chase", CardSegment.PERSONAL, 0, 1))
        db.cardDao().setInventoryRead("chase", 10, true)
        db.cardDao().upsertCard(CardEntity("chase", card.cardId, "1008", "Chase Sapphire Preferred", 0, 10, null))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", card.cardId, "b".repeat(64), 10))
    }
    @After fun close() { db.close() }

    @Test fun completeUniqueCatalogIdentityReusesTheExistingCardWithoutConfirmation() = runBlocking {
        val before = cards.allCardsWithBenefits()
        val source = source(); links.recordSource(source)
        assertEquals(1, links.reconcileIssuerInventory("chase", listOf(source), true))
        val resolved = RoomOfferCardLinkRepository(db).resolve(sourceKey)
        assertEquals(card, resolved?.card)
        assertEquals(OfferLinkMethod.CATALOG, resolved?.method)
        assertTrue(links.observePending("chase").first().isEmpty())
        assertEquals(before, cards.allCardsWithBenefits())
    }
    @Test fun eitherPartialInventoryPreventsAutomaticBinding() = runBlocking {
        val source = source(); links.recordSource(source)
        assertEquals(0, links.reconcileIssuerInventory("chase", listOf(source), false))
        db.cardDao().setInventoryRead("chase", 10, false)
        assertEquals(0, links.reconcileIssuerInventory("chase", listOf(source), true))
        assertNull(links.resolve(sourceKey))
    }
    @Test fun staleObservationsCannotCreateAnAlias() = runBlocking {
        val stale = source(); links.recordSource(stale); links.recordSource(source(12))
        assertEquals(0, links.reconcileIssuerInventory("chase", listOf(stale), true))
        assertNull(links.resolve(sourceKey))
    }
    @Test fun anExistingOwnerConfirmationIsNotReplaced() = runBlocking {
        val source = source(); links.recordSource(source)
        assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(sourceKey, source.generation, card))
        assertEquals(0, links.reconcileIssuerInventory("chase", listOf(source), true))
        assertEquals(OfferLinkMethod.OWNER, links.resolve(sourceKey)?.method)
    }
    @Test fun changedIssuerContextCannotKeepAnOldAutomaticAssociation() = runBlocking {
        val first = source(); links.recordSource(first)
        assertEquals(1, links.reconcileIssuerInventory("chase", listOf(first), true))
        val changed = source(12, "Chase Sapphire Reserve"); links.recordSource(changed)
        assertNull(links.resolve(sourceKey))
        assertEquals(0, links.reconcileIssuerInventory("chase", listOf(changed), true))
        assertEquals(1, links.observePending("chase").first().size)
        assertEquals(1, cards.allCardsWithBenefits().size)
    }
    @Test fun anotherConnectionsCardIsNotAnAutomaticCandidate() = runBlocking {
        cards.addConnection(Connection("chase_other", "chase", CardSegment.PERSONAL, 1, 1))
        db.cardDao().setInventoryRead("chase_other", 10, true)
        val other = PendingOfferCard(OfferSourceKey("chase_other", OfferSourceKind.CHASE_ACCOUNT, "c".repeat(64)), 11, 11, "CHASE SAPPHIRE", "1008")
        links.recordSource(other)
        assertEquals(0, links.reconcileIssuerInventory("chase_other", listOf(other), true))
        assertNull(links.resolve(other.key))
    }
}
