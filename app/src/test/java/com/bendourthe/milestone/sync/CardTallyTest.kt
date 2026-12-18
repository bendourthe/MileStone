package com.bendourthe.milestone.sync

import org.junit.Assert.*
import org.junit.Test

class CardTallyTest {
    private fun progress(vararg tallies: Pair<String, CardTally>) =
        RefreshProgress(RefreshTarget(), 0, tallies.size, cards = mapOf(*tallies))

    @Test fun noCardCountUntilEveryProgramWasCountedInThisRefresh() {
        // Owner report 2026-12-18: "0 of 7 cards checked" showed from stored counts before any program was checked.
        val stored = progress("amex" to CardTally(5), "chase" to CardTally(2))
        assertNull(stored.cardCounts())
        assertEquals(0 to 2, stored.countingPrograms())
        val amexFound = progress("amex" to CardTally(5).withOutcome(0, 6), "chase" to CardTally(2))
        assertNull("A new Amex card was found; Chase is still uncounted", amexFound.cardCounts())
        assertEquals(1 to 2, amexFound.countingPrograms())
        val both = progress("amex" to CardTally(5).withOutcome(0, 6), "chase" to CardTally(null).withOutcome(0, 2))
        assertNull(both.countingPrograms())
        assertEquals(0 to 8, both.cardCounts())
    }

    @Test fun anOutcomeWithoutATotalDoesNotCountAProgramButItsEndDoes() {
        assertFalse(CardTally(3).withOutcome(1).counted)
        assertTrue(CardTally(3).withOutcome(1, 3).counted)
        assertTrue(CardTally(null).ended().counted)
    }

    @Test fun aProgramStillSigningInKeepsItsShare() {
        val chaseDone = CardTally(2).ended()
        assertEquals(2 to 5, progress("amex" to CardTally(3, counted = true), "chase" to chaseDone).cardCounts())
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
