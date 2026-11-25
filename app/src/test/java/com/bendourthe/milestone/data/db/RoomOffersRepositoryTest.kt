package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomOffersRepositoryTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var store: RoomOffersRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private val card = CardKey("chase", "c_0000000000000001")
    private val other = CardKey("chase", "c_0000000000000002")
    private val source = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))

    @Before fun setup() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        store = RoomOffersRepository(db)
        links = RoomOfferCardLinkRepository(db)
        RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
        val cards = RoomCardRepository(db)
        cards.addConnection(Connection("chase", "chase", CardSegment.PERSONAL, 0, 1))
        for ((index, key) in listOf(card, other).withIndex()) {
            db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1008", "Fixture $index", index, 1, null))
            db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", key.cardId, (index + 1).toString().repeat(64), 1))
        }
        links.recordSource(PendingOfferCard(source, 1, 1))
        links.confirmByUser(source, 1, card)
    }

    @After fun close() = db.close()
    private fun offer(id: String = "fixture-offer", added: Boolean = false, version: String? = null) =
        MerchantOffer(card, id, "Fixture merchant", "Fixture offer", eligibility = OfferEligibility.ELIGIBLE,
            enrollment = if (added) OfferEnrollment.ADDED else OfferEnrollment.NOT_ADDED, sourceVersion = version, sourceFresh = true)
    private suspend fun apply(time: Long, status: OfferReadStatus, vararg rows: MerchantOffer,
                              target: CardKey = card, generation: Long = 1, verifiedNewVersions: Map<String, String> = emptyMap()) =
        store.applyRead(OfferRead(source, target, generation, time, status, rows.toList(), verifiedNewVersions))
    private suspend fun snapshot() = store.observeOffers(card).first()

    private suspend fun secondSource(): OfferSourceKey {
        val second = OfferSourceKey("chase_other", OfferSourceKind.CHASE_ACCOUNT, "b".repeat(64))
        RoomCardRepository(db).addConnection(Connection("chase_other", "chase", CardSegment.PERSONAL, 1, 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase_other", "chase", card.cardId, "1".repeat(64), 1))
        links.recordSource(PendingOfferCard(second, 1, 1))
        assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(second, 1, card))
        return second
    }

    @Test fun unqualifiedDisplayReadCannotCreateFreshEnrollmentOrHistory() = runTest {
        assertEquals(OfferWrite.APPLIED, apply(10, OfferReadStatus.COMPLETE, offer(added=true).copy(sourceFresh=false)))
        val saved=snapshot()
        assertFalse(saved.offers.single().sourceFresh)
        assertEquals(OfferEnrollment.UNKNOWN,saved.offers.single().enrollment)
        assertEquals(OfferEligibility.UNKNOWN,saved.offers.single().eligibility)
        assertTrue(saved.additionHistory.isEmpty())
        assertFalse(db.offersDao().offers(card.programId,card.cardId).single().sourceFresh)
    }
    @Test fun unqualifiedReadPreservesEarlierConfirmedAdditionWithoutClaimingFreshness() = runTest {
        apply(10,OfferReadStatus.COMPLETE,offer(added=true))
        apply(20,OfferReadStatus.COMPLETE,offer().copy(sourceFresh=false))
        val saved=snapshot()
        assertEquals(OfferEnrollment.ADDED,saved.offers.single().enrollment)
        assertFalse(saved.offers.single().sourceFresh)
        assertEquals(1,saved.additionHistory.size)
        assertEquals(10L,saved.additionHistory.single().confirmedEpochMs)
    }

    @Test fun olderVersionPresenceCannotKeepANewVersionVisibleOrRestoreOldContent() = runTest {
        val second = secondSource()
        apply(10, OfferReadStatus.COMPLETE, offer(added = true, version = "v1"))
        store.applyRead(OfferRead(second, card, 1, 20, OfferReadStatus.COMPLETE, listOf(offer(added = true, version = "v1"))))
        apply(30, OfferReadStatus.COMPLETE, offer(added = true, version = "v2"), verifiedNewVersions = mapOf("fixture-offer" to "v2"))
        apply(40, OfferReadStatus.COMPLETE)
        assertEquals(OfferPresence.NO_LONGER_LISTED, snapshot().offers.single().presence)
        store.applyRead(OfferRead(second, card, 1, 50, OfferReadStatus.COMPLETE,
            listOf(offer(added = true, version = "v1").copy(title = "Old source content"))))
        assertEquals("v2", snapshot().offers.single().sourceVersion)
        assertEquals("Fixture offer", snapshot().offers.single().title)
        assertEquals(OfferPresence.NO_LONGER_LISTED, snapshot().offers.single().presence)
        assertEquals(OfferReadStatus.PARTIAL, snapshot().status)
        store.applyRead(OfferRead(second, card, 1, 60, OfferReadStatus.COMPLETE, listOf(offer(added = true))))
        assertEquals("v2", snapshot().offers.single().sourceVersion)
        assertEquals(2, snapshot().additionHistory.size)
    }

    @Test fun completeAbsenceAffectsOnlyTheSignInThatActuallyObservedTheOffer() = runTest {
        val second = secondSource()
        apply(10, OfferReadStatus.COMPLETE, offer("first-source", added = true), offer("shared-source"))
        store.applyRead(OfferRead(second, card, 1, 20, OfferReadStatus.COMPLETE, listOf(offer("second-source"), offer("shared-source"))))
        assertEquals(OfferPresence.LISTED, snapshot().offers.first { it.id == "first-source" }.presence)
        assertFalse(snapshot().offers.first { it.id == "first-source" }.sourceFresh)
        assertEquals(OfferReadStatus.PARTIAL, snapshot().status)
        store.applyRead(OfferRead(second, card, 1, 30, OfferReadStatus.COMPLETE, emptyList()))
        assertEquals(OfferPresence.LISTED, snapshot().offers.first { it.id == "first-source" }.presence)
        assertEquals(OfferPresence.NO_LONGER_LISTED, snapshot().offers.first { it.id == "second-source" }.presence)
        assertEquals(OfferPresence.LISTED, snapshot().offers.first { it.id == "shared-source" }.presence)
        assertFalse(snapshot().confirmedEmpty)
        apply(40, OfferReadStatus.COMPLETE)
        assertTrue(snapshot().confirmedEmpty)
        assertEquals(1, snapshot().additionHistory.size)
    }

    @Test fun completeReadPersistsAndIsVisibleThroughAnotherRepositoryInstance() = runTest {
        assertEquals(OfferWrite.APPLIED, apply(10, OfferReadStatus.COMPLETE, offer()))
        val saved = RoomOffersRepository(db).observeOffers(card).first()
        assertEquals(1, saved.offers.size)
        assertEquals(OfferReadStatus.COMPLETE, saved.status)
        assertEquals(10L, saved.observedEpochMs)
        assertTrue(saved.offers.single().sourceFresh)
        assertTrue(store.observeOffers(other).first().offers.isEmpty())
    }

    @Test fun partialAndFailedReadsNeverRemoveExistingRowsOrAdditionHistory() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true), offer("other"))
        apply(20, OfferReadStatus.PARTIAL, offer("new"))
        assertEquals(3, snapshot().offers.size)
        assertFalse(snapshot().offers.first { it.id == "fixture-offer" }.sourceFresh)
        assertEquals(OfferEnrollment.ADDED, snapshot().offers.first { it.id == "fixture-offer" }.enrollment)
        apply(30, OfferReadStatus.FAILED)
        assertEquals(3, snapshot().offers.size)
        assertTrue(snapshot().offers.none { it.sourceFresh })
        assertEquals(1, snapshot().additionHistory.size)
    }

    @Test fun completeAbsenceRetainsHistoryButExcludesTheOfferFromCurrentPresence() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true))
        apply(20, OfferReadStatus.COMPLETE)
        val saved = snapshot()
        assertEquals(OfferPresence.NO_LONGER_LISTED, saved.offers.single().presence)
        assertEquals(10L, saved.offers.single().lastConfirmedAddedEpochMs)
        assertEquals(OfferEnrollment.ADDED, saved.offers.single().enrollment)
        assertFalse(saved.offers.single().sourceFresh)
        assertTrue(saved.confirmedEmpty)
        assertEquals(1, saved.additionHistory.size)
    }

    @Test fun staleAndConflictingReadsCannotUndoConfirmedAddition() = runTest {
        apply(20, OfferReadStatus.COMPLETE, offer(added = true))
        assertEquals(OfferWrite.STALE, apply(19, OfferReadStatus.COMPLETE, offer()))
        assertEquals(OfferWrite.STALE, apply(20, OfferReadStatus.COMPLETE))
        apply(30, OfferReadStatus.COMPLETE, offer())
        assertEquals(OfferEnrollment.ADDED, snapshot().offers.single().enrollment)
        assertEquals(20L, snapshot().offers.single().lastConfirmedAddedEpochMs)
        assertFalse(snapshot().offers.single().sourceFresh)
    }

    @Test fun reappearanceKeepsSameVersionHistoryAndVerifiedNewVersionDoesNotEraseOldHistory() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true, version = "v1"))
        apply(20, OfferReadStatus.COMPLETE)
        apply(30, OfferReadStatus.COMPLETE, offer(version = "v1"))
        assertEquals(OfferPresence.LISTED, snapshot().offers.single().presence)
        assertEquals(OfferEnrollment.ADDED, snapshot().offers.single().enrollment)
        apply(40, OfferReadStatus.COMPLETE, offer(version = "v2"), verifiedNewVersions = mapOf("fixture-offer" to "v2"))
        assertEquals(OfferEnrollment.NOT_ADDED, snapshot().offers.single().enrollment)
        assertNull(snapshot().offers.single().lastConfirmedAddedEpochMs)
        assertEquals(1, snapshot().additionHistory.size)
        apply(50, OfferReadStatus.COMPLETE, offer(added = true, version = "v2"))
        assertEquals(setOf("v1", "v2"), snapshot().additionHistory.map { it.sourceVersion }.toSet())
    }

    @Test fun changedVersionAloneAndPreviouslyConfirmedVersionCannotResetCurrentHistory() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true, version = "v1"))
        apply(20, OfferReadStatus.COMPLETE, offer(version = "v2"))
        assertEquals("v1", snapshot().offers.single().sourceVersion)
        assertFalse(snapshot().offers.single().sourceFresh)
        apply(30, OfferReadStatus.COMPLETE, offer(added = true, version = "v2"), verifiedNewVersions = mapOf("fixture-offer" to "v2"))
        apply(40, OfferReadStatus.COMPLETE, offer(version = "v1"), verifiedNewVersions = mapOf("fixture-offer" to "v1"))
        assertEquals("v2", snapshot().offers.single().sourceVersion)
        assertEquals(OfferEnrollment.ADDED, snapshot().offers.single().enrollment)
        assertFalse(snapshot().offers.single().sourceFresh)
        assertEquals(2, snapshot().additionHistory.size)
    }

    @Test fun unverifiedVersionOnUnaddedOfferCannotInventAddition() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(version = "v1"))
        apply(20, OfferReadStatus.COMPLETE, offer(added = true, version = "v2"))
        assertEquals(OfferEnrollment.UNKNOWN, snapshot().offers.single().enrollment)
        assertEquals(OfferEligibility.UNKNOWN, snapshot().offers.single().eligibility)
        assertFalse(snapshot().offers.single().sourceFresh)
        assertNull(snapshot().offers.single().lastConfirmedAddedEpochMs)
        assertTrue(snapshot().additionHistory.isEmpty())
    }

    @Test fun staleGenerationWrongCardAndRemovedCoverageAreRejectedWithoutChanges() = runTest {
        assertEquals(OfferWrite.BINDING, apply(10, OfferReadStatus.COMPLETE, target = other))
        assertEquals(OfferWrite.BINDING, apply(10, OfferReadStatus.COMPLETE, generation = 2))
        links.recordSource(PendingOfferCard(source, 2, 2))
        assertEquals(OfferWrite.BINDING, apply(10, OfferReadStatus.COMPLETE))
        db.cardDao().deleteCoverage("chase", listOf(card.cardId))
        assertEquals(OfferWrite.BINDING, apply(10, OfferReadStatus.COMPLETE, generation = 2))
        assertEquals(OfferReadStatus.NOT_CHECKED, snapshot().status)
    }

    @Test fun sameOfferOnAnotherCardRemainsIndependentAndUnknownStateIsNotInvented() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true))
        val secondSource = source.copy(accountHash = "b".repeat(64))
        links.recordSource(PendingOfferCard(secondSource, 1, 1))
        links.confirmByUser(secondSource, 1, other)
        val secondOffer = offer().copy(card = other, eligibility = OfferEligibility.UNKNOWN, enrollment = OfferEnrollment.UNKNOWN)
        assertEquals(OfferWrite.APPLIED, store.applyRead(OfferRead(secondSource, other, 1, 10, OfferReadStatus.COMPLETE, listOf(secondOffer))))
        val saved = store.observeOffers(other).first().offers.single()
        assertEquals(OfferEligibility.UNKNOWN, saved.eligibility)
        assertEquals(OfferEnrollment.UNKNOWN, saved.enrollment)
        assertEquals(OfferEnrollment.ADDED, snapshot().offers.single().enrollment)
    }

    @Test fun deletingACardCascadesItsOffersAndHistoryOnly() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true))
        db.cardDao().deleteCards("chase", listOf(card.cardId))
        assertTrue(snapshot().offers.isEmpty())
        assertTrue(snapshot().additionHistory.isEmpty())
        assertEquals(OfferReadStatus.NOT_CHECKED, snapshot().status)
        assertNotNull(db.cardDao().card("chase", other.cardId))
    }
}
