package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The terms tier as SyncManager drives it (v0.10.0 Phase 5): which cards want terms, and what is stored. */
@RunWith(RobolectricTestRunner::class)
class SyncManagerTermsTest {
    private val amex = requireNotNull(StaticCatalogRepository().program("amex"))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val cards = FakeCards()
    private val day = 24 * 60 * 60 * 1000L
    private var wanted: Set<String>? = null
    private var cardWanted: Boolean? = null
    private var nextRead = BenefitsRead(null, emptyMap())

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("Source stub owns no browser")
    }

    private val source = object : BenefitsSource {
        override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long) = error("The terms-aware read is expected")
        override suspend fun read(program: Program, host: WebViewHost, budgetMs: Long, termsWanted: Set<String>): BenefitsRead {
            wanted = termsWanted
            return nextRead
        }
        override suspend fun readCard(program: Program, host: WebViewHost, budgetMs: Long, card: CardKey, bindings: Set<String>,
                                      wantTerms: Boolean): BenefitsRead {
            cardWanted = wantTerms
            return nextRead
        }
    }

    private fun TestScope.manager() = SyncManager(accounts, sessions, FakeCatalog(listOf(amex)),
        source = { _, _, _, _ -> SyncResult.Success(10) }, scope = backgroundScope, host = { Host },
        clock = { 100 * day + testScheduler.currentTime }, elapsed = { testScheduler.currentTime },
        benefitsSource = source, cards = cards)

    private suspend fun seed() {
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        sessions.markConnected("amex", 1)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "11111"), CardDraft("Gold Card", "22222"),
            CardDraft("Green Card", "33333")), true), 1)
        cards.applyTerms(CardKey("amex", "22222"), mapOf("hotel" to "Old terms"), 60 * day)
        cards.applyTerms(CardKey("amex", "33333"), mapOf("lounge" to "Recent terms"), 99 * day)
    }

    @Test fun aReadAsksTermsForCardsWithNoneOrOldOnes() = runTest {
        seed()
        manager().refreshPage(RefreshPage.BENEFITS).join()
        assertEquals("No terms, and terms read 40 days ago; not those read yesterday", setOf("11111", "22222"), wanted)
    }

    @Test fun readTermsAreStoredAndAReadWithoutTermsKeepsThem() = runTest {
        seed()
        nextRead = BenefitsRead(null, emptyMap(), terms = mapOf("11111" to mapOf("airline fee" to "Fresh terms"), "99999" to mapOf("x" to "Unknown card")))
        val manager = manager()
        manager.refreshPage(RefreshPage.BENEFITS).join()
        val platinum = cards.observeTerms(CardKey("amex", "11111")).first()
        assertEquals(listOf("airline fee" to "Fresh terms"), platinum.map { it.termsKey to it.terms })
        assertTrue("An unknown card stores nothing", cards.observeTerms(CardKey("amex", "99999")).first().isEmpty())

        nextRead = BenefitsRead(null, emptyMap())
        manager.refreshPage(RefreshPage.BENEFITS).join()
        assertEquals("A read that skipped terms keeps them", listOf("Fresh terms"), cards.observeTerms(CardKey("amex", "11111")).first().map { it.terms })
        assertEquals(listOf("Recent terms"), cards.observeTerms(CardKey("amex", "33333")).first().map { it.terms })
    }

    @Test fun aSingleCardRefreshAsksTermsOnlyWhileTheCardHasNone() = runTest {
        seed()
        val manager = manager()
        manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("amex", CardKey("amex", "11111"))).join()
        assertEquals(true, cardWanted)
        manager.refreshPage(RefreshPage.BENEFITS, RefreshTarget("amex", CardKey("amex", "33333"))).join()
        assertEquals(false, cardWanted)
    }
}
