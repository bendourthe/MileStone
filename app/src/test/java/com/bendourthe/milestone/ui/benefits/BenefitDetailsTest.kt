package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** The benefit details screen's model: key resolution, reminder text and live updates (v0.10.0 Phase 4). */
@RunWith(RobolectricTestRunner::class)
class BenefitDetailsTest {
    private val zone = ZoneOffset.UTC
    private val locale = Locale.US
    private val today = LocalDate.of(2026, 11, 12)
    private val now = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val key = CardKey("amex", "71008")
    private val card = Card("amex", "71008", "Platinum Card", 0, now, now)

    private fun credit(title: String = "Airline Fee Credit", period: String = "January", end: LocalDate? = LocalDate.of(2026, 11, 30),
                       left: Long = 5_000, length: PeriodLength? = PeriodLength.MONTHLY, done: Boolean = false) =
        BenefitDraft(BenefitSection.CREDIT_EARNED, title, 5_000 - left, left, 5_000, period, done, end, length)

    private fun listed(title: String = "Airline Fee Credit", description: String = "Listed description") =
        BenefitDraft(BenefitSection.LISTED, title, null, null, null, null, false, description = description, enrollment = Enrollment.ENROLLED)

    @Test fun aMergedListedCreditOpensItsTracker() {
        val rows = assignBenefitKeys(key, listOf(credit(), listed()))
        val tracker = rows.first { it.section == BenefitSection.CREDIT_EARNED }
        val listedRow = rows.first { it.section == BenefitSection.LISTED }
        val opened = BenefitsPresentation.resolve(rows, listedRow.stableKey)
        assertEquals(tracker.stableKey, opened?.stableKey)
        assertEquals("The merged item carries the listed description", "Listed description", opened?.description)
        assertEquals(Enrollment.ENROLLED, opened?.enrollment)
    }

    @Test fun aBenefitWhosePeriodChangedStillOpens() {
        val january = assignBenefitKeys(key, listOf(credit(period = "January"))).single()
        val february = assignBenefitKeys(key, listOf(credit(period = "February")))
        assertEquals(february.single().stableKey, BenefitsPresentation.resolve(february, january.stableKey)?.stableKey)
    }

    @Test fun anAmbiguousOrUnknownKeyOpensNothing() {
        val january = assignBenefitKeys(key, listOf(credit(period = "January"))).single()
        val twoPeriods = assignBenefitKeys(key, listOf(credit(period = "February"), credit(period = "March")))
        assertNull("Two other periods match: nothing is guessed", BenefitsPresentation.resolve(twoPeriods, january.stableKey))
        assertNull(BenefitsPresentation.resolve(twoPeriods, "not a key"))
        assertNull(BenefitsPresentation.resolve(emptyList(), january.stableKey))
    }

    @Test fun detailsShowEverythingStoredAndATermsPlaceholder() {
        val rows = assignBenefitKeys(key, listOf(credit()))
        val details = BenefitsViewModel.details(card, rows, BenefitsDisplayPreferences(), rows.single().stableKey, true, now, zone, locale)!!
        assertEquals("Airline Fee Credit", details.item.title)
        assertEquals("The card page's display name", "Platinum", details.cardName)
        assertEquals("\u202671008", details.digitsLabel)
        assertEquals("Ends Nov 30, 2026", details.periodEnd)
        assertEquals("Reminder from Nov 23", details.reminder)
        assertEquals(BenefitDetailsUi.TERMS_NOT_READ, details.termsNote)
        assertNull(details.terms)
    }

    @Test fun theLocalWelcomeBonusOpensAndAMissingKeyDoesNot() {
        val prefs = BenefitsDisplayPreferences(welcomeBonus = WelcomeBonusSetup(200_000, 800_000, LocalDate.of(2027, 2, 1), "100k points"))
        val welcome = BenefitsViewModel.details(card, emptyList(), prefs, BenefitsViewModel.WELCOME_KEY, true, now, zone, locale)!!
        assertEquals("Welcome bonus", welcome.item.title)
        assertEquals("No reminders for this kind of benefit", welcome.reminder)
        assertNull("No welcome bonus set up", BenefitsViewModel.details(card, emptyList(), BenefitsDisplayPreferences(),
            BenefitsViewModel.WELCOME_KEY, true, now, zone, locale))
    }

    @Test fun reminderTextFollowsTheReminderRules() {
        fun status(draft: BenefitDraft, on: Boolean = true, at: Card = card) =
            BenefitsViewModel.reminderStatus(at, assignBenefitKeys(key, listOf(draft)).single(), on, now, zone, locale)
        assertEquals("No reminder: completed", status(credit(done = true)))
        assertEquals("No reminder: nothing left to use", status(credit(left = 0)))
        assertEquals("No reminder for this credit", status(credit(end = null)))
        assertEquals("Reminders are off in Settings", status(credit(), on = false))
        assertEquals("No reminder until this card's benefits are refreshed", status(credit(), at = card.copy(benefitsReadEpochMs = null)))
        assertEquals("No reminder: the period has ended", status(credit(end = today.minusDays(1))))
        assertEquals("Reminder from Nov 23", status(credit()))
        assertEquals("Yearly credits remind 30 days ahead", "Reminder from Nov 30",
            status(credit(end = LocalDate.of(2026, 12, 30), length = PeriodLength.YEARLY)))
    }

    @Test fun storedTermsShowWithTheirDateAndAMissingOneSaysWhy() {
        val rows = assignBenefitKeys(key, listOf(credit()))
        fun open(terms: List<BenefitTerms>) = BenefitsViewModel.details(card, rows, BenefitsDisplayPreferences(), rows.single().stableKey,
            true, now, zone, locale, terms, "American Express")!!
        val read = open(listOf(BenefitTerms(key, "airline fee", "Synthetic terms", now - 24 * 60 * 60 * 1000L)))
        assertEquals("Synthetic terms", read.terms)
        assertEquals("Details read Nov 11, 2026", read.termsReadLabel)
        assertFalse(read.canLoadTerms)
        val other = open(listOf(BenefitTerms(key, "lounge", "Other terms", now)))
        assertNull(other.terms)
        assertEquals("No terms found for this benefit on American Express's terms page", other.termsNote)
        assertFalse("The card's terms were read: nothing to load", other.canLoadTerms)
        val none = open(emptyList())
        assertEquals(BenefitDetailsUi.TERMS_NOT_READ, none.termsNote)
        assertTrue("No terms stored for the card: Load terms now", none.canLoadTerms)
    }

    @Test fun aWelcomeBonusHasNoIssuerTerms() {
        val prefs = BenefitsDisplayPreferences(welcomeBonus = WelcomeBonusSetup(1_000, 2_000, null, ""))
        val welcome = BenefitsViewModel.details(card, emptyList(), prefs, BenefitsViewModel.WELCOME_KEY, true, now, zone, locale)!!
        assertEquals("No issuer terms for a welcome bonus you set up", welcome.termsNote)
        assertFalse(welcome.canLoadTerms)
    }

    @Test fun anOpenScreenUpdatesInPlaceAndSaysWhenTheBenefitIsGone() = runTest {
        val cards = FakeCards()
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)
        val first = assignBenefitKeys(key, listOf(credit(left = 5_000)))
        cards.applyCardBenefits(key, first, now)
        val vm = BenefitsViewModel(cards, StaticCatalogRepository(), FakeAccounts(), { now }, zone, locale)
        val states = mutableListOf<BenefitDetailsState>()
        val job = backgroundScope.launch { vm.benefit(key, first.single().stableKey).collect { states += it } }
        runCurrent()
        assertEquals("$0/$50", (states.last() as BenefitDetailsState.Shown).details.item.amounts)
        cards.applyCardBenefits(key, assignBenefitKeys(key, listOf(credit(left = 2_000))), now + 1)
        runCurrent()
        assertEquals("A refresh updates the open screen", "$30/$50", (states.last() as BenefitDetailsState.Shown).details.item.amounts)
        cards.applyCardBenefits(key, emptyList(), now + 2)
        runCurrent()
        assertEquals(BenefitDetailsState.Gone, states.last())
        job.cancel()
    }
}
