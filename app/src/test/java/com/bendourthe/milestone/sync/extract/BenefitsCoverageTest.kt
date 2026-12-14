package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenefitsCoverageTest {
    private fun tracker(title: String, earned: Long? = 1_000, target: Long? = 5_000) =
        BenefitDraft(BenefitSection.CREDIT_EARNED, title, earned, null, target, null, completed = false)

    private fun listed(title: String) = BenefitDraft(BenefitSection.LISTED, title, null, null, null, null, completed = false)

    private fun diagnostics(activity: Boolean, viewAll: Boolean) =
        PageDiagnostics("rewards", 2, 0, 1_000, bottom = true, activityLink = activity, viewAllLink = viewAll, switched = false, reason = "stable")

    @Test
    fun `a card with no rows reports zeros`() {
        val coverage = BenefitsCoverage.of("amex", 1, 1, emptyList(), SecondPageKind.NONE, SecondPageOutcome.NONE)
        assertEquals(listOf(0, 0, 0, 0, 0, 0), with(coverage) { listOf(rows, listedRows, trackerRows, credits, creditsWithoutAmounts, unmatchedListedCredits) })
    }

    @Test
    fun `listed credits merge with their trackers and the rest count as unmatched`() {
        val drafts = listOf(
            tracker("Hotel Credit"),
            tracker("Airline Fee Credit", earned = null, target = null),
            tracker("Ride Credit", earned = null, target = null).copy(completed = true),
            listed("Hotel Credit"),
            listed("Streaming Credit"),
            listed("Lounge Access"),
        )
        val coverage = BenefitsCoverage.of("amex", 2, 7, drafts, SecondPageKind.VIEW_ALL, SecondPageOutcome.READ)
        assertEquals(6, coverage.rows)
        assertEquals(3, coverage.listedRows)
        assertEquals(3, coverage.trackerRows)
        // Hotel (merged), Airline Fee (no amounts), Ride (completed: a full bar on screen, so not counted as missing),
        // Streaming (listed, unmatched); Lounge Access is not a credit.
        assertEquals(4, coverage.credits)
        assertEquals(2, coverage.creditsWithoutAmounts)
        assertEquals(1, coverage.unmatchedListedCredits)
    }

    @Test
    fun `the log line holds only the program id, enum names, and integers`() {
        val drafts = listOf(tracker("Card ending 41007 Jane Doe \$300 Credit"), listed("Private Name Credit"))
        val line = BenefitsCoverage.of("amex", 3, 12, drafts, SecondPageKind.ACTIVITY, SecondPageOutcome.CUT_BY_BUDGET).toLogLine()
        val allowed = Regex("^amex coverage:( [a-zA-Z]+=([0-9]+|[A-Z_]+))+$")
        assertTrue(line, allowed.matches(line))
        assertFalse(line, "41007" in line || "Jane" in line || "300" in line || "Private" in line)
    }

    @Test
    fun `second page kind and outcome follow the page messages`() {
        assertEquals(SecondPageKind.ACTIVITY to SecondPageOutcome.READ, BenefitsCoverage.secondPageOf("activity", null, null, true, true))
        assertEquals(SecondPageKind.VIEW_ALL to SecondPageOutcome.READ, BenefitsCoverage.secondPageOf("viewAll", null, null, true, true))
        assertEquals(SecondPageKind.VIEW_ALL to SecondPageOutcome.NONE, BenefitsCoverage.secondPageOf("rewards", "viewAll", diagnostics(false, true), true, true))
        assertEquals(SecondPageKind.ACTIVITY to SecondPageOutcome.CUT_BY_BUDGET,
            BenefitsCoverage.secondPageOf("rewards", null, diagnostics(activity = true, viewAll = true), activityAllowed = false, viewAllAllowed = false))
        assertEquals(SecondPageKind.VIEW_ALL to SecondPageOutcome.CUT_BY_BUDGET,
            BenefitsCoverage.secondPageOf("rewards", null, diagnostics(activity = false, viewAll = true), activityAllowed = true, viewAllAllowed = false))
        assertEquals(SecondPageKind.NONE to SecondPageOutcome.NONE, BenefitsCoverage.secondPageOf("rewards", null, diagnostics(false, false), true, true))
        assertEquals(SecondPageKind.NONE to SecondPageOutcome.NONE, BenefitsCoverage.secondPageOf("rewards", null, null, false, false))
    }
}
