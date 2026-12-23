package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.FakeCatalog
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.sync.background.BackgroundSignInPolicy
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDateTime

/** The keep-alive's background sign-in through the real SyncManager (ADR-0012, D3 to D5). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SyncManagerBackgroundSignInTest {
    private val spec = ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login"))
    private val catalog = FakeCatalog(listOf(testProgram("p1", capability = SyncCapability.Automatic(spec))))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private var read: suspend () -> SyncResult = { SyncResult.NeedsReconnect }
    private var signIn: suspend () -> SyncResult = { SyncResult.Success(5_000) }
    private val signIns = mutableListOf<SignInContext?>()
    private val joins = mutableListOf<String>()
    private var usable = true
    private var paused = false
    private var present = true
    private var time = LocalDateTime.of(2026, 12, 16, 10, 0)
    private lateinit var manager: SyncManager

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("unused by the fake source")
    }

    private fun TestScope.build(): SyncManager = SyncManager(
        accounts, sessions, catalog,
        { program, _, _, mayType ->
            if (!mayType) return@SyncManager read()
            signIns += currentCoroutineContext()[SignInContext]
            // The real sign-in reads the saved password right before it types and sends it.
            manager.markStep(program.programId, ProgramSyncState.SigningIn)
            signIn()
        },
        backgroundScope, { Host }, { 1_000_000L + testScheduler.currentTime },
        canSignInAutomatically = { usable },
        elapsed = { testScheduler.currentTime },
        presence = PresenceGate { present },
        backgroundSignIn = BackgroundSignInPolicy(sessions, accounts, { usable }, { time }),
        onUserJoinedSignIn = { joins += it },
        signInPaused = { paused },
    ).also { manager = it }

    private suspend fun connected() {
        accounts.accounts.value = listOf(LoyaltyAccount("p1", 4_000, null, 1, 1, 0, 0, AccountStatus.CONNECTED, null))
        sessions.markConnected("p1", 1)
    }

    private fun account() = accounts.accounts.value.single()

    @Test
    fun aKeepAliveReadThatLandsSignedOutSignsInOnceAndStartsANewSession() = runTest {
        connected()
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(1, signIns.size)
        assertEquals(5_000L, account().balance)
        // The sign-in started a new session, so a later session end may be tried again.
        assertEquals(1_000_000L, sessions.records["p1"]?.connectedAtEpochMs)
    }

    @Test
    fun aSecondKeepAliveForTheSameSessionEndDoesNotSignIn() = runTest {
        connected()
        // A timed-out sign-in stays quiet on the tile, so the next keep-alive reads the program again.
        signIn = { SyncResult.Failure(FailureReason.Timeout) }
        var reads = 0
        read = { reads++; SyncResult.NeedsReconnect }
        val manager = build()
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        advanceTimeBy(SyncManager.MIN_INTERVAL_MS * 4)
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(2, reads)
        assertEquals(1, signIns.size)
        assertEquals("timeout", sessions.records["p1"]?.reSignInOutcome)
    }

    @Test
    fun aTimeoutANetworkErrorOrAnUnknownPageNeverSignsIn() = runTest {
        for (miss in listOf(SyncResult.Failure(FailureReason.Timeout), SyncResult.Failure(FailureReason.Network(null)),
            SyncResult.Failure(FailureReason.Unparseable), SyncResult.Failure(FailureReason.NeedsAttention))) {
            connected()
            read = { miss }
            build().refreshAll(RefreshReason.KEEP_ALIVE).join()
            advanceTimeBy(SyncManager.MIN_INTERVAL_MS * 4)
        }
        assertTrue(signIns.isEmpty())
    }

    // Owner decision 2026-12-18: a tile shows only a refresh the user asked for, the scheduled refresh, or a pause.
    private suspend fun TestScope.assertKeepAliveLeavesTheTile(miss: SyncResult, stop: SyncResult? = null) {
        read = { miss }
        stop?.let { signIn = { it } }
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(if (stop == null) 0 else 1, signIns.size)
        assertTrue(accounts.syncWrites.isEmpty())
        assertEquals(AccountStatus.CONNECTED, account().status)
    }

    @Test
    fun aBackgroundPageThatFailsToLoadLeavesTheTileUnchanged() = runTest {
        connected()
        assertKeepAliveLeavesTheTile(SyncResult.Failure(FailureReason.Network(null)))
    }

    @Test
    fun aBackgroundSignInThatStopsUnfinishedLeavesTheTileUnchanged() = runTest {
        connected()
        assertKeepAliveLeavesTheTile(SyncResult.NeedsReconnect, SyncResult.Failure(FailureReason.SignInUnfinished))
    }

    @Test
    fun aBackgroundSignInThatNeedsAnApprovalLeavesTheTileUnchanged() = runTest {
        connected()
        assertKeepAliveLeavesTheTile(SyncResult.NeedsReconnect, SyncResult.Failure(FailureReason.ApprovalNeeded))
    }

    @Test
    fun aBackgroundStopThatPausedTheSavedSignInShowsOnTheTile() = runTest {
        connected()
        signIn = { paused = true; SyncResult.Failure(FailureReason.PasswordRefused) }
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(AccountStatus.ERROR, account().status)
        assertEquals(FailureReason.PasswordRefused, account().lastError)
    }

    @Test
    fun aPageMissOfAnAlreadyPausedProgramStaysQuiet() = runTest {
        connected()
        paused = true
        read = { SyncResult.Failure(FailureReason.Network(null)) }
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertTrue(accounts.syncWrites.isEmpty())
    }

    @Test
    fun aPausedProgramIsSkipped() = runTest {
        connected()
        usable = false
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertTrue(signIns.isEmpty())
        assertTrue(sessions.records["p1"]?.reSignInForConnectedAt == null)
    }

    @Test
    fun anAttemptAtElevenAtNightIsRefused() = runTest {
        connected()
        time = time.withHour(23)
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertTrue(signIns.isEmpty())
    }

    @Test
    fun theBackgroundIsNeverPresentSoAppApprovalIsNeverChosen() = runTest {
        connected()
        present = true
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        val context = signIns.single()!!
        assertEquals(RefreshReason.KEEP_ALIVE, context.reason)
        assertEquals(false, context.presence())
    }

    @Test
    fun anAutoPushThatExpiresLeavesTheTileUnchangedWithoutANotification() = runTest {
        connected()
        signIn = { delay(120_000); SyncResult.Failure(FailureReason.ApprovalNeeded) }
        val results = mutableListOf<SyncResult>()
        SyncManager(
            accounts, sessions, catalog,
            { program, _, _, mayType ->
                if (!mayType) return@SyncManager read()
                manager.markStep(program.programId, ProgramSyncState.SigningIn)
                signIn()
            },
            backgroundScope, { Host }, { 1_000_000L + testScheduler.currentTime },
            canSignInAutomatically = { usable }, elapsed = { testScheduler.currentTime },
            backgroundSignIn = BackgroundSignInPolicy(sessions, accounts, { usable }, { time }),
            onResult = { _, result, _ -> results += result },
        ).also { manager = it }.refreshAll(RefreshReason.KEEP_ALIVE).join()
        // Owner decision 2026-12-18: a background stop that does not pause the saved sign-in stays off the tile;
        // the next refresh the user starts asks for the approval with the user present.
        assertEquals(null, account().lastError)
        assertTrue(results.isEmpty())
    }

    @Test
    fun anAttemptCutOffByProcessDeathIsNotRetriedAndStaysOffTheTile() = runTest {
        connected()
        // A previous process claimed this session end and died before recording an outcome.
        sessions.claimReSignIn("p1")
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertTrue(signIns.isEmpty())
        assertEquals(null, account().lastError)
    }

    @Test
    fun aTileRefreshAfterThePasswordWasSentJoinsWithOnePasswordFillAndGainsPresence() = runTest {
        connected()
        present = true
        signIn = { delay(60_000); SyncResult.Success(5_000) }
        val manager = build()
        val keepAlive = manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        assertEquals(false, signIns.single()!!.presence())
        manager.refresh("p1", RefreshReason.MANUAL)
        runCurrent()
        assertEquals(listOf("p1"), joins)
        // The running sign-in now reads presence at its next method choice.
        assertEquals(true, signIns.single()!!.presence())
        keepAlive.join()
        assertEquals(1, signIns.size)
        assertEquals(5_000L, account().balance)
    }

    @Test
    fun anAppOpenAfterThePasswordWasSentJoinsWithoutPresence() = runTest {
        connected()
        signIn = { delay(60_000); SyncResult.Success(5_000) }
        val manager = build()
        val keepAlive = manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        assertTrue(joins.isEmpty())
        assertEquals(false, signIns.single()!!.presence())
        keepAlive.join()
        assertEquals(1, signIns.size)
    }

    @Test
    fun aConnectAfterThePasswordWasSentJoinsAndReturnsTheBackgroundResult() = runTest {
        connected()
        signIn = { delay(60_000); SyncResult.Success(5_000) }
        val manager = build()
        manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        assertEquals(SyncResult.Success(5_000), manager.connect("p1"))
        assertEquals(1, signIns.size)
        assertEquals(listOf("p1"), joins)
    }

    @Test
    fun aTimeoutAfterAUserJoinedShowsOnTheTileInsteadOfStayingQuiet() = runTest {
        connected()
        signIn = { delay(60_000); SyncResult.Failure(FailureReason.Timeout) }
        val manager = build()
        val keepAlive = manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        manager.refresh("p1", RefreshReason.MANUAL)
        runCurrent()
        keepAlive.join()
        assertEquals(FailureReason.Timeout, account().lastError)
    }

    @Test
    fun aConnectNeverReturnsAnEarlierRunsResultAfterTheJoinedRunIsCancelled() = runTest {
        connected()
        val manager = build()
        // A first background run succeeds and stores its result.
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(1, signIns.size)
        // A later session end: the next background sign-in is cancelled while a connect waits on it.
        sessions.markConnected("p1", 2)
        signIn = { delay(60_000); SyncResult.Success(6_000) }
        advanceTimeBy(SyncManager.MIN_INTERVAL_MS * 4)
        val keepAlive = manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        val connect = async { manager.connect("p1") }
        runCurrent()
        manager.cancel("p1")
        keepAlive.join()
        assertEquals(SyncResult.Failure(FailureReason.Unexpected), connect.await())
    }

    @Test
    fun aSignInWhoseAdmissionFallsInQuietHoursNeverTypesThePassword() = runTest {
        connected()
        // The decision runs at 21:59; the clock reads 22:00 by the time the lane admits the sign-in.
        var calls = 0
        val clock = { if (++calls == 1) time.withHour(21).withMinute(59) else time.withHour(22).withMinute(0) }
        SyncManager(
            accounts, sessions, catalog,
            { program, _, _, mayType ->
                if (!mayType) return@SyncManager read()
                signIns += null
                manager.markStep(program.programId, ProgramSyncState.SigningIn)
                signIn()
            },
            backgroundScope, { Host }, { 1_000_000L + testScheduler.currentTime },
            canSignInAutomatically = { usable }, elapsed = { testScheduler.currentTime },
            backgroundSignIn = BackgroundSignInPolicy(sessions, accounts, { usable }, clock),
        ).also { manager = it }.refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertTrue(signIns.isEmpty())
        assertEquals(BackgroundSignInPolicy.OUTCOME_LATE, sessions.records["p1"]?.reSignInOutcome)
    }

    @Test
    fun aKeepAliveReadThatTimesOutIsReadOnceMoreAndNeverSignsIn() = runTest {
        connected()
        var reads = 0
        read = { if (reads++ == 0) SyncResult.Failure(FailureReason.Timeout) else SyncResult.NeedsReconnect }
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(2, reads)
        assertTrue(signIns.isEmpty())
        // The session end was not claimed, so the next round may still sign in once.
        assertEquals(false, sessions.records["p1"]?.reSignInTried)
    }

    @Test
    fun aBackgroundSignInThatTimesOutAsksForThePasswordOnlyOnce() = runTest {
        connected()
        signIn = { delay(SyncManager.AUTO_SIGN_IN_TIMEOUT_MS * 2); SyncResult.Success(5_000) }
        build().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(1, signIns.size)
        assertEquals("timeout", sessions.records["p1"]?.reSignInOutcome)
    }
}
