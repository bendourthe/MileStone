package com.bendourthe.milestone

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.domain.ConnectionRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.data.session.TinkSessionStore
import com.bendourthe.milestone.data.settings.DataStoreBenefitsDisplaySettings
import com.bendourthe.milestone.domain.BenefitsDisplaySettings
import com.bendourthe.milestone.data.settings.DataStoreSettingsRepository
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.CardRepository
import com.bendourthe.milestone.domain.ReminderSettings
import com.bendourthe.milestone.sync.background.AndroidReminderNotifier
import com.bendourthe.milestone.sync.background.BenefitReminderScheduler
import com.bendourthe.milestone.sync.background.BenefitReminders
import com.bendourthe.milestone.sync.background.PreferencesReminderSettings
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.SignInStopReason
import com.bendourthe.milestone.sync.SignInContext
import com.bendourthe.milestone.sync.mfa.VerificationMethod
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.SettingsRepository
import com.bendourthe.milestone.domain.usecase.ObserveDashboard
import com.bendourthe.milestone.sync.SyncManager
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.webview.HeadlessWebViewBalanceSource
import com.bendourthe.milestone.sync.webview.HeadlessWebViewBenefitsSource
import com.bendourthe.milestone.sync.webview.ConnectionSessions
import com.bendourthe.milestone.sync.webview.ChaseBenefitsSource
import com.bendourthe.milestone.sync.AdapterBenefitsSource
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.sync.webview.SessionProfiles
import com.bendourthe.milestone.sync.webview.WebViewProfileBackend
import com.bendourthe.milestone.data.credentials.FileCredentialVault
import com.bendourthe.milestone.data.credentials.KeystoreSecretBox
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.MerchantOffer
import com.bendourthe.milestone.domain.OfferActionTarget
import com.bendourthe.milestone.domain.OfferEnrollment
import com.bendourthe.milestone.domain.OfferPresence
import com.bendourthe.milestone.domain.OfferRead
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.sync.RefreshReason
import com.bendourthe.milestone.sync.ReturnTracker
import com.bendourthe.milestone.sync.extract.SignInStop
import com.bendourthe.milestone.sync.background.Notifications
import com.bendourthe.milestone.sync.background.ScheduledRefreshScheduler
import com.bendourthe.milestone.sync.mfa.OneTimeCodeInbox
import com.bendourthe.milestone.sync.webview.AutoSignInSupport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.io.File

private val Context.settingsStore by preferencesDataStore(DataStoreSettingsRepository.STORE_NAME)
private val Context.syncRunLogStore by preferencesDataStore(com.bendourthe.milestone.sync.DataStoreSyncRunLog.STORE_NAME)
private val Context.heldBalanceStore by preferencesDataStore(com.bendourthe.milestone.sync.DataStoreHeldBalances.STORE_NAME,
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() })
private val Context.pendingRefreshStore by preferencesDataStore(com.bendourthe.milestone.sync.PendingPageRefreshStore.STORE_NAME)

/** Builds the app's data and sync objects once; created in [MileStoneApplication.onCreate]. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: MileStoneDatabase by lazy { MileStoneDatabase.create(appContext) }
    val catalog: CatalogRepository by lazy { StaticCatalogRepository() }

    /** The bundled card library (ADR-0011): public products and earning rules, read once from the app's assets. */
    val cardLibrary: com.bendourthe.milestone.data.catalog.CardLibraryStore by lazy {
        com.bendourthe.milestone.data.catalog.CardLibraryStore.bundled {
            appContext.assets.open(com.bendourthe.milestone.data.catalog.CardLibraryLoader.ASSET).bufferedReader().use { it.readText() }
        }
    }

    /** Manually tracked cards and per-card assumptions (ADR-0011); never a connection or a balance. */
    val manualWallet: com.bendourthe.milestone.domain.ManualWalletRepository by lazy {
        com.bendourthe.milestone.data.db.RoomManualWalletRepository(database)
    }
    val accounts: AccountRepository by lazy { RoomAccountRepository(database) }
    private val cardStore by lazy { RoomCardRepository(database) }
    val cards: CardRepository get() = cardStore
    val connections: ConnectionRepository get() = cardStore
    val offerCardLinks: com.bendourthe.milestone.domain.OfferCardLinkRepository by lazy {
        com.bendourthe.milestone.data.db.RoomOfferCardLinkRepository(database)
    }
    /** Records an observed account only. It cannot resolve a card, admit a source, or add an offer. */
    suspend fun recordChaseOffersSource(connectionId: String,
        account: com.bendourthe.milestone.sync.extract.ChaseOfferAccount,
        context: com.bendourthe.milestone.sync.extract.ChaseOfferObservation) {
        if (connections.connections("chase").none { it.connectionId == connectionId }) return
        val now = System.currentTimeMillis().coerceAtLeast(1)
        val key = com.bendourthe.milestone.domain.OfferSourceKey(connectionId,
            com.bendourthe.milestone.domain.OfferSourceKind.CHASE_ACCOUNT, account.bindingHash(bindingHasher))
        offerCardLinks.recordSource(com.bendourthe.milestone.domain.PendingOfferCard(key, now, now, context.label))
    }
    val offers: com.bendourthe.milestone.domain.OfferStore by lazy {
        com.bendourthe.milestone.data.db.RoomOffersRepository(database)
    }
    val offerActions: com.bendourthe.milestone.domain.OfferActionLedger by lazy {
        com.bendourthe.milestone.data.db.RoomOfferActionLedger(database)
    }
    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(appContext.settingsStore) }
    val benefitsDisplaySettings: BenefitsDisplaySettings by lazy { DataStoreBenefitsDisplaySettings(appContext.settingsStore) }
    val observeDashboard: ObserveDashboard by lazy { ObserveDashboard(accounts, catalog) }
    val reminderSettings: ReminderSettings by lazy { PreferencesReminderSettings(appContext) }
    val benefitReminders: BenefitReminders by lazy { BenefitReminders(cards, reminderSettings, AndroidReminderNotifier(appContext)) }

    val profiles = WebViewProfileBackend()

    val sessions: SessionStore by lazy {
        val file = File(appContext.filesDir, TinkSessionStore.FILE_NAME)
        val aead = TinkSessionStore.keystoreAead(appContext, file) { scope.launch { reconnectConnected() } }
        TinkSessionStore(file, aead, scope) { reconnectConnected() }
    }

    val sessionProfiles: SessionProfiles by lazy { SessionProfiles(profiles, sessions, accounts) }
    val connectionSessions: ConnectionSessions by lazy { ConnectionSessions(profiles, sessions, vault, connections) }
    private val bindingHasher: BindingHasher by lazy { BindingHasher.fromFile(File(appContext.noBackupFilesDir, BindingHasher.FILE_NAME)) }

    val vault: FileCredentialVault by lazy { FileCredentialVault(File(appContext.noBackupFilesDir, FileCredentialVault.DIRECTORY), KeystoreSecretBox()) }
    private val vaultLoad = scope.async(start = CoroutineStart.LAZY) { vault.load() }

    /** Waits until saved sign-in statuses are read, so a refresh knows which programs can sign themselves in. */
    suspend fun vaultReady() {
        vaultLoad.await()
        vault.reloadUnavailable()
    }

    /** Large drops waiting for a second read, and when a confirmed one was applied (ADR-0014). */
    val heldBalances by lazy { com.bendourthe.milestone.sync.DataStoreHeldBalances(appContext.heldBalanceStore) }

    val codeInbox = OneTimeCodeInbox()

    /** The programs a MileStone refresh is signing in to right now (in memory only). */
    val signInActivity = com.bendourthe.milestone.sync.mfa.SignInActivity()

    /**
     * Owner rule 2026-12-21: a code text is announced as MileStone's only while a MileStone refresh is signing in to
     * that program. Outside its own sign-ins MileStone does nothing with texts here; the text is matched in memory and
     * dropped.
     */
    suspend fun reportCodeText(body: String) {
        val active = signInActivity.signingIn()
        if (active.isEmpty()) return
        val programs = active.mapNotNull { catalog.program(it) }.filter { it.textKeywords.isNotEmpty() }
            .map { com.bendourthe.milestone.sync.mfa.TextCodeProgram(it.programId, it.displayName, it.textKeywords) }
        com.bendourthe.milestone.sync.mfa.mileStoneCodeText(body, programs).forEach { program ->
            DiagnosticLog.i("MileStoneSignIn", "${program.id} code text during a MileStone sign-in; notice shown")
            com.bendourthe.milestone.sync.background.Notifications.textCodeFromMileStone(appContext, program)
        }
    }

    /** Set by the visible activity in `onStart` and cleared in `onStop`. */
    @Volatile
    var webViewHost: WebViewHost? = null

    /** Set only while the background refresh service runs. */
    @Volatile
    var backgroundHost: WebViewHost? = null

    /** Owns only the specific Offers refresh confirmed by the user. */
    @Volatile
    internal var manualOffersHost: WebViewHost? = null

    /** Set only while the scheduled refresh runs in the background, the one background run that may sign in. */
    @Volatile
    var scheduledRun = false

    /** When the current keep-alive service run started, on the monotonic clock; null when none runs (ADR-0012). */
    @Volatile
    var keepAliveRunStartedAt: Long? = null

    /**
     * A saved password is used when a fetch's [context] carries permission (SyncManager decides which runs may sign in,
     * ADR-0012), or, for a visible sign-in without a context, while MileStone is on screen or at the scheduled refresh.
     */
    fun autoSignIn(program: Program, context: SignInContext? = null): AutoSignInSupport =
        if (context == null && webViewHost == null && !scheduledRun) {
            AutoSignInSupport.NONE
        } else {
            AutoSignInSupport.forProgram(program, vault, codeInbox).let { base ->
                if (base === AutoSignInSupport.NONE) base
                // Every approval wait counts as one push toward the program's limits (ADR-0012, D5).
                else AutoSignInSupport(base.plan, base.credentials, base.awaitCode) { approvalPresence.recordPush(program.programId) }
            }.reporting { step -> syncManager.markStep(program.programId, step) }
        }

    /** Who tapped "Approve sign-in" for which program, and the app-approval push limits (ADR-0012). */
    val approvalPresence: com.bendourthe.milestone.sync.ApprovalPresence by lazy {
        com.bendourthe.milestone.sync.ApprovalPresence(
            elapsed = android.os.SystemClock::elapsedRealtime,
            epochDay = { java.time.LocalDate.now().toEpochDay() },
            onPush = { id, day, count, elapsedMs -> scope.launch { accounts.recordApprovalPush(id, day, count, elapsedMs) } },
        )
    }

    private fun canSignInAutomatically(programId: String): Boolean =
        vault.statuses.value[programId]?.let { it.saved && !it.blocked } == true

    /**
     * A refused password or a robot check stops automatic sign-in at once, so a changed password cannot lock the
     * account and a challenge is never met with another attempt. A sign-in that stopped unfinished a third time in a
     * row stops too; only unfinished stops count toward that (ADR-0012). The account record decides in one
     * transaction; the vault's stopped flag is the gate at the secret.
     */
    private suspend fun onSignInStopped(programId: String, why: SignInStop) {
        val reason = when (why) {
            SignInStop.REFUSED -> SignInStopReason.REFUSED
            SignInStop.CHALLENGE -> SignInStopReason.CHALLENGE
            SignInStop.UNFINISHED, SignInStop.NOT_FILLED, SignInStop.UNKNOWN_STEP -> SignInStopReason.UNFINISHED
            SignInStop.CODE_REJECTED -> SignInStopReason.CODE_REJECTED
            SignInStop.NO_CODE, SignInStop.VERIFICATION_REQUIRED, SignInStop.APPROVAL_NEEDED -> SignInStopReason.OTHER
        }
        if (accounts.recordSignInStop(programId, reason)) vault.block(programId)
    }

    val returns = ReturnTracker()

    private val openRefreshDone = Channel<Set<String>>(Channel.CONFLATED)

    /**
     * The programs an app-open catch-up refreshed, once it has finished. Nothing is sent when it refreshed nothing, so
     * an older error on a tile is never announced as news (ADR-0013).
     */
    val openRefreshes: Flow<Set<String>> = openRefreshDone.receiveAsFlow()

    /** Set while a catch-up started from an open should end with the open summary. */
    @Volatile
    internal var summarizeCatchUp = false

    internal suspend fun announceCatchUp(refreshed: List<String>) {
        if (summarizeCatchUp && refreshed.isNotEmpty()) openRefreshDone.send(refreshed.toSet())
        summarizeCatchUp = false
    }

    /** Page refreshes the process ended during, offered as Continue / Start over / Not now (ADR-0013, D2). */
    val pendingRefreshes: com.bendourthe.milestone.sync.PendingPageRefreshStore by lazy {
        com.bendourthe.milestone.sync.PendingPageRefreshStore(appContext.pendingRefreshStore)
    }

    /**
     * Unfinished page refreshes from before this process started, offered once as Continue / Start over / Not now. A
     * record the running service writes belongs to a live refresh and is never offered in the same process.
     */
    val offeredRefreshes = kotlinx.coroutines.flow.MutableStateFlow<Map<com.bendourthe.milestone.sync.RefreshPage,
        com.bendourthe.milestone.sync.PendingPageRefresh>>(emptyMap())
    private val unfinishedChecked = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Owner request 2026-12-20: remove every current Chase and Amex offer once, so the next Offers refresh adds them
     * again with Offer details and Terms and conditions split correctly. Local only; addition history stays.
     */
    private val OFFER_TEXT_RESET = "offer_text_split_2026_12_20"

    private suspend fun clearOfferTextOnce() {
        val prefs = appContext.getSharedPreferences("offer_store_resets", Context.MODE_PRIVATE)
        if (prefs.getBoolean(OFFER_TEXT_RESET, false)) return
        (offers as? com.bendourthe.milestone.data.db.RoomOffersRepository)?.clearCurrentOffers(setOf("chase", "amex"))
        prefs.edit().putBoolean(OFFER_TEXT_RESET, true).apply()
        DiagnosticLog.i("MileStoneOffers", "Current Chase and Amex offers cleared for a fresh read")
    }

    /** Reads the records left by a process that ended mid-refresh; contacts no issuer. Runs once per process. */
    private suspend fun checkUnfinishedRefreshes() {
        if (!unfinishedChecked.compareAndSet(false, true)) return
        val programs = accounts.observeAccounts().first().map { it.programId }.toSet()
        val refreshing = syncManager.refreshingPages.value
        val offered = pendingRefreshes.pending.first().mapNotNull { (page, record) ->
            val kept = record.resolve(programs, page in refreshing)
            if (kept == null) pendingRefreshes.clear(page)
            kept?.let { page to it }
        }.toMap()
        if (offered.isNotEmpty()) DiagnosticLog.i("MileStoneSync", "Unfinished refresh offered: ${offered.keys.joinToString { it.name }}")
        offeredRefreshes.value = offered
    }

    /** Clears an offered unfinished refresh after the user's choice; Not now also forgets its record. */
    internal suspend fun answerUnfinishedRefresh(page: com.bendourthe.milestone.sync.RefreshPage, forget: Boolean) {
        offeredRefreshes.value = offeredRefreshes.value - page
        if (forget) pendingRefreshes.clear(page)
    }

    /** Short notices for the visible page, such as a program a page refresh skipped. */
    val pageNotices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    /**
     * Applies the page's sign-in pause rule before a page refresh (ADR-0013): resumes the pauses the page may lift and
     * returns the programs it skips, after telling the user why.
     */
    internal suspend fun preparePageRefresh(page: com.bendourthe.milestone.sync.RefreshPage,
        target: com.bendourthe.milestone.sync.RefreshTarget): Set<String> {
        vaultReady()
        val current = accounts.observeAccounts().first()
        val pauses = com.bendourthe.milestone.sync.PagePauses.of(page, syncManager.refreshProgramIds(page, target),
            vault.statuses.value.filterValues { it.blocked }.keys, current)
        pauses.lift.forEach { vault.unblock(it) }
        if (pauses.skip.isNotEmpty()) {
            pauses.skip.forEach { DiagnosticLog.i("MileStoneSync", "$it skipped by the ${page.name} refresh: sign-in paused") }
            pageNotices.tryEmit(com.bendourthe.milestone.sync.PagePauses.notice(pauses.skip, current))
        }
        return pauses.skip
    }

    /** One scheduled refresh per schedule period: the alarm or the app-open catch-up, whichever comes first. */
    val syncRunLog: com.bendourthe.milestone.sync.SyncRunLog by lazy {
        com.bendourthe.milestone.sync.DataStoreSyncRunLog(appContext.syncRunLogStore)
    }

    /**
     * Opening MileStone does only local work and contacts no issuer, except one catch-up per schedule period when the
     * scheduled refresh did not run. The catch-up runs in the keep-alive service, so leaving the app does not cancel
     * it (ADR-0013).
     */
    suspend fun refreshOnOpen(summarize: Boolean) {
        clearOfferTextOnce()
        checkUnfinishedRefreshes()
        // Catches up a reminder check the phone missed; records keep it from repeating one already posted.
        benefitReminders.check()
        vaultReady()
        // A flow update's release applies to the next scheduled or manual run.
        com.bendourthe.milestone.sync.SignInFlowRecovery(appContext.getSharedPreferences("sign-in-flow-recovery", Context.MODE_PRIVATE))
            .prepare(accounts.observeAccounts().first(), vault.statuses.value, vault::unblock)
        if (BuildConfig.DEBUG) runCatching {
            vault.statuses.value.forEach { (programId, status) ->
                DiagnosticLog.i("MileStoneSignIn", "$programId saved sign-in status: saved=${status.saved} blocked=${status.blocked} readTexts=${status.readTexts}")
            }
            cards.allCardsWithBenefits().entries.groupBy { it.key.key.programId }.forEach { (programId, entries) ->
                val rows = entries.flatMap { it.value }
                val trackers = rows.count { it.section != com.bendourthe.milestone.domain.BenefitSection.LISTED }
                val numeric = rows.count { it.earnedCents != null || it.remainingCents != null || it.targetCents != null }
                DiagnosticLog.i("MileStoneBenefits", "$programId stored benefit coverage: cards=${entries.size} rows=${rows.size} trackers=$trackers numeric=$numeric listed=${rows.size - trackers}")
            }
        }
        if (!syncManager.scheduledRunDue()) return
        summarizeCatchUp = summarize
        if (!com.bendourthe.milestone.sync.background.KeepAliveService.startCatchUp(appContext)) summarizeCatchUp = false
    }

    val amexOfferChoices = com.bendourthe.milestone.domain.AmexEnrollmentChoices()
    private val amexOffersSource by lazy {
        com.bendourthe.milestone.sync.webview.AmexOffersSource(profiles, connected = {
            sessions.get("amex") != null &&
                connectionSessions.legacy("amex", CardSegment.PERSONAL, System.currentTimeMillis()) != null
        }, links = offerCardLinks, store = offers, keys = { bindingHasher },
            onCardReading = { key, name ->
                syncManager.markCardActivity("amex", com.bendourthe.milestone.sync.RefreshPhase.CHECKING_OFFERS, name, key)
            })
    }
    private val amexEnrollment by lazy {
        com.bendourthe.milestone.sync.webview.AmexOffersEnrollment(amexOffersSource, profiles, offerActions, offers,
            amexOfferChoices, { bindingHasher }, { sessions.get("amex") != null },
            { cards.observeCards("amex").first().map { it.key } })
    }

    val syncManager: SyncManager by lazy {
        SyncManager(
            accounts, sessions, catalog,
            HeadlessWebViewBalanceSource(
                profiles,
                autoSignIn = ::autoSignIn,
                onAutoSignInStopped = ::onSignInStopped,
                preferredMethod = { id -> VerificationMethod.fromName(accounts.observeAccounts().first().firstOrNull { it.programId == id }?.preferredMethod) },
                onMethodSucceeded = { id, method -> accounts.setPreferredMethod(id, method.name) },
                signInActivity = signInActivity,
            ),
            scope,
            host = { webViewHost ?: backgroundHost },
            canSignInAutomatically = ::canSignInAutomatically,
            presence = approvalPresence,
            runLog = syncRunLog,
            // Only a keep-alive service run may sign in from the background, and only in its first 20 minutes.
            backgroundSignIn = com.bendourthe.milestone.sync.background.BackgroundSignInPolicy(
                sessions, accounts, ::canSignInAutomatically,
                runMayStartSignIns = {
                    keepAliveRunStartedAt?.let { android.os.SystemClock.elapsedRealtime() - it <
                        com.bendourthe.milestone.sync.background.BackgroundSignInPolicy.RUN_SIGN_IN_WINDOW_MS } == true
                },
            ),
            onUserJoinedSignIn = { approvalPresence.recordTap(it) },
            signInPaused = { id -> vault.statuses.value[id]?.let { it.saved && it.blocked } == true },
            heldBalances = heldBalances,
            onResult = ::onSyncResult,
            scheduledBefore = { now -> settings.refreshInterval.first().lastAt(now) },
            benefitsSource = AdapterBenefitsSource(
                HeadlessWebViewBenefitsSource(profiles, onCardReading = { key, name ->
                    syncManager.markCardActivity(key.programId, com.bendourthe.milestone.sync.RefreshPhase.UPDATING_BENEFITS, name, key)
                }, onReadProgress = { id, key, name, detail ->
                    syncManager.markCardActivity(id, com.bendourthe.milestone.sync.RefreshPhase.UPDATING_BENEFITS, name, key, detail)
                    syncManager.reportCardOutcome(id, detail)
                }),
                ChaseBenefitsSource(
                    profiles, sessions,
                    connections = { program ->
                        connectionSessions.legacy(program.programId, CardSegment.PERSONAL, System.currentTimeMillis())
                        connections.connections(program.programId)
                    },
                    hasher = { bindingHasher },
                    onReadProgress = { id, name, detail ->
                        syncManager.markCardActivity(id, com.bendourthe.milestone.sync.RefreshPhase.UPDATING_BENEFITS, name, detail = detail)
                        syncManager.reportCardOutcome(id, detail)
                    },
                ),
            ),
            cards = cards,
            cardBindings = { key -> database.cardDao().coverageOfCard(key.programId, key.cardId).mapTo(mutableSetOf()) { it.bindingHash } },
            onCardProductRead = cardStore::updateCardProduct,
            onCardBenefitsStored = benefitsDisplaySettings::recordReadOutcome,
            offersSource = com.bendourthe.milestone.sync.ProgramOffersSource(mapOf(
                "amex" to amexOffersSource,
                "chase" to com.bendourthe.milestone.sync.webview.ChaseOffersSource(
                profiles, sessions, connections = { program ->
                    connectionSessions.legacy(program.programId, CardSegment.PERSONAL, System.currentTimeMillis())
                    connections.connections(program.programId)
                },
                links = offerCardLinks, store = offers, onReadStored = { read ->
                    offerActions.enqueueRead(read)
                    syncManager.markCardActivity(read.card.programId, com.bendourthe.milestone.sync.RefreshPhase.CHECKING_OFFERS,
                        card = read.card, detail = com.bendourthe.milestone.sync.RefreshDetail(
                            com.bendourthe.milestone.sync.RefreshStep.OFFERS_FOUND,
                            read.offers.count { it.enrollment == com.bendourthe.milestone.domain.OfferEnrollment.NOT_ADDED }, read.offers.size))
                },
                cursor = com.bendourthe.milestone.sync.offers.OfferReadContinuation(
                    appContext.getSharedPreferences("offer_read_progress", Context.MODE_PRIVATE)),
                hasher = { bindingHasher },
                onCardReading = { key, name -> syncManager.markCardActivity(key.programId, com.bendourthe.milestone.sync.RefreshPhase.CHECKING_OFFERS, name, key) },
            ))),
            offersAutomation = object : com.bendourthe.milestone.sync.OffersAutomation {
                override fun enabled(program: Program, host: WebViewHost): Boolean =
                    program.programId in setOf("chase", "amex") &&
                        (manualOffersHost?.let { it === host } ?: (webViewHost === host)) &&
                        BuildConfig.BUILD_TYPE !in setOf("capture", "benchmark")
                override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) { runSelected(program, host, budgetMs, null) }
                override suspend fun runCard(program: Program, host: WebViewHost, budgetMs: Long, card: com.bendourthe.milestone.domain.CardKey) {
                    runSelected(program, host, budgetMs, card)
                }
                override suspend fun drain(program: Program, host: WebViewHost, reads: Collection<OfferRead>) =
                    runSelected(program, host, null, null, reads)
                private suspend fun runSelected(program: Program, host: WebViewHost, budgetMs: Long?,
                    card: com.bendourthe.milestone.domain.CardKey?, reads: Collection<OfferRead> = emptyList()): com.bendourthe.milestone.sync.OfferAddPass {
                    if (!enabled(program, host)) return com.bendourthe.milestone.sync.OfferAddPass()
                    if (program.programId == "amex") {
                        if (card != null) return com.bendourthe.milestone.sync.OfferAddPass()
                        suspend fun enroll() = amexEnrollment.run(host, { enabled(program, host) }) { key, current, total ->
                            syncManager.markCardActivity("amex", com.bendourthe.milestone.sync.RefreshPhase.ADDING_OFFERS,
                                card = key, detail = com.bendourthe.milestone.sync.RefreshDetail(
                                    com.bendourthe.milestone.sync.RefreshStep.PROCESSING_OFFER, current, total),
                                serviceOfferProgress = budgetMs == null)
                        }
                        return if (budgetMs == null) enroll() else kotlinx.coroutines.withTimeoutOrNull(budgetMs) { enroll() }
                            ?: com.bendourthe.milestone.sync.OfferAddPass()
                    }
                    val mode = when (BuildConfig.BUILD_TYPE) {
                        "capture" -> com.bendourthe.milestone.sync.extract.OfferExecutionMode.CAPTURE
                        "benchmark" -> com.bendourthe.milestone.sync.extract.OfferExecutionMode.TEST
                        else -> com.bendourthe.milestone.sync.extract.OfferExecutionMode.PRODUCTION
                    }
                    val foreground = { enabled(program, host) }
                    val cardNames = cards.observeCards(program.programId).first().associate { it.key to it.name }
                    val port = com.bendourthe.milestone.sync.webview.ChaseOfferActionPort(host, profiles, sessions,
                        connections = { connections.connections("chase") }, links = offerCardLinks, store = offers,
                        ledger = offerActions, keys = bindingHasher, foreground = foreground, mode = mode)
                    val runner = com.bendourthe.milestone.sync.offers.OfferAutomationRunner(offerActions, port, foreground,
                        onTarget = { key -> syncManager.markCardActivity(key.programId, com.bendourthe.milestone.sync.RefreshPhase.ADDING_OFFERS, label = cardNames[key], card = key) },
                        onProgress = { key, detail -> syncManager.markCardActivity(key.programId,
                            com.bendourthe.milestone.sync.RefreshPhase.ADDING_OFFERS, label = cardNames[key], card = key, detail = detail,
                            serviceOfferProgress = budgetMs == null) })
                    if (budgetMs == null) {
                        // The discovery snapshot is a shortlist, never permission to click. Unknown attempts
                        // reconcile separately, and the action port still validates the live exact-card control.
                        val discoveryTime = System.currentTimeMillis()
                        val today = Math.floorDiv(discoveryTime, 86_400_000L)
                        val listed = reads.associate { read ->
                            val source = Triple(read.source, read.card, read.generation)
                            source to read.offers.filter { offer ->
                                offer.presence == OfferPresence.LISTED && offer.expiryEpochDay?.let { it >= today } != false
                            }.associateBy { it.id to it.sourceVersion }
                        }
                        fun observed(target: OfferActionTarget): MerchantOffer? =
                            listed[Triple(target.source, target.card, target.generation)]?.get(target.key.offerId to target.key.sourceVersion)
                        return runner.drain(program.programId, shouldReconcile = { observed(it) != null },
                            scopeCards = reads.mapTo(mutableSetOf()) { it.card }) { target ->
                            observed(target)?.let { it.sourceFresh && it.enrollment == OfferEnrollment.NOT_ADDED } == true
                        }
                    } else runner.run(maxTargets = 250, budgetMs = budgetMs.coerceIn(1, 120_000), onlyCard = card)
                    return com.bendourthe.milestone.sync.OfferAddPass()
                }
            },
        )
    }

    private fun onSyncResult(programId: String, result: SyncResult, reason: RefreshReason?) {
        when (result) {
            is SyncResult.Success -> {
                Notifications.clearNeedsYou(appContext, programId)
                if (reason == null) scope.launch { vault.unblock(programId); vault.dismissLost(programId) }
            }
            SyncResult.NeedsReconnect -> if (reason == RefreshReason.KEEP_ALIVE && !canSignInAutomatically(programId)) {
                catalog.program(programId)?.let { Notifications.needsYou(appContext, it) }
            }
            else -> Unit
        }
    }

    /** Signing out also forgets the saved sign-in and the program's cards and benefits; the tile stays. */
    suspend fun signOut(programId: String) {
        if (programId == "amex") amexOfferChoices.clear()
        syncManager.stop(programId)
        sessionProfiles.signOut(programId)
        vault.delete(programId)
        heldBalances.forget(programId)
        accounts.clearSignInState(programId)
        // With other sign-ins of this program, only the cards the legacy sign-in alone reached are removed.
        if (!connectionSessions.afterLegacySignOut(programId)) syncManager.clearCards(programId)
    }

    /** Removing a program signs out every one of its sign-ins, the additional ones included. */
    suspend fun signOutAll(programId: String) {
        syncManager.stop(programId)
        connectionSessions.signOutAllAdditional(programId)
        signOut(programId)
    }

    init {
        vaultLoad.start()
        // Benefit reminders: their channel and the daily check (refreshOnOpen catches up a day the phone missed).
        AndroidReminderNotifier.createChannel(appContext)
        BenefitReminderScheduler.schedule(appContext)
        // App-approval push limits survive a restart (ADR-0012). A failed read starts with no counts
        // instead of crashing; a push still needs the user's tap.
        scope.launch {
            try {
                accounts.observeAccounts().first().forEach {
                    approvalPresence.restore(it.programId, it.approvalPushesDay, it.approvalPushesCount, it.lastApprovalPushElapsedMs)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w("MileStoneSignIn", "Approval push counts not restored: ${e.javaClass.simpleName}")
            }
        }
        // Also runs at every process start, which includes the one after a restart clears the alarm.
        scope.launch { settings.refreshInterval.collect { ScheduledRefreshScheduler.schedule(appContext, it) } }
    }

    /** A lost session store means every connected program must sign in again. */
    private suspend fun reconnectConnected() {
        accounts.observeAccounts().first()
            .filter { it.status == AccountStatus.CONNECTED }
            .forEach { accounts.markNeedsReconnect(it.programId) }
    }
}
