package com.bendourthe.milestone.ui.components

import com.bendourthe.milestone.sync.RefreshPage
import org.junit.Assert.assertEquals
import org.junit.Test

/** The confirmation lists only the page's own work (ADR-0013 page scope). */
class PageRefreshTextTest {
    @Test fun eachPageListsOnlyItsOwnUpdates() {
        assertEquals(listOf("Points, miles and cash back"), pageRefreshUpdates(RefreshPage.PROGRAMS))
        assertEquals(listOf("Cards, benefits and credit trackers", "Benefit terms not read yet"), pageRefreshUpdates(RefreshPage.BENEFITS))
        assertEquals(listOf("Cards and current offers", "New and expired offers"), pageRefreshUpdates(RefreshPage.OFFERS))
    }

    @Test fun theCountingLineNamesProgramsNotCards() {
        assertEquals("Counting cards: 1 of 2 programs done", countingCardsLabel(1, 2))
        assertEquals("Counting cards: 0 of 1 program done", countingCardsLabel(0, 1))
    }

    @Test fun everyPageSaysItMaySignIn() {
        assertEquals("May sign in with your saved password", PAGE_REFRESH_SIGN_IN_NOTE)
    }
}
