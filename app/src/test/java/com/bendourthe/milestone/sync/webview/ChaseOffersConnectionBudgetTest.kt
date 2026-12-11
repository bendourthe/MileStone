package com.bendourthe.milestone.sync.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class ChaseOffersConnectionBudgetTest {
    @Test fun singleConnectionUsesTheBudgetProvidedByItsCaller() {
        assertEquals(60_000L, chaseOffersConnectionTurn(60_000L, 1))
    }

    @Test fun multipleConnectionsShareTheExistingCallerBudget() {
        assertEquals(45_000L, chaseOffersConnectionTurn(90_000L, 2))
    }

    @Test fun laterConnectionUsesOnlyTheTimeActuallyRemaining() {
        assertEquals(17_000L, chaseOffersConnectionTurn(17_000L, 1))
    }
}
