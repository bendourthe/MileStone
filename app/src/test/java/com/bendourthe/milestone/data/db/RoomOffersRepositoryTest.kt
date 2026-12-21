package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import java.util.Collections
import java.util.concurrent.Executor
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomOffersRepositoryTest {
    private val queries = Collections.synchronizedList(mutableListOf<String>())
    private val queryBindCounts = Collections.synchronizedList(mutableListOf<Int>())
    private lateinit var db: MileStoneDatabase
    private lateinit var store: RoomOffersRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private val card = CardKey("chase", "c_0000000000000001")
    private val other = CardKey("chase", "c_0000000000000002")
    private val source = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))

    @Before fun setup() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().setQueryCallback({ sql, args -> queries.add(sql); queryBindCounts.add(args.size) }, Executor { it.run() }).build()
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

    @Test fun termsReadOnceStayUntilTheOfferVersionChanges() = runTest {
        // Owner decision 2026-12-19: Chase terms are read once from an offer's details; later list reads lack them.
        val terms = "Fixture terms: offer valid on one purchase of 10 dollars or more."
        apply(10, OfferReadStatus.COMPLETE, offer(added = true, version = "v1").copy(terms = terms))
        apply(20, OfferReadStatus.COMPLETE, offer(added = true, version = "v1"))
        assertEquals(terms, snapshot().offers.single().terms)
        apply(30, OfferReadStatus.COMPLETE, offer(added = true, version = "v1").copy(terms = "Fixture terms, revised by the issuer."))
        assertEquals("Fixture terms, revised by the issuer.", snapshot().offers.single().terms)
        apply(40, OfferReadStatus.COMPLETE, offer(added = true, version = "v2"), verifiedNewVersions = mapOf("fixture-offer" to "v2"))
        assertNull("A new offer version starts without the old terms", snapshot().offers.single().terms)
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

    @Test fun manualDiscoveryKeepsRemovedOffersUntilCleanupAndRetainsHistory() = runTest {
        val expired = offer("expired", added = true).copy(expiryEpochDay = 3)
        apply(10, OfferReadStatus.COMPLETE, offer("withdrawn", added = true), expired)
        val read = OfferRead(source, card, 1, 20, OfferReadStatus.COMPLETE, listOf(expired, offer("current")), deferCleanup = true)
        assertEquals(OfferWrite.APPLIED, store.applyRead(read))
        assertTrue(snapshot().offers.all { it.presence == OfferPresence.LISTED })
        val progress = mutableListOf<Pair<Int, Int>>()
        assertEquals(mapOf(card to 2), store.finishManualCleanup(listOf(read), 4) { done, total -> progress += done to total })
        val saved = snapshot().offers.associateBy { it.id }
        assertEquals(OfferPresence.NO_LONGER_LISTED, saved.getValue("withdrawn").presence)
        assertEquals(OfferPresence.EXPIRED, saved.getValue("expired").presence)
        assertEquals(OfferPresence.LISTED, saved.getValue("current").presence)
        assertEquals(listOf(0 to 2, 2 to 2), progress)
        assertEquals(2, snapshot().additionHistory.size)
        val next = OfferRead(source, card, 1, 30, OfferReadStatus.COMPLETE, listOf(expired, offer("current")), deferCleanup = true)
        store.applyRead(next)
        assertEquals(emptyMap<CardKey, Int>(), store.finishManualCleanup(listOf(next), 4) { _, _ -> })
    }

    @Test fun manualCleanupCannotRemoveAnOfferSeenAfterItsDiscoveryRead() = runTest {
        apply(10, OfferReadStatus.COMPLETE, offer("returned"))
        val read = OfferRead(source, card, 1, 20, OfferReadStatus.COMPLETE, emptyList(), deferCleanup = true)
        store.applyRead(read)
        apply(30, OfferReadStatus.PARTIAL, offer("returned", added = true))
        assertEquals(emptyMap<CardKey, Int>(), store.finishManualCleanup(listOf(read), 4) { _, _ -> })
        assertEquals(OfferPresence.LISTED, snapshot().offers.single().presence)
        assertEquals(1, snapshot().additionHistory.size)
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
    @Test fun batchEmptyAndExactSelectedKeysDoNotLeakAcrossProgramsOrSeparators() = runTest {
        assertTrue(store.observeOffers(emptySet()).first().isEmpty())
        // These pairs collide under plain concatenation; a supplementary code point also checks SQLite length parity.
        val keys = listOf(CardKey("scope:", "11008"), CardKey("scope:1", "1008"),
            CardKey("scope:\uD83D\uDE80", "1008"), CardKey("chase", "1008"))
        for ((index, key) in keys.withIndex()) {
            if (key.programId != "chase") RoomAccountRepository(db).addAccount(key.programId, AccountStatus.CONNECTED, 1)
            db.cardDao().upsertCard(CardEntity(key.programId, key.cardId, "1008", "Batch fixture", index, 1, null))
            db.offersDao().upsertSnapshot(OfferSnapshotEntity(key.programId, key.cardId, null, 1, 10, OfferReadStatus.FAILED.name))
            db.offersDao().upsertOffers(listOf(MerchantOfferEntity(key.programId, key.cardId, "same-offer", "Merchant", "Fixture $index",
                null, OfferEligibility.UNKNOWN.name, OfferEnrollment.UNKNOWN.name, null, null, null, null, null, null,
                OfferPresence.LISTED.name, false, 10, null)))
        }
        val selected = setOf(keys[0], keys[2], card)
        val batch = store.observeOffers(selected).first()
        assertEquals(selected, batch.keys)
        assertEquals("Fixture 0", batch.getValue(keys[0]).offers.single().title)
        assertEquals("Fixture 2", batch.getValue(keys[2]).offers.single().title)
        assertEquals(OfferReadStatus.NOT_CHECKED, batch.getValue(card).status)
        assertTrue(batch.all { (key, snapshot) -> snapshot.card == key && snapshot.offers.all { it.card == key } })
    }

    @Test fun batchObservesEqualCountUpdatesAndPreservesPartialAndFailedHistory() = runBlocking {
        apply(10, OfferReadStatus.COMPLETE, offer(added = true), offer("retained"))
        val emissions = Channel<Map<CardKey, OfferSnapshot>>(Channel.UNLIMITED)
        val observer = launch(Dispatchers.Unconfined) { store.observeOffers(setOf(card, other)).collect { emissions.send(it) } }
        try {
            withTimeout(10_000) { emissions.receive() }
            apply(20, OfferReadStatus.PARTIAL, offer(added = true).copy(title = "Changed without a new row"))
            val partial = withTimeout(10_000) {
                var next = emissions.receive()
                while (next.getValue(card).observedEpochMs != 20L) next = emissions.receive()
                next.getValue(card)
            }
            assertEquals(OfferReadStatus.PARTIAL, partial.status)
            assertEquals(2, partial.offers.size)
            assertEquals("Changed without a new row", partial.offers.single { it.id == "fixture-offer" }.title)
            assertFalse(partial.offers.single { it.id == "retained" }.sourceFresh)
            assertEquals(1, partial.additionHistory.size)
            apply(30, OfferReadStatus.FAILED)
            val failed = withTimeout(10_000) {
                var next = emissions.receive()
                while (next.getValue(card).observedEpochMs != 30L) next = emissions.receive()
                next.getValue(card)
            }
            assertEquals(OfferReadStatus.FAILED, failed.status)
            assertEquals(2, failed.offers.size)
            assertTrue(failed.offers.none { it.sourceFresh })
            assertEquals(partial.additionHistory, failed.additionHistory)
        } finally { observer.cancelAndJoin(); emissions.close() }
    }

    @Test fun manyCardBatchHasConstantProjectionQueryBudget() = runBlocking {
        val selected = (1..128).map { CardKey("chase", "c_" + it.toString(16).padStart(16, '0')) }.toSet()
        for (key in selected) {
            db.cardDao().upsertCard(CardEntity(key.programId, key.cardId, "1008", "Budget fixture", 0, 1, null))
            db.offersDao().upsertSnapshot(OfferSnapshotEntity(key.programId, key.cardId, null, 1, 10, OfferReadStatus.FAILED.name))
        }
        fun projectionQueries() = synchronized(queries) {
            queries.count { sql -> sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                listOf("offer_snapshots", "merchant_offers", "offer_additions", "offer_source_presence").any { sql.contains(it) } }
        }
        queries.clear()
        store.observeOffers(setOf(card)).first()
        val single = projectionQueries()
        queries.clear()
        val emissions = Channel<Map<CardKey, OfferSnapshot>>(Channel.UNLIMITED)
        val observer = launch(Dispatchers.Unconfined) { store.observeOffers(selected).collect { emissions.send(it) } }
        try {
            val batch = withTimeout(10_000) { emissions.receive() }
            val many = projectionQueries()
            assertEquals(128, batch.size)
            assertTrue("Single batch must exercise the four-table projection", single >= 4)
            assertTrue("128 cards must use a bounded number of projection queries: $many", many in 4..6)
            assertTrue("Query count must not grow with card count", many <= single + 1)
            queries.clear()
            db.offersDao().upsertSnapshot(OfferSnapshotEntity(card.programId, card.cardId, null, 1, 20, OfferReadStatus.FAILED.name))
            withTimeout(10_000) {
                while (emissions.receive().getValue(card).observedEpochMs != 20L) { /* Await the committed update. */ }
            }
            val updated = projectionQueries()
            assertTrue("One changed card must keep the 128-card update query budget bounded: $updated", updated in 4..6)
        } finally { observer.cancelAndJoin(); emissions.close() }
    }

    @Test fun selectionAboveSqliteBindLimitPreservesEveryKeyAndCrossChunkStoredRows() = runBlocking {
        val selected = (1..1200).map { CardKey("chase", "c_" + it.toString(16).padStart(16, '0')) }
        val stored = listOf(selected[0], selected[900], selected[1199])
        for ((index, key) in stored.withIndex()) {
            db.cardDao().upsertCard(CardEntity(key.programId, key.cardId, "1008", "Chunk fixture", index, 1, null))
            db.offersDao().upsertSnapshot(OfferSnapshotEntity(key.programId, key.cardId, null, 1, 10, OfferReadStatus.FAILED.name))
            db.offersDao().upsertOffers(listOf(MerchantOfferEntity(key.programId, key.cardId, "chunk-offer", "Merchant", "Chunk row $index",
                null, OfferEligibility.UNKNOWN.name, OfferEnrollment.UNKNOWN.name, null, null, null, null, null, null,
                OfferPresence.LISTED.name, false, 10, null)))
        }
        queryBindCounts.clear()
        val batch = store.observeOffers(selected.toSet()).first()
        assertEquals(selected.toSet(), batch.keys)
        assertEquals(1200, batch.size)
        for ((index, key) in stored.withIndex()) {
            assertEquals(key, batch.getValue(key).offers.single().card)
            assertEquals("Chunk row $index", batch.getValue(key).offers.single().title)
        }
        assertEquals(stored.toSet(), batch.filterValues { it.offers.isNotEmpty() }.keys)
        assertTrue(batch.filterKeys { it !in stored }.values.all { it.status == OfferReadStatus.NOT_CHECKED && it.offers.isEmpty() })
        val bindings = synchronized(queryBindCounts) { queryBindCounts.toList() }
        assertTrue("Queries must respect Android's minimum bind-variable limit", bindings.all { it <= 999 })
        assertTrue("The first backend-sized chunk must be queried", bindings.any { it == 900 })
        assertTrue("The final selected keys must be queried without truncation", bindings.any { it == 300 })
    }

}
