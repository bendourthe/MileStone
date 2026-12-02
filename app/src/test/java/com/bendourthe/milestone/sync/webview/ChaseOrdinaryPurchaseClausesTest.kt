package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import org.junit.Assert.assertSame
import org.junit.Test

class ChaseOrdinaryPurchaseClausesTest {
    private val now = 1_700_000_000_000L
    private val day = Math.floorDiv(now, 86_400_000L)
    private fun offer(terms: String) = MerchantOffer(
        CardKey("chase", "c_0000000000000001"), "o_" + "1".repeat(32), "Fixture merchant", "Fixture offer",
        enrollment = OfferEnrollment.NOT_ADDED, terms = terms, expiryEpochDay = day + 1,
        sourceFresh = true, campaignHash = "a".repeat(64)
    )
    private fun assertOrdinary(terms: String) {
        for (index in listOf(1, 7, 29, 51)) {
            val value = offer(terms).copy(card = CardKey("chase", "c_" + index.toString().padStart(16, '0')))
            assertSame(terms, OfferRestriction.Ordinary, ChaseOfferActionPolicy.restriction(value, true, now))
        }
    }
    private fun assertPending(terms: String) = assertSame(
        terms, OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(offer(terms), true, now)
    )

    @Test fun perCardRedemptionCountsDoNotChooseBetweenCards() {
        for (terms in listOf(
            "Offer limited to one purchase per card.",
            "Offer valid one time per eligible card.",
            "Offer provides a single statement credit per qualifying Chase card.",
            "Offer may be redeemed one time only per card."
        )) assertOrdinary(terms)
    }

    @Test fun eligibleInstrumentStatementsDoNotImposeCardCapacity() {
        for (terms in listOf(
            "Offer valid only on eligible Chase cards.",
            "Offer is available on your eligible credit card.",
            "Offer only available on participating debit cards.",
            "Offer available for all eligible cards."
        )) assertOrdinary(terms)
    }

    @Test fun addingBeforePayingDoesNotEnrollAnotherService() {
        for (terms in listOf(
            "Add this offer to your card before using your card.",
            "Activate this offer before making a qualifying purchase with your card.",
            "You must add this offer to your eligible Chase card before you make an eligible purchase.",
            "You must first add this offer to your card and then make a qualifying purchase."
        )) assertOrdinary(terms)
    }

    @Test fun ordinaryClausesCannotHideAnExplicitCardOrPaidActionRestriction() {
        for (terms in listOf(
            "Offer limited to one purchase per card. Offer limited to one card per household.",
            "Offer valid only on eligible Chase cards. Offer is limited to two eligible cards.",
            "Add this offer to your card before using your card. By adding this offer you agree to a fee.",
            "You must add this offer before making a qualifying purchase. Link your account to claim this offer."
        )) assertPending(terms)
    }

    @Test fun unknownCardCohortsAndUnknownActionsRemainPending() {
        for (terms in listOf(
            "Offer available on a few eligible cards.",
            "Offer available on one eligible card.",
            "Offer valid only on a pair of eligible cards.",
            "Offer valid on new-network special cards.",
            "Offer available for eligible cards with a shared cap across accounts.",
            "Add this offer to another card before purchasing.",
            "Activate this offer and register with a paid service before paying.",
            "You must add this offer to your card before making a purchase and pay an activation fee."
        )) assertPending(terms)
    }

    @Test fun knownOrdinaryWordsCannotBypassSourceExpiryAndControlChecks() {
        val value = offer("Offer valid only on eligible Chase cards.")
        for (invalid in listOf(
            value.copy(sourceFresh = false), value.copy(expiryEpochDay = null),
            value.copy(expiryEpochDay = day - 1), value.copy(enrollment = OfferEnrollment.UNKNOWN),
            value.copy(enrollment = OfferEnrollment.ADDED),
            value.copy(card = CardKey("amex", "c_0000000000000001"))
        )) assertSame(OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(invalid, true, now))
        assertSame(OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(value, false, now))
    }

    @Test fun bothMarketingAndDedicatedTermsRetainTheirRestrictions() {
        val ordinary = "Offer valid only on eligible Chase cards."
        val restricted = "Offer limited to one card per household."
        for (value in listOf(
            offer(ordinary).copy(description = restricted),
            offer(restricted).copy(description = ordinary)
        )) assertSame(OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(value, true, now))
    }
    @Test fun perCardNormalizationCannotErasePersonOrCohortSuffixes() {
        for (terms in listOf(
            "Offer limited to one purchase per card holder.",
            "Offer limited to one purchase per card member.",
            "Offer limited to one purchase per card-holder.",
            "Offer limited to one purchase per card's holder.",
            "Offer limited to one purchase per card, per card holder.",
            "Offer limited to one purchase per card - holder.",
            "Offer limited to one purchase per card\u2011holder.",
            "Offer limited to one purchase per card, per card\u2011holder.",
            "Offer limited to one purchase per card from a pair of eligible cards."
        )) assertPending(terms)
    }

    @Test fun ordinaryInstructionCannotHideImmediateOrRecurringActionCharges() {
        val instruction = "Add this offer before using your card."
        for (charge in listOf(
            "A nonrefundable $10 fee is charged immediately.",
            "This action costs $5 per month.",
            "You are charged a $10 fee immediately.",
            "A fee of $5 is charged immediately.",
            "A $5 fee will be charged to your card immediately."
        )) for (value in listOf(
            offer("$instruction $charge"),
            offer(instruction).copy(description = charge),
            offer(charge).copy(description = instruction)
        )) assertSame(OfferRestriction.Unverified, ChaseOfferActionPolicy.restriction(value, true, now))
    }

    @Test fun merchantPurchaseCostsRemainRedemptionConditions() {
        for (terms in listOf(
            "Add this offer before using your card. Your qualifying purchase is charged immediately by the merchant.",
            "Add this offer before using your card. Shipping and delivery fees do not count toward qualifying purchases.",
            "Add this offer before using your card. The merchant's subscription price is $5 per month.",
            "Add this offer before using your card. No fee is charged immediately."
        )) assertOrdinary(terms)
    }

}
