package com.bendourthe.milestone.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.CardDraft
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.Enrollment
import com.bendourthe.milestone.domain.ReminderRecord
import com.bendourthe.milestone.domain.assignBenefitKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RoomCardRepositoryTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var accounts: RoomAccountRepository
    private lateinit var cards: RoomCardRepository

    private val gold = CardKey("amex", "1008")
    private val platinum = CardKey("amex", "21005")
    private val periodEnd = LocalDate.of(2026, 12, 31)

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        accounts = RoomAccountRepository(db)
        cards = RoomCardRepository(db)
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        cards.applyCardList("amex", list(complete = true, "Gold Card" to "1008", "Platinum Card" to "21005"), 10)
        cards.applyCardBenefits(gold, benefits(gold, "Dining Credit", "Uber Cash"), 11)
        cards.recordReminder(ReminderRecord(gold, benefitKey(gold, "Dining Credit"), periodEnd, 12))
    }

    @After
    fun tearDown() = db.close()

    private fun list(complete: Boolean, vararg entries: Pair<String, String>) =
        CardList.from(entries.map { CardDraft(it.first, it.second) }, readComplete = complete)

    private fun benefits(card: CardKey, vararg titles: String) = assignBenefitKeys(
        card,
        titles.map { BenefitDraft(BenefitSection.CREDIT_EARNED, it, 1000, 500, 1500, "Jul - Dec", completed = false) },
    )

    private fun benefitKey(card: CardKey, title: String) = benefits(card, title).single().stableKey

    private suspend fun lastDigits() = cards.observeCards("amex").first().map { it.cardId }

    @Test
    fun cardListStoresCardsInPickerOrder() = runTest {
        val stored = cards.observeCards("amex").first()
        assertEquals(listOf("1008", "21005"), stored.map { it.lastDigits })
        assertEquals(listOf("Gold Card", "Platinum Card"), stored.map { it.name })
        assertEquals(listOf(10L, 10L), stored.map { it.cardListReadEpochMs })
        assertEquals(listOf(11L, null), stored.map { it.benefitsReadEpochMs })
    }

    @Test
    fun renamedCardKeepsItsBenefitsAndReminderRecords() = runTest {
        cards.applyCardList("amex", list(complete = true, "Gold Card® Rose" to "1008", "Platinum Card" to "21005"), 20)

        val renamed = cards.observeCards("amex").first().first()
        assertEquals("Gold Card Rose", renamed.name)
        assertEquals(11L, renamed.benefitsReadEpochMs)
        assertEquals(listOf("Dining Credit", "Uber Cash"), cards.observeBenefits(gold).first().map { it.title })
        assertTrue(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
    }

    @Test
    fun recognizedProductChangeRetiresOldProductDataButKeepsTheCardAndPreferences() = runTest {
        cards.setCardSegmentOverride(gold, com.bendourthe.milestone.domain.CardSegment.BUSINESS)
        val offers = db.offersDao()
        offers.upsertOffers(listOf(MerchantOfferEntity("amex", gold.cardId, "fixture-offer", "Fixture merchant", "Old product offer",
            null, "ELIGIBLE", "ADDED", null, null, null, null, null, null, "LISTED", true, 15, 15)))
        offers.upsertSnapshot(OfferSnapshotEntity("amex", gold.cardId, null, 1, 15, "COMPLETE"))
        offers.upsertPresence(listOf(OfferSourcePresenceEntity("amex", gold.cardId, "fixture-offer", "fixture-source", true)))
        offers.addHistory(OfferAdditionEntity("amex", gold.cardId, "fixture-offer", "", 15))
        cards.applyCardList("amex", list(complete = true, "Platinum Card" to "1008", "Platinum Card" to "21005"), 20)
        val changed = cards.observeCards("amex").first().first()
        assertEquals(gold, changed.key)
        assertEquals("Platinum Card", changed.name)
        assertNull("The new product has not had its benefits read yet", changed.benefitsReadEpochMs)
        assertTrue(cards.observeBenefits(gold).first().isEmpty())
        assertFalse(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        assertEquals("BUSINESS", db.cardDao().card("amex", gold.cardId)?.segmentOverride)
        assertEquals("NO_LONGER_LISTED", offers.offers("amex", gold.cardId).single().presence)
        assertFalse(offers.offers("amex", gold.cardId).single().sourceFresh)
        assertFalse(offers.presence("amex", gold.cardId).single().present)
        assertEquals("FAILED", offers.snapshot("amex", gold.cardId)?.status)
        assertEquals(1, offers.history("amex", gold.cardId).size)
        assertEquals(listOf("1008", "21005"), lastDigits())
    }

    @Test
    fun partialProductChangePreservesDataUntilACompleteInventoryConfirmsIt() = runTest {
        cards.applyCardList("amex", list(complete = false, "Platinum Card" to "1008"), 20)
        assertEquals("Gold Card", cards.observeCards("amex").first().first().name)
        assertEquals(2, cards.observeBenefits(gold).first().size)
        assertTrue(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        cards.applyCardList("amex", list(complete = true, "Platinum Card" to "1008", "Platinum Card" to "21005"), 30)
        assertEquals("Platinum Card", cards.observeCards("amex").first().first().name)
        assertTrue(cards.observeBenefits(gold).first().isEmpty())
    }

    @Test
    fun exactCardProductUpdateKeepsOtherCardsAndRejectsAnOlderRead() = runTest {
        cards.applyCardBenefits(platinum, benefits(platinum, "Keep other credit"), 15)
        cards.updateCardProduct(gold, "Platinum Card", 20)
        assertEquals(2, cards.observeCards("amex").first().size)
        assertEquals("Platinum Card", cards.observeCards("amex").first().first().name)
        assertTrue(cards.observeBenefits(gold).first().isEmpty())
        assertEquals(listOf("Keep other credit"), cards.observeBenefits(platinum).first().map { it.title })
        cards.applyCardBenefits(gold, benefits(gold, "New product credit"), 21)
        cards.updateCardProduct(gold, "Gold Card", 19)
        assertEquals("Platinum Card", cards.observeCards("amex").first().first().name)
        assertEquals(listOf("New product credit"), cards.observeBenefits(gold).first().map { it.title })
    }

    @Test
    fun connectedCardProductChangeWaitsForCompleteInventoryAndKeepsItsBinding() = runTest {
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        cards.addConnection(com.bendourthe.milestone.domain.Connection("chase", "chase", com.bendourthe.milestone.domain.CardSegment.PERSONAL, 0, 1))
        val hash = "a".repeat(64)
        fun inventory(name: String, complete: Boolean) = com.bendourthe.milestone.domain.ConnectionInventory("chase", "chase",
            listOf(com.bendourthe.milestone.domain.SourceCard(hash, name, "1001")), complete)
        cards.applyConnectionInventory(inventory("Sapphire Preferred", true), 10)
        val key = cards.observeCards("chase").first().single().key
        cards.applyCardBenefits(key, benefits(key, "Old product credit"), 11)
        cards.applyConnectionInventory(inventory("Sapphire Reserve", false), 20)
        assertEquals("Sapphire Preferred", cards.observeCards("chase").first().single().name)
        assertEquals(1, cards.observeBenefits(key).first().size)
        cards.applyConnectionInventory(inventory("Sapphire Reserve", true), 30)
        assertEquals(key, cards.cardKeyForBinding("chase", hash))
        assertEquals("Sapphire Reserve", cards.observeCards("chase").first().single().name)
        assertTrue(cards.observeBenefits(key).first().isEmpty())
    }

    @Test
    fun partialProductReadKeepsOldBenefitsUntilItsProductInventoryIsQualified() = runTest {
        assertPartialProductReadPreserved(null, backgroundScope)
    }

    @Test
    fun partialConnectionProductReadKeepsBenefitsUntilTheProductNameIsQualified() = runTest {
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        cards.addConnection(com.bendourthe.milestone.domain.Connection("chase", "chase", com.bendourthe.milestone.domain.CardSegment.PERSONAL, 0, 1))
        val hash = "a".repeat(64)
        fun inventory(name: String, complete: Boolean) = com.bendourthe.milestone.domain.ConnectionInventory("chase", "chase",
            listOf(com.bendourthe.milestone.domain.SourceCard(hash, name, "1001")), complete)
        cards.applyConnectionInventory(inventory("Sapphire Preferred", true), 10)
        val key = cards.observeCards("chase").first().single().key
        cards.applyCardBenefits(key, benefits(key, "Keep old product credit"), 11)
        val sessions = com.bendourthe.milestone.ui.FakeSessions(); sessions.markConnected("chase", 1)
        var readClock = 30L
        val manager = com.bendourthe.milestone.sync.SyncManager(accounts, sessions,
            com.bendourthe.milestone.data.catalog.StaticCatalogRepository(), source = { _, _, _, _ -> error("No session navigation") },
            scope = backgroundScope, host = { null }, cards = cards, clock = { readClock++ })
        val drafts = listOf(BenefitDraft(BenefitSection.LISTED, "New product credit", null, null, null, null, false))
        manager.applyBenefits("chase", com.bendourthe.milestone.sync.BenefitsRead(null, emptyMap(),
            inventories = listOf(inventory("Sapphire Reserve", false)), bindingBenefits = mapOf(hash to drafts)), refreshOffersAfterInventory = false)
        assertEquals("Sapphire Preferred", cards.observeCards("chase").first().single().name)
        assertEquals(listOf("Keep old product credit"), cards.observeBenefits(key).first().map { it.title })
        manager.applyBenefits("chase", com.bendourthe.milestone.sync.BenefitsRead(null, emptyMap(),
            inventories = listOf(inventory("Sapphire Reserve", true)), bindingBenefits = mapOf(hash to drafts)), refreshOffersAfterInventory = false)
        assertEquals("Sapphire Reserve", cards.observeCards("chase").first().single().name)
        assertEquals(listOf("New product credit"), cards.observeBenefits(key).first().map { it.title })
    }

    @Test
    fun selectedPartialProductReadAlsoKeepsOldBenefitsUntilQualified() = runTest {
        assertPartialProductReadPreserved(gold, backgroundScope)
    }

    private suspend fun assertPartialProductReadPreserved(target: CardKey?, scope: kotlinx.coroutines.CoroutineScope) {
        val sessions = com.bendourthe.milestone.ui.FakeSessions()
        sessions.markConnected("amex", 1)
        val manager = com.bendourthe.milestone.sync.SyncManager(accounts, sessions,
            com.bendourthe.milestone.data.catalog.StaticCatalogRepository(), source = { _, _, _, _ -> error("No session navigation") },
            scope = scope, host = { null }, cards = cards, clock = { 30L }, onCardProductRead = cards::updateCardProduct)
        val drafts = listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "New product credit", 0, 100, 100, null, false))
        manager.applyBenefits("amex", com.bendourthe.milestone.sync.BenefitsRead(
            list(complete = false, "Platinum Card" to "1008"), mapOf("1008" to drafts)), targetCard = target)
        assertEquals("Gold Card", cards.observeCards("amex").first().first().name)
        assertEquals(listOf("Dining Credit", "Uber Cash"), cards.observeBenefits(gold).first().map { it.title })
        assertTrue(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        manager.applyBenefits("amex", com.bendourthe.milestone.sync.BenefitsRead(
            list(complete = true, "Platinum Card" to "1008", "Platinum Card" to "21005"), mapOf("1008" to drafts)), targetCard = target)
        assertEquals("Platinum Card", cards.observeCards("amex").first().first().name)
        assertEquals(listOf("New product credit"), cards.observeBenefits(gold).first().map { it.title })
        assertFalse(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
    }

    @Test
    fun unrecognizedNameChangeDoesNotGuessThatOldProductDataShouldBeDeleted() = runTest {
        cards.applyCardList("amex", list(complete = true, "Unrecognized issuer label" to "1008", "Platinum Card" to "21005"), 20)
        assertEquals(2, cards.observeBenefits(gold).first().size)
        assertTrue(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
    }

    @Test
    fun completeListRemovesMissingCardWithBenefitsAndReminderRecords() = runTest {
        cards.applyCardList("amex", list(complete = true, "Platinum Card" to "21005"), 20)

        assertEquals(listOf("21005"), lastDigits())
        assertEquals(emptyList<Any>(), cards.observeBenefits(gold).first())
        assertFalse(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
    }

    @Test
    fun incompleteEmptyOrDuplicateListsRemoveNothing() = runTest {
        cards.applyCardList("amex", list(complete = false, "Platinum Card" to "21005"), 20)
        cards.applyCardList("amex", list(complete = true), 21)
        cards.applyCardList("amex", list(complete = true, "Platinum Card" to "21005", "Gold A" to "7777", "Gold B" to "7777"), 22)
        cards.applyCardList("amex", list(complete = true, "Platinum Card" to "21005", "Bad" to "12"), 23)

        assertEquals(listOf("1008", "21005"), lastDigits().sorted())
        assertEquals(2, cards.observeBenefits(gold).first().size)
    }

    @Test
    fun removingTheAccountCascadesToCardsBenefitsAndReminderRecords() = runTest {
        accounts.removeAccount("amex")

        assertEquals(emptyList<String>(), lastDigits())
        assertEquals(emptyList<Any>(), cards.observeBenefits(gold).first())
        assertFalse(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        assertEquals(emptyMap<Any, Any>(), cards.allCardsWithBenefits())
    }

    @Test
    fun deleteProgramCardsKeepsTheAccount() = runTest {
        cards.deleteProgramCards("amex")

        assertEquals(emptyList<String>(), lastDigits())
        assertFalse(cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        assertEquals(listOf("amex"), accounts.observeAccounts().first().map { it.programId })
    }

    @Test
    fun cardBenefitsReplaceOnlyThatCard() = runTest {
        cards.applyCardBenefits(platinum, benefits(platinum, "Airline Fee Credit"), 30)
        cards.applyCardBenefits(gold, benefits(gold, "Resy Credit"), 31)

        assertEquals(listOf("Resy Credit"), cards.observeBenefits(gold).first().map { it.title })
        assertEquals(listOf("Airline Fee Credit"), cards.observeBenefits(platinum).first().map { it.title })
        assertTrue("records are keyed by card, not by the replaced rows", cards.reminderSent(benefitKey(gold, "Dining Credit"), periodEnd))
        assertEquals(listOf(31L, 30L), cards.observeCards("amex").first().map { it.benefitsReadEpochMs })
    }

    @Test
    fun benefitsAreOrderedBySectionThenPage() = runTest {
        val drafts = listOf(
            BenefitDraft(BenefitSection.COMPLETED, "Done", null, null, null, null, completed = true),
            BenefitDraft(BenefitSection.OTHER, "Misc", null, null, null, null, completed = false),
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Credit B", 0, 100, 100, "Nov", completed = false),
            BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge", 100, 900, 1000, null, completed = false),
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Credit A", 0, 100, 100, "Nov", completed = false),
            BenefitDraft(
                BenefitSection.LISTED, "Purchase Protection", null, null, null, null, completed = false,
                description = "Covers eligible purchases", enrollment = Enrollment.ENROLLED, issuerKey = "purchase-protection",
            ),
        )
        cards.applyCardBenefits(gold, assignBenefitKeys(gold, drafts.reversed()), 40)

        val stored = cards.observeBenefits(gold).first()
        assertEquals(listOf("Lounge", "Credit A", "Credit B", "Done", "Misc", "Purchase Protection"), stored.map { it.title })
        assertEquals("Covers eligible purchases" to Enrollment.ENROLLED, stored.last().let { it.description to it.enrollment })
    }

    @Test
    fun anUnreadyRewardsViewAllReadPreservesStoredCreditProgress() = runTest {
        cards.applyCardBenefits(gold, benefits(gold, "Dining Credit", "Uber Cash") + listed(gold, "lounge"), 20)
        val before = cards.observeBenefits(gold).first().filter { it.section != BenefitSection.LISTED }
        val reads = com.bendourthe.milestone.sync.extract.BenefitsCardReads()
        val ready = com.bendourthe.milestone.sync.extract.PageDiagnostics("rewards", 0, 0, 20_000,
            false, false, true, true, "timeout")
        reads.onBenefits(com.bendourthe.milestone.sync.extract.BridgeMessage.Benefits(gold.cardId,
            "rewards", emptyList(), ready, "viewAll"))
        val benefit = BenefitDraft(BenefitSection.LISTED, "Protection", null, null, null, null,
            completed = false, issuerKey = "protection")
        reads.onBenefits(com.bendourthe.milestone.sync.extract.BridgeMessage.Benefits(gold.cardId,
            "viewAll", listOf(benefit), ready.copy(kind = "viewAll", listed = 1, bottom = true, reason = "stable")))
        cards.applyCardBenefits(gold, assignBenefitKeys(gold, reads.benefits.getValue(gold.cardId)), 21,
            reads.sectionsRead.getValue(gold.cardId))
        val after = cards.observeBenefits(gold).first()
        assertEquals(before, after.filter { it.section != BenefitSection.LISTED })
        assertEquals(listOf("Protection"), after.filter { it.section == BenefitSection.LISTED }.map { it.title })
    }

    private val trackerSections = setOf(BenefitSection.SPEND_PROGRESS, BenefitSection.CREDIT_EARNED, BenefitSection.COMPLETED, BenefitSection.OTHER)

    private fun listed(card: CardKey, vararg keys: String) = assignBenefitKeys(
        card,
        keys.map { BenefitDraft(BenefitSection.LISTED, it.replaceFirstChar(Char::uppercase), null, null, null, null, completed = false, issuerKey = it) },
    )

    private suspend fun stored(card: CardKey) = cards.observeBenefits(card).first().map { it.section to it.title }

    @Test
    fun aTrackersOnlyReadKeepsTheStoredList() = runTest {
        cards.applyCardBenefits(gold, benefits(gold, "Dining Credit") + listed(gold, "lounge"), 20)
        cards.applyCardBenefits(gold, benefits(gold, "Hotel Credit") + listed(gold, "ignored"), 21, trackerSections)

        assertEquals(listOf(BenefitSection.CREDIT_EARNED to "Hotel Credit", BenefitSection.LISTED to "Lounge"), stored(gold))
        assertEquals(21L, cards.observeCards("amex").first().single { it.key == gold }.benefitsReadEpochMs)
    }

    @Test
    fun aListOnlyReadKeepsTheStoredTrackers() = runTest {
        cards.applyCardBenefits(gold, benefits(gold, "Dining Credit") + listed(gold, "lounge"), 20)
        cards.applyCardBenefits(gold, listed(gold, "protection", "insurance"), 21, setOf(BenefitSection.LISTED))

        assertEquals(
            listOf(BenefitSection.CREDIT_EARNED to "Dining Credit", BenefitSection.LISTED to "Protection", BenefitSection.LISTED to "Insurance"),
            stored(gold),
        )
    }

    @Test
    fun aReadNamingNoSectionsChangesNothing() = runTest {
        cards.applyCardBenefits(gold, emptyList(), 22, emptySet())

        assertEquals(listOf("Dining Credit", "Uber Cash"), stored(gold).map { it.second })
        assertEquals(11L, cards.observeCards("amex").first().single { it.key == gold }.benefitsReadEpochMs)
    }

    @Test
    fun benefitsForAnUnknownCardOrAccountAreIgnored() = runTest {
        val unknown = CardKey("amex", "4444")
        cards.applyCardBenefits(unknown, benefits(unknown, "Ghost"), 50)
        cards.applyCardList("chase", list(complete = true, "Sapphire" to "9999"), 51)

        assertEquals(emptyList<Any>(), cards.observeBenefits(unknown).first())
        assertEquals(emptyList<Any>(), cards.observeCards("chase").first())
    }

    @Test
    fun reminderRecordsAreOncePerPeriodAndPrunedAfterTheirPeriod() = runTest {
        val key = benefitKey(gold, "Dining Credit")
        assertFalse(cards.recordReminder(ReminderRecord(gold, key, periodEnd, 60)))
        assertTrue(cards.recordReminder(ReminderRecord(gold, key, periodEnd.plusMonths(6), 61)))

        cards.pruneReminders(periodEnd.plusDays(1))

        assertFalse(cards.reminderSent(key, periodEnd))
        assertTrue(cards.reminderSent(key, periodEnd.plusMonths(6)))
    }

    @Test
    fun aTermsReadReplacesTheCardsWholeSetAndLeavesOtherCardsAlone() = runTest {
        cards.applyTerms(gold, mapOf("dining" to "Old dining terms", "retired" to "Terms of a retired benefit"), 20)
        cards.applyTerms(platinum, mapOf("hotel" to "Platinum hotel terms"), 20)
        cards.applyTerms(gold, mapOf("dining" to "New dining terms"), 30)
        assertEquals(listOf("dining" to "New dining terms"), cards.observeTerms(gold).first().map { it.termsKey to it.terms })
        assertEquals(30L, cards.termsReadAt(gold))
        assertEquals(listOf("hotel"), cards.observeTerms(platinum).first().map { it.termsKey })
        // An empty read stores nothing and keeps the set.
        cards.applyTerms(gold, emptyMap(), 40)
        assertEquals(30L, cards.termsReadAt(gold))
    }
}
