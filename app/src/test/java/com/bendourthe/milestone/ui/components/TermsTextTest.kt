package com.bendourthe.milestone.ui.components

import com.bendourthe.milestone.ui.offers.offerTermsMissing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TermsTextTest {
    @Test
    fun blankLineRunsAndLineEdgesCollapseToOneLineBreak() {
        // Owner report 2026-12-18: Chase offer terms showed large gaps between paragraphs.
        val raw = "  First paragraph.  \r\n\r\n\r\n \t\nSecond paragraph.\n\n\u00A0\nThird.\n\n"
        assertEquals("First paragraph.\nSecond paragraph.\nThird.", compactTerms(raw))
    }

    @Test
    fun spacesInsideALineStayAsWritten() {
        assertEquals("Spend \$50 or more, get \$10 back.", compactTerms("Spend \$50 or more, get \$10 back."))
    }

    @Test
    fun missingOfferTermsDoNotBlameTheIssuer() {
        // MileStone read terms for 0 of 87 Amex offers: the gap is the reader's, not the issuer's.
        val text = offerTermsMissing("American Express")
        assertFalse(text.contains("not provided"))
        assertEquals("MileStone could not read this offer's terms. See the offer on the American Express site.", text)
    }
}
