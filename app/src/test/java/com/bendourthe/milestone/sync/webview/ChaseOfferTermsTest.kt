package com.bendourthe.milestone.sync.webview

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The details view's "Offer details" paragraphs (owner screenshot 2026-12-20), as the page script returns them. */
@RunWith(AndroidJUnit4::class)
class ChaseOfferTermsTest {
    private fun result(paragraphs: Int, last: String) =
        JSONObject.quote(JSONObject().put("paragraphs", paragraphs).put("last", last).toString())

    private val terms = "Offer expires 12/31/2030. Offer valid for new customers only. Offer valid online only."

    @Test fun theLastParagraphAfterTheDescriptionIsTheTerms() {
        assertEquals(3 to terms, parseTermsRead(result(3, terms)))
    }

    @Test fun aDescriptionAloneOrAMerchantBlurbIsNotTerms() {
        assertEquals(1 to null, parseTermsRead(result(1, "")))
        val blurb = "Fixture Merchant makes television easy and flexible. Sign up for the entertainment you deserve."
        assertEquals(2 to null, parseTermsRead(result(2, blurb)))
    }

    @Test fun anUnreadablePageGivesNoResult() {
        assertNull(parseTermsRead("null"))
        assertNull(parseTermsRead("\"not json\""))
    }

    @Test fun listTermsWithMarkupMatchTheSameTermsFromTheDetailsView() {
        val listed = "<b>Offer expires 12/31/2030.</b> Offer valid for new&nbsp;customers only. Offer valid online only."
        assertTrue(sameChaseTerms(terms, listed))
        assertFalse(sameChaseTerms("Earn 5% cash back on purchases at a fixture merchant with this offer today.", listed))
        assertFalse(sameChaseTerms(null, listed))
    }
}
