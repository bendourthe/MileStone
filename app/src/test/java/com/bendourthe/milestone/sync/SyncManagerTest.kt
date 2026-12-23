package com.bendourthe.milestone.sync

import android.webkit.WebView
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.FakeCatalog
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.RefreshInterval
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.ui.FakeAccounts
import com.bendourthe.milestone.ui.FakeSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SyncManagerTest {
    private val base = 1_000_000_000L
    private val ids = (1..14).map { "p$it" }
    private val spec = ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login"))
    private val catalog = FakeCatalog(ids.map { testProgram(it, capability = SyncCapability.Automatic(spec)) } + testProgram("manual") + testProgram("aeroplan", capability = SyncCapability.Automatic(spec)) + testProgram("delta", capability = SyncCapability.Automatic(spec)))
    private val accounts = FakeAccounts()
    private val sessions = FakeSessions()
    private val fetches = mutableListOf<String>()
    private var running = 0
    private var maxRunning = 0
    private var behavior: suspend (String) -> SyncResult = { SyncResult.Success(5_000) }

    /** What a session read that may not sign in returns, when it differs from [behavior]. */
    private var readBehavior: (suspend (String) -> SyncResult)? = null
    private val signIns = mutableListOf<String>()
    private var hostRegistered = true

    private object Host : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = error("unused by the fake source")
    }

    private val autoSignIn = mutableSetOf<String>()
    private val results = mutableListOf<Triple<String, SyncResult, RefreshReason?>>()

    private fun TestScope.manager(scheduledBefore: suspend (Long) -> Long = { it }, runLog: SyncRunLog = SyncRunLog.UNLIMITED,
        held: HeldBalances = HeldBalances.NONE) = SyncManager(
        accounts = accounts,
        sessions = sessions,
        catalog = catalog,
        source = { program, _, _, signIn ->
            fetches += program.programId
            if (signIn) signIns += program.programId
            running++
            maxRunning = maxOf(maxRunning, running)
            try {
                readBehavior?.takeUnless { signIn }?.invoke(program.programId) ?: behavior(program.programId)
            } finally {
                running--
            }
        },
        scope = backgroundScope,
        host = { if (hostRegistered) Host else null },
        clock = { base + testScheduler.currentTime },
        elapsed = { testScheduler.currentTime },
        canSignInAutomatically = { it in autoSignIn },
        scheduledBefore = scheduledBefore,
        onResult = { id, result, reason -> results += Triple(id, result, reason) },
        runLog = runLog,
        heldBalances = held,
    )

    @Test
    fun stalledIssuerDoesNotBlockAnotherProgramsSignIn() = runTest {
        for (id in listOf("p1", "p2")) { connected(id, status = AccountStatus.NEEDS_RECONNECT); autoSignIn += id }
        readBehavior = { SyncResult.NeedsReconnect }
        // The stalled issuer would answer just after the sign-in deadline (ADR-0012), so it never gets the chance.
        behavior = { id -> if (id == "p1") delay(180_001); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(AccountStatus.CONNECTED, accounts.accounts.value.single { it.programId == "p2" }.status)
        assertEquals(AccountStatus.ERROR, accounts.accounts.value.single { it.programId == "p1" }.status)
        assertEquals(SyncManager.AUTO_SIGN_IN_TIMEOUT_MS, testScheduler.currentTime)
    }

    @Test
    fun queuedSessionReadsReceiveTheirOwnActiveReadBudget() = runTest {
        for (id in ids) { connected(id, status = AccountStatus.ERROR); autoSignIn += id }
        readBehavior = { delay(180_000); SyncResult.NeedsReconnect }
        behavior = { delay(180_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        // Each timed-out read is read once more, with its own budget (v0.11.0, D6).
        assertEquals(2 * SyncManager.FETCH_TIMEOUT_MS * (ids.size / SyncManager.MAX_CONCURRENT_FETCHES), testScheduler.currentTime)
        assertEquals(0, running)
        assertEquals(ids.size, accounts.syncWrites.size)
        assertTrue(accounts.syncWrites.all { it.second == SyncResult.Failure(FailureReason.Timeout) })
    }

    @Test
    fun disconnectedProgramWithSavedSignInReconnectsByItself() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT)
        autoSignIn += "p1"
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(Triple("p1", SyncResult.Success(5_000), RefreshReason.SCHEDULED), results.single())
    }

    @Test
    fun aSignedOutProgramWhoseSessionStillWorksReadsWithoutWaitingBehindASignIn() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT)
        connected("p3", status = AccountStatus.NEEDS_RECONNECT)
        autoSignIn += listOf("p1", "p2", "p3")
        readBehavior = { id -> if (id == "p1") SyncResult.NeedsReconnect else SyncResult.Success(6_000) }
        behavior = { delay(100_000); SyncResult.Success(5_000) }
        val refresh = manager().refreshAll(RefreshReason.MANUAL)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(AccountStatus.CONNECTED, account("p2").status)
        assertEquals(AccountStatus.CONNECTED, account("p3").status)
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
        refresh.join()
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(listOf("p1"), signIns)
    }

    @Test
    fun aKeepAliveReadNeverSignsIn() = runTest {
        connected("p1")
        autoSignIn += "p1"
        behavior = { SyncResult.NeedsReconnect }
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(listOf("p1"), fetches)
        assertTrue(signIns.isEmpty())
    }

    @Test
    fun savedSignInGetsTheLongerBudget() = runTest {
        connected("p1")
        connected("p2")
        autoSignIn += "p1"
        readBehavior = { id -> if (id == "p1") SyncResult.NeedsReconnect else { delay(SyncManager.FETCH_TIMEOUT_MS + 1_000); SyncResult.Success(5_000) } }
        behavior = { delay(SyncManager.FETCH_TIMEOUT_MS + 1_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(FailureReason.Timeout, account("p2").lastError)
    }

    @Test
    fun interactiveResultsAreReportedWithoutAReason() = runTest {
        connected("p1")
        manager().applyInteractive("p1", SyncResult.Success(9))
        assertEquals(Triple("p1", SyncResult.Success(9), null), results.single())
    }

    @Test
    fun connectAddsATileWhateverTheOutcome() = runTest {
        val manager = manager()
        behavior = { SyncResult.NeedsReconnect }
        assertEquals(SyncResult.NeedsReconnect, manager.connect("p1"))
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
        behavior = { SyncResult.Failure(FailureReason.Timeout) }
        assertEquals(SyncResult.Failure(FailureReason.Timeout), manager.connect("p2"))
        assertEquals(FailureReason.Timeout, account("p2").lastError)
        behavior = { SyncResult.Success(7_000) }
        assertEquals(SyncResult.Success(7_000), manager.connect("p1"))
        assertEquals(7_000L, account("p1").balance)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(Triple("p1", SyncResult.Success(7_000), null), results.last())
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun connectShowsTheTileWhileItSignsIn() = runTest {
        val manager = manager()
        behavior = { delay(60_000); SyncResult.Success(7_000) }
        backgroundScope.launch { manager.connect("p1") }
        runCurrent()
        assertNull(account("p1").balance)
        assertEquals(ProgramSyncState.Syncing, manager.state.value["p1"])
        manager.markStep("p1", ProgramSyncState.SigningIn)
        assertEquals(ProgramSyncState.SigningIn, manager.state.value["p1"])
        advanceTimeBy(61_000)
        assertEquals(7_000L, account("p1").balance)
        manager.markStep("p1", ProgramSyncState.AwaitingCode)
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun anApprovalSignInOnAServiceHostOutlivesTheActivityLeavingTheScreen() = runTest {
        val manager = manager()
        // The user approves in the issuer's app for 90 s; MileStone's activity stops meanwhile (ADR-0012, D5).
        behavior = { delay(90_000); SyncResult.Success(7_000) }
        val serviceHost = object : WebViewHost {
            override suspend fun <T> withAttachedWebView(block: suspend (android.webkit.WebView) -> T): T = error("not used")
        }
        val signIn = backgroundScope.launch { manager.connect("p1", serviceHost = serviceHost) }
        runCurrent()
        manager.cancelHeadless()
        hostRegistered = false
        advanceTimeBy(91_000)
        assertTrue(signIn.isCompleted && !signIn.isCancelled)
        assertEquals(7_000L, account("p1").balance)
    }

    @Test
    fun anAddedProgramSignsInAtOnceWhileBackgroundRefreshesHoldEveryPermit() = runTest {
        connected("p1")
        connected("p2")
        val manager = manager()
        behavior = { if (it == "p3") SyncResult.Success(7_000) else { delay(120_000); SyncResult.Success(5_000) } }
        manager.refreshAll(RefreshReason.MANUAL)
        runCurrent()
        val added = backgroundScope.launch { manager.connect("p3") }
        runCurrent()
        assertTrue(added.isCompleted)
        assertEquals(7_000L, account("p3").balance)
    }

    @Test
    fun removingAProgramStopsItsSignInSoNothingKeepsRunningOnADestroyedPage() = runTest {
        val manager = manager()
        behavior = { delay(SyncManager.AUTO_SIGN_IN_TIMEOUT_MS); SyncResult.Success(7_000) }
        val signingIn = backgroundScope.launch { manager.connect("p1") }
        runCurrent()
        manager.stop("p1")
        assertTrue(signingIn.isCancelled)
        assertEquals(0, running)
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun connectGivesTheHiddenSignInTheLongerBudget() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        behavior = { delay(SyncManager.FETCH_TIMEOUT_MS + 1_000); SyncResult.Success(5_000) }
        assertEquals(SyncResult.Success(5_000), manager().connect("p1"))
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test
    fun connectRefusesProgramsThatCannotSync() = runTest {
        assertEquals(SyncResult.Unsupported, manager().connect("manual"))
        assertTrue(fetches.isEmpty())
    }

    private suspend fun connected(
        id: String,
        status: AccountStatus = AccountStatus.CONNECTED,
        lastAttempt: Long? = null,
        failures: Int = 0,
        balance: Long? = 4_000,
        updated: Long? = null,
    ) {
        accounts.accounts.value = accounts.accounts.value + LoyaltyAccount(id, balance, null, updated, lastAttempt, failures, accounts.accounts.value.size, status, null)
        sessions.markConnected(id, 1)
    }

    private fun account(id: String) = accounts.accounts.value.single { it.programId == id }

    @Test
    fun successUpdatesBalanceAndVerifiesSession() = runTest {
        connected("p1")
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(5_000L, account("p1").balance)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(base, sessions.get("p1")?.lastVerifiedEpochMs)
    }

    @Test
    fun loginPageYieldsNeedsReconnect() = runTest {
        connected("p1")
        behavior = { SyncResult.NeedsReconnect }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
    }

    @Test
    fun timeoutIsMeasuredFromPermitAcquisition() = runTest {
        listOf("p1", "p2", "p3").forEach { connected(it) }
        behavior = { delay(120_000); SyncResult.Success(1) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf(FailureReason.Timeout, FailureReason.Timeout, FailureReason.Timeout), listOf("p1", "p2", "p3").map { account(it).lastError })
        // Two run at a time and each is read twice; a second read queues behind p3's first one.
        assertEquals(listOf(base + 60_000, base + 90_000, base + 90_000), listOf("p1", "p2", "p3").map { account(it).lastAttemptEpochMs })
    }

    @Test
    fun concurrentRequestsShareOneFetch() = runTest {
        connected("p1")
        behavior = { delay(1_000); SyncResult.Success(5_000) }
        val manager = manager()
        val all = manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        val manual = manager.refresh("p1", RefreshReason.MANUAL)
        all.join()
        manual.join()
        assertEquals(listOf("p1"), fetches)
    }

    @Test
    fun openingTheAppReplacesARunningKeepAliveSoTheSavedSignInIsUsed() = runTest {
        connected("p1")
        autoSignIn += "p1"
        behavior = { delay(1_000); SyncResult.Success(5_000) }
        val manager = manager()
        val keepAlive = manager.refreshAll(RefreshReason.KEEP_ALIVE)
        runCurrent()
        val open = manager.refreshAll(RefreshReason.SCHEDULED)
        keepAlive.join()
        open.join()
        assertEquals(listOf("p1", "p1"), fetches)
        assertEquals(listOf(RefreshReason.SCHEDULED), results.map { it.third })
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun openingTheAppRecoversASignedOutProgramOnceItsBackoffHasElapsed() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT, lastAttempt = base - SyncManager.MIN_INTERVAL_MS)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT, lastAttempt = base - SyncManager.MIN_INTERVAL_MS)
        autoSignIn += "p1"
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
    }

    @Test
    fun atMostTwoFetchesAtOnceAcrossFourteenPrograms() = runTest {
        ids.forEach { connected(it) }
        behavior = { delay(1_000); SyncResult.Success(5_000) }
        val manager = manager()
        val job = manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        assertEquals(ids.toSet(), manager.state.value.keys)
        job.join()
        assertEquals(14, fetches.size)
        assertEquals(2, maxRunning)
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun theScheduledRefreshUpdatesEveryBalanceOlderThanItsTimeAndMaySignIn() = runTest {
        val hour = 60 * 60_000L
        connected("p1", updated = base - 40 * hour)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT, updated = base - 40 * hour)
        connected("p3", updated = base - hour)
        autoSignIn += "p2"
        val manager = SyncManager(
            accounts, sessions, catalog,
            { program, _, _, _ -> fetches += program.programId; SyncResult.Success(5_000) },
            backgroundScope, { Host }, { base + testScheduler.currentTime },
            canSignInAutomatically = { it in autoSignIn },
            scheduledBefore = { now -> RefreshInterval.WEEKLY.lastAt(now, ZoneOffset.UTC) },
        )
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(setOf("p1", "p2"), fetches.toSet())
        assertEquals(AccountStatus.CONNECTED, account("p2").status)
    }

    @Test
    fun aTimedOutSignInIsAttemptedOncePerExplicitRefresh() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT)
        connected("p3", status = AccountStatus.NEEDS_RECONNECT)
        autoSignIn += listOf("p1", "p2", "p3")
        readBehavior = { SyncResult.NeedsReconnect }
        var signingIn = 0
        var maxSigningIn = 0
        behavior = { id ->
            maxSigningIn = maxOf(maxSigningIn, ++signingIn)
            delay(1_000)
            signingIn--
            when {
                id == "p3" -> SyncResult.Failure(FailureReason.Timeout)
                signIns.count { it == id } == 1 -> SyncResult.Failure(FailureReason.Timeout)
                else -> SyncResult.Success(5_000)
            }
        }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(listOf("p1", "p2", "p3"), signIns)
        assertEquals(2, maxSigningIn)
        assertEquals(listOf(AccountStatus.ERROR, AccountStatus.ERROR, AccountStatus.ERROR), listOf("p1", "p2", "p3").map { account(it).status })
    }

    @Test
    fun aRefusedPasswordOrAMissingCodeIsNeverRetriedAndNothingIsRetriedWithoutASavedSignIn() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT)
        connected("p3")
        autoSignIn += listOf("p1", "p2")
        behavior = { id ->
            when (id) {
                "p1" -> SyncResult.Failure(FailureReason.PasswordRefused)
                "p2" -> SyncResult.Failure(FailureReason.CodeMissing)
                else -> SyncResult.Failure(FailureReason.Timeout)
            }
        }
        manager().refreshAll(RefreshReason.MANUAL).join()
        // p2 first observes the code challenge without credentials, then uses authorized support once.
        // p3 timed out, so it is read once more, still without a sign-in.
        assertEquals(listOf("p1", "p2", "p2", "p3", "p3"), fetches.sorted())
        assertEquals(listOf("p2"), signIns)
    }

    @Test
    fun backgroundSignInsTakeOneSlotWhileSessionReadsRunBesideThem() = runTest {
        connected("in1", status = AccountStatus.NEEDS_RECONNECT)
        connected("in2", status = AccountStatus.NEEDS_RECONNECT)
        connected("p1")
        connected("p2")
        val catalog = FakeCatalog(listOf("in1", "in2", "p1", "p2").map { testProgram(it, capability = SyncCapability.Automatic(spec)) })
        var signingIn = 0
        var maxSigningIn = 0
        val manager = SyncManager(
            accounts, sessions, catalog,
            { program, _, _, mayType ->
                if (!mayType && program.programId.startsWith("in")) return@SyncManager SyncResult.NeedsReconnect
                val signIn = mayType
                if (signIn) maxSigningIn = maxOf(maxSigningIn, ++signingIn)
                running++
                maxRunning = maxOf(maxRunning, running)
                delay(1_000)
                running--
                if (signIn) signingIn--
                SyncResult.Success(5_000)
            },
            backgroundScope, { Host }, { base + testScheduler.currentTime },
            canSignInAutomatically = { it.startsWith("in") },
        )
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        // The second sign-in slot stays free for one the user starts (SyncLanes).
        assertEquals(1, maxSigningIn)
        assertEquals(3, maxRunning)
        assertEquals(2_000L, testScheduler.currentTime)
    }

    @Test
    fun ineligibleAccountsAreNeverFetched() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.UNSUPPORTED)
        connected("manual")
        connected("p3")
        sessions.clear("p3")
        val manager = manager()
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(emptyList<String>(), fetches)
    }

    @Test
    fun noRegisteredHostWritesNothing() = runTest {
        connected("p1")
        hostRegistered = false
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(emptyList<String>(), fetches)
        assertEquals(emptyList<Pair<String, SyncResult>>(), accounts.syncWrites)
    }

    @Test
    fun backoffAfterThreeFailures() = runTest {
        assertEquals(20 * 60_000L, SyncManager.waitAfter(3))
        assertEquals(6 * 60 * 60_000L, SyncManager.waitAfter(30))
        connected("p1", status = AccountStatus.ERROR, failures = 3, lastAttempt = base - 15 * 60_000)
        connected("p2", status = AccountStatus.ERROR, failures = 3, lastAttempt = base - 21 * 60_000)
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(listOf("p2"), fetches)
    }

    @Test
    fun keepAliveNeverSignsInAndSkipsStoppedSignIns() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map { if (it.programId == "p2") it.copy(lastError = FailureReason.CodeMissing) else it }
        connected("p3")
        autoSignIn += listOf("p1", "p3")
        behavior = { delay(SyncManager.FETCH_TIMEOUT_MS + 1_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals("one read and its one retry", listOf("p3", "p3"), fetches)
        assertTrue(signIns.isEmpty())
    }

    @Test
    fun aKeepAliveIncompletePageNeverManufacturesASignInIssue() = runTest {
        connected("p1")
        connected("p2")
        connected("p3")
        behavior = { id -> SyncResult.Failure(when (id) {
            "p1" -> FailureReason.Timeout
            "p2" -> FailureReason.Unparseable
            else -> FailureReason.NeedsAttention
        }) }
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        for (id in listOf("p1", "p2", "p3")) {
            assertEquals(AccountStatus.CONNECTED, account(id).status)
            assertNull(account(id).lastError)
            assertEquals(0, account(id).consecutiveFailures)
        }
        assertTrue(results.isEmpty())
    }

    @Test
    fun aManualUnknownPageStillReportsItsFailure() = runTest {
        connected("p1")
        behavior = { SyncResult.Failure(FailureReason.NeedsAttention) }
        manager().refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(AccountStatus.ERROR, account("p1").status)
        assertEquals(FailureReason.NeedsAttention, account("p1").lastError)
        assertEquals(listOf(Triple("p1", SyncResult.Failure(FailureReason.NeedsAttention), RefreshReason.MANUAL)), results)
    }

    @Test
    fun aKeepAliveMissNeverChangesAnErrorAlreadyOnTheTile() = runTest {
        // A timeout from a scheduled sign-in is real news; a later quiet keep-alive miss must not hide it.
        connected("p1", status = AccountStatus.ERROR)
        connected("p2", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map {
            it.copy(lastError = if (it.programId == "p1") FailureReason.Timeout else FailureReason.Network(503), consecutiveFailures = 0)
        }
        behavior = { id -> SyncResult.Failure(if (id == "p1") FailureReason.Timeout else FailureReason.NeedsAttention) }
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(FailureReason.Timeout, account("p1").lastError)
        assertEquals(FailureReason.Network(503), account("p2").lastError)
        assertTrue(results.isEmpty())
    }

    @Test
    fun aRefreshNeverStartsBesideASignInTheOwnerStarted() = runTest {
        connected("p1")
        autoSignIn += "p1"
        behavior = { delay(10_000); SyncResult.Success(5_000) }
        val manager = manager()
        val connect = backgroundScope.launch { manager.connect("p1") }
        runCurrent()
        manager.refresh("p1", RefreshReason.MANUAL).join()
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        // Only the user's sign-in fetched; neither refresh nor a retry submitted the password beside it.
        assertEquals(listOf("p1"), fetches)
        connect.join()
    }

    @Test
    fun aNetworkFailureDoesNotMarkTheSessionEnded() = runTest {
        connected("p1")
        autoSignIn += "p1"
        readBehavior = { SyncResult.Failure(FailureReason.Network(null)) }
        val manager = manager()
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        fetches.clear()
        readBehavior = null
        manager.refresh("p1", RefreshReason.MANUAL).join()
        // The user's refresh reads the session first instead of typing the password over it.
        assertTrue(signIns.isEmpty())
    }

    @Test
    fun aKeepAliveThatLandsSignedOutKeepsTheExistingTile() = runTest {
        connected("p1")
        behavior = { SyncResult.NeedsReconnect }
        manager().refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test
    fun aSessionThatLastReadSignedOutSignsInWithoutAnotherRead() = runTest {
        connected("p1")
        autoSignIn += "p1"
        readBehavior = { SyncResult.NeedsReconnect }
        val manager = manager()
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(listOf("p1"), fetches)
        fetches.clear()
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), fetches)
        assertEquals(listOf("p1"), signIns)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        // After a success the session is trusted again, so the next refresh reads before any sign-in.
        fetches.clear()
        readBehavior = null
        advanceTimeBy(SyncManager.MANUAL_REPEAT_WINDOW_MS + 1)
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), fetches)
        assertEquals(listOf("p1"), signIns)
    }

    @Test
    fun aSessionReadThatWorksIsTriedBeforeASignIn() = runTest {
        connected("p1")
        autoSignIn += "p1"
        readBehavior = { SyncResult.Success(7_000) }
        manager().refresh("p1", RefreshReason.MANUAL).join()
        assertTrue(signIns.isEmpty())
    }

    @Test
    fun anOwnerRefreshThatTimesOutStillShowsOnTheTile() = runTest {
        connected("p1")
        behavior = { SyncResult.Failure(FailureReason.Timeout) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(FailureReason.Timeout, account("p1").lastError)
    }

    @Test
    fun aRefusedPasswordIsNotRetriedOnOpenWhileBlocked() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.PasswordRefused) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertTrue(fetches.isEmpty())
        autoSignIn += "p1"
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
    }

    @Test
    fun manualIgnoresWindowsButDropsRepeatsWithinTenSeconds() = runTest {
        connected("p1", status = AccountStatus.ERROR, failures = 5, lastAttempt = base - 60_000)
        val manager = manager()
        manager.refresh("p1", RefreshReason.MANUAL).join()
        advanceTimeBy(5_000)
        manager.refresh("p1", RefreshReason.MANUAL).join()
        advanceTimeBy(6_000)
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(listOf("p1", "p1"), fetches)
    }

    @Test
    fun backgroundingMidSyncLeavesQueuedTilesUnchanged() = runTest {
        listOf("p1", "p2", "p3").forEach { connected(it) }
        behavior = { delay(10_000); SyncResult.Success(5_000) }
        val manager = manager()
        manager.refreshAll(RefreshReason.SCHEDULED)
        advanceTimeBy(1_000)
        manager.cancelHeadless()
        advanceTimeBy(60_000)
        assertEquals(emptyList<Pair<String, SyncResult>>(), accounts.syncWrites)
        assertEquals(listOf(AccountStatus.CONNECTED), listOf("p1", "p2", "p3").map { account(it).status }.distinct())
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun implausibleHeadlessReadIsRejected() = runTest {
        connected("p1", balance = 100_000)
        behavior = { SyncResult.Success(0) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(100_000L, account("p1").balance)
        assertEquals(FailureReason.Implausible, account("p1").lastError)
    }

    @Test
    fun sourceExceptionBecomesUnexpectedForThatProgramOnly() = runTest {
        connected("p1")
        connected("p2")
        behavior = { id -> if (id == "p1") error("boom") else SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(FailureReason.Unexpected, account("p1").lastError)
        assertEquals(5_000L, account("p2").balance)
    }

    @Test
    fun firstLoginCreatesConnectedAccountAndSession() = runTest {
        val manager = manager()
        assertEquals(SyncResult.Success(82_410), manager.applyInteractive("p1", SyncResult.Success(82_410)))
        assertEquals(82_410L, account("p1").balance)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(base, sessions.get("p1")?.connectedAtEpochMs)
        assertTrue(manager.state.value.isEmpty())
    }

    @Test
    fun repeatLoginUpdatesTheSameAccount() = runTest {
        val manager = manager()
        manager.applyInteractive("p1", SyncResult.Success(82_410))
        manager.applyInteractive("p1", SyncResult.Success(90_000))
        assertEquals(listOf(90_000L), accounts.accounts.value.map { it.balance })
    }

    @Test
    fun interactiveLoginCancelsHeadlessFetch() = runTest {
        connected("p1")
        behavior = { delay(10_000); SyncResult.Success(1) }
        val manager = manager()
        manager.refreshAll(RefreshReason.SCHEDULED)
        advanceTimeBy(1_000)
        manager.applyInteractive("p1", SyncResult.Success(82_410))
        advanceTimeBy(60_000)
        assertEquals(listOf("p1" to SyncResult.Success(82_410)), accounts.syncWrites)
    }

    @Test
    fun repositoryErrorSurfacesAsUnexpectedWithoutSession() = runTest {
        val failing = object : com.bendourthe.milestone.domain.AccountRepository by accounts {
            override suspend fun applySyncResult(
                programId: String, result: SyncResult, completedEpochMs: Long, createIfMissing: Boolean,
            ) = error("disk full")
        }
        val manager = SyncManager(failing, sessions, catalog, { _, _, _, _ -> SyncResult.Unsupported }, backgroundScope, { Host }, { base })
        assertEquals(SyncResult.Failure(FailureReason.Unexpected), manager.applyInteractive("p1", SyncResult.Success(1)))
        assertNull(sessions.get("p1"))
    }

    @Test
    fun plausibilityRule() {
        val implausible = SyncResult.Failure(FailureReason.Implausible)
        val cases = listOf(
            Triple(SyncResult.Success(0), 5_000L, false) to implausible,
            Triple(SyncResult.Success(499), 5_000L, false) to implausible,
            Triple(SyncResult.Success(500), 5_000L, false) to SyncResult.Success(500),
            Triple(SyncResult.Success(0), 0L, false) to SyncResult.Success(0),
            Triple(SyncResult.Success(0), null, false) to SyncResult.Success(0),
            Triple(SyncResult.Success(0), 5_000L, true) to SyncResult.Success(0),
            Triple(SyncResult.NeedsReconnect, 5_000L, false) to SyncResult.NeedsReconnect,
        )
        for ((input, expected) in cases) {
            assertEquals(input.toString(), expected, SyncManager.checkPlausible(input.first, input.second, input.third))
        }
    }
    @Test fun unfinishedSignInAndVerificationHandoffAreNotImmediatelyRestarted() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT)
        connected("p2", status = AccountStatus.NEEDS_RECONNECT)
        autoSignIn += listOf("p1", "p2")
        readBehavior = { SyncResult.NeedsReconnect }
        behavior = { id -> SyncResult.Failure(if (id == "p1") FailureReason.SignInUnfinished else FailureReason.VerificationRequired) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(listOf("p1", "p2"), signIns.sorted())
    }

    @Test fun aKnownUnfinishedSignInDoesNotSpendThirtySecondsReadingAnExpiredSessionFirst() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.SignInUnfinished) }
        autoSignIn += "p1"
        readBehavior = { delay(30_000); SyncResult.NeedsReconnect }
        behavior = { delay(6_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), signIns)
        assertEquals(listOf("p1"), fetches)
        assertEquals(6_000L, testScheduler.currentTime)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test fun anExistingSessionCodeChallengeCanUseTheAuthorizedSignInSupport() = runTest {
        connected("p1"); autoSignIn += "p1"
        readBehavior = { SyncResult.Failure(FailureReason.CodeMissing) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), signIns)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test fun queuedStartupProgramsGetAnAttemptInsteadOfTimingOutBeforeTheirTurn() = runTest {
        for (id in listOf("p1", "p2", "p3")) { connected(id, status = AccountStatus.ERROR); autoSignIn += id }
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.SignInUnfinished) }
        behavior = { delay(40_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        // App-open sign-ins take one slot at a time; each still gets its own full attempt.
        assertEquals(120_000L, testScheduler.currentTime)
        assertTrue(accounts.accounts.value.all { it.status == AccountStatus.CONNECTED })
        assertEquals(3, signIns.size)
    }

    @Test fun aReadTimeoutDoesNotProveThatCredentialsShouldBeSubmitted() = runTest {
        connected("p1"); autoSignIn += "p1"
        readBehavior = { SyncResult.Failure(FailureReason.Timeout) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertTrue(signIns.isEmpty())
        assertEquals(listOf("p1", "p1"), fetches)
        assertEquals(FailureReason.Timeout, account("p1").lastError)
    }

    @Test fun anUnchangedTimedOutAuthenticationIsNotSilentlySubmittedAgain() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.SignInUnfinished) }
        autoSignIn += "p1"
        behavior = { SyncResult.Failure(FailureReason.Timeout) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), signIns)
        assertEquals(listOf("p1"), fetches)
    }

    @Test fun aQualifiedDeltaSessionTimeoutStillCannotSubmitCredentials() = runTest {
        connected("delta", status = AccountStatus.ERROR, failures = 5, lastAttempt = base - 1_000)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.Timeout) }
        autoSignIn += "delta"
        readBehavior = { SyncResult.Failure(FailureReason.Timeout) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("delta", "delta"), fetches)
        assertTrue(signIns.isEmpty())
        assertEquals(FailureReason.Timeout, account("delta").lastError)
    }

    @Test fun aScheduledRunRetriesUnfinishedSignInsButNeverAPausedRefusedPassword() = runTest {
        for (id in listOf("p1", "p2", "p3")) connected(id, status = AccountStatus.ERROR, lastAttempt = base - 1_000, failures = 8)
        // A refused password pauses the saved sign-in, so it is not usable automatically (ADR-0013 safety rule).
        autoSignIn += listOf("p1", "p2")
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = when (it.programId) {
            "p1", "p2" -> FailureReason.SignInUnfinished
            else -> FailureReason.PasswordRefused
        }) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(setOf("p1", "p2"), signIns.toSet())
        assertEquals(FailureReason.PasswordRefused, account("p3").lastError)
    }

    @Test fun backgroundSessionExpiryDoesNotInvalidateCurrentDataOrTriggerStartupSignIn() = runTest {
        connected("p1", updated = base - 1_000)
        autoSignIn += "p1"
        readBehavior = { SyncResult.NeedsReconnect }
        val manager = manager(scheduledBefore = { base - 60_000 })
        manager.refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
        assertTrue(signIns.isEmpty())
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), signIns)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test fun openingRecoversAnOlderVisibleIssueEvenWhenSavedDataIsCurrent() = runTest {
        connected("p1", status = AccountStatus.ERROR, updated = base - 1_000,
            lastAttempt = base - SyncManager.MIN_INTERVAL_MS, failures = 1)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.Timeout) }
        autoSignIn += "p1"
        manager(scheduledBefore = { base - 60_000 }).refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
        assertTrue(signIns.isEmpty())
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
    }

    @Test fun aQueuedSignInSaysItIsWaitingUntilItsSlotFrees() = runTest {
        for (id in listOf("p1", "p2")) { connected(id, status = AccountStatus.NEEDS_RECONNECT); autoSignIn += id }
        readBehavior = { SyncResult.NeedsReconnect }
        behavior = { delay(10_000); SyncResult.Success(5_000) }
        val manager = manager()
        val refresh = manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        assertEquals(1, signIns.size)
        val waiting = listOf("p1", "p2").single { it !in signIns }
        assertEquals(ProgramSyncState.WaitingToSignIn, manager.state.value[waiting])
        assertEquals(ProgramSyncState.Syncing, manager.state.value[signIns.single()])
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(ProgramSyncState.Syncing, manager.state.value[waiting])
        refresh.join()
        assertTrue(manager.state.value.isEmpty())
    }

    @Test fun backgroundSignInsRunTapFreeProgramsBeforeOneThatLastNeededApproval() = runTest {
        for (id in listOf("p1", "p2", "p3")) { connected(id, status = AccountStatus.NEEDS_RECONNECT); autoSignIn += id }
        accounts.accounts.value = accounts.accounts.value.map {
            if (it.programId == "p2") it.copy(preferredMethod = "APP_APPROVAL") else it
        }
        readBehavior = { SyncResult.NeedsReconnect }
        behavior = { delay(1_000); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals("p2", signIns.last())
        assertEquals(3, signIns.size)
    }

    @Test fun retryAfterATimeoutReadsAgainWithoutSigningIn() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        accounts.accounts.value = accounts.accounts.value.map { it.copy(lastError = FailureReason.Timeout) }
        autoSignIn += "p1"
        readBehavior = { SyncResult.NeedsReconnect }
        manager().readAgain("p1").join()
        assertEquals(listOf("p1"), fetches)
        assertTrue(signIns.isEmpty())
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
    }

    /** One claim per period, in memory, as the DataStore log decides it. */
    private class OneClaimPerPeriod : SyncRunLog {
        val claimed = mutableSetOf<Long>()
        override suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean) = claimed.add(periodStart)
        override suspend fun isClaimed(periodStart: Long, now: Long) = periodStart in claimed
    }

    @Test fun aSecondScheduledRunInTheSamePeriodStartsNoFetch() = runTest {
        for (id in listOf("p1", "p2")) connected(id, status = AccountStatus.ERROR)
        autoSignIn += listOf("p1", "p2")
        val log = OneClaimPerPeriod()
        // Both runs fall in the period that began at the last Sunday midnight.
        val manager = manager(scheduledBefore = { base - 3_600_000 }, runLog = log)
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        val first = fetches.size
        assertTrue(first > 0)
        // The app-open catch-up, or the alarm firing again, in the same period.
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(first, fetches.size)
        assertEquals(setOf(base - 3_600_000), log.claimed)
    }

    /** The stored-claim rules of the DataStore log: an unfinished claim goes to the next caller. */
    private class ClaimsWithEnds : SyncRunLog {
        val claimed = mutableSetOf<Long>()
        val finished = mutableSetOf<Long>()
        var asks = 0
        override suspend fun claimPeriod(periodStart: Long, now: Long, coveredWithoutClaim: suspend () -> Boolean): Boolean {
            asks++
            return periodStart !in finished && claimed.add(periodStart).let { true }
        }
        override suspend fun finishPeriod(periodStart: Long) { if (periodStart in claimed) finished += periodStart }
        override suspend fun isClaimed(periodStart: Long, now: Long) = periodStart in finished
    }

    @Test fun twoScheduledRunsStartedTogetherInOneProcessFetchOnce() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        autoSignIn += "p1"
        behavior = { delay(1_000); SyncResult.Success(5_000) }
        val log = ClaimsWithEnds()
        val manager = manager(scheduledBefore = { base - 3_600_000 }, runLog = log)
        // The alarm and an app-open catch-up in the same moment; the log alone would let both run.
        val alarm = manager.refreshAll(RefreshReason.SCHEDULED)
        runCurrent()
        assertFalse(manager.scheduledRunDue())
        val open = manager.refreshAll(RefreshReason.SCHEDULED)
        alarm.join()
        open.join()
        // The second run asked nothing of the log: the live run in this process holds the period.
        assertEquals(1, log.asks)
        assertEquals(listOf("p1"), fetches)
        assertEquals(setOf(base - 3_600_000), log.finished)
        assertFalse(manager.scheduledRunDue())
    }

    @Test fun aPeriodWhoseProcessEndedMidRunIsDueAgainAndRunsOnce() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        autoSignIn += "p1"
        val log = ClaimsWithEnds()
        val period = base - 3_600_000
        // A process claimed the period and Android ended it before the run recorded its end.
        assertTrue(log.claimPeriod(period, base))
        val manager = manager(scheduledBefore = { period }, runLog = log)
        assertTrue(manager.scheduledRunDue())
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
        // Every later open in the period contacts no issuer.
        assertFalse(manager.scheduledRunDue())
        manager.refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1"), fetches)
    }

    @Test fun aStoppedScheduledRunStillFinishesItsPeriod() = runTest {
        connected("p1", status = AccountStatus.ERROR)
        autoSignIn += "p1"
        behavior = { delay(10_000); SyncResult.Success(5_000) }
        val log = ClaimsWithEnds()
        val manager = manager(scheduledBefore = { base - 3_600_000 }, runLog = log)
        val run = manager.refreshAll(RefreshReason.SCHEDULED)
        advanceTimeBy(1_000)
        // The run ends while the process lives (here cancelled): only a process Android ends leaves a claim open.
        run.cancel()
        run.join()
        assertEquals(setOf(base - 3_600_000), log.finished)
        assertFalse(manager.scheduledRunDue())
    }

    /** Answers the n-th session read of p1 with the n-th result; the last one repeats. */
    private fun reads(vararg results: SyncResult) {
        var next = 0
        readBehavior = { results[minOf(next++, results.lastIndex)] }
    }

    private val timeout = SyncResult.Failure(FailureReason.Timeout)

    @Test fun aReadThatTimesOutIsReadOnceMoreInTheSameRun() = runTest {
        connected("p1"); autoSignIn += "p1"
        reads(timeout, SyncResult.Success(5_000))
        manager().refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(listOf("p1", "p1"), fetches)
        assertEquals(5_000L, account("p1").balance)
        assertEquals(1, accounts.syncWrites.size)
    }

    @Test fun aRetryThatLandsSignedOutKeepsTheTimeoutWhenASavedSignInCanFixIt() = runTest {
        connected("p1"); autoSignIn += "p1"
        reads(timeout, SyncResult.NeedsReconnect)
        val manager = manager()
        manager.refreshAll(RefreshReason.MANUAL).join()
        assertEquals(FailureReason.Timeout, account("p1").lastError)
        assertTrue("no password in the refresh that timed out", signIns.isEmpty())

        // The next refresh signs in straight away: the session is known to have ended.
        manager.refresh("p1", RefreshReason.MANUAL).join()
        assertEquals(listOf("p1"), signIns)
    }

    @Test fun theUsersRetryThatTimesOutAndThenLandsSignedOutSaysSo() = runTest {
        connected("p1"); autoSignIn += "p1"
        reads(timeout, SyncResult.NeedsReconnect)
        manager().readAgain("p1").join()
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
        assertTrue(signIns.isEmpty())
    }

    @Test fun aRetryThatLandsSignedOutWithoutASavedSignInSaysSo() = runTest {
        connected("p1")
        reads(timeout, SyncResult.NeedsReconnect)
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(AccountStatus.NEEDS_RECONNECT, account("p1").status)
        assertTrue(signIns.isEmpty())
    }

    @Test fun aTimeoutDuringASignInIsNotRetried() = runTest {
        connected("p1", status = AccountStatus.NEEDS_RECONNECT); autoSignIn += "p1"
        reads(SyncResult.NeedsReconnect)
        // The sign-in never answers: its own deadline ends it, whether it was typing or waiting for a code.
        behavior = { delay(SyncManager.AUTO_SIGN_IN_TIMEOUT_MS * 2); SyncResult.Success(5_000) }
        manager().refreshAll(RefreshReason.MANUAL).join()
        assertEquals(listOf("p1", "p1"), fetches)
        assertEquals(listOf("p1"), signIns)
        assertEquals(FailureReason.Timeout, account("p1").lastError)
    }

    @Test fun aCancelDuringTheRetryWins() = runTest {
        connected("p1")
        var read = 0
        readBehavior = { if (read++ == 0) timeout else { delay(10_000); SyncResult.Success(5_000) } }
        val manager = manager()
        val refresh = manager.refreshAll(RefreshReason.MANUAL)
        advanceTimeBy(1_000)
        assertEquals(2, fetches.size)
        manager.cancel("p1")
        refresh.join()
        assertTrue(accounts.syncWrites.isEmpty())
        assertEquals(0, running)
    }

    @Test fun onlyProgramsWhoseRefreshFinishedAreReportedAsFinished() = runTest {
        connected("p1"); connected("p2")
        behavior = { id -> if (id == "p2") delay(20_000); SyncResult.Success(5_000) }
        var started = emptyList<String>()
        var finished = emptyList<String>()
        val manager = manager()
        val refresh = manager.refreshAll(RefreshReason.SCHEDULED, finished = { finished = it }) { started = it }
        advanceTimeBy(1_000)
        manager.cancel("p2")
        refresh.join()
        assertEquals(listOf("p1", "p2"), started)
        assertEquals(listOf("p1"), finished)
    }

    private fun TestScope.heldStore() = DataStoreHeldBalances(
        androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope = backgroundScope) {
            java.io.File.createTempFile("held", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
        })

    @Test fun aLargeDropIsAppliedByALaterRunEvenAfterTheAppRestarted() = runTest {
        connected("p1", balance = 100_000)
        behavior = { SyncResult.Success(120) }
        val held = heldStore()
        manager(held = held).refreshAll(RefreshReason.KEEP_ALIVE).join()
        assertEquals("a quiet keep-alive read is held too", 100_000L, account("p1").balance)
        advanceTimeBy(HeldBalance.MIN_CONFIRM_MS / 2)
        manager(held = held).refreshAll(RefreshReason.MANUAL).join()
        assertEquals(FailureReason.Implausible, account("p1").lastError)
        advanceTimeBy(HeldBalance.MIN_CONFIRM_MS / 2)
        // A new manager stands for a restarted app: the held read is on the phone.
        manager(held = held).refreshAll(RefreshReason.SCHEDULED).join()
        assertEquals(120L, account("p1").balance)
        assertEquals(AccountStatus.CONNECTED, account("p1").status)
        assertEquals(setOf("p1"), held.appliedAt.first().keys)
    }

    @Test fun aPlausibleReadOrAnAttendedSignInEndsTheHold() = runTest {
        for (end in listOf<suspend (SyncManager) -> Unit>(
            { behavior = { SyncResult.Success(99_000) }; it.refreshAll(RefreshReason.MANUAL).join() },
            { it.applyInteractive("p1", SyncResult.Success(99_000)) },
        )) {
            accounts.accounts.value = emptyList()
            connected("p1", balance = 100_000)
            val manager = manager(held = heldStore())
            behavior = { SyncResult.Success(120) }
            manager.refreshAll(RefreshReason.MANUAL).join()
            advanceTimeBy(HeldBalance.MIN_CONFIRM_MS)
            end(manager)
            advanceTimeBy(HeldBalance.MIN_CONFIRM_MS)
            behavior = { SyncResult.Success(120) }
            manager.refreshAll(RefreshReason.MANUAL).join()
            assertEquals(99_000L, account("p1").balance)
        }
    }

    @Test fun aSavedSignInThePhoneCannotOpenShowsOnTheTileAndIsTriedAgainAfterItsWait() {
        val unavailable = SyncResult.Failure(FailureReason.VaultUnavailable)
        assertFalse(SyncManager.isQuietMiss(RefreshReason.KEEP_ALIVE, unavailable))
        assertFalse(FailureReason.VaultUnavailable.isSignInStop)
        assertEquals(FailureReason.VaultUnavailable, FailureReason.fromCode(FailureReason.VaultUnavailable.code))
    }
}
