package com.bendourthe.milestone.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.bendourthe.milestone.MileStoneApplication
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.Card
import com.bendourthe.milestone.domain.CardDraft
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardList
import com.bendourthe.milestone.domain.assignBenefitKeys
import com.bendourthe.milestone.sync.background.AndroidReminderNotifier
import com.bendourthe.milestone.sync.background.CardLinks
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** A tapped benefit reminder opens its card in the running app, without starting MileStone again (G31). */
@RunWith(AndroidJUnit4::class)
class ReminderOpensCardTest {
    /** Starts no activity: a test scenario knows its activity by its first intent, which a tapped reminder replaces. */
    @get:Rule
    val rule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val container = (app.applicationContext as MileStoneApplication).container
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val gold = CardKey("amex", "71008")
    private var added = false

    @Before
    fun setUp() = runBlocking {
        instrumentation.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        added = container.accounts.addAccount("amex", AccountStatus.NEEDS_RECONNECT, 1)
        // Never touch an account the emulator already has.
        assumeTrue("the emulator app already has an Amex account", added)
        container.cards.applyCardList("amex", CardList.from(listOf(CardDraft("Example Gold Card", gold.cardId)), true), 1)
    }

    @After
    fun tearDown() = runBlocking {
        rule.runOnUiThread { resumed()?.finish() }
        manager.cancelAll()
        if (added) {
            container.cards.deleteProgramCards("amex")
            container.accounts.removeAccount("amex")
        }
    }

    private fun launch(intent: Intent = Intent(app, MainActivity::class.java)): Activity =
        instrumentation.startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Call on the main thread. */
    private fun resumed(): Activity? =
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).singleOrNull()

    private fun cardPageShown() = rule.onAllNodes(hasTestTag("cardBenefitsList")).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun tappingAReminderOpensItsCardInTheSameActivity() {
        val before = launch() as MainActivity
        val day = LocalDate.of(2026, 12, 31)
        val benefit = assignBenefitKeys(gold, listOf(BenefitDraft(BenefitSection.CREDIT_EARNED, "\$10 Example Credit",
            0, 1_000, 1_000, "Annual", completed = false, periodEnd = day))).single()
        AndroidReminderNotifier(app).post(Card("amex", gold.cardId, "Example Gold Card", 0, 1, 1), benefit, day)
        rule.waitUntil(5_000) { manager.activeNotifications.isNotEmpty() }

        manager.activeNotifications.single { it.notification.channelId == AndroidReminderNotifier.CHANNEL }.notification.contentIntent.send()

        rule.waitUntil(15_000) { cardPageShown() }
        rule.runOnUiThread { assertSame("the running activity was reused", before, resumed()) }

        // Recreating the activity (a rotation) must not open the card a second time.
        rule.runOnUiThread { before.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { !cardPageShown() }
        rule.runOnUiThread { before.recreate() }
        rule.waitUntil(15_000) { rule.runOnUiThread { resumed()?.let { it !== before } == true } }
        rule.waitForIdle()
        assertEquals(false, cardPageShown())
    }

    @Test
    fun aReminderThatStartsTheAppOpensItsCard() {
        launch(CardLinks.intent(app, gold))
        rule.waitUntil(15_000) { cardPageShown() }
    }

    @Test
    fun reopeningTheAppFromRecentsDoesNotOpenTheCardAgain() {
        launch(CardLinks.intent(app, gold).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertEquals(false, cardPageShown())
    }

    @Test
    fun anIntentWithoutTheTokenOpensNothing() {
        launch()
        app.startActivity(CardLinks.intent(app, gold).apply { removeExtra(CardLinks.EXTRA_TOKEN) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        instrumentation.waitForIdleSync()
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertEquals(false, cardPageShown())
    }
}
