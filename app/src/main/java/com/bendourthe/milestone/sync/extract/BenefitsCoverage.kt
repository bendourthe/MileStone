package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.Benefit
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.BenefitsCategory
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.ui.benefits.BenefitsPresentation

/** The page a card's read opened after its first page, if any. */
enum class SecondPageKind { ACTIVITY, VIEW_ALL, NONE }

/** What happened to that second page: [CUT_BY_BUDGET] when the read's time budget skipped it. */
enum class SecondPageOutcome { READ, CUT_BY_BUDGET, FAILED, NONE }

/**
 * Count-only coverage of one card's benefits read, for the debug diagnostics log (tag `MileStoneBenefits`). Its only
 * text field is the program id; every other field is a count, a position, a counter, or an enum, so card digits,
 * names, titles, and amounts cannot reach the log through it.
 *
 * Credits are counted the way the Benefits screen shows them: the read's rows go through
 * [BenefitsPresentation.presented], so a listed credit counts as unmatched exactly when the screen would show it
 * without its tracker.
 */
data class BenefitsCoverage(
    val programId: String,
    val cardPosition: Int,
    val readCounter: Int,
    val rows: Int,
    val listedRows: Int,
    val trackerRows: Int,
    val credits: Int,
    val creditsWithoutAmounts: Int,
    val unmatchedListedCredits: Int,
    val secondPageKind: SecondPageKind,
    val secondPageOutcome: SecondPageOutcome,
) {
    fun toLogLine(): String =
        "$programId coverage: read=$readCounter card=$cardPosition rows=$rows listed=$listedRows trackers=$trackerRows " +
            "credits=$credits noAmounts=$creditsWithoutAmounts unmatched=$unmatchedListedCredits " +
            "second=${secondPageKind.name} secondOutcome=${secondPageOutcome.name}"

    companion object {
        /** Placeholder card for the display pass; never logged, and every row of one call shares it. */
        private const val PLACEHOLDER_DIGITS = "0000"

        /** Coverage of one card's [drafts]; an empty list reports zeros. */
        fun of(
            programId: String,
            cardPosition: Int,
            readCounter: Int,
            drafts: List<BenefitDraft>,
            secondPageKind: SecondPageKind,
            secondPageOutcome: SecondPageOutcome,
        ): BenefitsCoverage {
            val key = CardKey(programId, PLACEHOLDER_DIGITS)
            val rows = drafts.mapIndexed { index, draft ->
                Benefit(key, "row$index", draft.section, index, draft.title, draft.earnedCents, draft.remainingCents,
                    draft.targetCents, draft.periodLabel, draft.periodEnd, draft.periodLength, draft.completed, enrollment = draft.enrollment)
            }
            val credits = BenefitsPresentation.presented(rows).map { it.benefit }
                .filter { BenefitsPresentation.category(it) == BenefitsCategory.CREDITS }
            return BenefitsCoverage(
                programId = programId,
                cardPosition = cardPosition,
                readCounter = readCounter,
                rows = drafts.size,
                listedRows = drafts.count { it.section == BenefitSection.LISTED },
                trackerRows = drafts.count { it.section != BenefitSection.LISTED },
                credits = credits.size,
                // A completed credit shows a full bar on screen, so only open credits without amounts count here.
                creditsWithoutAmounts = credits.count { !it.completed && it.earnedCents == null && it.remainingCents == null && it.targetCents == null },
                unmatchedListedCredits = credits.count { it.section == BenefitSection.LISTED },
                secondPageKind = secondPageKind,
                secondPageOutcome = secondPageOutcome,
            )
        }

        /**
         * The second page as one Amex page message shows it. [page] is the message's page kind, [next] is `viewAll`
         * when a Rewards page is about to open its view-all page, and [ready] is the page's count-only diagnostics.
         * [activityAllowed] and [viewAllAllowed] are what the budget allowed when this card's Rewards page started.
         */
        fun secondPageOf(
            page: String,
            next: String?,
            ready: PageDiagnostics?,
            activityAllowed: Boolean,
            viewAllAllowed: Boolean,
        ): Pair<SecondPageKind, SecondPageOutcome> = when {
            page == "activity" -> SecondPageKind.ACTIVITY to SecondPageOutcome.READ
            page == "viewAll" -> SecondPageKind.VIEW_ALL to SecondPageOutcome.READ
            // The view-all page is opening now; its own message (or its failure) settles the outcome.
            next == "viewAll" -> SecondPageKind.VIEW_ALL to SecondPageOutcome.NONE
            ready?.activityLink == true -> SecondPageKind.ACTIVITY to
                if (activityAllowed) SecondPageOutcome.NONE else SecondPageOutcome.CUT_BY_BUDGET
            ready?.viewAllLink == true -> SecondPageKind.VIEW_ALL to
                if (viewAllAllowed) SecondPageOutcome.NONE else SecondPageOutcome.CUT_BY_BUDGET
            else -> SecondPageKind.NONE to SecondPageOutcome.NONE
        }
    }
}
