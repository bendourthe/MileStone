package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.CardKey
import org.junit.Assert.*
import org.junit.Test

class OfferPassTallyTest {
    private fun card(id: String) = CardKey("chase", id)
    private fun bar(vararg passes: Pair<String, OfferPassTally>): Float =
        requireNotNull(RefreshProgress(RefreshTarget(), 0, passes.size, offerPasses = mapOf(*passes)).offerPassFraction())
    private fun bar(pass: OfferPassTally) = bar("chase" to pass)

    @Test fun eachStepMovesTheBarForwardInTheOwnersOrder() {
        // Owner rule 2026-12-20: one bar over sign-in, cards, offers, adding and the rewritten list, following time.
        // Counting work: 15 s sign-in + 3 s finding cards + 2 cards x 4 s = 26 s, shown within the first 20%.
        var pass = OfferPassTally(cards = 2)
        val seen = mutableListOf(bar(pass))
        pass = pass.advance(OfferPassStage.FINDING_CARDS); seen += bar(pass)
        pass = pass.cardRead(card("1001")); seen += bar(pass)
        pass = pass.cardRead(card("1002")); seen += bar(pass)
        // Adding 10 offers is 40 s plus 3 s of cleanup: (26 + 5 x 4) / (26 + 43).
        pass = pass.advance(OfferPassStage.ADDING_OFFERS, 5, 10); seen += bar(pass)
        pass = pass.advance(OfferPassStage.REWRITING_LIST, 1, 2); seen += bar(pass)
        pass = pass.advance(OfferPassStage.DONE); seen += bar(pass)
        assertEquals(listOf(0f, 0.115f, 0.169f, 0.2f, 0.667f, 0.978f, 1f), seen.map { Math.round(it * 1000) / 1000f })
    }

    @Test fun manyOffersToAddKeepMostOfTheBarForAdding() {
        // Owner report 2026-12-20: the bar reached 70% when detection ended, leaving little for a long adding step.
        val counted = OfferPassTally(cards = 3).cardRead(card("1001")).cardRead(card("1002")).cardRead(card("1003"))
        assertTrue(bar(counted.advance(OfferPassStage.ADDING_OFFERS, 0, 300)) < 0.25f)
        assertTrue("Nothing to add: the bar is almost full", bar(counted.advance(OfferPassStage.REWRITING_LIST, 0, 1)) > 0.85f)
    }

    @Test fun aProgramStillCountingHoldsTheWholeBarInItsCountingShare() {
        val adding = OfferPassTally(cards = 1).cardRead(card("1001")).advance(OfferPassStage.ADDING_OFFERS, 9, 10)
        val signingIn = OfferPassTally(cards = 4)
        assertTrue(bar("chase" to adding, "amex" to signingIn) <= OfferPassTally.COUNTING_SHARE)
        assertEquals(1f, bar("chase" to adding.advance(OfferPassStage.DONE), "amex" to signingIn.advance(OfferPassStage.DONE)), 0.0001f)
    }

    @Test fun anEarlierStepNeverMovesTheBarBack() {
        val adding = OfferPassTally(cards = 1).advance(OfferPassStage.ADDING_OFFERS, 3, 4)
        assertSame(adding, adding.advance(OfferPassStage.READING_CARDS))
        assertSame(adding, adding.cardRead(card("1003")))
        assertSame(adding, adding.cardStarted(card("1003")))
    }

    @Test fun aCardBeyondTheStoredCountNeverFinishesCounting() {
        val pass = OfferPassTally(cards = 1).cardRead(card("1001")).cardRead(card("1002"))
        assertEquals(OfferPassTally.COUNTING_SHARE, bar(pass), 0.0001f)
        assertFalse(pass.counted)
        assertTrue("No stored count: counting stays open", bar(OfferPassTally().cardRead(card("1001"))) < OfferPassTally.COUNTING_SHARE)
    }

    @Test fun aReaderWithoutPerCardResultsCountsACardWhenTheNextOneStarts() {
        val pass = OfferPassTally(cards = 4).cardStarted(card("1001"))
        assertEquals(18f, pass.countDone, 0.0001f)
        assertEquals(22f, pass.cardStarted(card("1002")).countDone, 0.0001f)
    }

    @Test fun termsToReadJoinTheCountingWorkAndTheBarNeverMovesBack() {
        val read = OfferPassTally(cards = 1).advance(OfferPassStage.READING_CARDS)
        val withTerms = read.termsRead(card("1001"), 10, 40)
        assertEquals(read.countTotal + 80f, withTerms.countTotal, 0.0001f)
        assertEquals(read.countDone + 20f, withTerms.countDone, 0.0001f)
        val before = RefreshProgress(RefreshTarget(), 0, 1, offerPasses = mapOf("chase" to read))
        val after = before.copy(offerPasses = mapOf("chase" to withTerms), offerPassFloor = requireNotNull(before.offerPassFraction()))
        assertTrue(requireNotNull(after.offerPassFraction()) >= requireNotNull(before.offerPassFraction()))
    }

    @Test fun noBarOffTheOffersPage() {
        assertNull(RefreshProgress(RefreshTarget(), 0, 1).offerPassFraction())
    }
}
