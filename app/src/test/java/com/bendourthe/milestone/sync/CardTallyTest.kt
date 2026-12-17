package com.bendourthe.milestone.sync

import org.junit.Assert.*
import org.junit.Test

class CardTallyTest {
    private fun progress(vararg tallies: Pair<String, CardTally>) =
        RefreshProgress(RefreshTarget(), 0, tallies.size, cards = mapOf(*tallies))

    @Test fun aProgramWithNoStoredCardsCountsAsOneUntilDiscovery() {
        assertEquals(0 to 3, progress("amex" to CardTally(null), "chase" to CardTally(2)).cardCounts())
        assertEquals(0 to 6, progress("amex" to CardTally(null).withOutcome(0, 4), "chase" to CardTally(2)).cardCounts())
    }

    @Test fun aProgramStillSigningInKeepsItsShare() {
        val chaseDone = CardTally(2).ended()
        assertEquals(2 to 5, progress("amex" to CardTally(3), "chase" to chaseDone).cardCounts())
    }

    @Test fun aDiscoveredCountReplacesTheShareButNeverDropsBelowFinishedCards() {
        val read = CardTally(5).withOutcome(1).withOutcome(2).withOutcome(3)
        assertEquals("A closed card lowers the stored count", 4, read.withOutcome(0, 4).share)
        assertEquals("Never below the cards already finished", 3, read.withOutcome(0, 2).share)
    }

    @Test fun aRepeatedOutcomeForTheSameCardCountsOnce() {
        val tally = CardTally(3).withOutcome(2).withOutcome(2)
        assertEquals(setOf(2), tally.finished)
    }

    @Test fun anEndedProgramMarksItsRemainingCardsFinished() {
        assertEquals(setOf(1, 2, 3), CardTally(3).withOutcome(1).ended().finished)
        assertEquals("An unknown count ends as one card", setOf(1), CardTally(null).ended().finished)
    }

    @Test fun noTallyOrAnEmptyTotalHasNoCardCount() {
        assertNull(RefreshProgress(RefreshTarget(), 0, 1).cardCounts())
        assertNull(progress("amex" to CardTally(0)).cardCounts())
    }

    @Test fun theShownCardTakesItsTotalFromTheTallyWhenTheReaderHasNone() {
        val shown = progress("chase" to CardTally(4)).copy(programId = "chase", detail = RefreshDetail(RefreshStep.READING_CARD, 2))
        assertEquals("card 2 of 4", shown.cardPosition())
    }
}
