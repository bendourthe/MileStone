package com.bendourthe.milestone.domain

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The documented offer phrasings (development/offer-contract.md, section "Reader phrasings"). Every text is synthetic;
 * it mirrors the shape of public issuer wording, never a captured offer.
 */
class OfferTermsReaderTest {
    private fun d(text: String) = BigDecimal(text)

    private data class Case(
        val title: String, val description: String?, val terms: String?,
        val fixed: String? = null, val percent: String? = null, val points: String? = null, val perDollar: String? = null,
        val minimum: String? = null, val scope: ThresholdScope? = null, val maxReward: String? = null, val uses: Int? = null,
        val channel: PurchaseChannel? = PurchaseChannel.ANY, val confidence: ParseConfidence = ParseConfidence.HIGH,
    )

    private val cases = listOf(
        // Amex-style fixed credit after a minimum spend in one purchase.
        Case("Spend $50 or more, get $10 back", null, "Valid on a single purchase. Limit 1.", fixed = "10", minimum = "50",
            scope = ThresholdScope.PER_TRANSACTION),
        // Amex-style fixed credit over a campaign, with cents and thousands separators.
        Case("Spend $1,000.00 or more in total, get $150.50 back", "Offer valid on one or more purchases.", null, fixed = "150.50",
            minimum = "1000.00", scope = ThresholdScope.CUMULATIVE),
        // Amex-style points after a minimum spend.
        Case("Spend $75 or more, earn 2,500 Membership Rewards points", "Earn on a single purchase of $75 or more.", null,
            points = "2500", minimum = "75", scope = ThresholdScope.PER_TRANSACTION),
        // Amex-style percentage back with a total cap and a use limit.
        Case("Get 20% back on purchases", "Earn 20% back on purchases, up to a total of $40.", "Up to 4 times.", percent = "20",
            maxReward = "40", uses = 4),
        // Amex-style points per dollar with a points cap.
        Case("Earn +3 Membership Rewards points per eligible dollar spent", "Up to 6,000 points.", null, perDollar = "3",
            maxReward = "6000"),
        // Chase-style percentage cash back, online only.
        Case("10% cash back", "Earn 10% cash back, up to $15.", "Valid online only.", percent = "10", maxReward = "15",
            channel = PurchaseChannel.ONLINE),
        // Chase-style fixed cash back on a purchase of at least an amount, in store only.
        Case("$5 cash back on a purchase of $25 or more", null, "In-store only. One-time use.", fixed = "5", minimum = "25",
            scope = ThresholdScope.PER_TRANSACTION, uses = 1, channel = PurchaseChannel.IN_PERSON),
        // A minimum without a stated scope is LOW: per purchase or in total is unknown.
        Case("Spend $40 or more, get $8 back", null, null, fixed = "8", minimum = "40", confidence = ParseConfidence.LOW),
        // Two different rewards in one text conflict: LOW.
        Case("Spend $50 or more, get $10 back", "Spend $50 or more, get $15 back on a single purchase.", null, fixed = "10", minimum = "50",
            scope = ThresholdScope.PER_TRANSACTION, confidence = ParseConfidence.LOW),
        // Two different kinds of reward conflict: LOW.
        Case("5% cash back", "Spend $20 or more, get $2 back on a single purchase.", null, fixed = "2", minimum = "20",
            scope = ThresholdScope.PER_TRANSACTION, confidence = ParseConfidence.LOW),
        // Online and in-store restrictions together conflict: LOW.
        Case("10% back", null, "Valid online only. In-store only.", percent = "10", channel = null, confidence = ParseConfidence.LOW),
        // A percentage offer keeps its stated minimum spend (adversarial finding, 2026-12-12).
        Case("Get 10% back on a single purchase of \$100 or more, up to a total of \$30.", null, null, percent = "10", minimum = "100",
            scope = ThresholdScope.PER_TRANSACTION, maxReward = "30"),
        // A minimum with no stated scope stays LOW for a percentage offer too.
        Case("Spend \$100 or more, get 10% back", null, null, percent = "10", minimum = "100", confidence = ParseConfidence.LOW),
        // A per-dollar points offer keeps its minimum.
        Case("Spend \$50 or more and earn +3 Membership Rewards points per eligible dollar", null, null, perDollar = "3", minimum = "50",
            confidence = ParseConfidence.LOW),
        // A cap on qualifying spend is converted to the reward it allows: 5% of \$500 = \$25.
        Case("Get 5% back on up to \$500 of purchases", null, null, percent = "5", maxReward = "25"),
        // "or more" that no pattern read may hide a threshold: never HIGH.
        Case("10% back when you buy two or more items", null, null, percent = "10", confidence = ParseConfidence.LOW),
    )

    @Test
    fun documentedPhrasingsAreReadWithTheirConfidence() {
        cases.forEach { case ->
            val r = OfferTermsReader.read(case.title, case.description, case.terms)
            val label = case.title
            assertEquals(label, case.fixed?.let(::d), r.fixedAmount)
            assertEquals(label, case.percent?.let(::d), r.percent)
            assertEquals(label, case.points?.let(::d), r.points)
            assertEquals(label, case.perDollar?.let(::d), r.pointsPerDollar)
            assertEquals(label, case.minimum?.let(::d), r.minimumSpend)
            assertEquals(label, case.scope, r.thresholdScope)
            assertEquals(label, case.maxReward?.let(::d), r.maxReward)
            assertEquals(label, case.uses, r.maxUses)
            assertEquals(label, case.channel, r.channel)
            assertEquals(label, case.confidence, r.confidence)
        }
    }

    @Test
    fun unreadableTextIsUnparsedAndNeverThrows() {
        for (text in listOf("", "   ", "Enjoy our new menu", "Get double points", "Save big this weekend", "Get 150% back",
            "Spend \$ or more, get \$ back", "x".repeat(40_000))) {
            val r = OfferTermsReader.read(text, null, null)
            assertEquals(text.take(40), ParseConfidence.UNPARSED, r.confidence)
            assertNull(r.fixedAmount)
            assertNull(r.percent)
        }
    }
}
