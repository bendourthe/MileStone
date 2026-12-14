package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Counts Amex tracker rows with amounts in the private captures, mirroring how `extract.js` reads a tracker's amount
 * fields (spent text, remaining text, progress maximum, and the membership badge fallback). The captures live only in
 * the gitignored `fixtures-private/` folder, so on CI every test here is a visible skip. Only counts are asserted or
 * printed; no title, amount, or card number is.
 */
class PrivateBenefitsFixturesTest {
    private val s = StaticCatalogRepository.AMEX_BENEFITS.selectors

    private fun page(name: String): Document? =
        javaClass.classLoader!!.getResource("$PRIVATE/$name")?.readText()?.let { Jsoup.parse(it, "https://global.americanexpress.com/") }

    /** The spent text as `extract.js` takes it: the spent field, else the amount a badge states was earned. */
    private fun spent(tracker: Element): String? = tracker.selectFirst(s.getValue("trackerSpent"))?.text()?.takeIf { it.isNotBlank() }
        ?: tracker.select(s.getValue("trackerBadge")).firstNotNullOfOrNull { BADGE.find(it.text())?.let { m -> "$" + m.groupValues[1] + m.groupValues[2] + " earned" } }

    private fun hasAmounts(tracker: Element): Boolean {
        val target = tracker.selectFirst("progress")?.attr("max")?.toDoubleOrNull()?.takeIf { it > 0 }
        return BenefitAmountParser.parse(spent(tracker)) != null ||
            BenefitAmountParser.parse(tracker.selectFirst(s.getValue("trackerRemaining"))?.text()) != null || target != null
    }

    /** Open trackers only: a finished tracker and the page's "Congratulations" summary may carry no amounts. */
    private fun openTrackers(doc: Document): List<Element> = doc.select(s.getValue("tracker")).filter { tracker ->
        val title = tracker.selectFirst(s.getValue("trackerHeading"))?.text().orEmpty()
        tracker.selectFirst(s.getValue("trackerDone")) == null && !title.startsWith("Congratulations")
    }

    @Test
    fun everyOpenTrackerInTheCapturesHasAmounts() {
        val present = CAPTURES.filter { page(it) != null }
        assumeTrue("no private Rewards or activity captures on this machine", present.isNotEmpty())
        present.forEach { name ->
            val open = openTrackers(page(name)!!)
            val withAmounts = open.count(::hasAmounts)
            println("$name: open trackers=${open.size} with amounts=$withAmounts")
            assertEquals("$name: open trackers without amounts", open.size, withAmounts)
        }
    }

    @Test
    fun theMembershipBadgeSuppliesTheAmountOnlyWhereTheSpentFieldIsMissing() {
        val doc = page("amex-activity-platinum.html")
        assumeTrue("no private Platinum activity capture on this machine", doc != null)
        val trackers = doc!!.select(s.getValue("tracker"))
        val badgeOnly = trackers.count { it.selectFirst(s.getValue("trackerSpent")) == null && spent(it) != null }
        assertTrue("the capture has a membership credit read from its badge", badgeOnly >= 1)
        // A tracker that has its own spent field never takes a badge's text.
        trackers.filter { it.selectFirst(s.getValue("trackerSpent")) != null }.forEach {
            assertEquals(it.selectFirst(s.getValue("trackerSpent"))!!.text(), spent(it))
        }
    }

    private companion object {
        const val PRIVATE = "fixtures-private"
        /** The same pattern as `readTracker` in `extract.js`. */
        val BADGE = Regex("^earned\\b[^$]{0,60}\\$\\s?(\\d{1,3}(?:,\\d{3})*|\\d+)(\\.\\d{2})?(?![\\d.,]*[kKmMbB]\\b)", RegexOption.IGNORE_CASE)
        val CAPTURES = listOf(
            "amex-rewards-platinum.html", "amex-activity-platinum.html",
            "amex-rewards-business-platinum.html", "amex-activity-business-platinum.html",
            "amex-rewards-hilton-surpass.html", "amex-rewards-delta-gold.html",
        )
    }
}
