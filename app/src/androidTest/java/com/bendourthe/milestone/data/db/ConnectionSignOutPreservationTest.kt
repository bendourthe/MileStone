package com.bendourthe.milestone.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConnectionSignOutPreservationTest {
    @Test
    fun clearingSignedOutCoveragePreservesDeclarationAndSharedDataWithoutAuthorizingOldOfferLinks() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
            val cards = RoomCardRepository(db)
            val legacy = Connection("chase", "chase", CardSegment.BUSINESS, 4, 17)
            val other = Connection("chase_2", "chase", CardSegment.PERSONAL, 9, 18)
            assertTrue(cards.addConnection(legacy))
            assertTrue(cards.addConnection(other))
            val sharedSource = SourceCard("1".repeat(64), "Synthetic shared card", "1234")
            val exclusiveSource = SourceCard("2".repeat(64), "Synthetic exclusive card", "5678")
            cards.applyConnectionInventory(ConnectionInventory("chase", legacy.connectionId,
                listOf(sharedSource, exclusiveSource), true), 20)
            cards.applyConnectionInventory(ConnectionInventory("chase", other.connectionId,
                listOf(sharedSource), true), 30)
            fun key(id: String) = com.bendourthe.milestone.domain.CardKey("chase", id)
            val shared = key(db.cardDao().coverageByBinding("chase", sharedSource.bindingHash).first().cardId)
            val exclusive = key(db.cardDao().coverageByBinding("chase", exclusiveSource.bindingHash).single().cardId)
            val periodEnd = LocalDate.of(2027, 1, 31)
            for (card in listOf(shared, exclusive)) {
                val benefits = assignBenefitKeys(card, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED,
                    "Synthetic credit", 1000, 500, 1500, "Synthetic period", completed = false)))
                cards.applyCardBenefits(card, benefits, 31)
                assertTrue(cards.recordReminder(ReminderRecord(card, benefits.single().stableKey, periodEnd, 32)))
            }
            val sharedBenefits = cards.observeBenefits(shared).first()
            val exclusiveBenefits = cards.observeBenefits(exclusive).first()
            val otherBefore = cards.connection(other.connectionId)
            val otherCoverageBefore = db.cardDao().coverageOf(other.connectionId)
            val links = RoomOfferCardLinkRepository(db)
            val source = OfferSourceKey(legacy.connectionId, OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))
            links.recordSource(PendingOfferCard(source, 1, 33))
            assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(source, 1, shared))
            assertNotNull(links.resolve(source))

            cards.clearConnectionCoverage(legacy.connectionId)

            assertEquals(legacy, cards.connection(legacy.connectionId))
            assertTrue(db.cardDao().coverageOf(legacy.connectionId).isEmpty())
            assertEquals(otherBefore, cards.connection(other.connectionId))
            assertEquals(otherCoverageBefore, db.cardDao().coverageOf(other.connectionId))
            val remaining = cards.observeCards("chase").first().single()
            assertEquals(shared, remaining.key)
            assertEquals(CardSegment.PERSONAL, remaining.segment)
            assertEquals(sharedBenefits, cards.observeBenefits(shared).first())
            assertTrue(cards.reminderSent(sharedBenefits.single().stableKey, periodEnd))
            assertTrue(cards.observeBenefits(exclusive).first().isEmpty())
            assertFalse(cards.reminderSent(exclusiveBenefits.single().stableKey, periodEnd))
            assertTrue(links.sources(legacy.connectionId).any { it.key == source })
            assertNull(links.resolve(source))

            cards.clearConnectionCoverage(legacy.connectionId)
            assertEquals(legacy, cards.connection(legacy.connectionId))
            assertEquals(otherCoverageBefore, db.cardDao().coverageOf(other.connectionId))
            assertEquals(sharedBenefits, cards.observeBenefits(shared).first())
        } finally { db.close() }
    }
}
