package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.ChaseOfferAccount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RoomOfferCardLinkRepositoryTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var links: RoomOfferCardLinkRepository
    private lateinit var cards: RoomCardRepository
    private val first = CardKey("chase", "c_0000000000000001")
    private val second = CardKey("chase", "c_0000000000000002")
    private val other = CardKey("chase", "c_0000000000000003")
    private val key = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "c".repeat(64))
    private fun source(generation: Long = 1, key: OfferSourceKey = this.key) = PendingOfferCard(key, generation, generation, "Fixture source", "1008")

    @Before fun setup() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        links = RoomOfferCardLinkRepository(db)
        cards = RoomCardRepository(db)
        val accounts = RoomAccountRepository(db)
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        cards.addConnection(Connection("chase", "chase", CardSegment.PERSONAL, 0, 1))
        cards.addConnection(Connection("chase_2", "chase", CardSegment.BUSINESS, 1, 1))
        for ((index, card) in listOf(first, second, other).withIndex()) {
            db.cardDao().upsertCard(CardEntity("chase", card.cardId, "1008", "Fixture card $index", index, 1, null))
        }
        db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", first.cardId, "a".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", second.cardId, "b".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase_2", "chase", first.cardId, "a".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase_2", "chase", other.cardId, "e".repeat(64), 1))
    }

    @After fun close() = db.close()

    @Test fun unconfirmedSourceDoesNotResolveAndCandidatesUseConnectionCoverage() = runTest {
        assertEquals(OfferSourceWrite.APPLIED, links.recordSource(source()))
        assertEquals(listOf(source()), links.observePending("chase").first())
        assertNull(links.resolve(key))
        assertEquals(setOf(first, second), links.observeCandidates(key).first().toSet())
        assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(key, 1, first))
        assertEquals(first, links.resolve(key)?.card)
        assertEquals(OfferLinkMethod.OWNER, links.resolve(key)?.method)
        assertTrue(links.observePending("chase").first().isEmpty())
    }

    @Test fun sameEndingsAndOverlappingConnectionsNeverSelectOrMergeCards() = runTest {
        val secondKey = key.copy(accountHash = "d".repeat(64))
        val linkedConnection = key.copy(connectionId = "chase_2")
        links.recordSource(source())
        links.recordSource(source(key = secondKey))
        links.recordSource(source(key = linkedConnection))
        links.confirmByUser(key, 1, first)
        assertEquals(listOf(second), links.observeCandidates(secondKey).first())
        links.confirmByUser(secondKey, 1, second)
        assertEquals(first, links.resolve(key)?.card)
        assertEquals(second, links.resolve(secondKey)?.card)
        assertNull(links.resolve(linkedConnection))
        links.confirmByUser(linkedConnection, 1, first)
        assertEquals(first, links.resolve(linkedConnection)?.card)
        assertEquals(3, cards.observeCards("chase").first().size)
    }

    @Test fun rejectsOtherConnectionForeignProgramAndLegacyCardTargets() = runTest {
        links.recordSource(source())
        for (target in listOf(other, CardKey("amex", "1008"), CardKey("chase", "1008"))) {
            assertEquals(OfferLinkConfirmation.INVALID_CARD, links.confirmByUser(key, 1, target))
        }
        assertNull(links.resolve(key))
        assertEquals(OfferSourceWrite.UNKNOWN_CONNECTION, links.recordSource(source(key = key.copy(connectionId = "missing"))))
    }

    @Test fun staleObservationAndConfirmationCannotOverrideNewerSource() = runTest {
        links.recordSource(source())
        links.recordSource(source(2))
        assertEquals(OfferSourceWrite.STALE, links.recordSource(source()))
        assertEquals(OfferLinkConfirmation.STALE, links.confirmByUser(key, 1, first))
        assertNull(links.resolve(key))
        assertEquals(2L, links.observePending("chase").first().single().generation)
        links.confirmByUser(key, 2, first)
        links.recordSource(source(3))
        assertEquals(first, links.resolve(key)?.card)
        assertTrue(links.observePending("chase").first().isEmpty())
    }

    @Test fun repeatConfirmationIsIdempotentAndCannotRebindAnotherCard() = runTest {
        links.recordSource(source())
        links.confirmByUser(key, 1, first)
        assertEquals(OfferLinkConfirmation.ALREADY_CONFIRMED, links.confirmByUser(key, 1, first))
        assertEquals(OfferLinkConfirmation.CONFLICT, links.confirmByUser(key, 1, second))
        assertEquals(first, links.resolve(key)?.card)
    }

    @Test fun coverageRemovalInvalidatesOnlyItsLinkAndKeepsOtherConnectionReachability() = runTest {
        links.recordSource(source())
        links.confirmByUser(key, 1, first)
        db.cardDao().deleteCoverage("chase", listOf(first.cardId))
        assertNull(links.resolve(key))
        assertEquals(1, links.observePending("chase").first().size)
        assertEquals(listOf(second), links.observeCandidates(key).first())
        assertNotNull(db.cardDao().card("chase", first.cardId))
        assertEquals(1, db.cardDao().coverageOf("chase_2").count { it.cardId == first.cardId })
        assertEquals(OfferLinkConfirmation.INVALID_CARD, links.confirmByUser(key, 1, first))
    }

    @Test fun signingOutOneConnectionKeepsAnotherConnectionsConfirmedLink() = runTest {
        val shared = key.copy(connectionId = "chase_2")
        links.recordSource(source())
        links.recordSource(source(key = shared))
        links.confirmByUser(key, 1, first)
        links.confirmByUser(shared, 1, first)
        cards.removeConnection("chase")
        assertNull(links.resolve(key))
        assertEquals(first, links.resolve(shared)?.card)
    }

    @Test fun matchingPreservesCardsBenefitsRemindersAndConnectionState() = runTest {
        val benefits = assignBenefitKeys(first, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED,
            "Fixture credit", 500, 1000, 1500, "Synthetic period", false)))
        cards.applyCardBenefits(first, benefits, 10)
        val end = LocalDate.of(2026, 12, 31)
        cards.recordReminder(ReminderRecord(first, benefits.single().stableKey, end, 11))
        val beforeCards = db.cardDao().allCards()
        val beforeBenefits = db.cardDao().allBenefits()
        val beforeConnections = db.cardDao().connections("chase")
        links.recordSource(source())
        links.confirmByUser(key, 1, first)
        assertEquals(beforeCards, db.cardDao().allCards())
        assertEquals(beforeBenefits, db.cardDao().allBenefits())
        assertEquals(beforeConnections, db.cardDao().connections("chase"))
        assertTrue(cards.reminderSent(benefits.single().stableKey, end))
    }

    @Test fun nativeOffersAccountResolvesOnlyItsConfirmedCurrentConnectionAlias() = runTest {
        val keys = BindingHasher(ByteArray(32) { 9 })
        val account = requireNotNull(ChaseOfferAccount.fromPage("https://secure.chase.com/web/auth/dashboard#/offers?accountId=FixtureOfferAccount"))
        val source = key.copy(accountHash = account.bindingHash(keys))
        val connection = requireNotNull(cards.connection("chase"))
        links.recordSource(source(key = source))
        assertNull(account.resolveCard(connection, "chase", keys, links))
        links.confirmByUser(source, 1, first)
        assertEquals(first, account.resolveCard(connection, "chase", keys, links))
        assertNull(account.resolveCard(connection, "chase_2", keys, links))
        assertNull(account.resolveCard(requireNotNull(cards.connection("chase_2")), "chase_2", keys, links))
        db.cardDao().deleteCoverage("chase", listOf(first.cardId))
        assertNull(account.resolveCard(connection, "chase", keys, links))
    }

    @Test fun concurrentAccountsCannotClaimTheSameCardWithinOneConnection() = runTest {
        val another = key.copy(accountHash = "d".repeat(64))
        links.recordSource(source())
        links.recordSource(source(key = another))
        val outcomes = listOf(
            async { links.confirmByUser(key, 1, first) },
            async { links.confirmByUser(another, 1, first) },
        ).awaitAll()
        assertEquals(1, outcomes.count { it == OfferLinkConfirmation.CONFIRMED })
        assertEquals(1, outcomes.count { it == OfferLinkConfirmation.CONFLICT })
        assertEquals(1, listOfNotNull(links.resolve(key), links.resolve(another)).size)
        val pending = links.observePending("chase").first().single()
        assertEquals(listOf(second), links.observeCandidates(pending.key).first())
    }
}
