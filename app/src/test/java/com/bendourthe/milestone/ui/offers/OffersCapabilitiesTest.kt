package com.bendourthe.milestone.ui.offers

import app.cash.turbine.test
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class OffersCapabilitiesTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val accounts = FakeAccounts()
    private val cards = FakeCards()
    @Before fun setup() = Dispatchers.setMain(dispatcher)
    @After fun teardown() = Dispatchers.resetMain()

    @Test fun defaultCoverageShowsBothIssuersAndRetainsAmexWhenChaseIsRemoved() = runTest(dispatcher) {
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        OffersViewModel(cards, testCatalog, accounts).uiState.test {
            val state = awaitUntil { it is OffersUiState.Ready } as OffersUiState.Ready
            assertEquals(setOf("amex", "chase"), state.programs.map { it.program.programId }.toSet())
            accounts.removeAccount("chase")
            val remaining = awaitUntil { it is OffersUiState.Ready && it.programs.size == 1 } as OffersUiState.Ready
            assertEquals("amex", remaining.programs.single().program.programId)
            accounts.removeAccount("amex")
            assertEquals(OffersUiState.NoPrograms, awaitUntil { it == OffersUiState.NoPrograms })
        }
    }

    @Test fun futureProviderIsEnabledThroughCapabilityWithoutChangingCardInventory() = runTest(dispatcher) {
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        OffersViewModel(cards, testCatalog, accounts, offerPrograms = setOf("amex")).uiState.test {
            val state = awaitUntil { it is OffersUiState.Ready } as OffersUiState.Ready
            assertEquals(listOf("amex"), state.programs.map { it.program.programId })
            assertTrue(state.programs.single().cards.isEmpty())
        }
    }
}
