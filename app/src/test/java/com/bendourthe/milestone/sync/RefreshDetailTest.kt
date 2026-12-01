package com.bendourthe.milestone.sync

import org.junit.Assert.*
import org.junit.Test

class RefreshDetailTest {
    @Test fun cardReadFeedbackNamesTheCurrentPageAndMeasuredPosition() {
        assertEquals("Found 4 cards", RefreshDetail(RefreshStep.CARDS_FOUND, 4).label())
        assertEquals("Reading spending and credit trackers (card 2 of 4)", RefreshDetail(RefreshStep.READING_TRACKERS, 2, 4).label())
        assertEquals("Reading benefit details (card 2 of 4)", RefreshDetail(RefreshStep.READING_DETAILS, 2, 4).label())
    }
    @Test fun checkingIsNotReportedAsAnAddition() {
        assertEquals("Checking offer 1 of 5", RefreshDetail(RefreshStep.CHECKING_OFFER, 1, 5).label())
        assertEquals("Adding offer 2 of 5", RefreshDetail(RefreshStep.ADDING_OFFER, 2, 5).label())
        assertFalse(RefreshDetail(RefreshStep.ADDING_OFFER, 2, 5).label().contains("added"))
    }
    @Test fun progressWithoutAnObservedTotalDoesNotInventOne() {
        assertEquals("Reading benefit details", RefreshDetail(RefreshStep.READING_DETAILS).label())
        assertEquals("Checking offer", RefreshDetail(RefreshStep.CHECKING_OFFER).label())
        assertEquals("Checking offer 3", RefreshDetail(RefreshStep.CHECKING_OFFER, 3).label())
    }
    @Test fun cardFailuresAndPartialReadsDoNotClaimSuccess() {
        assertEquals(RefreshStep.CARD_READ, RefreshDetail.cardOutcome("read", 1, 3).step)
        assertEquals(RefreshStep.CARD_PARTIAL, RefreshDetail.cardOutcome("listUnread", 2, 3).step)
        for (outcome in listOf("failed", "mismatch")) {
            val detail = RefreshDetail.cardOutcome(outcome, 3, 3)
            assertEquals(RefreshStep.CARD_NOT_READ, detail.step)
            assertFalse(detail.label().startsWith("Read benefits"))
        }
    }
    @Test fun outOfRangeCountsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { RefreshDetail(RefreshStep.READING_CARD, 5, 4) }
        assertThrows(IllegalArgumentException::class.java) { RefreshDetail(RefreshStep.CHECKING_OFFER, -1, 4) }
    }
}
