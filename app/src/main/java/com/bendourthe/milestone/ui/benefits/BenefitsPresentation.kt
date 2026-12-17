package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.domain.Benefit
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.BenefitsSort
import java.time.LocalDate
import com.bendourthe.milestone.domain.BenefitsCategory
import java.util.Locale

data class PresentedBenefit(val benefit: Benefit, val enrollmentSource: Benefit?, val sourceTitles: List<String> = listOf(benefit.title),
    /** Every stored row shown as this item: its own key, then any listed row folded into it. */
    val sourceKeys: List<String> = listOf(benefit.stableKey))

/** Pure display transformation. Callers keep the original rows for sync, reminders, and count verification. */
object BenefitsPresentation {
    /** Bracketed asides such as "(formerly known as the Hotel Credit)" never decide a match. */
    private val aside = Regex("\\([^)]*\\)")
    private val amount = Regex("\\$\\s*\\d[\\d,]*(?:\\.\\d{1,2})?")
    private val punctuation = Regex("[^\\p{L}\\p{N}]+")
    private val descriptor = Regex("\\b(?:the|statement|credits?|benefits?)\\b")
    /** Enrollment wording some pages add to a title ("Enrollment Required", "Enroll now", "Enrolled"). */
    private val enrollment = Regex("\\b(?:enrollment required|enrollment|enroll now|enrolled|enroll)\\b")
    private val spaces = Regex("\\s+")
    private val creditWord = Regex("\\bcredits?\\b")

    /**
     * The key a listed credit and its tracker share: case, punctuation, bracketed asides, dollar amounts, "statement
     * credit" and "benefit" wording, and enrollment wording are ignored. Diagnostics use the same key so they cannot disagree.
     */
    internal fun matchTitle(title: String): String = title.lowercase(Locale.ROOT)
        .replace(aside, " ").replace(amount, " ").replace(punctuation, " ").replace(enrollment, " ").replace(descriptor, " ").replace(spaces, " ").trim()

    fun category(benefit: Benefit): BenefitsCategory {
        val title = benefit.title.lowercase(Locale.ROOT)
        if ("welcome" in title || "new cardmember" in title || "new card member" in title) return BenefitsCategory.WELCOME_BONUS
        return when (benefit.section) {
            BenefitSection.CREDIT_EARNED -> BenefitsCategory.CREDITS
            BenefitSection.SPEND_PROGRESS -> BenefitsCategory.SPEND_TRACKERS
            BenefitSection.COMPLETED -> when {
                "credit" in title || "cash" in title -> BenefitsCategory.CREDITS
                "spend" in title -> BenefitsCategory.SPEND_TRACKERS
                else -> BenefitsCategory.OTHER
            }
            BenefitSection.OTHER -> BenefitsCategory.OTHER
            // A list entry without a tracker (Chase lists every credit this way) is a credit when its name says so.
            BenefitSection.LISTED -> if (creditWord.containsMatchIn(title)) BenefitsCategory.CREDITS else BenefitsCategory.OTHER
        }
    }

    fun visible(benefits: List<Benefit>): List<Benefit> = presented(benefits).map { it.benefit }

    fun presented(benefits: List<Benefit>): List<PresentedBenefit> {
        val result = benefits.filter { it.section != BenefitSection.LISTED }.map { PresentedBenefit(it, it.takeIf { row -> row.enrollment != null }) }.toMutableList()
        val trackers = result.map { it.benefit }.filter { it.section != BenefitSection.OTHER }.groupBy { matchTitle(it.title) }
        val listedRows = benefits.filter { it.section == BenefitSection.LISTED }
        fun candidates(listed: Benefit): List<Benefit> {
            val title = matchTitle(listed.title)
            return if (title.isBlank()) emptyList() else trackers[title].orEmpty().filter { tracker ->
                listed.cardKey == tracker.cardKey &&
                    (listed.periodLabel.isNullOrBlank() || listed.periodLabel == tracker.periodLabel)
            }
        }
        listedRows.forEach { listed ->
            // A generic listed benefit cannot identify which of several trackers/periods it belongs to. Listed rows that
            // share one title key are the same credit listed twice, so they all fold into its single tracker.
            val tracker = candidates(listed).singleOrNull()
            if (tracker == null) {
                result += PresentedBenefit(listed, listed.takeIf { it.enrollment != null })
            } else {
                val index = result.indexOfFirst { it.benefit.stableKey == tracker.stableKey && it.benefit.cardKey == tracker.cardKey }
                val previous = result[index]
                val current = previous.benefit
                // Conflicting enrollment marks are evidence of ambiguity, not permission to hide a row.
                if (current.enrollment != null && listed.enrollment != null && current.enrollment != listed.enrollment) {
                    result += PresentedBenefit(listed, listed.takeIf { it.enrollment != null })
                } else {
                    result[index] = PresentedBenefit(current.copy(
                        enrollment = current.enrollment ?: listed.enrollment,
                        description = listOfNotNull(current.description, listed.description).distinct()
                            .joinToString("\n\n").ifEmpty { null },
                    ), previous.enrollmentSource ?: listed.takeIf { it.enrollment != null },
                        (previous.sourceTitles + listed.title).distinct(), previous.sourceKeys + listed.stableKey)
                }
            }
        }
        return result
    }

    /**
     * The shown item a stored key opens, as the card page presents it: any source key of a merged item matches. When the
     * period moved on (a monthly credit's new month), the same benefit under another period matches if exactly one does.
     */
    fun resolve(benefits: List<Benefit>, key: String): Benefit? {
        val shown = presented(benefits)
        shown.firstOrNull { key in it.sourceKeys }?.let { return it.benefit }
        val wanted = key.split(KEY_SEPARATOR).takeIf { it.size == KEY_PARTS } ?: return null
        fun samePlace(other: String) = other.split(KEY_SEPARATOR).let { parts ->
            parts.size == KEY_PARTS && parts[0] == wanted[0] && parts[1] == wanted[1] && parts[2] == wanted[2] && parts[4] == wanted[4]
        }
        return shown.filter { item -> item.sourceKeys.any(::samePlace) }.singleOrNull()?.benefit
    }

    /** A stable key's parts: program, card, identity, period, position (`assignBenefitKeys`). */
    private const val KEY_SEPARATOR = '\u001F'
    private const val KEY_PARTS = 5

    fun groups(benefits: List<Benefit>, completedLast: Boolean, sort: BenefitsSort = BenefitsSort.NAME_ASC): Map<BenefitsCategory, List<Benefit>> {
        val visible = visible(benefits)
        val byName = compareBy<Benefit> { it.title.lowercase(Locale.ROOT) }
        val selected = when (sort) {
            BenefitsSort.NAME_ASC -> byName
            BenefitsSort.NAME_DESC -> compareByDescending { it.title.lowercase(Locale.ROOT) }
            BenefitsSort.DEADLINE -> compareBy<Benefit, LocalDate?>(nullsLast()) { it.periodEnd }.then(byName)
            BenefitsSort.REMAINING -> compareBy<Benefit, Long?>(nullsLast(reverseOrder<Long>())) { it.remainingCents }.then(byName)
        }
        val ordering = compareBy<Benefit> { if (completedLast && it.completed) 1 else 0 }.then(selected).thenBy { it.stableKey }
        return BenefitsCategory.entries.associateWith { group -> visible.filter { category(it) == group }.sortedWith(ordering) }
    }
}
