package com.bendourthe.milestone.ui.cards

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.catalog.CardLibraryLoad
import com.bendourthe.milestone.data.catalog.CardLibraryLoader
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.testing.MainDispatcherRule
import com.bendourthe.milestone.testing.closeAndJoin
import java.io.File
import java.math.BigDecimal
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

/** Library browsing and manual card management (plan v0.8.0 T017); every card here stays on the phone. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class CardLibraryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()
    private lateinit var db: MileStoneDatabase
    private lateinit var model: CardLibraryViewModel
    private val library = (CardLibraryLoader.parse(File("src/main/assets/card-products.json").readText()) as CardLibraryLoad.Loaded).library

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        model = CardLibraryViewModel({ library }, RoomManualWalletRepository(db), clock = { 1L })
    }

    @After
    fun tearDown() {
        if (::model.isInitialized) model.closeAndJoin()
        if (::db.isInitialized) db.close()
    }

    private suspend fun await(predicate: (CardLibraryUiState) -> Boolean) = withTimeout(5_000) { model.state.first(predicate) }

    @Test
    fun searchByBankAndRegionAndSayWhenTheListIsShortened(): Unit = runBlocking {
        model.setQuery("scotiabank")
        val bank = await { it.query == "scotiabank" }
        assertTrue(bank.results.isNotEmpty() && bank.results.all { it.institution.contains("Scotiabank") })
        model.setQuery("")
        model.setCountry("US")
        val all = await { it.query == "" && it.country == "US" }
        assertTrue(all.matchCount > CardLibraryViewModel.MAX_ROWS)
        assertEquals(CardLibraryViewModel.MAX_ROWS, all.results.size)
        assertTrue(all.results.all { it.country == "US" })
    }

    @Test
    fun twoCardsOfOneProductCanBeAddedRenamedAndOneRemoved(): Unit = runBlocking {
        model.addFromLibrary("us.amex.gold-card", "Gold A")
        model.addFromLibrary("us.amex.gold-card", "Gold B")
        val two = await { it.manual.size == 2 }
        assertEquals(listOf("Gold A", "Gold B"), two.manual.map { it.card.label })
        model.rename(two.manual[0].card, "Gold for dining")
        await { it.manual.any { row -> row.card.label == "Gold for dining" } }
        val stale = two.manual[0].card
        model.rename(stale, "Stale name")
        assertEquals("This card changed elsewhere; nothing was overwritten", await { it.message?.startsWith("This card changed") == true }.message)
        model.remove(await { true }.manual.single { it.card.label == "Gold B" }.card)
        assertEquals(listOf("Gold for dining"), await { it.manual.size == 1 }.manual.map { it.card.label })
    }

    @Test
    fun aCustomCardFromAnUnlistedProviderUsesItsOwnCurrencyAndCashPercent(): Unit = runBlocking {
        val form = CustomCardForm(institution = "Wattle Mutual", country = "au", product = "Wattle Everyday", unit = RewardUnit.CASH,
            currency = "aud", baseRate = "1.5", category = "groceries", categoryRate = "3")
        val custom = CardLibraryViewModel.toCustom(form)!!
        assertEquals("AU", custom.country)
        assertEquals("AUD", custom.currency)
        assertEquals(BigDecimal("0.015"), custom.rules.single { it.category == "base" }.rate)
        assertEquals(BigDecimal("0.03"), custom.rules.single { it.category == "groceries" }.rate)
        model.addCustom(form)
        val added = await { it.manual.size == 1 }.manual.single()
        assertEquals("Wattle Everyday", added.card.label)
        assertEquals("Wattle Mutual, your own rates", added.detail)
        assertNull(CardLibraryViewModel.toCustom(form.copy(baseRate = "1e3")))
    }
}
