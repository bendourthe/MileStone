package com.bendourthe.milestone.ui.purchase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.CardLibraryLoad
import com.bendourthe.milestone.data.catalog.CardLibraryLoader
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.CardDraft
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.EstimateStatus
import com.bendourthe.milestone.domain.MissingInput
import com.bendourthe.milestone.domain.NotCheckedOffersRepository
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.PurchaseChannel
import com.bendourthe.milestone.testing.MainDispatcherRule
import com.bendourthe.milestone.testing.closeAndJoin
import java.io.File
import java.math.BigDecimal
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Purchase screen's state over real Room repositories and the bundled library; nothing reaches an issuer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class PurchaseViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()
    private lateinit var db: MileStoneDatabase
    private lateinit var model: PurchaseViewModel
    private lateinit var wallet: RoomManualWalletRepository
    private val library = (CardLibraryLoader.parse(File("src/main/assets/card-products.json").readText()) as CardLibraryLoad.Loaded).library
    private val now = 1_800_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        wallet = RoomManualWalletRepository(db)
        model = PurchaseViewModel({ library }, RoomAccountRepository(db), RoomCardRepository(db), wallet, NotCheckedOffersRepository,
            clock = { now }, zone = ZoneOffset.UTC, worker = Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        if (::model.isInitialized) model.closeAndJoin()
        if (::db.isInitialized) db.close()
    }

    private suspend fun awaitState(predicate: (PurchaseUiState) -> Boolean): PurchaseUiState =
        withTimeout(5_000) { model.state.first(predicate) }

    @Test
    fun invalidAmountsShowAnErrorAndNoComparison(): Unit = runBlocking {
        wallet.create("Gold", "us.amex.gold-card", null, 1)
        // "12,50" must never become 1250, nor "0,015" become 15: commas only as thousands grouping.
        for (text in listOf("12,50", "0,015", "1,5", ",100", "1,2345")) assertNull(text, PurchaseViewModel.parseDecimal(text))
        assertEquals(BigDecimal("1250.50"), PurchaseViewModel.parseDecimal("1,250.50"))
        assertEquals(BigDecimal("1000000"), PurchaseViewModel.parseDecimal("1,000,000"))
        assertNull(PurchaseViewModel.parseDecimal("1".repeat(33)))
        for (text in listOf("0", "-5", "1e3", "12.1234567", "1000000000.01", "abc", "12,50")) {
            model.setAmount(text)
            val state = awaitState { it.input.amount == text && !it.loading }
            assertTrue(text, PurchaseField.AMOUNT in state.errors)
            assertNull(text, state.comparison)
        }
        model.setAmount("1,250.50")
        assertEquals(BigDecimal("1250.50"), PurchaseViewModel.parseAmount("1,250.50"))
        assertTrue(awaitState { it.input.amount == "1,250.50" }.errors.isEmpty())
    }

    @Test
    fun manualCardsAreComparedAndPointsNeedAValue(): Unit = runBlocking {
        wallet.create("Gold", "us.amex.gold-card", null, 1)
        wallet.create("Double", "us.capitalone.quicksilver-rewards-credit-card".takeIf { library.product(it) != null }
            ?: library.products.first { it.institutionId == "us.capitalone" && it.coverage.name == "REVIEWED" }.id, null, 2)
        model.setCategory("dining")
        model.setChannel(PurchaseChannel.IN_PERSON)
        model.setAmount("100")
        val state = awaitState { it.comparison != null && it.cards.size == 2 }
        val gold = state.comparison!!.estimates.single { it.label == "Gold" }
        assertEquals(EstimateStatus.INCOMPLETE, gold.status)
        assertTrue(MissingInput.UNIT_VALUE in gold.missing)

        // The saved value reaches the state through Room's invalidation, which can run before the saving coroutine
        // resumes to report its result, so the result is awaited on its own instead of read when the state changes.
        val message = CompletableDeferred<String?>()
        model.setUnitValue(gold.ref, "0.015") { message.complete(it) }
        assertNull(withTimeout(5_000) { message.await() })
        val valued = awaitState { s -> s.comparison?.estimates?.single { it.label == "Gold" }?.status != EstimateStatus.INCOMPLETE }
        // Gold: dining 4 points x $100 x 0.015 = $6.00 from the reviewed library rule. Its $50,000 yearly cap has no
        // entered usage, so the $6.00 is possible but not confirmed, and the screen asks for cap usage.
        val valuedGold = valued.comparison!!.estimates.single { it.label == "Gold" }
        assertEquals(EstimateStatus.CONDITIONAL, valuedGold.status)
        assertEquals(BigDecimal("6.00"), valuedGold.possibleValue)
        assertTrue(MissingInput.CAP_USAGE in valuedGold.missing)
        var bad: String? = null
        model.setUnitValue(gold.ref, "5000") { bad = it }
        assertTrue(bad!!.startsWith("Enter a value"))
    }

    @Test
    fun excludedCardsLeaveTheComparisonButStayListed(): Unit = runBlocking {
        wallet.create("Gold", "us.amex.gold-card", null, 1)
        model.setAmount("10")
        val first = awaitState { it.comparison?.estimates?.size == 1 }
        model.setIncluded(first.cards.single().ref, false)
        val after = awaitState { it.comparison?.estimates?.isEmpty() == true }
        assertEquals(false, after.cards.single().included)
    }

    @Test
    fun aConnectedCardUsesItsLibraryTemplateOnlyThroughLegacyRecognition(): Unit = runBlocking {
        RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
        val cards = RoomCardRepository(db)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("American Express Gold Card", "1001"), CardDraft("Mystery Card", "1002")), true), 10)
        model.setAmount("50")
        val state = awaitState { it.cards.size == 2 && it.comparison != null }
        val gold = state.cards.single { it.label.startsWith("American Express Gold Card") }
        assertEquals("American Express", gold.detail)
        val mystery = state.comparison!!.estimates.single { it.label.startsWith("Mystery") }
        assertTrue(MissingInput.CARD_RULES in mystery.missing)
        assertTrue(state.cards.any { it.ref is OwnedCardRef.Connected })
    }
}
