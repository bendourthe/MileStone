package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test

class BenefitsPresentationTest {
    private val key = CardKey("amex", "1234")
    private fun item(title: String, section: BenefitSection, period: String? = null, done: Boolean = false) =
        assignBenefitKeys(key, listOf(BenefitDraft(section, title, null, null, null, period, done))).single()

    @Test fun duplicateListEntryContributesEnrollmentAndDescriptionWithoutChangingStoredRows() {
        val tracker = item("\$50 Shopping Credit", BenefitSection.CREDIT_EARNED, "Nov")
        val listed = item("Shopping Credit", BenefitSection.LISTED).copy(enrollment = Enrollment.ENROLLMENT_REQUIRED, description = "Use the enrolled offer")
        val source = listOf(tracker, listed)
        val visible = BenefitsPresentation.visible(source)
        assertEquals(1, visible.size)
        assertEquals(tracker.stableKey, visible.single().stableKey)
        assertEquals(Enrollment.ENROLLMENT_REQUIRED, visible.single().enrollment)
        assertEquals(listed.description, visible.single().description)
        assertNull(source.first().enrollment)
        assertEquals(2, source.size)
    }

    /** Synthetic titles with the shapes of the listed/tracker pairs in the private captures (no account text). */
    @Test fun listedCreditsMergeWithTheirTrackersForEveryCapturedTitleShape() {
        val pairs = listOf(
            "\$120 Streaming Credit" to "\$120 Streaming Credit",
            "\$300 Hotel Statement Credit Benefit" to "\$300 Hotel Statement Credit",
            "Phone Plan Credit" to "Phone Plan Credit",
            "\$10 Grocery+ Monthly Membership Credit" to "Grocery+ Monthly Membership Credit",
            "\$1,200 Flight Statement Credit" to "\$1,200 Flight Credit",
            "\$200 Ring Credit" to "\$200 ring credit",
            "\$50 Gym Credit" to "Gym Credit - Enrollment Required",
            "\$75 Dining Credits" to "\$75 Dining Credit",
            "Fee Credit for Trusted Traveler\u00ae" to "Fee Credit for Trusted Traveler",
            "\$600 Stay Credit (formerly known as the \$600 Room Credit)" to "\$600 Stay Credit",
        )
        pairs.forEach { (trackerTitle, listedTitle) ->
            val tracker = item(trackerTitle, BenefitSection.CREDIT_EARNED, "Nov")
            val listed = item(listedTitle, BenefitSection.LISTED).copy(enrollment = Enrollment.ENROLLED)
            val visible = BenefitsPresentation.presented(listOf(tracker, listed))
            assertEquals("$trackerTitle / $listedTitle", 1, visible.size)
            assertEquals(tracker.stableKey, visible.single().benefit.stableKey)
            assertEquals(Enrollment.ENROLLED, visible.single().benefit.enrollment)
        }
    }

    @Test fun theSameCreditListedTwiceFoldsIntoItsOneTracker() {
        val tracker = item("\$100 Travel Credit", BenefitSection.CREDIT_EARNED, "Nov")
        val first = item("Travel Credit", BenefitSection.LISTED)
        val second = item("\$100 Travel Statement Credit - Enrollment Required", BenefitSection.LISTED)
        // Both listed rows share the tracker's title key, so they are one credit with its amounts, not two rows without.
        val visible = BenefitsPresentation.presented(listOf(tracker, first, second))
        assertEquals(1, visible.size)
        assertEquals(tracker.stableKey, visible.single().benefit.stableKey)
    }

    @Test fun aListedCreditMatchingTwoTrackersMergesIntoNeither() {
        val source = listOf(
            item("\$50 Ride Credit", BenefitSection.CREDIT_EARNED),
            item("Ride Statement Credit", BenefitSection.CREDIT_EARNED),
            item("Ride Credit", BenefitSection.LISTED),
        )
        assertEquals(3, BenefitsPresentation.visible(source).size)
    }

    @Test fun differentCreditsNeverMatch() {
        assertNotEquals(BenefitsPresentation.matchTitle("\$200 Hotel Credit"), BenefitsPresentation.matchTitle("\$200 Airline Fee Credit"))
        assertNotEquals(BenefitsPresentation.matchTitle("Lodging Credit"), BenefitsPresentation.matchTitle("Lounge Access"))
    }

    @Test fun similarNamesDifferentPeriodsAndOtherCardsRemainVisible() {
        val source = listOf(
            item("Travel Credit", BenefitSection.CREDIT_EARNED, "Nov"),
            item("Travel Credit", BenefitSection.LISTED, "Dec"),
            item("Travel Insurance", BenefitSection.LISTED),
            item("Travel Credit", BenefitSection.LISTED).copy(cardKey = CardKey("amex", "5678")),
        )
        assertEquals(4, BenefitsPresentation.visible(source).size)
    }

    @Test fun ambiguousMultiplePeriodsAndConflictingEnrollmentAreNotHidden() {
        val source = listOf(item("Shopping", BenefitSection.CREDIT_EARNED, "Nov"), item("Shopping", BenefitSection.CREDIT_EARNED, "Dec"), item("Shopping", BenefitSection.LISTED))
        assertEquals(3, BenefitsPresentation.visible(source).size)
        val tracker = source.first().copy(enrollment = Enrollment.ENROLLED)
        val listed = source.last().copy(enrollment = Enrollment.ENROLLMENT_REQUIRED)
        assertEquals(2, BenefitsPresentation.visible(listOf(tracker, listed)).size)
    }

    @Test fun categoriesAndSortingKeepCompletedItemsInTheirCategory() {
        val source = listOf(item("Zebra Credit", BenefitSection.CREDIT_EARNED), item("Alpha Credit", BenefitSection.COMPLETED, done = true), item("Welcome offer", BenefitSection.SPEND_PROGRESS), item("Lounge access", BenefitSection.SPEND_PROGRESS))
        val alphabetical = BenefitsPresentation.groups(source, false)
        assertEquals(BenefitsCategory.entries, alphabetical.keys.toList())
        assertEquals(listOf("Alpha Credit", "Zebra Credit"), alphabetical.getValue(BenefitsCategory.CREDITS).map { it.title })
        assertEquals(listOf("Zebra Credit", "Alpha Credit"), BenefitsPresentation.groups(source, true).getValue(BenefitsCategory.CREDITS).map { it.title })
        assertEquals("Welcome offer", alphabetical.getValue(BenefitsCategory.WELCOME_BONUS).single().title)
        assertEquals("Lounge access", alphabetical.getValue(BenefitsCategory.SPEND_TRACKERS).single().title)
    }

    @Test fun emptyAndDescriptorOnlyTitlesCannotSuppressUnknownBenefits() {
        assertTrue(BenefitsPresentation.groups(emptyList(), false).values.all { it.isEmpty() })
        assertEquals(2, BenefitsPresentation.visible(listOf(item("Credit", BenefitSection.CREDIT_EARNED), item("Credit", BenefitSection.LISTED))).size)
    }

    @Test fun artworkMatchesAllFourProductsAndUnknownProductsUseTheFallback() {
        val images = listOf("Platinum Card", "Business Platinum Card", "Hilton Honors Surpass Card", "Gold Delta SkyMiles")
            .map { cardArtworkResource("amex", it) }
        assertTrue(images.all { it != null })
        assertEquals(4, images.distinct().size)
        // Other known products take their image from the public product list; unknown names keep the fallback.
        assertNotNull(cardArtworkResource("amex", "Delta SkyMiles Platinum"))
        assertNotNull(cardArtworkResource("amex", "Hilton Honors Aspire"))
        assertNotNull(cardArtworkResource("chase", "Sapphire Reserve"))
        assertNull(cardArtworkResource("amex", "Unknown Card"))
        assertNull(cardArtworkResource("other", "Platinum Card"))
    }

    @Test fun manualBonusInputRejectsMalformedAndOverflowingValues() {
        assertNull(welcomeBonusInput("1", "0", "", ""))
        assertNull(welcomeBonusInput("-1", "10", "", ""))
        assertNull(welcomeBonusInput("1.001", "10", "", ""))
        assertNull(welcomeBonusInput("1", "9999999999999999999999999", "", ""))
        assertNull(welcomeBonusInput("1", "10", "2027-02-30", ""))
        assertEquals(123L, welcomeBonusInput("1.23", "10", "2027-02-01", "Reward")!!.spentCents)
    }

    @Test fun listedCreditsWithoutATrackerAreGroupedAsCredits() {
        val lyft = item("\$500 Lyft Credit*", BenefitSection.LISTED)
        val nexus = item("Global Entry/TSA PreCheck®/NEXUS credit*", BenefitSection.LISTED)
        val promo = item("DoorDash promos*", BenefitSection.LISTED)
        val secure = item("CreditSecure®", BenefitSection.LISTED)
        val groups = BenefitsPresentation.groups(listOf(lyft, nexus, promo, secure), false)
        assertEquals(listOf(lyft, nexus), groups.getValue(BenefitsCategory.CREDITS))
        assertEquals(listOf(secure, promo), groups.getValue(BenefitsCategory.OTHER))
    }

    @Test fun completedTargetsDoNotInventSpendCategories() {
        val cash = item("Uber Cash", BenefitSection.COMPLETED, done = true).copy(targetCents = 20_000)
        val unknown = item("Unclassified completed offer", BenefitSection.COMPLETED, done = true).copy(targetCents = 20_000)
        val groups = BenefitsPresentation.groups(listOf(cash, unknown), false)
        assertEquals(listOf(cash), groups.getValue(BenefitsCategory.CREDITS))
        assertEquals(listOf(unknown), groups.getValue(BenefitsCategory.OTHER))
        assertTrue(groups.getValue(BenefitsCategory.SPEND_TRACKERS).isEmpty())
    }

    @Test(timeout = 1000) fun welcomeInputRejectsExponentExpansionAndIdentifiesRewardErrors() {
        assertNull(welcomeBonusInput("1e10000000", "10", "", ""))
        assertNull(welcomeBonusInput("1", "1e10000000", "", ""))
        assertEquals(setOf("reward"), welcomeBonusErrors("1", "10", "", "x".repeat(121)).keys)
        assertEquals(50L, welcomeBonusInput(".50", "10", "", "")!!.spentCents)
    }

    @Test fun explicitSortChoicesUseKnownDeadlinesAndAmountsBeforeUnknownValues() {
        val alpha = item("Alpha Credit", BenefitSection.CREDIT_EARNED).copy(remainingCents = 100, periodEnd = java.time.LocalDate.of(2027, 2, 1))
        val beta = item("Beta Credit", BenefitSection.CREDIT_EARNED).copy(remainingCents = 500, periodEnd = java.time.LocalDate.of(2027, 1, 1))
        val unknown = item("Unknown Credit", BenefitSection.CREDIT_EARNED)
        val source = listOf(unknown, alpha, beta)
        fun titles(sort: com.bendourthe.milestone.domain.BenefitsSort) = BenefitsPresentation.groups(source, false, sort).getValue(BenefitsCategory.CREDITS).map { it.title }
        assertEquals(listOf("Alpha Credit", "Beta Credit", "Unknown Credit"), titles(com.bendourthe.milestone.domain.BenefitsSort.NAME_ASC))
        assertEquals(listOf("Unknown Credit", "Beta Credit", "Alpha Credit"), titles(com.bendourthe.milestone.domain.BenefitsSort.NAME_DESC))
        assertEquals(listOf("Beta Credit", "Alpha Credit", "Unknown Credit"), titles(com.bendourthe.milestone.domain.BenefitsSort.DEADLINE))
        assertEquals(listOf("Beta Credit", "Alpha Credit", "Unknown Credit"), titles(com.bendourthe.milestone.domain.BenefitsSort.REMAINING))
        assertEquals(listOf(unknown, alpha, beta), source)
    }

}
