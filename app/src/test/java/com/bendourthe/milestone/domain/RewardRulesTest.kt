package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** The freshness contract for library rules (plan v0.8.0, 30 days after review, inside effective dates). */
class RewardRulesTest {
    private val reviewed = LocalDate.of(2026, 11, 1)
    private val rule = EarnRule("base", BigDecimal.ONE, PurchaseChannel.ANY, null, null, emptyList(), null, null)
    private val product = CardProductRecord(
        id = "us.northwind.stars", institutionId = "us.northwind", country = "US", name = "Stars", aliases = emptyList(),
        segment = CardSegment.PERSONAL, status = ProductStatus.CURRENT, rewardProgramId = "northwind.stars", currency = "USD",
        annualFee = null, coverage = RuleCoverage.REVIEWED, rules = listOf(rule),
        sources = listOf(SourceRef("https://cards.example.com", reviewed)), review = RecordReview(reviewed, "publisher"), legacy = null,
    )

    private fun on(days: Long) = RewardRules.freshness(product, rule, reviewed.plusDays(days))

    @Test
    fun aReviewIsCurrentThroughDayThirtyAndStaleFromDayThirtyOne() {
        assertEquals(RuleFreshness.CURRENT, on(0))
        assertEquals(RuleFreshness.CURRENT, on(29))
        assertEquals(RuleFreshness.CURRENT, on(30))
        assertEquals(RuleFreshness.STALE, on(31))
    }

    @Test
    fun aReviewDatedInTheFutureIsNotTrusted() {
        assertEquals(RuleFreshness.UNREVIEWED, on(-1))
    }

    @Test
    fun effectiveDatesBoundTheRuleOnBothSidesInclusively() {
        val dated = rule.copy(effectiveFrom = reviewed.plusDays(5), effectiveTo = reviewed.plusDays(10))
        fun at(days: Long) = RewardRules.freshness(product, dated, reviewed.plusDays(days))
        assertEquals(RuleFreshness.NOT_YET_EFFECTIVE, at(4))
        assertEquals(RuleFreshness.CURRENT, at(5))
        assertEquals(RuleFreshness.CURRENT, at(10))
        assertEquals(RuleFreshness.EXPIRED, at(11))
    }

    @Test
    fun unreviewedOrUnknownCoverageIsNeverCurrent() {
        assertEquals(RuleFreshness.UNREVIEWED, RewardRules.freshness(product.copy(review = null), rule, reviewed))
        assertEquals(RuleFreshness.UNREVIEWED, RewardRules.freshness(product.copy(coverage = RuleCoverage.UNKNOWN), rule, reviewed))
    }

    @Test
    fun aRateAboveItsCapThatExceedsTheCappedRateIsRejected() {
        val library = CardLibrary(
            1, reviewed,
            listOf(Institution("us.northwind", "Northwind", "US", null, null, emptyList(), null)),
            listOf(RewardProgram("northwind.stars", "Stars", RewardUnit.POINTS, null, "us.northwind", null)),
            listOf(SpendCategory("base", "Everything else"), SpendCategory("dining", "Dining")),
            listOf(product.copy(rules = listOf(rule, rule.copy(category = "dining", rate = BigDecimal(3), cap = EarnCap(BigDecimal(100), CapPeriod.MONTH, BigDecimal(4)))))),
        )
        val issues = CardLibraryValidator.validate(library)
        assertEquals(listOf("product us.northwind.stars rule dining: rate after cap exceeds the capped rate"), issues)
    }

    @Test
    fun cashBackNeedsACurrencyAndPointsMustNotHaveOne() {
        val base = CardLibrary(1, reviewed, emptyList(),
            listOf(RewardProgram("a.cash", "Cash", RewardUnit.CASH, null, null, null), RewardProgram("b.points", "Points", RewardUnit.POINTS, "USD", null, null)),
            listOf(SpendCategory("base", "Everything else")), emptyList())
        assertEquals(
            listOf("program a.cash: cash back needs an ISO 4217 currency", "program b.points: points and miles have no currency"),
            CardLibraryValidator.validate(base),
        )
    }
}
