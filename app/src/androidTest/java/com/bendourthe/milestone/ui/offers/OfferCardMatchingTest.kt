package com.bendourthe.milestone.ui.offers

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.theme.AuroraBackground
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OfferCardMatchingTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val dbName = "offers-matching-${UUID.randomUUID()}.db"
    private val evidenceId = InstrumentationRegistry.getArguments().getString("offersMatchEvidenceId")?.let { UUID.fromString(it).toString() } ?: UUID.randomUUID().toString()
    private lateinit var db: MileStoneDatabase
    private lateinit var cards: RoomCardRepository
    private lateinit var links: RoomOfferCardLinkRepository
    private val models = ViewModelStore()
    private val refreshes = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val shown = mutableStateOf<OffersViewModel?>(null)
    private val first = CardKey("chase", "c_0000000000000001")
    private val second = CardKey("chase", "c_0000000000000002")
    private val other = CardKey("chase", "c_0000000000000003")
    private val sourceKey = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "c".repeat(64))
    private fun source(generation: Long = 1) = PendingOfferCard(sourceKey, generation, generation, "Captured Chase card", "1008")

    private fun openDatabase() {
        db = Room.databaseBuilder(context, MileStoneDatabase::class.java, dbName).build()
        cards = RoomCardRepository(db)
        links = RoomOfferCardLinkRepository(db)
    }

    private fun model() = OffersViewModel(cards, StaticCatalogRepository(), RoomAccountRepository(db), cardLinks = links, onCardMatched = { refreshes += it })
        .also { models.put("offers", it) }

    @Before fun setup(): Unit = runBlocking {
        openDatabase()
        RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
        cards.addConnection(Connection("chase", "chase", CardSegment.PERSONAL, 0, 1))
        cards.addConnection(Connection("chase_2", "chase", CardSegment.BUSINESS, 1, 1))
        for ((index, pair) in listOf(first to "Fixture first card", second to "Fixture second card", other to "Other sign-in card").withIndex()) {
            db.cardDao().upsertCard(CardEntity("chase", pair.first.cardId, "1008", pair.second, index, 1, null))
        }
        db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", first.cardId, "a".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", second.cardId, "b".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase_2", "chase", first.cardId, "a".repeat(64), 1))
        db.cardDao().upsertCoverage(CardCoverageEntity("chase_2", "chase", other.cardId, "d".repeat(64), 1))
        links.recordSource(source())
    }

    @After fun close() {
        rule.runOnIdle { models.clear() }
        db.close()
        context.deleteDatabase(dbName)
    }

    private fun launch(fontScale: Float = 1f) {
        shown.value = model()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                MileStoneTheme { AuroraBackground(Modifier.fillMaxSize()) {
                    OffersScreen(requireNotNull(shown.value), {}, {}, programId = "chase")
                } }
            }
        }
        waitTag("matchOfferCards")
    }

    private fun waitTag(tag: String) { rule.waitUntil(15_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() } }
    private fun openMatch() {
        rule.onNodeWithTag("matchOfferCards").performClick()
        waitTag("matchCandidate_${first.cardId}")
    }

    private fun screenshot(name: String) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val systemError = automation.rootInActiveWindow?.findAccessibilityNodeInfosByText("System UI isn't responding").orEmpty()
        assertTrue("Emulator System UI failure invalidates rendered evidence", systemError.isEmpty())
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir(null), "offers-match-$evidenceId-$name.png")
        file.outputStream().use {
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
        val target = "/sdcard/Download/milestone-offers-match-$evidenceId-$name.png"
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("cp ${file.absolutePath} $target").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
    }

    @Test fun cancelThenConfirmSelectsExactCardAndPersistsAfterReopening() {
        launch()
        openMatch()
        rule.onNodeWithTag("confirmOfferCardMatch").assertIsNotEnabled()
        rule.onNodeWithTag("matchCandidate_${other.cardId}").assertDoesNotExist()
        rule.onNodeWithTag("matchCandidate_${first.cardId}").performClick()
        rule.onNodeWithTag("confirmOfferCardMatch").assertIsEnabled()
        screenshot("normal")
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithTag("offerCardMatchDialog").assertDoesNotExist()
        runBlocking { assertNull(links.resolve(sourceKey)) }
        assertTrue(refreshes.isEmpty())
        openMatch()
        rule.onNodeWithTag("confirmOfferCardMatch").assertIsNotEnabled()
        rule.onNodeWithTag("matchCandidate_${second.cardId}").performClick()
        rule.onNodeWithTag("confirmOfferCardMatch").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("matchOfferCards").fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(15_000) { refreshes.size == 1 }
        assertEquals(listOf("chase"), refreshes.toList())
        runBlocking { assertEquals(second, links.resolve(sourceKey)?.card) }
        rule.runOnIdle { models.clear() }
        db.close()
        openDatabase()
        val restarted = model()
        rule.runOnIdle { shown.value = restarted }
        waitTag("programOfferCards")
        rule.onNodeWithTag("offersSummary").assertDoesNotExist()
        rule.waitUntil(15_000) { (restarted.uiState.value as? OffersUiState.Ready)?.programs?.singleOrNull()?.cards?.size == 3 }
        rule.onNodeWithTag("matchOfferCards").assertDoesNotExist()
        runBlocking {
            assertEquals(second, links.resolve(sourceKey)?.card)
            assertEquals(listOf("Fixture first card", "Fixture second card", "Other sign-in card"), cards.observeCards("chase").first().map { it.name })
        }
    }

    @Test fun changedSourceRequiresFreshSelectionAndRemovedCoverageCannotBeChosen() {
        launch()
        openMatch()
        rule.onNodeWithTag("matchCandidate_${first.cardId}").performClick()
        runBlocking { links.recordSource(source(2)) }
        rule.waitUntil(15_000) { (shown.value?.matchState?.value as? OfferCardMatchState.Open)?.source?.generation == 2L }
        rule.waitForIdle()
        rule.onNodeWithTag("confirmOfferCardMatch").assertIsNotEnabled()
        runBlocking { db.cardDao().deleteCoverage("chase", listOf(first.cardId)) }
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("matchCandidate_${first.cardId}").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("matchCandidate_${second.cardId}").performClick()
        rule.onNodeWithTag("confirmOfferCardMatch").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("matchOfferCards").fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(15_000) { refreshes.size == 1 }
        assertEquals(listOf("chase"), refreshes.toList())
        runBlocking { assertEquals(second, links.resolve(sourceKey)?.card) }
    }

    @Test fun enlargedTextKeepsConfirmationVisibleAndSourceHashHidden() {
        launch(1.5f)
        openMatch()
        rule.onNodeWithTag("matchCandidate_${second.cardId}").performClick()
        rule.onNodeWithTag("confirmOfferCardMatch").assertIsDisplayed().assertIsEnabled()
        rule.onAllNodesWithText(sourceKey.accountHash, substring = true).assertCountEquals(0)
        screenshot("large-text")
        rule.onNodeWithText("Not now").performClick()
        runBlocking { assertNull(links.resolve(sourceKey)) }
        assertTrue(refreshes.isEmpty())
    }
}
