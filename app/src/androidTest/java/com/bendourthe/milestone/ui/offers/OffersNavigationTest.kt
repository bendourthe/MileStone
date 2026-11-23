package com.bendourthe.milestone.ui.offers

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: MileStoneDatabase
    private lateinit var accounts: RoomAccountRepository
    private lateinit var cards: RoomCardRepository
    private lateinit var nav: NavHostController
    private val models = ViewModelStore()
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
                eligibility = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.NOT_ADDED))),
            second to OfferSnapshot(second, OfferReadStatus.PARTIAL, listOf(MerchantOffer(second, "shared-campaign", "Fixture merchant", "Second card offer",
                enrollment = OfferEnrollment.ADDED))),
        )
    }

    @After fun close() {
        rule.runOnIdle { models.clear() }
        db.close()
    }

    private fun launchApp(fontScale: Float = 1f, suppliedOffers: Boolean = true) {
        val dashboard = DashboardViewModel(catalog, ObserveDashboard(accounts, catalog), settings, accounts,
            MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap())).also { models.put("dashboard", it) }
        val benefits = BenefitsViewModel(cards, catalog, accounts).also { models.put("benefits", it) }
        val add = CatalogViewModel(catalog, accounts, debounceMs = 0).also { models.put("catalog", it) }
        val prefs = SettingsViewModel(settings).also { models.put("settings", it) }
        val offers = (if (suppliedOffers) OffersViewModel(cards, catalog, accounts, OffersRepository { key ->
            snapshots.map { it[key] ?: OfferSnapshot(key) }
        }) else OffersViewModel(cards, catalog, accounts)).also { models.put("offers", it) }
        rule.setContent {
            nav = rememberNavController()
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MileStoneTheme { AuroraBackground(Modifier.fillMaxSize()) {
                    MileStoneApp(dashboard, add, prefs, catalog, "fixture", nav, benefitsViewModel = benefits,
                        createSearchViewModel = { SearchViewModel(accounts, cards, catalog) }, offersViewModel = offers)
                } }
            }
        }
    }

    private fun tab(label: String) { rule.onNode(hasText(label) and hasClickAction()).performClick() }
    private fun waitTag(tag: String) { rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() } }
    private fun waitText(text: String) { rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() } }
    private fun openCard(key: CardKey) {
        rule.onNodeWithTag("offersCards").performScrollToNode(hasTestTag("offersCard_${key.programId}_${key.cardId}"))
        rule.onNodeWithTag("offersCard_${key.programId}_${key.cardId}").performClick()
        waitTag("cardOffers")
        rule.runOnIdle { assertEquals(key.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
    }
    private fun chase() {
        tab("Offers")
        waitTag("offersProgram_chase")
        rule.onNodeWithTag("offersProgram_chase").performClick()
        waitTag("offersCards")
    }
    private fun snapshot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "offers-$evidenceId-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val target = "/sdcard/Download/milestone-offers-foundation-$evidenceId-$name.png"
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cp ${file.absolutePath} $target").use {
            FileInputStream(it.fileDescriptor).readBytes()
        }
    }

    @Test fun exactCardsOfferStatesAndBackForwardTabsUseTheRealApp() {
        val before = runBlocking { cards.allCardsWithBenefits() }
        val accountsBefore = runBlocking { accounts.observeAccounts().first() }
        launchApp()
        tab("Offers"); waitTag("offersProgram_chase"); snapshot("institutions")
        rule.onNodeWithTag("offersProgram_chase").performClick(); waitTag("offersCards")
        rule.onNodeWithText("Personal").assertIsDisplayed()
        rule.onNodeWithText("Business").assertIsDisplayed()
        rule.onNodeWithText("Unclassified").assertIsDisplayed()
        rule.onNodeWithTag("offersCard_${unknown.programId}_${unknown.cardId}")
            .assertContentDescriptionContains("Classification not set", substring = true)
        snapshot("cards")
        openCard(first)
        rule.onNodeWithText("First card offer").assertIsDisplayed()
        rule.onNodeWithText("Not added").assertIsDisplayed()
        rule.onNodeWithText("Eligible", substring = false).assertIsDisplayed()
        rule.onAllNodesWithText("Add offer").assertCountEquals(0)
        snapshot("offer")
        rule.onNodeWithContentDescription("Search").performClick()
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Search::class)) }
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("cardOffers")
        rule.runOnIdle { assertEquals(first.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("offersCards")
        rule.onRoot().performTouchInput { swipeLeft(durationMillis = 500) }; waitTag("cardOffers")
        rule.runOnIdle { assertEquals(first.cardId, nav.currentBackStackEntry!!.toRoute<CardOffers>().cardId) }
        rule.onRoot().performTouchInput { swipeRight(durationMillis = 500) }; waitTag("offersCards")
        openCard(second)
        rule.onNodeWithText("Second card offer").assertIsDisplayed()
        rule.onNodeWithText("Added", substring = false).assertIsDisplayed()
        rule.onNodeWithText("Offers list is incomplete").assertIsDisplayed()
        tab("Rewards")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Dashboard::class)) }
        tab("Benefits")
        rule.runOnIdle { assertTrue(nav.currentDestination!!.hasRoute(Benefits::class)) }
        tab("Offers"); waitTag("offersInstitutions")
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
            listOf(MerchantOffer(unknown, "opaque", literal, "javascript:fixture()")))) }
        waitText(literal)
        rule.onNodeWithText(literal).assertIsDisplayed().assertHasNoClickAction()
        rule.onNodeWithText("javascript:fixture()").assertIsDisplayed().assertHasNoClickAction()
        rule.onNodeWithText("Eligibility not checked").assertIsDisplayed()
        rule.onNodeWithText("Enrollment not checked").assertIsDisplayed()
        snapshot("literal-text")
    }

    @Test fun largeFontSectionsEmptyInstitutionAndRemovedCardsStayHonest() {
        launchApp(fontScale = 1.5f, suppliedOffers = false)
        tab("Offers"); waitTag("offersProgram_amex")
        rule.onNodeWithTag("offersProgram_amex").performClick(); waitText("No stored cards yet")
        rule.onNodeWithText("No offers", substring = false).assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").performClick(); waitTag("offersProgram_chase")
        rule.onNodeWithTag("offersProgram_chase").performClick(); waitTag("offersCards")
        rule.onNode(hasText("Personal") and hasClickAction()).performClick()
        rule.onNodeWithTag("offersCard_${first.programId}_${first.cardId}").assertDoesNotExist()
        snapshot("large-font")
        openCard(second)
        waitText("Offers have not been checked")
        runBlocking { accounts.removeAccount("chase") }
        waitText("Card is no longer available")
        tab("Offers"); waitTag("offersProgram_amex")
        rule.onNodeWithTag("offersProgram_chase").assertDoesNotExist()
    }
}
