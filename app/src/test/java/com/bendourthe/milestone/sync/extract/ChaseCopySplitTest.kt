package com.bendourthe.milestone.sync.extract

import org.junit.Assert.*
import org.junit.Test

/** Chase marketing copy that carries its terms at the end (owner screenshots 2026-12-20), with fixture text. */
class ChaseCopySplitTest {
    private val details = "Earn 8 dollars cash back on a first fixture payment of 15 dollars or more."
    private val blurb = "Fixture Merchant members enjoy everyday benefits and resources."
    private val terms = "Offer expires 12/31/2030. Offer valid on first payment only. Offer valid online only."

    @Test fun termsOnTheirOwnLineAfterTheDetailsAndBlurbAreSplitOff() {
        assertEquals("$details\n$blurb" to terms, splitChaseCopy("$details\n$blurb\n$terms"))
    }

    @Test fun termsInsideTheLastLineStartAtTheirFirstSentence() {
        assertEquals(details to terms, splitChaseCopy("$details $terms"))
    }

    @Test fun copyWithoutTermsStaysDetailsOnly() {
        assertEquals("$details\n$blurb" to null, splitChaseCopy("$details\n$blurb"))
        assertEquals(null to null, splitChaseCopy("  "))
    }

    @Test fun copyThatIsOnlyTermsGoesUnderTerms() {
        assertEquals(null to terms, splitChaseCopy(terms))
    }

    @Test fun otherTermsOpeningsAlsoStartTheTerms() {
        assertEquals(details to "Valid only on purchases made online.", splitChaseCopy("$details\nValid only on purchases made online."))
        assertEquals(details to "Offer only valid in the U.S.", splitChaseCopy("$details\nOffer only valid in the U.S."))
    }
}
