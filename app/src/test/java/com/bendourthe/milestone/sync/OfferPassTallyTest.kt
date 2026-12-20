package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.CardKey
import org.junit.Assert.*
import org.junit.Test

class OfferPassTallyTest {
    private fun card(id: String) = CardKey("chase", id)
    private fun progress(vararg passes: Pair<String, OfferPassTally>) =
        RefreshProgress(RefreshTarget(), 0, passes.size, offerPasses = mapOf(*passes))

    @Test fun eachStepMovesTheProgramForwardInTheOwnersOrder() {
        // Owner rule 2026-12-20: one bar from 0 to 100% over sign-in, cards, offers, adding and the rewritten list.
        var pass = OfferPassTally(cards = 2)
        val seen = mutableListOf(pass.fraction)
        pass = pass.advance(OfferPassStage.FINDING_CARDS); seen += pass.fraction
        pass = pass.cardRead(card("1001")); seen += pass.fraction
        pass = pass.cardRead(card("1002")); seen += pass.fraction
        pass = pass.advance(OfferPassStage.ADDING_OFFERS, 5, 10); seen += pass.fraction
        pass = pass.advance(OfferPassStage.REWRITING_LIST, 1, 2); seen += pass.fraction
        pass = pass.advance(OfferPassStage.DONE); seen += pass.fraction
        assertEquals(listOf(0f, 0.05f, 0.30f, 0.50f, 0.675f, 0.925f, 1f), seen.map { Math.round(it * 1000) / 1000f })
    }

    @Test fun anEarlierStepNeverMovesTheBarBack() {
        val adding = OfferPassTally(cards = 1).advance(OfferPassStage.ADDING_OFFERS, 3, 4)
        assertSame(adding, adding.advance(OfferPassStage.READING_CARDS))
        assertSame(adding, adding.cardRead(card("1003")))
        assertSame(adding, adding.cardStarted(card("1003")))
    }

    @Test fun aCardBeyondTheStoredCountNeverTakesReadingPastHalf() {
        val pass = OfferPassTally(cards = 1).cardRead(card("1001")).cardRead(card("1002"))
        assertEquals(0.5f, pass.fraction, 0.0001f)
        val unknown = OfferPassTally().cardRead(card("1001"))
        assertTrue("No stored count: the reading share stays open", unknown.fraction < 0.5f)
    }

    @Test fun aReaderWithoutPerCardResultsCountsACardWhenTheNextOneStarts() {
        val pass = OfferPassTally(cards = 4).cardStarted(card("1001"))
        assertEquals(0.10f, pass.fraction, 0.0001f)
        assertEquals(0.20f, pass.cardStarted(card("1002")).fraction, 0.0001f)
    }

    @Test fun theBarIsTheAverageOfEveryProgram() {
        val bar = progress("amex" to OfferPassTally().advance(OfferPassStage.DONE), "chase" to OfferPassTally())
        assertEquals(0.5f, requireNotNull(bar.offerPassFraction()), 0.0001f)
        assertNull(RefreshProgress(RefreshTarget(), 0, 1).offerPassFraction())
    }
}
