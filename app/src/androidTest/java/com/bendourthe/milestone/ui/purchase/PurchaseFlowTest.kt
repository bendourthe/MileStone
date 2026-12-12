package com.bendourthe.milestone.ui.purchase

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.CardLibraryLoader
import com.bendourthe.milestone.data.catalog.CardLibraryStore
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.ui.CardLibrary
import com.bendourthe.milestone.ui.Dashboard
import com.bendourthe.milestone.ui.MileStoneApp
import com.bendourthe.milestone.ui.OfferDetails
import com.bendourthe.milestone.ui.Purchase
import com.bendourthe.milestone.ui.Search
import com.bendourthe.milestone.ui.benefits.BenefitsViewModel
import com.bendourthe.milestone.ui.cards.CardLibraryViewModel
import com.bendourthe.milestone.ui.catalog.CatalogViewModel
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import com.bendourthe.milestone.ui.search.SearchViewModel
import com.bendourthe.milestone.ui.settings.SettingsViewModel
import com.bendourthe.milestone.ui.theme.AuroraBackground
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 6 real-boundary check (plan v0.8.0 T019): the real app composables and navigation over an isolated synthetic
 * Room corpus and the installed app's bundled library. No issuer, sign-in or network access; offers are canonical
 * synthetic snapshots behind a read-only repository that counts reads.
 */
@RunWith(AndroidJUnit4::class)
class PurchaseFlowTest {
    @get:Rule(order = 0) val rule = createAndroidComposeRule<ComponentActivity>()

    /** A failing step leaves a screenshot of what the screen showed, for diagnosis. */
    @get:Rule(order = 1) val onFailure = object : org.junit.rules.TestWatcher() {
        override fun failed(e: Throwable?, description: org.junit.runner.Description) {
            runCatching { snapshot("fail-${description.methodName}") }
        }
    }
    private lateinit var db: MileStoneDatabase
    private lateinit var nav: NavHostController
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val catalog = StaticCatalogRepository()
    private val library = CardLibraryStore.bundled {
        InstrumentationRegistry.getInstrumentation().targetContext.assets.open(CardLibraryLoader.ASSET).bufferedReader().use { it.readText() }
    }.current
    private val connected = CardKey("amex", "1008")
    private val offerReads = AtomicInteger()
    private val offers = object : OffersRepository {
        override fun observeOffers(card: CardKey): Flow<OfferSnapshot> {
            offerReads.incrementAndGet()
            val offer = MerchantOffer(card, "fixture-cafe", "Cafe Uno", "Spend \$150 or more, get \$20 back", terms = "Valid on a single purchase.",
                eligibility = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.ADDED, expiryEpochDay = java.time.LocalDate.now().toEpochDay() + 30,
                sourceVersion = "v1", sourceFresh = true)
            return flowOf(if (card == connected) OfferSnapshot(card, OfferReadStatus.COMPLETE, listOf(offer), System.currentTimeMillis() - 60_000) else OfferSnapshot(card))
        }
    }
    private val settings = object : SettingsRepository {
        override val refreshOffersOnOpen = MutableStateFlow(true)
        override suspend fun setRefreshOffersOnOpen(enabled: Boolean) { refreshOffersOnOpen.value = enabled }
        override val sortMode = MutableStateFlow(SortMode.ALPHABETICAL)
        override val refreshInterval = MutableStateFlow(RefreshInterval.WEEKLY)
        override suspend fun setSortMode(mode: SortMode) { sortMode.value = mode }
        override suspend fun setRefreshInterval(interval: RefreshInterval) { refreshInterval.value = interval }
    }

    @Before fun setup(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        val accounts = RoomAccountRepository(db)
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        RoomCardRepository(db).applyCardList("amex", CardList.from(listOf(CardDraft("Delta SkyMiles Gold", "1008")), true), 10)
    }

    @After fun close() = db.close()

    private fun launch(fontScale: Float = 1f) {
        val accounts = RoomAccountRepository(db)
        val cards = RoomCardRepository(db)
        val wallet = RoomManualWalletRepository(db)
        val dashboard = DashboardViewModel(catalog, ObserveDashboard(accounts, catalog), settings, accounts, MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap()))
        val add = CatalogViewModel(catalog, accounts, debounceMs = 0)
        val preferences = SettingsViewModel(settings)
        val benefits = BenefitsViewModel(cards, catalog, accounts)
        val content: @Composable () -> Unit = {
            nav = rememberNavController()
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MileStoneTheme { AuroraBackground(Modifier.fillMaxSize()) {
                    MileStoneApp(dashboard, add, preferences, catalog, "fixture", nav,
                        benefitsViewModel = benefits,
                        createSearchViewModel = { SearchViewModel(accounts, cards, catalog) },
                        createPurchaseViewModel = { PurchaseViewModel({ library }, accounts, cards, wallet, offers) },
                        createCardLibraryViewModel = { CardLibraryViewModel({ library }, wallet) })
                } }
            }
        }
        rule.setContent(content)
    }

    private fun waitTag(tag: String, count: Int = 1) = rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size >= count }
    private fun waitText(text: String, substring: Boolean = false) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    private fun at(route: kotlin.reflect.KClass<*>) = rule.waitUntil(10_000) { nav.currentDestination?.hasRoute(route) == true }
    private fun back() = rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private fun snapshot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "purchase-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cp ${file.absolutePath} /sdcard/Download/milestone-purchase-$name.png").use {
            java.io.FileInputStream(it.fileDescriptor).readBytes()
        }
    }

    private fun openSearchThenPurchase(query: String) {
        rule.onNodeWithContentDescription("Search").performClick()
        waitTag("globalSearchQuery")
        rule.onNodeWithTag("globalSearchQuery").performTextInput(query)
        rule.onNodeWithTag("searchPurchaseAction").performClick()
        at(Purchase::class)
    }

    private fun addFromLibrary(query: String, name: String, label: String) {
        rule.onNodeWithTag("libraryQuery").performTextClearance()
        rule.onNodeWithTag("libraryQuery").performTextInput(query)
        val row = hasTestTag("libraryProduct") and hasText(name)
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("libraryList").performScrollToNode(row) }.isSuccess }
        rule.onAllNodes(row)[0].performClick()
        rule.onNodeWithTag("libraryLabel").performTextClearance()
        rule.onNodeWithTag("libraryLabel").performTextInput(label)
        rule.onNodeWithText("Add").performClick()
        // The manual cards sit above the search results; scroll back to them before looking.
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("libraryList").performScrollToNode(hasTestTag("manualCard") and hasText(label, substring = true)) }.isSuccess
        }
    }

    private fun enterAmount(text: String) {
        // The inputs are the list's first item; scroll back to them before typing.
        rule.onNodeWithTag("purchaseList").performScrollToIndex(0)
        rule.onNodeWithTag("purchaseAmount").performTextClearance()
        rule.onNodeWithTag("purchaseAmount").performTextInput(text)
    }

    @Test fun purchaseFlowComparesManualAndConnectedCardsAndReturnsWithContext() {
        launch()
        openSearchThenPurchase("Delta")
        snapshot("01-empty")

        rule.onNodeWithTag("purchaseOpenLibrary").performClick()
        at(CardLibrary::class)
        addFromLibrary("gold card", "American Express Gold Card", "Gold groceries")
        addFromLibrary("gold card", "American Express Gold Card", "Gold dining")
        snapshot("02-library")
        back(); at(Purchase::class)

        enterAmount("100")
        rule.onNodeWithTag("purchaseMerchant").performTextInput("Cafe Uno")
        rule.onNodeWithTag("purchaseCategory").performClick()
        rule.onNodeWithText("Restaurants and dining").performClick()
        rule.onNodeWithText("In person").performClick()
        waitTag("purchaseSummary")
        // The connected card's $20 offer needs $150 in one purchase: at $100 it is below the minimum.
        rule.onNodeWithTag("purchaseList").performScrollToNode(hasText("below the 150 minimum", substring = true))
        waitText("below the 150 minimum", substring = true)

        rule.onNodeWithTag("purchaseList").performScrollToNode(hasTestTag("purchaseUnitValue"))
        rule.onAllNodesWithTag("purchaseUnitValue")[0].performTextInput("0.015")
        rule.onAllNodesWithText("Save")[0].performClick()
        snapshot("03-compared-100")

        enterAmount("200")
        rule.onNodeWithTag("purchaseList").performScrollToNode(hasText("qualifies", substring = true))
        waitText("qualifies", substring = true)
        snapshot("04-compared-200")

        rule.onNodeWithTag("purchaseList").performScrollToNode(hasText("Open this offer"))
        rule.onNodeWithText("Open this offer").performClick()
        at(OfferDetails::class)
        val route = nav.currentBackStackEntry!!.toRoute<OfferDetails>()
        assertEquals(listOf("amex", "1008", "fixture-cafe", "v1"), listOf(route.programId, route.cardId, route.offerId, route.sourceVersion))
        back(); at(Purchase::class)
        rule.onNodeWithTag("purchaseAmount").assertTextContains("200")
        rule.onNodeWithTag("purchaseMerchant").assertTextContains("Cafe Uno")

        back(); at(Search::class)
        rule.onNodeWithTag("globalSearchQuery").assertTextContains("Delta")
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("searchResultCount").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("searchTabBENEFITS").performClick()
        rule.onNodeWithTag("searchResultCount").assertTextEquals("1 result")
        back(); at(Dashboard::class)
        assertTrue("offers were only read", offerReads.get() > 0)
    }

    @Test fun purchaseActionIsInEveryScopedSearchAndBackReturnsToThatScope() {
        launch()
        rule.onNodeWithText("Benefits").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Search").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Search").performClick()
        waitText("Search benefits")
        rule.onNodeWithTag("searchPurchaseAction").performClick()
        at(Purchase::class)
        back(); at(Search::class)
        rule.onAllNodesWithText("Search benefits")[0].assertIsDisplayed()
        back()

        // The Offers tab's own Search button needs a connected offers program; open the same offers-scoped Search route it opens.
        rule.runOnUiThread {
            nav.navigate(Search) { launchSingleTop = true }
            nav.currentBackStackEntry?.savedStateHandle?.set("searchScope", SearchTab.OFFERS.name)
        }
        waitText("Search offers")
        rule.onNodeWithTag("searchPurchaseAction").assertHasClickAction().performClick()
        at(Purchase::class)
        back(); at(Search::class)
        rule.onAllNodesWithText("Search offers")[0].assertIsDisplayed()
    }

    @Test fun largeTextKeepsEveryControlReachable() {
        launch(fontScale = 2f)
        openSearchThenPurchase("")
        rule.onNodeWithTag("purchaseAmount").assertIsDisplayed()
        rule.onNodeWithTag("purchaseList").performScrollToNode(hasTestTag("purchaseNoResult"))
        snapshot("05-large-text")
        enterAmount("12.1234567")
        rule.onNodeWithTag("purchaseList").performScrollToIndex(0)
        waitText("at most 6 decimals", substring = true)
        rule.onNodeWithTag("purchaseOpenLibrary").performClick()
        at(CardLibrary::class)
        rule.onNodeWithTag("libraryAddCustom").assertHasClickAction()
        snapshot("06-library-large-text")
    }
}
