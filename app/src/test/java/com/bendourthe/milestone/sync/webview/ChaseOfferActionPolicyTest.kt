package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test

class ChaseOfferActionPolicyTest {
    private val now=1_700_000_000_000L
    private val day=Math.floorDiv(now,86_400_000L)
    private fun offer(terms:String?="Earn cash back on a qualifying purchase. Offer expires next month.")=
        MerchantOffer(CardKey("chase","c_0000000000000001"),"o_"+"1".repeat(32),"Fixture merchant","Exclusive fixture offer",
            enrollment=OfferEnrollment.NOT_ADDED,terms=terms,expiryEpochDay=day+1,sourceFresh=true,campaignHash="a".repeat(64))
    private fun classify(offer:MerchantOffer=offer(),control:Boolean=true)=ChaseOfferActionPolicy.restriction(offer,control,now)
    @Test fun ordinaryTermsInMarketingDetailsDoNotRequireTheOptionalDedicatedField(){
        assertSame(OfferRestriction.Ordinary,classify(offer(null).copy(description="Earn cash back on qualifying purchases. Offer expires next month.")))
    }
    @Test fun streamingViewerAccountsAreNotCardCapacity() {
        val marketing = "The streaming service comes with 6 accounts per household, so everyone can watch what they want."
        val fixture = offer("Offer rewards a qualifying subscription purchase.").copy(description = marketing)
        assertSame(OfferRestriction.Ordinary, classify(fixture))
        assertSame(OfferRestriction.Unverified, classify(fixture, control = false))
        assertSame(OfferRestriction.Unverified,
            classify(fixture.copy(terms = "Offer rewards a qualifying purchase. Offer limited to one card per household.")))
        assertSame(OfferRestriction.Unverified,
            classify(fixture.copy(description = "$marketing Offer can be added to only one eligible card.")))
    }
    @Test fun marketingRestrictionsCannotBeHiddenByOrdinaryDedicatedTerms(){
        assertSame(OfferRestriction.Unverified,classify(offer().copy(description="Offer limited to one card per customer.")))
        assertSame(OfferRestriction.Unverified,classify(offer().copy(description="Enroll in a subscription to receive this offer.")))
    }
    @Test fun marketingDetailsKeepTheirTransportBoundAndUnsafeTextChecks(){
        assertThrows(IllegalArgumentException::class.java){offer().copy(description="x".repeat(8193))}
        for(description in listOf("Offer includes \u202Ehidden text.","\u041effer available now."))
            assertSame(OfferRestriction.Unverified,classify(offer().copy(description=description)))
    }
    @Test fun ordinaryMatchingCampaignRemainsIndependentForEveryExactCard(){
        val first=offer();val second=first.copy(card=CardKey("chase","c_0000000000000002"))
        assertSame(OfferRestriction.Ordinary,classify(first));assertSame(OfferRestriction.Ordinary,classify(second))
    }
    @Test fun staleUnknownExpiredOrMissingControlNeverGrantsOrdinaryAction(){
        for(value in listOf(offer().copy(sourceFresh=false),offer().copy(expiryEpochDay=null),offer().copy(expiryEpochDay=day-1),
            offer().copy(enrollment=OfferEnrollment.UNKNOWN),offer().copy(enrollment=OfferEnrollment.ADDED)))
            assertSame(OfferRestriction.Unverified,classify(value))
        assertSame(OfferRestriction.Unverified,classify(control=false))
        assertSame(OfferRestriction.Ordinary,classify(offer().copy(expiryEpochDay=day)))
    }
    @Test fun missingEmptyAndUnrecognizedLanguageStayPending(){
        for(value in listOf(null,"","   ","Unknown conditions","Offre valable pour un achat.","Offer c\u0430rd selection"))
            assertSame(OfferRestriction.Unverified,classify(offer(value)))
    }
    @Test fun explicitCardSelectionAndSharedAccountRulesStayPending(){
        for(value in listOf("Offer limited to one card.","Offer limited to a single eligible account.",
            "Offer available on either card.","Offer available only once per household.","Offer is account-wide.",
            "Offer can be shared across your cards.","Choose your card for this offer.","This offer requires selection of a card."))
            assertSame(value,OfferRestriction.Unverified,classify(offer(value)))
    }
    @Test fun numericAndPluralCardLimitsCannotSelectACardByDiscoveryOrder(){
        for(value in listOf("This offer is limited to 1 eligible card.","Offer has a maximum of 1 card.",
            "Offer limited to 2 qualifying cards.","Offer valid on two eligible cards.","Offer valid on one of your cards.",
            "Offer limited to 1-card only.","Offer valid for \uFF11 eligible card.","Pick a card for this offer.","Offer applies to the card of your choice."))
            assertSame(value,OfferRestriction.Unverified,classify(offer(value)))
        assertSame(OfferRestriction.Ordinary,classify(offer("Earn 10% cash back on a qualifying purchase. Offer expires next month.")))
    }
    @Test fun unsupportedBrandsAndQualifiersCannotConcealCardCountRestrictions(){
        for(value in listOf("Offer limited to 1 Visa card.","Offer limited to 1 U.S. Bank credit card.",
            "Offer has a maximum of 2 unfamiliar-network cards.","Offer available on 1 premium Visa Signature card."))
            assertSame(value,OfferRestriction.Unverified,classify(offer(value)))
        assertSame(OfferRestriction.Ordinary,classify(offer("Earn 10% cash back when paying with your card. Offer expires next month.")))
        assertSame(OfferRestriction.Ordinary,classify(offer("Offer has a maximum of $10 cash back per card.")))
    }
    @Test fun unfamiliarCardCapacityAndGroupingWordsStayPendingOnEveryCard(){
        val clauses=listOf("Offer limited to a pair of eligible cards.","Only a pair of cards may receive this offer.",
            "Offer available for a couple of unfamiliar-network cards.","Offer valid on a trio of U.S. Bank credit cards.",
            "Offer restricted to a small number of qualifying cards.","Offer valid for a few eligible cards.","Offer available on a few eligible cards.","Offer limited to a pair of eligible\nVisa cards.",
            "Offer limited to "+"unfamiliar ".repeat(20)+"cards.",
            "Offer available for a "+"unfamiliar ".repeat(10)+"group of cards.")
        for(terms in clauses)for(index in 1..3)
            assertSame(terms,OfferRestriction.Unverified,classify(offer(terms).copy(card=CardKey("chase","c_"+index.toString().padStart(16,'0')))))
    }
    @Test fun ordinaryPurchaseGiftCardAndMoneyConditionsDoNotImposeCardCapacity(){
        for(terms in listOf("Offer limited to qualifying purchases made with your card.",
            "Offer valid only when paying with your card.","Offer lets you use any of your cards.",
            "Offer applies to purchases of gift cards.","Offer has a maximum of $10 cash back per card.",
            "Earn up to 10% cash back with your card. Offer expires next month.",
            "Offer is valid for qualifying purchases made with eligible Chase cards."))
            assertSame(terms,OfferRestriction.Ordinary,classify(offer(terms)))
    }
    @Test fun unsupportedActivationOrContractClausesStayPending(){
        for(value in listOf("By adding this offer you agree to a fee.","Enroll in a membership to activate this offer.",
            "Register this offer with the merchant.","Link your account to claim this offer.","Assign the offer to a profile."))
            assertSame(value,OfferRestriction.Unverified,classify(offer(value)))
    }
    @Test fun knownBeforePurchaseRequirementDoesNotChooseACardOrEnrollAService(){
        assertSame(OfferRestriction.Ordinary,classify(offer("You must add this offer to your card before making a qualifying purchase. Offer expires next month.")))
    }
    @Test fun ordinaryAddAndRedemptionWordingDoesNotBlockTheCardControl(){
        val ordinary = "Offer valid one time only on a qualifying purchase made with your card. " +
            "Offer must be added to your eligible Chase card before making a qualifying purchase."
        assertSame(OfferRestriction.Ordinary, classify(offer(ordinary)))
        assertSame(OfferRestriction.Unverified, classify(offer(ordinary + " Offer limited to one eligible card.")))
        assertSame(OfferRestriction.Unverified, classify(offer(ordinary + " By adding this offer you agree to a fee.")))
    }
    @Test fun shoppingInstructionsDoNotLookLikeASeparateEnrollmentOrCardLimit(){
        val ordinary = "Choose from the seasonal collection or select your favorite style. " +
            "Offer valid on online orders shipped to domestic addresses during the promotion period. " +
            "Pick a participating location or follow the link for product details. Payment must be made directly with the merchant."
        assertSame(OfferRestriction.Ordinary, classify(offer(ordinary)))
        for (clause in listOf("Choose your card for this offer.", "Register this offer with the merchant.",
            "By adding this offer you agree to a new subscription.", "Link your account to claim this offer.",
            "Offer limited to a pair of unfamiliar premium network cards.")) {
            assertSame(clause, OfferRestriction.Unverified, classify(offer("$ordinary $clause")))
        }
    }
    @Test fun oneTimeRedemptionAndExclusiveMarketingDoNotCreateACrossCardReservation(){
        assertSame(OfferRestriction.Ordinary,classify(offer("Exclusive offer. Offer valid one time. Earn cash back on a purchase.")))
    }
    @Test fun invisibleDirectionalTextAndOtherIssuerRemainUnsupported(){
        assertSame(OfferRestriction.Unverified,classify(offer("Offer for one c\u200bard")))
        assertSame(OfferRestriction.Unverified,classify(offer().copy(card=CardKey("amex","c_0000000000000001"))))
    }
}
