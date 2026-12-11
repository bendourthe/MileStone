package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AmexAddedOffersStoreTest {
    @Test fun addedOffersAreVisibleOnExactCardAndStaleProductCannotWrite() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val cards = RoomCardRepository(db)
            val store = RoomOffersRepository(db)
            val links = RoomOfferCardLinkRepository(db)
            RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
            cards.addConnection(Connection("amex", "amex", CardSegment.PERSONAL, 0, 1))
            val source = OfferSourceKey("amex", OfferSourceKind.AMEX_CARD, "e".repeat(64))
            val card = CardKey("amex", "12345")
            val saved = CardEntity("amex", card.cardId, card.cardId, "Hilton Honors American Express Aspire Card", 0, 1, null)
            db.cardDao().upsertCard(saved)
            links.recordSource(PendingOfferCard(source, 1, 1, saved.name, card.cardId))
            val offer = MerchantOffer(card, "b".repeat(64), "Example", "Example offer",
                enrollment = OfferEnrollment.ADDED, sourceFresh = true)
            fun read(time: Long) = OfferRead(source, card, 1, time, OfferReadStatus.PARTIAL, listOf(offer))
            assertEquals(OfferWrite.APPLIED, store.applyRead(read(2)))
            assertTrue(store.observeOffers(card).first().offers.single().isCurrentAdded())
            val ledger = RoomOfferActionLedger(db)
            ledger.enqueueRead(read(2))
            assertEquals(OfferActionState.ADDED, ledger.observeCardWork(card).first().single().state)
            assertEquals(0, ledger.pendingCount(card))
            assertTrue(db.cardDao().coverageOfCard("amex", card.cardId).isEmpty())
            val available = offer.copy(id = "c".repeat(64), eligibility = OfferEligibility.ELIGIBLE,
                enrollment = OfferEnrollment.NOT_ADDED)
            val candidate = OfferRead(source, card, 1, 3, OfferReadStatus.PARTIAL, listOf(available))
            store.applyRead(candidate)
            ledger.enqueueRead(candidate)
            val work = ledger.nextForCard(card, 1).single()
            val request = "r_" + "1".repeat(32)
            val rule = OfferRestriction.Exclusive("d".repeat(64), "e".repeat(64), true, setOf(source.accountHash))
            assertTrue(ledger.reserve(work.id, request, rule, 4) is OfferReservation.Reserved)
            assertTrue(ledger.markAttempted(work.id, request, ledger.controls(card).revision, 5))
            ledger.markUnknown(work.id, request, 6)
            val later = OfferRead(source, card, 1, 7, OfferReadStatus.PARTIAL,
                listOf(available.copy(enrollment = OfferEnrollment.ADDED)))
            store.applyRead(later)
            ledger.enqueueRead(later)
            assertEquals(OfferActionState.UNKNOWN, ledger.observeCardWork(card).first().single { it.id == work.id }.state)
            assertTrue(ledger.reconcile(work.id, OfferEnrollmentConfirmation(work.target, 7, OfferEnrollment.ADDED), 8))
            assertEquals(OfferActionState.ADDED, ledger.observeCardWork(card).first().single { it.id == work.id }.state)
            cards.updateCardProduct(card, "Hilton Honors American Express Surpass Card", 9)
            assertNull(links.resolve(source))
            assertEquals(OfferWrite.BINDING, store.applyRead(read(10)))
            assertFalse(store.observeOffers(card).first().offers.any { it.isCurrentAdded() })
        } finally {
            db.close()
        }
    }
}
