package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.offers.*
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomOfferActionLedgerTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var ledger: RoomOfferActionLedger
    private lateinit var cards: RoomCardRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private val cardKeys = (1..2).map { CardKey("chase", "c_" + it.toString().padStart(16, '0')) }
    private val hashes = listOf("a".repeat(64), "b".repeat(64))
    private val connections = listOf("chase", "chase_other")
    private var now = 1_700_000_000_000L
    private fun source(card: Int, connection: Int = 0) = OfferSourceKey(connections[connection], OfferSourceKind.CHASE_ACCOUNT,
        listOf("c", "d", "e", "f")[connection * 2 + card].repeat(64))
    private fun offerId(number: Int = 1) = "o_" + number.toString(16).padStart(32, '0')
    private fun request(number: Int = 1) = "r_" + number.toString(16).padStart(32, '0')
    private fun target(card: Int, connection: Int = 0, offer: Int = 1, version: String? = null) =
        OfferActionTarget(OfferActionKey("chase", hashes[card], offerId(offer), version), cardKeys[card], source(card, connection), 1)
    @Before fun setup() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        cards = RoomCardRepository(db); links = RoomOfferCardLinkRepository(db); ledger = RoomOfferActionLedger(db)
        RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
        for ((index, key) in cardKeys.withIndex()) db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1008", "Fixture card", index, 1, null))
        for ((index, connection) in connections.withIndex()) {
            cards.addConnection(Connection(connection, "chase", CardSegment.PERSONAL, index, 1))
            for ((card, key) in cardKeys.withIndex()) {
                db.cardDao().upsertCoverage(CardCoverageEntity(connection, "chase", key.cardId, hashes[card], 1))
                links.recordSource(PendingOfferCard(source(card, index), 1, 1))
                assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(source(card, index), 1, key))
            }
        }
        publish(0); publish(1)
    }
    @After fun close() { db.close() }
    private suspend fun publish(card: Int, connection: Int = 0, offers: List<Int> = listOf(1),
                                status: OfferReadStatus = OfferReadStatus.COMPLETE,
                                eligibility: OfferEligibility = OfferEligibility.ELIGIBLE,
                                enrollment: OfferEnrollment = OfferEnrollment.NOT_ADDED, expiryDay: Long? = null) {
        RoomOffersRepository(db).applyRead(OfferRead(source(card, connection), cardKeys[card], 1, ++now, status,
            offers.map { MerchantOffer(cardKeys[card], offerId(it), "Fixture merchant", "Fixture offer",
                eligibility = eligibility, enrollment = enrollment, campaignHash = "9".repeat(64), expiryEpochDay = expiryDay, sourceFresh = true) }))
    }
    private suspend fun queue(vararg targets: OfferActionTarget): List<OfferActionWork> {
        ledger.enqueue(targets.toList(), ++now); return ledger.next(250)
    }
    private suspend fun reserve(work: OfferActionWork, request: Int = 1, rule: OfferRestriction = OfferRestriction.Ordinary) =
        ledger.reserve(work.id, request(request), rule, ++now)

    @Test fun selectedCardQueueDoesNotVisitOrAdvanceOtherCardsWork() = runTest {
        ledger.enqueue(listOf(target(0), target(1)), ++now)
        val untouched = db.offerActionDao().work("chase", hashes[1], offerId(), "")!!
        val selected = ledger.nextForCard(cardKeys[0], 250)
        assertEquals(listOf(cardKeys[0]), selected.map { it.target.card })
        assertEquals(untouched, db.offerActionDao().work(untouched.id))
        assertTrue(ledger.nextForCard(CardKey("chase", "c_0000000000000099"), 250).isEmpty())
        assertEquals(listOf(cardKeys[1]), ledger.next(250).map { it.target.card })
    }

    @Test fun productChangePreservesUncertainEffectsAndCampaignReservationButRetiresOldCurrentOffers() = runTest {
        cards.updateCardProduct(cardKeys[0], "Sapphire Preferred", ++now)
        val work = queue(target(0)).single()
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, setOf(hashes[0]))
        assertTrue(reserve(work, rule = rule) is OfferReservation.Reserved)
        assertTrue(ledger.markAttempted(work.id, request(), ledger.controls(cardKeys[0]).revision, ++now))
        ledger.markUnknown(work.id, request(), ++now)
        val uncertain = db.offerActionDao().work(work.id)!!
        val campaign = db.offerActionDao().campaign("chase", "7".repeat(64), "8".repeat(64))!!
        cards.updateCardProduct(cardKeys[0], "Sapphire Reserve", ++now)
        assertEquals(uncertain, db.offerActionDao().work(work.id))
        assertEquals(campaign, db.offerActionDao().campaign("chase", "7".repeat(64), "8".repeat(64)))
        assertTrue(ledger.reserve(work.id, request(2), OfferRestriction.Ordinary, ++now) is OfferReservation.AwaitConfirmation)
        assertEquals("NO_LONGER_LISTED", db.offersDao().offers("chase", cardKeys[0].cardId).single().presence)
        assertFalse(db.offersDao().offers("chase", cardKeys[0].cardId).single().sourceFresh)
        assertEquals("FAILED", db.offersDao().snapshot("chase", cardKeys[0].cardId)?.status)
        assertTrue(db.offersDao().offers("chase", cardKeys[1].cardId).single().sourceFresh)
    }

    @Test fun defaultsAreOnAndCardOffSurvivesAnotherRepositoryAndSource() = runTest {
        assertTrue(ledger.controls(cardKeys[0]).enabled); assertTrue(ledger.controls(cardKeys[0]).cardEnabled)
        ledger.setCardEnabled(cardKeys[0], false)
        ledger = RoomOfferActionLedger(db)
        assertFalse(ledger.controls(cardKeys[0]).cardEnabled)
        publish(0, connection = 1)
        val pending = reserve(queue(target(0, 1)).single()) as OfferReservation.Pending
        assertEquals(OfferPendingReason.CARD_OFF, pending.reason)
        assertTrue(ledger.controls(cardKeys[1]).cardEnabled)
    }
    @Test fun matchingOrdinaryOffersOnTwoCardsReserveIndependently() = runTest {
        val work = queue(target(0), target(1))
        assertEquals(2, work.size)
        assertTrue(reserve(work[0], 1) is OfferReservation.Reserved)
        assertTrue(reserve(work[1], 2) is OfferReservation.Reserved)
    }
    @Test fun duplicateSourcesForOneCardHaveOneWorkRecordAndOneReservation() = runTest {
        publish(0, connection = 1)
        val work = queue(target(0), target(0, 1))
        assertEquals(1, work.size)
        val outcomes = listOf(1, 2).map { number -> async { reserve(work.single(), number) } }.awaitAll()
        assertEquals(1, outcomes.count { it is OfferReservation.Reserved })
    }
    @Test fun pauseBetweenReservationAndAttemptBlocksDispatch() = runTest {
        val work = queue(target(0)).single(); assertTrue(reserve(work) is OfferReservation.Reserved)
        val revision = ledger.controls(cardKeys[0]).revision
        ledger.setEnabled(false)
        assertFalse(ledger.markAttempted(work.id, request(), revision, ++now))
        assertEquals("RESERVED", db.offerActionDao().work(work.id)!!.state)
    }
    @Test fun changedSourceGenerationRejectsTheOldReservation() = runTest {
        val work = queue(target(0)).single(); assertTrue(reserve(work) is OfferReservation.Reserved)
        links.recordSource(PendingOfferCard(source(0), 2, ++now))
        assertFalse(ledger.markAttempted(work.id, request(), 1, ++now))
    }
    @Test fun unknownEligibilityAndFailedSourceCannotReserve() = runTest {
        publish(0, eligibility = OfferEligibility.UNKNOWN)
        assertTrue(reserve(queue(target(0)).single()) is OfferReservation.Pending)
        RoomOffersRepository(db).applyRead(OfferRead(source(1), cardKeys[1], 1, ++now, OfferReadStatus.FAILED, emptyList()))
        assertTrue(reserve(queue(target(1)).first { it.target.card == cardKeys[1] }, 2) is OfferReservation.Pending)
    }
    @Test fun partialInventoryDoesNotBlockAnIndependentlyQualifiedOrdinaryTarget() = runTest {
        publish(0, status = OfferReadStatus.PARTIAL)
        assertTrue(reserve(queue(target(0)).single()) is OfferReservation.Reserved)
    }
    @Test fun exclusiveSelectionNeverDependsOnDiscoveryOrder() = runTest {
        val work = queue(target(1), target(0))
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, hashes.toSet())
        for ((index, entry) in work.withIndex()) {
            val pending = reserve(entry, index + 1, rule) as OfferReservation.Pending
            assertEquals(OfferPendingReason.SELECTION_REQUIRED, pending.reason)
        }
        assertNull(db.offerActionDao().campaign("chase", "7".repeat(64), "8".repeat(64)))
    }
    @Test fun explicitCampaignReservationSurvivesUnknownAndRestart() = runTest {
        val work = queue(target(0), target(1))
        val selected = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, hashes.toSet(), selectedCard = hashes[0])
        val first = work.first { it.target.card == cardKeys[0] }
        assertTrue(reserve(first, 1, selected) is OfferReservation.Reserved)
        assertTrue(ledger.markAttempted(first.id, request(), 1, ++now))
        ledger = RoomOfferActionLedger(db); ledger.recover(++now)
        assertEquals("UNKNOWN", db.offerActionDao().work(first.id)!!.state)
        val other = work.first { it.target.card == cardKeys[1] }
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, setOf(hashes[1]))
        assertEquals(OfferPendingReason.CAMPAIGN_HELD, (reserve(other, 2, rule) as OfferReservation.Pending).reason)
        assertTrue(reserve(first, 3) is OfferReservation.AwaitConfirmation)
    }
    @Test fun neverDispatchedReservationRecoversWithoutInventingAnAttempt() = runTest {
        val work = queue(target(0)).single()
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, setOf(hashes[0]))
        assertTrue(reserve(work, 1, rule) is OfferReservation.Reserved)
        ledger = RoomOfferActionLedger(db); ledger.recover(++now)
        val saved = db.offerActionDao().work(work.id)!!
        assertEquals("PENDING", saved.state); assertNull(saved.requestId); assertNull(saved.attemptedEpochMs)
        assertNull(db.offerActionDao().campaign("chase", "7".repeat(64), "8".repeat(64)))
    }
    @Test fun partialExclusiveCoverageAndUnverifiedRulesRemainPending() = runTest {
        val work = queue(target(0)).single()
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED, (reserve(work, 1, OfferRestriction.Unverified) as OfferReservation.Pending).reason)
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), false, setOf(hashes[0]))
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED, (reserve(work, 2, rule) as OfferReservation.Pending).reason)
    }
    @Test fun growingEarlyPrefixCannotStarveOriginalLaterTargets() = runTest {
        val original = (1000 until 1040).toList()
        publish(0, offers = original); ledger.enqueue(original.map { target(0, offer = it) }, ++now)
        val visited = mutableSetOf<String>()
        repeat(10) { step ->
            val current = original + (0 until step * 10)
            publish(0, offers = current); ledger.enqueue(current.map { target(0, offer = it) }, ++now)
            val batch = ledger.next(4)
            assertEquals(4, batch.size)
            assertTrue(batch.all { it.target.key.offerId in original.map(::offerId) })
            visited += batch.map { it.target.key.offerId }
        }
        assertEquals(original.map(::offerId).toSet(), visited)
    }

    private suspend fun attempted(): OfferActionWork {
        val work = queue(target(0)).single()
        assertTrue(reserve(work) is OfferReservation.Reserved)
        assertTrue(ledger.markAttempted(work.id, request(), ledger.controls(cardKeys[0]).revision, ++now))
        ledger.markUnknown(work.id, request(), ++now)
        return work
    }
    private fun confirmation(connection: Int = 0, enrollment: OfferEnrollment = OfferEnrollment.ADDED, time: Long = now) =
        OfferEnrollmentConfirmation(target(0, connection), time, enrollment)

    @Test fun authoritativeAddedConfirmationResolvesUnknownAndKeepsHistory() = runTest {
        val work = attempted()
        publish(0, enrollment = OfferEnrollment.ADDED)
        assertTrue(ledger.reconcile(work.id, confirmation(), ++now))
        assertEquals("ADDED", db.offerActionDao().work(work.id)!!.state)
        assertEquals(1, ledger.observeCounts("chase").first().added)
        assertEquals(1, db.offersDao().history("chase", cardKeys[0].cardId).size)
        assertTrue(ledger.reserve(work.id, request(2), OfferRestriction.Ordinary, ++now) is OfferReservation.AlreadyAdded)
    }
    @Test fun freshConfirmationThroughAnotherVerifiedSignInResolvesSamePhysicalCard() = runTest {
        val work = attempted()
        publish(0, connection = 1, enrollment = OfferEnrollment.ADDED)
        assertTrue(ledger.reconcile(work.id, confirmation(connection = 1), ++now))
        assertEquals("ADDED", db.offerActionDao().work(work.id)!!.state)
    }
    @Test fun oldOrFutureOrStaleReadCannotResolveAnAttempt() = runTest {
        val work = attempted()
        val attempt = db.offerActionDao().work(work.id)!!.attemptedEpochMs!!
        assertFalse(ledger.reconcile(work.id, confirmation(time = attempt), ++now))
        publish(0, enrollment = OfferEnrollment.ADDED)
        val proof = confirmation()
        assertFalse(ledger.reconcile(work.id, confirmation(time = now + 1000), ++now))
        now += 30_001
        assertFalse(ledger.reconcile(work.id, proof, now))
        assertEquals("UNKNOWN", db.offerActionDao().work(work.id)!!.state)
    }
    @Test fun wrongCardAndUnstoredAndInvalidatedReadCannotResolveAnAttempt() = runTest {
        val work = attempted()
        assertFalse(ledger.reconcile(work.id, confirmation(time = now + 1), now + 2))
        publish(1, enrollment = OfferEnrollment.ADDED)
        assertFalse(ledger.reconcile(work.id, OfferEnrollmentConfirmation(target(1), now, OfferEnrollment.ADDED), ++now))
        publish(0, enrollment = OfferEnrollment.ADDED)
        val proof = confirmation()
        links.recordSource(PendingOfferCard(source(0), 2, ++now))
        assertFalse(ledger.reconcile(work.id, proof, ++now))
        assertEquals("UNKNOWN", db.offerActionDao().work(work.id)!!.state)
    }
    @Test fun negativeConfirmationDoesNotBlindlyRetrySameReadGeneration() = runTest {
        val work = attempted()
        publish(0)
        assertTrue(ledger.reconcile(work.id, confirmation(enrollment = OfferEnrollment.NOT_ADDED), ++now))
        assertEquals("FAILED", db.offerActionDao().work(work.id)!!.state)
        ledger.enqueue(listOf(target(0)), ++now)
        assertTrue(ledger.next(250).isEmpty())
        assertTrue(ledger.reserve(work.id, request(2), OfferRestriction.Ordinary, ++now) is OfferReservation.Pending)
        assertEquals(1, ledger.observeCounts("chase").first().failed)
    }
    @Test fun pauseDoesNotDiscardAnAlreadyAttemptedConfirmation() = runTest {
        val work = attempted(); ledger.setEnabled(false)
        publish(0, enrollment = OfferEnrollment.ADDED)
        assertTrue(ledger.reconcile(work.id, confirmation(), ++now))
        assertFalse(ledger.controls(cardKeys[0]).enabled)
    }
    @Test fun preDispatchReleaseCannotEraseAnUncertainAttempt() = runTest {
        val work = attempted()
        ledger.releaseBeforeDispatch(work.id, request(), OfferPendingReason.PAUSED, ++now)
        assertEquals("UNKNOWN", db.offerActionDao().work(work.id)!!.state)
    }
    @Test fun preDispatchReleaseChecksRequestAndReleasesCampaignOnlyBeforeAttempt() = runTest {
        val work = queue(target(0)).single()
        val rule = OfferRestriction.Exclusive("7".repeat(64), "8".repeat(64), true, setOf(hashes[0]))
        assertTrue(reserve(work, rule = rule) is OfferReservation.Reserved)
        ledger.releaseBeforeDispatch(work.id, request(2), OfferPendingReason.PAUSED, ++now)
        assertEquals("RESERVED", db.offerActionDao().work(work.id)!!.state)
        ledger.releaseBeforeDispatch(work.id, request(), OfferPendingReason.PAUSED, ++now)
        assertEquals("PENDING", db.offerActionDao().work(work.id)!!.state)
        assertNull(db.offerActionDao().campaign("chase", "7".repeat(64), "8".repeat(64)))
        assertTrue(reserve(work, 2, rule) is OfferReservation.Reserved)
    }
    @Test fun expiredOfferCannotReserveEvenWhenDisplayEligibilityIsTrue() = runTest {
        publish(0, expiryDay = Math.floorDiv(now, 86_400_000L) - 1)
        val pending = reserve(queue(target(0)).single()) as OfferReservation.Pending
        assertEquals(OfferPendingReason.EXPIRED, pending.reason)
    }

    private inner class Issuer : OfferActionPort {
        var mode = OfferExecutionMode.PRODUCTION
        var roleVerified = true
        var nativeStopped = false
        var wrongGeneration = false
        var opens = 0; var dispatches = 0; var confirmations = 0; var closes = 0
        var onOpen: suspend () -> Unit = {}
        var onDispatch: () -> Unit = {}
        var onConfirm: suspend () -> Boolean = { true }
        var onConfirmedRead: (suspend (OfferActionWork) -> Unit)? = null
        override suspend fun open(work: OfferActionWork, requestId: String): OfferActionSession {
            opens++; onOpen()
            return object : OfferActionSession {
                override val restriction = OfferRestriction.Ordinary
                override val frame = OfferCommandFrame("https://secure.chase.com", true)
                override fun currentContext() = OfferCommandContext(work.target.card, work.target.source.connectionId,
                    requestId, work.target.generation + if (wrongGeneration) 1 else 0, "a".repeat(32),
                    "https://secure.chase.com", setOf("chase.com"), bindingVerified = true,
                    readAdmitted = true, enrollmentAdmitted = roleVerified, mode = mode, globalEnabled = !nativeStopped,
                    eligible = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.NOT_ADDED,
                    offerHandle = work.target.key.offerId, sourceFresh = true, requestPending = true, restrictionCleared = true)
                override fun dispatchNow(command: OfferCommand) {
                    assertEquals(work.target.card, command.card); assertEquals(work.target.key.offerId, command.offer)
                    dispatches++; onDispatch()
                }
                override suspend fun confirm(): OfferEnrollmentConfirmation? {
                    confirmations++
                    if (!onConfirm()) return null
                    val card = cardKeys.indexOf(work.target.card)
                    val read = onConfirmedRead
                    if (read == null) publish(card, enrollment = OfferEnrollment.ADDED) else read(work)
                    return OfferEnrollmentConfirmation(work.target, now, OfferEnrollment.ADDED)
                }
                override fun close() { closes++ }
            }
        }
    }
    private suspend fun execute(issuer: Issuer, testDispatcher: kotlinx.coroutines.CoroutineDispatcher,
                                active: () -> Boolean = { true }, actionLedger: OfferActionLedger = ledger, limit: Int = 20) {
        OfferAutomationRunner(actionLedger, issuer, active, { ++now }, { 0L }, testDispatcher).run(limit)
    }
    @Test fun exhaustedBudgetDoesNotAdvanceUnvisitedBatchTargets() = runTest {
        publish(0,offers=(1..41).toList())
        ledger.enqueue((1..41).map{target(0,offer=it)},++now)
        var spent=0L
        val issuer=Issuer().also{it.onDispatch={spent=30_001}}
        OfferAutomationRunner(ledger,issuer,{true},{++now},{spent},Dispatchers.Unconfined).run(20,30_000)
        assertEquals(1,issuer.dispatches)
        assertEquals(offerId(2),ledger.next(1).single().target.key.offerId)
    }
    @Test fun runnerKeepsLentPageAliveThroughDispatchConfirmationAndCleanup() = runTest {
        ledger.enqueue(listOf(target(0)),++now)
        val issuer=Issuer()
        var returned=false
        val lendingPort=object:OfferActionPort {
            override suspend fun open(work:OfferActionWork,requestId:String):OfferActionSession? = error("Must use lending scope")
            override suspend fun withSession(work:OfferActionWork,requestId:String,block:suspend(OfferActionSession)->Unit) {
                block(requireNotNull(issuer.open(work,requestId)))
                assertEquals(1,issuer.dispatches);assertEquals(1,issuer.confirmations);assertEquals(1,issuer.closes)
                returned=true
            }
        }
        OfferAutomationRunner(ledger,lendingPort,{true},{++now},{0L},Dispatchers.Unconfined).run()
        assertTrue(returned)
        assertEquals(1,ledger.observeCounts("chase").first().added)
    }
    @Test fun pendingCountsAreCardScopedExcludeConfirmedHistoryAndKeepUnknownCountsUnknown() = runTest {
        val work = queue(target(0), target(1)).first { it.target.card == cardKeys[0] }
        assertEquals(1, ledger.pendingCount(cardKeys[0]))
        assertEquals(1, ledger.pendingCount(cardKeys[1]))
        assertNull(ledger.pendingCount(CardKey("chase", "c_0000000000000099")))
        assertTrue(ledger.reserve(work.id, request(), OfferRestriction.Ordinary, ++now) is OfferReservation.Reserved)
        assertTrue(ledger.markAttempted(work.id, request(), ledger.controls(cardKeys[0]).revision, ++now))
        publish(0, enrollment = OfferEnrollment.ADDED)
        assertTrue(ledger.reconcile(work.id, OfferEnrollmentConfirmation(work.target, now, OfferEnrollment.ADDED), ++now))
        assertEquals(0, ledger.pendingCount(cardKeys[0]))
        assertEquals(1, ledger.pendingCount(cardKeys[1]))
    }
    @Test fun runnerReportsActualQueuedOfferPositionsAndStillRequiresConfirmation() = runTest {
        publish(0, offers = listOf(1, 2))
        ledger.enqueue(listOf(target(0, offer = 1), target(0, offer = 2)), ++now)
        val progress = mutableListOf<com.bendourthe.milestone.sync.RefreshDetail>()
        val issuer = Issuer().also { simulated ->
            // Match the real port contract: opening each target first obtains its own fresh issuer row.
            simulated.onOpen = { publish(0, offers = listOf(simulated.opens), status = OfferReadStatus.PARTIAL) }
            simulated.onConfirmedRead = { work ->
                val offer = listOf(1, 2).single { offerId(it) == work.target.key.offerId }
                publish(0, offers = listOf(offer), status = OfferReadStatus.PARTIAL, enrollment = OfferEnrollment.ADDED)
            }
        }
        OfferAutomationRunner(ledger, issuer, { true }, { ++now }, { 0L }, Dispatchers.Unconfined,
            onProgress = { _, detail -> progress += detail }).run(2)
        assertEquals(listOf("Checking offer 1 of 2", "Adding offer 1 of 2", "Checking offer 2 of 2", "Adding offer 2 of 2"), progress.map { it.label() })
        assertEquals(2, issuer.dispatches)
        assertEquals(2, issuer.confirmations)
        assertEquals(2, ledger.observeCounts("chase").first().added)
    }
    @Test fun manualQueueContinuesPastTheAmbientBudgetAndSkipsAnExcludedCandidate() = runTest {
        val offers = (1..6).toList()
        publish(0, offers = offers)
        ledger.enqueue(offers.map { target(0, offer = it) }, ++now)
        val openings = ArrayDeque(offers.drop(1))
        var elapsed = 0L
        val issuer = Issuer().also { simulated ->
            simulated.onOpen = {
                publish(0, offers = listOf(openings.removeFirst()), status = OfferReadStatus.PARTIAL)
                elapsed += 25_000
            }
            simulated.onConfirm = { simulated.confirmations < 5 }
            simulated.onConfirmedRead = { work ->
                val offer = offers.single { offerId(it) == work.target.key.offerId }
                publish(0, offers = listOf(offer), status = OfferReadStatus.PARTIAL, enrollment = OfferEnrollment.ADDED)
            }
        }
        val progress = mutableListOf<String>()
        val runner = OfferAutomationRunner(ledger, issuer, { true }, { ++now }, { elapsed },
            Dispatchers.Unconfined, onProgress = { _, detail -> progress += detail.label() })
        runner.drain("chase") { it.key.offerId != offerId(1) }
        assertTrue(elapsed > 120_000L)
        assertEquals(5, issuer.opens)
        assertEquals(5, issuer.dispatches)
        assertEquals(OfferActionCounts(added = 4, pending = 1, unknown = 1), ledger.observeCounts("chase").first())
        assertTrue(progress.all { it.startsWith("Processing offer ") })
        assertEquals("Processing offer 1 of 5 (0 confirmed, 0 pending)", progress.first())
        assertEquals("Processing offer 5 of 5 (4 confirmed, 1 pending)", progress.last())
    }

    @Test fun manualRefreshDefersUncertainAttemptsAbsentFromTheCurrentList() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val first = Issuer().also { it.onConfirm = { false } }
        execute(first, Dispatchers.Unconfined)
        assertEquals(1, ledger.observeCounts("chase").first().unknown)
        val next = Issuer()
        OfferAutomationRunner(ledger, next, { true }, { ++now }, { 0L }, Dispatchers.Unconfined)
            .drain("chase", shouldReconcile = { false })
        assertEquals(0, next.opens)
        assertEquals(0, next.dispatches)
        assertEquals(1, ledger.observeCounts("chase").first().unknown)
    }

    @Test fun manualProgressSharesOneTotalAcrossCardsAndSkipsKnownDeferredWork() = runTest {
        publish(0, offers = listOf(1, 2))
        ledger.enqueue(listOf(target(0), target(0, offer = 2), target(1)), ++now)
        val issuer = Issuer().also { fake ->
            fake.onConfirmedRead = { work ->
                val card = cardKeys.indexOf(work.target.card)
                publish(card, offers = listOf(1), status = OfferReadStatus.PARTIAL, enrollment = OfferEnrollment.ADDED)
            }
        }
        val progress = mutableListOf<Pair<Int?, Int?>>()
        val result = OfferAutomationRunner(ledger, issuer, { true }, { ++now }, { 0L }, Dispatchers.Unconfined,
            onProgress = { _, detail -> progress += detail.current to detail.total })
            .drain("chase", scopeCards = cardKeys.toSet(), defer = { it.key.offerId == offerId(2) })
        assertEquals(2, issuer.opens)
        assertEquals(2, issuer.dispatches)
        assertEquals(2, result.confirmed)
        assertEquals(1, result.pending)
        assertEquals(listOf(1 to 2, 2 to 2), progress.distinct())
    }

    @Test fun manualBatchReachesNewOfferBeyondAnOlderPartialQueueCycle() = runTest {
        publish(0, offers = listOf(1, 2, 3))
        ledger.enqueue(listOf(target(0), target(0, offer = 2)), ++now)
        assertEquals(offerId(1), ledger.next(1).single().target.key.offerId)
        ledger.enqueue(listOf(target(0, offer = 3)), ++now)
        val issuer = Issuer().also { fake ->
            fake.onConfirmedRead = { publish(0, offers = listOf(3), status = OfferReadStatus.PARTIAL,
                enrollment = OfferEnrollment.ADDED) }
        }
        val result = OfferAutomationRunner(ledger, issuer, { true }, { ++now }, { 0L }, Dispatchers.Unconfined)
            .drain("chase", scopeCards = setOf(cardKeys[0])) { it.key.offerId == offerId(3) }
        assertEquals(1, issuer.dispatches)
        assertEquals(0, result.pending)
        assertEquals(offerId(3), result.confirmations.single().key.offerId)
    }

    @Test fun manualCounterRequiresIssuerEvidenceEvenForAnAlreadyAddedWorkItem() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val alreadyAdded = object : OfferActionLedger by ledger {
            override suspend fun reserve(id: Long, requestId: String, restriction: OfferRestriction,
                nowEpochMs: Long): OfferReservation = OfferReservation.AlreadyAdded
        }
        val issuer = Issuer().also { it.onConfirm = { false } }
        val progress = mutableListOf<String>()
        OfferAutomationRunner(alreadyAdded, issuer, { true }, { ++now }, { 0L }, Dispatchers.Unconfined,
            onProgress = { _, detail -> progress += detail.label() }).drain("chase")
        assertEquals(0, issuer.dispatches)
        assertEquals("Processing offer 1 of 1 (0 confirmed, 1 pending)", progress.last())
    }

    @Test fun progressCallbackCannotBypassTheLastForegroundCheck() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        var active = true
        val issuer = Issuer()
        OfferAutomationRunner(ledger, issuer, { active }, { ++now }, { 0L }, Dispatchers.Unconfined,
            onProgress = { _, detail -> if (detail.step == com.bendourthe.milestone.sync.RefreshStep.ADDING_OFFER) active = false }).run(1)
        assertEquals(0, issuer.dispatches)
        assertEquals(0, issuer.confirmations)
        assertEquals(0, ledger.observeCounts("chase").first().added)
    }
    @Test fun runnerDispatchesOneExactTargetAndRecordsIssuerConfirmation() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        execute(issuer, Dispatchers.Unconfined)
        assertEquals(1, issuer.dispatches); assertEquals(1, issuer.closes)
        assertEquals(1, ledger.observeCounts("chase").first().added)
    }
    @Test fun captureAndTestModesCannotDispatchEvenWithOtherwiseValidEvidence() = runTest {
        for (mode in listOf(OfferExecutionMode.CAPTURE, OfferExecutionMode.TEST)) {
            ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer().also { it.mode = mode }
            execute(issuer, Dispatchers.Unconfined)
            assertEquals(0, issuer.dispatches); assertEquals(0, issuer.confirmations)
            assertNull(db.offerActionDao().work(1)!!.attemptedEpochMs)
        }
    }
    @Test fun runnerRejectsUnknownRoleAndChangedDocumentGeneration() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val role = Issuer().also { it.roleVerified = false }
        execute(role, Dispatchers.Unconfined); assertEquals(0, role.dispatches)
        assertEquals(OfferPendingReason.ROLE_UNVERIFIED, ledger.observeCardWork(cardKeys[0]).first().single().reason)
        val stale = Issuer().also { it.wrongGeneration = true }
        execute(stale, Dispatchers.Unconfined); assertEquals(0, stale.dispatches)
        assertNull(db.offerActionDao().work(1)!!.attemptedEpochMs)
    }
    @Test fun runnerRechecksPauseAfterOpeningItsSource() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val issuer = Issuer().also { it.onOpen = { ledger.setEnabled(false) } }
        execute(issuer, Dispatchers.Unconfined)
        assertEquals(0, issuer.dispatches); assertNull(db.offerActionDao().work(1)!!.attemptedEpochMs)
    }
    @Test fun runnerRechecksPauseAfterDurableAttemptBeforeDispatch() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        val paused = object : OfferActionLedger by ledger {
            override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean {
                val result = ledger.markAttempted(id, requestId, controlsRevision, nowEpochMs)
                ledger.setEnabled(false)
                return result
            }
        }
        execute(issuer, Dispatchers.Unconfined, actionLedger = paused)
        assertEquals(0, issuer.dispatches); assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
    }
    @Test fun runnerDoesNotTreatClickOrLocalCacheAsConfirmationOrResendUnknown() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val issuer = Issuer().also { it.onConfirm = { false } }
        execute(issuer, Dispatchers.Unconfined)
        assertEquals(1, issuer.dispatches); assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
        execute(issuer, Dispatchers.Unconfined)
        assertEquals(1, issuer.dispatches); assertEquals(2, issuer.confirmations)
        assertEquals(1, ledger.observeCounts("chase").first().unknown)
    }
    @Test fun cancellationAfterDispatchKeepsUnknownAndClosesSource() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val dispatched = CompletableDeferred<Unit>()
        val issuer = Issuer().also { it.onDispatch = { dispatched.complete(Unit) }; it.onConfirm = { awaitCancellation() } }
        val job = launch { execute(issuer, Dispatchers.Unconfined) }
        dispatched.await(); assertEquals(1, issuer.dispatches)
        job.cancelAndJoin()
        assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state); assertEquals(1, issuer.closes)
    }
    @Test fun dispatchFailureIsUncertainAndNeverBlindlyRetried() = runTest {
        ledger.enqueue(listOf(target(0)), ++now)
        val issuer = Issuer().also { it.onDispatch = { error("Synthetic transport failure") } }
        execute(issuer, Dispatchers.Unconfined)
        assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
        assertEquals(1, issuer.dispatches); assertEquals(0, issuer.confirmations)
    }
    @Test fun backgroundRunnerOpensNoIssuerSession() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        execute(issuer, Dispatchers.Unconfined, active = { false })
        assertEquals(0, issuer.opens); assertEquals(0, issuer.dispatches)
    }
    @Test fun runnerHonorsPerPassTargetBound() = runTest {
        ledger.enqueue(listOf(target(0), target(1)), ++now); val issuer = Issuer()
        execute(issuer, Dispatchers.Unconfined, limit = 1)
        assertEquals(1, issuer.opens); assertEquals(1, issuer.dispatches)
        assertEquals(1, ledger.observeCounts("chase").first().pending)
    }

    @Test fun unqualifiedAddedDisplayQueuesPendingWithoutConfirmingTheBankOutcome() = runTest {
        val read=OfferRead(source(0),cardKeys[0],1,++now,OfferReadStatus.COMPLETE,
            listOf(MerchantOffer(cardKeys[0],offerId(2),"Fixture merchant","Fixture offer",enrollment=OfferEnrollment.ADDED)))
        assertEquals(OfferWrite.APPLIED,RoomOffersRepository(db).applyRead(read))
        ledger.enqueueRead(read)
        val work=ledger.observeCardWork(cardKeys[0]).first().single()
        assertEquals(OfferActionState.PENDING,work.state)
        assertEquals(OfferPendingReason.SOURCE_UNVERIFIED,work.reason)
        assertEquals(0,ledger.observeCounts("chase").first().added)
        assertNull(db.offerActionDao().work(work.id)!!.attemptedEpochMs)
        assertTrue(RoomOffersRepository(db).observeOffers(cardKeys[0]).first().additionHistory.isEmpty())
    }
    @Test fun admittedReadQueuesPendingWorkWithoutCreatingAnAttempt() = runTest {
        val read = OfferRead(source(0), cardKeys[0], 1, ++now, OfferReadStatus.COMPLETE,
            listOf(MerchantOffer(cardKeys[0], offerId(), "Fixture merchant", "Fixture offer")))
        assertEquals(OfferWrite.APPLIED, RoomOffersRepository(db).applyRead(read))
        ledger.enqueueRead(read)
        val work = ledger.observeCardWork(cardKeys[0]).first().single()
        assertEquals(OfferActionState.PENDING, work.state)
        assertEquals(OfferPendingReason.SOURCE_UNVERIFIED, work.reason)
        assertNull(db.offerActionDao().work(work.id)!!.attemptedEpochMs)
        assertTrue(ledger.observeCardWork(cardKeys[1]).first().isEmpty())
    }
    @Test fun reservationDenialPersistsItsFixedReasonForTheExactNativeCard() = runTest {
        publish(0, eligibility = OfferEligibility.UNKNOWN)
        val work = queue(target(0)).single()
        assertTrue(reserve(work) is OfferReservation.Pending)
        assertEquals(OfferPendingReason.SOURCE_UNVERIFIED, ledger.observeCardWork(cardKeys[0]).first().single().reason)
        assertTrue(ledger.observeCardWork(cardKeys[1]).first().isEmpty())
    }

    @Test fun runnerKeepsNativeStopSignalAtItsFinalDispatchGate() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        val stopped = object : OfferActionLedger by ledger {
            override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean {
                val result = ledger.markAttempted(id, requestId, controlsRevision, nowEpochMs)
                issuer.nativeStopped = true
                return result
            }
        }
        execute(issuer, Dispatchers.Unconfined, actionLedger = stopped)
        assertEquals(0, issuer.dispatches)
        assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
    }
    @Test fun runnerDoesNotReviveAnOldReservationAfterPauseAndResume() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        val resumed = object : OfferActionLedger by ledger {
            override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean {
                val result = ledger.markAttempted(id, requestId, controlsRevision, nowEpochMs)
                ledger.setEnabled(false); ledger.setEnabled(true)
                return result
            }
        }
        execute(issuer, Dispatchers.Unconfined, actionLedger = resumed)
        assertEquals(0, issuer.dispatches)
        assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
    }

    private suspend fun storedRead(enrollment: OfferEnrollment): OfferRead {
        val read = OfferRead(source(0), cardKeys[0], 1, ++now, OfferReadStatus.COMPLETE,
            listOf(MerchantOffer(cardKeys[0], offerId(), "Fixture merchant", "Fixture offer", enrollment = enrollment, sourceFresh = true)))
        assertEquals(OfferWrite.APPLIED, RoomOffersRepository(db).applyRead(read))
        return read
    }
    @Test fun freshStoredAlreadyAddedReadCountsAsConfirmedWithoutAnAttempt() = runTest {
        ledger.enqueueRead(storedRead(OfferEnrollment.ADDED))
        val work = ledger.observeCardWork(cardKeys[0]).first().single()
        assertEquals(OfferActionState.ADDED, work.state)
        assertNull(db.offerActionDao().work(work.id)!!.attemptedEpochMs)
        assertEquals(OfferActionCounts(added = 1), ledger.observeCounts("chase").first())
    }
    @Test fun freshStoredAddedReadResolvesAnEarlierUnknownAttempt() = runTest {
        val work = attempted()
        ledger.enqueueRead(storedRead(OfferEnrollment.ADDED))
        assertEquals("ADDED", db.offerActionDao().work(work.id)!!.state)
        assertEquals(OfferActionCounts(added = 1), ledger.observeCounts("chase").first())
    }
    @Test fun freshStoredNegativeReadResolvesUnknownWithoutImmediateRetry() = runTest {
        val work = attempted()
        ledger.enqueueRead(storedRead(OfferEnrollment.NOT_ADDED))
        assertEquals("FAILED", db.offerActionDao().work(work.id)!!.state)
        assertTrue(ledger.next(250).isEmpty())
    }
    @Test fun unstoredReadCannotCreatePendingWorkOrConfirmAnAddition() = runTest {
        val read = OfferRead(source(0), cardKeys[0], 1, ++now, OfferReadStatus.COMPLETE,
            listOf(MerchantOffer(cardKeys[0], offerId(2), "Fixture merchant", "Fixture offer", enrollment = OfferEnrollment.ADDED)))
        ledger.enqueueRead(read)
        assertTrue(ledger.observeCardWork(cardKeys[0]).first().isEmpty())
    }

    @Test fun runnerRejectsSourceGenerationChangedAfterItsAttemptRecord() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        val changed = object : OfferActionLedger by ledger {
            override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean {
                val result = ledger.markAttempted(id, requestId, controlsRevision, nowEpochMs)
                links.recordSource(PendingOfferCard(source(0), 2, ++now))
                return result
            }
        }
        execute(issuer, Dispatchers.Unconfined, actionLedger = changed)
        assertEquals(0, issuer.dispatches)
        assertEquals("UNKNOWN", db.offerActionDao().work(1)!!.state)
    }
    @Test fun runnerDoesNotDispatchWhenAFreshReadAlreadyConfirmedItsOffer() = runTest {
        ledger.enqueue(listOf(target(0)), ++now); val issuer = Issuer()
        val confirmed = object : OfferActionLedger by ledger {
            override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean {
                val result = ledger.markAttempted(id, requestId, controlsRevision, nowEpochMs)
                ledger.enqueueRead(storedRead(OfferEnrollment.ADDED))
                return result
            }
        }
        execute(issuer, Dispatchers.Unconfined, actionLedger = confirmed)
        assertEquals(0, issuer.dispatches)
        assertEquals("ADDED", db.offerActionDao().work(1)!!.state)
    }
}
