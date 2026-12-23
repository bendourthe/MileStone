package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SyncManagerOffersTest {
    private val program = requireNotNull(StaticCatalogRepository().program("chase"))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val cards = FakeCards()
    private val events = mutableListOf<String>()
    private var completeCardInventory = false
    private var failBenefits = false
    private var waitBenefits = false
    private var waitOffers = false
    private var offerReadDelayMs = 0L
    private var benefitsRelease: CompletableDeferred<Unit>? = null
    private var offersRelease: CompletableDeferred<Unit>? = null
    private var automationEnabled = false
    private var waitAutomation = false
    private var loseForegroundAfterRead = false
    private var failOffers = false
    private var sessionDelayMs = 0L
    private var sessionRead: SyncResult = SyncResult.Success(10)
    private val firstReads = ArrayDeque<SyncResult>()
    private var signInResult: SyncResult = SyncResult.Success(10)
    private val fetchSteps = mutableListOf<Boolean>()
    private var appliedResults = 0
    private val readBudgets = mutableListOf<Long>()
    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Source stub owns no browser")
    }
    private fun TestScope.manager(automation: OffersAutomation? = null, benefitsEnabled: Boolean = true, cardRepository: CardRepository = cards, automaticSignIn: Boolean = false) = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
        source = { _, _, _, signIn -> fetchSteps += signIn; if (sessionDelayMs > 0) delay(sessionDelayMs); if (signIn) signInResult else firstReads.removeFirstOrNull() ?: sessionRead },
        canSignInAutomatically = { automaticSignIn }, scope = backgroundScope, host = { Host },
        onResult = { _, _, _ -> appliedResults++ },
        clock = { 1000 + testScheduler.currentTime }, elapsed = { testScheduler.currentTime },
        benefitsSource = if (benefitsEnabled) BenefitsSource { _, _, budget ->
            assertEquals(120000L, budget)
            events += "benefits"
            if (failBenefits) error("Synthetic failure")
            if (waitBenefits) awaitCancellation()
            benefitsRelease?.await()
            BenefitsRead(null, emptyMap(), inventories = if (completeCardInventory)
                listOf(ConnectionInventory("chase", "chase", emptyList(), complete = true)) else emptyList())
        } else null, cards = cardRepository,
        offersSource = { _, _, budget ->
            assertEquals(if (automation?.enabled(program, Host) == true) 90000L else 120000L, budget)
            readBudgets += budget
            events += "offers"
            if (offerReadDelayMs > 0) delay(offerReadDelayMs)
            if (loseForegroundAfterRead) automationEnabled = false
            if (failOffers) error("Synthetic source failure")
            if (waitOffers) try { awaitCancellation() } finally { events += "cancelled" }
            offersRelease?.await()
        }, offersAutomation = automation)
    private fun automation() = object : OffersAutomation {
        override fun enabled(program: Program, host: WebViewHost) = automationEnabled && host === Host
        override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) {
            assertTrue("Adding stays inside the original total Offers window", budgetMs in 1..120_000)
            events += "automation"
            if (waitAutomation) try { awaitCancellation() } finally { events += "automation cancelled" }
        }
    }
    /** An automatic Offers refresh for every account, as a scheduled run starts one (the app-open pass is gone, ADR-0013). */
    private fun TestScope.automaticOffers(manager: SyncManager): kotlinx.coroutines.Job = launch {
        accounts.accounts.value.map { manager.refreshOffers(it.programId, reason = RefreshReason.SCHEDULED) }.joinAll()
    }

    @Test fun amexInventorySchedulesOffersOnlyOnceAfterACompleteProgramRead() = runTest {
        val amex = requireNotNull(StaticCatalogRepository().program("amex"))
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        sessions.markConnected("amex", 1)
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(amex)),
            source = { _, _, _, _ -> SyncResult.Success(10) }, scope = backgroundScope,
            host = { Host }, cards = cards,
            offersSource = ProgramOffersSource(mapOf("amex" to OffersSource { p, _, _ -> events += p.programId })))
        val list = CardList.from(listOf(CardDraft("Fixture card", "12345")), true)
        val read = BenefitsRead(list, emptyMap())
        manager.applyBenefits("amex", read.copy(cards = list.copy(complete = false)))
        manager.applyBenefits("amex", read, refreshOffersAfterInventory = false)
        assertTrue(events.isEmpty())
        manager.applyBenefits("amex", read)
        assertEquals(listOf("amex"), events)
    }

    private suspend fun connected() {
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        sessions.markConnected("chase", 1)
    }
    @Test fun openingWithOffersOffStillReadsDueBalanceAndBenefitsWithoutOffersOrActions() = runTest {
        connected(); automationEnabled = true; completeCardInventory = true
        val manager = manager(automation = automation())
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join(); runCurrent()
        assertEquals(listOf(false), fetchSteps)
        assertTrue(events.contains("benefits"))
        assertFalse("Startup-off must not read Offers after balance or inventory", events.contains("offers"))
        assertFalse("Startup-off must not add Offers", events.contains("automation"))
    }

    private fun acceptedInventoryRepository() = object : CardRepository by cards {
        override suspend fun applyConnectionInventory(inventory: ConnectionInventory, readEpochMs: Long) = InventoryOutcome.APPLIED
    }

    @Test fun startupOffersOffAlsoSuppressesAcceptedInventoryFollowup() = runTest {
        connected(); completeCardInventory = true; automationEnabled = true
        val manager = manager(automation(), cardRepository = acceptedInventoryRepository())
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join(); runCurrent()
        assertEquals(listOf("benefits"), events)
    }

    @Test fun startupOffersOffKeepsTheReconnectAndBenefitsWithoutReadingOffers() = runTest {
        connected(); sessionRead = SyncResult.NeedsReconnect; completeCardInventory = true
        val manager = manager(cardRepository = acceptedInventoryRepository(), automaticSignIn = true)
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join(); runCurrent()
        assertEquals(listOf(false, true), fetchSteps)
        assertEquals(AccountStatus.CONNECTED, accounts.accounts.value.single().status)
        assertEquals(listOf("benefits"), events)
    }

    @Test fun startupOffersOffResumesBenefitsButRetainsInterruptedOffersForALaterPermittedPass() = runTest {
        connected(); waitBenefits = true; waitOffers = true
        val manager = manager(cardRepository = acceptedInventoryRepository())
        manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        manager.cancelHeadless(); runCurrent()
        val offersBeforeReturn = events.count { it == "offers" }
        val benefitsBeforeReturn = events.count { it == "benefits" }
        waitBenefits = false; waitOffers = false; completeCardInventory = true
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join(); runCurrent()
        assertEquals(benefitsBeforeReturn + 1, events.count { it == "benefits" })
        assertEquals(offersBeforeReturn, events.count { it == "offers" })
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = true).join(); runCurrent()
        assertEquals("The skipped pending Offers read must remain available", offersBeforeReturn + 1, events.count { it == "offers" })
    }

    @Test fun explicitOffersAndCardMatchRefreshRemainAvailableAfterStartupOffersOff() = runTest {
        connected()
        val manager = manager()
        manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join(); runCurrent()
        assertFalse("offers" in events)
        manager.refreshPage(RefreshPage.OFFERS).join(); runCurrent()
        val afterManual = events.count { it == "offers" }
        assertTrue(afterManual > 0)
        manager.refreshOffers("chase", afterCurrent = true).join(); runCurrent()
        assertEquals(afterManual + 1, events.count { it == "offers" })
    }

    @Test fun inventoryProducerAwaitsQueuedOffersOutsideTheProgramLock() = runTest {
        connected(); offersRelease = CompletableDeferred()
        val manager = manager(cardRepository = acceptedInventoryRepository())
        val read = BenefitsRead(null, emptyMap(), inventories = listOf(ConnectionInventory("chase", "chase", emptyList(), complete = true)))
        val producer = backgroundScope.launch { manager.applyBenefits("chase", read) }; runCurrent()
        assertTrue("The producer owns its queued downstream Offers work", producer.isActive)
        assertTrue("offers" in events)
        val resultsBeforeManual = appliedResults
        val manual = manager.refreshPage(RefreshPage.PROGRAMS); runCurrent()
        assertTrue("The manual result must be applied while Offers remains blocked", appliedResults > resultsBeforeManual)
        offersRelease!!.complete(Unit); producer.join(); manual.join(); runCurrent()
        assertTrue(manager.refreshingPages.value.isEmpty())
    }

    @Test fun openingOffersChecksTheCurrentSessionWithoutRepeatingASavedSignIn() = runTest {
        connected()
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        automaticOffers(manager).join()
        assertEquals(listOf(false), fetchSteps)
        automaticOffers(manager).join()
        assertEquals(listOf(false, false), fetchSteps)
        assertEquals(listOf("offers", "offers"), events)
    }

    @Test fun openingOffersRepairsAnActuallyExpiredSessionBeforeDiscovery() = runTest {
        connected(); sessionRead = SyncResult.NeedsReconnect
        automaticOffers(manager(automaticSignIn = true)).join()
        assertEquals(listOf(false, true), fetchSteps)
        assertEquals(listOf("offers"), events)
        assertEquals(AccountStatus.CONNECTED, accounts.accounts.value.single().status)
    }

    @Test fun aSessionThatExpiresBetweenOffersRefreshesIsRepairedWithoutAKeepAliveEvent() = runTest {
        connected()
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        automaticOffers(manager).join()
        sessionRead = SyncResult.NeedsReconnect
        automaticOffers(manager).join()
        assertEquals(listOf(false, false, true), fetchSteps)
        assertEquals(listOf("offers", "offers"), events)
    }

    @Test fun manualOffersRetriesARecentAutomaticSignInFailureWithoutRelaxingAutomaticCooldown() = runTest {
        connected(); sessionRead = SyncResult.NeedsReconnect
        signInResult = SyncResult.Failure(FailureReason.SignInUnfinished)
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        automaticOffers(manager).join()
        assertEquals(1, fetchSteps.count { it })
        signInResult = SyncResult.Success(10)
        manager.refreshPage(RefreshPage.OFFERS).join()
        assertEquals("Confirmed manual Offers must bypass automatic recovery backoff", 2, fetchSteps.count { it })
        assertEquals(AccountStatus.CONNECTED, accounts.accounts.value.single().status)
    }

    @Test fun offersNeverTypeWithoutSavedSignInPermission() = runTest {
        connected(); sessionRead = SyncResult.NeedsReconnect
        automaticOffers(manager(benefitsEnabled = false)).join()
        assertEquals(listOf(false), fetchSteps)
    }

    @Test fun aConcurrentProgramRefreshSuppliesTheSingleOffersDiscovery() = runTest {
        connected(); sessionDelayMs = 1_000
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        val normal = manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        val offers = automaticOffers(manager); runCurrent()
        advanceTimeBy(1_000); runCurrent(); normal.join(); offers.join()
        assertEquals(listOf(false), fetchSteps)
        assertEquals(listOf("offers"), events)
    }

    @Test fun aConcurrentKeepAliveIsSharedButDoesNotReplaceOffersDiscovery() = runTest {
        connected(); sessionDelayMs = 1_000
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        val normal = manager.refresh("chase", RefreshReason.KEEP_ALIVE); runCurrent()
        val offers = automaticOffers(manager); runCurrent()
        advanceTimeBy(1_000); runCurrent(); normal.join(); offers.join()
        assertEquals(listOf(false), fetchSteps)
        assertEquals(listOf("offers"), events)
    }

    @Test fun anOffersRefreshThatTimesOutAndThenFindsTheSessionEndedSignsInOnlyNextTime() = runTest {
        connected()
        firstReads += listOf(SyncResult.Failure(FailureReason.Timeout), SyncResult.NeedsReconnect)
        val manager = manager(benefitsEnabled = false, automaticSignIn = true)
        manager.refreshOffers("chase").join()
        assertEquals("read twice, no password", listOf(false, false), fetchSteps)

        manager.refreshOffers("chase").join()
        assertEquals("the next refresh signs in", listOf(false, false, true), fetchSteps)
    }

    @Test fun noOffersAdapterStartsNoSessionWork() = runTest {
        connected()
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, signIn -> fetchSteps += signIn; SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, canSignInAutomatically = { true })
        automaticOffers(manager).join()
        assertTrue(fetchSteps.isEmpty())
    }

    @Test fun anUnsupportedOffersProgramStartsNoSessionWork() = runTest {
        val other = program.copy(programId = "unlisted-offers")
        accounts.addAccount(other.programId, AccountStatus.CONNECTED, 1); sessions.markConnected(other.programId, 1)
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program, other)),
            source = { _, _, _, signIn -> fetchSteps += signIn; SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, canSignInAutomatically = { true },
            offersSource = { _, _, _ -> events += "offers" })
        manager.refreshOffers(other.programId).join()
        assertTrue(fetchSteps.isEmpty()); assertTrue(events.isEmpty())
    }

    @Test fun slowBenefitsDoesNotDelayOffers() = runTest {
        connected(); waitBenefits = true
        val manager = manager(); manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(listOf("benefits", "offers"), events)
        manager.stop("chase")
    }
    @Test fun offersDoNotRequireABenefitsAdapter() = runTest {
        connected(); manager(benefitsEnabled = false).refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(listOf("offers"), events)
    }
    @Test fun offersCanRefreshWhileTheBalanceIsNotDue() = runTest {
        connected(); accounts.applySyncResult("chase", SyncResult.Success(10), 1000)
        val manager = manager(); manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertTrue(events.isEmpty())
        automaticOffers(manager).join()
        assertEquals(listOf("offers"), events)
    }
    @Test fun stopCancelsAQueuedPostMatchRefreshInsteadOfRestartingIt() = runTest {
        connected(); waitOffers = true
        val manager = manager()
        val first = manager.refreshOffers("chase"); runCurrent()
        val queued = manager.refreshOffers("chase", afterCurrent = true); runCurrent()
        assertEquals(1, events.count { it == "offers" })
        manager.stop("chase"); runCurrent()
        assertTrue(first.isCancelled); assertTrue(queued.isCancelled)
        assertEquals(listOf("offers", "cancelled"), events)
    }
    @Test fun aFullManualRefreshReadsBenefitsThenOffersWithIndependentBudgets() = runTest {
        connected(); manager().refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(listOf("benefits", "offers"), events)
    }
    // Owner decision 2026-12-18: adding a program reads its balance and benefits; offers wait for the Offers page or
    // the scheduled refresh.
    @Test fun aProgramAddedThroughTheSignInBrowserReadsBenefitsButNoOffers() = runTest {
        manager().applyInteractive("chase", SyncResult.Success(10)); runCurrent()
        assertEquals(listOf("benefits"), events)
    }
    @Test fun aProgramAddedWithItsSavedSignInReadsBenefitsButNoOffers() = runTest {
        assertEquals(SyncResult.Success(10), manager().connect("chase"))
        runCurrent()
        assertEquals(listOf("benefits"), events)
    }
    @Test fun normalBenefitsFailureStillAttemptsOffers() = runTest {
        connected(); failBenefits = true
        manager().refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(listOf("benefits", "offers"), events)
    }
    @Test fun keepAliveNeverStartsAnOffersRead() = runTest {
        connected(); manager().refreshAll(RefreshReason.KEEP_ALIVE).join(); runCurrent()
        assertTrue(events.isEmpty())
    }
    @Test fun programStopWaitsForOffersCancellation() = runTest {
        connected(); waitOffers = true
        val manager = manager(); manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        manager.stop("chase")
        assertEquals(listOf("benefits", "offers", "cancelled"), events)
    }
    @Test fun leavingTheScreenCancelsAndReturnResumesTheRead() = runTest {
        connected(); waitOffers = true
        val manager = manager(); manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        manager.cancelHeadless(); runCurrent()
        assertEquals("cancelled", events.last())
        manager.refreshAll(RefreshReason.SCHEDULED).join(); runCurrent()
        assertEquals(2, events.count { it == "offers" })
        manager.stop("chase")
    }
    @Test fun returningToInterruptedOffersRepairsTheSessionBeforeDiscovery() = runTest {
        verifyInterruptedOffersSessionRecovery(benefitsEnabled = false)
    }

    @Test fun returningToInterruptedBenefitsAndOffersRepairsTheSessionBeforeDiscovery() = runTest {
        verifyInterruptedOffersSessionRecovery(benefitsEnabled = true)
    }

    private suspend fun TestScope.verifyInterruptedOffersSessionRecovery(benefitsEnabled: Boolean) {
        connected(); waitOffers = true; waitBenefits = true
        val manager = manager(benefitsEnabled = benefitsEnabled, automaticSignIn = true)
        manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        manager.cancelHeadless(); runCurrent()
        // Only the resume's steps matter; the first refresh's own session read is not part of the check.
        fetchSteps.clear()
        sessionRead = SyncResult.NeedsReconnect
        manager.refreshAll(RefreshReason.SCHEDULED).join(); runCurrent()
        val opening = automaticOffers(manager)
        try {
            runCurrent()
            assertEquals("Resuming an old Offers read must not bypass expired-session recovery", listOf(false, true), fetchSteps)
            assertEquals(AccountStatus.CONNECTED, accounts.accounts.value.single().status)
        } finally {
            manager.stop("chase")
            opening.join()
        }
    }

    @Test fun stoppingAServiceBeforeItOwnsWorkLeavesAnAutomaticOffersReadRunning() = runTest {
        connected()
        waitOffers = true
        val manager = manager()
        val automatic = manager.refreshOffers("chase")
        runCurrent()
        assertEquals(listOf("offers"), events)
        manager.cancelServiceWork(object : WebViewHost by Host {})
        runCurrent()
        assertTrue(automatic.isActive)
        assertEquals(listOf("offers"), events)
        manager.stop("chase")
    }

    @Test fun aScheduledRunInTheServiceKeepsItsOffersReadWhenMileStoneLeavesTheScreen() = runTest {
        connected()
        val serviceHost = object : WebViewHost by Host {}
        val hosts = mutableListOf<WebViewHost>()
        val release = CompletableDeferred<Unit>()
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, _ -> SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, cards = cards,
            offersSource = { _, host, _ -> hosts += host; release.await() })
        val run = manager.refreshAll(RefreshReason.SCHEDULED, serviceHost = serviceHost)
        runCurrent()
        // MileStone is on screen, but the automatic Offers read uses the run's service window (ADR-0013).
        assertEquals(listOf<WebViewHost>(serviceHost), hosts)
        manager.cancelHeadless()
        runCurrent()
        assertTrue(run.isActive)
        release.complete(Unit)
        run.join()
        assertEquals(listOf<WebViewHost>(serviceHost), hosts)
    }

    @Test fun aUserOffersRefreshDuringAnAutomaticServiceReadRunsItsOwnPassAfterIt() = runTest {
        connected()
        val runHost = object : WebViewHost by Host {}
        val pageHost = object : WebViewHost by Host {}
        val calls = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        val source = object : OffersSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) { calls += "automatic"; release.await() }
            override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long,
                onStored: (com.bendourthe.milestone.domain.OfferRead) -> Unit) { calls += "page" }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, _ -> SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, cards = cards, offersSource = source)
        val run = manager.refreshAll(RefreshReason.SCHEDULED, serviceHost = runHost)
        runCurrent()
        val page = manager.refreshServicePage(RefreshPage.OFFERS, pageHost)
        runCurrent()
        assertEquals(listOf("automatic"), calls)
        release.complete(Unit)
        run.join()
        page.join()
        // The tap is not absorbed by the automatic read: its own pass produces the Offers summary.
        assertEquals(listOf("automatic", "page"), calls)
    }

    @Test fun appOpenBalanceFinishingDuringManualOffersDoesNotStartAnotherOffersScan() = runTest {
        connected()
        val releaseBalance = CompletableDeferred<Unit>()
        val serviceHost = object : WebViewHost by Host {}
        val hosts = mutableListOf<WebViewHost>()
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, _ -> releaseBalance.await(); SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, cards = cards,
            offersSource = { _, host, _ -> hosts += host })
        val startup = manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        val manual = manager.refreshServicePage(RefreshPage.OFFERS, serviceHost)
        runCurrent()
        assertTrue(manual.isActive)
        releaseBalance.complete(Unit)
        startup.join()
        manual.join()
        assertEquals(listOf(serviceHost), hosts)
    }

    @Test fun appOpenOffersSignInFinishingDuringManualOffersProducesManualResults() = runTest {
        connected()
        val releaseSignIn = CompletableDeferred<Unit>()
        val serviceHost = object : WebViewHost by Host {}
        val hosts = mutableListOf<WebViewHost>()
        val card = com.bendourthe.milestone.domain.CardKey("chase", "1001")
        val sourceKey = com.bendourthe.milestone.domain.OfferSourceKey("chase", com.bendourthe.milestone.domain.OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))
        val offer = com.bendourthe.milestone.domain.MerchantOffer(card, "offer-1", "Merchant", "10% back",
            enrollment = com.bendourthe.milestone.domain.OfferEnrollment.ADDED, sourceFresh = true)
        val offersSource = object : OffersSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) { hosts += host }
            override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long,
                onStored: (com.bendourthe.milestone.domain.OfferRead) -> Unit) {
                hosts += host
                onStored(com.bendourthe.milestone.domain.OfferRead(sourceKey, card, 1, 1,
                    com.bendourthe.milestone.domain.OfferReadStatus.COMPLETE, listOf(offer)))
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, _ -> releaseSignIn.await(); SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, cards = cards, offersSource = offersSource)
        val startup = automaticOffers(manager)
        runCurrent()
        val manual = manager.refreshServicePage(RefreshPage.OFFERS, serviceHost)
        runCurrent()
        assertTrue(manual.isActive)
        releaseSignIn.complete(Unit)
        startup.join()
        manual.join()
        assertEquals(listOf(serviceHost), hosts)
        val summary = requireNotNull(manager.offersRefreshResult.value)
        assertEquals(1, summary.found)
        assertEquals(1, summary.alreadyAdded)
    }

    @Test fun manualOffersKeepsItsHostAndProgressAcrossActivityStopButUserCanStop() = runTest {
        connected()
        var activityHost: WebViewHost? = Host
        val serviceHost = object : WebViewHost by Host {}
        val reading = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var readCount = 0
        val card = com.bendourthe.milestone.domain.CardKey("chase", "1001")
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, host, _, _ -> assertSame(serviceHost, host); SyncResult.Success(10) },
            scope = backgroundScope, host = { activityHost }, cards = cards,
            offersSource = { _, host, _ ->
                assertSame(serviceHost, host)
                readCount++
                reading.complete(Unit)
                try { release.await() } finally { events += "released" }
            })
        val refresh = manager.refreshServicePage(RefreshPage.OFFERS, serviceHost)
        reading.await()
        assertSame(refresh, manager.refreshServicePage(RefreshPage.OFFERS, serviceHost))
        manager.cancelHeadless()
        activityHost = null
        runCurrent()
        assertTrue(refresh.isActive)
        assertTrue(RefreshPage.OFFERS in manager.refreshingPages.value)
        assertEquals(RefreshPhase.UPDATING_CARDS, manager.refreshProgress.value[RefreshPage.OFFERS]?.phase)
        manager.markCardActivity("chase", RefreshPhase.CHECKING_OFFERS, card = card)
        assertEquals(RefreshPhase.CHECKING_OFFERS, manager.refreshProgress.value[RefreshPage.OFFERS]?.phase)
        activityHost = Host
        val opening = automaticOffers(manager)
        runCurrent()
        assertTrue("Returning can finish its automatic request while the manual refresh continues", opening.isCompleted)
        assertTrue(refresh.isActive)
        assertEquals(1, readCount)
        val addProgress = RefreshDetail(RefreshStep.PROCESSING_OFFER, 1, 13)
        manager.markCardActivity("chase", RefreshPhase.ADDING_OFFERS, card = card, detail = addProgress)
        assertEquals(RefreshPhase.CHECKING_OFFERS, manager.refreshProgress.value[RefreshPage.OFFERS]?.phase)
        manager.markCardActivity("chase", RefreshPhase.ADDING_OFFERS, card = card, detail = addProgress,
            serviceOfferProgress = true)
        assertEquals(RefreshPhase.ADDING_OFFERS, manager.refreshProgress.value[RefreshPage.OFFERS]?.phase)
        assertEquals(addProgress, manager.refreshProgress.value[RefreshPage.OFFERS]?.detail)
        manager.cancelPage(RefreshPage.OFFERS)
        refresh.join()
        assertTrue(refresh.isCancelled)
        assertTrue(manager.refreshingPages.value.isEmpty())
        assertEquals(listOf("released"), events)
    }

    @Test fun overlappingBenefitsDoesNotReplaceTheOffersStageOnReturn() = runTest {
        connected()
        benefitsRelease = CompletableDeferred()
        offersRelease = CompletableDeferred()
        val manager = manager()
        val opening = manager.refreshOffers("chase")
        runCurrent()
        val offers = manager.refreshPage(RefreshPage.OFFERS)
        runCurrent()
        val benefits = manager.refreshPage(RefreshPage.BENEFITS)
        runCurrent()
        assertTrue("The Benefits read is active", "benefits" in events && benefits.isActive)
        assertTrue(offers.isActive)
        assertEquals(RefreshPhase.UPDATING_BENEFITS, manager.refreshProgress.value[RefreshPage.BENEFITS]?.phase)
        assertTrue(manager.refreshProgress.value[RefreshPage.OFFERS]?.phase != RefreshPhase.UPDATING_BENEFITS)
        benefitsRelease?.complete(Unit)
        offersRelease?.complete(Unit)
        opening.join()
        offers.join()
        benefits.join()
        assertTrue(manager.refreshProgress.value.isEmpty())
    }

    @Test fun offersPageRefreshGoesDirectlyToOffersWithoutReadingBenefits() = runTest {
        connected()
        val inventory = object : BenefitsSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "unexpected tracker read"
                return BenefitsRead(null, emptyMap())
            }
            override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "inventory"
                return BenefitsRead(null, emptyMap(), inventories = listOf(ConnectionInventory("chase", "chase", emptyList(), complete = false)))
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, signIn -> fetchSteps += signIn; SyncResult.Success(10) },
            scope = backgroundScope, host = { Host }, benefitsSource = inventory, cards = cards,
            offersSource = { _, _, _ -> events += "offers" })
        manager.refreshPage(RefreshPage.OFFERS).join()
        assertEquals(listOf(false), fetchSteps)
        assertEquals(listOf("offers"), events)
        assertTrue(manager.refreshingPages.value.isEmpty())
    }

    @Test fun expiredOffersPageRefreshReconnectsThenGoesDirectlyToOffers() = runTest {
        connected()
        val inventory = object : BenefitsSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "trackers"
                return BenefitsRead(null, emptyMap())
            }
            override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "inventory"
                return BenefitsRead(null, emptyMap())
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, signIn -> fetchSteps += signIn; if (signIn) SyncResult.Success(10) else SyncResult.NeedsReconnect },
            canSignInAutomatically = { true }, scope = backgroundScope, host = { Host },
            benefitsSource = inventory, cards = cards, offersSource = { _, _, _ -> events += "offers" })
        manager.refreshPage(RefreshPage.OFFERS).join()
        assertEquals(listOf(false, true), fetchSteps)
        assertEquals(listOf("offers"), events)
    }

    @Test fun broaderBenefitsRefreshKeepsTrackersWhenJoiningOffersSignIn() = runTest {
        verifyBroaderRefreshJoiningOffersSignIn(RefreshPage.BENEFITS)
    }

    private suspend fun TestScope.verifyBroaderRefreshJoiningOffersSignIn(page: RefreshPage) {
        connected()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val inventory = object : BenefitsSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "trackers"
                return BenefitsRead(null, emptyMap())
            }
            override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                events += "inventory"
                return BenefitsRead(null, emptyMap())
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, signIn ->
                fetchSteps += signIn
                if (signIn) { release.await(); SyncResult.Success(10) } else SyncResult.NeedsReconnect
            }, canSignInAutomatically = { true }, scope = backgroundScope, host = { Host },
            benefitsSource = inventory, cards = cards, offersSource = { _, _, _ -> events += "offers" })
        val offers = manager.refreshPage(RefreshPage.OFFERS); runCurrent()
        val broader = manager.refreshPage(page); runCurrent()
        release.complete(Unit)
        broader.join(); offers.join()
        assertEquals("The shared sign-in must not be submitted again", 1, fetchSteps.count { it })
        assertTrue("A broader confirmed refresh must read its trackers", "trackers" in events)
        assertTrue(manager.refreshingPages.value.isEmpty())
    }

    @Test fun manualOffersCompletesWhileAnIndependentBenefitsReadIsStillRunning() = runTest {
        connected()
        val benefitsStarted = CompletableDeferred<Unit>()
        val releaseBenefits = CompletableDeferred<Unit>()
        val serviceHost = object : WebViewHost by Host {}
        val benefitsSource = object : BenefitsSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                benefitsStarted.complete(Unit)
                releaseBenefits.await()
                return BenefitsRead(null, emptyMap())
            }
            override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                error("Offers must use its own card selector")
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
            source = { _, _, _, _ -> SyncResult.Success(10) }, scope = backgroundScope, host = { Host },
            benefitsSource = benefitsSource, cards = cards, offersSource = { _, host, _ ->
                events += if (host === serviceHost) "manual offers" else "earlier offers"
            })
        try {
            val benefits = manager.refreshPage(RefreshPage.BENEFITS)
            benefitsStarted.await()
            runCurrent()
            val manual = manager.refreshServicePage(RefreshPage.OFFERS, serviceHost)
            runCurrent()
            assertTrue("Offers must complete without waiting for Benefits", manual.isCompleted)
            assertTrue("The separately requested Benefits read must continue", benefits.isActive)
            // The Benefits page reads benefits only, so the only Offers read is the manual one (ADR-0013 page scope).
            assertEquals(listOf("manual offers"), events)
            releaseBenefits.complete(Unit)
            benefits.join()
        } finally {
            releaseBenefits.complete(Unit)
        }
    }

    @Test fun pageRefreshStaysBusyThroughDownstreamReadsAndSharesRepeatedRequests() = runTest {
        connected(); waitBenefits = true; waitOffers = true
        val manager = manager()
        // The Benefits page stays busy through its own downstream read (Programs reads the balance only).
        val request = manager.refreshPage(RefreshPage.BENEFITS); runCurrent()
        assertTrue(manager.state.value.isEmpty())
        assertTrue(request.isActive)
        assertEquals(setOf(RefreshPage.BENEFITS), manager.refreshingPages.value)
        assertSame(request, manager.refreshPage(RefreshPage.BENEFITS))
        manager.stop("chase"); request.join()
        assertTrue(manager.refreshingPages.value.isEmpty())
    }

    @Test fun benefitsPageRefreshExcludesProgramsWithoutABenefitsReader() = runTest {
        connected()
        val airline = testProgram("airline", capability = program.syncCapability)
        accounts.addAccount(airline.programId, AccountStatus.CONNECTED, 1); sessions.markConnected(airline.programId, 1)
        val refreshed = mutableListOf<String>()
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program, airline)),
            source = { entry, _, _, _ -> refreshed += entry.programId; SyncResult.Success(10) },
            scope = backgroundScope, host = { Host })
        manager.refreshPage(RefreshPage.BENEFITS).join()
        assertEquals(listOf("chase"), refreshed)
    }

    @Test fun fastReadLeavesTheActualUnspentOffersWindowForAdding() = runTest {
        connected(); automationEnabled = true; offerReadDelayMs = 25_000
        val budgets = mutableListOf<Long>()
        val action = object : OffersAutomation {
            override fun enabled(program: Program, host: WebViewHost) = true
            override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) { budgets += budgetMs }
        }
        val manager = manager(action, benefitsEnabled = false)
        manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertTrue(budgets.isEmpty())
        advanceTimeBy(25_001); runCurrent()
        assertEquals(listOf(95_000L), budgets)
        manager.stop("chase")
    }

    @Test fun foregroundAutomationFollowsReadWithinTheExistingOffersCeiling() = runTest {
        connected(); automationEnabled=true
        manager(automation()).refresh("chase",RefreshReason.MANUAL);runCurrent()
        assertEquals(listOf("benefits","offers","automation"),events)
        assertEquals(listOf(90000L),readBudgets)
    }
    @Test fun disabledAutomationKeepsTheFullReadOnlyBudget() = runTest {
        connected();manager(automation()).refresh("chase",RefreshReason.MANUAL);runCurrent()
        assertEquals(listOf("benefits","offers"),events)
        assertEquals(listOf(120000L),readBudgets)
    }
    @Test fun foregroundLossAfterDiscoveryPreventsAutomation() = runTest {
        connected();automationEnabled=true;loseForegroundAfterRead=true
        manager(automation()).refresh("chase",RefreshReason.MANUAL);runCurrent()
        assertEquals(listOf("benefits","offers"),events)
    }
    @Test fun discoveryTimeoutStillLeavesTheReservedAutomationTurn() = runTest {
        connected();automationEnabled=true;waitOffers=true
        val manager=manager(automation());manager.refresh("chase",RefreshReason.MANUAL);runCurrent()
        advanceTimeBy(90001);runCurrent()
        assertEquals(listOf("benefits","offers","cancelled","automation"),events)
        manager.stop("chase")
    }
    @Test fun totalOffersDeadlineCancelsLongRunningAutomation() = runTest {
        connected();automationEnabled=true;waitOffers=true;waitAutomation=true
        manager(automation()).refresh("chase",RefreshReason.MANUAL);runCurrent()
        advanceTimeBy(120001);runCurrent()
        assertEquals(listOf("benefits","offers","cancelled","automation","automation cancelled"),events)
    }
    @Test fun programStopWaitsForAutomationCleanup() = runTest {
        connected();automationEnabled=true;waitAutomation=true
        val manager=manager(automation());manager.refresh("chase",RefreshReason.MANUAL);runCurrent()
        manager.stop("chase")
        assertEquals(listOf("benefits","offers","automation","automation cancelled"),events)
    }
    @Test fun keepAliveCannotStartAutomationEvenWhenItsForegroundGateIsTrue() = runTest {
        connected();automationEnabled=true
        manager(automation()).refreshAll(RefreshReason.KEEP_ALIVE).join();runCurrent()
        assertTrue(events.isEmpty())
    }
    @Test fun failedDiscoveryDoesNotProceedToIssuerActions() = runTest {
        connected();automationEnabled=true;failOffers=true
        manager(automation()).refresh("chase",RefreshReason.MANUAL);runCurrent()
        assertEquals(listOf("benefits","offers"),events)
    }

    @Test fun acceptedCompleteInventorySchedulesAnOffersPassAfterTheCurrentOne() = runTest {
        connected(); completeCardInventory = true
        val repository = object : CardRepository by cards {
            override suspend fun applyConnectionInventory(inventory: ConnectionInventory, readEpochMs: Long) = InventoryOutcome.APPLIED
        }
        val manager = manager(cardRepository = repository)
        manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(2, events.count { it == "offers" })
        runCurrent(); assertEquals(2, events.count { it == "offers" })
        manager.stop("chase")
    }

    @Test fun rejectedInventoryDoesNotScheduleAnExtraOffersPass() = runTest {
        connected(); completeCardInventory = true
        val repository = object : CardRepository by cards {
            override suspend fun applyConnectionInventory(inventory: ConnectionInventory, readEpochMs: Long) = InventoryOutcome.UNMATCHED
        }
        val manager = manager(cardRepository = repository)
        manager.refresh("chase", RefreshReason.MANUAL); runCurrent()
        assertEquals(1, events.count { it == "offers" })
        manager.stop("chase")
    }

    @Test fun scopedServiceOffersRefreshRunsOnlyTargetProgramAndSkipsInventoryWhenRequested() = runTest {
        connected()
        val amex = requireNotNull(StaticCatalogRepository().program("amex"))
        accounts.addAccount("amex", AccountStatus.CONNECTED, 0)
        sessions.markConnected("amex", 1)
        val serviceHost = object : WebViewHost by Host {}
        val readPrograms = mutableListOf<String>()
        var inventoryReads = 0
        val benefitsSource = object : BenefitsSource {
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) = BenefitsRead(null, emptyMap())
            override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
                inventoryReads++
                return BenefitsRead(null, emptyMap())
            }
        }
        val offersSource = object : OffersSource {
            override fun supports(programId: String) = programId in setOf("chase", "amex")
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) { readPrograms += program.programId }
            override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long,
                onStored: (OfferRead) -> Unit) { readPrograms += program.programId }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(program, amex)),
            BalanceSource { _, _, _, _ -> SyncResult.Success(10) }, backgroundScope, host = { Host },
            benefitsSource = benefitsSource, cards = cards, offersSource = offersSource)
        val refresh = manager.refreshServicePage(RefreshPage.OFFERS, serviceHost, RefreshTarget(programId = "amex"), skipCardInventory = true)
        runCurrent()
        refresh.join()
        assertEquals(listOf("amex"), readPrograms)
        assertEquals(0, inventoryReads)
        assertEquals(listOf("American Express"), manager.offersRefreshResult.value?.programs?.map { it.name })
    }

    @Test fun amexConfirmedExclusiveOfferIsExcludedFromSiblingCardUnaddedCounts() = runTest {
        val amex = requireNotNull(StaticCatalogRepository().program("amex"))
        accounts.addAccount("amex", AccountStatus.CONNECTED, 0)
        sessions.markConnected("amex", 1)
        val platinum = com.bendourthe.milestone.domain.CardKey("amex", "11001")
        val aspire = com.bendourthe.milestone.domain.CardKey("amex", "11002")
        val cardRepo = object : CardRepository by cards {
            override fun observeCards(programId: String) = kotlinx.coroutines.flow.flowOf(
                if (programId == "amex") listOf(
                    com.bendourthe.milestone.domain.Card("amex", "11001", "Platinum Card", 0, 1, null),
                    com.bendourthe.milestone.domain.Card("amex", "11002", "Hilton Honors Aspire Card", 0, 1, null),
                ) else emptyList()
            )
        }
        val source1 = com.bendourthe.milestone.domain.OfferSourceKey("amex", com.bendourthe.milestone.domain.OfferSourceKind.AMEX_CARD, "1".repeat(64))
        val source2 = com.bendourthe.milestone.domain.OfferSourceKey("amex", com.bendourthe.milestone.domain.OfferSourceKind.AMEX_CARD, "2".repeat(64))
        val sharedId = "a".repeat(64)
        val alreadyOnFirstId = "c".repeat(64)
        val stillOpenId = "b".repeat(64)
        val offersSource = object : OffersSource {
            override fun supports(programId: String) = programId == "amex"
            override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) {}
            override suspend fun readWithStoredResults(program: Program, host: WebViewHost, budgetMs: Long,
                onStored: (OfferRead) -> Unit) {
                val pAdded = com.bendourthe.milestone.domain.MerchantOffer(platinum, alreadyOnFirstId, "Existing", "Added",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.ADDED, sourceFresh = true)
                val pShared = com.bendourthe.milestone.domain.MerchantOffer(platinum, sharedId, "Shared", "Shared offer",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.NOT_ADDED, sourceFresh = true)
                val aAdded = com.bendourthe.milestone.domain.MerchantOffer(aspire, "a1", "Existing", "Added",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.ADDED, sourceFresh = true)
                val aShared = com.bendourthe.milestone.domain.MerchantOffer(aspire, sharedId, "Shared", "Shared offer",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.NOT_ADDED, sourceFresh = true)
                val aAlreadyClaimed = com.bendourthe.milestone.domain.MerchantOffer(aspire, alreadyOnFirstId, "Existing", "Added",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.NOT_ADDED, sourceFresh = true)
                val aStillOpen = com.bendourthe.milestone.domain.MerchantOffer(aspire, stillOpenId, "Other", "Other offer",
                    enrollment = com.bendourthe.milestone.domain.OfferEnrollment.NOT_ADDED, sourceFresh = true)
                onStored(OfferRead(source1, platinum, 1, 10, OfferReadStatus.PARTIAL, listOf(pAdded)))
                onStored(OfferRead(source1, platinum, 1, 11, OfferReadStatus.COMPLETE, listOf(pAdded, pShared)))
                onStored(OfferRead(source2, aspire, 1, 12, OfferReadStatus.PARTIAL, listOf(aAdded)))
                onStored(OfferRead(source2, aspire, 1, 13, OfferReadStatus.COMPLETE, listOf(aAdded, aShared, aAlreadyClaimed, aStillOpen)))
            }
        }
        val automation = object : OffersAutomation {
            override fun enabled(program: Program, host: WebViewHost) = program.programId == "amex"
            override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) {}
            override suspend fun drain(program: Program, host: WebViewHost, reads: Collection<OfferRead>): OfferAddPass {
                val target = com.bendourthe.milestone.domain.OfferActionTarget(
                    com.bendourthe.milestone.domain.OfferActionKey("amex", source1.accountHash, sharedId, null),
                    platinum, source1, 1)
                return OfferAddPass(confirmed = 1, pending = 0, confirmations = setOf(target))
            }
        }
        val manager = SyncManager(accounts, sessions, FakeCatalog(listOf(amex)),
            BalanceSource { _, _, _, _ -> SyncResult.Success(10) }, backgroundScope, host = { Host },
            cards = cardRepo, offersSource = offersSource, offersAutomation = automation)
        val refresh = manager.refreshServicePage(RefreshPage.OFFERS, object : WebViewHost by Host {}, RefreshTarget(programId = "amex"), skipCardInventory = true)
        runCurrent()
        refresh.join()
        val result = requireNotNull(manager.offersRefreshResult.value)
        assertFalse(result.incomplete)
        assertEquals(1, result.added)
        assertEquals(1, result.pending)
        val programResult = result.programs.single()
        assertEquals("amex", programResult.programId)
        val pCard = programResult.cards.first { it.name == "Platinum Card" }
        val aCard = programResult.cards.first { it.name == "Hilton Honors Aspire Card" }
        assertEquals(2, pCard.found); assertEquals(1, pCard.alreadyAdded); assertEquals(1, pCard.added); assertEquals(0, pCard.stillUnadded); assertFalse(pCard.incomplete)
        assertEquals(2, aCard.found); assertEquals(1, aCard.alreadyAdded); assertEquals(0, aCard.added); assertEquals(1, aCard.stillUnadded); assertFalse(aCard.incomplete)
        assertEquals(listOf(stillOpenId), aCard.unaddedOffers.map { it.id })
    }

}
