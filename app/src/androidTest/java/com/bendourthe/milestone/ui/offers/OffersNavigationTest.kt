package com.bendourthe.milestone.ui.offers

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.ui.*
import com.bendourthe.milestone.ui.benefits.BenefitsViewModel
import com.bendourthe.milestone.ui.catalog.CatalogViewModel
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import com.bendourthe.milestone.ui.search.SearchViewModel
import com.bendourthe.milestone.ui.settings.SettingsViewModel
import com.bendourthe.milestone.ui.theme.AuroraBackground
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/** Real app routes over isolated synthetic Room data, with a read-only supplied offer source. */
@RunWith(AndroidJUnit4::class)
class OffersNavigationTest {
    // Pair queued background effect resumes with the matching UI clock and idling strategy.
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: MileStoneDatabase
    private lateinit var accounts: RoomAccountRepository
    private lateinit var cards: RoomCardRepository
    private lateinit var nav: NavHostController
    private val models = ViewModelStore()
    private val manualRefreshes = mutableListOf<com.bendourthe.milestone.sync.RefreshPage>()
    private val scopedRefreshes = mutableListOf<Pair<com.bendourthe.milestone.sync.RefreshPage, com.bendourthe.milestone.sync.RefreshTarget>>()
    private val stoppedPages = mutableListOf<com.bendourthe.milestone.sync.RefreshPage>()
    private val activePages = MutableStateFlow<Set<com.bendourthe.milestone.sync.RefreshPage>>(emptySet())
    private val refreshProgress = MutableStateFlow<Map<com.bendourthe.milestone.sync.RefreshPage, com.bendourthe.milestone.sync.RefreshProgress>>(emptyMap())
    private val completedOffersRefresh = MutableStateFlow<com.bendourthe.milestone.sync.OffersRefreshResult?>(null)
    private val catalog = StaticCatalogRepository()
    private val first = CardKey("chase", "c_0000000000000001")
    private val second = CardKey("chase", "c_0000000000000002")
    private val unknown = CardKey("chase", "c_0000000000000003")
    private val snapshots = MutableStateFlow<Map<CardKey, OfferSnapshot>>(emptyMap())
    private val evidenceId = InstrumentationRegistry.getArguments().getString("offersEvidenceRunId")?.let { value ->
        UUID.fromString(value).toString().also { require(it == value) }
    } ?: UUID.randomUUID().toString()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val settings = object : SettingsRepository {

        override val sortMode = MutableStateFlow(SortMode.ALPHABETICAL)
        override val refreshInterval = MutableStateFlow(RefreshInterval.WEEKLY)
        override suspend fun setSortMode(mode: SortMode) { sortMode.value = mode }
        override suspend fun setRefreshInterval(interval: RefreshInterval) { refreshInterval.value = interval }
    }

    @Before fun setup(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        accounts = RoomAccountRepository(db)
        cards = RoomCardRepository(db)
        accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
        accounts.addAccount("amex", AccountStatus.CONNECTED, 2)
        listOf(first to "CHASE SAPPHIRE", second to "Ink Business Preferred", unknown to "Unfamiliar product").forEachIndexed { index, (key, name) ->
            db.cardDao().upsertCard(CardEntity(key.programId, key.cardId, "1008", name, index, 1, null))
        }
        snapshots.value = mapOf(
            first to OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(MerchantOffer(first, "shared-campaign", "Fixture merchant", "First card offer",
                eligibility = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.ADDED))),
            second to OfferSnapshot(second, OfferReadStatus.PARTIAL, listOf(MerchantOffer(second, "shared-campaign", "Fixture merchant", "Second card offer",
                enrollment = OfferEnrollment.ADDED))),
        )
    }

    @After fun close() {
        rule.runOnIdle { models.clear() }
        db.close()
    }

    private fun launchApp(
        fontScale: Float = 1f,
        suppliedOffers: Boolean = true,
        automation: Boolean = false,
        benefitsCards: CardRepository = cards,
    ) {
        val dashboard = DashboardViewModel(catalog, ObserveDashboard(accounts, catalog), settings, accounts,
            MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap()), requestPageRefresh = { manualRefreshes += it },
            refreshingPages = activePages, refreshProgress = refreshProgress,
            offersRefreshResult = completedOffersRefresh, dismissOffersRefreshResult = { completedOffersRefresh.value = null },
            requestScopedPageRefresh = { page, target -> manualRefreshes += page; scopedRefreshes += page to target },
            requestStopPage = { page -> stoppedPages += page; activePages.value = activePages.value - page; refreshProgress.value = refreshProgress.value - page }
        ).also { models.put("dashboard", it) }
        val benefits = BenefitsViewModel(benefitsCards, catalog, accounts).also { models.put("benefits", it) }
        val add = CatalogViewModel(catalog, accounts, debounceMs = 0).also { models.put("catalog", it) }
        val prefs = SettingsViewModel(settings).also { models.put("settings", it) }
        val source = OffersRepository { key -> snapshots.map { it[key] ?: OfferSnapshot(key) } }
        val offers = (if (suppliedOffers) OffersViewModel(cards, catalog, accounts, source, actions = if (automation) RoomOfferActionLedger(db) else null)
            else OffersViewModel(cards, catalog, accounts)).also { models.put("offers", it) }
        rule.setContent {
            nav = rememberNavController()
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MileStoneTheme { AuroraBackground(Modifier.fillMaxSize()) {
                    MileStoneApp(dashboard, add, prefs, catalog, "fixture", nav, benefitsViewModel = benefits,
                        createSearchViewModel = { SearchViewModel(accounts, cards, catalog, offers = source.takeIf { suppliedOffers }) }, offersViewModel = offers)
                } }
            }
        }
    }

    @Test fun primaryRefreshButtonsUseTheMatchingScopeAndRequireConfirmation() {
        launchApp()
        val pages = listOf("Programs" to com.bendourthe.milestone.sync.RefreshPage.PROGRAMS,
            "Benefits" to com.bendourthe.milestone.sync.RefreshPage.BENEFITS, "Offers" to com.bendourthe.milestone.sync.RefreshPage.OFFERS)
        pages.forEachIndexed { index, (label, page) ->
            if (index > 0) tab(label)
            waitTag("refresh${page.name}")
            rule.onNodeWithContentDescription("Search").assertIsDisplayed()
            rule.onNodeWithContentDescription("Filter ${label.lowercase()}").assertIsDisplayed()
            rule.onNodeWithContentDescription("Sort ${label.lowercase()}").assertIsDisplayed()
            val refresh = rule.onNodeWithTag("refresh${page.name}")
            refresh.assertIsEnabled().performClick(); waitTag("pageRefreshConfirmation")
            rule.runOnIdle { assertEquals(index, manualRefreshes.size) }
            rule.onNodeWithText("Refresh ${label.lowercase()}?").assertIsDisplayed()
            if (label == "Offers") {
                rule.onNodeWithTag("refreshScope").assertDoesNotExist()
                rule.onNodeWithText("Check supported programs for cards, add new offers if enabled, and remove expired offers.")
                    .assertIsDisplayed()
            }
            snapshot("page-refresh-normal-${label.lowercase()}")
            rule.onNodeWithText("Cancel").performClick()
            rule.runOnIdle { assertEquals(index, manualRefreshes.size) }
            snapshot("page-controls-${label.lowercase()}")
            refresh.performClick(); waitTag("confirmPageRefresh")
            rule.onNodeWithTag("confirmPageRefresh").performClick()
            rule.runOnIdle { assertEquals(page, manualRefreshes.last()); assertEquals(index + 1, manualRefreshes.size) }
        }
    }

    @Test fun programCategoryFilterChangesVisibleProgramsAndKeepsSavedOrderMode() {
        runBlocking { accounts.addAccount("delta", AccountStatus.CONNECTED, 3); settings.setSortMode(SortMode.CUSTOM) }
        launchApp(); waitTag("dashboardList")
        rule.onNodeWithContentDescription("Filter programs").performClick()
        val category = catalog.program("delta")!!.category.label
        rule.onNode(hasText(category) and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithText(catalog.program("delta")!!.displayName).assertIsDisplayed()
        rule.onNodeWithText("Chase").assertDoesNotExist()
        rule.runOnIdle { assertEquals(SortMode.CUSTOM, settings.sortMode.value) }
        rule.onNodeWithContentDescription("Filter programs").performClick()
        rule.onNode(hasText("All programs") and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithTag("dashboardList").performScrollToNode(hasText("Chase"))
        rule.onNodeWithText("Chase").assertIsDisplayed()
    }

    @Test fun benefitsFilterAndSortReachTheExpectedCards() {
        runBlocking {
            val rows = (0..1).map { index -> Benefit(first, "fixture_$index", BenefitSection.LISTED, index, "Fixture benefit $index",
                null, null, null, null, null, null, false) }
            cards.applyCardBenefits(first, rows, 1, setOf(BenefitSection.LISTED))
        }
        launchApp(); tab("Benefits"); waitTag("benefitsInstitutions")
        rule.onNodeWithContentDescription("Filter benefits").performClick()
        rule.onNode(hasText("Chase") and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithTag("benefitsInstitutions").onChildren().assertCountEquals(1)
        rule.onNodeWithTag("benefitsInstitutions").onChild().performClick(); waitTag("benefitsList")
        rule.onNodeWithContentDescription("Sort benefits").performClick()
        rule.onNode(hasText("Most benefits") and hasAnyAncestor(isPopup())).performClick()
        val preferred = hasContentDescription("Sapphire Preferred", substring = true)
        val ink = hasContentDescription("Ink Business Preferred", substring = true)
        rule.waitUntil(10_000) {
            runCatching { rule.onNode(preferred).fetchSemanticsNode().boundsInRoot.top < rule.onNode(ink).fetchSemanticsNode().boundsInRoot.top }.getOrDefault(false)
        }
        rule.onNodeWithContentDescription("Filter benefits").performClick()
        rule.onNode(hasText("Ink Business Preferred") and hasAnyAncestor(isPopup())).performClick()
        rule.onNode(ink).assertIsDisplayed()
        rule.onNode(preferred).assertDoesNotExist()
    }

    @Test fun emptyOffersStillShowsTheSharedDisabledControls() {
        runBlocking {
            accounts.removeAccount("chase")
            accounts.removeAccount("amex")
            accounts.addAccount("delta", AccountStatus.CONNECTED, 3)
        }
        launchApp(); tab("Offers"); waitText("Add a supported program to load its offers")
        for (name in listOf("Search", "Refresh offers", "Filter offers", "Sort offers")) {
            rule.onNodeWithContentDescription(name).assertIsDisplayed().assertIsNotEnabled()
        }
    }

    @Test fun primaryPullRefreshUsesTheSameConfirmationWithoutStartingWork() {
        val benefitsLoaded = MutableStateFlow(false)
        val delayedBenefitsCards = object : CardRepository by cards {
            override fun observeCards(programId: String): Flow<List<Card>> = flow {
                benefitsLoaded.first { it }
                emitAll(cards.observeCards(programId))
            }
        }
        launchApp(benefitsCards = delayedBenefitsCards)
        listOf("Programs" to "programsPullRefresh", "Benefits" to "benefitsPullRefresh", "Offers" to "offersPullRefresh").forEachIndexed { index, (label, tag) ->
            if (index > 0) tab(label)
            waitTag(tag)
            val refresh = hasContentDescription("Refresh ${label.lowercase()}")
            fun pullDown() = rule.onNodeWithTag(tag).performTouchInput {
                swipeDown(startY = top + 12f, endY = bottom - 12f, durationMillis = 700)
            }
            if (label == "Benefits") {
                rule.onNode(refresh).assertIsNotEnabled()
                pullDown()
                rule.onNodeWithTag("pageRefreshConfirmation").assertDoesNotExist()
                benefitsLoaded.value = true
            }
            rule.waitUntil(10_000) { rule.onAllNodes(refresh and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            pullDown()
            waitTag("pageRefreshConfirmation")
            rule.onNodeWithText("Refresh ${label.lowercase()}?").assertIsDisplayed()
            rule.runOnIdle { assertTrue(manualRefreshes.isEmpty()) }
            rule.onNodeWithText("Cancel").performClick()
        }
    }

    @Test fun benefitsSearchHasOnlyBenefitsWhileProgramsSearchRemainsGlobal() {
        launchApp(); tab("Benefits"); waitTag("benefitsInstitutions")
        rule.onNodeWithContentDescription("Search").performClick(); waitTag("globalSearchQuery")
        rule.onNodeWithTag("searchTabBENEFITS").assertIsDisplayed()
        rule.onNodeWithTag("searchTabREWARDS").assertDoesNotExist()
        rule.onNodeWithTag("searchTabOFFERS").assertDoesNotExist()
        rule.onNodeWithTag("globalSearchQuery").performTextInput("Fixture merchant")
        rule.onNodeWithText("First card offer").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick()
        tab("Programs")
        rule.onNodeWithContentDescription("Search").performClick(); waitTag("globalSearchQuery")
        rule.onNodeWithTag("searchTabREWARDS").assertIsDisplayed()
        rule.onNodeWithTag("searchTabBENEFITS").assertIsDisplayed()
        rule.onNodeWithTag("searchTabOFFERS").assertIsDisplayed()
    }

    @Test fun offersConfirmationControlsRemainReachableAtLargeText() {
        launchApp(fontScale = 1.8f); tab("Offers"); waitTag("storedOffers")
        for (name in listOf("Search", "Refresh offers", "Filter offers", "Sort offers")) rule.onNodeWithContentDescription(name).assertIsDisplayed()
        snapshot("page-controls-large-offers")
        rule.onNodeWithContentDescription("Refresh offers").performClick(); waitTag("pageRefreshConfirmation")
        rule.onNodeWithTag("confirmPageRefresh").assertIsDisplayed()
        snapshot("page-refresh-large-confirmation")
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertTrue(manualRefreshes.isEmpty()) }
    }

    @Test fun benefitsRefreshFollowsTheFilteredProgramAndSelectedCard() {
        val page = com.bendourthe.milestone.sync.RefreshPage.BENEFITS
        launchApp(); tab("Benefits"); waitTag("benefitsInstitutions")
        rule.onNodeWithContentDescription("Filter benefits").performClick()
        rule.onNode(hasText("Chase") and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithContentDescription("Refresh benefits").performClick(); waitTag("refreshScope")
        rule.onNodeWithTag("refreshScope").assertTextEquals("Chase")
        rule.onNodeWithTag("confirmPageRefresh").performClick()
        rule.runOnIdle { assertEquals(page to com.bendourthe.milestone.sync.RefreshTarget("chase"), scopedRefreshes.last()) }
        rule.onNodeWithTag("benefitsInstitutions").onChild().performClick(); waitTag("benefitsList")
        rule.onNodeWithContentDescription("Refresh benefits").performClick(); waitTag("refreshScope")
        rule.onNodeWithTag("refreshScope").assertTextEquals("Chase")
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithContentDescription("Filter benefits").performClick()
        rule.onNode(hasText("Ink Business Preferred") and hasAnyAncestor(isPopup())).performClick()
        rule.onNodeWithContentDescription("Refresh benefits").performClick(); waitTag("refreshScope")
        rule.onNodeWithTag("refreshScope").assertTextEquals("Ink Business Preferred")
        rule.onNodeWithTag("confirmPageRefresh").performClick()
        rule.runOnIdle { assertEquals(page to com.bendourthe.milestone.sync.RefreshTarget("chase", second), scopedRefreshes.last()) }
        rule.onNode(hasContentDescription("Ink Business Preferred", substring = true)).performClick(); waitTag("cardBenefitsList")
        rule.onNodeWithContentDescription("Refresh benefits").performClick(); waitTag("refreshScope")
        rule.onNodeWithTag("confirmPageRefresh").performClick()
        rule.runOnIdle { assertEquals(page to com.bendourthe.milestone.sync.RefreshTarget("chase", second), scopedRefreshes.last()) }
        rule.onNodeWithTag("cardBenefitsPullRefresh").performTouchInput { swipeDown(startY = top + 12f, endY = bottom - 12f, durationMillis = 700) }
        waitTag("pageRefreshConfirmation"); rule.onNodeWithText("Cancel").performClick()
    }

    @Test fun progressShowsActualStagesAndStopDoesNotOpenAConfirmation() = progressStages(1f)
    @Test fun detailedProgressAndStopRemainReadableWithLargeText() = progressStages(1.8f)
    private fun progressStages(fontScale: Float) {
        val suffix = if (fontScale > 1f) "-large" else ""
        val page = com.bendourthe.milestone.sync.RefreshPage.BENEFITS
        val target = com.bendourthe.milestone.sync.RefreshTarget("chase", first)
        launchApp(fontScale = fontScale); tab("Benefits"); waitTag("benefitsInstitutions")
        rule.runOnIdle {
            activePages.value = setOf(page)
            refreshProgress.value = mapOf(page to com.bendourthe.milestone.sync.RefreshProgress(target, 0, 1,
                programId = "chase", card = first, phase = com.bendourthe.milestone.sync.RefreshPhase.SIGNING_IN))
        }
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(phase = com.bendourthe.milestone.sync.RefreshPhase.QUEUED)) }
        waitText("Waiting for current card refresh"); snapshot("page-refresh-queued-progress$suffix")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(phase = com.bendourthe.milestone.sync.RefreshPhase.SIGNING_IN)) }
        waitText("Signing in"); rule.onNodeWithTag("pageRefreshProgress").assertIsDisplayed()
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(phase = com.bendourthe.milestone.sync.RefreshPhase.WAITING_FOR_CODE)) }
        waitText("Waiting for a text code")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(phase = com.bendourthe.milestone.sync.RefreshPhase.UPDATING_BENEFITS)) }
        waitText("Opening benefits")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(
            cardLabel = "CHASE SAPPHIRE", detail = com.bendourthe.milestone.sync.RefreshDetail(
                com.bendourthe.milestone.sync.RefreshStep.CARDS_FOUND, 4))) }
        waitText("Found 4 cards")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(
            detail = com.bendourthe.milestone.sync.RefreshDetail(com.bendourthe.milestone.sync.RefreshStep.READING_TRACKERS, 2, 4))) }
        // The card's position sits on the card row since v0.10.0 Phase 3.
        waitText("Reading spending and credit trackers")
        rule.onNodeWithText("(card 2 of 4)").assertIsDisplayed()
        rule.onNodeWithText("Sapphire Preferred").assertIsDisplayed()
        snapshot("page-refresh-current-progress$suffix")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(
            phase = com.bendourthe.milestone.sync.RefreshPhase.ADDING_OFFERS,
            detail = com.bendourthe.milestone.sync.RefreshDetail(com.bendourthe.milestone.sync.RefreshStep.CHECKING_OFFER, 1, 3))) }
        waitText("Checking offer 1 of 3")
        rule.runOnIdle { refreshProgress.value = mapOf(page to refreshProgress.value.getValue(page).copy(
            detail = com.bendourthe.milestone.sync.RefreshDetail(com.bendourthe.milestone.sync.RefreshStep.ADDING_OFFER, 2, 3))) }
        waitText("Adding offer 2 of 3"); snapshot("page-refresh-offer-progress$suffix")
        rule.onNodeWithContentDescription("Stop refreshing benefits").assertIsEnabled().performClick()
        rule.onNodeWithTag("pageRefreshConfirmation").assertDoesNotExist()
        rule.onNodeWithTag("pageRefreshProgress").assertDoesNotExist()
        rule.onNodeWithContentDescription("Refresh benefits").assertIsEnabled()
        rule.runOnIdle { assertEquals(listOf(page), stoppedPages); assertTrue(manualRefreshes.isEmpty()) }
    }

    @Test fun globalOfferStageSeparatesStatusAndLeavesSummaryUntilDismissed() {
        val page = com.bendourthe.milestone.sync.RefreshPage.OFFERS
        launchApp(); tab("Offers")
        val progress = com.bendourthe.milestone.sync.RefreshProgress(
            com.bendourthe.milestone.sync.RefreshTarget(), 0, 1, programId = "chase", card = second,
            phase = com.bendourthe.milestone.sync.RefreshPhase.CHECKING_OFFERS, cardLabel = "Ink Business Preferred")
        val inProgress = hasAnyAncestor(hasTestTag("pageRefreshProgress"))
        rule.runOnIdle {
            activePages.value = setOf(page)
            refreshProgress.value = mapOf(page to progress)
        }
        rule.runOnIdle {
            refreshProgress.value = mapOf(page to progress.copy(phase = com.bendourthe.milestone.sync.RefreshPhase.QUEUED))
        }
        waitText("Preparing offers refresh")
        rule.onNodeWithText("Waiting for an earlier refresh").assertDoesNotExist()
        rule.runOnIdle {
            refreshProgress.value = mapOf(page to progress.copy(phase = com.bendourthe.milestone.sync.RefreshPhase.UPDATING_CARDS))
        }
        waitText("Detecting cards")
        rule.onNodeWithText("Signing in").assertDoesNotExist()
        rule.runOnIdle { refreshProgress.value = mapOf(page to progress) }
        waitText("Detecting offers")
        rule.onNode(hasText("Ink Business Preferred") and inProgress).assertDoesNotExist()
        rule.runOnIdle {
            refreshProgress.value = mapOf(page to progress.copy(
                phase = com.bendourthe.milestone.sync.RefreshPhase.ADDING_OFFERS,
                detail = com.bendourthe.milestone.sync.RefreshDetail(
                    com.bendourthe.milestone.sync.RefreshStep.PROCESSING_OFFER, 4, 12, 2, 1)))
        }
        waitText("Adding offers")
        waitText("3 of 12 (25%)")
        val card = rule.onNode(hasText("Ink Business Preferred") and hasAnyAncestor(hasTestTag("pageRefreshProgress")))
        val layout = mutableListOf<TextLayoutResult>()
        card.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertEquals(1, layout.single().lineCount)
        assertFalse(layout.single().hasVisualOverflow)
        snapshot("offers-adding-progress")
        rule.runOnIdle {
            activePages.value = emptySet()
            refreshProgress.value = emptyMap()
            completedOffersRefresh.value = com.bendourthe.milestone.sync.OffersRefreshResult(20, 12, 1, 4, 3,
                programs = listOf(com.bendourthe.milestone.sync.ProgramOffersRefreshResult("Example bank", listOf(
                    com.bendourthe.milestone.sync.CardOffersRefreshResult("Example card", 20, 12, 4, 1, 3, false,
                        listOf(MerchantOffer(second, "held-fixture", "Review merchant", "Fixture discount",
                            terms = "Fixture terms for review")))))))
        }
        waitTag("offersRefreshResult")
        waitText("Offers refresh summary")
        waitText("Newly added")
        rule.onNodeWithText("Not added").assertDoesNotExist()
        waitText("3 offers not added")
        rule.onNodeWithText("Review merchant (Example card)").assertDoesNotExist()
        val summary = hasAnyAncestor(hasTestTag("offersRefreshResult"))
        fun bounds(label: String) = rule.onNode(hasText(label) and summary).fetchSemanticsNode().boundsInRoot
        assertEquals(bounds("Found").top, bounds("Already added").top)
        assertEquals(bounds("Found").top, bounds("Newly added").top)
        assertEquals(bounds("Found").top, bounds("Removed").top)
        rule.onNodeWithText("Example card").assertDoesNotExist()
        snapshot("offers-refresh-summary-collapsed")
        rule.onNodeWithText("Show refresh details").performClick()
        waitText("Example bank")
        waitText("Example card")
        snapshot("offers-refresh-summary-expanded")
        val cardBox = hasAnyAncestor(hasTestTag("refreshDetailCard__Example card"))
        rule.onNode(hasTestTag("unaddedOffersAlert") and cardBox).performClick()
        rule.onNodeWithText("Review merchant").performClick()
        waitText("Fixture terms for review")
        rule.onNodeWithText("Hide refresh details").performClick()
        rule.onNodeWithText("Example card").assertDoesNotExist()
        rule.onNodeWithContentDescription("Dismiss refresh summary").performClick()
        rule.onNodeWithTag("offersRefreshResult").assertDoesNotExist()
        rule.runOnIdle {
            completedOffersRefresh.value = com.bendourthe.milestone.sync.OffersRefreshResult(17, 12, 1, 5, 0)
        }
        waitText("Offers refresh summary")
        rule.onNodeWithText("Not added").assertDoesNotExist()
        rule.onNodeWithTag("unaddedOffersAlert").assertDoesNotExist()
        assertEquals(bounds("Found").top, bounds("Already added").top)
        assertEquals(bounds("Found").top, bounds("Newly added").top)
        assertEquals(bounds("Found").top, bounds("Removed").top)
    }

    @Test fun refreshDetailsCanScrollToAnOfferOnTheLastCard() {
        launchApp(); tab("Offers")
        val refresh = (1..12).map { index ->
            com.bendourthe.milestone.sync.CardOffersRefreshResult("Example card $index", 1, 0, 0, 0, 1, false,
                listOf(MerchantOffer(second, "fixture-$index", "Merchant $index", "Fixture discount", terms = "Terms $index")))
        }
        rule.runOnIdle {
            completedOffersRefresh.value = com.bendourthe.milestone.sync.OffersRefreshResult(12, 0, 0, 0, 12,
                programs = listOf(com.bendourthe.milestone.sync.ProgramOffersRefreshResult("Example bank", refresh)))
        }
        waitText("Show refresh details")
        rule.onNodeWithText("Show refresh details").performClick()
        val lastCard = hasAnyAncestor(hasTestTag("refreshDetailCard__Example card 12"))
        val last = rule.onNode(hasTestTag("unaddedOffersAlert") and lastCard)
        last.performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("Merchant 12").performScrollTo().assertIsDisplayed().performClick()
        rule.onNodeWithText("Terms 12").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Offers refresh summary").assertIsNotDisplayed()
    }

    @Test fun refreshDetailsSeparateCardsWithArtworkAndConsistentMetrics() {
        launchApp(); tab("Offers")
        val platinum = com.bendourthe.milestone.sync.CardOffersRefreshResult("Platinum Card", 89, 82, 7, 0, 0, true, lastDigits = "11001")
        val bizPlat = com.bendourthe.milestone.sync.CardOffersRefreshResult("Business Platinum Card", 317, 316, 0, 0, 1, true,
            listOf(MerchantOffer(second, "unadded-1", "Review merchant", "Fixture discount")), lastDigits = "11006")
        rule.runOnIdle {
            completedOffersRefresh.value = com.bendourthe.milestone.sync.OffersRefreshResult(406, 398, 0, 7, 1, true,
                programs = listOf(com.bendourthe.milestone.sync.ProgramOffersRefreshResult("American Express",
                    listOf(platinum, bizPlat), programId = "amex")))
        }
        waitText("Show refresh details")
        rule.onNodeWithText("Show refresh details").performClick()
        rule.onNodeWithText("Not added").assertDoesNotExist()
        for (cardName in listOf("Platinum Card", "Business Platinum Card")) {
            val tag = "refreshDetailCard_amex_$cardName"
            val inCard = hasAnyAncestor(hasTestTag(tag))
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            rule.onNode(hasTestTag("cardArtwork") and inCard).assertIsDisplayed()
            fun bounds(label: String) = rule.onNode(hasText(label) and inCard).fetchSemanticsNode().boundsInRoot
            assertEquals(bounds("Found").top, bounds("Already added").top)
            assertEquals(bounds("Found").top, bounds("Newly added").top)
            assertEquals(bounds("Found").top, bounds("Removed").top)
        }
        val platinumBox = hasAnyAncestor(hasTestTag("refreshDetailCard_amex_Platinum Card"))
        val bizPlatBox = hasAnyAncestor(hasTestTag("refreshDetailCard_amex_Business Platinum Card"))
        rule.onNode(hasTestTag("unaddedOffersAlert") and platinumBox).assertDoesNotExist()
        rule.onNode(hasTestTag("unaddedOffersAlert") and bizPlatBox).assertIsDisplayed()
        rule.onNodeWithText("Review merchant").assertDoesNotExist()
        snapshot("offers-refresh-details-cards")
    }

    @Test fun expiredAndUnlistedOffersLeaveBothCurrentListsWithoutErasingHistory() {
        val today = java.time.LocalDate.now().toEpochDay()
        val current = MerchantOffer(first, "current", "Current merchant", "Current fixture", expiryEpochDay = today, enrollment = OfferEnrollment.ADDED)
        val saved = listOf(current, current.copy(id = "expired", merchant = "Expired merchant", title = "Expired fixture", expiryEpochDay = today - 1),
            current.copy(id = "unlisted", merchant = "Unlisted merchant", title = "Unlisted fixture", presence = OfferPresence.NO_LONGER_LISTED))
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE, saved))
        launchApp(); tab("Offers"); waitTag("storedOffers"); waitText("Current merchant")
        rule.onNodeWithText("Expired merchant").assertDoesNotExist()
        rule.onNodeWithText("Unlisted merchant").assertDoesNotExist()
        chase(); openCard(first); waitText("Current merchant")
        rule.onNodeWithText("Expired merchant").assertDoesNotExist()
        rule.onNodeWithText("Unlisted merchant").assertDoesNotExist()
        rule.runOnIdle { assertEquals(saved, snapshots.value.getValue(first).offers) }
    }

    private fun tab(label: String) { rule.onNode(hasText(label) and hasClickAction()).performClick() }
    private fun waitTag(tag: String) { rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() } }
    private fun waitText(text: String) { rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
    private fun openCard(key: CardKey) {
        rule.onNodeWithTag("programOfferCards").performScrollToNode(hasTestTag("offersCard_${key.programId}_${key.cardId}"))
        rule.onNodeWithTag("offersCard_${key.programId}_${key.cardId}").performClick()
        waitTag("cardOffers")
        rule.runOnIdle { assertEquals(key.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
    }
    private fun chase() {
        tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithContentDescription("Filter offers").performClick()
        rule.onNode(hasText("By program") and hasAnyAncestor(isPopup())).performClick()
        waitTag("offersPrograms"); rule.onNodeWithTag("offersProgram_chase").performClick()
        waitTag("programOfferCards")
    }
    private fun snapshot(name: String) {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Native dialog-window animations do not advance with Compose's test clock.
        automation.waitForIdle(500, 5_000)
        val systemError = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText("System UI isn't responding").orEmpty()
        assertTrue("Emulator System UI failure invalidates rendered evidence", systemError.isEmpty())
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "offers-$evidenceId-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val target = "/sdcard/Download/milestone-offers-foundation-$evidenceId-$name.png"
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cp ${file.absolutePath} $target").use {
            FileInputStream(it.fileDescriptor).readBytes()
        }
    }

    private fun openOfferSearch() {
        if (rule.onAllNodesWithTag("offersQuery").fetchSemanticsNodes().isEmpty()) {
            rule.onNodeWithContentDescription("Search").performClick()
            waitTag("offersQuery")
        }
    }

    private fun sortingFixtures() {
        val day = java.time.LocalDate.now().toEpochDay()
        snapshots.value = mapOf(
            first to OfferSnapshot(first, OfferReadStatus.COMPLETE, listOf(
                MerchantOffer(first, "alpha", "Alpha merchant", "Alpha offer", expiryEpochDay = day + 2, enrollment = OfferEnrollment.ADDED),
                MerchantOffer(first, "bravo", "Bravo merchant", "Bravo offer", expiryEpochDay = day + 1, enrollment = OfferEnrollment.ADDED))),
            second to OfferSnapshot(second, OfferReadStatus.COMPLETE, listOf(
                MerchantOffer(second, "zulu", "Zulu merchant", "Zulu offer", expiryEpochDay = day + 3, enrollment = OfferEnrollment.ADDED))))
    }
    private fun before(left: String, right: String) {
        rule.waitUntil(10_000) {
            runCatching {
                rule.onNodeWithText(left, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top <
                    rule.onNodeWithText(right, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
            }.getOrDefault(false)
        }
    }
    private fun sortBy(label: String) {
        rule.onNodeWithContentDescription("Sort offers").performClick()
        rule.onNode(hasText(label) and hasAnyAncestor(isPopup())).performClick()
    }

    @Test fun dashboardAndListOnlyShowAddedOffersAndUpdateAfterIssuerConfirmation() {
        val today = java.time.LocalDate.now().toEpochDay()
        val added = MerchantOffer(first, "shared-campaign", "Added merchant", "First added", enrollment = OfferEnrollment.ADDED, expiryEpochDay = today)
        val savedFirst = listOf(added,
            added.copy(id = "available", merchant = "Available merchant", enrollment = OfferEnrollment.NOT_ADDED),
            added.copy(id = "unknown", merchant = "Unknown merchant", enrollment = OfferEnrollment.UNKNOWN),
            added.copy(id = "expired", merchant = "Expired merchant", expiryEpochDay = today - 1),
            added.copy(id = "unlisted", merchant = "Unlisted merchant", presence = OfferPresence.NO_LONGER_LISTED))
        val savedSecond = listOf(added.copy(card = second, title = "Second added", expiryEpochDay = null))
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE, savedFirst),
            second to OfferSnapshot(second, OfferReadStatus.PARTIAL, savedSecond))
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithTag("offersSummaryOffers").assertTextContains("2").assertTextContains("Offers")
        rule.onNodeWithText("2 stored offers").assertExists()
        rule.onNodeWithTag("offersSummaryToggle").performClick(); waitTag("offersCards")
        rule.onNodeWithTag("offersProgram_chase").assertTextContains("3 cards | 2 offers")
        rule.onNodeWithTag("offersAddedCount_${first.programId}_${first.cardId}", useUnmergedTree = true).assertTextEquals("1 offers")
        rule.onNodeWithTag("offersAddedCount_${second.programId}_${second.cardId}", useUnmergedTree = true).assertTextEquals("1 offers")
        rule.onNodeWithTag("offersAddedCount_${unknown.programId}_${unknown.cardId}", useUnmergedTree = true).assertTextEquals("0 offers")
        rule.onNodeWithText("Available merchant").assertDoesNotExist()
        rule.onNodeWithText("Unknown merchant").assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(savedFirst, snapshots.value.getValue(first).offers)
            assertEquals(savedSecond, snapshots.value.getValue(second).offers)
        }
        rule.runOnIdle {
            snapshots.value = snapshots.value + (first to OfferSnapshot(first, OfferReadStatus.COMPLETE,
                savedFirst.map { if (it.id == "available") it.copy(enrollment = OfferEnrollment.ADDED) else it }))
        }
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("offersAddedCount_${first.programId}_${first.cardId}", useUnmergedTree = true)
                .assertTextEquals("2 offers"); true }.getOrDefault(false)
        }
        rule.onNodeWithTag("offersSummaryOffers").assertTextContains("3")
        rule.onNodeWithTag("offersSummaryToggle").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("3 stored offers").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("Available merchant"))
        rule.onNodeWithText("Available merchant").assertIsDisplayed()
        rule.onNodeWithText("Unknown merchant").assertDoesNotExist()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasTestTag("offersSummary"))
        snapshot("added-count-summary")
    }

    @Test fun dashboardHeaderMetricsAndExpandedCardsAllToggleTheSameDetails() {
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithText("Offers Dashboard", useUnmergedTree = true).performTouchInput { click() }
        waitTag("offersCards")
        rule.onAllNodes(hasText("Chase \u00B7 Ending 1008") and hasAnyAncestor(hasTestTag("offersSummary")), useUnmergedTree = true)
            .onFirst().assertIsDisplayed()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasTestTag("offersCard_chase_${first.cardId}"))
        val metric = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        val count = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNode(hasText("2") and hasAnyAncestor(hasTestTag("offersSummaryPrograms")), useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(metric) }
        rule.onNodeWithTag("offersAddedCount_chase_${first.cardId}", useUnmergedTree = true)
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(count) }
        assertEquals(metric.single().layoutInput.style.fontSize.value * 0.75f, count.single().layoutInput.style.fontSize.value, 0.01f)
        snapshot("dashboard-compact-counts")
        rule.onNodeWithTag("offersCard_chase_${first.cardId}").performClick()
        rule.onNodeWithTag("offersCards").assertDoesNotExist()
        rule.onNodeWithTag("offersSummaryCards").performScrollTo().performTouchInput { click() }
        waitTag("offersCards")
        rule.onNodeWithTag("offersProgram_chase").performScrollTo().performClick()
        rule.onNodeWithTag("offersCards").assertDoesNotExist()
        rule.onNodeWithTag("offersSummary").performScrollTo().performClick(); waitTag("offersCards")
        rule.onNodeWithTag("offersSummaryToggle").performScrollTo().performClick()
        rule.onNodeWithTag("offersCards").assertDoesNotExist()
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
    }

    @Test fun flatOffersSortAcrossCardsAndPlaceExpiryBesideInstitution() {
        sortingFixtures(); launchApp(); tab("Offers"); waitTag("storedOffers")
        before("Alpha merchant", "Bravo merchant")
        val tile = hasAnyAncestor(hasTestTag("offerTile_${first.cardId}_alpha"))
        val program = rule.onNode(hasText("Chase \u00B7 Ending 1008") and tile, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val expiryText = requireNotNull(OffersBrowsing.expiryText(snapshots.value.getValue(first).offers.first()))
        val expiry = rule.onNode(hasText(expiryText) and tile, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val title = rule.onNode(hasText("Alpha offer") and tile, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(program.top, expiry.top, 1f)
        assertEquals(title.right, expiry.right, 1f)
        assertTrue(expiry.top >= title.bottom)
        sortBy("By card"); before("Zulu merchant", "Alpha merchant")
        sortBy("Expiring soon"); before("Bravo merchant", "Alpha merchant")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").performTextInput("alpha")
        waitText("1 stored offer")
        sortBy("Alphabetical")
        rule.onNodeWithTag("offersQuery").assertTextContains("alpha")
        rule.onNodeWithText("Alpha merchant", useUnmergedTree = true).assertIsDisplayed()
        snapshot("alphabetical-expiry-row")
    }

    @Test fun dashboardScrollsAwayAndTopSearchOnlyFindsOffers() {
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE, (0 until 60).map { index ->
            MerchantOffer(first, "scroll-$index", "Merchant ${index.toString().padStart(3, '0')}", "Offer $index", enrollment = OfferEnrollment.ADDED)
        }))
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithTag("offersQuery").assertDoesNotExist()
        rule.onNodeWithText("Search stored offers").assertDoesNotExist()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("Merchant 059"))
        rule.onNodeWithTag("offersSummary").assertDoesNotExist()
        rule.onNodeWithContentDescription("Search").performClick()
        waitTag("offersQuery")
        rule.onNodeWithTag("offersQuery").assertIsFocused().performTextInput("Merchant 059")
        waitText("1 stored offer")
        rule.onNode(hasText("Merchant 059") and hasAnyAncestor(hasTestTag("offerTile_${first.cardId}_scroll-59")), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
        snapshot("whole-page-scroll-local-search")
    }

    @Test fun topFilterSelectsProgramOrExactCardAndAllOffersClearsIt() {
        runBlocking { db.cardDao().upsertCard(CardEntity(second.programId, second.cardId, "2009", "CHASE SAPPHIRE", 1, 1, null)) }
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithContentDescription("Filter offers").performClick()
        rule.onNodeWithTag("filterOfferProgram_chase").performClick()
        waitText("2 stored offers")
        rule.onNodeWithContentDescription("Filter offers").performClick()
        rule.onNodeWithTag("filterOfferCard_${first.programId}_${first.cardId}").assertTextContains("Chase \u00B7 Ending 1008")
        rule.onNodeWithTag("filterOfferCard_${second.programId}_${second.cardId}").assertTextContains("Chase \u00B7 Ending 2009")
        rule.onNodeWithTag("filterOfferCard_${first.programId}_${first.cardId}").performScrollTo().performClick()
        waitText("1 stored offer")
        rule.onNodeWithText("First card offer", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Second card offer").assertDoesNotExist()
        rule.onNodeWithContentDescription("Filter offers").assert(SemanticsMatcher("Exact card ending announced") {
            it.config.getOrNull(SemanticsProperties.StateDescription)?.contains("Ending 1008") == true
        })
        snapshot("exact-card-filter")
        rule.onNodeWithContentDescription("Filter offers").performClick()
        rule.onNode(hasText("All offers") and hasAnyAncestor(isPopup())).performClick()
        waitText("2 stored offers")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("Second card offer"))
        rule.onNodeWithText("Second card offer", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun cardOffersDefaultAlphabeticallyAndCanSortByExpiry() {
        sortingFixtures(); launchApp(); chase(); openCard(first)
        before("Alpha merchant", "Bravo merchant")
        sortBy("Expiring soon"); before("Bravo merchant", "Alpha merchant")
        snapshot("card-expiry-order")
    }

    @Test fun exactCardsOfferStatesAndBackForwardTabsUseTheRealApp() {
        val before = runBlocking { cards.allCardsWithBenefits() }
        val accountsBefore = runBlocking { accounts.observeAccounts().first() }
        launchApp()
        chase()
        rule.onNodeWithTag("offersCardImage:${first.cardId}", useUnmergedTree = true).assertIsDisplayed()
        snapshot("summary")
        rule.onNodeWithTag("programOfferCards").performScrollToNode(hasTestTag("offersCard_${unknown.programId}_${unknown.cardId}"))
        rule.onNodeWithTag("offersCard_${unknown.programId}_${unknown.cardId}").assertTextContains("Not checked", substring = true)
        snapshot("cards")
        openCard(first)
        rule.onNodeWithTag("offerProgramImage:shared-campaign", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("offerCardImage:shared-campaign", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("First card offer").assertIsDisplayed().performClick()
        // A tap opens the offer's details (v0.10.0); Back returns to the card's offers.
        waitTag("offerDetails")
        rule.onNodeWithText("Not added").assertDoesNotExist()
        rule.onNodeWithText("Eligible", substring = false).assertDoesNotExist()
        rule.onAllNodesWithText("Add offer").assertCountEquals(0)
        snapshot("offer")
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("cardOffers")
        rule.onNodeWithContentDescription("Search").performClick()
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Search::class)) }
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("cardOffers")
        rule.runOnIdle { assertEquals(first.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("programOfferCards")
        rule.onRoot().performTouchInput { swipeLeft(durationMillis = 500) }; waitTag("cardOffers")
        rule.runOnIdle { assertEquals(first.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
        rule.onRoot().performTouchInput { swipeRight(durationMillis = 500) }; waitTag("programOfferCards")
        openCard(second)
        rule.onNodeWithText("Second card offer").assertIsDisplayed().performClick()
        waitTag("offerDetails")
        rule.onNodeWithText("Added", substring = false).assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("cardOffers")
        rule.onNodeWithText("Offers list is incomplete").assertIsDisplayed()
        tab("Programs")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Dashboard::class)) }
        tab("Benefits")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Benefits::class)) }
        tab("Offers"); waitTag("storedOffers")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
        assertEquals(before, runBlocking { cards.allCardsWithBenefits() })
        assertEquals(accountsBefore, runBlocking { accounts.observeAccounts().first() })
    }

    @Test fun unknownPartialFailedAndForeignSnapshotsNeverClaimNoOffers() {
        launchApp(); chase(); openCard(unknown)
        waitText("Offers have not been checked")
        for ((status, message) in listOf(OfferReadStatus.PARTIAL to "Offers list is incomplete", OfferReadStatus.FAILED to "Offers couldn't be updated")) {
            rule.runOnIdle { snapshots.value = snapshots.value + (unknown to OfferSnapshot(unknown, status)) }
            waitText(message)
            rule.onNodeWithText("No offers", substring = false).assertDoesNotExist()
        }
        rule.runOnIdle { snapshots.value = snapshots.value + (unknown to OfferSnapshot(unknown, OfferReadStatus.COMPLETE)) }
        waitText("No offers")
        rule.runOnIdle { snapshots.value = snapshots.value + (unknown to snapshots.value.getValue(first)) }
        waitText("Offers couldn't be updated")
        rule.onNodeWithText("No offers", substring = false).assertDoesNotExist()
        rule.onNodeWithText("First card offer").assertDoesNotExist()
        val literal = "<script>fixture()</script>"
        rule.runOnIdle { snapshots.value = snapshots.value + (unknown to OfferSnapshot(unknown, OfferReadStatus.PARTIAL,
            listOf(MerchantOffer(unknown, "opaque", literal, "javascript:fixture()", enrollment = OfferEnrollment.ADDED)))) }
        waitText(literal)
        rule.onNodeWithText(literal).performClick()
        rule.onNodeWithText(literal, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("javascript:fixture()", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Enrollment not checked").assertDoesNotExist()
        snapshot("literal-text")
    }

    @Test fun largeFontSectionsEmptyInstitutionAndRemovedCardsStayHonest() {
        runBlocking { accounts.addAccount("delta", AccountStatus.CONNECTED, 3) }
        launchApp(fontScale = 1.5f, suppliedOffers = false)
        chase()
        rule.onNodeWithTag("offersProgram_delta").assertDoesNotExist()
        snapshot("large-font")
        openCard(second)
        waitText("Offers have not been checked")
        runBlocking {
            accounts.removeAccount("chase")
            accounts.removeAccount("amex")
        }
        waitText("Card is no longer available")
        tab("Offers"); waitText("Add a supported program to load its offers")
        rule.onNodeWithTag("offersProgram_chase").assertDoesNotExist()
    }

    @Test fun inlineOffersRetainQueryAndExactCardWhenVersionsChange() {
        launchApp(); tab("Offers"); waitTag("storedOffers")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").performTextInput("first")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("First card offer"))
        rule.runOnIdle { snapshots.value = snapshots.value + (first to OfferSnapshot(first, OfferReadStatus.PARTIAL,
            listOf(MerchantOffer(first, "shared-campaign", "Fixture merchant", "First changed version", sourceVersion = "v2", enrollment = OfferEnrollment.ADDED)))) }
        waitText("First changed version")
        rule.onNodeWithTag("offersQuery").assertTextContains("first")
        rule.onNodeWithText("Second card offer").assertDoesNotExist()
    }

    @Test fun rootDefaultsToAllOffersWithLocalSearchAndSupportedProgramFilter() {
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithText("2 stored offers").assertIsDisplayed()
        rule.onNodeWithContentDescription("Search").performClick()
        rule.onNodeWithTag("offersQuery").assertIsFocused().performTextInput("first")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("1 stored offer").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Second card offer").assertDoesNotExist()
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
        snapshot("root-search-filter")
    }

    @Test fun allOffersDiscardsAnOldHiddenStateFilter() {
        val program = catalog.program("chase")!!
        val tiles = runBlocking { cards.observeCards("chase").first() }.map { card ->
            OffersViewModel.card(card, program, snapshots.value[card.key] ?: OfferSnapshot(card.key))
        }
        var simple by mutableStateOf(false)
        rule.setContent { MileStoneTheme { StoredOffersBrowser(listOf(OffersProgramUi(program, tiles)), {}, simple = simple) } }
        waitText("2 stored offers")
        rule.onNodeWithText("All states").performClick()
        rule.onNode(hasText("Added") and hasAnyAncestor(isPopup())).performClick()
        waitText("0 stored offers")
        rule.runOnIdle { simple = true }
        waitText("2 stored offers")
        rule.onNodeWithText("All states").assertDoesNotExist()
        rule.onNodeWithText("By card").assertDoesNotExist()
    }

    @Test fun anOffersPageTileOpensItsDetailsWithStatusAndTerms() {
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("First card offer"))
        rule.onNodeWithText("First card offer").performClick()
        waitTag("offerDetails")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(OfferDetails::class)) }
        rule.onNodeWithTag("offerStatus").assertTextEquals("Added to card")
        // The fixture offer has no terms: the screen names the issuer that did not provide them.
        rule.onNodeWithTag("offerTerms").assertTextEquals(offerTermsMissing(catalog.program("chase")!!.displayName))
        rule.onNodeWithContentDescription("Back").performClick()
        waitTag("storedOffers")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
    }

    @Test fun ownerRequestedOfferModes() {
        launchApp(); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithText("All states").assertDoesNotExist()
        rule.onNodeWithText("By card").assertDoesNotExist()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("First card offer"))
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Offers::class)) }
        snapshot("owner-offers-all")
        rule.onNodeWithContentDescription("Filter offers").performClick()
        rule.onNode(hasText("By program") and hasAnyAncestor(isPopup())).performClick()
        waitTag("offersPrograms"); rule.onNodeWithTag("offersProgramImage:chase", useUnmergedTree = true).assertIsDisplayed(); snapshot("owner-offers-programs")
        rule.onNodeWithTag("offersProgram_chase").performClick()
        waitTag("programOfferCards"); snapshot("owner-offers-cards")
        rule.onNodeWithTag("programOfferCards").performScrollToNode(hasTestTag("offersCard_${first.programId}_${first.cardId}"))
        rule.onNodeWithTag("offersCard_${first.programId}_${first.cardId}").performClick()
        waitTag("cardOffers"); rule.onNodeWithText("Second card offer").assertDoesNotExist()
        snapshot("owner-offer-modes")
    }

    private fun verifyGraphicSummaryAndIssuerDetails(fontScale: Float, suffix: String) {
        snapshots.value = snapshots.value.mapValues { (_, value) -> OfferSnapshot(value.card, value.status, offers = value.offers.map { offer ->
            // Owner report 2026-12-18: Chase descriptions arrive with runs of blank lines between paragraphs.
            offer.copy(description = "Fixture offer summary\n\n\n \nFixture offer details", terms = "Fixture issuer terms",
                expiryLabel = "2026-12-31T05:00:00.000Z", enrollment = if (offer.card == first) OfferEnrollment.ADDED else OfferEnrollment.UNKNOWN,
                eligibility = OfferEligibility.UNKNOWN)
        }) }
        launchApp(fontScale); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithTag("offersSummaryPrograms").assertTextContains("2").assertTextContains("Programs")
        rule.onNodeWithTag("offersSummaryCards").assertTextContains("3").assertTextContains("Cards")
        rule.onNodeWithTag("offersSummaryOffers").assertTextContains("1").assertTextContains("Offers")
        rule.onNodeWithText("Counts incomplete", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Offers Dashboard").assertExists()
        rule.onNodeWithTag("offersSummaryToggle").performScrollTo().performClick(); waitTag("offersCards")
        rule.onNodeWithTag("offersProgram_chase").assertHasClickAction().assertIsDisplayed()
        rule.onNodeWithTag("offersAddedCount_${first.programId}_${first.cardId}", useUnmergedTree = true).assertTextEquals("1 offers")
        rule.onNodeWithText("Personal").assertDoesNotExist()
        snapshot("graphic-summary-$suffix")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasTestTag("offersCard_${unknown.programId}_${unknown.cardId}"))
        rule.onNodeWithTag("offersCard_${unknown.programId}_${unknown.cardId}").assertIsDisplayed()
        rule.onNodeWithTag("offersSummaryToggle").performScrollTo().performClick()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("First card offer"))
        rule.onNodeWithText("Enrollment not checked").assertDoesNotExist()
        rule.onNodeWithText("Eligibility not checked").assertDoesNotExist()
        rule.onNodeWithText("2026-12-31T05:00:00.000Z").assertDoesNotExist()
        rule.onNodeWithTag("offerTile_${first.cardId}_shared-campaign").assertTextContains("Ends Dec 31, 2026", substring = true)
        snapshot("issuer-offer-$suffix")
        // A tap on the Offers page tile opens the exact offer's details (v0.10.0).
        rule.onNodeWithTag("offerTile_${first.cardId}_shared-campaign").performClick()
        waitTag("offerDetails")
        rule.onNodeWithTag("offerDetails").performScrollToNode(hasText("Fixture issuer terms"))
        rule.onNodeWithText("Fixture issuer terms", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Fixture offer summary\nFixture offer details", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Enrollment not checked").assertDoesNotExist()
        rule.onNodeWithText("Eligibility not checked").assertDoesNotExist()
        rule.onNodeWithText("2026-12-31T05:00:00.000Z").assertDoesNotExist()
        rule.onNodeWithTag("offerCardImage:shared-campaign", useUnmergedTree = true).assertExists()
        rule.onAllNodes(hasText(" | ", substring = true) and hasAnyAncestor(hasTestTag("offerDetails"))).assertCountEquals(0)
        rule.onNodeWithText("Personal").assertDoesNotExist()
        snapshot("issuer-details-$suffix")
    }

    @Test fun graphicSummaryAndIssuerDetailsAtNormalText() = verifyGraphicSummaryAndIssuerDetails(1f, "normal")
    @Test fun graphicSummaryAndIssuerDetailsAtLargeText() = verifyGraphicSummaryAndIssuerDetails(1.8f, "large")

    @Test fun backgroundOfferEffectsResumeOnTheAndroidUiThread() {
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val resumedOnUi = java.util.concurrent.atomic.AtomicReference<Boolean?>(null)
        rule.setContent {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    entered.complete(Unit)
                    release.await()
                }
                resumedOnUi.set(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
            }
        }
        rule.waitUntil(5_000) { entered.isCompleted }
        release.complete(Unit)
        rule.waitUntil(5_000) { resumedOnUi.get() != null }
        assertTrue("Offer effects must publish on the UI thread after background work", resumedOnUi.get() == true)
    }

    @Test fun rapidQueryChangesPublishOnlyTheCurrentMatches() {
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE, (0 until 1_200).map { index ->
            MerchantOffer(first, "query-$index", "Synthetic merchant $index", "Synthetic batch offer $index",
                description = "Literal saved offer description ".repeat(20), enrollment = OfferEnrollment.ADDED)
        } + MerchantOffer(first, "query-final", "Final merchant", "Final exact result", enrollment = OfferEnrollment.ADDED)))
        launchApp(); tab("Offers"); waitTag("storedOffers")
        waitTag("storedOffers")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").performTextReplacement("synthetic batch")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").performTextReplacement("no match exists")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").performTextReplacement("final exact")
        waitText("1 stored offer")
        rule.onNodeWithTag("offersQuery").assertTextContains("final exact")
        rule.onNodeWithText("1 stored offer", substring = false).assertIsDisplayed()
        rule.onNodeWithText("Final exact result", substring = false).assertIsDisplayed()
        rule.onNodeWithText("No offers match these filters", substring = false).assertDoesNotExist()
        rule.onNodeWithText("Synthetic batch offer 0", substring = false).assertDoesNotExist()
        rule.onNodeWithTag("storedOffersUpdating").assertDoesNotExist()
    }

    @Test fun allCardBrowserAtDoubleFontKeepsControlsAndRemovedDestinationsHonest() {
        launchApp(fontScale = 2f); tab("Offers"); waitTag("storedOffers")
        openOfferSearch()
        rule.onNodeWithTag("offersQuery").assertIsDisplayed()
        rule.onNodeWithContentDescription("Filter offers").assertIsDisplayed()
        snapshot("all-offers-double-font")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasText("First card offer"))
        rule.onNodeWithText("First card offer").assertIsDisplayed()
        runBlocking {
            accounts.removeAccount("chase")
            accounts.removeAccount("amex")
        }
        waitText("Add a supported program to load its offers")
        rule.onNodeWithText("First card offer").assertDoesNotExist()
    }

    @Test fun sharedSearchKeepsExactOfferIdentityAndRejectsChangedVersion() {
        launchApp(); chase(); openCard(first)
        rule.onNodeWithContentDescription("Search").performClick(); waitTag("globalSearchQuery")
        rule.onNodeWithTag("globalSearchQuery").performTextInput("fixture")
        waitTag("searchOffer")
        rule.onNodeWithTag("searchTabOFFERS").assertIsSelected()
        rule.onNodeWithTag("searchResults").performScrollToNode(hasText("Fixture merchant: Second card offer"))
        rule.onNodeWithText("Fixture merchant: Second card offer").performClick(); waitTag("offerDetails")
        rule.runOnIdle { assertEquals(second.cardId, nav.currentBackStackEntry!!.toRoute<OfferDetails>().cardId) }
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("globalSearchQuery")
        rule.onNodeWithTag("globalSearchQuery").assertTextContains("fixture")
        rule.onNodeWithTag("searchTabOFFERS").assertIsSelected()
        rule.onNodeWithText("Fixture merchant: Second card offer").performClick(); waitTag("offerDetails")
        rule.runOnIdle { snapshots.value = snapshots.value + (second to OfferSnapshot(second, OfferReadStatus.PARTIAL,
            listOf(MerchantOffer(second, "shared-campaign", "Fixture merchant", "Revised saved offer", sourceVersion = "v2", enrollment = OfferEnrollment.ADDED)))) }
        waitTag("globalSearchQuery")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Search::class)) }
        rule.onNodeWithTag("globalSearchQuery").assertTextContains("fixture")
        rule.onAllNodesWithText("Add offer", substring = false).assertCountEquals(0)
    }

    private fun prepareAutomation(): RoomOfferActionLedger = runBlocking {
        cards.addConnection(Connection("chase", "chase", CardSegment.PERSONAL, 0, 1))
        listOf(first, second, unknown).forEachIndexed { index, key ->
            db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", key.cardId, (index + 1).toString().repeat(64), 1))
        }
        RoomOfferActionLedger(db)
    }
    @Test fun automaticAddingControlsPersistAcrossRoutesAndKeepCardOff() {
        val actions = prepareAutomation()
        launchApp(automation = true); tab("Offers"); waitTag("storedOffers")
        rule.onNodeWithTag("offersAutomationGlobal").assertDoesNotExist()
        tab("Settings"); waitText("Automatically add offers")
        // Opening MileStone neither refreshes Offers nor retries a failed program (ADR-0013).
        rule.onNodeWithText("Refresh offers when", substring = true).assertDoesNotExist()
        rule.onNodeWithText("never retries a program that failed", substring = true).assertExists()
        rule.onNodeWithText("tries again each time you open", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("offersAutomationGlobal").performScrollTo()
        rule.waitUntil(10_000) { rule.onNodeWithTag("offersAutomationGlobal").isOn() }
        rule.onNodeWithTag("offersAutomationGlobal").performClick()
        rule.waitUntil(10_000) { !runBlocking { actions.controls(first).enabled } }
        rule.onNodeWithText("Per-card automatic adding").performScrollTo().performClick()
        val cardTag = "offersAutomationCard_${first.programId}_${first.cardId}"
        waitTag(cardTag); rule.onNodeWithTag(cardTag).performScrollTo().assertIsOn().performClick()
        rule.waitUntil(10_000) { !runBlocking { actions.controls(first).cardEnabled } }
        rule.onNodeWithTag("offersAutomationGlobal").performScrollTo().assertIsOff().performClick()
        rule.waitUntil(10_000) { runBlocking { actions.controls(first).enabled } }
        chase(); openCard(first)
        rule.onNodeWithTag("offersAutomationGlobal").assertDoesNotExist()
        rule.onNodeWithTag(cardTag).assertDoesNotExist()
        assertFalse(runBlocking { actions.controls(first).cardEnabled })
        assertTrue(runBlocking { actions.controls(second).cardEnabled })
        snapshot("automation-card-off")
    }
    @Test fun actionOutcomesAppearOnTheirCardAtDoubleFontSize() {
        prepareAutomation()
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE,
            (0 until 4).map { index -> MerchantOffer(first, "o_" + index.toString().padStart(32, '0'),
                "Outcome merchant $index", "Outcome offer $index", enrollment = if (index == 0) OfferEnrollment.ADDED else OfferEnrollment.NOT_ADDED) }))
        runBlocking {
            listOf("ADDED", "PENDING", "UNKNOWN", "FAILED").forEachIndexed { index, state ->
                db.offerActionDao().insert(OfferActionWorkEntity(programId = "chase", bankCardHash = "1".repeat(64),
                    offerId = "o_" + index.toString().padStart(32, '0'), sourceVersion = "", cardId = first.cardId,
                    connectionId = "chase", sourceKind = "CHASE_ACCOUNT", accountHash = "a".repeat(64), generation = 1,
                    state = state, createdEpochMs = 1, updatedEpochMs = 1))
            }
        }
        launchApp(fontScale = 2f, automation = true); chase(); openCard(first)
        rule.onNodeWithTag("offersAutomationGlobal").assertDoesNotExist()
        rule.onNodeWithTag("offersActionCounts").assertDoesNotExist()
        rule.onNodeWithTag("cardOfferAddingStatus").assertExists()
        rule.onNodeWithText("Outcome offer 1").assertDoesNotExist()
        rule.onNodeWithText("Outcome offer 2").assertDoesNotExist()
        rule.onNodeWithText("Outcome offer 3").assertDoesNotExist()
        for (message in listOf("Addition confirmed by issuer", "Pending: source verification",
            "Addition outcome unknown. Awaiting issuer confirmation.", "Addition failed. Awaiting a fresh check.")) {
            rule.onNodeWithTag("cardOffers").performScrollToNode(hasText(message))
            rule.onNodeWithText(message).assertIsDisplayed()
        }
        snapshot("automation-double-font")
    }
    private fun SemanticsNodeInteraction.isOn(): Boolean = try { assertIsOn(); true } catch (_: AssertionError) { false }

    @Test fun pendingReasonAppearsOnlyOnItsExactStoredOfferVersion() {
        prepareAutomation()
        val id = "o_" + "1".repeat(32)
        snapshots.value = mapOf(first to OfferSnapshot(first, OfferReadStatus.COMPLETE,
            listOf(MerchantOffer(first, id, "Fixture merchant", "Fixture offer", sourceVersion = "v1", enrollment = OfferEnrollment.NOT_ADDED))))
        runBlocking {
            db.offerActionDao().insert(OfferActionWorkEntity(programId = "chase", bankCardHash = "1".repeat(64),
                offerId = id, sourceVersion = "v1", cardId = first.cardId, connectionId = "chase",
                sourceKind = "CHASE_ACCOUNT", accountHash = "a".repeat(64), generation = 1,
                state = "PENDING", reason = "ROLE_UNVERIFIED", createdEpochMs = 1, updatedEpochMs = 1))
            db.offerActionDao().insert(OfferActionWorkEntity(programId = "chase", bankCardHash = "1".repeat(64),
                offerId = id, sourceVersion = "older", cardId = first.cardId, connectionId = "chase",
                sourceKind = "CHASE_ACCOUNT", accountHash = "a".repeat(64), generation = 1,
                state = "UNKNOWN", createdEpochMs = 1, updatedEpochMs = 1))
        }
        launchApp(automation = true); chase(); openCard(first)
        waitText("Pending: cardholder eligibility verification")
        rule.onNodeWithText("Pending: cardholder eligibility verification").assertIsDisplayed()
        rule.onNodeWithText("Addition outcome unknown. Awaiting issuer confirmation.").assertDoesNotExist()
        snapshot("automation-pending-reason")
    }
}
