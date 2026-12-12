package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Independently calculated purchase cases (plan v0.8.0 T011). Expected values are worked out by hand in each test's
 * comment, never copied from the implementation. Every card, rate and offer here is synthetic.
 */
class PurchaseRecommendationTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val now = 1_800_000_000_000L
    private fun d(text: String) = BigDecimal(text)

    private fun query(amount: String, category: String? = "dining", channel: PurchaseChannel? = PurchaseChannel.IN_PERSON, currency: String = "USD") =
        PurchaseQuery(d(amount), currency, category, channel, today, now, revision = 1)

    private fun rule(category: String, rate: String, cap: EarnCap? = null, channel: PurchaseChannel = PurchaseChannel.ANY, activation: Boolean? = null) =
        EarnRule(category, d(rate), channel, cap, activation, emptyList(), null, null)

    private fun product(id: String, vararg rules: EarnRule, reviewed: LocalDate = today, currency: String = "USD", coverage: RuleCoverage = RuleCoverage.REVIEWED) =
        CardProductRecord(id, "us.synthetic", "US", id, emptyList(), CardSegment.PERSONAL, ProductStatus.CURRENT, "synthetic.program", currency,
            null, coverage, rules.toList(), listOf(SourceRef("https://cards.example.com/$id", reviewed)), RecordReview(reviewed, "publisher"), null)

    private val points = RewardProgram("synthetic.points", "Points", RewardUnit.POINTS, null, null, null)
    private val cash = RewardProgram("synthetic.cash", "Cash", RewardUnit.CASH, "USD", null, null)

    private fun card(n: Int, product: CardProductRecord, program: RewardProgram, unitValue: String? = null, offers: List<OfferInput> = emptyList(),
                     capUsage: List<CapUsage> = emptyList(), overrides: List<UserRule> = emptyList(), label: String = "Card $n") = CardCandidate(
        OwnedCardRef.Manual(ManualCardId("00000000-0000-4000-8000-00000000000$n")), label, product, program, null,
        CardAssumptions(unitValue?.let(::d), overrides, capUsage, 1, 0), offers,
    )

    private fun offer(fixed: String? = null, percent: String? = null, minimum: String? = null, scope: ThresholdScope? = ThresholdScope.PER_TRANSACTION,
                      state: OfferState = OfferState.ADDED, prior: String? = null, confirmedAgoMs: Long? = 60_000, remaining: Int? = 1,
                      confidence: ParseConfidence = ParseConfidence.HIGH, end: Long? = today.toEpochDay() + 30, maxReward: String? = null) = OfferInput(
        "o1", true, state, fixed?.let(::d), percent?.let(::d), null, minimum?.let(::d), scope, prior?.let(::d), maxReward?.let(::d), remaining,
        null, null, end, confirmedAgoMs?.let { now - it }, confidence,
    )

    private val cardA get() = card(1, product("a", rule("base", "1"), rule("dining", "3")), points, unitValue = "0.015")
    private fun cardB(vararg offers: OfferInput) = card(2, product("b", rule("base", "0.02")), cash, offers = offers.toList())

    @Test
    fun theSeedingReportExampleAt100() {
        // A: 100 x 3 points x $0.015 = $4.50. B: 100 x 2% = $2.00, plus a confirmed $10 credit after $75 = $12.00.
        val result = PurchaseRecommendation.compare(query("100"), listOf(cardA, cardB(offer(fixed = "10", minimum = "75"))))
        assertEquals(listOf("Card 2", "Card 1"), result.estimates.map { it.label })
        assertEquals(d("12.00"), result.estimates[0].confirmedValue)
        assertEquals(d("4.50"), result.estimates[1].confirmedValue)
        assertEquals("Card 2", result.winner!!.label)
        assertEquals(EstimateStatus.CONFIRMED, result.winner!!.status)
    }

    @Test
    fun theSeedingReportExampleAt74HasNoFixedCredit() {
        // B: 74 x 2% = $1.48; 74 is below the $75 per-purchase minimum, so the credit adds $0. A: 74 x 3 x 0.015 = $3.33.
        val result = PurchaseRecommendation.compare(query("74"), listOf(cardA, cardB(offer(fixed = "10", minimum = "75"))))
        val b = result.estimates.single { it.label == "Card 2" }
        assertEquals(d("1.48"), b.confirmedValue)
        assertEquals(d("0.00"), b.components.single { it.kind == ComponentKind.OFFER }.value)
        assertEquals("Card 1", result.winner!!.label)
        assertEquals(d("3.33"), result.winner!!.confirmedValue)
    }

    @Test
    fun spendingSplitsAtAKnownCap() {
        // Cap $500 at 4x, 1x after, $450 already used: $50 x 4 + $150 x 1 = 350 points x $0.01 = $3.50.
        val capped = product("c", rule("base", "1"), rule("dining", "4", EarnCap(d("500"), CapPeriod.QUARTER, d("1"))))
        val known = card(3, capped, points, "0.01", capUsage = listOf(CapUsage("dining", d("450"), null)))
        val estimate = PurchaseRecommendation.estimate(query("200"), known)
        assertEquals(d("3.50"), estimate.confirmedValue)
        assertEquals(EstimateStatus.CONFIRMED, estimate.status)

        // Unknown usage: shown as conditional, assuming nothing used: $200 x 4 x 0.01 = $8.00 possible, $0 confirmed.
        val unknown = PurchaseRecommendation.estimate(query("200"), card(3, capped, points, "0.01"))
        assertEquals(EstimateStatus.CONDITIONAL, unknown.status)
        assertEquals(d("0.00"), unknown.confirmedValue)
        assertEquals(d("8.00"), unknown.possibleValue)
        assertTrue(MissingInput.CAP_USAGE in unknown.missing)

        // Exhausted cap: $200 x 1 x 0.01 = $2.00.
        val exhausted = card(3, capped, points, "0.01", capUsage = listOf(CapUsage("dining", d("600"), null)))
        assertEquals(d("2.00"), PurchaseRecommendation.estimate(query("200"), exhausted).confirmedValue)
    }

    @Test
    fun missingValuationIsIncompleteAndZeroValuationIsZero() {
        val noValue = card(1, product("a", rule("base", "1"), rule("dining", "3")), points)
        val estimate = PurchaseRecommendation.estimate(query("100"), noValue)
        assertEquals(EstimateStatus.INCOMPLETE, estimate.status)
        assertNull(estimate.confirmedValue)
        assertEquals(d("300"), estimate.components.single().units)
        assertEquals(d("0.00"), PurchaseRecommendation.estimate(query("100"), card(1, product("a", rule("base", "1")), points, "0")).confirmedValue)
    }

    @Test
    fun currencyMismatchUnknownRulesAndMissingBaseAreIncomplete() {
        val cad = card(4, product("d", rule("base", "1"), currency = "CAD"), points, "0.01")
        assertTrue(MissingInput.CURRENCY_MATCH in PurchaseRecommendation.estimate(query("100"), cad).missing)
        val unknown = card(5, product("e", coverage = RuleCoverage.UNKNOWN), points, "0.01")
        assertTrue(MissingInput.CARD_RULES in PurchaseRecommendation.estimate(query("100"), unknown).missing)
        val partial = card(6, product("f", rule("groceries", "2"), coverage = RuleCoverage.PARTIAL), points, "0.01")
        assertTrue(MissingInput.BASE_RATE in PurchaseRecommendation.estimate(query("100"), partial).missing)
        val comparison = PurchaseRecommendation.compare(query("100"), listOf(cad, unknown, partial))
        assertNull(comparison.winner)
    }

    @Test
    fun anUnknownCategoryAsksForContextAndUsesOnlyTheBase() {
        // Base only: 100 x 1 x 0.015 = $1.50, conditional because the category is unknown.
        val estimate = PurchaseRecommendation.estimate(query("100", category = null), cardA)
        assertEquals(d("1.50"), estimate.possibleValue)
        assertEquals(EstimateStatus.CONDITIONAL, estimate.status)
        assertTrue(MissingInput.CATEGORY in PurchaseRecommendation.compare(query("100", category = null), listOf(cardA)).requests)
    }

    @Test
    fun freshnessBoundariesDecideWhetherEarningIsConfirmed() {
        val day30 = card(1, product("a", rule("base", "1"), reviewed = today.minusDays(30)), points, "0.01")
        val day31 = card(1, product("a", rule("base", "1"), reviewed = today.minusDays(31)), points, "0.01")
        assertEquals(EstimateStatus.CONFIRMED, PurchaseRecommendation.estimate(query("100"), day30).status)
        val stale = PurchaseRecommendation.estimate(query("100"), day31)
        assertEquals(EstimateStatus.CONDITIONAL, stale.status)
        assertEquals(d("0.00"), stale.confirmedValue)
        assertEquals(d("1.00"), stale.possibleValue)
    }

    @Test
    fun channelAndActivationConditionsAreHonored() {
        val portal = card(1, product("p", rule("base", "1"), rule("dining", "5", channel = PurchaseChannel.ONLINE)), points, "0.01")
        // In person: the online-only 5x does not apply; base 100 x 1 x 0.01 = $1.00.
        assertEquals(d("1.00"), PurchaseRecommendation.estimate(query("100"), portal).confirmedValue)
        // Channel unknown: 5x is possible but conditional.
        val unknown = PurchaseRecommendation.estimate(query("100", channel = null), portal)
        assertEquals(d("5.00"), unknown.possibleValue)
        assertTrue(MissingInput.CHANNEL in unknown.missing)
        val activation = card(1, product("q", rule("base", "1"), rule("dining", "5", activation = true)), points, "0.01")
        assertEquals(EstimateStatus.CONDITIONAL, PurchaseRecommendation.estimate(query("100"), activation).status)
    }

    @Test
    fun offersCountOnlyWhenAddedFreshReadableAndQualifying() {
        fun offerValue(o: OfferInput) = PurchaseRecommendation.estimate(query("100"), cardB(o)).confirmedValue
        // Base alone is $2.00; a qualifying confirmed $10 offer makes $12.00.
        assertEquals(d("12.00"), offerValue(offer(fixed = "10", minimum = "75")))
        for (state in listOf(OfferState.AVAILABLE, OfferState.DISCOVERED, OfferState.UNKNOWN)) {
            val estimate = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "75", state = state)))
            assertEquals(state.name, d("2.00"), estimate.confirmedValue)
            assertEquals(state.name, d("12.00"), estimate.possibleValue)
        }
        for (state in listOf(OfferState.EXPIRED, OfferState.REDEEMED, OfferState.INELIGIBLE)) {
            val estimate = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "75", state = state)))
            assertEquals(state.name, d("2.00"), estimate.possibleValue)
            assertEquals(state.name, 1, estimate.excludedOffers.size)
        }
        assertEquals(d("2.00"), offerValue(offer(fixed = "10", end = today.toEpochDay() - 1)))
        assertEquals(d("2.00"), offerValue(offer(fixed = "10", remaining = 0)))
        assertEquals(d("2.00"), offerValue(offer(fixed = "10", confidence = ParseConfidence.LOW)))
        assertEquals(d("2.00"), offerValue(offer(fixed = "10", confidence = ParseConfidence.UNPARSED)))
        assertEquals(d("2.00"), offerValue(offer(fixed = "10", remaining = null)))
    }

    @Test
    fun aBonusRuleWithConditionTextIsOnlyPossibleWhileTheBaseStaysConfirmed() {
        // 5% on entertainment only through the issuer's platform: the condition is text, so the bonus is possible only.
        val conditioned = rule("entertainment", "0.05").copy(exclusions = listOf("Issuer entertainment platform purchases"))
        val card = card(1, product("q", rule("base", "0.015").copy(exclusions = listOf("All other purchases")), conditioned), cash)
        val bonus = PurchaseRecommendation.estimate(query("200", category = "entertainment"), card)
        assertEquals(EstimateStatus.CONDITIONAL, bonus.status)
        assertEquals(d("0.00"), bonus.confirmedValue)
        assertEquals(d("10.00"), bonus.possibleValue)
        assertTrue(bonus.assumptions.any { it.startsWith("Applies only if: Issuer entertainment platform") })
        // The base rule's descriptive note does not block it: 200 x 1.5% = $3.00 confirmed.
        val base = PurchaseRecommendation.estimate(query("200", category = "groceries"), card)
        assertEquals(d("3.00"), base.confirmedValue)
        assertEquals(EstimateStatus.CONFIRMED, base.status)
    }

    @Test
    fun aPartlyReviewedCardFallsBackToItsBaseRateOnlyAsPossible() {
        // A rotating 5% grocery bonus was not captured, so groceries uses the 1% base but cannot be confirmed.
        val partial = card(1, product("f", rule("base", "0.01"), rule("dining", "0.03"), coverage = RuleCoverage.PARTIAL), cash)
        val estimate = PurchaseRecommendation.estimate(query("100", category = "groceries"), partial)
        assertEquals(EstimateStatus.CONDITIONAL, estimate.status)
        assertEquals(d("1.00"), estimate.possibleValue)
        assertEquals(d("0.00"), estimate.confirmedValue)
        // Its reviewed dining rule stays confirmed: 100 x 3% = $3.00.
        assertEquals(d("3.00"), PurchaseRecommendation.estimate(query("100", category = "dining"), partial).confirmedValue)
    }

    @Test
    fun onlyAConfirmedEstimateIsTheWinnerAndTheBestPossibleIsSeparate() {
        val stale = card(1, product("a", rule("base", "0.05"), reviewed = today.minusDays(40)), cash, label = "Stale")
        val noValue = card(2, product("b", rule("base", "3")), points, label = "No value")
        val result = PurchaseRecommendation.compare(query("100"), listOf(stale, noValue))
        assertNull(result.winner)
        assertEquals("Stale", result.bestPossible!!.label)
        assertEquals(d("5.00"), result.bestPossible!!.possibleValue)
    }

    @Test
    fun anOfferEndingTodayIsOnlyPossibleBecauseTheIssuerTimeZoneIsUnknown() {
        // The stored expiry is a calendar day; on that day the issuer's own deadline may already have passed.
        val estimate = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", end = today.toEpochDay())))
        assertEquals(d("2.00"), estimate.confirmedValue)
        assertEquals(d("12.00"), estimate.possibleValue)
        assertTrue(estimate.components.single { it.kind == ComponentKind.OFFER }.description.contains("time zone"))
    }

    @Test
    fun estimatesCarryTheTermsReviewDateAndTheOfferConfirmationTime() {
        val estimate = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "75")))
        assertEquals(today, estimate.termsReviewedOn)
        assertEquals(now - 60_000, estimate.components.single { it.kind == ComponentKind.OFFER }.confirmedEpochMs)
    }

    @Test
    fun offerConfirmationIsCurrentForExactly24Hours() {
        val day = PurchaseRecommendation.OFFER_CONFIRMATION_MS
        fun value(ago: Long?) = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", confirmedAgoMs = ago))).confirmedValue
        assertEquals(d("12.00"), value(day - 1))
        assertEquals(d("12.00"), value(day))
        assertEquals(d("2.00"), value(day + 1))
        assertEquals(d("2.00"), value(null))
        assertEquals(d("2.00"), value(-1))
    }

    @Test
    fun cumulativeThresholdsUseVerifiedPriorProgressOnly() {
        // $150 minimum over the campaign, $80 already spent: $80 + $100 reaches it, so the $10 counts: $12.00.
        assertEquals(d("12.00"), PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "150", scope = ThresholdScope.CUMULATIVE, prior = "80"))).confirmedValue)
        // $40 already spent: $140 does not reach $150: $2.00.
        assertEquals(d("2.00"), PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "150", scope = ThresholdScope.CUMULATIVE, prior = "40"))).possibleValue)
        // Unknown prior progress: possible but not confirmed.
        val unknown = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "150", scope = ThresholdScope.CUMULATIVE)))
        assertEquals(d("2.00"), unknown.confirmedValue)
        assertEquals(d("12.00"), unknown.possibleValue)
        assertTrue(MissingInput.OFFER_PROGRESS in unknown.missing)
        // Already qualified earlier: no incremental credit.
        val done = PurchaseRecommendation.estimate(query("100"), cardB(offer(fixed = "10", minimum = "150", scope = ThresholdScope.CUMULATIVE, prior = "200")))
        assertEquals(d("2.00"), done.possibleValue)
    }

    @Test
    fun percentageOffersRespectTheirMaximumReward() {
        // 10% of $100 = $10, capped at $5: $2.00 + $5.00 = $7.00.
        assertEquals(d("7.00"), PurchaseRecommendation.estimate(query("100"), cardB(offer(percent = "10", maxReward = "5"))).confirmedValue)
    }

    @Test
    fun knownFeesReduceValueAndUnknownFeesQualifyIt() {
        val withFee = cardB().copy(knownFee = d("3.00"))
        assertEquals(d("-1.00"), PurchaseRecommendation.estimate(query("100"), withFee).confirmedValue)
        assertEquals(EstimateStatus.CONDITIONAL, PurchaseRecommendation.estimate(query("100"), cardB().copy(feeUnknown = true)).status)
    }

    @Test
    fun userRatesReplaceLibraryRatesForThatCardOnly() {
        val overridden = card(1, product("a", rule("base", "1"), rule("dining", "3")), points, "0.015", overrides = listOf(UserRule("dining", d("5"))))
        assertEquals(d("7.50"), PurchaseRecommendation.estimate(query("100"), overridden).confirmedValue)
        assertEquals(d("4.50"), PurchaseRecommendation.estimate(query("100"), cardA).confirmedValue)
    }

    @Test
    fun equalValuesAreFlaggedAsATieInAStableOrder() {
        val one = card(1, product("a", rule("base", "0.02")), cash, label = "Beta")
        val two = card(2, product("b", rule("base", "0.02")), cash, label = "Alpha")
        val result = PurchaseRecommendation.compare(query("100"), listOf(one, two))
        assertEquals(listOf("Alpha", "Beta"), result.estimates.map { it.label })
        assertTrue(result.estimates.all { it.tied })
        assertNull(result.winner)
        assertEquals(result, PurchaseRecommendation.compare(query("100"), listOf(two, one)))
    }

    @Test
    fun roundingIsHalfEvenToTheMinorUnit() {
        // 0.125 x 1 x... : $12.5 at 1% = $0.125 -> $0.12 (half even); $13.5 at 1% = $0.135 -> $0.14.
        val onePercent = card(1, product("a", rule("base", "0.01")), cash)
        assertEquals(d("0.12"), PurchaseRecommendation.estimate(query("12.5"), onePercent).confirmedValue)
        assertEquals(d("0.14"), PurchaseRecommendation.estimate(query("13.5"), onePercent).confirmedValue)
        val jpy = card(1, product("y", rule("base", "0.01"), currency = "JPY"), cash.copy(currency = "JPY"))
        assertEquals(d("15"), PurchaseRecommendation.estimate(query("1500", currency = "JPY"), jpy).confirmedValue)
    }

    @Test
    fun invalidPurchasesAreRejectedBeforeCalculating() {
        for (amount in listOf("0", "-1", "1000000000.01", "1.0000001")) {
            assertTrue(amount, runCatching { PurchaseRecommendation.compare(query(amount), listOf(cardA)) }.exceptionOrNull() is InvalidPurchase)
        }
        assertTrue(runCatching { PurchaseRecommendation.compare(query("1", currency = "usd"), listOf(cardA)) }.exceptionOrNull() is InvalidPurchase)
        assertEquals(1, PurchaseRecommendation.compare(query("1000000000"), listOf(cardA)).estimates.size)
    }

    @Test
    fun anIneligibleOfferNeverIncreasesConfirmedValue() {
        // Metamorphic: for many amounts, adding an excluded or unconfirmed offer leaves confirmed value unchanged.
        val amounts = listOf("1", "9.99", "74.99", "75", "100", "1234.56", "999999")
        val noise = listOf(offer(fixed = "50", state = OfferState.EXPIRED), offer(fixed = "50", state = OfferState.AVAILABLE),
            offer(percent = "20", confidence = ParseConfidence.LOW), offer(fixed = "50", confirmedAgoMs = null))
        for (amount in amounts) {
            val plain = PurchaseRecommendation.estimate(query(amount), cardB()).confirmedValue
            for (o in noise) assertEquals("$amount ${o.state}", plain, PurchaseRecommendation.estimate(query(amount), cardB(o)).confirmedValue)
        }
    }

    @Test
    fun aLargerPurchaseNeverEarnsLessOnTheSameRules() {
        val capped = card(3, product("c", rule("base", "1"), rule("dining", "4", EarnCap(d("500"), CapPeriod.QUARTER, d("1")))), points, "0.01",
            capUsage = listOf(CapUsage("dining", d("100"), null)))
        val values = listOf("1", "100", "399.99", "400", "400.01", "1000").map { PurchaseRecommendation.estimate(query(it), capped).confirmedValue!! }
        assertEquals(values, values.sorted())
    }
}
