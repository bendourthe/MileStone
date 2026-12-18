package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.BenefitsDisplayPreferences
import com.bendourthe.milestone.domain.BenefitsReadState
import com.bendourthe.milestone.domain.Card
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.Enrollment
import com.bendourthe.milestone.domain.assignBenefitKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class BenefitsViewModelTest {
    @Test fun completionSummaryCountsBenefitsRatherThanRefreshTasks() {
        val tile = BenefitsViewModel.tile(card(now), listOf(credit("Completed credit", 0, done = true)), now, zone, locale)
        assertEquals("1 benefit completed", tile.completedLabel)
        val multiple = BenefitsViewModel.tile(card(now), listOf(credit("First", 0, done = true), credit("Second", 0, done = true)), now, zone, locale)
        assertEquals("2 benefits completed", multiple.completedLabel)
    }
    @Test fun aListOnlyRefreshDoesNotMakeSavedTrackersLookCurrent() {
        val card = card(now)
        val preferences = com.bendourthe.milestone.domain.BenefitsDisplayPreferences(readState =
            com.bendourthe.milestone.domain.BenefitsReadState(2, now, mapOf(BenefitSection.LISTED to 2L), card.benefitsReadGeneration))
        val saved = listOf(credit("Saved credit", 100))
        val note = "Spending and credit trackers were not updated."
        assertEquals(note, BenefitsViewModel.tile(card, saved, now, zone, locale, preferences).staleNote)
        assertEquals(note, BenefitsViewModel.page(card, saved, now, zone, locale, preferences).staleNote)
        val full = preferences.copy(readState = preferences.readState.copy(sections = BenefitSection.entries.associateWith { 2L }))
        assertNull(BenefitsViewModel.page(card, saved, now, zone, locale, full).staleNote)
        val staleMetadata = preferences.copy(readState = preferences.readState.copy(readEpochMs = now - 1))
        assertNull(BenefitsViewModel.page(card, saved, now, zone, locale, staleMetadata).staleNote)
    }
    private val zone = ZoneOffset.UTC
    private val locale = Locale.US
    private val now = LocalDate.of(2026, 11, 12).atStartOfDay(zone).toInstant().toEpochMilli()
    private val day = 24 * 60 * 60 * 1000L
    private val key = CardKey("amex", "71008")
    private val today = LocalDate.of(2026, 11, 12)

    private fun card(benefitsRead: Long?, listRead: Long? = benefitsRead) = Card("amex", "71008", "Platinum Card", 0, listRead, benefitsRead)

    private fun credit(title: String, left: Long?, end: LocalDate? = null, done: Boolean = false, label: String? = "Oct - Dec") =
        assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, title, 0, left, left, label, completed = done, periodEnd = end))).single()

    @Test fun creditProgressUsesKnownTargetAndRemainingWithoutInventingUnknownAmounts() {
        fun row(earned: Long?, left: Long?, target: Long?) = assignBenefitKeys(key, listOf(
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline fee credit", earned, left, target, "Annual", false))).single()
        val partial = BenefitsViewModel.item(row(null, 15_000, 20_000), locale)
        assertEquals(0.25f, partial.progress!!, 0.0001f)
        assertEquals("$50/$200", partial.amounts)
        assertEquals(0.25f, BenefitsViewModel.item(row(5_000, 15_000, null), locale).progress!!, 0.0001f)
        assertNull(BenefitsViewModel.item(row(null, null, null), locale).progress)
        assertNull(BenefitsViewModel.item(row(null, 25_000, 20_000), locale).progress)
    }

    @Test
    fun nextCreditIsTheOpenCreditEndingFirst() {
        val benefits = listOf(
            credit("Late", 5_000, LocalDate.of(2026, 12, 31)),
            credit("Soon", 1_500, LocalDate.of(2026, 11, 30)),
            credit("Used", 0, LocalDate.of(2026, 11, 15)),
            credit("Done", 2_000, LocalDate.of(2026, 11, 14), done = true),
        )
        assertEquals("Soon: \$15 left, ends Nov 30", BenefitsViewModel.nextCredit(benefits, today, locale))
    }

    @Test
    fun nextCreditFallsBackToThePeriodLabelOrSaysNone() {
        assertEquals("Shopping: \$50 left (Oct - Dec)", BenefitsViewModel.nextCredit(listOf(credit("Shopping", 5_000)), today, locale))
        assertEquals("No open credits", BenefitsViewModel.nextCredit(listOf(credit("Used", 0)), today, locale))
        assertEquals("No open credits", BenefitsViewModel.nextCredit(emptyList(), today, locale))
    }

    @Test
    fun aCreditWhosePeriodEndedIsNotTheNextCredit() {
        val benefits = listOf(credit("Ended", 1_000, LocalDate.of(2026, 10, 31)), credit("Current", 2_000, LocalDate.of(2026, 12, 31)))
        assertEquals("Current: \$20 left, ends Dec 31", BenefitsViewModel.nextCredit(benefits, today, locale))
        assertEquals("No open credits", BenefitsViewModel.nextCredit(benefits.take(1), today, locale))
    }

    @Test
    fun staleNoteForAFailedReadOrOldBenefitsOnly() {
        assertNull(BenefitsViewModel.staleNote(card(now - day), now, zone, locale))
        assertEquals("Not updated since Nov 2", BenefitsViewModel.staleNote(card(now - 10 * day), now, zone, locale))
        assertEquals("Benefits update incomplete. Last updated Nov 11", BenefitsViewModel.staleNote(card(now - day, listRead = now), now, zone, locale))
        assertEquals("Benefits not read yet", BenefitsViewModel.staleNote(card(null), now, zone, locale))
    }

    @Test
    fun itemsShowProgressAmountsPeriodAndNotes() {
        val spend = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge", 477_000, 7_023_000, 7_500_000, null, completed = false))).single()
        val item = BenefitsViewModel.item(spend, locale)
        assertEquals(0.0636f, item.progress!!, 0.0001f)
        assertEquals("\$4,770 spent · \$70,230 left", item.amounts)
        assertFalse(item.noReminder)
        // A finished spend goal filed under Completed (or Other) still counts spending, not earnings.
        val doneSpend = spend.copy(section = BenefitSection.COMPLETED, completed = true)
        assertEquals("\$4,770 spent · \$70,230 left", BenefitsViewModel.item(doneSpend, locale).amounts)

        val noAmounts = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.OTHER, "Mystery", null, null, null, null, completed = false))).single()
        BenefitsViewModel.item(noAmounts, locale).let {
            assertNull(it.progress)
            assertNull(it.amounts)
        }

        assertTrue(BenefitsViewModel.item(credit("Unknown period", 500, end = null), locale).noReminder)
        assertFalse(BenefitsViewModel.item(credit("Known period", 500, end = LocalDate.of(2026, 12, 31)), locale).noReminder)
        assertEquals("\$0/\$5.50", BenefitsViewModel.item(credit("Cents", 550).copy(earnedCents = null), locale).amounts)
    }

    @Test
    fun pageGroupsDisplayCategoriesWithoutLosingStoredDetails() {
        val drafts = listOf(
            BenefitDraft(BenefitSection.LISTED, "Purchase Protection", null, null, null, null, false, enrollment = Enrollment.ENROLLED, issuerKey = "pp"),
            BenefitDraft(BenefitSection.OTHER, "Other thing", null, null, null, null, false),
            BenefitDraft(BenefitSection.COMPLETED, "Done credit", 2_000, 0, 2_000, "Nov", true),
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Credit", 0, 5_000, 5_000, "Oct - Dec", false),
            BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge", 1, 9, 10, null, false),
        )
        val page = BenefitsViewModel.page(card(now), assignBenefitKeys(key, drafts), now, zone, locale)
        assertEquals(listOf("Welcome bonus", "Spending goals", "Credits", "Other"), page.sections.map { it.title })
        assertEquals("Enrolled", page.sections.last().items.single { it.title == "Purchase Protection" }.enrollment)
        assertEquals(5, page.sections.sumOf { it.items.size })
        assertTrue(page.sections.single { it.title == "Credits" }.items.any { it.title == "Done credit" && it.completed })
        assertEquals("…71008", page.digitsLabel)
    }

    @Test
    fun completedCreditsKeepFullProgressAndTheirKnownTargetWithoutChangingIssuerRows() {
        val original = credit("Example hotel credit", null, done = true).copy(earnedCents = null, targetCents = 20_000)
        val ui = BenefitsViewModel.item(original, locale)
        assertEquals(1f, ui.progress!!, 0f)
        assertEquals("\$200/\$200", ui.amounts)
        assertTrue(ui.inlineProgressAmounts)
        assertNull(original.earnedCents)
        assertNull(original.remainingCents)

        val titleOnly = original.copy(title = "\$200 Example Hotel Statement Credit Benefit", targetCents = null)
        assertEquals("\$200/\$200", BenefitsViewModel.item(titleOnly, locale).amounts)
        val unknown = titleOnly.copy(title = "Example Hotel Credit")
        assertEquals(1f, BenefitsViewModel.item(unknown, locale).progress!!, 0f)
        assertNull(BenefitsViewModel.item(unknown, locale).amounts)
        assertNull(BenefitsViewModel.item(titleOnly.copy(title = "\$200 Credit after \$500 spend"), locale).amounts)
        listOf("\$200.5 Credit", "\$1,00 Credit", "\$200.500 Credit").forEach { title ->
            assertNull(BenefitsViewModel.item(titleOnly.copy(title = title), locale).amounts)
        }
        assertEquals("\$200.50/\$200.50", BenefitsViewModel.item(titleOnly.copy(title = "\$200.50 Credit"), locale).amounts)
        assertNull(BenefitsViewModel.item(titleOnly.copy(section = BenefitSection.OTHER, title = "\$200 Mystery"), locale).amounts)
    }

    @Test
    fun completedCreditDoesNotTreatItsEarnedAmountAsAnUnknownTarget() {
        val earnedOnly = credit("Example Hotel Credit", null, done = true).copy(earnedCents = 5_000, targetCents = null)
        val ui = BenefitsViewModel.item(earnedOnly, locale)
        assertEquals(1f, ui.progress!!, 0f)
        assertEquals("\$50 earned", ui.amounts)
        assertTrue(ui.inlineProgressAmounts)
        assertNull(earnedOnly.targetCents)
        assertEquals(5_000L, earnedOnly.earnedCents)
        val explicitTitle = earnedOnly.copy(title = "\$200 Example Hotel Credit")
        assertEquals("\$200/\$200", BenefitsViewModel.item(explicitTitle, locale).amounts)
    }

    @Test
    fun unfinishedCreditsUseEarnedOverTargetAndKeepTheirActualProgress() {
        val credit = credit("Example credit", 14_450).copy(earnedCents = 5_550, targetCents = 20_000)
        val ui = BenefitsViewModel.item(credit, locale)
        assertEquals(0.2775f, ui.progress!!, 0.0001f)
        assertEquals("\$55.50/\$200", ui.amounts)
        assertTrue(ui.inlineProgressAmounts)
        assertFalse(BenefitsViewModel.item(credit.copy(section = BenefitSection.SPEND_PROGRESS), locale).inlineProgressAmounts)
    }


    private fun reasonOf(page: CardPageUi, title: String): String? =
        page.sections.flatMap { it.items }.single { it.title == title }.missingAmountsReason

    private fun listedCredit(title: String) =
        assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.LISTED, title, null, null, null, null, completed = false))).single()

    private fun readState(card: Card, trackersCovered: Boolean): BenefitsReadState {
        val sections = BenefitSection.entries.associateWith { section ->
            if (section == BenefitSection.LISTED || trackersCovered) 3L else 2L
        }
        return BenefitsReadState(generation = 3, readEpochMs = card.benefitsReadEpochMs, sections = sections, cardGeneration = card.benefitsReadGeneration)
    }

    @Test fun aCreditWithoutAmountsSaysItsTrackerWasNotReadInTheLastRefresh() {
        val card = card(now - day)
        val preferences = BenefitsDisplayPreferences(readState = readState(card, trackersCovered = false))
        val page = BenefitsViewModel.page(card, listOf(listedCredit("Hotel Credit")), now, zone, locale, preferences)
        assertEquals("Not read in the last refresh (Nov 11)", reasonOf(page, "Hotel Credit"))
    }

    @Test fun aListedCreditWithNoTrackerAfterAFullReadSaysItsAmountsAreNotReadYet() {
        val card = card(now - day)
        val preferences = BenefitsDisplayPreferences(readState = readState(card, trackersCovered = true))
        val page = BenefitsViewModel.page(card, listOf(listedCredit("Lodging Credit")), now, zone, locale, preferences)
        assertEquals("Amounts not read yet", reasonOf(page, "Lodging Credit"))
    }

    @Test fun anUntrackedCreditShowsZeroOfItsStatedAmountUntilATrackerArrives() {
        val card = card(now - day)
        val untracked = listedCredit("\$250 Airbnb Experiences Credit")
        val fromDescription = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.LISTED, "Global Entry/TSA PreCheck/NEXUS credit*",
            null, null, null, null, completed = false, description = "\$120 - Max value, every 4 years"))).single()
        val largest = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.LISTED, "Fee Credit for Global Entry or TSA PreCheck",
            null, null, null, null, completed = false,
            description = "Receive either a \$120 statement credit for a Global Entry application fee or a statement credit up to \$85"))).single()
        val page = BenefitsViewModel.page(card, listOf(untracked, fromDescription, largest), now, zone, locale)
        val items = page.sections.flatMap { it.items }
        val airbnb = items.single { it.title == "\$250 Airbnb Experiences Credit" }
        assertEquals("\$0/\$250" to 0f, airbnb.amounts to airbnb.progress)
        assertNull(airbnb.missingAmountsReason)
        assertEquals("\$0/\$120", items.single { it.title == "Global Entry/TSA PreCheck/NEXUS credit*" }.amounts)
        assertEquals("\$0/\$120", items.single { it.title == "Fee Credit for Global Entry or TSA PreCheck" }.amounts)
        // Chase states the maximum as the row's target with no use at all: it starts at $0 too.
        val targetOnly = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.LISTED, "Global Entry/TSA PreCheck/NEXUS credit*",
            null, null, 12_000, null, completed = false, description = "\$120 - Max value, every 4 years"))).single()
        val chase = BenefitsViewModel.item(targetOnly, locale)
        assertEquals("\$0/\$120" to 0f, chase.amounts to chase.progress)
        // A tracker with real numbers replaces the assumed zero.
        val real = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "\$250 Airbnb Experiences Credit",
            15_000, 10_000, 25_000, null, completed = false))).single()
        val tracked = BenefitsViewModel.page(card, listOf(real), now, zone, locale)
        assertEquals("\$150/\$250", tracked.sections.flatMap { it.items }.single().amounts)
    }

    @Test fun aMonthlyCreditStatedOnlyAsEarnedThisYearGetsAYearlyMaximumWithTax() {
        fun walmart(earned: Long) = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "Walmart+ Monthly Membership Credit",
            earned, null, null, null, completed = false,
            description = "Receive a monthly statement credit of \$12.95 + applicable taxes after you purchase a monthly Walmart+ membership."))).single()
        // December: $156.07 over 12 months is $13.00 a month with tax, so the year is complete.
        val december = BenefitsViewModel.item(walmart(15_607), locale, today = LocalDate.of(2026, 12, 13))
        assertEquals("\$156.07/\$156.07" to 1f, december.amounts to december.progress)
        // June: half the year's credits, measured against 12 months at $13.00.
        val june = BenefitsViewModel.item(walmart(7_804), locale, today = LocalDate.of(2026, 6, 20))
        assertEquals("\$78.04/\$156", june.amounts)
        // Without a monthly amount in the description, the earned amount stays without a bar.
        val plain = BenefitsViewModel.item(walmart(7_804).copy(description = "Earn statement credits."), locale, today = LocalDate.of(2026, 6, 20))
        assertNull(plain.progress)
    }

    @Test fun aTrackerWhoseAmountsAreMissingNeverBlamesTheIssuer() {
        val card = card(now - day)
        val tracker = assignBenefitKeys(key, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "Ring Credit", null, null, null, null, completed = false))).single()
        val preferences = BenefitsDisplayPreferences(readState = readState(card, trackersCovered = true))
        val page = BenefitsViewModel.page(card, listOf(tracker), now, zone, locale, preferences)
        assertEquals("Amounts not read yet", reasonOf(page, "Ring Credit"))
    }

    @Test fun withoutARecordedReadOutcomeTheStoredRowsDecideTheReason() {
        val card = card(now - day)
        val trackerRow = credit("Hotel Credit", 5_000)
        val withTracker = BenefitsViewModel.page(card, listOf(trackerRow, listedCredit("Streaming Credit")), now, zone, locale)
        assertEquals("Amounts not read yet", reasonOf(withTracker, "Streaming Credit"))
        assertNull("a credit with amounts needs no reason", reasonOf(withTracker, "Hotel Credit"))
        val listOnly = BenefitsViewModel.page(card, listOf(listedCredit("Streaming Credit")), now, zone, locale)
        assertEquals("Amounts not read yet", reasonOf(listOnly, "Streaming Credit"))
    }

    @Test fun aReadOutcomeForAnOlderStoredReadIsNotEvidence() {
        val card = card(now - day)
        val stale = readState(card, trackersCovered = false).copy(readEpochMs = now - 5 * day)
        val page = BenefitsViewModel.page(card, listOf(listedCredit("Hotel Credit")), now, zone, locale, BenefitsDisplayPreferences(readState = stale))
        assertEquals("Amounts not read yet", reasonOf(page, "Hotel Credit"))
    }
}
