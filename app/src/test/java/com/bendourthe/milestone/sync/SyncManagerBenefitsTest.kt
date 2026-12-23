package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.CardDraft
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FakeCatalog
import com.bendourthe.milestone.domain.ReminderRecord
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The separate benefits read after an Amex balance (plan Phase 3, ADR-0008), with fake sources. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SyncManagerBenefitsTest {
    private val spec = ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login"))
    private val amex = testProgram("amex", capability = SyncCapability.Automatic(spec)).copy(benefits = StaticCatalogRepository.AMEX_BENEFITS)
    private val plain = testProgram("hotel", capability = SyncCapability.Automatic(spec))
    private val catalog = FakeCatalog(listOf(amex, plain))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val cards = FakeCards()
    private val gold = CardKey("amex", "71008")
    private val hotel = CardKey("amex", "42005")

    private val events = mutableListOf<String>()
    private var concurrentReads = 0
    private var maxConcurrentReads = 0
    private var benefits: suspend (String) -> BenefitsRead = { read(complete = true, "71008", "42005") }
    private val budgets = mutableListOf<Long>()

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("unused by the fake sources")
    }

    private fun TestScope.manager(scheduledBefore: suspend (Long) -> Long = { it }) = SyncManager(
        accounts = accounts,
        sessions = sessions,
        catalog = catalog,
        source = { program, _, _, _ ->
            events += "balance:${program.programId}"
            SyncResult.Success(5_000)
        },
        scope = backgroundScope,
        host = { Host },
        clock = { 1_000L + testScheduler.currentTime },
        scheduledBefore = scheduledBefore,
        benefitsSource = { program, _, budgetMs ->
            budgets += budgetMs
            // The balance must already be saved when the benefits read starts.
            val saved = accounts.accounts.value.filter { it.programId == program.programId }.map { it.balance }
            events += "benefits:${program.programId}:balance=${saved.joinToString()}"
            concurrentReads++
            maxConcurrentReads = maxOf(maxConcurrentReads, concurrentReads)
            try {
                benefits(program.programId)
            } finally {
                concurrentReads--
            }
        },
        cards = cards,
        onCardBenefitsStored = { _, _, _, sections -> storedSections += sections },
    )

    private val storedSections = mutableListOf<Set<BenefitSection>>()

    private fun read(complete: Boolean, vararg digits: String, failed: Set<String> = emptySet(), stop: BenefitsStop? = null) = BenefitsRead(
        cards = CardList.from(digits.map { CardDraft("Card $it", it) }, complete),
        benefits = digits.filter { it !in failed }.associateWith { listOf(credit("Credit $it")) },
        failed = failed,
        stop = stop,
    )

    private fun credit(title: String) = BenefitDraft(BenefitSection.CREDIT_EARNED, title, 0, 5_000, 5_000, "Oct - Dec", completed = false)

    private suspend fun connected(id: String) {
        accounts.addAccount(id, AccountStatus.CONNECTED, 1)
        sessions.markConnected(id, 1)
    }

    private suspend fun titles(key: CardKey) = cards.observeBenefits(key).first().map { it.title }

    @Test
    fun aScheduledRunStaysActiveUntilItsBenefitsReadEnds() = runTest {
        connected("amex")
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        benefits = { release.await(); read(complete = true, "71008", "42005") }
        val run = manager().refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        // The balance is saved and the Benefits read is under way: the run keeps its window until the read ends.
        assertEquals(listOf("balance:amex", "benefits:amex:balance=5000"), events)
        assertTrue(run.isActive)
        release.complete(Unit)
        run.join()
        assertEquals(listOf("Credit 71008"), titles(gold))
    }

    @Test
    fun benefitsReadRunsAfterTheSavedBalanceAndStoresEveryCard() = runTest {
        connected("amex")
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        assertEquals(listOf("balance:amex", "benefits:amex:balance=5000"), events)
        assertEquals(listOf("71008", "42005"), cards.observeCards("amex").first().map { it.lastDigits })
        assertEquals(listOf("Credit 71008"), titles(gold))
        assertEquals(listOf("Credit 42005"), titles(hotel))
    }

    @Test
    fun keepAliveAndProgramsWithoutABenefitsPageNeverReadBenefits() = runTest {
        connected("amex")
        connected("hotel")
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        advanceUntilIdle()

        assertEquals(setOf("balance:amex", "balance:hotel"), events.toSet())
        assertTrue(cards.cards.value.isEmpty())
    }

    @Test
    fun connectAndTheVisibleSignInAlsoStartABenefitsRead() = runTest {
        val manager = manager()
        manager.connect("amex")
        // The read runs on the manager's background scope, which advanceUntilIdle does not wait for.
        runCurrent()
        assertTrue("events: $events", events.any { it.startsWith("benefits:amex") })

        events.clear()
        manager.applyInteractive("amex", SyncResult.Success(6_000))
        runCurrent()
        assertEquals(listOf("benefits:amex:balance=6000"), events)
    }

    @Test
    fun anotherProgramsRefreshFinishesWhileAnEightMinuteBenefitsReadRuns() = runTest {
        connected("amex")
        connected("hotel")
        benefits = { delay(480_000); read(complete = true, "71008") }
        val manager = manager()
        manager.refresh("amex", RefreshReason.MANUAL).join()
        runCurrent()
        assertEquals(1, concurrentReads)
        events.clear()
        // The Benefits read holds the long-read lane, not a session-read slot (DF-40).
        manager.refresh("hotel", RefreshReason.MANUAL).join()
        assertEquals(listOf("balance:hotel"), events)
        assertEquals(1, concurrentReads)
        assertTrue(testScheduler.currentTime < 1_000)
    }

    @Test
    fun twoBenefitsReadsForOneProgramNeverRunAtOnce() = runTest {
        connected("amex")
        benefits = { delay(10_000); read(complete = true, "71008") }
        val manager = manager()
        manager.refresh("amex", RefreshReason.MANUAL).join()
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, concurrentReads)
        // A second saved balance while the first read still runs does not start another read.
        manager.refresh("amex", RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        assertEquals(1, maxConcurrentReads)
        assertEquals(1, events.count { it.startsWith("benefits:") })
    }

    @Test
    fun aBenefitsReadCancelledByLeavingTheScreenStartsAgainOnReturn() = runTest {
        connected("amex")
        var calls = 0
        benefits = { if (++calls == 1) delay(60_000); read(complete = true, "71008") }
        // Nothing is due when MileStone returns, so only the interrupted benefits read may run.
        val manager = manager(scheduledBefore = { 0L })
        manager.refresh("amex", RefreshReason.MANUAL).join()
        runCurrent()
        assertEquals(1, concurrentReads)

        manager.cancelHeadless()
        runCurrent()
        assertTrue(cards.cards.value.isEmpty())

        manager.refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()
        assertEquals(1, events.count { it.startsWith("balance:") })
        assertEquals(2, events.count { it.startsWith("benefits:") })
        assertEquals(listOf("71008"), cards.observeCards("amex").first().map { it.lastDigits })

        // A completed read leaves nothing to resume.
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()
        assertEquals(2, events.count { it.startsWith("benefits:") })
    }

    @Test
    fun aReadPastItsBudgetWritesNothingAndKeepsStoredBenefits() = runTest {
        connected("amex")
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Gold", "71008")), true), 1)
        cards.applyCardBenefits(gold, com.bendourthe.milestone.domain.assignBenefitKeys(gold, listOf(credit("Old"))), 1)
        benefits = { delay(SyncManager.benefitsBudgetMs(1) * 2); read(complete = true, "42005") }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        assertEquals(listOf("71008"), cards.observeCards("amex").first().map { it.lastDigits })
        assertEquals(listOf("Old"), titles(gold))
    }

    @Test
    fun theReadBudgetIsSizedFromTheStoredCardCount() = runTest {
        connected("amex")
        val digits = listOf("71008", "42005", "33006", "61009", "52004")
        cards.applyCardList("amex", CardList.from(digits.map { CardDraft("Card $it", it) }, true), 1)
        benefits = { read(complete = true, *digits.toTypedArray()) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        // Five stored cards get five cards' budget, longer than the old fixed 120 s; the manager's timeout uses the same value.
        assertEquals(listOf(SyncManager.benefitsBudgetMs(5)), budgets)
        assertTrue(budgets.single() > 120_000L)
        assertEquals(listOf("Credit 71008"), titles(gold))
    }

    @Test
    fun aProgramWithNoStoredCardsGetsTheOneCardBudget() = runTest {
        connected("amex")
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        assertEquals(SyncManager.benefitsBudgetMs(1), budgets.first())
        assertEquals(com.bendourthe.milestone.sync.extract.BenefitsReadBudget.MIN_TOTAL_MS, budgets.first())
    }

    @Test
    fun aSignedOutBenefitsPageKeepsStoredBenefits() = runTest {
        connected("amex")
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Gold", "71008")), true), 1)
        cards.applyCardBenefits(gold, com.bendourthe.milestone.domain.assignBenefitKeys(gold, listOf(credit("Old"))), 1)
        benefits = { BenefitsRead(null, emptyMap(), stop = BenefitsStop.SIGNED_OUT) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        advanceUntilIdle()

        assertEquals(listOf("Old"), titles(gold))
    }

    @Test
    fun cancellingTheProgramCancelsItsBenefitsReadAndWritesNothing() = runTest {
        connected("amex")
        benefits = { delay(30_000); read(complete = true, "71008") }
        val manager = manager()
        // A scheduled run now waits for its Benefits read (ADR-0013); a manual refresh returns after the balance.
        manager.refresh("amex", RefreshReason.MANUAL).join()
        runCurrent()
        assertEquals(1, concurrentReads)
        manager.stop("amex")
        advanceUntilIdle()

        assertTrue(cards.cards.value.isEmpty())
        assertEquals(0, concurrentReads)
    }

    @Test
    fun aCardMissingFromALaterCompleteListIsRemovedWithItsBenefitsAndRecords() = runTest {
        connected("amex")
        val manager = manager()
        manager.applyBenefits("amex", read(complete = true, "71008", "42005"))
        cards.recordReminder(ReminderRecord(hotel, "k", LocalDate.of(2026, 12, 31), 1))

        manager.applyBenefits("amex", read(complete = true, "71008"))

        assertEquals(listOf("71008"), cards.observeCards("amex").first().map { it.lastDigits })
        assertTrue(titles(hotel).isEmpty())
        assertFalse(cards.reminderSent("k", LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun aFirstReadKeepsACutPagesTrackersUntilAFullReadReplacesThem() = runTest {
        connected("amex")
        val manager = manager()
        val list = BenefitDraft(BenefitSection.LISTED, "Lounge", null, null, null, null, completed = false, issuerKey = "lounge")
        fun cut(title: String) = read(complete = true, "71008").copy(benefits = mapOf("71008" to listOf(list)),
            sections = mapOf("71008" to BenefitsRead.LIST_SECTIONS), partialTrackers = mapOf("71008" to listOf(credit(title))))

        manager.applyBenefits("amex", cut("First"))
        assertEquals(setOf("First", "Lounge"), titles(gold).toSet())
        assertEquals("the tracker sections stay marked unread", listOf(BenefitsRead.LIST_SECTIONS), storedSections)

        manager.applyBenefits("amex", cut("Second"))
        assertEquals("stored trackers are never replaced by a cut page", setOf("First", "Lounge"), titles(gold).toSet())

        manager.applyBenefits("amex", read(complete = true, "71008"))
        assertEquals(listOf("Credit 71008"), titles(gold))
    }

    @Test
    fun aFirstReadThatCoveredNothingStillKeepsItsTrackers() = runTest {
        connected("amex")
        manager().applyBenefits("amex", read(complete = true, "71008").copy(benefits = mapOf("71008" to emptyList()),
            sections = mapOf("71008" to emptySet()), partialTrackers = mapOf("71008" to listOf(credit("First")))))
        assertEquals(listOf("First"), titles(gold))
        assertEquals("the read is recorded as covering no section", listOf(emptySet<BenefitSection>()), storedSections)
    }

    @Test
    fun incompleteEmptyAndDuplicateListsRemoveNothing() = runTest {
        connected("amex")
        val manager = manager()
        manager.applyBenefits("amex", read(complete = true, "71008", "42005"))

        manager.applyBenefits("amex", read(complete = false, "71008"))
        manager.applyBenefits("amex", read(complete = true))
        manager.applyBenefits("amex", read(complete = true, "71008", "71008"))
        manager.applyBenefits("amex", BenefitsRead(null, emptyMap(), stop = BenefitsStop.BUDGET))

        assertEquals(listOf("71008", "42005"), cards.observeCards("amex").first().map { it.cardId }.sortedDescending())
    }

    @Test
    fun aFailedCardKeepsItsDataWhileOthersUpdate() = runTest {
        connected("amex")
        val manager = manager()
        manager.applyBenefits("amex", read(complete = true, "71008", "42005"))
        val before = cards.observeCards("amex").first().single { it.lastDigits == "42005" }.benefitsReadEpochMs

        advanceTimeBy(60_000)
        manager.applyBenefits(
            "amex",
            BenefitsRead(
                cards = CardList.from(listOf(CardDraft("Gold", "71008"), CardDraft("Hotel", "42005")), true),
                benefits = mapOf("71008" to listOf(credit("New gold credit"))),
                failed = setOf("42005"),
            ),
        )

        assertEquals(listOf("New gold credit"), titles(gold))
        assertEquals(listOf("Credit 42005"), titles(hotel))
        assertEquals(before, cards.observeCards("amex").first().single { it.lastDigits == "42005" }.benefitsReadEpochMs)
    }

    @Test
    fun aReadThatCoveredOnlyTrackersKeepsTheStoredList() = runTest {
        connected("amex")
        val manager = manager()
        val listedDraft = BenefitDraft(BenefitSection.LISTED, "Lounge Access", null, null, null, null, completed = false, issuerKey = "lounge-access")
        manager.applyBenefits(
            "amex",
            read(complete = true, "71008").let { it.copy(benefits = mapOf("71008" to listOf(credit("Old credit"), listedDraft))) },
        )

        manager.applyBenefits(
            "amex",
            read(complete = true, "71008").copy(sections = mapOf("71008" to BenefitsRead.TRACKER_SECTIONS)),
        )

        assertEquals(setOf("Credit 71008", "Lounge Access"), titles(gold).toSet())
    }

    @Test
    fun aFinishedTrackerReadWithoutTheListIsNamedFromTheSavedList() = runTest {
        connected("amex")
        val manager = manager()
        val listedDraft = BenefitDraft(BenefitSection.LISTED, "Earn a Free Night Reward", null, null, null, null, completed = false, issuerKey = "free-night")
        manager.applyBenefits("amex", read(complete = true, "71008").let { it.copy(benefits = mapOf("71008" to listOf(listedDraft))) })

        // A Rewards-page read: trackers only, the finished one still titled "Congratulations!".
        val finished = BenefitDraft(BenefitSection.SPEND_PROGRESS, "Congratulations!", null, null, null, null, completed = true,
            description = "You've earned a Free Night Reward. Log in to get your reward code.")
        manager.applyBenefits(
            "amex",
            read(complete = true, "71008").copy(benefits = mapOf("71008" to listOf(finished)), sections = mapOf("71008" to BenefitsRead.TRACKER_SECTIONS)),
        )

        val stored = cards.observeBenefits(gold).first()
        assertEquals(listOf("Earn a Free Night Reward", "Earn a Free Night Reward"), stored.map { it.title }.sorted())
        assertEquals(1, stored.count { it.section == BenefitSection.SPEND_PROGRESS && it.completed })
    }

    @Test
    fun applyingAReadFillsEachCreditsPeriodEndFromItsLabel() = runTest {
        connected("amex")
        manager().applyBenefits("amex", read(complete = true, "71008"))
        val stored = cards.observeBenefits(gold).first().single()
        assertEquals(com.bendourthe.milestone.domain.PeriodLength.QUARTERLY, stored.periodLength)
        assertEquals(12, stored.periodEnd?.monthValue)
        assertEquals(31, stored.periodEnd?.dayOfMonth)
    }

    @Test
    fun aReadThatFinishesAfterSignOutStoresNothing() = runTest {
        connected("amex")
        sessions.clear("amex")
        manager().applyBenefits("amex", read(complete = true, "71008"))
        assertTrue(cards.cards.value.isEmpty())
    }

    @Test
    fun clearCardsAtSignOutDeletesCardsButKeepsTheAccount() = runTest {
        connected("amex")
        val manager = manager()
        manager.applyBenefits("amex", read(complete = true, "71008"))
        manager.clearCards("amex")

        assertTrue(cards.cards.value.isEmpty())
        assertEquals(listOf("amex"), accounts.accounts.value.map { it.programId })
    }

    @Test
    fun aScheduledRunReturnsOnlyAfterItsBenefitsReadHasStoredTheCards() = runTest {
        connected("amex")
        benefits = { delay(30_000); read(complete = true, "71008") }
        // The keep-alive service releases its WebView when this job ends, so Benefits must be finished by then.
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(0, concurrentReads)
        assertEquals(listOf("71008"), cards.observeCards("amex").first().map { it.lastDigits })
    }

}
