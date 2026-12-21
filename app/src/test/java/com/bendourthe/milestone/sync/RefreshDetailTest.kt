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
    @Test fun theStageLeavesTheCardPositionToTheCardRow() {
        val detail = RefreshDetail(RefreshStep.READING_TRACKERS, 2, 5)
        assertEquals("Reading spending and credit trackers", detail.stage())
        assertEquals("card 2 of 5", detail.position())
        assertEquals("Read benefits", RefreshDetail.cardOutcome("read", 5, 5).stage())
    }
    @Test fun aPositionNeedsBothNumbersAndACardStep() {
        assertNull(RefreshDetail(RefreshStep.READING_CARD, 2).position())
        assertEquals("A tally's total fills a reader's missing one", "card 2 of 3", RefreshDetail(RefreshStep.READING_CARD, 2).position(3))
        assertNull("A position past the known total is not shown", RefreshDetail(RefreshStep.READING_CARD, 4).position(3))
        assertNull("A found count is not a position", RefreshDetail(RefreshStep.CARDS_FOUND, 4).position(4))
        assertNull("Offer counts stay in the stage", RefreshDetail(RefreshStep.CHECKING_OFFER, 1, 5).position())
        assertEquals("Checking offer 1 of 5", RefreshDetail(RefreshStep.CHECKING_OFFER, 1, 5).stage())
    }
    @Test fun outOfRangeCountsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { RefreshDetail(RefreshStep.READING_CARD, 5, 4) }
        assertThrows(IllegalArgumentException::class.java) { RefreshDetail(RefreshStep.CHECKING_OFFER, -1, 4) }
    }
}
