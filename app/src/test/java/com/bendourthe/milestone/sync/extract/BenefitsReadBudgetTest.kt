package com.bendourthe.milestone.sync.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drives [BenefitsReadBudget] through simulated reads on a fake clock, the way `HeadlessWebViewBenefitsSource` calls it
 * (ADR-0008, 2026-11-12 and 2026-12-12 clarifications): each card's Rewards page decides whether that card may open
 * its second page, which is an activity page, a view-all page, or none.
 */
class BenefitsReadBudgetTest {
    private enum class Second { ACTIVITY, VIEW_ALL, NONE }

    private data class Outcome(val endAt: Long, val opened: List<Boolean>, val unread: Int)

    /**
     * [firstPageMs] and [secondPageMs] are how long each page would take if nothing cut it; a page never runs past
     * its kind's maximum (20 s) or the timeout the budget gives it. [opened] is, per card read, whether its second page
     * was allowed (a card with no second page reports false).
     */
    private fun simulate(budgetMs: Long, startAt: Long, firstPageMs: Long, secondPageMs: Long, kinds: List<Second>): Outcome {
        val budget = BenefitsReadBudget(deadlineAt = budgetMs - SCRIPT_MARGIN_MS)
        var now = startAt
        val opened = mutableListOf<Boolean>()
        kinds.forEachIndexed { index, kind ->
            if (index > 0 && !budget.allowsNewCard(now)) return Outcome(now, opened, kinds.size - index)
            val cardsAfter = kinds.size - index - 1
            val second = when (kind) {
                Second.ACTIVITY -> budget.allowsActivityPage(now, cardsAfter)
                Second.VIEW_ALL -> budget.allowsViewAllPage(now, cardsAfter)
                Second.NONE -> false
            }
            now += minOf(firstPageMs, PAGE_CAP_MS, budget.pageTimeoutMs(now))
            if (second) now += minOf(secondPageMs, PAGE_CAP_MS, budget.pageTimeoutMs(now))
            opened += second
        }
        return Outcome(now, opened, 0)
    }

    @Test
    fun aTermsPageStartsOnlyWithAWholePageLeftAndProgressBudgetsAreUnchanged() {
        val budget = BenefitsReadBudget(100_000L)
        assertTrue(budget.allowsTermsPage(100_000L - BenefitsReadBudget.TERMS_PAGE_RESERVE_MS))
        assertFalse(budget.allowsTermsPage(100_000L - BenefitsReadBudget.TERMS_PAGE_RESERVE_MS + 1))
        // The v0.8.1 sizing: the terms tier only uses what is left after every card, so these stay the same.
        assertEquals(120_000L, BenefitsReadBudget.totalMs(1))
        assertEquals(5 * 50_000L + 4_000L, BenefitsReadBudget.totalMs(5))
        assertEquals(8 * 60_000L, BenefitsReadBudget.totalMs(10))
    }

    @Test
    fun aSizedFiveCardReadOpensEverySecondPageAtMeasuredSpeeds() {
        // Live diagnostics: about 6 s for the card list, at most 12.4 s per page.
        val kinds = listOf(Second.ACTIVITY, Second.VIEW_ALL, Second.ACTIVITY, Second.NONE, Second.VIEW_ALL)
        val budgetMs = BenefitsReadBudget.totalMs(kinds.size)
        val outcome = simulate(budgetMs, startAt = 6_000, firstPageMs = 12_400, secondPageMs = 12_400, kinds = kinds)
        assertEquals(listOf(true, true, true, false, true), outcome.opened)
        assertEquals(0, outcome.unread)
        assertTrue("ended at ${outcome.endAt}", outcome.endAt <= budgetMs - SCRIPT_MARGIN_MS)
    }

    @Test
    fun underTimePressureViewAllPagesAreCutBeforeActivityPagesAndEveryCardKeepsItsFirstPage() {
        val kinds = listOf(Second.VIEW_ALL, Second.ACTIVITY, Second.VIEW_ALL, Second.ACTIVITY, Second.VIEW_ALL)
        val outcome = simulate(budgetMs = 120_000, startAt = 6_000, firstPageMs = 10_000, secondPageMs = 15_000, kinds = kinds)
        // The early view-all pages go, the activity pages stay, and the last card, which then fits, keeps its list.
        assertEquals(listOf(false, true, false, true, true), outcome.opened)
        assertEquals("every card keeps its first page", 0, outcome.unread)
        assertTrue("ended at ${outcome.endAt}", outcome.endAt <= 120_000 - SCRIPT_MARGIN_MS)
    }

    @Test
    fun atAnyMomentAViewAllPageNeedsMoreTimeThanAnActivityPage() {
        val budget = BenefitsReadBudget(deadlineAt = 300_000)
        for (now in 0L..300_000L step 1_000L) for (cardsAfter in 0..10) {
            if (budget.allowsViewAllPage(now, cardsAfter)) assertTrue("now=$now after=$cardsAfter", budget.allowsActivityPage(now, cardsAfter))
        }
    }

    @Test
    fun aCutIsDecidedPerCardAndNeverSticks() {
        val budget = BenefitsReadBudget(deadlineAt = 100_000)
        assertFalse(budget.allowsActivityPage(now = 20_000, cardsAfter = 4))
        assertTrue("a later card that fits keeps its page", budget.allowsActivityPage(now = 30_000, cardsAfter = 0))
        assertFalse(budget.allowsViewAllPage(now = 20_000, cardsAfter = 4))
        assertTrue(budget.allowsViewAllPage(now = 30_000, cardsAfter = 0))
    }

    @Test
    fun aDeadlineAlreadyPastStartsNoCardAndOpensNoSecondPage() {
        val budget = BenefitsReadBudget(deadlineAt = 1_000)
        assertFalse(budget.allowsNewCard(now = 5_000))
        assertFalse(budget.allowsActivityPage(now = 5_000, cardsAfter = 0))
        assertFalse(budget.allowsViewAllPage(now = 5_000, cardsAfter = 0))
        val outcome = simulate(budgetMs = 3_000, startAt = 5_000, firstPageMs = 5_000, secondPageMs = 5_000, kinds = List(3) { Second.ACTIVITY })
        assertEquals("only the card already on screen is attempted", 2, outcome.unread)
        assertEquals(listOf(false), outcome.opened)
    }

    @Test
    fun theTotalBudgetIsSizedFromTheCardCountWithinItsLimits() {
        assertEquals("no stored list counts as one card", BenefitsReadBudget.MIN_TOTAL_MS, BenefitsReadBudget.totalMs(0))
        assertEquals(BenefitsReadBudget.MIN_TOTAL_MS, BenefitsReadBudget.totalMs(-3))
        assertEquals(BenefitsReadBudget.MIN_TOTAL_MS, BenefitsReadBudget.totalMs(1))
        assertEquals(5 * 50_000L + 4_000L, BenefitsReadBudget.totalMs(5))
        assertEquals("the hard limit", 8 * 60_000L, BenefitsReadBudget.totalMs(10))
        assertEquals(BenefitsReadBudget.MAX_TOTAL_MS, BenefitsReadBudget.totalMs(1_000))
    }

    @Test
    fun aPageTimeoutNeverPassesTheDeadlineOrTheMaximum() {
        val budget = BenefitsReadBudget(deadlineAt = 100_000)
        assertEquals(BenefitsReadBudget.MAX_PAGE_MS, budget.pageTimeoutMs(now = 0))
        assertEquals(8_000L, budget.pageTimeoutMs(now = 90_000))
        assertEquals(1_000L, budget.pageTimeoutMs(now = 99_500))
    }

    private companion object {
        const val SCRIPT_MARGIN_MS = 2_000L
        const val PAGE_CAP_MS = 20_000L
    }
}
