package com.bendourthe.milestone.ui.benefits

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.settings.DataStoreBenefitsDisplaySettings
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeCards
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class BenefitsCategoryScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private val storeJob = SupervisorJob()
    private val accounts = FakeAccounts()
    private val cards = FakeCards()
    private val today = LocalDate.of(2026, 12, 9)
    private val todayEpochDay = today.toEpochDay()
    private val now = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val amexPlat = CardKey("amex", "71008")
    private val chasePers = CardKey("chase", "c_0000000000000001")
    private val chaseBiz = CardKey("chase", "c_0000000000000002")
    private val offerSnapshots = MutableStateFlow<Map<CardKey, OfferSnapshot>>(emptyMap())
    private val offersRepo = OffersRepository { key -> offerSnapshots.map { it[key] ?: OfferSnapshot(key) } }

    @After fun tearDown() { storeJob.cancel() }

    private fun createSettings(): DataStoreBenefitsDisplaySettings =
        DataStoreBenefitsDisplaySettings(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(storeJob)) {
                tmp.root.resolve("ui_grouping.preferences_pb")
            },
        )

    private fun seedMultiInstitution(settings: DataStoreBenefitsDisplaySettings) = runBlocking {
        accounts.addAccount("amex", AccountStatus.CONNECTED, now)
        accounts.addAccount("chase", AccountStatus.CONNECTED, now)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)
        cards.cards.value = cards.cards.value + listOf(
            Card("chase", "4455", "Sapphire Reserve", 0, now, now, cardId = chasePers.cardId, segment = CardSegment.PERSONAL),
            Card("chase", "4455", "Ink Business Preferred", 1, now, now, cardId = chaseBiz.cardId, segment = CardSegment.BUSINESS),
        )
        cards.applyCardBenefits(
            amexPlat,
            assignBenefitKeys(
                amexPlat,
                listOf(
                    BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline Fee Credit", 5_000, 15_000, 20_000, "Annual", false, LocalDate.of(2026, 12, 31)),
                    BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge Guest Access", 100_000, 6_400_000, 7_500_000, "Annual", false),
                    BenefitDraft(BenefitSection.LISTED, "Purchase Protection", null, null, null, null, false, enrollment = Enrollment.ENROLLED, issuerKey = "pp"),
                ),
            ),
            now,
        )
        cards.applyCardBenefits(
            chasePers,
            assignBenefitKeys(
                chasePers,
                listOf(
                    BenefitDraft(BenefitSection.CREDIT_EARNED, "Travel Credit", 10_000, 20_000, 30_000, "Annual", false),
                    BenefitDraft(BenefitSection.OTHER, "DashPass", null, null, null, null, false),
                ),
            ),
            now,
        )
        cards.applyCardBenefits(
            chaseBiz,
            assignBenefitKeys(
                chaseBiz,
                listOf(
                    BenefitDraft(BenefitSection.SPEND_PROGRESS, "Welcome Bonus Offer", 300_000, 500_000, 800_000, "3 months", false),
                ),
            ),
            now,
        )
        settings.setWelcomeBonus(amexPlat, WelcomeBonusSetup(200_000, 800_000, LocalDate.of(2027, 2, 1), "100k points"))
        settings.setCollapsed(amexPlat, BenefitsCategory.CREDITS, true) // card-detail preference must remain untouched

        offerSnapshots.value = mapOf(
            amexPlat to OfferSnapshot(amexPlat, OfferReadStatus.COMPLETE, emptyList(), now),
            chasePers to OfferSnapshot(
                chasePers,
                OfferReadStatus.COMPLETE,
                listOf(
                    MerchantOffer(chasePers, "shared-id", "Coffee Co", "10% back",
                        enrollment = OfferEnrollment.ADDED, presence = OfferPresence.LISTED,
                        sourceFresh = true, expiryEpochDay = todayEpochDay + 14),
                ),
                now,
            ),
            chaseBiz to OfferSnapshot(
                chaseBiz,
                OfferReadStatus.COMPLETE,
                listOf(
                    MerchantOffer(chaseBiz, "shared-id", "Coffee Co", "10% back",
                        enrollment = OfferEnrollment.ADDED, presence = OfferPresence.LISTED,
                        sourceFresh = true, expiryEpochDay = todayEpochDay + 14),
                ),
                now,
            ),
        )
    }

    @Test fun groupingSelectorSwitchesModesPreservesCardDetailPrefsAndIsolatesHeaderVsChevron() {
        val settings = createSettings()
        seedMultiInstitution(settings)
        val viewModel = BenefitsViewModel(cards, StaticCatalogRepository(), accounts, { now }, ZoneOffset.UTC, Locale.US,
            displaySettings = settings, offers = offersRepo)
        val openedCards = mutableListOf<CardKey>()
        val openedOffers = mutableListOf<MerchantOffer>()
        var refreshCalls = 0

        rule.setContent {
            MileStoneTheme {
                BenefitsScreen(
                    viewModel = viewModel,
                    onOpenCard = { openedCards += it },
                    onOpenProgram = {},
                    onRefresh = { refreshCalls++ },
                    onOpenOffer = { openedOffers += it },
                )
            }
        }

        // Starts in By category, shown first (left); By program is second (right).
        rule.onNodeWithTag("benefitsGroupingSelector").assertIsDisplayed()
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("groupingMode_BY_PROGRAM").assertHeightIsAtLeast(48.dp)
        assertTrue(
            rule.onNodeWithTag("groupingMode_BY_CATEGORY").fetchSemanticsNode().boundsInRoot.left <
                rule.onNodeWithTag("groupingMode_BY_PROGRAM").fetchSemanticsNode().boundsInRoot.left,
        )
        rule.waitUntil(3_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }

        // Round trip through By program and back to By category.
        rule.onNodeWithTag("groupingMode_BY_PROGRAM").performClick()
        rule.waitUntil(3_000) { rule.onAllNodesWithTag("benefitsInstitutions").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("benefitsInstitutions").assertIsDisplayed()
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").performClick()
        rule.waitUntil(3_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }

        // Every category starts collapsed.
        val list = rule.onNodeWithTag("benefitsCategoryList")
        rule.onNodeWithTag("overviewCategory_WELCOME_BONUS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        list.performScrollToNode(hasTestTag("overviewCategory_MERCHANT_OFFERS"))
        rule.onNodeWithTag("overviewCategory_MERCHANT_OFFERS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        list.performScrollToNode(hasTestTag("overviewCategory_OTHER_BENEFITS"))
        rule.onNodeWithTag("overviewCategory_OTHER_BENEFITS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

        // Expand Merchant offers; its cards are already expanded, and tapping an offer opens its exact route.
        rule.onNodeWithTag("overviewCategory_MERCHANT_OFFERS").performClick()
        list.performScrollToNode(hasTestTag("categoryOffer_chase_${chasePers.cardId}_shared-id"))
        rule.onNodeWithTag("categoryOffer_chase_${chasePers.cardId}_shared-id").performClick()
        assertEquals(listOf(chasePers), openedOffers.map { it.card })
        assertEquals("shared-id", openedOffers.single().id)

        // Expand Credits (its cards open with it): the Amex chevron toggles only that card, never opens it, and counts stay unchanged.
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        rule.onNodeWithTag("overviewCategoryCount_CREDITS", useUnmergedTree = true).assertTextEquals("2 benefits")
        list.performScrollToNode(hasTestTag("categoryCardToggle_CREDITS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008")
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
            .performClick()
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertTrue("Chevron click must not open card", openedCards.isEmpty())
        rule.onNodeWithTag("overviewCategoryCount_CREDITS", useUnmergedTree = true).assertTextEquals("2 benefits")

        // Same Amex card in Welcome bonus stays expanded (independent per-category state).
        list.performScrollToNode(hasTestTag("overviewCategory_WELCOME_BONUS"))
        rule.onNodeWithTag("overviewCategory_WELCOME_BONUS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardToggle_WELCOME_BONUS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_WELCOME_BONUS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))

        // Tapping card header body opens exact card without toggling chevron.
        rule.onNodeWithTag("categoryCardBody_WELCOME_BONUS_amex_71008").performClick()
        assertEquals(listOf(amexPlat), openedCards)
        rule.onNodeWithTag("categoryCardToggle_WELCOME_BONUS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))

        // Card-detail collapse preference in DataStore stayed untouched; zero issuer refreshes triggered.
        val storedCardPrefs = runBlocking { settings.observe(amexPlat).first() }
        assertTrue(BenefitsCategory.CREDITS in storedCardPrefs.collapsed)
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, runBlocking { settings.observeGroupingMode().first() })
        assertEquals(0, refreshCalls)
    }

    @Test fun newlyArrivingCardStartsExpandedWithoutAutoExpandingCollapsedParentCategory() {
        val settings = createSettings()
        seedMultiInstitution(settings)
        runBlocking { settings.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY) }
        val viewModel = BenefitsViewModel(cards, StaticCatalogRepository(), accounts, { now }, ZoneOffset.UTC, Locale.US,
            displaySettings = settings, offers = offersRepo)

        rule.setContent {
            MileStoneTheme {
                BenefitsScreen(viewModel = viewModel, onOpenCard = {}, onOpenProgram = {})
            }
        }

        rule.waitUntil(3_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        val list = rule.onNodeWithTag("benefitsCategoryList")
        list.performScrollToNode(hasTestTag("overviewCategory_OTHER_BENEFITS"))
        rule.onNodeWithTag("overviewCategory_OTHER_BENEFITS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

        // Add a brand-new card with an Other benefit while Other benefits is collapsed.
        val newCard = CardKey("chase", "c_0000000000000099")
        runBlocking {
            cards.cards.value = cards.cards.value + Card("chase", "8899", "Freedom Unlimited", 2, now, now, cardId = newCard.cardId, segment = CardSegment.PERSONAL)
            cards.applyCardBenefits(
                newCard,
                assignBenefitKeys(newCard, listOf(BenefitDraft(BenefitSection.OTHER, "New Perk", null, null, null, null, false))),
                now,
            )
        }

        // Parent category stays collapsed (never auto-expands), count updates from 2 to 3.
        rule.waitUntil(3_000) {
            runCatching {
                rule.onNodeWithTag("overviewCategoryCount_OTHER_BENEFITS", useUnmergedTree = true).assertTextEquals("3 benefits")
                true
            }.getOrDefault(false)
        }
        rule.onNodeWithTag("overviewCategory_OTHER_BENEFITS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

        // When the user expands Other benefits, the new card starts expanded.
        rule.onNodeWithTag("overviewCategory_OTHER_BENEFITS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardToggle_OTHER_BENEFITS_chase_${newCard.cardId}"))
        rule.onNodeWithTag("categoryCardToggle_OTHER_BENEFITS_chase_${newCard.cardId}")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }

    @Test fun narrowWidthAnd200PercentFontKeepHeaderSelectorAndTargetsAccessibleAndZeroCategoriesVisible() {
        val settings = createSettings()
        runBlocking {
            accounts.addAccount("amex", AccountStatus.CONNECTED, now)
            cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)
            cards.applyCardBenefits(
                amexPlat,
                assignBenefitKeys(
                    amexPlat,
                    listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline Fee Credit", 5_000, 15_000, 20_000, "Annual", false)),
                ),
                now,
            )
            settings.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        }
        val viewModel = BenefitsViewModel(cards, StaticCatalogRepository(), accounts, { now }, ZoneOffset.UTC, Locale.US,
            displaySettings = settings, offers = offersRepo)
        var searchClicked = 0

        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2.0f)) {
                MileStoneTheme {
                    Box(Modifier.width(320.dp)) {
                        BenefitsScreen(
                            viewModel = viewModel,
                            onOpenCard = {},
                            onOpenProgram = {},
                            onSearch = { searchClicked++ },
                        )
                    }
                }
            }
        }

        rule.waitUntil(3_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_PROGRAM").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription("Search").assertIsDisplayed().performClick()
        assertEquals(1, searchClicked)

        // Zero-count Welcome bonus remains visible; expanding it shows a clear empty message.
        val list = rule.onNodeWithTag("benefitsCategoryList")
        rule.onNodeWithTag("overviewCategory_WELCOME_BONUS").performClick()
        list.performScrollToNode(hasTestTag("categoryEmpty_WELCOME_BONUS"))
        rule.onNodeWithTag("categoryEmpty_WELCOME_BONUS").assertIsDisplayed()
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardToggle_CREDITS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008").assertHeightIsAtLeast(48.dp)
    }
}
