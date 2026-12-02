package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test

class ChasePurchaseTermsPolicyTest {
    private val now = 1_700_000_000_000L
    private fun offer(terms: String) = MerchantOffer(CardKey("chase", "c_0000000000000001"), "fixture-offer", "Merchant", "Offer",
        enrollment = OfferEnrollment.NOT_ADDED, terms = terms, expiryEpochDay = Math.floorDiv(now, 86_400_000L) + 1, sourceFresh = true)
    private fun policy(terms: String) = ChaseOfferActionPolicy.restriction(offer(terms), true, now)

    @Test fun aSinglePurchaseOrFirstTransactionDoesNotSelectOneEnrollmentCard() {
        for (text in listOf("Offer rewards one qualifying purchase with your card.",
            "Offer rewards the first transaction using your card.",
            "Offer limited to one eligible payment made with your card."))
            assertSame(text, OfferRestriction.Ordinary, policy(text))
    }

    @Test fun oneTimeMoneyRedemptionDoesNotSelectOneCardOrAccount() {
        for (text in listOf("This offer provides a one-time cash back credit to your account.",
            "Offer provides a one time rebate with your card."))
            assertSame(text, OfferRestriction.Ordinary, policy(text))
    }

    @Test fun purchaseWordsCannotHideExplicitCapacityOrActivationRequirements() {
        for (text in listOf("Offer rewards one qualifying purchase with your card. Only one card can receive the offer.",
            "Offer rewards the first transaction using your card. This offer is shared across your accounts.",
            "Offer provides a one-time cash back credit to your account. Choose a card before adding.",
            "Offer rewards one qualifying purchase with your card. Enroll in a paid membership."))
            assertSame(text, OfferRestriction.Unverified, policy(text))
    }

    @Test fun unfamiliarCardTypesContainingPurchaseWordsRemainUnverified() {
        for (text in listOf("Offer limited to one qualifying purchase card.",
            "Offer limited to one eligible transaction card.", "Offer available on one initial payment card."))
            assertSame(text, OfferRestriction.Unverified, policy(text))
    }
}
