package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Benefits banner counts cards across programs reading at once (v0.10.0 Phase 3). */
@RunWith(RobolectricTestRunner::class)
class BenefitsCardTallyTest {
    private val catalog = StaticCatalogRepository()
    private val amex = requireNotNull(catalog.program("amex"))
    private val chase = requireNotNull(catalog.program("chase"))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val cards = FakeCards()
    private val releases = mapOf("amex" to CompletableDeferred<Unit>(), "chase" to CompletableDeferred<Unit>())
    private val started = mutableSetOf<String>()

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Source stub owns no browser")
    }

    private val benefits = object : BenefitsSource {
        override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long): BenefitsRead {
            started += program.programId
            releases.getValue(program.programId).await()
            return BenefitsRead(null, emptyMap())
        }
        override suspend fun readInventory(program: Program, host: WebViewHost, budgetMs: Long) = BenefitsRead(null, emptyMap())
        override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>) =
            BenefitsRead(null, emptyMap())
    }

    private fun TestScope.manager() = SyncManager(accounts, sessions, FakeCatalog(listOf(amex, chase)),
        source = { _, _, _, _ -> SyncResult.Success(10) }, scope = backgroundScope, host = { Host },
        clock = { 1000 + testScheduler.currentTime }, elapsed = { testScheduler.currentTime },
        benefitsSource = benefits, cards = cards)

    private suspend fun connected(programId: String) {
        accounts.addAccount(programId, AccountStatus.CONNECTED, 1)
        sessions.markConnected(programId, 1)
    }

    private fun SyncManager.counts() = refreshProgress.value[RefreshPage.BENEFITS]?.cardCounts()

    @Test fun theBarAdvancesPerCardForTwoProgramsReadingAtOnce() = runTest {
        connected("amex"); connected("chase")
        cards.applyCardList("chase", CardList.from(listOf(CardDraft("Card one", "1111"), CardDraft("Card two", "2222")), true), 1)
        val manager = manager()
        val page = manager.refreshPage(RefreshPage.BENEFITS)
        runCurrent()
        assertEquals("Both programs read at once", setOf("amex", "chase"), started)
        assertNull("No count before this refresh found every program's cards", manager.counts())
        assertEquals(0 to 2, manager.refreshProgress.value[RefreshPage.BENEFITS]?.countingPrograms())

        manager.reportCardOutcome("amex", RefreshDetail(RefreshStep.CARDS_FOUND, 3))
        assertNull("Chase has not reported its cards yet", manager.counts())
        manager.reportCardOutcome("chase", RefreshDetail(RefreshStep.CARDS_FOUND, 2))
        assertEquals(0 to 5, manager.counts())
        // Chase reports positions without a total; the banner shows any program's card, whichever it is showing.
        manager.reportCardOutcome("chase", RefreshDetail.cardOutcome("read", 1, null))
        assertEquals(1 to 5, manager.counts())
        manager.reportCardOutcome("amex", RefreshDetail.cardOutcome("read", 1, 3))
        manager.reportCardOutcome("amex", RefreshDetail.cardOutcome("read", 1, 3))
        assertEquals("A repeated outcome counts once", 2 to 5, manager.counts())
        manager.reportCardOutcome("amex", RefreshDetail(RefreshStep.READING_TRACKERS, 2, 3))
        assertEquals("A card still being read is not checked", 2 to 5, manager.counts())

        releases.getValue("chase").complete(Unit)
        runCurrent()
        assertEquals("Chase ended, so its unreported card counts as checked", 3 to 5, manager.counts())

        releases.getValue("amex").complete(Unit)
        page.join()
        assertNull("The banner goes when the page finishes", manager.refreshProgress.value[RefreshPage.BENEFITS])
    }

    @Test fun otherPagesKeepNoCardTally() = runTest {
        connected("chase")
        releases.getValue("amex").complete(Unit)
        val manager = manager()
        val page = manager.refreshPage(RefreshPage.PROGRAMS)
        runCurrent()
        manager.reportCardOutcome("chase", RefreshDetail.cardOutcome("read", 1, 2))
        assertNull(manager.refreshProgress.value[RefreshPage.PROGRAMS]?.cardCounts())
        page.join()
    }
}
