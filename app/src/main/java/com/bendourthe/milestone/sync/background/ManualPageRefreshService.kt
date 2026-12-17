package com.bendourthe.milestone.sync.background

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.MileStoneApplication
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.sync.PendingPageRefresh
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshTarget
import com.bendourthe.milestone.sync.WebViewHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Owns user-confirmed page refreshes (Programs, Benefits, Offers, or one card) independently of the Activity window, so
 * leaving MileStone does not stop them (ADR-0013, D2). Pages started while it runs share its window; Stop on a page
 * stops only that page's work. Each running page keeps a [PendingPageRefresh] record until it finishes or is stopped,
 * so a refresh the process ended during can be continued.
 */
class ManualPageRefreshService : Service() {
    private val container get() = (application as MileStoneApplication).container

    private class PageTask(val stopId: String, val job: Job) {
        var dismissed = false
        var stoppedByUser = false
        var notification: Notification? = null
    }

    /** One shared window while any page runs; [closing] once it has stopped accepting pages. */
    private class Session(val host: CompletableDeferred<WebViewHost>, var job: Job? = null, var closing: Boolean = false)

    // Touched only on the main thread.
    private val tasks = mutableMapOf<RefreshPage, PageTask>()
    private var session: Session? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val page = intent?.getStringExtra(EXTRA_PAGE)?.let { name -> RefreshPage.entries.firstOrNull { it.name == name } }
            ?: RefreshPage.OFFERS
        val running = tasks[page]
        val stopId = intent?.getStringExtra(EXTRA_STOP_ID)
        when (intent?.action) {
            ACTION_DISMISS_NOTIFICATION -> {
                if (running != null && running.stopId == stopId) running.dismissed = true
                stopIfIdle()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                if (running != null && running.stopId == stopId && running.job.isActive) stopPage(page, running)
                stopIfIdle()
                return START_NOT_STICKY
            }
        }
        if (running?.job?.isActive == true) return START_NOT_STICKY

        val programId = intent?.getStringExtra(EXTRA_PROGRAM_ID)?.takeIf { it.isNotBlank() }
        val card = intent?.getStringExtra(EXTRA_CARD_ID)?.takeIf { it.isNotBlank() && programId != null }
            ?.let { runCatching { CardKey(requireNotNull(programId), it) }.getOrNull() }
        val target = RefreshTarget(programId = programId, card = card)
        val only = intent?.getStringArrayExtra(EXTRA_ONLY)?.toSet()
        val skipCardInventory = intent?.getBooleanExtra(EXTRA_SKIP_CARD_INVENTORY, false) == true
        val newStopId = UUID.randomUUID().toString()
        val first = Notifications.refreshingPage(this, page, newStopId, null)
        startForeground(Notifications.pageNotificationId(page), first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        // Lazy, so the page is registered before the shared window checks whether any page still runs.
        val job = container.scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            runPage(page, target, only, skipCardInventory, newStopId)
        }
        tasks[page] = PageTask(newStopId, job).also { it.notification = first }
        job.start()
        return START_NOT_STICKY
    }

    private suspend fun runPage(page: RefreshPage, target: RefreshTarget, only: Set<String>?, skipCardInventory: Boolean, stopId: String) {
        val sync = container.syncManager
        val pending = container.pendingRefreshes
        try {
            val skip = container.preparePageRefresh(page, target)
            val programs = sync.refreshProgramIds(page, target).filter { it !in skip && (only == null || it in only) }
            if (target.card == null) pending.start(PendingPageRefresh(page, target, programs))
            val host = sharedHost()
            if (page == RefreshPage.OFFERS) container.manualOffersHost = host
            coroutineScope {
                val notification = launch {
                    sync.refreshProgress.map { it[page] }.distinctUntilChanged().collect { progress ->
                        val task = tasks[page]?.takeIf { it.stopId == stopId } ?: return@collect
                        val built = Notifications.refreshingPage(this@ManualPageRefreshService, page, stopId, progress)
                        task.notification = built
                        if (!task.dismissed) getSystemService(NotificationManager::class.java).notify(Notifications.pageNotificationId(page), built)
                    }
                }
                try {
                    sync.refreshServicePage(page, host, target, skip, only, skipCardInventory) { id ->
                        if (target.card == null) pending.markDone(page, id)
                    }.join()
                } finally {
                    notification.cancel()
                }
            }
            // A refresh that ran to its end leaves nothing to continue.
            pending.clear(page)
        } catch (cancelled: CancellationException) {
            // Stop is the user's choice and clears the record; a process end or a time-out keeps it to continue later.
            if (tasks[page]?.takeIf { it.stopId == stopId }?.stoppedByUser == true) withContext(NonCancellable) { pending.clear(page) }
            throw cancelled
        } catch (error: Exception) {
            DiagnosticLog.w("MileStoneSync", "${page.name} refresh service stopped: ${error.javaClass.simpleName}")
        } finally {
            if (page == RefreshPage.OFFERS) container.manualOffersHost = null
            withContext(NonCancellable + Dispatchers.Main.immediate) { finishPage(page, stopId) }
        }
    }

    /** The shared window, opened by the first page and kept while any page runs. */
    private suspend fun sharedHost(): WebViewHost {
        while (true) {
            val current = session
            if (current == null) return openSession().host.await()
            if (!current.closing) return current.host.await()
            current.job?.join()
        }
    }

    private fun openSession(): Session {
        val created = Session(CompletableDeferred())
        session = created
        created.job = container.scope.launch(Dispatchers.Main.immediate) {
            try {
                VirtualDisplayWebViewHost(this@ManualPageRefreshService).withSharedDisplay { host ->
                    created.host.complete(host)
                    while (true) {
                        val active = tasks.values.map { it.job }.filter { it.isActive }
                        if (active.isEmpty()) break
                        active.joinAll()
                    }
                    created.closing = true
                    // Work this window started that no page still awaits stops before the window closes.
                    container.syncManager.cancelServiceWork(host)
                    withContext(NonCancellable) { container.syncManager.awaitServiceWork(host) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                created.host.completeExceptionally(error)
                DiagnosticLog.w("MileStoneSync", "Refresh window closed: ${error.javaClass.simpleName}")
            } finally {
                created.closing = true
                if (session === created) session = null
                stopIfIdle()
            }
        }
        return created
    }

    private fun finishPage(page: RefreshPage, stopId: String) {
        val task = tasks[page]?.takeIf { it.stopId == stopId } ?: return
        tasks.remove(page)
        // Keep the service in the foreground on a page that still runs, before removing this page's notice.
        tasks.entries.firstOrNull { it.value.job.isActive }?.let { (other, otherTask) ->
            otherTask.notification?.let { startForeground(Notifications.pageNotificationId(other), it, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }
        }
        getSystemService(NotificationManager::class.java).cancel(Notifications.pageNotificationId(page))
        if (task.stoppedByUser) DiagnosticLog.i("MileStoneSync", "${page.name} refresh stopped by the user")
        stopIfIdle()
    }

    private fun stopPage(page: RefreshPage, task: PageTask) {
        task.stoppedByUser = true
        if (page == RefreshPage.OFFERS) container.manualOffersHost = null
        container.syncManager.cancelPage(page)
        task.job.cancel()
    }

    private fun stopIfIdle() {
        if (tasks.values.none { it.job.isActive } && session == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android ended the time allowed; the pending records stay, so the user can continue later.
        tasks.forEach { (page, task) ->
            if (page == RefreshPage.OFFERS) container.manualOffersHost = null
            container.syncManager.cancelPage(page)
            task.job.cancel()
        }
        stopSelf()
    }

    override fun onDestroy() {
        tasks.forEach { (page, task) -> if (task.job.isActive) { container.syncManager.cancelPage(page); task.job.cancel() } }
        container.manualOffersHost = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "com.bendourthe.milestone.action.STOP_PAGE_REFRESH"
        private const val ACTION_DISMISS_NOTIFICATION = "com.bendourthe.milestone.action.DISMISS_PAGE_REFRESH"
        private const val EXTRA_STOP_ID = "stopId"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_PROGRAM_ID = "programId"
        private const val EXTRA_CARD_ID = "cardId"
        private const val EXTRA_ONLY = "only"
        private const val EXTRA_SKIP_CARD_INVENTORY = "skipCardInventory"

        internal fun stopIntent(context: Context, page: RefreshPage, stopId: String) =
            Intent(context, ManualPageRefreshService::class.java).setAction(ACTION_STOP)
                .putExtra(EXTRA_PAGE, page.name).putExtra(EXTRA_STOP_ID, stopId)

        internal fun dismissIntent(context: Context, page: RefreshPage, stopId: String) =
            Intent(context, ManualPageRefreshService::class.java).setAction(ACTION_DISMISS_NOTIFICATION)
                .putExtra(EXTRA_PAGE, page.name).putExtra(EXTRA_STOP_ID, stopId)

        /**
         * Starts [page]'s refresh in the service; false when Android does not allow it, and the caller then runs the
         * refresh in the activity. [only] limits it to those programs, to continue an unfinished refresh.
         */
        internal fun start(context: Context, page: RefreshPage, target: RefreshTarget = RefreshTarget(),
            only: Collection<String>? = null, skipCardInventory: Boolean = false): Boolean {
            try {
                val intent = Intent(context, ManualPageRefreshService::class.java).apply {
                    putExtra(EXTRA_PAGE, page.name)
                    target.programId?.let { putExtra(EXTRA_PROGRAM_ID, it) }
                    target.card?.let { putExtra(EXTRA_CARD_ID, it.cardId) }
                    only?.let { putExtra(EXTRA_ONLY, it.toTypedArray()) }
                    if (skipCardInventory) putExtra(EXTRA_SKIP_CARD_INVENTORY, true)
                }
                context.startForegroundService(intent)
                return true
            } catch (error: IllegalStateException) {
                if (Build.VERSION.SDK_INT < 31 || error !is ForegroundServiceStartNotAllowedException) throw error
                DiagnosticLog.i("MileStoneSync", "Android did not allow starting the page refresh service")
                return false
            }
        }
    }
}
