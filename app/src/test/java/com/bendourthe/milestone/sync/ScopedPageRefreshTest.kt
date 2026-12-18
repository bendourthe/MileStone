package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScopedPageRefreshTest {
    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Fake sources do not open a browser")
    }
    private class Fixture(scope: TestScope) {
        val accounts = FakeAccounts()
        val sessions = FakeSessions()
        val cards = FakeCards()
        val first = CardKey("chase", "1001")
        val second = CardKey("chase", "1002")
        val fetches = mutableListOf<String>()
        val programReads = mutableListOf<String>()
        val cardReads = mutableListOf<CardKey>()
        val offerCards = mutableListOf<CardKey>()
        val actionCards = mutableListOf<CardKey>()
        val allOfferReads = mutableListOf<String>()
        val allActionRuns = mutableListOf<String>()
        val products = mutableListOf<Pair<CardKey, String>>()
        var onFetch: suspend (String, Boolean) -> SyncResult = { _, _ -> SyncResult.Success(50) }
        var onBenefits: suspend (String) -> BenefitsRead = { BenefitsRead(null, emptyMap()) }
        var onCard: suspend (CardKey) -> BenefitsRead = { BenefitsRead(null, emptyMap()) }
        var onOfferCard: suspend (CardKey) -> Unit = {}
        /** The activity's window; null once MileStone has left the screen. */
        var activityHost: WebViewHost? = Host
        val manager = SyncManager(accounts, sessions, StaticCatalogRepository(),
            source = { p, _, _, signIn -> fetches += p.programId; onFetch(p.programId, signIn) },
            scope = scope.backgroundScope, host = { activityHost }, clock = { 1000 + scope.testScheduler.currentTime },
            canSignInAutomatically = { true }, cards = cards,
            cardBindings = { setOf("a".repeat(64)) },
            onCardProductRead = { key, name, _ -> products += key to name },
            benefitsSource = object : BenefitsSource {
                override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                    programReads += program.programId
                    return onBenefits(program.programId)
                }
                override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead {
                    assertEquals(setOf("a".repeat(64)), bindings)
                    cardReads += card
                    return onCard(card)
                }
            }, offersSource = object : OffersSource {
                override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) { allOfferReads += program.programId }
                override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) { offerCards += card; onOfferCard(card) }
            }, offersAutomation = object : OffersAutomation {
                override fun enabled(program: Program, host: WebViewHost) = true
                override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) { allActionRuns += program.programId }
                override suspend fun runCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey) { actionCards += card }
            })

        suspend fun connect() {
            for (id in listOf("chase", "amex")) {
                accounts.addAccount(id, AccountStatus.CONNECTED, 1)
                sessions.markConnected(id, 1)
            }
            cards.cards.value = listOf(Card("chase", "1001", "Fixture first", 0, 1, null),
                Card("chase", "1002", "Fixture second", 1, 1, null), Card("amex", "2001", "Fixture Amex", 0, 1, null))
        }
    }

    @Test fun selectedCardRequestsCompleteWithoutWaitingForAnotherCardsRequest() = runTest {
        val f = Fixture(this); f.connect()
        val firstRead = CompletableDeferred<Unit>(); val secondRead = CompletableDeferred<Unit>()
        f.onCard = { firstRead.await(); BenefitsRead(null, emptyMap()) }
        f.onOfferCard = { if (it == f.second) secondRead.await() }
        val first = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase", f.first)); runCurrent()
        val second = f.manager.refreshPage(RefreshPage.OFFERS, RefreshTarget("chase", f.second)); runCurrent()
        assertTrue(f.offerCards.isEmpty())
        assertEquals(RefreshPhase.QUEUED, f.manager.refreshProgress.value.getValue(RefreshPage.OFFERS).phase)
        assertEquals(RefreshPhase.UPDATING_BENEFITS, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).phase)
        firstRead.complete(Unit); runCurrent()
        assertTrue("The first card must finish while the second is still reading", first.isCompleted)
        assertTrue(second.isActive)
        // The Benefits card refresh reads that card's benefits only; the offers read is the Offers page's (ADR-0013).
        assertEquals(listOf(f.second), f.offerCards)
        secondRead.complete(Unit); second.join()
    }

    @Test fun stoppingQueuedCardRefreshPreservesTheCardAlreadyReading() = runTest {
        val f = Fixture(this); f.connect()
        var closed = false
        f.onCard = { try { awaitCancellation() } finally { closed = true } }
        val first = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase", f.first)); runCurrent()
        val second = f.manager.refreshPage(RefreshPage.OFFERS, RefreshTarget("chase", f.second)); runCurrent()
        f.manager.cancelPage(RefreshPage.OFFERS); second.join(); runCurrent()
        assertTrue("Stopping the queued card must leave the active card running", first.isActive)
        assertFalse(closed)
        f.manager.cancelPage(RefreshPage.BENEFITS); first.join(); runCurrent()
        assertTrue(closed)
    }

    @Test fun aRefreshAskedRightAfterStopRunsAgain() = runTest {
        val f = Fixture(this); f.connect()
        f.onBenefits = { awaitCancellation() }
        val stopped = f.manager.refreshPage(RefreshPage.BENEFITS); runCurrent()
        val before = f.fetches.size
        assertTrue(before > 0)
        f.manager.cancelPage(RefreshPage.BENEFITS); stopped.join(); runCurrent()
        f.onBenefits = { BenefitsRead(null, emptyMap()) }
        // Within the repeated-tap window: the stopped request must not count as work already asked for.
        f.manager.refreshPage(RefreshPage.BENEFITS).join()
        assertTrue("The refresh after Stop signs in again", f.fetches.size > before)
    }

    @Test fun aCardRefreshInTheServiceKeepsReadingAfterMileStoneLeavesTheScreen() = runTest {
        val f = Fixture(this); f.connect()
        f.activityHost = null
        f.manager.refreshServicePage(RefreshPage.BENEFITS, Host, RefreshTarget("chase", f.first)).join()
        assertEquals("The card is read through the service's window (ADR-0013, D2)", listOf(f.first), f.cardReads)
    }

    @Test fun stoppingSelectedCardAlsoReleasesTheSignInItStarted() = runTest {
        val f = Fixture(this); f.connect()
        var closed = false
        f.onFetch = { _, _ -> try { awaitCancellation() } finally { closed = true } }
        val page = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase", f.first)); runCurrent()
        assertEquals(listOf("chase"), f.fetches)
        f.manager.cancelPage(RefreshPage.BENEFITS); page.join(); runCurrent()
        assertTrue("A canceled card must release its own authentication job", closed)
        assertTrue(f.manager.state.value.isEmpty())
        assertTrue(f.cardReads.isEmpty())
    }

    @Test fun selectedProgramNeverRefreshesAnotherBenefitsProgram() = runTest {
        val f = Fixture(this); f.connect()
        f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase")).join()
        assertEquals(listOf("chase"), f.fetches)
        assertEquals(listOf("chase"), f.programReads)
        assertTrue("A Benefits refresh reads no offers (ADR-0013)", f.allOfferReads.isEmpty())
        assertTrue(f.cardReads.isEmpty())
    }

    @Test fun selectedCardDoesNotReplaceTheInventoryOrWriteAnotherCardsBenefitsOrOffers() = runTest {
        val f = Fixture(this); f.connect()
        fun draft(title: String) = BenefitDraft(BenefitSection.LISTED, title, null, null, null, null, false)
        val kept = assignBenefitKeys(f.second, listOf(draft("Keep second")))
        f.cards.benefits.value = mapOf(f.second to kept)
        f.onCard = { BenefitsRead(CardList(listOf(CardDraft("Unrelated replacement", "9001")), true),
            mapOf(f.first.cardId to listOf(draft("Updated first")), f.second.cardId to listOf(draft("Do not apply")))) }
        f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase", f.first)).join()
        assertEquals(listOf("chase"), f.fetches)
        assertTrue(f.programReads.isEmpty())
        assertTrue(f.allOfferReads.isEmpty())
        assertTrue(f.allActionRuns.isEmpty())
        assertEquals(listOf(f.first), f.cardReads)
        assertTrue("A Benefits card refresh reads no offers (ADR-0013)", f.offerCards.isEmpty())
        assertTrue(f.actionCards.isEmpty())
        assertEquals(setOf("1001", "1002", "2001"), f.cards.cards.value.map { it.cardId }.toSet())
        assertEquals(kept, f.cards.benefits.value[f.second])
        assertEquals("Updated first", f.cards.benefits.value.getValue(f.first).single().title)
    }

    @Test fun stopSelectedProgramReleasesItsReadAndLeavesAnotherProgramRunning() = runTest {
        val f = Fixture(this); f.connect()
        val closed = mutableSetOf<String>()
        f.onBenefits = { id -> try { awaitCancellation() } finally { closed += id } }
        f.manager.refresh("amex", RefreshReason.MANUAL); runCurrent()
        val page = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase")); runCurrent()
        assertEquals(setOf("amex", "chase"), f.programReads.toSet())
        f.manager.cancelPage(RefreshPage.BENEFITS); page.join(); runCurrent()
        assertTrue(page.isCancelled)
        assertTrue("chase" in closed)
        assertFalse("amex" in closed)
        assertTrue(f.manager.refreshingPages.value.isEmpty())
        f.manager.stop("amex")
    }

    @Test fun stoppingBeforeSelectedRequestStartsDoesNotCancelUnrelatedProgram() = runTest {
        val f = Fixture(this); f.connect()
        val closed = mutableSetOf<String>()
        f.onBenefits = { id -> try { awaitCancellation() } finally { closed += id } }
        f.manager.refresh("amex", RefreshReason.MANUAL); runCurrent()
        val page = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase"))
        f.manager.cancelPage(RefreshPage.BENEFITS)
        page.join(); runCurrent()
        assertTrue(page.isCancelled)
        assertTrue("The pending request must not use another request's cancellation scope", closed.isEmpty())
        assertEquals(listOf("amex"), f.programReads)
        f.manager.stop("amex")
    }

    @Test fun signInAndCodeEventsDriveProgressAndLateEventsCannotReplaceBenefitsProgress() = runTest {
        val f = Fixture(this); f.connect()
        val signIn = CompletableDeferred<Unit>(); val benefits = CompletableDeferred<Unit>()
        f.onFetch = { id, allowed -> if (!allowed) SyncResult.NeedsReconnect else {
            f.manager.markStep(id, ProgramSyncState.SigningIn); signIn.await(); SyncResult.Success(50)
        } }
        f.onBenefits = { benefits.await(); BenefitsRead(null, emptyMap()) }
        val page = f.manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase")); runCurrent()
        assertEquals(RefreshPhase.SIGNING_IN, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).phase)
        f.manager.markStep("chase", ProgramSyncState.AwaitingCode)
        assertEquals(RefreshPhase.WAITING_FOR_CODE, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).phase)
        signIn.complete(Unit); runCurrent()
        assertEquals(RefreshPhase.UPDATING_BENEFITS, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).phase)
        f.manager.markStep("chase", ProgramSyncState.SigningIn)
        assertEquals(RefreshPhase.UPDATING_BENEFITS, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).phase)
        assertTrue(page.isActive)
        f.manager.markCardActivity("chase", RefreshPhase.UPDATING_BENEFITS, "Chase Sapphire Reserve", f.first)
        assertEquals(f.first, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).card)
        val detail = RefreshDetail(RefreshStep.READING_DETAILS, 2, 3)
        f.manager.markCardActivity("chase", RefreshPhase.UPDATING_BENEFITS, "Chase Sapphire Reserve", f.first, detail)
        assertEquals(detail, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS).detail)
        val active = f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS)
        f.manager.markCardActivity("amex", RefreshPhase.UPDATING_BENEFITS, "Other program")
        f.manager.markCardActivity("chase", RefreshPhase.CHECKING_OFFERS, "Wrong phase")
        assertEquals(active, f.manager.refreshProgress.value.getValue(RefreshPage.BENEFITS))
        benefits.complete(Unit); page.join()
        f.manager.markCardActivity("chase", RefreshPhase.UPDATING_BENEFITS, "Late event")
        assertTrue(f.manager.refreshProgress.value.isEmpty())
    }

    @Test fun selectedProductUpdateRequiresCompleteUnambiguousEvidenceAndDoesNotApplyOtherCards() = runTest {
        val f = Fixture(this); f.connect()
        val listed = listOf(CardDraft("Sapphire Reserve", f.first.cardId), CardDraft("Another product", f.second.cardId))
        f.manager.applyBenefits("chase", BenefitsRead(CardList(listed, false), emptyMap()), targetCard = f.first)
        assertTrue(f.products.isEmpty())
        f.manager.applyBenefits("chase", BenefitsRead(CardList(listed, true), emptyMap()), targetCard = f.first)
        assertEquals(listOf(f.first to "Sapphire Reserve"), f.products)
        assertEquals("Fixture second", f.cards.cards.value.first { it.key == f.second }.name)
        f.products.clear()
        val inventory = ConnectionInventory("chase", "fixture", listOf(SourceCard("a".repeat(64), "Sapphire Preferred", "1001")), true)
        f.manager.applyBenefits("chase", BenefitsRead(CardList(listed, true), emptyMap(), inventories = listOf(inventory)), targetCard = f.first)
        assertTrue("Conflicting selectors cannot retire product data", f.products.isEmpty())
        f.manager.applyBenefits("chase", BenefitsRead(null, emptyMap(), inventories = listOf(inventory)), targetCard = f.first)
        assertEquals(listOf(f.first to "Sapphire Preferred"), f.products)
    }

    @Test fun exactCardReadWithoutAdapterSupportNeverFallsBackToAProgramRead() = runTest {
        val source = BenefitsSource { _, _, _ -> error("Program-wide read must not run") }
        val read = source.readCard(requireNotNull(StaticCatalogRepository().program("chase")), Host, 120000,
            CardKey("chase", "1001"), setOf("a".repeat(64)))
        assertEquals(BenefitsStop.UNSUPPORTED, read.stop)
    }
}

/** The page-scope Stability Gate of v0.10.0 Phase 2 (ADR-0013): each page refresh does only its own work. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ScopedPageRefreshGateTest {
    private val catalog = StaticCatalogRepository()
    private val chase = requireNotNull(catalog.program("chase"))
    private val amex = requireNotNull(catalog.program("amex"))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val cards = FakeCards()
    private val events = mutableListOf<String>()
    private val blocked = mutableSetOf<String>()
    private var sessionResult: SyncResult = SyncResult.Success(10)
    private var signInResult: SyncResult = SyncResult.Success(10)
    private var sessionRelease: CompletableDeferred<Unit>? = null
    private var signInRelease: CompletableDeferred<Unit>? = null
    private var benefitsRelease: CompletableDeferred<Unit>? = null
    private var offersRelease: CompletableDeferred<Unit>? = null
    private var inventory = BenefitsRead(null, emptyMap())
    private var signInAttempts = 0

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Source stub owns no browser")
    }

    /** Tells a full benefits read from a card-only inventory read and a single-card read. */
    private val benefits = object : BenefitsSource {
        override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
            events += "benefits"
            benefitsRelease?.await()
            return BenefitsRead(null, emptyMap())
        }
        override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
            events += "inventory"
            return inventory
        }
        override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>): BenefitsRead {
            events += "card ${card.cardId}"
            return BenefitsRead(null, emptyMap())
        }
    }

    private val offers = object : OffersSource {
        override fun supports(programId: String) = true
        override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) {
            events += "offers"
            offersRelease?.await()
        }
    }

    private fun TestScope.manager(programs: List<Program> = listOf(chase)) = SyncManager(accounts, sessions, FakeCatalog(programs),
        source = { _, _, _, signIn ->
            if (signIn) {
                signInAttempts++
                events += "sign-in"
                try { signInRelease?.await() } catch (cancelled: CancellationException) { events += "sign-in cancelled"; throw cancelled }
                // A refused password pauses automatic sign-in, as the saved sign-in store does.
                signInResult.also { if (it == SyncResult.Failure(FailureReason.PasswordRefused)) blocked += "chase" }
            } else {
                events += "session"
                sessionRelease?.await()
                sessionResult
            }
        },
        canSignInAutomatically = { it !in blocked }, scope = backgroundScope, host = { Host },
        clock = { 1000 + testScheduler.currentTime }, elapsed = { testScheduler.currentTime },
        benefitsSource = benefits, cards = cards, offersSource = offers)

    private suspend fun connected(programId: String = "chase") {
        accounts.addAccount(programId, AccountStatus.CONNECTED, 1)
        sessions.markConnected(programId, 1)
    }

    /** Makes the program's session read come back signed out, so the page's refresh must sign in. */
    private fun signedOut() {
        sessionResult = SyncResult.NeedsReconnect
        signInRelease = CompletableDeferred()
    }

    @Test fun programsPageStartsNoBenefitsOrOffersReads() = runTest {
        connected()
        manager().refreshPage(RefreshPage.PROGRAMS).join()
        assertEquals(listOf("session"), events)
    }

    @Test fun benefitsPageStartsNoOffersReads() = runTest {
        connected()
        manager().refreshPage(RefreshPage.BENEFITS).join()
        assertEquals(listOf("session", "benefits"), events)
    }

    @Test fun offersPageReadsTheCardInventoryButWritesNoBenefitRows() = runTest {
        connected("amex")
        inventory = BenefitsRead(CardList.from(listOf(CardDraft("Fixture card", "12345")), true),
            mapOf("12345" to listOf(BenefitDraft(BenefitSection.LISTED, "Fixture benefit", null, null, null, null, false))))
        manager(listOf(amex)).refreshPage(RefreshPage.OFFERS).join()
        assertTrue("The Offers page refreshes the card list", "inventory" in events)
        assertFalse("The Offers page never reads benefit rows", "benefits" in events)
        assertEquals(listOf("12345"), cards.cards.value.map { it.lastDigits })
        assertTrue("No benefit row is written from an Offers refresh", cards.benefits.value.values.all { it.isEmpty() })
    }

    @Test fun aSingleCardBenefitsRefreshStartsNoOffersRead() = runTest {
        connected()
        cards.applyCardList("chase", CardList.from(listOf(CardDraft("Fixture card", "12345")), true), 1)
        manager().refreshPage(RefreshPage.BENEFITS, RefreshTarget("chase", CardKey("chase", "12345"))).join()
        assertTrue("card 12345" in events)
        assertFalse("offers" in events)
    }

    @Test fun aNarrowerPageJoiningWiderWorkWaitsOnlyForItsOwnKinds() = runTest {
        connected()
        benefitsRelease = CompletableDeferred(); offersRelease = CompletableDeferred()
        val manager = manager()
        manager.refresh("chase", RefreshReason.MANUAL)
        runCurrent()
        val page = manager.refreshPage(RefreshPage.BENEFITS)
        runCurrent()
        assertFalse("The Benefits page waits for the benefits read", page.isCompleted)
        benefitsRelease!!.complete(Unit)
        runCurrent()
        assertTrue("The Benefits page does not wait for the wider run's offers", page.isCompleted)
        assertTrue("offers" in events)
        assertFalse(offersRelease!!.isCompleted)
        manager.stop("chase")
    }

    @Test fun aBenefitsPageJoiningABalanceOnlyRunStillReadsBenefits() = runTest {
        connected()
        sessionRelease = CompletableDeferred()
        val manager = manager()
        manager.refresh("chase", RefreshReason.MANUAL, RefreshScopes.BALANCE)
        runCurrent()
        val page = manager.refreshPage(RefreshPage.BENEFITS)
        runCurrent()
        sessionRelease!!.complete(Unit)
        page.join()
        assertEquals("The two requests share one session read", 1, events.count { it == "session" })
        assertTrue("benefits" in events)
    }

    @Test fun stopOnOnePageKeepsASignInAnotherPageStillHolds() = runTest {
        connected(); signedOut()
        val manager = manager()
        val programs = manager.refreshPage(RefreshPage.PROGRAMS); runCurrent()
        val benefitsPage = manager.refreshPage(RefreshPage.BENEFITS); runCurrent()
        assertEquals(1, signInAttempts)
        manager.cancelPage(RefreshPage.PROGRAMS); runCurrent()
        assertFalse("The Benefits page still holds the sign-in", "sign-in cancelled" in events)
        signInRelease!!.complete(Unit)
        benefitsPage.join()
        assertTrue(programs.isCancelled)
        assertTrue("benefits" in events)
        assertEquals(1, signInAttempts)
    }

    @Test fun stopOnTheLastPageHoldingASignInCancelsIt() = runTest {
        connected(); signedOut()
        val manager = manager()
        manager.refreshPage(RefreshPage.PROGRAMS); runCurrent()
        manager.refreshPage(RefreshPage.BENEFITS); runCurrent()
        manager.cancelPage(RefreshPage.PROGRAMS); runCurrent()
        manager.cancelPage(RefreshPage.BENEFITS); runCurrent()
        assertTrue("sign-in cancelled" in events)
        assertFalse("A stopped Benefits page starts no read later", "benefits" in events)
    }

    @Test fun aRefusedPasswordPauseGivesAtMostOneAttemptAcrossProgramsBenefitsAndOffers() = runTest {
        connected()
        sessionResult = SyncResult.NeedsReconnect
        signInResult = SyncResult.Failure(FailureReason.PasswordRefused)
        blocked += "chase"
        accounts.recordSignInStop("chase", SignInStopReason.REFUSED)
        val manager = manager()
        for (page in listOf(RefreshPage.PROGRAMS, RefreshPage.BENEFITS, RefreshPage.OFFERS)) {
            // What MainActivity and the page refresh service do before every page refresh.
            val pauses = PagePauses.of(page, manager.refreshProgramIds(page), blocked, accounts.observeAccounts().first())
            blocked -= pauses.lift
            manager.refreshPage(page, skip = pauses.skip).join()
            advanceTimeBy(20_000)
        }
        assertEquals("A refused password is typed again only from Programs", 1, signInAttempts)
    }

    @Test fun aServicePageRefreshContinuesAfterTheActivityHostIsCleared() = runTest {
        connected()
        benefitsRelease = CompletableDeferred()
        val serviceHost = object : WebViewHost by Host {}
        val manager = manager()
        val page = manager.refreshServicePage(RefreshPage.BENEFITS, serviceHost)
        runCurrent()
        manager.cancelHeadless()
        benefitsRelease!!.complete(Unit)
        page.join()
        assertFalse(page.isCancelled)
        assertEquals(listOf("session", "benefits"), events)
    }

    @Test fun cleaningUpOneServiceLeavesAnotherServicesWorkRunning() = runTest {
        connected(); signedOut()
        val pageHost = object : WebViewHost by Host {}
        val catchUpHost = object : WebViewHost by Host {}
        val manager = manager()
        val catchUp = manager.refreshAll(RefreshReason.MANUAL, serviceHost = catchUpHost)
        runCurrent()
        manager.cancelServiceWork(pageHost); runCurrent()
        assertFalse("sign-in cancelled" in events)
        signInRelease!!.complete(Unit)
        catchUp.join()
        assertFalse(catchUp.isCancelled)
    }

    private fun TestScope.advanceTimeBy(ms: Long) = testScheduler.advanceTimeBy(ms).also { runCurrent() }
}
