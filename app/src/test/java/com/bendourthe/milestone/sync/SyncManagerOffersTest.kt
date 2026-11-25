package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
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
    private var failBenefits = false
    private var waitOffers = false
    private var automationEnabled = false
    private var waitAutomation = false
    private var loseForegroundAfterRead = false
    private var failOffers = false
    private val readBudgets = mutableListOf<Long>()
    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Source stub owns no browser")
    }
    private fun TestScope.manager(automation: OffersAutomation? = null) = SyncManager(accounts, sessions, FakeCatalog(listOf(program)),
        source = { _, _, _, _ -> SyncResult.Success(10) }, scope = backgroundScope, host = { Host },
        clock = { 1000 + testScheduler.currentTime },
        benefitsSource = { _, _, budget ->
            assertEquals(120000L, budget)
            events += "benefits"
            if (failBenefits) error("Synthetic failure")
            BenefitsRead(null, emptyMap())
        }, cards = cards,
        offersSource = { _, _, budget ->
            assertEquals(if (automation?.enabled(program, Host) == true) 90000L else 120000L, budget)
            readBudgets += budget
            events += "offers"
            if (loseForegroundAfterRead) automationEnabled = false
            if (failOffers) error("Synthetic source failure")
            if (waitOffers) try { awaitCancellation() } finally { events += "cancelled" }
        }, offersAutomation = automation)
    private fun automation() = object : OffersAutomation {
        override fun enabled(program: Program, host: WebViewHost) = automationEnabled && host === Host
        override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) {
            assertEquals(30000L, budgetMs)
            events += "automation"
            if (waitAutomation) try { awaitCancellation() } finally { events += "automation cancelled" }
        }
    }
    private suspend fun connected() {
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        sessions.markConnected("chase", 1)
    }
    @Test fun interactiveSuccessReadsBenefitsThenOffersWithIndependentBudgets() = runTest {
        connected(); manager().applyInteractive("chase", SyncResult.Success(10)); runCurrent()
        assertEquals(listOf("benefits", "offers"), events)
    }
    @Test fun normalBenefitsFailureStillAttemptsOffers() = runTest {
        connected(); failBenefits = true
        manager().applyInteractive("chase", SyncResult.Success(10)); runCurrent()
        assertEquals(listOf("benefits", "offers"), events)
    }
    @Test fun keepAliveNeverStartsAnOffersRead() = runTest {
        connected(); manager().refreshAll(RefreshReason.KEEP_ALIVE).join(); runCurrent()
        assertTrue(events.isEmpty())
    }
    @Test fun programStopWaitsForOffersCancellation() = runTest {
        connected(); waitOffers = true
        val manager = manager(); manager.applyInteractive("chase", SyncResult.Success(10)); runCurrent()
        manager.stop("chase")
        assertEquals(listOf("benefits", "offers", "cancelled"), events)
    }
    @Test fun leavingTheScreenCancelsAndReturnResumesTheRead() = runTest {
        connected(); waitOffers = true
        val manager = manager(); manager.applyInteractive("chase", SyncResult.Success(10)); runCurrent()
        manager.cancelHeadless(); runCurrent()
        assertEquals("cancelled", events.last())
        manager.refreshAll(RefreshReason.ON_START).join(); runCurrent()
        assertEquals(2, events.count { it == "offers" })
        manager.stop("chase")
    }
    @Test fun foregroundAutomationFollowsReadWithinTheExistingOffersCeiling() = runTest {
        connected(); automationEnabled=true
        manager(automation()).applyInteractive("chase",SyncResult.Success(10));runCurrent()
        assertEquals(listOf("benefits","offers","automation"),events)
        assertEquals(listOf(90000L),readBudgets)
    }
    @Test fun disabledAutomationKeepsTheFullReadOnlyBudget() = runTest {
        connected();manager(automation()).applyInteractive("chase",SyncResult.Success(10));runCurrent()
        assertEquals(listOf("benefits","offers"),events)
        assertEquals(listOf(120000L),readBudgets)
    }
    @Test fun foregroundLossAfterDiscoveryPreventsAutomation() = runTest {
        connected();automationEnabled=true;loseForegroundAfterRead=true
        manager(automation()).applyInteractive("chase",SyncResult.Success(10));runCurrent()
        assertEquals(listOf("benefits","offers"),events)
    }
    @Test fun discoveryTimeoutStillLeavesTheReservedAutomationTurn() = runTest {
        connected();automationEnabled=true;waitOffers=true
        val manager=manager(automation());manager.applyInteractive("chase",SyncResult.Success(10));runCurrent()
        advanceTimeBy(90001);runCurrent()
        assertEquals(listOf("benefits","offers","cancelled","automation"),events)
        manager.stop("chase")
    }
    @Test fun totalOffersDeadlineCancelsLongRunningAutomation() = runTest {
        connected();automationEnabled=true;waitOffers=true;waitAutomation=true
        manager(automation()).applyInteractive("chase",SyncResult.Success(10));runCurrent()
        advanceTimeBy(120001);runCurrent()
        assertEquals(listOf("benefits","offers","cancelled","automation","automation cancelled"),events)
    }
    @Test fun programStopWaitsForAutomationCleanup() = runTest {
        connected();automationEnabled=true;waitAutomation=true
        val manager=manager(automation());manager.applyInteractive("chase",SyncResult.Success(10));runCurrent()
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
        manager(automation()).applyInteractive("chase",SyncResult.Success(10));runCurrent()
        assertEquals(listOf("benefits","offers"),events)
    }

}
