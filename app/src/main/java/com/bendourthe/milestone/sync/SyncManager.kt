package com.bendourthe.milestone.sync

import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.BuildConfig
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitPeriods
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.sync.extract.BenefitsReadBudget
import com.bendourthe.milestone.sync.extract.BenefitsReader
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.CardRepository
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.assignBenefitKeys
import com.bendourthe.milestone.domain.InventoryOutcome
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.OfferEnrollment
import com.bendourthe.milestone.domain.OfferReadStatus
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.SyncResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** The only component that writes scraped balances, for both interactive logins and headless refreshes. */
class SyncManager(
    private val accounts: AccountRepository,
    private val sessions: SessionStore,
    private val catalog: CatalogRepository,
    private val source: BalanceSource,
    private val scope: CoroutineScope,
    private val host: () -> WebViewHost?,
    private val clock: () -> Long = System::currentTimeMillis,
    /** True when a saved, unblocked sign-in lets a disconnected program reconnect without the user. */
    private val canSignInAutomatically: (programId: String) -> Boolean = { false },
    /** Every written result, interactive or headless, with the reason that started it (null when interactive). */
    private val onResult: (programId: String, result: SyncResult, reason: RefreshReason?) -> Unit = { _, _, _ -> },
    /** The latest scheduled refresh time at or before the given time (the user's setting); older balances are due. */
    private val scheduledBefore: suspend (nowMs: Long) -> Long = { it },
    /** Reads cards and benefits after a saved balance, for programs whose catalog entry has a benefits page. */
    private val benefitsSource: BenefitsSource? = null,
    private val cards: CardRepository? = null,
    /** The phone's time zone, which anchors credit period ends to the read date. */
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** Called only after a known card's covered sections were saved successfully. */
    private val onCardBenefitsStored: (suspend (CardKey, Long, Long, Set<BenefitSection>) -> Unit)? = null,
    private val offersSource: OffersSource? = null,
    private val offersAutomation: OffersAutomation? = null,
    private val cardBindings: suspend (CardKey) -> Set<String> = { emptySet() },
    private val onCardProductRead: suspend (CardKey, String, Long) -> Unit = { _, _, _ -> },
    private val elapsed: () -> Long = android.os.SystemClock::elapsedRealtime,
    /** Whether the user is present for a program; lets a sign-in choose app approval (ADR-0012). */
    private val presence: PresenceGate = PresenceGate.NEVER,
    /** Lets one scheduled refresh (alarm or app-open catch-up) run per schedule period (ADR-0013). */
    private val runLog: SyncRunLog = SyncRunLog.UNLIMITED,
    /** Whether the keep-alive may sign a program in again after its read landed signed out; null never does (ADR-0012). */
    private val backgroundSignIn: com.bendourthe.milestone.sync.background.BackgroundSignInPolicy? = null,
    /** A user tap joined a background sign-in that already sent the password; records presence for that program. */
    private val onUserJoinedSignIn: (programId: String) -> Unit = {},
    /** True while a saved sign-in is paused until the user acts (refused password, robot check, repeated stops). */
    private val signInPaused: (programId: String) -> Boolean = { false },
    /** Holds a large drop back until a later run confirms it (ADR-0014). */
    private val heldBalances: HeldBalances = HeldBalances.NONE,
) {
    /** Programs whose running sign-in has read the saved password; a user run then joins it instead of replacing it. */
    private val passwordSent: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Programs whose background sign-in a user tap joined; that sign-in may then choose app approval. */
    private val joinedByUser: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The current background run's result per program, for a connect that joined it; cleared when a run starts. */
    private val backgroundResults = java.util.concurrent.ConcurrentHashMap<String, SyncResult>()

    /** Programs whose background run a user run or an app open joined: its result shows as theirs, never quietly. */
    private val joinedVisibly: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val _state = MutableStateFlow<Map<String, ProgramSyncState>>(emptyMap())
    val state: StateFlow<Map<String, ProgramSyncState>> = _state.asStateFlow()
    private val pageJobs = mutableMapOf<RefreshPage, Job>()
    /** Jobs a service keeps through an activity stop, each with the host of the service that owns it. */
    private val serviceJobs = mutableMapOf<Job, WebViewHost>()
    private val _refreshingPages = MutableStateFlow<Set<RefreshPage>>(emptySet())
    val refreshingPages: StateFlow<Set<RefreshPage>> = _refreshingPages.asStateFlow()
    private val pagePrograms = mutableMapOf<RefreshPage, List<String>>()
    private val cardRefreshLocks = ConcurrentHashMap<String, Mutex>()
    private val _refreshProgress = MutableStateFlow<Map<RefreshPage, RefreshProgress>>(emptyMap())
    val refreshProgress: StateFlow<Map<RefreshPage, RefreshProgress>> = _refreshProgress.asStateFlow()
    private val _offersRefreshResult = MutableStateFlow<OffersRefreshResult?>(null)
    private val manualOfferResults = ConcurrentHashMap<String, OffersRefreshResult>()
    val offersRefreshResult = _offersRefreshResult.asStateFlow()

    fun dismissOffersRefreshResult() { _offersRefreshResult.value = null }

    private val locks = ConcurrentHashMap<String, Mutex>()
    private val inFlight = mutableMapOf<String, Job>()
    private val inFlightReason = mutableMapOf<String, RefreshReason>()
    /** The kinds of work each program's running balance refresh started (ADR-0013 page scope). */
    private val inFlightScope = mutableMapOf<String, RefreshScope>()
    private val connecting = mutableMapOf<String, Job>()

    /** At most one benefits read per program; guarded by the same lock as [inFlight]. */
    private val benefitsJobs = mutableMapOf<String, Job>()
    private val offersJobs = mutableMapOf<String, Job>()
    private val refreshPasses = mutableSetOf<Job>()
    private val programRequests = mutableMapOf<String, MutableSet<Job>>()
    private val offersInterrupted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val lastManualRequest = mutableMapOf<String, Pair<Long, RefreshScope>>()
    /** Session reads, sign-ins and long reads each have their own lane, so none waits for another kind (DF-40). */
    private val lanes = SyncLanes(elapsed)

    private fun signInKind(reason: RefreshReason) =
        if (reason == RefreshReason.MANUAL) SyncLanes.Kind.USER_SIGN_IN else SyncLanes.Kind.SIGN_IN

    /** A queued sign-in shows that it is waiting; it moves back to syncing once its lane is free. */
    private suspend fun <T> signInStep(programId: String, reason: RefreshReason, priority: Int, block: suspend () -> T): T =
        lanes.run(programId, signInKind(reason), label = "sign-in", priority = priority,
            onQueued = { markStep(programId, ProgramSyncState.WaitingToSignIn) }) {
            if (_state.value[programId] == ProgramSyncState.WaitingToSignIn) markStep(programId, ProgramSyncState.Syncing)
            block()
        }

    private fun lock(programId: String) = locks.getOrPut(programId) { Mutex() }

    /** Programs observed signed out; kept in memory only, so a restart reads the existing session first. */
    private val sessionEnded: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Programs whose last run timed out and then found the session ended; no password is typed in that refresh. */
    private val endedAfterTimeout: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /**
     * Programs whose benefits read was cancelled because MileStone left the screen; the next refresh with the app open
     * starts it again even when the balance is not due. Kept in memory only.
     */
    private val benefitsInterrupted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Applies a result from a login the user is watching; returns what was written. */
    suspend fun applyInteractive(programId: String, result: SyncResult, readBenefits: Boolean = true): SyncResult {
        cancel(programId)
        return lock(programId).withLock {
            _state.update { it + (programId to ProgramSyncState.Syncing) }
            try {
                val now = clock()
                // The user watched this read, so it replaces any held one; cleared first, so no hold outlives the new balance.
                if (result is SyncResult.Success) heldBalances.clear(programId)
                accounts.applySyncResult(programId, result, now, createIfMissing = true)
                if (result is SyncResult.Success) {
                    sessions.markConnected(programId, now)
                    sessionEnded -= programId
                    // Adding a program reads balance and benefits; offers wait for the Offers page or the scheduled
                    // refresh (owner decision 2026-12-18).
                    if (readBenefits) catalog.program(programId)?.let { startBenefits(it, null, includeOffers = false) }
                }
                onResult(programId, result, null)
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w(TAG, "Interactive result for $programId not applied: ${e.javaClass.simpleName}")
                SyncResult.Failure(FailureReason.Unexpected)
            } finally {
                _state.update { it - programId }
            }
        }
    }

    /**
     * Signs a program in out of sight with its saved sign-in, for Add program and a tapped sign-in chip. A program
     * without a tile gets one as the sign-in starts, so the user watches it connect and then sees its balance or why
     * it stopped.
     */
    suspend fun connect(programId: String, serviceHost: WebViewHost? = null): SyncResult {
        val program = catalog.program(programId)?.takeIf { it.canSync } ?: return SyncResult.Unsupported
        // A background sign-in that already sent the password is joined, never cancelled, so it is sent once; the tap
        // that started this connect makes the user present for it (ADR-0012).
        val background = synchronized(inFlight) {
            inFlight[programId]?.takeIf { it.isActive && inFlightReason[programId] in BACKGROUND_REASONS && programId in passwordSent }
                ?.also { joinedByUser += programId; joinedVisibly += programId }
        }
        if (background != null) {
            onUserJoinedSignIn(programId)
            DiagnosticLog.i(TAG, "$programId connect joined the background sign-in after its password was sent")
            background.join()
            return backgroundResults[programId] ?: SyncResult.Failure(FailureReason.Unexpected)
        }
        cancel(programId)
        val self = currentCoroutineContext()[Job]
        if (self != null) synchronized(inFlight) { connecting[programId] = self }
        // A sign-in owned by a service keeps running while the user is in the issuer's app (ADR-0012).
        if (self != null && serviceHost != null) retainDuringActivityStop(self, serviceHost)
        _state.update { it + (programId to ProgramSyncState.Syncing) }
        try {
            accounts.addAccount(programId, AccountStatus.NEEDS_RECONNECT, clock())
            // The user is waiting on this one: it takes the user sign-in slot, never queued behind background sign-ins.
            val webViewHost = serviceHost ?: host() ?: return SyncResult.Failure(FailureReason.Unexpected)
            val result = signInStep(programId, RefreshReason.MANUAL, priority = 0) {
                fetch(program, webViewHost, AUTO_SIGN_IN_TIMEOUT_MS, signIn = true, reason = RefreshReason.MANUAL)
            }
            lock(programId).withLock {
                val now = clock()
                if (result is SyncResult.Success) heldBalances.clear(programId)
                accounts.applySyncResult(programId, result, now, createIfMissing = result != SyncResult.Unsupported)
                if (result is SyncResult.Success) {
                    sessions.markConnected(programId, now)
                    sessionEnded -= programId
                    startBenefits(program, null, includeOffers = false)
                }
                onResult(programId, result, null)
            }
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLog.w(TAG, "Connect for $programId not applied: ${e.javaClass.simpleName}")
            return SyncResult.Failure(FailureReason.Unexpected)
        } finally {
            synchronized(inFlight) {
                if (connecting[programId] === self) connecting.remove(programId)
                if (inFlight[programId]?.isActive != true) passwordSent -= programId
            }
            _state.update { it - programId }
        }
    }

    /**
     * Starts every eligible headless refresh once. Freshness and backoff select automatic work; an issuer timeout
     * does not restart the whole sign-in. The returned job completes when those attempts have. [started] receives
     * the programs this run refreshes; [finished] those whose balance refresh ended without being cancelled.
     */
    fun refreshAll(reason: RefreshReason, includeOffers: Boolean = true, serviceHost: WebViewHost? = null,
        finished: (List<String>) -> Unit = {},
        started: (List<String>) -> Unit = {}): Job = scope.launch {
      // A run a service owns (keep-alive, alarm, app-open catch-up) keeps going when MileStone leaves the screen.
      if (serviceHost != null) currentCoroutineContext()[Job]?.let { retainDuringActivityStop(it, serviceHost) }
      ownedRefresh(null) {
        val now = clock()
        val accountsNow = accounts.observeAccounts().first()
        // One scheduled refresh per period, whichever asks first: the alarm, its retry, or the app-open catch-up.
        val period = if (reason == RefreshReason.SCHEDULED) {
            claimScheduled(now, accountsNow) ?: run { started(emptyList()); return@ownedRefresh }
        } else null
        try {
            val eligible = accountsNow.filter { isEligible(it, reason, now) }.map { it.programId }
            DiagnosticLog.i(TAG, "Refresh ${reason.name}: ${eligible.ifEmpty { listOf("none") }.joinToString()}")
            val jobs = eligible.mapNotNull { id ->
                start(id, reason, includeOffers = includeOffers, serviceHost = serviceHost)?.let { id to it }
            }
            started(eligible)
            resumeBenefits(reason, except = eligible, includeOffers = includeOffers, serviceHost = serviceHost)
            if (includeOffers && reason != RefreshReason.KEEP_ALIVE) {
                for (id in offersInterrupted.toList()) refreshOffers(id, false, reason, serviceHost, page = false)
            }
            jobs.map { it.second }.joinAll()
            finished(jobs.filterNot { it.second.isCancelled }.map { it.first })
            // The scheduled run keeps its WebView until every program's Benefits and Offers work has finished; each
            // read is bounded by its own budget (ADR-0013).
            if (reason == RefreshReason.SCHEDULED) for (id in eligible) awaitProgramWork(id, includeRequests = false)
        } finally {
            // Any end while the process lives finishes the period; only a process Android ends leaves it unfinished.
            if (period != null) {
                withContext(NonCancellable) { runLog.finishPeriod(period) }
                scheduledRunning.set(false)
            }
        }
      }
    }

    /** Set while a scheduled run of this process holds its period; a stored claim without one has no live run. */
    private val scheduledRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Claims this period's scheduled run for this process, or returns null when another run has it or had it. */
    private suspend fun claimScheduled(now: Long, accountsNow: List<LoyaltyAccount>): Long? {
        if (!scheduledRunning.compareAndSet(false, true)) {
            DiagnosticLog.i(TAG, "Refresh SCHEDULED skipped: a scheduled refresh is already running")
            return null
        }
        var period: Long? = null
        try {
            val periodStart = scheduledBefore(now)
            val claimed = runLog.claimPeriod(periodStart, now) {
                accountsNow.isNotEmpty() && accountsNow.all { (it.lastAttemptEpochMs ?: Long.MIN_VALUE) >= periodStart }
            }
            if (claimed) period = periodStart
            else DiagnosticLog.i(TAG, "Refresh SCHEDULED skipped: this period's scheduled refresh already ran")
        } finally {
            if (period == null) scheduledRunning.set(false)
        }
        return period
    }

    /**
     * Whether opening MileStone should start the catch-up: no scheduled run is active in this process and this
     * period's run has not finished (ADR-0013). Reading never claims; [refreshAll] decides when the run starts.
     */
    suspend fun scheduledRunDue(): Boolean {
        if (scheduledRunning.get()) return false
        val now = clock()
        return !runLog.isClaimed(scheduledBefore(now), now)
    }

    suspend fun refreshProgramIds(page: RefreshPage, target: RefreshTarget = RefreshTarget()): List<String> = accounts.observeAccounts().first().mapNotNull { account ->
        if (target.programId != null && account.programId != target.programId) return@mapNotNull null
        catalog.program(account.programId)?.takeIf { program ->
            program.canSync && when (page) {
                RefreshPage.PROGRAMS -> true
                RefreshPage.BENEFITS -> program.benefits != null
                RefreshPage.OFFERS -> offersSource?.supports(program.programId) == true
            }
        }?.programId
    }

    /** One explicit page request owns its full downstream work, including queued post-inventory Offers reads. */
    fun refreshPage(page: RefreshPage, target: RefreshTarget = RefreshTarget(), skip: Set<String> = emptySet(),
        only: Set<String>? = null): Job = refreshPage(page, target, null, skip = skip, only = only)

    /**
     * Runs a page refresh on a service's window, so leaving MileStone does not stop it (ADR-0013, D2). [skip] names
     * programs the page leaves out (a refused-password pause); [onProgramDone] hears each program the page finished.
     */
    internal fun refreshServicePage(page: RefreshPage, serviceHost: WebViewHost, target: RefreshTarget = RefreshTarget(),
        skip: Set<String> = emptySet(), only: Set<String>? = null, skipCardInventory: Boolean = false,
        onProgramDone: suspend (String) -> Unit = {}): Job =
        refreshPage(page, target, serviceHost, skipCardInventory, skip, only, onProgramDone)

    private fun refreshPage(page: RefreshPage, target: RefreshTarget, serviceHost: WebViewHost?,
        skipCardInventory: Boolean = false, skip: Set<String> = emptySet(), only: Set<String>? = null,
        onProgramDone: suspend (String) -> Unit = {}): Job = synchronized(inFlight) {
        pageJobs[page]?.takeIf { it.isActive }?.let { return it }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            ownedRefresh(null) {
                val ids = refreshProgramIds(page, target).filter { it !in skip && (only == null || it in only) }
                // Only the Offers service page waits for its stage and reports an Offers summary at its end.
                val serviceOffers = serviceHost != null && page == RefreshPage.OFFERS
                if (serviceOffers) manualOfferResults.clear()
                synchronized(inFlight) { pagePrograms[page] = ids }
                val phase = if (serviceOffers) RefreshPhase.QUEUED else RefreshPhase.CONNECTING
                val tally = if (page == RefreshPage.BENEFITS) seedCardTally(ids, target) else emptyMap()
                val passes = if (page == RefreshPage.OFFERS && target.card == null) seedCardTally(ids, target)
                    .mapValues { (_, cards) -> OfferPassTally(cards = cards.total) } else emptyMap()
                _refreshProgress.update { it + (page to RefreshProgress(target, 0, ids.size, phase = phase, cards = tally, offerPasses = passes)) }
                coroutineScope {
                    ids.map { id -> launch {
                        // Each program's request runs in this page's job; a service page keeps it through an activity stop.
                        if (serviceHost != null) currentCoroutineContext()[Job]?.let { retainDuringActivityStop(it, serviceHost) }
                        if (!serviceOffers) reportRefreshPhase(id, RefreshPhase.CONNECTING, target.card, onlyPage = page)
                        // The page's own requests run inside its job, so Stop on this page cancels them (ADR-0013).
                        if (target.card != null) refreshCard(target.card, page, serviceHost)
                        else if (page == RefreshPage.OFFERS) refreshOffersBody(id, afterCurrent = skipCardInventory,
                            reason = RefreshReason.MANUAL, serviceHost = serviceHost)
                        else refreshBody(id, RefreshReason.MANUAL, RefreshScopes.of(page), serviceHost)
                        if (target.card == null && page != RefreshPage.OFFERS) awaitProgramWork(id, scope = RefreshScopes.of(page))
                        onProgramDone(id)
                        _refreshProgress.update { progress -> progress[page]?.let { current ->
                            progress + (page to current.copy(completedPrograms = (current.completedPrograms + 1).coerceAtMost(current.totalPrograms),
                                cards = current.cards[id]?.let { current.cards + (id to it.ended()) } ?: current.cards,
                                offerPasses = current.offerPasses[id]?.let { current.offerPasses + (id to it.advance(OfferPassStage.DONE)) }
                                    ?: current.offerPasses))
                        } ?: progress }
                    } }.joinAll()
                }
                if (serviceOffers) {
                    val results = ids.mapNotNull { manualOfferResults[it] }
                    _offersRefreshResult.value = OffersRefreshResult(results.sumOf { it.found },
                        results.sumOf { it.alreadyAdded }, results.sumOf { it.removed }, results.sumOf { it.added },
                        results.sumOf { it.pending }, results.size != ids.size || results.any { it.incomplete },
                        results.flatMap { it.programs })
                }
            }
        }
        if (serviceHost != null) retainDuringActivityStop(job, serviceHost)
        pageJobs[page] = job
        _refreshingPages.update { it + page }
        job.invokeOnCompletion { synchronized(inFlight) {
            if (pageJobs[page] === job) {
                pageJobs.remove(page); pagePrograms.remove(page)
                _refreshingPages.update { it - page }; _refreshProgress.update { it - page }
            }
        } }
        job.start()
        job
    }

    /** Each program's stored card count (one, already counted, for a single-card request); this refresh counts the rest. */
    private suspend fun seedCardTally(ids: List<String>, target: RefreshTarget): Map<String, CardTally> =
        ids.associateWith { id ->
            if (target.card != null) CardTally(1, counted = true)
            else CardTally(cards?.observeCards(id)?.first()?.size?.takeIf { it > 0 })
        }

    /**
     * A Benefits reader's card news: a discovered count or one card's outcome. Every page tallying [programId] counts
     * it, whichever program its banner shows, and an outcome repeated for the same card counts once.
     */
    fun reportCardOutcome(programId: String, detail: RefreshDetail) {
        val (position, discovered) = when (detail.step) {
            RefreshStep.CARDS_FOUND -> 0 to detail.current
            in RefreshDetail.OUTCOME_STEPS -> (detail.current ?: return) to detail.total
            else -> return
        }
        _refreshProgress.update { progress -> progress.mapValues { (_, current) ->
            current.cards[programId]?.let { tally ->
                current.copy(cards = current.cards + (programId to tally.withOutcome(position, discovered)))
            } ?: current
        } }
    }

    /** Waits for the program's sign-in and balance work and, of its downstream work, only the kinds in [scope]. */
    private suspend fun awaitProgramWork(programId: String, includeRequests: Boolean = true, includeBenefits: Boolean = true,
        scope: RefreshScope = RefreshScopes.ALL) {
        val self = currentCoroutineContext()[Job]
        while (true) {
            val pending = synchronized(inFlight) {
                (listOfNotNull(inFlight[programId], connecting[programId], offersJobs[programId].takeIf { WorkKind.OFFERS in scope },
                    benefitsJobs[programId].takeIf { includeBenefits && WorkKind.BENEFITS in scope }) +
                    (if (includeRequests) programRequests[programId].orEmpty() else emptySet())).filter { it !== self && it.isActive }.distinct()
            }
            if (pending.isEmpty()) return
            pending.joinAll()
        }
    }

    /** Stop includes downstream jobs; saved reads and uncertain issuer actions are retained. */
    fun cancelPage(page: RefreshPage) {
        val (job, ids) = synchronized(inFlight) {
            val selected = pageJobs[page]
            selected to (pagePrograms[page] ?: if (selected != null) emptyList() else
                (inFlight.keys + benefitsJobs.keys + offersJobs.keys + programRequests.keys).filter { id ->
                    when (page) {
                        RefreshPage.PROGRAMS -> true
                        RefreshPage.BENEFITS -> catalog.program(id)?.benefits != null
                        RefreshPage.OFFERS -> offersSource?.supports(id) == true
                    }
                })
        }
        val selectedCard = _refreshProgress.value[page]?.target?.card != null
        job?.cancel()
        // A refresh asked again right after Stop runs: the repeated-tap window counts only work that was not stopped.
        synchronized(inFlight) { ids.forEach { lastManualRequest.remove(it) } }
        if (!selectedCard) ids.forEach { id ->
            benefitsInterrupted -= id; offersInterrupted -= id
            // A program another running page still holds keeps its shared sign-in and that page's kinds; only the
            // kinds this page alone asked for stop (ADR-0013 page scope).
            val heldByOthers = synchronized(inFlight) {
                pageJobs.filter { (other, otherJob) -> other != page && otherJob.isActive && id in pagePrograms[other].orEmpty() }
                    .keys.flatMap { RefreshScopes.of(it) }.toSet()
            }
            if (heldByOthers.isEmpty()) cancel(id)
            else synchronized(inFlight) {
                val own = RefreshScopes.of(page) - heldByOthers
                if (WorkKind.BENEFITS in own) benefitsJobs.remove(id)?.cancel()
                if (WorkKind.OFFERS in own) offersJobs.remove(id)?.cancel()
            }
        }
    }

    private fun reportRefreshPhase(programId: String, phase: RefreshPhase, card: CardKey? = null,
        onlyPage: RefreshPage? = null, serviceOffers: Boolean? = null) {
        when (phase) {
            RefreshPhase.UPDATING_CARDS -> tallyOfferPass(programId) { it.advance(OfferPassStage.FINDING_CARDS) }
            RefreshPhase.CHECKING_OFFERS -> tallyOfferPass(programId) { it.advance(OfferPassStage.READING_CARDS) }
            else -> Unit
        }
        val pages = synchronized(inFlight) {
            val serviceOwnsOffers = hasServiceOffersRefresh()
            pagePrograms.filter { (page, programs) ->
                programId in programs && (onlyPage == null || onlyPage == page) &&
                    (page != RefreshPage.OFFERS || serviceOffers == null || serviceOffers == serviceOwnsOffers)
            }.keys
        }
        _refreshProgress.update { progress -> progress.mapValues { (page, current) ->
            val unrelatedSignIn = page == RefreshPage.OFFERS &&
                current.phase in setOf(RefreshPhase.UPDATING_CARDS,
                    RefreshPhase.CHECKING_OFFERS, RefreshPhase.ADDING_OFFERS) &&
                phase in setOf(RefreshPhase.SIGNING_IN, RefreshPhase.WAITING_FOR_CODE)
            if (page in pages && (page != RefreshPage.OFFERS || phase != RefreshPhase.UPDATING_BENEFITS) &&
                !unrelatedSignIn && (current.phase != RefreshPhase.QUEUED || card != null ||
                    onlyPage == page || page == RefreshPage.OFFERS && serviceOffers == true) &&
                (card == null || current.target.card == null || current.target.card == card))
                current.copy(programId = programId, card = card ?: current.target.card, phase = phase, cardLabel = null, detail = null) else current
        } }
    }

    /** Moves [programId]'s Offers page pass forward; nothing when no Offers page refresh includes the program. */
    private fun tallyOfferPass(programId: String, step: (OfferPassTally) -> OfferPassTally) {
        _refreshProgress.update { progress -> progress[RefreshPage.OFFERS]?.let { current ->
            val pass = current.offerPasses[programId] ?: return@let progress
            progress + (RefreshPage.OFFERS to current.copy(offerPasses = current.offerPasses + (programId to step(pass))))
        } ?: progress }
    }

    /** A current reader/action reports the card it is actually processing, without changing permissions or work. */
    fun markCardActivity(programId: String, phase: RefreshPhase, label: String? = null, card: CardKey? = null,
        detail: RefreshDetail? = null, serviceOfferProgress: Boolean = false) {
        if (card != null && card.programId != programId) return
        tallyOfferPass(programId) { pass -> when {
            detail?.step == RefreshStep.OFFERS_FOUND && card != null -> pass.cardRead(card)
            detail?.step == RefreshStep.PROCESSING_OFFER && detail.total != null ->
                pass.advance(OfferPassStage.ADDING_OFFERS, detail.confirmed + detail.pending, detail.total)
            detail?.step == RefreshStep.REMOVING_OFFERS && detail.total != null ->
                pass.advance(OfferPassStage.REWRITING_LIST, detail.current ?: 0, detail.total)
            phase == RefreshPhase.CHECKING_OFFERS && card != null -> pass.cardStarted(card)
            phase == RefreshPhase.CHECKING_OFFERS -> pass.advance(OfferPassStage.READING_CARDS)
            else -> pass
        } }
        val serviceOwnsOffers = synchronized(inFlight) { hasServiceOffersRefresh() }
        val title = label?.takeIf { it.isNotBlank() }?.let { com.bendourthe.milestone.domain.CardProducts.match(programId, it)?.name ?: it }
        _refreshProgress.update { progress -> progress.mapValues { (page, current) ->
            val offersPage = page == RefreshPage.OFFERS
            val serviceTransition = serviceOfferProgress && offersPage && serviceOwnsOffers &&
                current.phase in setOf(RefreshPhase.UPDATING_CARDS, RefreshPhase.CHECKING_OFFERS)
            val offerCardDetected = offersPage && serviceOwnsOffers && current.phase == RefreshPhase.UPDATING_CARDS &&
                phase == RefreshPhase.CHECKING_OFFERS && card != null
            val matchingPage = if (serviceOfferProgress) offersPage && serviceOwnsOffers
                else !offersPage || !serviceOwnsOffers || phase != RefreshPhase.ADDING_OFFERS
            if (matchingPage && current.programId == programId && (current.phase == phase || serviceTransition || offerCardDetected) &&
                (card == null || current.target.card == null || current.target.card == card))
                current.copy(phase = phase, card = card ?: current.target.card,
                    cardLabel = title ?: current.cardLabel.takeIf { current.card == card }, detail = detail)
            else current
        } }
    }

    private suspend fun refreshCard(card: CardKey, page: RefreshPage, serviceHost: WebViewHost? = null) = ownedRefresh(card.programId) {
      val lane = cardRefreshLocks.getOrPut(card.programId) { Mutex() }
      if (lane.isLocked) reportRefreshPhase(card.programId, RefreshPhase.QUEUED, card)
      lane.withLock {
        reportRefreshPhase(card.programId, RefreshPhase.CONNECTING, card)
        val repository = cards ?: return@ownedRefresh
        val program = catalog.program(card.programId) ?: return@ownedRefresh
        if (repository.observeCards(card.programId).first().none { it.key == card }) return@ownedRefresh
        // Queued card requests are registered for Sign out/Stop, but cannot wait on one another.
        awaitProgramWork(card.programId, includeRequests = false, includeBenefits = page != RefreshPage.OFFERS)
        val (authentication, created) = synchronized(inFlight) {
            val previous = inFlight[card.programId]
            val next = start(card.programId, RefreshReason.MANUAL, includeBenefits = false, includeOffers = false, serviceHost = serviceHost)
            next to (next != null && next !== previous)
        }
        if (authentication == null) return@ownedRefresh
        try { authentication.join() } catch (cancelled: CancellationException) {
            if (created) withContext(NonCancellable) { authentication.cancelAndJoin() }
            throw cancelled
        }
        if (accounts.observeAccounts().first().none { it.programId == card.programId && it.status == AccountStatus.CONNECTED }) return@ownedRefresh
        // A page refresh service's window keeps the read going when MileStone leaves the screen (ADR-0013, D2).
        val webViewHost = serviceHost ?: host() ?: return@ownedRefresh
        if (page != RefreshPage.OFFERS) {
            reportRefreshPhase(card.programId, RefreshPhase.UPDATING_BENEFITS, card)
            val read = lanes.run(card.programId, SyncLanes.Kind.LONG_READ, label = "card-benefits") {
                withTimeout(SINGLE_CARD_BENEFITS_MS + BENEFITS_MARGIN_MS) {
                    benefitsSource?.readCard(program, webViewHost, SINGLE_CARD_BENEFITS_MS, card, cardBindings(card), wantsTerms(card))
                }
            }
            if (read != null) applyBenefits(card.programId, read, refreshOffersAfterInventory = false, targetCard = card)
        }
        // A card refresh from the Benefits page reads that card's benefits only (ADR-0013 page scope).
        if (page == RefreshPage.OFFERS && offersSource != null && offersSource.supports(program.programId)) lanes.run<Unit>(card.programId, SyncLanes.Kind.LONG_READ, label = "card-offers") {
            reportRefreshPhase(card.programId, RefreshPhase.CHECKING_OFFERS, card)
            withTimeout(120_000) {
                val started = elapsed()
                withTimeoutOrNull(90_000) { offersSource.readCard(program, webViewHost, 90_000, card) }
                val remaining = 120_000L - (elapsed() - started).coerceAtLeast(0)
                offersAutomation?.takeIf { remaining > 0 && it.enabled(program, webViewHost) }?.let {
                    reportRefreshPhase(card.programId, RefreshPhase.ADDING_OFFERS, card)
                    withTimeout(remaining) { it.runCard(program, webViewHost, remaining, card) }
                }
            }
        }
      }
    }

    /** A confirmed link needs a fresh read even if an earlier pass already visited that unlinked account. */
    fun refreshOffers(programId: String, afterCurrent: Boolean = false, reason: RefreshReason = RefreshReason.MANUAL): Job =
        refreshOffers(programId, afterCurrent, reason, null)

    /** [page] marks the user's Offers page pass; an automatic pass on a service window is not one (ADR-0013). */
    private fun refreshOffers(programId: String, afterCurrent: Boolean,
        reason: RefreshReason, serviceHost: WebViewHost?, page: Boolean = serviceHost != null): Job = launchSync(serviceHost) {
        refreshOffersBody(programId, afterCurrent, reason, serviceHost, page)
    }

    private suspend fun refreshOffersBody(programId: String, afterCurrent: Boolean,
        reason: RefreshReason, serviceHost: WebViewHost?, page: Boolean = serviceHost != null) {
      ownedRefresh(programId) {
        if (offersSource == null || !offersSource.supports(programId) || (serviceHost ?: host()) == null) return@ownedRefresh
        // An automatic run (scheduled, keep-alive) never starts a second Offers pass beside the user's own.
        if (!page && reason != RefreshReason.MANUAL && !afterCurrent &&
            synchronized(inFlight) { hasServiceOffersRefresh() }) return@ownedRefresh
        val program = catalog.program(programId) ?: return@ownedRefresh
        fun reportServiceStage(phase: RefreshPhase) {
            if (page) reportRefreshPhase(programId, phase, onlyPage = RefreshPage.OFFERS)
        }
        // Join existing work without replacing the stage already reached by this refresh.
        synchronized(inFlight) { connecting[programId] }?.join()
        val (programWork, programReason, programIncludesOffers) = synchronized(inFlight) {
            val work = inFlight[programId]?.takeIf { it.isActive }
            Triple(work, inFlightReason[programId].takeIf { work != null }, work != null && WorkKind.OFFERS in (inFlightScope[programId] ?: RefreshScopes.ALL))
        }
        programWork?.join()
        val existingOffers = synchronized(inFlight) { offersJobs[programId]?.takeIf { it.isActive } }
        existingOffers?.join()
        if (existingOffers != null && !afterCurrent && reason != RefreshReason.MANUAL) return@ownedRefresh
        // Each new Offers refresh checks the actual session; an active program check already supplies that result.
        val currentAccount = accounts.observeAccounts().first().firstOrNull { it.programId == programId }
        if (!afterCurrent && reason != RefreshReason.MANUAL && programWork != null && programIncludesOffers && programReason != null && programReason != RefreshReason.KEEP_ALIVE &&
            currentAccount?.status == AccountStatus.CONNECTED) return@ownedRefresh
        val checkSession = currentAccount != null && (currentAccount.status == AccountStatus.CONNECTED ||
            isEligible(currentAccount, reason, clock(), serviceHost = serviceHost))
        val checksSession = programWork == null && checkSession && sessions.get(programId) != null && programId !in sessionEnded
        if (checksSession) {
            synchronized(inFlight) { offersJobs[programId] }?.join()
            reportServiceStage(RefreshPhase.CONNECTING)
            start(programId, RefreshReason.KEEP_ALIVE, includeBenefits = false, includeOffers = false, serviceHost = serviceHost)?.join()
        }
        // A current balance does not establish a live issuer session for the independent Offers pass.
        if ((programId in sessionEnded || sessions.get(programId) == null) && maySignIn(programId, reason) &&
            !(checksSession && programId in endedAfterTimeout)) {
            synchronized(inFlight) { offersJobs[programId] }?.join()
            val account = accounts.observeAccounts().first().firstOrNull { it.programId == programId }
            if (account != null && account.lastError != FailureReason.PasswordRefused &&
                (account.status == AccountStatus.CONNECTED || isEligible(account, reason, clock(), serviceHost = serviceHost))) {
                reportServiceStage(RefreshPhase.CONNECTING)
                start(programId, reason, includeBenefits = false, includeOffers = false, serviceHost = serviceHost)?.join()
            }
        }
        if (accounts.observeAccounts().first().none {
                it.programId == programId && it.status == AccountStatus.CONNECTED }) return@ownedRefresh
        if (programId == "amex" && reason == RefreshReason.MANUAL && !afterCurrent && (serviceHost ?: host()) != null) {
            runCardInventory(program, serviceHost)
        }
        if (page && serviceHost != null) {
            // The user's pass waits for any other Offers read, automatic ones on a service window included.
            while (true) {
                val earlier = synchronized(inFlight) { offersJobs[programId]?.takeIf { it.isActive && it !in pageOfferJobs } }
                if (earlier != null) earlier.join() else break
            }
            startOffers(program, serviceHost)?.join()
        } else if ((serviceHost ?: host()) != null) {
            startOffers(program, serviceHost, automatic = reason != RefreshReason.MANUAL && !afterCurrent, page = false)?.join()
        }
      }
    }

    private suspend fun ownedRefresh(programId: String?, block: suspend () -> Unit) {
        val self = requireNotNull(kotlinx.coroutines.currentCoroutineContext()[Job])
        synchronized(inFlight) {
            if (programId == null) refreshPasses += self
            else programRequests.getOrPut(programId) { mutableSetOf() } += self
        }
        try { block() } finally {
            synchronized(inFlight) {
                if (programId == null) refreshPasses -= self
                else programRequests[programId]?.let { jobs ->
                    jobs -= self
                    if (jobs.isEmpty()) programRequests.remove(programId)
                }
            }
        }
    }

    /**
     * Starts again each benefits read that leaving the screen cancelled, for a program still signed in that this
     * refresh does not read; a program it reads starts its benefits after a saved balance as usual.
     */
    private suspend fun resumeBenefits(reason: RefreshReason, except: List<String>, includeOffers: Boolean,
        serviceHost: WebViewHost? = null) {
        if (reason == RefreshReason.KEEP_ALIVE || (serviceHost ?: host()) == null) return
        for (programId in benefitsInterrupted.toList()) {
            if (programId in except) continue
            val program = catalog.program(programId)
            if (program == null || sessions.get(programId) == null) {
                benefitsInterrupted -= programId
                continue
            }
            DiagnosticLog.i(TAG, "Benefits read for $programId started again by the ${reason.name} refresh")
            startBenefits(program, reason, includeOffers = false, refreshOffersAfterInventory = includeOffers, serviceHost = serviceHost)
        }
    }

    /**
     * Refreshes one program for [scope]: a Programs tile or page asks for the balance only, the Benefits page for its
     * benefits, and the scheduled run for everything. Work already running for the program is joined; after it, only
     * this request's kinds that the joined work lacked are started. A page awaits its own kinds through awaitProgramWork.
     */
    fun refresh(programId: String, reason: RefreshReason, scope: RefreshScope = RefreshScopes.ALL): Job = this.scope.launch {
        refreshBody(programId, reason, scope, null)
    }

    private suspend fun refreshBody(programId: String, reason: RefreshReason, scope: RefreshScope, serviceHost: WebViewHost?) {
      ownedRefresh(programId) {
        val now = clock()
        if (reason == RefreshReason.MANUAL) {
            // A repeated tap is dropped only when an earlier tap in the window already asked for every kind it wants,
            // so a Benefits page right after a tile's balance refresh still reads benefits.
            val dropped = synchronized(inFlight) {
                val last = lastManualRequest[programId]?.takeIf { (at, _) -> now >= at && now - at < MANUAL_REPEAT_WINDOW_MS }
                (last != null && scope.all { it in last.second }).also {
                    if (!it) lastManualRequest[programId] = now to (scope + last?.second.orEmpty())
                }
            }
            if (dropped) return@ownedRefresh
        }
        val account = accounts.observeAccounts().first().firstOrNull { it.programId == programId } ?: return@ownedRefresh
        if (!isEligible(account, reason, now)) return@ownedRefresh
        val wantsBenefits = WorkKind.BENEFITS in scope
        val wantsOffers = WorkKind.OFFERS in scope
        val (work, covered) = synchronized(inFlight) {
            val work = start(programId, reason, includeBenefits = wantsBenefits, includeOffers = wantsOffers, serviceHost = serviceHost)
            // The running work is this request's own, or wider or narrower work it joined.
            work to (if (work != null) inFlightScope[programId] ?: scope else emptySet())
        }
        work?.join()
        if (reason == RefreshReason.KEEP_ALIVE) return@ownedRefresh
        val program = catalog.program(programId) ?: return@ownedRefresh
        val connected = accounts.observeAccounts().first().firstOrNull { it.programId == programId }?.status == AccountStatus.CONNECTED
        // Start only what this request asked for and the joined work did not include.
        if (wantsBenefits && WorkKind.BENEFITS !in covered && connected) startBenefits(program, reason, includeOffers = wantsOffers, serviceHost = serviceHost)
        else if (wantsOffers && WorkKind.OFFERS !in covered && connected) startOffers(program, serviceHost)
        // Offers keep their own session check, so they run even when this balance read did not connect.
        if (wantsOffers && !connected) startOffers(program, serviceHost)
      }
    }

    /**
     * Reads a program's balance again without typing its password: Retry's Continue after a timeout (ADR-0012, D7).
     * A page that turns out signed out is shown as such; it never signs in.
     */
    fun readAgain(programId: String): Job = scope.launch {
        ownedRefresh(programId) { start(programId, RefreshReason.MANUAL, mayType = false)?.join() }
    }

    /** Moves a running sync to a later step; ignored once the sync has finished. */
    fun markStep(programId: String, step: ProgramSyncState) {
        if (programId !in _state.value) return
        // The saved password is read right before it is typed and sent; from here a user run joins this sign-in.
        if (step == ProgramSyncState.SigningIn) passwordSent += programId
        _state.update { if (programId in it) it + (programId to step) else it }
        if (programId !in _state.value) return
        when (step) {
            ProgramSyncState.SigningIn -> reportRefreshPhase(programId, RefreshPhase.SIGNING_IN)
            ProgramSyncState.AwaitingCode -> reportRefreshPhase(programId, RefreshPhase.WAITING_FOR_CODE)
            else -> Unit
        }
    }

    /** Cancels one program's refresh and any sign-in started from Add program. */
    fun cancel(programId: String) {
        jobsOf(programId).forEach { it.cancel() }
    }

    /** Cancels like [cancel] and waits until the cancelled work has released its WebView, before Remove or Sign out. */
    suspend fun stop(programId: String) {
        val jobs = jobsOf(programId)
        jobs.forEach { it.cancel() }
        jobs.joinAll()
    }

    private fun jobsOf(programId: String): List<Job> = synchronized(inFlight) {
        programRequests.remove(programId).orEmpty().toList() +
            listOfNotNull(inFlight.remove(programId), connecting.remove(programId), benefitsJobs.remove(programId), offersJobs.remove(programId))
    }

    /** Activity-backed jobs end when their window is gone. Explicit service work keeps its own window. */
    fun cancelHeadless() {
        synchronized(inFlight) {
            val reading = benefitsJobs.filterValues { it.isActive && it !in serviceJobs }.keys
            val readingOffers = offersJobs.filterValues { it.isActive && it !in serviceJobs }.keys
            benefitsInterrupted += reading
            offersInterrupted += readingOffers
            reading.forEach { DiagnosticLog.i(TAG, "Benefits read for $it cancelled: MileStone left the screen") }
            (refreshPasses + programRequests.values.flatten() + inFlight.values + benefitsJobs.values + offersJobs.values)
                .filterNot { it in serviceJobs }.forEach { it.cancel() }
        }
    }

    private fun hasServiceOffersRefresh(): Boolean =
        pageJobs[RefreshPage.OFFERS]?.let { it.isActive && it in serviceJobs } == true

    private fun retainDuringActivityStop(job: Job, owner: WebViewHost) = synchronized(inFlight) {
        serviceJobs[job] = owner
        job.invokeOnCompletion { synchronized(inFlight) { serviceJobs.remove(job) } }
        Unit
    }

    /** Cancels the work kept by the service that owns [owner]; another service's work (the catch-up) keeps running. */
    internal fun cancelServiceWork(owner: WebViewHost) {
        val jobs = synchronized(inFlight) { serviceJobs.filterValues { it === owner }.keys.toList() }
        jobs.forEach { it.cancel() }
    }

    /** Waits until the work kept by [owner]'s service has released its WebViews, before the service closes its window. */
    internal suspend fun awaitServiceWork(owner: WebViewHost) {
        while (true) {
            val jobs = synchronized(inFlight) { serviceJobs.filterValues { it === owner }.keys.toList() }
            if (jobs.isEmpty()) return
            jobs.joinAll()
        }
    }

    private fun launchSync(serviceHost: WebViewHost?, block: suspend () -> Unit): Job =
        scope.launch(start = CoroutineStart.LAZY) { block() }.also { job ->
            if (serviceHost != null) retainDuringActivityStop(job, serviceHost)
            job.start()
        }

    /** Deletes the program's cards, benefits, and reminder records at Sign out, after [stop]; the account row stays. */
    suspend fun clearCards(programId: String) {
        val repository = cards ?: return
        lock(programId).withLock { repository.deleteProgramCards(programId) }
    }

    /**
     * Starts the program's benefits read as its own job after a saved balance (ADR-0008), unless this is the
     * background keep-alive, the program has no benefits page, or a read for it is already running.
     */
    private fun startBenefits(program: Program, reason: RefreshReason?, includeOffers: Boolean = true,
        refreshOffersAfterInventory: Boolean = includeOffers, serviceHost: WebViewHost? = null) {
        if (reason == RefreshReason.KEEP_ALIVE) return
        if (program.benefits != null && benefitsSource != null && cards != null) synchronized(inFlight) {
            if (benefitsJobs[program.programId]?.isActive != true) {
            benefitsInterrupted -= program.programId
            val job = scope.launch(start = CoroutineStart.LAZY) {
                runBenefits(program, refreshOffersAfterInventory, serviceHost)
            }
            if (serviceHost != null) retainDuringActivityStop(job, serviceHost)
            benefitsJobs[program.programId] = job
            job.invokeOnCompletion { synchronized(inFlight) { if (benefitsJobs[program.programId] === job) {
                benefitsJobs.remove(program.programId)
            } } }
            job.start()
            }
        }
        // A scheduled run on a service window keeps its Offers read on that window when MileStone leaves the screen.
        if (includeOffers) startOffers(program, serviceHost, automatic = reason != null && reason != RefreshReason.MANUAL, page = false)
    }

    /** Offers jobs that are the user's Offers page pass; every other Offers job is automatic or activity work. */
    private val pageOfferJobs = mutableSetOf<Job>()

    private fun startOffers(program: Program, serviceHost: WebViewHost? = null, automatic: Boolean = false,
        page: Boolean = serviceHost != null && !automatic): Job? = synchronized(inFlight) {
        if (offersSource == null || !offersSource.supports(program.programId) || (serviceHost ?: host()) == null) return null
        // A balance from an automatic run can finish while the user's Offers refresh is running.
        if (automatic && hasServiceOffersRefresh()) return null
        offersJobs[program.programId]?.takeIf { it.isActive }?.let { return it }
        offersInterrupted -= program.programId
        val job = scope.launch(start = CoroutineStart.LAZY) { runOffers(program, serviceHost, page && serviceHost != null) }
        if (serviceHost != null) retainDuringActivityStop(job, serviceHost)
        offersJobs[program.programId] = job
        if (page) pageOfferJobs += job
        job.invokeOnCompletion { synchronized(inFlight) {
            pageOfferJobs -= job
            if (offersJobs[program.programId] === job) offersJobs.remove(program.programId)
        } }
        job.start()
        job
    }

    private suspend fun runOffers(program: Program, serviceHost: WebViewHost?, page: Boolean) {
        val source = offersSource ?: return
        if (!source.supports(program.programId)) return
        try {
            lanes.run<Unit>(program.programId, SyncLanes.Kind.LONG_READ, label = "offers") {
                val webViewHost = serviceHost ?: host() ?: return@run
                val automation = offersAutomation?.takeIf { it.enabled(program, webViewHost) }
                if (page && serviceHost != null) {
                    val reads = mutableListOf<com.bendourthe.milestone.domain.OfferRead>()
                    reportRefreshPhase(program.programId, RefreshPhase.UPDATING_CARDS, serviceOffers = true)
                    val discovered = withTimeoutOrNull(90_000) {
                        source.readWithStoredResults(program, webViewHost, 90_000) { reads += it }
                        true
                    } == true
                    val additions = if (automation?.enabled(program, webViewHost) == true) {
                        automation.drain(program, webViewHost, reads)
                    } else OfferAddPass()
                    val removed = source.finishManualCleanup(reads) { current, total ->
                        markCardActivity(program.programId, RefreshPhase.ADDING_OFFERS,
                            detail = RefreshDetail(RefreshStep.REMOVING_OFFERS, current, total), serviceOfferProgress = true)
                    }
                    val savedCards = cards?.observeCards(program.programId)?.first().orEmpty().associateBy { it.key }
                    val readsByCard = reads.groupBy { it.card }
                    val confirmedByCard = additions.confirmations.groupBy { it.card }
                    val today = Math.floorDiv(clock(), 86_400_000L)
                    val foundByCard = (savedCards.keys + readsByCard.keys).associateWith { card ->
                        readsByCard[card].orEmpty().sortedByDescending { it.observedEpochMs }.flatMap { it.offers }
                            .distinctBy { it.id to it.sourceVersion }
                            .filter { it.expiryEpochDay?.let { expiry -> expiry >= today } != false }
                    }
                    val claimedInProgram = if (program.programId == "amex") {
                        buildSet {
                            additions.confirmations.forEach { add(it.key.offerId to it.key.sourceVersion) }
                            foundByCard.values.flatten().forEach { offer ->
                                if (offer.sourceFresh && offer.enrollment == OfferEnrollment.ADDED) {
                                    add(offer.id to offer.sourceVersion)
                                }
                            }
                        }
                    } else emptySet()
                    val results = (savedCards.keys + readsByCard.keys).map { card ->
                        val cardReads = readsByCard[card].orEmpty()
                        val found = foundByCard[card].orEmpty()
                        val alreadyAdded = found.count { it.sourceFresh && it.enrollment == OfferEnrollment.ADDED }
                        val unadded = found.filter { it.sourceFresh && it.enrollment == OfferEnrollment.NOT_ADDED }
                        val confirmed = confirmedByCard[card].orEmpty().mapTo(mutableSetOf()) {
                            it.key.offerId to it.key.sourceVersion
                        }
                        val claimedElsewhere = if (claimedInProgram.isEmpty()) 0 else unadded.count {
                            val key = it.id to it.sourceVersion
                            key in claimedInProgram && key !in confirmed
                        }
                        val added = unadded.count { (it.id to it.sourceVersion) in confirmed }
                        val remaining = unadded.filterNot {
                            val key = it.id to it.sourceVersion
                            key in confirmed || key in claimedInProgram
                        }
                        CardOffersRefreshResult(savedCards[card]?.name ?: "Card",
                            (found.size - claimedElsewhere).coerceAtLeast(0), alreadyAdded, added,
                            removed[card] ?: 0, remaining.size,
                            cardReads.maxByOrNull { it.observedEpochMs }?.status != OfferReadStatus.COMPLETE,
                            remaining, savedCards[card]?.lastDigits)
                    }
                    manualOfferResults[program.programId] = OffersRefreshResult(results.sumOf { it.found },
                        results.sumOf { it.alreadyAdded }, results.sumOf { it.removed }, results.sumOf { it.added },
                        results.sumOf { it.stillUnadded },
                        !discovered || results.isEmpty() || results.any { it.incomplete },
                        listOf(ProgramOffersRefreshResult(program.displayName, results, program.programId, program.brandColorArgb)))
                    return@run
                }
                withTimeout(120_000) {
                    reportRefreshPhase(program.programId, RefreshPhase.CHECKING_OFFERS, serviceOffers = false)
                    if (automation == null) source.read(program, webViewHost, 120_000)
                    else {
                        // Keep the total ceiling and use the actual time left after discovery.
                        val started = elapsed()
                        withTimeoutOrNull(90_000) { source.read(program, webViewHost, 90_000) }
                        val remaining = 120_000L - (elapsed() - started).coerceAtLeast(0)
                        if (remaining > 0 && automation.enabled(program, webViewHost)) {
                            reportRefreshPhase(program.programId, RefreshPhase.ADDING_OFFERS, serviceOffers = false)
                            withTimeout(remaining) { automation.run(program, webViewHost, remaining) }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            DiagnosticLog.i(TAG, "Offers refresh for ${program.programId} used its budget; prior data kept")
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DiagnosticLog.w(TAG, "Offers refresh for ${program.programId} unavailable; prior data kept")
        } finally {
            // An independent shorter Offers pass must not hide the Benefits read that is still active.
            if (synchronized(inFlight) { benefitsJobs[program.programId]?.isActive == true })
                reportRefreshPhase(program.programId, RefreshPhase.UPDATING_BENEFITS)
        }
    }

    private suspend fun runCardInventory(program: Program, serviceHost: WebViewHost?) {
        reportRefreshPhase(program.programId, RefreshPhase.UPDATING_CARDS,
            onlyPage = if (serviceHost != null) RefreshPage.OFFERS else null)
        val source = benefitsSource ?: return
        val started = elapsed()
        val read = try {
            lanes.run(program.programId, SyncLanes.Kind.LONG_READ, label = "card-inventory") {
                val currentHost = serviceHost ?: host() ?: return@run null
                withTimeout(SINGLE_CARD_BENEFITS_MS + BENEFITS_MARGIN_MS) { source.readInventory(program, currentHost, SINGLE_CARD_BENEFITS_MS) }
            } ?: return
        } catch (error: TimeoutCancellationException) {
            DiagnosticLog.i(TAG, "Card inventory for ${program.programId} used its budget; stored cards kept")
            return
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) {
            DiagnosticLog.i(TAG, "Card inventory for ${program.programId} unavailable; stored cards kept")
            return
        } finally {
            if (BuildConfig.DEBUG) DiagnosticLog.i(TAG,
                "Offers card inventory for ${program.programId}: elapsedMs=${elapsed() - started}")
        }
        // The Offers page refreshes the card list only; benefit rows belong to the Benefits page (ADR-0013 page scope).
        applyBenefits(program.programId, read.copy(benefits = emptyMap(), bindingBenefits = emptyMap()), refreshOffersAfterInventory = false)
    }

    private suspend fun runBenefits(program: Program, includeOffers: Boolean, serviceHost: WebViewHost? = null) {
        reportRefreshPhase(program.programId, RefreshPhase.UPDATING_BENEFITS)
        val source = benefitsSource ?: return
        // Sized once, before the read, from the cards stored for the program (ADR-0008, 2026-12-12 clarification). A
        // longer read holds the long-read lane longer, so the size is capped at BenefitsReadBudget.MAX_TOTAL_MS.
        val stored = cards?.observeCards(program.programId)?.first().orEmpty()
        val budgetMs = benefitsBudgetMs(stored.size)
        // Terms are read after every card's progress, for cards whose terms are missing or old (v0.10.0 Phase 5).
        val termsWanted = stored.filter { wantsTerms(it.key) }.mapTo(mutableSetOf()) { it.cardId }
        val read = try {
            lanes.run(program.programId, SyncLanes.Kind.LONG_READ, label = "benefits") {
                val webViewHost = serviceHost ?: host() ?: return@run null
                withTimeout(budgetMs + BENEFITS_MARGIN_MS) { source.read(program, webViewHost, budgetMs, termsWanted) }
            } ?: return
        } catch (_: TimeoutCancellationException) {
            DiagnosticLog.i(TAG, "Benefits read for ${program.programId} used its whole budget; stored benefits kept")
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLog.w(TAG, "Benefits read for ${program.programId} failed: ${e.javaClass.simpleName}")
            return
        }
        applyBenefits(program.programId, read, refreshOffersAfterInventory = includeOffers, offersHost = serviceHost)
    }

    /** A card wants its terms page read when none of its terms is stored, or they were read [TERMS_STALE_MS] ago. */
    private suspend fun wantsTerms(card: CardKey): Boolean {
        val readAt = cards?.termsReadAt(card) ?: return true
        return clock() - readAt >= TERMS_STALE_MS
    }

    /** Writes one benefits read under the program's lock: the card list, then each card that was read. */
    internal suspend fun applyBenefits(programId: String, read: BenefitsRead, refreshOffersAfterInventory: Boolean = true,
        targetCard: CardKey? = null, offersHost: WebViewHost? = null) {
        val repository = cards ?: return
        var postInventoryOffers: Job? = null
        lock(programId).withLock {
            // A read that finished as the program was signed out must not bring its cards back.
            if (sessions.get(programId) == null) {
                DiagnosticLog.i(TAG, "Benefits for $programId dropped: the program was signed out")
                return@withLock
            }
            try {
                val now = clock()
                val readDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                if (targetCard == null) read.cards?.let { repository.applyCardList(programId, it, now) }
                else {
                    // Only complete selector evidence may retire a selected card's old product data.
                    // Never apply the selector globally: other cards are outside this refresh.
                    val bindings = cardBindings(targetCard)
                    val names = buildList {
                        read.cards?.takeIf { it.complete }?.cards?.filter { it.lastDigits == targetCard.cardId }
                            ?.singleOrNull()?.let { add(it.name) }
                        read.inventories.filter { it.programId == programId && it.complete }.forEach { inventory ->
                            inventory.cards.filter { it.bindingHash in bindings }.singleOrNull()?.let { add(it.name) }
                        }
                    }.distinct()
                    names.singleOrNull()?.let { onCardProductRead(targetCard, it, now) }
                }
                // Connection-based programs (ADR-0009): each connection's card list, coverage-scoped.
                val inventories = read.inventories.takeIf { targetCard == null }.orEmpty()
                val outcomes = inventories.map { repository.applyConnectionInventory(it, now) }
                val knownCards = repository.observeCards(programId).first().associateBy { it.key }
                var applied = 0
                suspend fun store(key: CardKey, covered: List<BenefitDraft>, sections: Set<BenefitSection>, sourceName: String?,
                                  partial: List<BenefitDraft> = emptyList()) {
                    if (key !in knownCards || targetCard != null && key != targetCard) return
                    // A card's first read keeps the trackers of a cut page; its tracker sections still count as unread.
                    val first = partial.takeIf { it.isNotEmpty() &&
                        repository.observeBenefits(key).first().none { stored -> stored.section != BenefitSection.LISTED } }.orEmpty()
                    val drafts = covered + first
                    val stores = if (first.isEmpty()) sections else sections + BenefitsRead.TRACKER_SECTIONS
                    if (stores.isEmpty()) return
                    val suppliedProduct = sourceName?.let { CardProducts.match(programId, it) }
                    val savedProduct = CardProducts.match(programId, knownCards.getValue(key).name)
                    // A partial selector cannot replace old-product data while its new name is deferred.
                    if (suppliedProduct != null && savedProduct != null && suppliedProduct.name != savedProduct.name) return
                    // A finished tracker the read could not name takes a name from the card's saved list.
                    val saved = if (BenefitsReader.hasUnnamedFinished(drafts)) {
                        repository.observeBenefits(key).first().filter { it.section == BenefitSection.LISTED }.map { it.title }
                    } else {
                        emptyList()
                    }
                    val named = BenefitsReader.nameFinished(drafts, saved, final = true)
                    val dated = named.map { draft ->
                        BenefitPeriods.parse(draft.periodLabel, readDate)?.let { draft.copy(periodEnd = it.end, periodLength = it.length) } ?: draft
                    }
                    repository.applyCardBenefits(key, assignBenefitKeys(key, dated), now, stores)
                    applied++
                    try {
                        onCardBenefitsStored?.let { observer ->
                            val stored = repository.observeCards(programId).first().first { it.key == key }
                            observer(key, now, stored.benefitsReadGeneration, sections)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        DiagnosticLog.w(TAG, "Benefits for $programId saved; section freshness unavailable")
                    }
                }
                read.benefits.forEach { (digits, drafts) ->
                    if (CardKey.isValidLastDigits(digits)) store(CardKey(programId, digits), drafts, read.sectionsOf(digits),
                        read.cards?.cards?.singleOrNull { it.lastDigits == digits }?.name, read.partialTrackers[digits].orEmpty())
                }
                read.bindingBenefits.forEach { (binding, drafts) ->
                    repository.cardKeyForBinding(programId, binding)?.let { key ->
                        store(key, drafts, BenefitsRead.ALL_SECTIONS, read.inventories.asSequence().flatMap { it.cards.asSequence() }
                            .firstOrNull { it.bindingHash == binding }?.name)
                    }
                }
                // Terms are only added to: a read that skipped them keeps what is stored (v0.10.0 Phase 5).
                var termsStored = 0
                suspend fun storeTerms(key: CardKey, terms: Map<String, String>) {
                    if (terms.isEmpty() || key !in knownCards || targetCard != null && key != targetCard) return
                    repository.applyTerms(key, terms, now)
                    termsStored += terms.size
                }
                read.terms.forEach { (digits, terms) -> if (CardKey.isValidLastDigits(digits)) storeTerms(CardKey(programId, digits), terms) }
                read.bindingTerms.forEach { (binding, terms) -> repository.cardKeyForBinding(programId, binding)?.let { storeTerms(it, terms) } }
                if (termsStored > 0) DiagnosticLog.i(TAG, "Benefits for $programId: terms stored=$termsStored")
                if (read.inventories.isNotEmpty()) {
                    DiagnosticLog.i(TAG, "Benefits for $programId: connections=${read.inventories.size} outcomes=${outcomes.joinToString(",")}")
                }
                DiagnosticLog.i(
                    TAG,
                    "Benefits for $programId: cards=${read.cards?.cards?.size ?: "none"} complete=${read.cards?.complete} " +
                        "applied=$applied failed=${read.failed.size} stop=${read.stop ?: "none"}",
                )
                val offersInventoryReady = when (programId) {
                    "amex" -> targetCard == null && read.cards?.complete == true
                    "chase" -> inventories.zip(outcomes).any { (inventory, outcome) ->
                        inventory.complete && outcome == InventoryOutcome.APPLIED
                    }
                    else -> false
                }
                if (refreshOffersAfterInventory && offersInventoryReady && offersSource?.supports(programId) == true) {
                    // Automatic work: on the run's service window when it has one, never as the user's Offers page pass.
                    postInventoryOffers = refreshOffers(programId, true, RefreshReason.MANUAL, offersHost, page = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w(TAG, "Benefits for $programId not saved: ${e.javaClass.simpleName}, ${read.benefits.size} cards")
            }
        }
        // Retain queued downstream work before the producer ends; never join under the program lock.
        postInventoryOffers?.join()
    }

    /** The background keep-alive only reuses sessions; a saved password is typed with the app open or at the scheduled refresh. */
    private fun maySignIn(programId: String, reason: RefreshReason) =
        reason != RefreshReason.KEEP_ALIVE && canSignInAutomatically(programId)

    private suspend fun isEligible(account: LoyaltyAccount, reason: RefreshReason, now: Long,
        serviceHost: WebViewHost? = null): Boolean {
        fun selected(eligible: Boolean, why: String): Boolean {
            if (reason == RefreshReason.SCHEDULED && BuildConfig.DEBUG) {
                DiagnosticLog.i(TAG, "${account.programId} scheduled selection: $why")
            }
            return eligible
        }
        val automatic = maySignIn(account.programId, reason)
        when (account.status) {
            AccountStatus.CONNECTED -> Unit
            AccountStatus.ERROR -> if (account.lastError?.isSignInStop == true && !automatic) return selected(false, "sign-in-stopped")
            AccountStatus.NEEDS_RECONNECT -> if (!automatic) return selected(false, "sign-in-unavailable")
            AccountStatus.UNSUPPORTED -> return selected(false, "unsupported")
        }
        if (catalog.program(account.programId)?.canSync != true) return selected(false, "unsupported")
        if ((serviceHost ?: host()) == null || (sessions.get(account.programId) == null && !automatic)) return selected(false, "no-session-or-host")
        if (reason == RefreshReason.MANUAL) return true
        // The scheduled refresh updates balances older than its time and tries every failed program once, so a
        // program released by a sign-in flow update is retried here too (ADR-0013).
        if (reason == RefreshReason.SCHEDULED) {
            if (account.status == AccountStatus.ERROR) return selected(true, "issue")
            val updated = account.lastUpdatedEpochMs ?: return selected(true, "never-read")
            val due = updated > now || updated < scheduledBefore(now)
            return selected(due, if (due) "due" else "current")
        }
        val last = account.lastAttemptEpochMs ?: return true
        if (last > now) return true
        return now - last >= waitAfter(account.consecutiveFailures)
    }

    /**
     * Joins a running refresh, except a keep-alive one when this refresh may sign in: the keep-alive never types a
     * password, so the user opening MileStone while it runs replaces it.
     */
    private fun start(programId: String, reason: RefreshReason, includeBenefits: Boolean = true, includeOffers: Boolean = true,
        serviceHost: WebViewHost? = null, mayType: Boolean = true): Job? = synchronized(inFlight) {
        // A sign-in the user started (Add program, a tapped chip) owns the program until it ends; a refresh or its
        // retry never runs beside it, so one password is never submitted twice at once.
        if (connecting[programId]?.isActive == true) return null
        inFlight[programId]?.takeIf { it.isActive }?.let { running ->
            // After a background sign-in sent the password, a user run joins it so the password is sent once; a
            // joining tap makes the user present for it, an app open does not (ADR-0012).
            if (inFlightReason[programId] in BACKGROUND_REASONS && programId in passwordSent) {
                if (reason !in BACKGROUND_REASONS) joinedVisibly += programId
                if (reason == RefreshReason.MANUAL) {
                    joinedByUser += programId
                    onUserJoinedSignIn(programId)
                }
                DiagnosticLog.i(TAG, "$programId $reason refresh joined the background sign-in after its password was sent")
                return running
            }
            if (inFlightReason[programId] != RefreshReason.KEEP_ALIVE || !maySignIn(programId, reason)) return running
            running.cancel()
        }
        _state.update { it + (programId to ProgramSyncState.Syncing) }
        val job = scope.launch(start = CoroutineStart.LAZY) { runFetch(programId, reason, includeBenefits, includeOffers, serviceHost, mayType) }
        if (serviceHost != null) retainDuringActivityStop(job, serviceHost)
        inFlight[programId] = job
        inFlightReason[programId] = reason
        passwordSent -= programId
        joinedByUser -= programId
        joinedVisibly -= programId
        backgroundResults.remove(programId)
        inFlightScope[programId] = buildSet {
            add(WorkKind.BALANCE)
            if (includeBenefits) add(WorkKind.BENEFITS)
            if (includeOffers) add(WorkKind.OFFERS)
        }
        job.invokeOnCompletion {
            synchronized(inFlight) {
                val current = inFlight[programId]
                if (current === job) {
                    inFlight.remove(programId)
                    inFlightReason.remove(programId)
                    passwordSent -= programId
                    joinedByUser -= programId
                    joinedVisibly -= programId
                }
                if (current == null || current === job) {
                    inFlightScope.remove(programId)
                    _state.update { it - programId }
                }
            }
        }
        job.start()
        job
    }

    private suspend fun runFetch(programId: String, reason: RefreshReason, includeBenefits: Boolean, includeOffers: Boolean,
        serviceHost: WebViewHost?, mayType: Boolean = true) {
        val program = catalog.program(programId) ?: return
        endedAfterTimeout -= programId
        val signIn = mayType && maySignIn(programId, reason)
        val previous = accounts.observeAccounts().first().firstOrNull { it.programId == programId }
        val knownSignInRequired = previous?.status == AccountStatus.ERROR && previous.lastError == FailureReason.SignInUnfinished
        // Programs that can finish without a tap go first; one that last needed app approval waits its turn.
        val priority = if (previous?.preferredMethod == com.bendourthe.milestone.sync.mfa.VerificationMethod.APP_APPROVAL.name) 1 else 0
        val runId = java.util.UUID.randomUUID().toString()
        var signedIn = false
        // [admit] is checked once the lane is free; refused, the run keeps [fallback] and never types the password.
        suspend fun signInNow(fallback: SyncResult? = null, admit: (suspend () -> Boolean)? = null): SyncResult =
            signInStep(programId, reason, priority) {
                if (admit != null && fallback != null && !admit()) return@signInStep fallback
                signedIn = true
                DiagnosticLog.i(TAG, "$programId sign-in starting: reason=$reason signIn=true")
                fetch(program, serviceHost ?: host() ?: throw CancellationException("No WebView host"), AUTO_SIGN_IN_TIMEOUT_MS, signIn = true, reason = reason)
            }
        // Reuse live sessions first. Only a definitive signed-out read or a known unfinished sign-in skips that
        // read; a network, renderer or balance timeout does not establish an authentication failure.
        suspend fun readAndSignIn(): SyncResult {
        val skipRead = signIn && (programId in sessionEnded || knownSignInRequired)
        if (skipRead) DiagnosticLog.i(TAG, "Signing $programId in without a session read: its last read did not reach the balance")
        val read = if (sessions.get(programId) != null && !skipRead) {
            lanes.run(programId, SyncLanes.Kind.SESSION_READ) { fetch(program, serviceHost ?: host() ?: throw CancellationException("No WebView host"), FETCH_TIMEOUT_MS, signIn = false, reason = reason) }
        } else {
            null
        }
        when {
            read is SyncResult.Success -> { sessionEnded -= programId }
            read != null && endsSession(read) -> { sessionEnded += programId }
        }
        // The keep-alive signs in only after its own read landed signed out, once per session end, within the daily
        // cap and outside quiet hours; a cancelled attempt records no outcome and later reads as interrupted (ADR-0012).
        if (reason == RefreshReason.KEEP_ALIVE && read != null && endsSession(read) && backgroundSignIn != null) {
            when (backgroundSignIn.decide(programId)) {
                com.bendourthe.milestone.sync.background.BackgroundSignInPolicy.Decision.Allowed -> {
                    // Quiet hours and the run window are checked again at admission: a lane wait can outlast them.
                    var admitted = true
                    val result = signInNow(read) { backgroundSignIn.stillAllowedAtAdmission(programId).also { admitted = it } }
                    if (admitted) backgroundSignIn.finished(programId, result)
                    return result
                }
                com.bendourthe.milestone.sync.background.BackgroundSignInPolicy.Decision.Interrupted ->
                    return SyncResult.Failure(FailureReason.Interrupted)
                is com.bendourthe.milestone.sync.background.BackgroundSignInPolicy.Decision.Refused -> Unit
            }
        }
        return if (signIn && (read == null || needsSignIn(read))) {
            signInNow()
        } else {
            read ?: throw CancellationException("No session")
        }
        }
        // Admission waits are not issuer work. Each fetch is bounded only after acquiring its permit.
        val first = readAndSignIn()
        // A slow page gets one more read in the same run. Never after a sign-in step or a typed password, and the second
        // read cannot sign in, so one run still submits the password at most once (ADR-0012). When it lands signed out
        // and a saved sign-in can fix that later, the tile keeps the timeout and its Retry (owner decision 2026-12-22).
        // The user's own Retry says signed out instead, so it cannot end in the same timeout again and again.
        val result = if (first == SyncResult.Failure(FailureReason.Timeout) && !signedIn && programId !in passwordSent &&
            sessions.get(programId) != null) {
            DiagnosticLog.i(TAG, "$programId read timed out; reading once more without signing in")
            val second = lanes.run(programId, SyncLanes.Kind.SESSION_READ) {
                fetch(program, serviceHost ?: host() ?: throw CancellationException("No WebView host"), FETCH_TIMEOUT_MS, signIn = false, reason = reason)
            }
            if (endsSession(second)) sessionEnded += programId
            if (endsSession(second) && mayType && canSignInAutomatically(programId)) first.also { endedAfterTimeout += programId } else second
        } else {
            first
        }
        if (result is SyncResult.Success) { sessionEnded -= programId }
        lock(programId).withLock {
            try {
                val account = accounts.observeAccounts().first().firstOrNull { it.programId == programId }
                val now = clock()
                val plausible = checkPlausible(result, account?.balance, interactive = false)
                // Counted here, before a quiet miss returns, so a keep-alive read can hold or confirm a drop too.
                val dropConfirmed = result is SyncResult.Success && plausible != result &&
                    heldBalances.check(programId, HeldBalance(result.balance, now, runId)) == HeldBalance.Decision.APPLIED
                val checked = if (dropConfirmed) result else plausible
                if (reason in BACKGROUND_REASONS) backgroundResults[programId] = checked
                // A miss stays quiet only while nobody joined: a user waiting on this run sees its outcome.
                if (account != null && isQuietMiss(reason, checked, signInPaused(programId)) && programId !in joinedVisibly) {
                    DiagnosticLog.i(TAG, "Keep-alive miss for $programId (${if (checked == SyncResult.NeedsReconnect) "signed-out" else (checked as SyncResult.Failure).reason.code}) left the tile unchanged")
                    return@withLock
                }
                if (checked == SyncResult.Failure(FailureReason.Implausible)) {
                    DiagnosticLog.i(TAG, "Implausible read for $programId kept the saved balance")
                }
                if (checked is SyncResult.Success && !dropConfirmed) heldBalances.clear(programId)
                accounts.applySyncResult(programId, checked, now)
                if (checked is SyncResult.Success) {
                    if (dropConfirmed) heldBalances.applied(programId, now)
                    // A sign-in starts a new session, which also ends the background sign-in generation of the old one.
                    if (signedIn || sessions.get(programId) == null) sessions.markConnected(programId, clock()) else sessions.markVerified(programId, clock())
                    if (includeBenefits) startBenefits(program, reason, includeOffers = includeOffers, serviceHost = serviceHost)
                }
                onResult(programId, checked, reason)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DiagnosticLog.w(TAG, "Result for $programId not saved: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun fetch(program: Program, webViewHost: WebViewHost, budget: Long, signIn: Boolean, reason: RefreshReason): SyncResult {
        val started = clock()
        val step = if (signIn) "sign-in" else "session-read"
        DiagnosticLog.i(TAG, "${program.programId} refresh $step started: reason=$reason")
        val result = try {
            // This converts only this fetch's timeout; parent cancellation must propagate unchanged.
            if (signIn) {
                signInWithinDeadline(program, webViewHost, budget, reason)
            } else {
                withTimeoutOrNull(budget) { source.fetch(program, webViewHost, budget, signIn) }
            } ?: SyncResult.Failure(FailureReason.Timeout)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagnosticLog.w(TAG, "Fetch for ${program.programId} failed: ${e.javaClass.simpleName}")
            SyncResult.Failure(FailureReason.Unexpected)
        }
        val outcome = when (result) {
            is SyncResult.Success -> "success"
            is SyncResult.Failure -> result.reason.code
            SyncResult.NeedsReconnect -> "signed-out"
            SyncResult.Unsupported -> "unsupported"
        }
        DiagnosticLog.i(TAG, "${program.programId} refresh $step finished: outcome=$outcome elapsedMs=${(clock() - started).coerceAtLeast(0)}")
        return result
    }

    private class DeadlineExpired : CancellationException("sign-in deadline")

    /**
     * A sign-in bounded by its [SignInDeadline]: active page work has [budget], and a code or approval wait pauses
     * that clock up to the wait's own limit (ADR-0012). Returns null when the deadline expired.
     */
    private suspend fun signInWithinDeadline(program: Program, webViewHost: WebViewHost, budget: Long, reason: RefreshReason): SyncResult? {
        val deadline = SignInDeadline(activeMs = budget, nowMs = elapsed)
        // A background run is never present unless a user tap joined it; the tap itself records presence.
        val context = SignInContext(reason, program.programId, deadline) {
            (reason !in BACKGROUND_REASONS || program.programId in joinedByUser) && presence.isPresent(program.programId)
        }
        return coroutineScope {
            val work = async(context) { source.fetch(program, webViewHost, budget, signIn = true) }
            val watchdog = launch {
                while (!deadline.expired()) delay(deadline.nextCheckMs())
                work.cancel(DeadlineExpired())
            }
            try {
                work.await()
            } catch (e: CancellationException) {
                // Only the watchdog's own cancellation becomes a timeout; a cancelled refresh keeps propagating.
                if (currentCoroutineContext().isActive && deadline.expired()) null else throw e
            } finally {
                watchdog.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "MileStoneSync"

        /** Runs no user started; they never choose app approval unless a user tap joined them (ADR-0012). */
        private val BACKGROUND_REASONS = setOf(RefreshReason.KEEP_ALIVE, RefreshReason.SCHEDULED)
        const val MAX_CONCURRENT_FETCHES = SyncLanes.READ_SLOTS
        const val FETCH_TIMEOUT_MS = 30_000L

        /** Room for a sign-in, a texted code, and the dashboard. */
        const val AUTO_SIGN_IN_TIMEOUT_MS = 180_000L
        const val MIN_INTERVAL_MS = 5 * 60_000L
        const val MAX_BACKOFF_MS = 6 * 60 * 60_000L
        const val MANUAL_REPEAT_WINDOW_MS = 10_000L

        /** A whole benefits read of [cardCount] stored cards (see [BenefitsReadBudget.totalMs]). */
        fun benefitsBudgetMs(cardCount: Int): Long = BenefitsReadBudget.totalMs(cardCount)

        /** A one-card read or a card-list read: the budget of a single card. */
        val SINGLE_CARD_BENEFITS_MS: Long = BenefitsReadBudget.totalMs(1)
        private const val BENEFITS_MARGIN_MS = 5_000L
        /** A card's stored terms older than this are read again by the next Benefits refresh (v0.10.0 Phase 5). */
        const val TERMS_STALE_MS = 30L * 24 * 60 * 60 * 1000

        /**
         * Background session expiry and an incomplete balance read leave saved data and its existing status intact.
         * A due, explicit or genuinely failed data refresh still follows the normal recovery policy.
         */
        /**
         * A keep-alive result nobody asked for leaves the tile as it was (owner decision 2026-12-18), except the
         * sign-in stop that paused automatic sign-in [paused]: that one needs the user, so it shows.
         */
        fun isQuietMiss(reason: RefreshReason, result: SyncResult, paused: Boolean = false): Boolean =
            reason == RefreshReason.KEEP_ALIVE && when (result) {
                SyncResult.NeedsReconnect -> true
                // A sign-in the phone could not open is shown: it may need the user, and nothing else would say so.
                is SyncResult.Failure -> result.reason != FailureReason.VaultUnavailable && !(paused && result.reason.isSignInStop)
                else -> false
            }

        /** Only an observed signed-out page establishes that the session ended. */
        fun endsSession(read: SyncResult): Boolean = read == SyncResult.NeedsReconnect

        /** Network, renderer and parsing failures do not authorize an unnecessary password submission. */
        fun needsSignIn(read: SyncResult): Boolean = read == SyncResult.NeedsReconnect ||
            read is SyncResult.Failure && read.reason in setOf(FailureReason.CodeMissing, FailureReason.VerificationRequired)

        /** How long after the last attempt an automatic refresh may run again. */
        fun waitAfter(consecutiveFailures: Int): Long {
            if (consecutiveFailures <= 0) return MIN_INTERVAL_MS
            val shift = (consecutiveFailures - 1).coerceAtMost(20)
            return (MIN_INTERVAL_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
        }

        /** Headless results that drop to zero or below 10 percent of the stored balance are treated as a bad read. */
        fun checkPlausible(result: SyncResult, storedBalance: Long?, interactive: Boolean): SyncResult {
            if (interactive || result !is SyncResult.Success || storedBalance == null || storedBalance <= 0) return result
            val implausible = result.balance == 0L || result.balance * 10 < storedBalance
            return if (implausible) SyncResult.Failure(FailureReason.Implausible) else result
        }
    }
}
