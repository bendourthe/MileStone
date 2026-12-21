package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test

class ChaseOfferRestrictionReasonTest {
    private val now = 1_700_000_000_000L
    private fun offer(text: String? = "Offer rewards qualifying purchases.") = MerchantOffer(
        CardKey("chase", "c_0000000000000001"), "fixture-offer", "Merchant", "Offer",
        enrollment = OfferEnrollment.NOT_ADDED, terms = text,
        expiryEpochDay = Math.floorDiv(now, 86_400_000L) + 1, sourceFresh = true)

    private fun rejects(reason: ChaseOfferRestrictionReason, input: MerchantOffer, add: Boolean = true) {
        val seen = mutableListOf<ChaseOfferRestrictionReason>()
        assertSame(OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(input, add, now, seen::add))
        assertEquals(listOf(reason), seen)
    }

    @Test fun contextFailureIsReportedWithoutOfferText() =
        rejects(ChaseOfferRestrictionReason.CONTEXT, offer(), add = false)

    @Test fun emptyDetailsHaveTheirOwnReason() =
        rejects(ChaseOfferRestrictionReason.EMPTY_TEXT, offer(null))

    @Test fun invisibleFormattingHasItsOwnReason() =
        rejects(ChaseOfferRestrictionReason.UNSAFE_TEXT, offer("Offer contains a\u202Ehidden marker."))

    @Test fun unsupportedScriptHasItsOwnReason() =
        rejects(ChaseOfferRestrictionReason.UNSUPPORTED_SCRIPT, offer("Offer \u03A9."))

    @Test fun absentOfferMarkerHasItsOwnReason() =
        rejects(ChaseOfferRestrictionReason.MISSING_OFFER_MARKER, offer("Earn cash back on purchases."))

    // Owner decision 2026-12-18: card-count wording no longer holds an offer back.
    @Test fun cardCountWordingIsAddedLikeAnyOtherOffer() {
        val seen = mutableListOf<ChaseOfferRestrictionReason>()
        assertSame(OfferRestriction.Ordinary, ChaseOfferActionPolicy.restriction(offer("Offer is limited to one card."), true, now, seen::add))
        assertTrue(seen.isEmpty())
    }

    @Test fun additionalActivationHasItsOwnReason() =
        rejects(ChaseOfferRestrictionReason.ACTIVATION_CLAUSE, offer("Offer requires enrollment in a paid service."))

    @Test fun ordinaryTermsEmitNoRejectionAndKeepTheirClassification() {
        val seen = mutableListOf<ChaseOfferRestrictionReason>()
        assertSame(OfferRestriction.Ordinary, ChaseOfferActionPolicy.restriction(offer(), true, now, seen::add))
        assertTrue(seen.isEmpty())
    }
}
