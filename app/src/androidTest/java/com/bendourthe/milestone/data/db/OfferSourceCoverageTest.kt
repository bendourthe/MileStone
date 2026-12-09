package com.bendourthe.milestone.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfferSourceCoverageTest {
    @Test fun realAndroidStoreKeepsEachSignInsPresenceUntilThatSourceReportsAbsence() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
            val cards = RoomCardRepository(db)
            val key = CardKey("chase", "c_0000000000000001")
            db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1008", "Fixture card", 0, 1, null))
            val links = RoomOfferCardLinkRepository(db)
            val sources = listOf("chase", "chase_other").mapIndexed { index, id ->
                cards.addConnection(Connection(id, "chase", CardSegment.PERSONAL, index, 1))
                db.cardDao().upsertCoverage(CardCoverageEntity(id, "chase", key.cardId, "a".repeat(64), 1))
                val source = OfferSourceKey(id, OfferSourceKind.CHASE_ACCOUNT, (if (index == 0) "b" else "c").repeat(64))
                links.recordSource(PendingOfferCard(source, 1, 1))
                assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(source, 1, key))
                source
            }
            val store = RoomOffersRepository(db)
            fun row(id: String) = MerchantOffer(key, id, "Fixture merchant", "Fixture offer")
            store.applyRead(OfferRead(sources[0], key, 1, 10, OfferReadStatus.COMPLETE, listOf(row("first"), row("shared"))))
            store.applyRead(OfferRead(sources[1], key, 1, 20, OfferReadStatus.COMPLETE, listOf(row("second"), row("shared"))))
            store.applyRead(OfferRead(sources[1], key, 1, 30, OfferReadStatus.COMPLETE, emptyList()))
            val saved = RoomOffersRepository(db).observeOffers(key).first()
            assertEquals(OfferReadStatus.PARTIAL, saved.status)
            assertEquals(setOf("first", "shared"), saved.offers.filter { it.presence == OfferPresence.LISTED }.map { it.id }.toSet())
            assertTrue(saved.offers.none { it.sourceFresh })
            store.applyRead(OfferRead(sources[0], key, 1, 40, OfferReadStatus.COMPLETE, emptyList()))
            assertTrue(store.observeOffers(key).first().confirmedEmpty)
            assertEquals(3, store.observeOffers(key).first().offers.size)
            cards.deleteProgramCards("chase")
            assertTrue(db.offersDao().presence("chase", key.cardId).isEmpty())
        } finally { db.close() }
    }
}
