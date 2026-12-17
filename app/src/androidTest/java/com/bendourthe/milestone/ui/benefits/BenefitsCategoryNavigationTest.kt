package com.bendourthe.milestone.ui.benefits

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.db.RoomOfferCardLinkRepository
import com.bendourthe.milestone.data.db.RoomOffersRepository
import com.bendourthe.milestone.data.settings.DataStoreBenefitsDisplaySettings
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.ui.BenefitDetails
import com.bendourthe.milestone.ui.CardBenefits
import com.bendourthe.milestone.ui.MileStoneApp
import com.bendourthe.milestone.ui.catalog.CatalogViewModel
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import com.bendourthe.milestone.ui.offers.OffersBrowsing
import com.bendourthe.milestone.ui.offers.OffersViewModel
import com.bendourthe.milestone.ui.search.SearchViewModel
import com.bendourthe.milestone.ui.settings.SettingsViewModel
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Real Room + DataStore + MileStoneApp navigation tests for v0.7.0 Category Grouping; zero issuer calls. */
@RunWith(AndroidJUnit4::class)
class BenefitsCategoryNavigationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val catalog = StaticCatalogRepository()
    private val today = LocalDate.of(2026, 12, 9)
    private val todayEpochDay = today.toEpochDay()
    private val now = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private val settingsRepo = object : SettingsRepository {
        override val sortMode = MutableStateFlow(SortMode.ALPHABETICAL)
        override val refreshInterval = MutableStateFlow(RefreshInterval.WEEKLY)
        override suspend fun setSortMode(mode: SortMode) { sortMode.value = mode }
        override suspend fun setRefreshInterval(interval: RefreshInterval) { refreshInterval.value = interval }
    }

    private lateinit var db: MileStoneDatabase
    private lateinit var accounts: RoomAccountRepository
    private lateinit var cards: RoomCardRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private lateinit var offers: RoomOffersRepository
    private lateinit var prefs: DataStoreBenefitsDisplaySettings
    private lateinit var preferenceFile: File
    private lateinit var nav: NavHostController
    private val preferenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshCount = AtomicInteger(0)

    private val amexKey = CardKey("amex", "71008")
    private lateinit var chasePersKey: CardKey
    private lateinit var chaseBizKey: CardKey

    @Before fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        accounts = RoomAccountRepository(db)
        cards = RoomCardRepository(db)
        links = RoomOfferCardLinkRepository(db)
        offers = RoomOffersRepository(db)
        preferenceFile = File(context.cacheDir, "benefits-category-${UUID.randomUUID()}.preferences_pb")
        prefs = DataStoreBenefitsDisplaySettings(PreferenceDataStoreFactory.create(scope = preferenceScope) { preferenceFile })

        accounts.addAccount("amex", AccountStatus.CONNECTED, now)
        accounts.addAccount("chase", AccountStatus.CONNECTED, now)
        cards.applyCardList("amex", CardList.from(listOf(CardDraft("Platinum Card", "71008")), true), now)

        val persConn = Connection("conn_pers", "chase", CardSegment.PERSONAL, 0, now)
        val bizConn = Connection("conn_biz", "chase", CardSegment.BUSINESS, 1, now)
        cards.addConnection(persConn)
        cards.addConnection(bizConn)
        val persBinding = "a".repeat(64)
        val bizBinding = "b".repeat(64)
        cards.applyConnectionInventory(
            ConnectionInventory(
                "chase",
                persConn.connectionId,
                listOf(SourceCard(persBinding, "Sapphire Reserve", "4455", CardSegment.PERSONAL)),
                complete = true,
            ),
            now,
        )
        cards.applyConnectionInventory(
            ConnectionInventory(
                "chase",
                bizConn.connectionId,
                listOf(SourceCard(bizBinding, "Ink Business Preferred", "4455", CardSegment.BUSINESS)),
                complete = true,
            ),
            now,
        )
        chasePersKey = checkNotNull(cards.cardKeyForBinding("chase", persBinding))
        chaseBizKey = checkNotNull(cards.cardKeyForBinding("chase", bizBinding))

        cards.applyCardBenefits(
            amexKey,
            assignBenefitKeys(
                amexKey,
                listOf(
                    BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline Fee Credit", 5_000, 15_000, 20_000, "Annual", false, LocalDate.of(2026, 12, 31)),
                    BenefitDraft(BenefitSection.SPEND_PROGRESS, "Lounge Access", 100_000, 6_400_000, 7_500_000, "Annual", false),
                    BenefitDraft(BenefitSection.LISTED, "Purchase Protection", null, null, null, null, false, description = "Covers items", enrollment = Enrollment.ENROLLED, issuerKey = "pp"),
                ),
            ),
            now,
        )
        cards.applyCardBenefits(
            chasePersKey,
            assignBenefitKeys(
                chasePersKey,
                listOf(
                    BenefitDraft(BenefitSection.CREDIT_EARNED, "Travel Credit", 10_000, 20_000, 30_000, "Annual", false),
                    BenefitDraft(BenefitSection.OTHER, "DashPass Perk", null, null, null, null, false),
                ),
            ),
            now,
        )
        cards.applyCardBenefits(
            chaseBizKey,
            assignBenefitKeys(
                chaseBizKey,
                listOf(
                    BenefitDraft(BenefitSection.SPEND_PROGRESS, "Welcome Bonus Offer", 300_000, 500_000, 800_000, "3 months", false),
                ),
            ),
            now,
        )
        prefs.setWelcomeBonus(amexKey, WelcomeBonusSetup(200_000, 800_000, LocalDate.of(2027, 2, 1), "100k points"))
        prefs.setCollapsed(amexKey, BenefitsCategory.CREDITS, true)

        // Seed confirmed added merchant offers for both Chase cards (same offer id, distinct cards with same 4455 ending).
        val persOfferSrc = OfferSourceKey(persConn.connectionId, OfferSourceKind.CHASE_ACCOUNT, "c".repeat(64))
        val bizOfferSrc = OfferSourceKey(bizConn.connectionId, OfferSourceKind.CHASE_ACCOUNT, "d".repeat(64))
        links.recordSource(PendingOfferCard(persOfferSrc, now, now, "Sapphire Reserve", "4455"))
        links.recordSource(PendingOfferCard(bizOfferSrc, now, now, "Ink Business Preferred", "4455"))
        val persPending = links.observePending("chase").first().single { it.key == persOfferSrc }
        val bizPending = links.observePending("chase").first().single { it.key == bizOfferSrc }
        assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(persOfferSrc, persPending.generation, chasePersKey))
        assertEquals(OfferLinkConfirmation.CONFIRMED, links.confirmByUser(bizOfferSrc, bizPending.generation, chaseBizKey))

        val persOffer = MerchantOffer(chasePersKey, "shared-coffee", "Coffee Roasters", "10% back",
            description = "Up to $10 back", enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 14)
        val bizOffer = MerchantOffer(chaseBizKey, "shared-coffee", "Coffee Roasters", "10% back",
            description = "Up to $10 back", enrollment = OfferEnrollment.ADDED, eligibility = OfferEligibility.ELIGIBLE,
            presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 14)
        val persGen = checkNotNull(db.offerCardLinkDao().source(persOfferSrc.connectionId, persOfferSrc.kind.name, persOfferSrc.accountHash)).generation
        val bizGen = checkNotNull(db.offerCardLinkDao().source(bizOfferSrc.connectionId, bizOfferSrc.kind.name, bizOfferSrc.accountHash)).generation
        assertEquals(OfferWrite.APPLIED, offers.applyRead(OfferRead(persOfferSrc, chasePersKey, persGen, now, OfferReadStatus.COMPLETE, listOf(persOffer))))
        assertEquals(OfferWrite.APPLIED, offers.applyRead(OfferRead(bizOfferSrc, chaseBizKey, bizGen, now, OfferReadStatus.COMPLETE, listOf(bizOffer))))
    }

    @After fun tearDown(): Unit = runBlocking {
        rule.waitForIdle()
        preferenceScope.coroutineContext[Job]!!.cancelAndJoin()
        db.close()
        preferenceFile.delete()
    }

    private fun launchApp(fontScale: Float = 1f, widthDp: Int? = null): BenefitsViewModel {
        val dashboard = DashboardViewModel(
            catalog, ObserveDashboard(accounts, catalog), settingsRepo, accounts,
            MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap()),
            requestRefreshAll = { refreshCount.incrementAndGet() },
            requestScopedPageRefresh = { _, _ -> refreshCount.incrementAndGet() },
        )
        val benefits = BenefitsViewModel(cards, catalog, accounts, { now }, ZoneOffset.UTC, Locale.US,
            displaySettings = prefs, offers = offers)
        val offersVm = OffersViewModel(cards, catalog, accounts, offers = offers, cardLinks = links)
        val add = CatalogViewModel(catalog, accounts, debounceMs = 0)
        val settingsVm = SettingsViewModel(settingsRepo)
        val content: @Composable () -> Unit = {
            nav = rememberNavController()
            val body: @Composable () -> Unit = {
                MileStoneApp(
                    dashboardViewModel = dashboard,
                    catalogViewModel = add,
                    settingsViewModel = settingsVm,
                    catalog = catalog,
                    versionName = "0.7.0",
                    navController = nav,
                    benefitsViewModel = benefits,
                    createSearchViewModel = { SearchViewModel(accounts, cards, catalog, prefs, { now }, ZoneOffset.UTC, Locale.US, offers = offers) },
                    offersViewModel = offersVm,
                )
            }
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
                MileStoneTheme {
                    if (widthDp != null) Box(Modifier.width(widthDp.dp)) { body() } else body()
                }
            }
        }
        rule.setContent(content)
        return benefits
    }

    @Test fun categoryModePreservesExactCardOfferNavigationBackAndIndependentCollapse() {
        launchApp()
        // Open Benefits tab and switch to By category.
        rule.onNodeWithText("Benefits").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("groupingMode_BY_CATEGORY").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }

        val list = rule.onNodeWithTag("benefitsCategoryList")

        // Expand Credits (its cards open with it), then collapse and re-expand Amex Platinum.
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardToggle_CREDITS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008").performClick()
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

        // Open Chase Personal card from Credits header body -> verify CardBenefits -> press Back.
        list.performScrollToNode(hasTestTag("categoryCardBody_CREDITS_chase_${chasePersKey.cardId}"))
        rule.onNodeWithTag("categoryCardBody_CREDITS_chase_${chasePersKey.cardId}").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cardBenefitsList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Sapphire Reserve").assertExists()
        rule.onNodeWithContentDescription("Back to Benefits").performClick()

        // Back restores By category and keeps Amex Platinum collapsed in Credits.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected()
        list.performScrollToNode(hasTestTag("categoryCardToggle_CREDITS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))

        // Expand Merchant offers (cards open with it), open the Chase Business shared offer -> verify OfferDetails -> press Back.
        list.performScrollToNode(hasTestTag("overviewCategory_MERCHANT_OFFERS"))
        rule.onNodeWithTag("overviewCategory_MERCHANT_OFFERS").performClick()
        list.performScrollToNode(hasTestTag("categoryOffer_chase_${chaseBizKey.cardId}_shared-coffee"))
        rule.onNodeWithTag("categoryOffer_chase_${chaseBizKey.cardId}_shared-coffee").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("offerDetails").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Coffee Roasters").assertExists()
        rule.onNodeWithText("Ink Business Preferred").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()

        // Back restores By category with Merchant offers still expanded.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected()
        list.performScrollToNode(hasTestTag("overviewCategory_MERCHANT_OFFERS"))
        rule.onNodeWithTag("overviewCategory_MERCHANT_OFFERS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))

        // Card-detail collapse preference in DataStore was never overwritten, and zero refreshes fired.
        val storedCardPrefs = runBlocking { prefs.observe(amexKey).first() }
        assertTrue(BenefitsCategory.CREDITS in storedCardPrefs.collapsed)
        assertEquals(0, refreshCount.get())
    }

    @Test fun searchFromCategoryModeRevealsCollapsedItemAndReturnsToCategoryContext() {
        launchApp()
        rule.onNodeWithText("Benefits").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("groupingMode_BY_CATEGORY").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }

        // Open Search from Category mode, search for DashPass (inside collapsed Other benefits), open exact card, then Back twice.
        rule.onNodeWithContentDescription("Search").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("globalSearchQuery").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("globalSearchQuery").performTextInput("DashPass")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("DashPass Perk", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("DashPass Perk", substring = true).onFirst().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cardBenefitsList").fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("DashPass Perk", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("DashPass Perk", useUnmergedTree = true).assertExists()

        // Back to Search keeps query intact.
        rule.onNodeWithContentDescription("Back to Benefits").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("globalSearchQuery").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("globalSearchQuery").assertTextContains("DashPass")

        // Back to Benefits restores Category mode with Other benefits still collapsed.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected()
        val list = rule.onNodeWithTag("benefitsCategoryList")
        list.performScrollToNode(hasTestTag("overviewCategory_OTHER_BENEFITS"))
        rule.onNodeWithTag("overviewCategory_OTHER_BENEFITS")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertEquals(0, refreshCount.get())
    }

    @Test fun removingOpenedCardPopsBackWithoutSubstitutingSameEndingCard() {
        launchApp()
        rule.onNodeWithText("Benefits").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("groupingMode_BY_CATEGORY").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }

        val list = rule.onNodeWithTag("benefitsCategoryList")
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardBody_CREDITS_chase_${chasePersKey.cardId}"))
        rule.onNodeWithTag("categoryCardBody_CREDITS_chase_${chasePersKey.cardId}").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cardBenefitsList").fetchSemanticsNodes().isNotEmpty() }

        // Remove the Personal connection (which owns chasePersKey ending 4455) while Business card ending 4455 remains.
        runBlocking { cards.removeConnection("conn_pers") }

        // CardBenefits pops back to Benefits Category view (never substituting the same-ending Business card).
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected()
        assertEquals(0, refreshCount.get())
    }

    @Test fun narrowDoubleFontLayoutKeepsControlsActionableWith48DpTargets() {
        launchApp(fontScale = 2.0f, widthDp = 320)
        rule.onNodeWithText("Benefits").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("groupingMode_BY_CATEGORY").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("groupingMode_BY_PROGRAM").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("benefitsCategoryList").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        val list = rule.onNodeWithTag("benefitsCategoryList")
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        list.performScrollToNode(hasTestTag("categoryCardToggle_CREDITS_amex_71008"))
        rule.onNodeWithTag("categoryCardToggle_CREDITS_amex_71008").assertHeightIsAtLeast(48.dp)
        assertEquals(0, refreshCount.get())
    }

    @Test fun syntheticScaleCorpus25Programs100Cards2000BenefitsTimingObservation() {
        val sources = mutableListOf<CategoryCardSource>()
        var expectedBenefits = 0
        var expectedOffers = 0
        val template = catalog.program("amex")!!
        for (p in 0 until 25) {
            val program = template.copy(
                programId = "prog$p",
                displayName = "Institution %02d".format(p),
                loginUrl = "https://prog$p.example.com/login",
            )
            for (c in 0 until 4) {
                val idx = p * 4 + c
                val cardId = "c_%016x".format(idx + 1)
                val card = Card(program.programId, "%04d".format(idx % 10), "Card $idx", c, now, now,
                    cardId = cardId, segment = if (c % 2 == 0) CardSegment.PERSONAL else CardSegment.BUSINESS)
                val drafts = (0 until 20).map { b ->
                    val sec = when (b % 4) {
                        0 -> BenefitSection.CREDIT_EARNED
                        1 -> BenefitSection.SPEND_PROGRESS
                        2 -> BenefitSection.OTHER
                        else -> BenefitSection.LISTED
                    }
                    BenefitDraft(sec, "Benefit $b", 100L * b, 500L, 500L + 100L * b, "Annual", false,
                        issuerKey = if (sec == BenefitSection.LISTED) "k$b" else null)
                }
                val rows = assignBenefitKeys(card.key, drafts)
                val pPrefs = BenefitsDisplayPreferences(
                    sort = BenefitsSort.entries[idx % BenefitsSort.entries.size],
                    completedLast = idx % 2 == 0,
                    welcomeBonus = if (idx % 5 == 0) WelcomeBonusSetup(10_000, 100_000, today.plusDays(30), "Bonus") else null,
                )
                expectedBenefits += BenefitsViewModel.page(card, rows, now, ZoneOffset.UTC, Locale.US, pPrefs).sections.sumOf { it.items.size }
                val offer = MerchantOffer(card.key, "shared", "Merchant ${idx % 10}", "5% back",
                    enrollment = if (idx % 3 == 0) OfferEnrollment.ADDED else OfferEnrollment.NOT_ADDED,
                    presence = OfferPresence.LISTED, sourceFresh = true, expiryEpochDay = todayEpochDay + 14)
                if (OffersBrowsing.isCurrent(offer, todayEpochDay)) expectedOffers++
                sources += CategoryCardSource(program, card, rows, pPrefs,
                    OfferSnapshot(card.key, OfferReadStatus.COMPLETE, listOf(offer), now))
            }
        }
        assertTrue(expectedBenefits >= 2000)
        val startNs = SystemClock.elapsedRealtimeNanos()
        val projected = BenefitsCategoryProjection.project(sources, now, ZoneOffset.UTC, Locale.US, hasOfferSource = true)
        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000.0
        Log.i("MileStoneCategoryTiming", "Synthetic scale projection (25 programs, 100 cards, $expectedBenefits benefits, $expectedOffers offers): %.2f ms".format(Locale.US, elapsedMs))
        assertEquals(expectedBenefits, projected.filter { it.category != BenefitsOverviewCategory.MERCHANT_OFFERS }.sumOf { it.itemCount })
        assertEquals(expectedOffers, projected.single { it.category == BenefitsOverviewCategory.MERCHANT_OFFERS }.itemCount)
    }

    // --- v0.10.0 Phase 4: benefit details ---

    private fun waitTag(tag: String) = rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun waitText(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun storedKey(card: CardKey, title: String) = runBlocking { cards.observeBenefits(card).first() }.first { it.title == title }.stableKey

    private fun openCardPage(card: CardKey) {
        rule.runOnIdle { nav.navigate(CardBenefits(card.programId, card.cardId)) }
        waitTag("cardBenefitsList")
    }

    private fun openDetails(card: CardKey, key: String) {
        rule.runOnIdle { nav.navigate(BenefitDetails(card.programId, card.cardId, key)) }
        waitTag("benefitDetails")
    }

    @Test fun aCardPageCreditOpensDetailsWithEverythingStored() {
        launchApp()
        openCardPage(amexKey)
        val list = rule.onNodeWithTag("cardBenefitsList")
        // This card's Credits section is saved collapsed.
        list.performScrollToNode(hasTestTag("category_CREDITS"))
        rule.onNodeWithTag("category_CREDITS").performClick()
        val key = storedKey(amexKey, "Airline Fee Credit")
        list.performScrollToNode(hasTestTag("benefitRow:$key"))
        rule.onNodeWithTag("benefitRow:$key").assert(hasClickAction()).performClick()
        waitTag("benefitDetailsTitle")
        rule.onNodeWithTag("benefitDetailsTitle").assertTextEquals("Airline Fee Credit")
        rule.onNodeWithText("\u202671008", substring = true).assertExists()
        rule.onNodeWithText("$50/$200").assertExists()
        rule.onNodeWithText("Period: Annual").assertExists()
        rule.onNodeWithText("Ends Dec 31, 2026").assertExists()
        rule.onNodeWithTag("benefitReminder").assertTextEquals("No reminder for this credit")
        rule.onNodeWithTag("benefitTerms").assertTextEquals("Terms not read yet")
        rule.onNodeWithContentDescription("Back").performClick()
        waitTag("cardBenefitsList")
        assertEquals(0, refreshCount.get())
    }

    @Test fun aMergedListedCreditAndTheLocalWelcomeBonusOpenTheirDetails() {
        runBlocking {
            cards.applyCardBenefits(amexKey, assignBenefitKeys(amexKey, listOf(
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Airline Fee Credit", 5_000, 15_000, 20_000, "Annual", false, LocalDate.of(2026, 12, 31)),
                BenefitDraft(BenefitSection.LISTED, "Airline Fee Credit", null, null, null, null, false, description = "Listed note", enrollment = Enrollment.ENROLLED),
            )), now)
        }
        launchApp()
        val listed = runBlocking { cards.observeBenefits(amexKey).first() }.single { it.section == BenefitSection.LISTED }.stableKey
        openDetails(amexKey, listed)
        waitTag("benefitDetailsTitle")
        rule.onNodeWithTag("benefitDetailsTitle").assertTextEquals("Airline Fee Credit")
        rule.onNodeWithText("$50/$200").assertExists()
        rule.onNodeWithText("Listed note").assertExists()
        rule.onNodeWithTag("benefitDetailsEnrollment").assertTextEquals("Enrolled")
        rule.onNodeWithContentDescription("Back").performClick()

        openCardPage(amexKey)
        val list = rule.onNodeWithTag("cardBenefitsList")
        list.performScrollToNode(hasTestTag("benefitRow:local:welcome"))
        rule.onNodeWithTag("benefitRow:local:welcome").performClick()
        waitTag("benefitDetailsTitle")
        rule.onNodeWithTag("benefitDetailsTitle").assertTextEquals("Welcome bonus")
        rule.onNodeWithTag("benefitReminder").assertTextEquals("No reminders for this kind of benefit")
    }

    @Test fun aCategoryViewBenefitOpensItsDetails() {
        launchApp()
        rule.onNodeWithText("Benefits").performClick()
        waitTag("groupingMode_BY_CATEGORY")
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").performClick()
        waitTag("benefitsCategoryList")
        val list = rule.onNodeWithTag("benefitsCategoryList")
        list.performScrollToNode(hasTestTag("overviewCategory_CREDITS"))
        rule.onNodeWithTag("overviewCategory_CREDITS").performClick()
        val key = storedKey(chasePersKey, "Travel Credit")
        list.performScrollToNode(hasTestTag("benefitRow:$key"))
        rule.onNodeWithTag("benefitRow:$key").performClick()
        waitTag("benefitDetailsTitle")
        rule.onNodeWithTag("benefitDetailsTitle").assertTextEquals("Travel Credit")
        rule.onNodeWithContentDescription("Back").performClick()
        waitTag("benefitsCategoryList")
        rule.onNodeWithTag("groupingMode_BY_CATEGORY").assertIsSelected()
    }

    @Test fun aChangedPeriodStillOpensAndARemovedBenefitSaysSo() {
        val january = assignBenefitKeys(amexKey, listOf(
            BenefitDraft(BenefitSection.CREDIT_EARNED, "Monthly Credit", 0, 1_000, 1_000, "January", false))).single().stableKey
        runBlocking {
            cards.applyCardBenefits(amexKey, assignBenefitKeys(amexKey, listOf(
                BenefitDraft(BenefitSection.CREDIT_EARNED, "Monthly Credit", 0, 1_000, 1_000, "February", false))), now)
        }
        launchApp()
        openDetails(amexKey, january)
        waitTag("benefitDetailsTitle")
        rule.onNodeWithTag("benefitDetailsTitle").assertTextEquals("Monthly Credit")
        rule.onNodeWithText("Period: February").assertExists()
        runBlocking { cards.applyCardBenefits(amexKey, emptyList(), now + 1) }
        waitTag("benefitGone")
        rule.onNodeWithTag("benefitGone").assertTextEquals("This benefit is no longer listed")
        rule.onNodeWithText("Back").performClick()
    }
}
