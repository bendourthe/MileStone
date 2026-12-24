package com.bendourthe.milestone.ui.dashboard

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.FakeCatalog
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.ProgramCategory
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.ProgramSyncState
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeSettings
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val automatic = SyncCapability.Automatic(ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login")))
    private val catalog = FakeCatalog(
        listOf(
            testProgram("amex", "American Express", ProgramCategory.CREDIT_CARD, automatic),
            testProgram("hilton", "Hilton Honors", ProgramCategory.HOTEL, automatic),
        ),
    )
    private val accounts = FakeAccounts().apply {
        accounts.value = listOf(
            LoyaltyAccount("amex", 120_000, null, 1, 1, 0, 0, AccountStatus.CONNECTED, null),
            LoyaltyAccount("hilton", 80_000, null, 1, 1, 1, 1, AccountStatus.ERROR, FailureReason.Timeout),
        )
    }
    private val sync = MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap())
    private var refreshRequests = 0
    private val signIns = mutableListOf<String>()

    private fun show() {
        val settings = FakeSettings()
        val vm = DashboardViewModel(catalog, ObserveDashboard(accounts, catalog), settings, accounts, sync, requestRefreshAll = { refreshRequests++ })
        rule.setContent { MileStoneTheme { DashboardScreen(vm, onAddProgram = {}, onSignIn = { signIns += it }) } }
    }

    @Test
    fun syncingTileSaysWhatItIsDoingAndRefreshAllRequestsRefresh() {
        show()
        rule.onNodeWithContentDescription("Refresh programs").performClick()
        assertEquals(0, refreshRequests)
        rule.onNodeWithText("Refresh programs?").assertIsDisplayed()
        rule.onNodeWithTag("confirmPageRefresh").performClick()
        assertEquals(1, refreshRequests)
        sync.value = mapOf("amex" to ProgramSyncState.Syncing, "hilton" to ProgramSyncState.SigningIn)
        rule.waitForIdle()
        rule.onNodeWithText("Syncing...").assertIsDisplayed()
        rule.onNodeWithText("Signing in...").assertIsDisplayed()
        rule.onNodeWithText("Timed out").assertDoesNotExist()
        sync.value = emptyMap()
        rule.waitForIdle()
        rule.onNodeWithText("Syncing...").assertDoesNotExist()
        rule.onNodeWithText("Reconnect").assertDoesNotExist()
    }

    @Test
    fun pullingDownAsksBeforeRefreshingEverything() {
        show()
        val pull = { rule.onNodeWithTag("dashboardList").performTouchInput { swipeDown(startY = top + 10f, endY = bottom, durationMillis = 600) } }
        pull()
        rule.onNodeWithText("Refresh programs?").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(0, refreshRequests)
        rule.onNodeWithText("Refresh programs?").assertDoesNotExist()
        pull()
        rule.onNodeWithTag("confirmPageRefresh").performClick()
        assertEquals(1, refreshRequests)
    }

    @Test
    fun signedOutTileShowsSignInNeededInsteadOfAReconnectButton() {
        accounts.accounts.value = listOf(LoyaltyAccount("amex", 120_000, null, 1, 1, 0, 0, AccountStatus.NEEDS_RECONNECT, null))
        show()
        rule.onNodeWithText("Reconnect").assertDoesNotExist()
        rule.onNodeWithText("Sign-in needed").assertIsDisplayed().performClick()
        assertEquals(listOf("amex"), signIns)
    }

    @Test
    fun aRefusedPasswordKeepsItsChipThatOpensSignInAndLongPressExplains() {
        accounts.accounts.value = listOf(LoyaltyAccount("hilton", 80_000, null, 1, 1, 1, 1, AccountStatus.ERROR, FailureReason.PasswordRefused,
            signInStopReason = com.bendourthe.milestone.domain.SignInStopReason.REFUSED))
        show()
        rule.onNodeWithText("Retry").assertDoesNotExist()
        rule.onNodeWithText("Password refused").assertIsDisplayed().performClick()
        assertEquals(listOf("hilton"), signIns)
        rule.onNodeWithText("Password refused").performTouchInput { longClick() }
        rule.onNodeWithText(FailureReason.PasswordRefused.fullReason()).assertIsDisplayed()
    }

    @Test
    fun everySignInStopAndTimeoutShowsRetryWhoseDialogSaysWhatContinueDoes() {
        val cases = mapOf(
            FailureReason.Timeout to RetryAction.READ_AGAIN,
            FailureReason.SignInUnfinished to RetryAction.SIGN_IN_ONCE,
            FailureReason.CodeMissing to RetryAction.SIGN_IN_ONCE,
            FailureReason.VerificationRequired to RetryAction.SIGN_IN_ONCE,
            FailureReason.Interrupted to RetryAction.SIGN_IN_ONCE,
            FailureReason.ChallengeShown to RetryAction.OPEN_SIGN_IN,
            FailureReason.UnknownStep to RetryAction.OPEN_SIGN_IN,
            FailureReason.CodeRejected to RetryAction.OPEN_SIGN_IN,
        )
        val reason = androidx.compose.runtime.mutableStateOf<FailureReason>(FailureReason.Timeout)
        val retries = mutableListOf<Pair<String, RetryAction>>()
        val vm = DashboardViewModel(catalog, ObserveDashboard(accounts, catalog), FakeSettings(), accounts, sync, requestRefreshAll = {})
        accounts.accounts.value = listOf(LoyaltyAccount("hilton", 80_000, null, 1, 1, 1, 1, AccountStatus.ERROR, reason.value))
        rule.setContent { MileStoneTheme { DashboardScreen(vm, onAddProgram = {}, onRetry = { id, action -> retries += id to action }) } }
        for ((failure, action) in cases) {
            accounts.accounts.value = listOf(LoyaltyAccount("hilton", 80_000, null, 1, 1, 1, 1, AccountStatus.ERROR, failure))
            rule.waitForIdle()
            // No red text: the chip's label is gone and Retry takes its place.
            rule.onNodeWithText(failure.shortLabel()).assertDoesNotExist()
            rule.onNodeWithText("Retry").assertIsDisplayed().performClick()
            rule.onNodeWithText("Automatic sign-in failed").assertIsDisplayed()
            rule.onNodeWithText("You may need to sign in manually.").assertIsDisplayed()
            rule.onNodeWithText(failure.retryLine()).assertIsDisplayed()
            // Cancel changes nothing.
            rule.onNodeWithText("Cancel").performClick()
            rule.onNodeWithText("Automatic sign-in failed").assertDoesNotExist()
            assertEquals(emptyList<Pair<String, RetryAction>>(), retries)
            rule.onNodeWithText("Retry").performClick()
            rule.onNodeWithText("Continue").performClick()
            assertEquals("$failure", listOf("hilton" to action), retries)
            retries.clear()
        }
        // Each Continue action has its own line, so the dialog never promises another action.
        assertEquals("The page was slow. Continue reads it again without signing in.", FailureReason.Timeout.retryLine())
        assertEquals("The site showed a robot check. Continue opens the sign-in page.", FailureReason.ChallengeShown.retryLine())
        assertEquals("Continue tries once more while you wait, then opens the sign-in page.", FailureReason.CodeMissing.retryLine())
    }

    @Test
    fun retrySuggestsTextReadingOnlyWhenTheProgramTextsCodesAndReadingIsOff() {
        val alaska = testProgram("alaska", "Alaska Atmos Rewards", ProgramCategory.AIRLINE, automatic).copy(textKeywords = setOf("alaska"))
        val programs = FakeCatalog(listOf(alaska))
        accounts.accounts.value = listOf(LoyaltyAccount("alaska", 1_000, null, 1, 1, 1, 0, AccountStatus.ERROR, FailureReason.CodeMissing))
        val reading = kotlinx.coroutines.flow.MutableStateFlow(emptySet<String>())
        val vm = DashboardViewModel(programs, ObserveDashboard(accounts, programs), FakeSettings(), accounts, sync,
            savedSignIns = kotlinx.coroutines.flow.flowOf(setOf("alaska")), textReadingOn = reading)
        rule.setContent { MileStoneTheme { DashboardScreen(vm, onAddProgram = {}) } }
        val suggestion = "Turn on reading texted codes for Alaska Atmos Rewards to sign in automatically."
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText(suggestion).assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        reading.value = setOf("alaska")
        rule.waitForIdle()
        rule.onNodeWithText("Retry").performClick()
        rule.onNodeWithText(suggestion).assertDoesNotExist()
    }

    @Test
    fun retryIsReplacedBySigningInWhileTheProgramSyncs() {
        accounts.accounts.value = listOf(LoyaltyAccount("hilton", 80_000, null, 1, 1, 1, 1, AccountStatus.ERROR, FailureReason.SignInUnfinished))
        show()
        rule.onNodeWithText("Retry").performClick()
        sync.value = mapOf("hilton" to ProgramSyncState.SigningIn)
        rule.waitForIdle()
        rule.onNodeWithText("Retry").assertDoesNotExist()
        rule.onNodeWithText("Automatic sign-in failed").assertDoesNotExist()
        rule.onNodeWithText("Signing in...").assertIsDisplayed()
        // The dialog does not come back when the sync ends.
        sync.value = emptyMap()
        rule.waitForIdle()
        rule.onNodeWithText("Automatic sign-in failed").assertDoesNotExist()
    }

    @Test
    fun approvalNeededOffersOneTapThenNamesTheIssuerAppWhileWaiting() {
        val amex = testProgram("amex", "American Express", ProgramCategory.CREDIT_CARD, automatic).copy(approvalAppName = "Amex")
        accounts.accounts.value = listOf(LoyaltyAccount("amex", 120_000, null, 1, 1, 1, 1, AccountStatus.ERROR, FailureReason.ApprovalNeeded))
        val approvals = mutableListOf<String>()
        val cancels = mutableListOf<String>()
        val vm = DashboardViewModel(FakeCatalog(listOf(amex)), ObserveDashboard(accounts, FakeCatalog(listOf(amex))), FakeSettings(), accounts, sync, requestRefreshAll = {})
        rule.setContent {
            MileStoneTheme { DashboardScreen(vm, onAddProgram = {}, onApproveSignIn = { approvals += it }, onCancelApproval = { cancels += it }) }
        }
        rule.onNodeWithText("Approve sign-in").assertIsDisplayed().performClick()
        assertEquals(listOf("amex"), approvals)
        sync.value = mapOf("amex" to ProgramSyncState.AwaitingApproval)
        rule.waitForIdle()
        rule.onNodeWithText("Approve in your Amex app").assertIsDisplayed()
        rule.onNodeWithText("Approve sign-in").assertDoesNotExist()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("amex"), cancels)
    }
}
