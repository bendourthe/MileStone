package com.bendourthe.milestone.ui

import android.content.Intent
import android.app.KeyguardManager
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.bendourthe.milestone.ui.theme.AuroraBackground
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.MileStoneApplication
import com.bendourthe.milestone.sync.ForegroundSyncObserver
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshReason
import com.bendourthe.milestone.sync.RefreshTarget
import com.bendourthe.milestone.sync.background.ManualPageRefreshService
import com.bendourthe.milestone.ui.components.UnfinishedRefreshChoice
import com.bendourthe.milestone.sync.background.CardLinks
import com.bendourthe.milestone.sync.background.Notifications
import com.bendourthe.milestone.sync.webview.ActivityWebViewHost
import com.bendourthe.milestone.sync.webview.AutoSignInSupport
import com.bendourthe.milestone.sync.webview.LoginBridge
import com.bendourthe.milestone.ui.auth.SignInViewModel
import com.bendourthe.milestone.ui.benefits.ConnectionsViewModel
import com.bendourthe.milestone.ui.catalog.CatalogViewModel
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import com.bendourthe.milestone.ui.settings.SettingsViewModel
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private lateinit var factory: ViewModelProvider.Factory
    private val cardLinks: CardLinkViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MileStoneApplication).container
        if (savedInstanceState == null) lifecycleScope.launch { container.sessionProfiles.deleteLeftoverProfiles(container.connectionSessions::additionalProfiles) }

        lifecycle.addObserver(
            ForegroundSyncObserver(
                host = ActivityWebViewHost(this),
                setHost = { container.webViewHost = it },
                returns = container.returns,
                refreshAll = { fresh -> container.scope.launch { container.refreshOnOpen(summarize = fresh) } },
                cancelHeadless = { container.syncManager.cancelHeadless() },
                deviceUnlocked = { getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false },
            ),
        )

        factory = viewModelFactory {
            initializer {
                DashboardViewModel(
                    container.catalog,
                    container.observeDashboard,
                    container.settings,
                    container.accounts,
                    container.syncManager.state,
                    signOut = { container.signOut(it) },
                    signOutAll = { container.signOutAll(it) },
                    requestRefreshAll = {
                        container.scope.launch {
                            container.vault.statuses.value.filterValues { it.blocked }.keys.forEach { container.vault.unblock(it) }
                            container.syncManager.refreshAll(RefreshReason.MANUAL)
                        }
                    },
                    refreshingPages = container.syncManager.refreshingPages,
                    refreshProgress = container.syncManager.refreshProgress,
                    offersRefreshResult = container.syncManager.offersRefreshResult,
                    dismissOffersRefreshResult = container.syncManager::dismissOffersRefreshResult,
                    requestStopPage = container.syncManager::cancelPage,
                    requestScopedPageRefresh = { page, target -> requestPage(page, target) },
                    requestPageRefresh = { page -> requestPage(page, RefreshTarget()) },
                    openRefreshes = container.openRefreshes,
                    // Tapping Refresh is the user asking to try again, so it also lifts a stopped saved sign-in.
                    requestRefresh = { programId ->
                        container.scope.launch {
                            container.vault.unblock(programId)
                            // A tile's Refresh updates that program's balance only (ADR-0013 page scope).
                            container.syncManager.refresh(programId, RefreshReason.MANUAL, com.bendourthe.milestone.sync.RefreshScopes.BALANCE)
                        }
                    },
                    savedSignIns = container.vault.statuses.map { statuses -> statuses.filterValues { it.saved }.keys },
                    textReadingOn = container.vault.statuses.map { statuses -> statuses.filterValues { it.saved && it.readTexts }.keys },
                    lostSignIns = container.vault.statuses.map { statuses -> statuses.filterValues { it.lost }.keys },
                    appliedDrops = container.heldBalances.appliedAt,
                    requestReadAgain = { programId -> container.syncManager.readAgain(programId) },
                    recordPresence = { programId -> container.approvalPresence.recordTap(programId) },
                )
            }
            initializer { CatalogViewModel(container.catalog, container.accounts) }
            initializer { SettingsViewModel(container.settings) }
            initializer {
                SignInViewModel(
                    container.catalog,
                    applyInteractive = { id, result -> container.syncManager.applyInteractive(id, result) },
                    applyCaptured = { id, result -> container.syncManager.applyInteractive(id, result, readBenefits = false) },
                    signOutProgram = { container.signOut(it) },
                    sharedSession = !container.profiles.supportsProfiles,
                    autoSignInStatuses = container.vault.statuses,
                    saveSignIn = { id, credentials, readTexts -> container.vault.save(id, credentials, readTexts) },
                    updateTextReading = { id, enabled -> container.vault.setReadTexts(id, enabled) },
                    allowAutoSignIn = { container.vault.unblock(it) },
                    connectHidden = { container.syncManager.connect(it) },
                    showSite = BuildConfig.BUILD_TYPE == "capture",
                    connectionSignedIn = { connectionId ->
                        container.sessions.markConnected(connectionId, System.currentTimeMillis())
                        container.connections.connection(connectionId)?.let { container.syncManager.refresh(it.programId, RefreshReason.MANUAL) }
                    },
                )
            }
            initializer { ConnectionsViewModel(container.connections, container.connectionSessions, container.sessions) }
        }

        val coldStart = savedInstanceState == null
        setContent {
            MileStoneTheme {
                var opening by rememberSaveable { mutableStateOf(coldStart) }
                LaunchedEffect(Unit) {
                    delay(OPENING_MS)
                    opening = false
                }
                val signInViewModel = viewModel<SignInViewModel>(factory = factory)
                AuroraBackground(Modifier.fillMaxSize()) {
                    MileStoneApp(
                        dashboardViewModel = viewModel<DashboardViewModel>(factory = factory),
                        catalogViewModel = viewModel<CatalogViewModel>(factory = factory),
                        settingsViewModel = viewModel<SettingsViewModel>(factory = factory),
                        catalog = container.catalog,
                        versionName = BuildConfig.VERSION_NAME,
                        signIn = signInViewModel,
                        pageNotices = container.pageNotices,
                        unfinishedRefreshes = container.offeredRefreshes,
                        onUnfinishedRefresh = { record, choice ->
                            container.scope.launch {
                                container.answerUnfinishedRefresh(record.page, forget = choice == UnfinishedRefreshChoice.NOT_NOW)
                                when (choice) {
                                    UnfinishedRefreshChoice.CONTINUE -> requestPage(record.page, record.target, only = record.remaining)
                                    UnfinishedRefreshChoice.START_OVER -> requestPage(record.page, record.target)
                                    UnfinishedRefreshChoice.NOT_NOW -> Unit
                                }
                            }
                        },
                        createBridge = { context, program ->
                            // An additional sign-in uses its own profile and never the program's saved password.
                            val connection = signInViewModel.activeConnection.value
                            LoginBridge(
                                WebView(context), program, container.profiles,
                                autoSignIn = if (connection == null) {
                                    container.autoSignIn(program).let { support ->
                                        if (BuildConfig.BUILD_TYPE == "capture") support else support.forManualSignIn()
                                    }
                                } else AutoSignInSupport.NONE,
                                sessionKey = connection ?: program.programId,
                                onChaseOffersPage = if (program.programId == "chase" && BuildConfig.BUILD_TYPE != "capture") {
                                    { account, observation -> container.recordChaseOffersSource(connection ?: program.programId, account, observation) }
                                } else null,
                            )
                        },
                        connections = viewModel<ConnectionsViewModel>(factory = factory),
                        pendingCard = cardLinks.pending,
                        onCardOpened = cardLinks::opened,
                    )
                }
                AnimatedVisibility(opening, enter = EnterTransition.None, exit = fadeOut(tween(450))) { OpeningScreen() }
            }
        }
        openRequestedSignIn(intent)
        // Only a fresh start reads the intent: a recreated activity still holds the one it already answered.
        if (coldStart) openRequestedCard(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openRequestedSignIn(intent)
        openRequestedCard(intent)
    }

    /** A benefit reminder opens its card's page, when that card is still stored (see [CardLinks]). */
    private fun openRequestedCard(intent: Intent?) {
        val container = (application as MileStoneApplication).container
        // Reopened from Recents, Android sends the last intent again; that reminder was already answered.
        if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val card = CardLinks.cardOf(this, intent) { container.catalog.program(it) != null } ?: return
        lifecycleScope.launch {
            if (container.cards.observeCards(card.programId).first().any { it.key == card }) cardLinks.open(card)
        }
    }

    /**
     * A "needs you" notification opens that program's sign-in. This activity is exported as the launcher, so any app can
     * send this intent: it is honored only with the notification's action, and it never lifts a paused sign-in.
     */
    /**
     * Runs a confirmed page refresh in the page refresh service, so leaving MileStone does not stop it (ADR-0013, D2).
     * When Android does not allow the service, it runs here and stops if MileStone is left.
     */
    private fun requestPage(page: RefreshPage, target: RefreshTarget, only: Collection<String>? = null) {
        val container = (application as MileStoneApplication).container
        if (ManualPageRefreshService.start(this, page, target, only)) return
        container.scope.launch {
            val sync = container.syncManager
            val skip = container.preparePageRefresh(page, target)
            Notifications.trackPageRefresh(applicationContext, page, sync.refreshProgress, { sync.cancelPage(page) }) {
                sync.refreshPage(page, target, skip, only?.toSet()).join()
            }
        }
    }

    private fun openRequestedSignIn(intent: Intent?) {
        if (intent?.action != Notifications.ACTION_SIGN_IN) return
        // Another app's unreadable extra throws below Android 13; such an intent is ignored.
        val programId = runCatching { intent.getStringExtra(EXTRA_PROGRAM_ID)?.also { intent.removeExtra(EXTRA_PROGRAM_ID) } }
            .getOrNull() ?: return
        ViewModelProvider(this, factory)[SignInViewModel::class.java].connect(programId, liftPause = false)
    }

    companion object {
        const val EXTRA_PROGRAM_ID = "com.bendourthe.milestone.extra.PROGRAM_ID"
        /** Room for the mark to build (1.4 s) and the name to finish typing (about 1.6 s) and stay readable before the fade. */
        private const val OPENING_MS = 2_000L
    }
}
