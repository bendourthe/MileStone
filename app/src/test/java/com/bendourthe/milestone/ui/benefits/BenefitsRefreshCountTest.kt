package com.bendourthe.milestone.ui.benefits

import androidx.lifecycle.ViewModelStore
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BenefitsRefreshCountTest {
    private val main = StandardTestDispatcher()
    private val models = ViewModelStore()
    @Before fun prepare() { Dispatchers.setMain(main) }
    @After fun close() { models.clear(); Dispatchers.resetMain() }

    @Test fun refreshCountsFollowCardMetadataWithoutReadingBenefitRows() = runTest {
        val accounts = FakeAccounts()
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        val backing = FakeCards()
        backing.cards.value = listOf(Card("amex", "71008", "Fixture card", 0, 1, 1), Card("amex", "82019", "Second fixture", 1, 1, 1))
        val metadata = object : CardRepository by backing {
            override fun observeBenefits(cardKey: CardKey): Flow<List<Benefit>> = error("Card counts must not read benefit rows")
            override suspend fun allCardsWithBenefits(): Map<Card, List<Benefit>> = error("Card counts must not build benefit presentation")
        }
        val model = BenefitsViewModel(metadata, StaticCatalogRepository(), accounts)
        models.put("counts", model)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.refreshCardCount.collect() }
        runCurrent()
        assertEquals(2, model.refreshCardCount.value)
        backing.cards.value = backing.cards.value + Card("amex", "93020", "Third fixture", 2, 1, 1)
        runCurrent()
        assertEquals(3, model.refreshCardCount.value)
        accounts.removeAccount("amex"); runCurrent()
        assertEquals(0, model.refreshCardCount.value)
    }

    @Test fun unavailableCardMetadataRemainsUnknownInsteadOfClaimingZero() = runTest {
        val accounts = FakeAccounts()
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        var requested = false
        val metadata = object : CardRepository by FakeCards() {
            override fun observeCards(programId: String): Flow<List<Card>> = flow { requested = true; error("Synthetic metadata failure") }
        }
        val model = BenefitsViewModel(metadata, StaticCatalogRepository(), accounts)
        models.put("counts", model)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.refreshCardCount.collect() }
        runCurrent()
        assertTrue(requested)
        assertNull(model.refreshCardCount.value)
    }
}
