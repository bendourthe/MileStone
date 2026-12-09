package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.offers.OffersBrowsing
import com.bendourthe.milestone.ui.search.SearchUiState
import com.bendourthe.milestone.ui.search.SearchViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class BenefitsCategoryGroupingTest {
    private val zone = ZoneOffset.UTC
    private val locale = Locale.US
    private val today = LocalDate.of(2026, 12, 9)
    private val todayEpochDay = today.toEpochDay()
    private val now = today.atStartOfDay(zone).toInstant().toEpochMilli()
    private val catalog = StaticCatalogRepository()
    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(mainDispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    private fun amexProgram() = catalog.program("amex")!!
    private fun chaseProgram() = catalog.program("chase")!!

    private fun syntheticProgram(index: Int): Program =
        testProgram("prog$index", "Institution %02d".format(index), ProgramCategory.CREDIT_CARD)
            .copy(benefits = amexProgram().benefits)

    @Test fun projectionMatchesCanonicalCardPagesAndOffersAcrossMixedInstitutionsAndDuplicateEndings() {
        val amexPlat = Card("amex", "1008", "Platinum Card", 0, now, now, segment = CardSegment.PERSONAL)
        val chasePers = Card("chase", "1234", "Sapphire Reserve", 0, now, now, cardId = "c_0000000000000001", segment = CardSegment.PERSONAL)
        val chaseBiz = Card("chase", "1234", "Ink Business Preferred", 1, now, now, cardId = "c_0000000000000002", segment = CardSegment.BUSINESS)

        val amexBenefits = assignBenefitKeys(
            amexPlat.key,
            listOf(
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline Fee Credit", 5_000, 15_000, 20_000, "Annual", false, LocalDate.of(2026, 12, 31)),
                BenefitDraft(BenefitSection.LISTED, "Airline Fee Credit", null, null, null, "Annual", false, description = "Merged listed details", enrollment = Enrollment.ENROLLED, issuerKey = "airline"),
                BenefitDraft(BenefitSection.COMPLETED, "Streaming Credit", 2_000, 0, 2_000, "Dec", true),
                BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge Guest Access", 100_000, 6_400_000, 7_500_000, "Annual", false),
                BenefitDraft(BenefitSection.LISTED, "Purchase Protection", null, null, null, null, false, enrollment = Enrollment.ENROLLMENT_REQUIRED, issuerKey = "pp"),
            ),
        )
        val chasePersBenefits = assignBenefitKeys(
            chasePers.key,
            listOf(
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Travel Credit", 10_000, 20_000, 30_000, "Annual", false, LocalDate.of(2027, 1, 15)),
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Dining Credit", 5_000, 5_000, 10_000, "Monthly", false, LocalDate.of(2026, 12, 31)),
                BenefitDraft(BenefitSection.OTHER, "DoorDash Pass", null, null, null, null, false),
            ),
        )
        val chaseBizBenefits = assignBenefitKeys(
            chaseBiz.key,
            listOf(
                BenefitDraft(BenefitSection.SPEND_PROGRESS, "Welcome Bonus Offer", 300_000, 500_000, 800_000, "3 months", false),
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Travel Credit", 0, 5_000, 5_000, "Annual", false),
            ),
        )

        val amexPrefs = BenefitsDisplayPreferences(
            sort = BenefitsSort.NAME_DESC,
            completedLast = true,
            welcomeBonus = WelcomeBonusSetup(200_000, 800_000, LocalDate.of(2027, 2, 1), "100k points"),
        )
        val chasePersPrefs = BenefitsDisplayPreferences(
            sort = BenefitsSort.DEADLINE,
            welcomeBonus = WelcomeBonusSetup(100_000, 400_000, LocalDate.of(2027, 3, 1), "60k points"),
        )
        val chaseBizPrefs = BenefitsDisplayPreferences(sort = BenefitsSort.NAME_ASC)

        // Same offer id ("offer-shared") on two distinct cards with the same last digits (1234)
        val sharedOfferPers = MerchantOffer(chasePers.key, "offer-shared", "Coffee Co", "10% back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 10)
        val sharedOfferBiz = MerchantOffer(chaseBiz.key, "offer-shared", "Coffee Co", "10% back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 10)
        val unaddedOffer = MerchantOffer(chasePers.key, "offer-unadded", "Book Shop", "5% back",
            enrollment = OfferEnrollment.NOT_ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 10)
        val expiredOffer = MerchantOffer(chasePers.key, "offer-expired", "Old Store", "15% back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay - 1)
        val unlistedOffer = MerchantOffer(chaseBiz.key, "offer-gone", "Gone Store", "5% back",
            enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.NO_LONGER_LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 10)

        val sources = listOf(
            CategoryCardSource(chaseProgram(), chaseBiz, chaseBizBenefits, chaseBizPrefs,
                OfferSnapshot(chaseBiz.key, OfferReadStatus.COMPLETE, listOf(sharedOfferBiz, unlistedOffer), now)),
            CategoryCardSource(amexProgram(), amexPlat, amexBenefits, amexPrefs,
                OfferSnapshot(amexPlat.key, OfferReadStatus.COMPLETE, emptyList(), now)),
            CategoryCardSource(chaseProgram(), chasePers, chasePersBenefits, chasePersPrefs,
                OfferSnapshot(chasePers.key, OfferReadStatus.COMPLETE, listOf(sharedOfferPers, unaddedOffer, expiredOffer), now)),
        )

        val sections = BenefitsCategoryProjection.project(sources, now, zone, locale, hasOfferSource = true)
        assertEquals(
            listOf(
                BenefitsOverviewCategory.WELCOME_BONUS,
                BenefitsOverviewCategory.CREDITS,
                BenefitsOverviewCategory.SPEND_TRACKERS,
                BenefitsOverviewCategory.MERCHANT_OFFERS,
                BenefitsOverviewCategory.OTHER_BENEFITS,
            ),
            sections.map { it.category },
        )

        // Compare every benefit category row-by-row with canonical BenefitsViewModel.page output.
        val canonicalPages = mapOf(
            amexPlat.key to BenefitsViewModel.page(amexPlat, amexBenefits, now, zone, locale, amexPrefs),
            chasePers.key to BenefitsViewModel.page(chasePers, chasePersBenefits, now, zone, locale, chasePersPrefs),
            chaseBiz.key to BenefitsViewModel.page(chaseBiz, chaseBizBenefits, now, zone, locale, chaseBizPrefs),
        )
        for (cat in BenefitsCategory.entries) {
            val overviewCat = BenefitsOverviewCategory.fromBenefitCategory(cat)
            val section = sections.single { it.category == overviewCat }
            val expectedTotal = canonicalPages.values.sumOf { page -> page.sections.single { it.category == cat }.items.size }
            assertEquals("Row count parity for $overviewCat", expectedTotal, section.itemCount)
            for (group in section.cards) {
                val expectedItems = canonicalPages.getValue(group.key).sections.single { it.category == cat }.items
                val actualItems = group.items.map { (it as CategoryOverviewItem.BenefitItem).benefit }
                assertEquals("Canonical items and saved sort for ${group.key} in $overviewCat", expectedItems, actualItems)
            }
        }

        // Verify deterministic card group ordering: American Express Personal < Chase Personal < Chase Business.
        val credits = sections.single { it.category == BenefitsOverviewCategory.CREDITS }
        assertEquals(listOf(amexPlat.key, chasePers.key, chaseBiz.key), credits.cards.map { it.key })

        // Verify completedLast & NAME_DESC on Amex Credits (Airline Fee Credit before completed Streaming Credit).
        val amexCreditItems = credits.cards.first().items.map { (it as CategoryOverviewItem.BenefitItem).benefit }
        assertEquals(listOf("Airline Fee Credit", "Streaming Credit"), amexCreditItems.map { it.title })
        assertEquals("Enrolled", amexCreditItems.first().enrollment)
        assertEquals("Merged listed details", amexCreditItems.first().description)

        // Verify Welcome bonus includes both local:welcome cards AND issuer welcome bonus, with globally unique list keys.
        val welcome = sections.single { it.category == BenefitsOverviewCategory.WELCOME_BONUS }
        assertEquals(3, welcome.itemCount)
        val allKeys = sections.flatMap { it.cards }.flatMap { it.items }.map { it.listKey }
        assertEquals("Every aggregate row key must be globally unique", allKeys.size, allKeys.distinct().size)

        // Verify Merchant offers reuses OffersBrowsing.isCurrent (only 2 current added offers, not unadded/expired/unlisted).
        val offersSection = sections.single { it.category == BenefitsOverviewCategory.MERCHANT_OFFERS }
        assertEquals(2, offersSection.itemCount)
        assertEquals(listOf(chasePers.key, chaseBiz.key), offersSection.cards.map { it.key })
        // Amex had 0 visible offers, so zero-item card group is omitted.
        assertFalse(offersSection.cards.any { it.key == amexPlat.key })
    }

    @Test fun partialAndFailedOfferSnapshotsExposeExplicitStatusWithoutFabricatingAddedState() {
        val card1 = Card("chase", "4321", "Sapphire Preferred", 0, now, now, cardId = "c_0000000000000010", segment = CardSegment.PERSONAL)
        val card2 = Card("amex", "9999", "Gold Card", 0, now, now, segment = CardSegment.PERSONAL)
        val savedOffer = MerchantOffer(card1.key, "o1", "Merchant A", "5% back",
            enrollment = OfferEnrollment.ADDED, presence = OfferPresence.LISTED, sourceFresh = false,
            lastConfirmedAddedEpochMs = now - 10_000, expiryEpochDay = todayEpochDay + 5)

        val failedSections = BenefitsCategoryProjection.project(
            sources = listOf(
                CategoryCardSource(chaseProgram(), card1, emptyList(), BenefitsDisplayPreferences(),
                    OfferSnapshot(card1.key, OfferReadStatus.FAILED, listOf(savedOffer), now)),
                CategoryCardSource(amexProgram(), card2, emptyList(), BenefitsDisplayPreferences(),
                    OfferSnapshot(card2.key, OfferReadStatus.PARTIAL, emptyList(), now)),
            ),
            nowMs = now, zone = zone, locale = locale, hasOfferSource = true,
        )
        val offers = failedSections.single { it.category == BenefitsOverviewCategory.MERCHANT_OFFERS }
        assertEquals("Some card offers could not be updated.", offers.statusNote)
        assertEquals(1, offers.itemCount)
        val offerItem = offers.cards.single().items.single() as CategoryOverviewItem.OfferItem
        assertEquals("Added previously; needs update", offerItem.statusLabel)
        assertEquals("Offers update unavailable. Showing saved offers.", offers.cards.single().staleNote)

        // All empty benefit categories stay present at zero count.
        assertEquals(0, failedSections.single { it.category == BenefitsOverviewCategory.CREDITS }.itemCount)
        assertTrue(failedSections.single { it.category == BenefitsOverviewCategory.CREDITS }.cards.isEmpty())
    }

    @Test fun syntheticScaleCorpus25Programs100Cards2000BenefitsHasUniqueKeysAndCanonicalParity() {
        val sources = mutableListOf<CategoryCardSource>()
        var expectedBenefits = 0
        var expectedOffers = 0
        for (p in 0 until 25) {
            val program = syntheticProgram(p)
            for (c in 0 until 4) {
                val cardIndex = p * 4 + c
                val digits = "%04d".format(cardIndex % 10) // deliberate duplicate endings across cards
                val cardId = "c_%016x".format(cardIndex + 1)
                val segment = if (c % 2 == 0) CardSegment.PERSONAL else CardSegment.BUSINESS
                val card = Card(program.programId, digits, "Card $cardIndex", c, now, now, cardId = cardId, segment = segment)
                val drafts = (0 until 20).map { b ->
                    val section = when (b % 4) {
                        0 -> BenefitSection.CREDIT_EARNED
                        1 -> BenefitSection.SPEND_PROGRESS
                        2 -> BenefitSection.OTHER
                        else -> BenefitSection.LISTED
                    }
                    BenefitDraft(section, "Benefit $b", 100L * b, 500L, 500L + 100L * b, "Annual", false,
                        issuerKey = if (section == BenefitSection.LISTED) "k$b" else null)
                }
                val benefits = assignBenefitKeys(card.key, drafts)
                val prefs = BenefitsDisplayPreferences(
                    sort = BenefitsSort.entries[cardIndex % BenefitsSort.entries.size],
                    completedLast = cardIndex % 2 == 0,
                    welcomeBonus = if (cardIndex % 5 == 0) WelcomeBonusSetup(10_000, 100_000, today.plusDays(60), "Bonus") else null,
                )
                val page = BenefitsViewModel.page(card, benefits, now, zone, locale, prefs)
                expectedBenefits += page.sections.sumOf { it.items.size }

                val offer = MerchantOffer(card.key, "shared-offer-id", "Merchant ${cardIndex % 10}", "10% back",
                    enrollment = if (cardIndex % 3 == 0) OfferEnrollment.ADDED else OfferEnrollment.NOT_ADDED,
                    presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 14)
                if (OffersBrowsing.isCurrent(offer, todayEpochDay)) expectedOffers++

                sources += CategoryCardSource(program, card, benefits, prefs,
                    OfferSnapshot(card.key, OfferReadStatus.COMPLETE, listOf(offer), now))
            }
        }
        assertTrue("Corpus must exceed 2000 displayed benefits", expectedBenefits >= 2000)

        val sections = BenefitsCategoryProjection.project(sources, now, zone, locale, hasOfferSource = true)
        val projectedBenefits = sections.filter { it.category != BenefitsOverviewCategory.MERCHANT_OFFERS }.sumOf { it.itemCount }
        val projectedOffers = sections.single { it.category == BenefitsOverviewCategory.MERCHANT_OFFERS }.itemCount
        assertEquals(expectedBenefits, projectedBenefits)
        assertEquals(expectedOffers, projectedOffers)

        val keys = sections.flatMap { it.cards }.flatMap { it.items }.map { it.listKey }
        assertEquals(keys.size, keys.distinct().size)
    }

    @Test fun deterministicLatchKeepsModeSwitchResponsiveAndRejectsStaleProjection() = runTest {
        val worker = StandardTestDispatcher(testScheduler)
        val accounts = FakeAccounts()
        val cards = FakeCards()
        val card = CardKey("amex", "1008")
        accounts.addAccount("amex", AccountStatus.CONNECTED, now)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "1008")), true), now)
        cards.applyCardBenefits(card, assignBenefitKeys(card, listOf(
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Old Credit", 0, 5_000, 5_000, "Annual", false),
        )), now)

        val gate = CompletableDeferred<Unit>()
        val offerState = MutableStateFlow(0)
        val gatedOffers = object : OffersRepository {
            override fun observeOffers(card: CardKey): Flow<OfferSnapshot> = offerState.map { rev ->
                if (rev == 0) gate.await()
                OfferSnapshot(card, OfferReadStatus.COMPLETE, emptyList(), now)
            }
        }

        val vm = BenefitsViewModel(cards, catalog, accounts, { now }, zone, locale, offers = gatedOffers, worker = worker)

        // While the offer feed latch is held, grouping mode switches immediately and latest mode wins.
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, vm.groupingMode.value)
        vm.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, vm.groupingMode.value)
        vm.setGroupingMode(BenefitsGroupingMode.BY_PROGRAM)
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, vm.groupingMode.value)
        vm.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, vm.groupingMode.value)

        // Replace benefits before releasing the old latch; newer emission cancels stale work and wins.
        cards.applyCardBenefits(card, assignBenefitKeys(card, listOf(
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Fresh Credit", 1_000, 4_000, 5_000, "Annual", false),
        )), now + 1_000)
        offerState.value = 1
        gate.complete(Unit)

        val ready = vm.categoryOverview.first { it is CategoryOverviewState.Ready } as CategoryOverviewState.Ready
        advanceUntilIdle()
        val latest = vm.categoryOverview.value as CategoryOverviewState.Ready
        val creditTitles = latest.sections.single { it.category == BenefitsOverviewCategory.CREDITS }
            .cards.flatMap { it.items }.map { (it as CategoryOverviewItem.BenefitItem).benefit.title }
        assertEquals(listOf("Fresh Credit"), creditTitles)
        assertNull(ready.readError)
    }

    @Test fun settingsReadAndWriteErrorsPreserveLastGoodGroupingModeAndRecoverOnRetry() = runTest {
        val accounts = FakeAccounts()
        val cards = FakeCards()
        val modeFlow = MutableStateFlow(BenefitsGroupingMode.BY_PROGRAM)
        var failReads = true
        var failWrites = true
        val flakySettings = object : BenefitsDisplaySettings {
            override fun observe(card: CardKey) = kotlinx.coroutines.flow.flowOf(BenefitsDisplayPreferences())
            override fun observeGroupingMode(): Flow<BenefitsGroupingMode> = flow {
                if (failReads) throw IOException("read failed")
                modeFlow.collect { emit(it) }
            }
            override suspend fun setGroupingMode(mode: BenefitsGroupingMode) {
                if (failWrites) throw IOException("write failed")
                modeFlow.value = mode
            }
            override suspend fun setSort(card: CardKey, sort: BenefitsSort) {}
            override suspend fun setCompletedLast(card: CardKey, completedLast: Boolean) {}
            override suspend fun setCollapsed(card: CardKey, category: BenefitsCategory, collapsed: Boolean) {}
            override suspend fun acknowledge(card: CardKey, alertId: String, readGeneration: Long) {}
            override suspend fun setWelcomeBonus(card: CardKey, setup: WelcomeBonusSetup?) {}
            override suspend fun recordReadOutcome(card: CardKey, readEpochMs: Long, cardGeneration: Long, sections: Set<BenefitSection>) {}
        }

        val vm = BenefitsViewModel(cards, catalog, accounts, { now }, zone, locale, displaySettings = flakySettings)
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, vm.groupingMode.first())
        assertNotNull(vm.groupingSettingsError.value)

        // Write failure retains last good mode and updates error.
        vm.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, vm.groupingMode.value)
        assertEquals("Could not save grouping preference. Please try again.", vm.groupingSettingsError.value)

        // Once storage recovers, write succeeds and clears the error.
        failReads = false
        failWrites = false
        vm.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, vm.groupingMode.first { it == BenefitsGroupingMode.BY_CATEGORY })
        assertNull(vm.groupingSettingsError.value)
    }

    @Test fun collapsedCategoryBenefitsAndOffersRemainDiscoverableThroughGlobalSearch() = runTest {
        val accounts = FakeAccounts()
        val cards = FakeCards()
        val amex = CardKey("amex", "71008")
        val chase = CardKey("chase", "c_0000000000000001")
        accounts.addAccount("amex", AccountStatus.CONNECTED, now)
        accounts.addAccount("chase", AccountStatus.CONNECTED, now)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)
        cards.cards.value = cards.cards.value + Card("chase", "4455", "Sapphire Reserve", 0, now, now, cardId = chase.cardId, segment = CardSegment.PERSONAL)
        cards.applyCardBenefits(chase, assignBenefitKeys(chase, listOf(
            BenefitDraft(BenefitSection.OTHER, "DashPass", null, null, null, null, false),
        )), now)
        val offerRepo = OffersRepository { key ->
            kotlinx.coroutines.flow.flowOf(
                if (key == chase) OfferSnapshot(key, OfferReadStatus.COMPLETE, listOf(
                    MerchantOffer(key, "o1", "Coffee Co", "10% back",
                        enrollment = OfferEnrollment.ADDED, presence = OfferPresence.LISTED,
                        sourceFresh = true, expiryEpochDay = todayEpochDay + 14),
                ), now) else OfferSnapshot(key, OfferReadStatus.COMPLETE, emptyList(), now),
            )
        }
        val search = SearchViewModel(accounts, cards, catalog, null, { now }, zone, locale, worker = mainDispatcher, offers = offerRepo)

        // DashPass is in Other benefits (collapsed by default) and Coffee Co is in Merchant offers (collapsed by default).
        search.setQuery("DashPass")
        val benefitResults = search.state.first { it is SearchUiState.Results } as SearchUiState.Results
        assertTrue(benefitResults.results.groups(SearchTab.BENEFITS).flatMap { it.hits }.any { it.entry.title == "DashPass" })

        search.setQuery("Coffee Co")
        val offerResults = search.state.first { it is SearchUiState.Results } as SearchUiState.Results
        assertEquals(1, offerResults.results.count(SearchTab.OFFERS))
    }
}
