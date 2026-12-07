package com.bendourthe.milestone.sync.background

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.MileStoneApplication
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID

/** Owns a user-confirmed Offers refresh independently of the Activity window. */
class ManualOffersRefreshService : Service() {
    private val container get() = (application as MileStoneApplication).container
    private var task: Job? = null
    private var stopToken: String? = null
    private var notificationDismissed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS_NOTIFICATION) {
            if (stopToken == intent.getStringExtra(EXTRA_STOP_TOKEN)) notificationDismissed = true
            if (task == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            if (task?.isActive == true && stopToken == intent.getStringExtra(EXTRA_STOP_TOKEN)) stopRefresh()
            if (task?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        if (task?.isCompleted == false) return START_NOT_STICKY

        val token = UUID.randomUUID().toString()
        stopToken = token
        notificationDismissed = false
        val target = RefreshTarget(programId = intent?.getStringExtra(EXTRA_PROGRAM_ID)?.takeIf { it.isNotBlank() })
        val skipCardInventory = intent?.getBooleanExtra(EXTRA_SKIP_CARD_INVENTORY, false) == true
        startForeground(Notifications.MANUAL_OFFERS_ID, Notifications.refreshingOffers(this, token, null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        task = container.scope.launch(Dispatchers.Main.immediate) {
            try {
                container.vaultReady()
                val sync = container.syncManager
                sync.refreshProgramIds(RefreshPage.OFFERS, target).forEach { container.vault.unblock(it) }
                VirtualDisplayWebViewHost(this@ManualOffersRefreshService).withSharedDisplay { host ->
                    container.manualOffersHost = host
                    coroutineScope {
                        val notification = launch {
                            sync.refreshProgress.map { it[RefreshPage.OFFERS] }
                                .distinctUntilChanged().collect { progress ->
                                    if (!notificationDismissed) Notifications.updateRefreshingOffers(this@ManualOffersRefreshService, token, progress)
                                }
                        }
                        val refresh = sync.refreshServiceOffers(host, target, skipCardInventory)
                        try {
                            refresh.join()
                        } finally {
                            container.manualOffersHost = null
                            notification.cancel()
                            sync.cancelServiceOffers()
                            withContext(NonCancellable) { sync.awaitServiceOffersCleanup() }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DiagnosticLog.w("MileStoneSync", "Offers refresh service stopped: ${error.javaClass.simpleName}")
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopRefresh() {
        // Invalidate action admission before canceling any issuer jobs.
        container.manualOffersHost = null
        task?.cancel()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopRefresh()
        stopSelf()
    }

    override fun onDestroy() {
        if (task?.isActive == true) stopRefresh()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "com.bendourthe.milestone.action.STOP_OFFERS_REFRESH"
        private const val ACTION_DISMISS_NOTIFICATION = "com.bendourthe.milestone.action.DISMISS_OFFERS_PROGRESS"
        private const val EXTRA_STOP_TOKEN = "stopToken"
        private const val EXTRA_PROGRAM_ID = "programId"
        private const val EXTRA_SKIP_CARD_INVENTORY = "skipCardInventory"

        internal fun stopIntent(context: Context, token: String) =
            Intent(context, ManualOffersRefreshService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_STOP_TOKEN, token)

        internal fun dismissIntent(context: Context, token: String) =
            Intent(context, ManualOffersRefreshService::class.java).setAction(ACTION_DISMISS_NOTIFICATION)
                .putExtra(EXTRA_STOP_TOKEN, token)

        internal fun start(context: Context, programId: String? = null, skipCardInventory: Boolean = false): Boolean {
            try {
                val intent = Intent(context, ManualOffersRefreshService::class.java).apply {
                    if (!programId.isNullOrBlank()) putExtra(EXTRA_PROGRAM_ID, programId)
                    if (skipCardInventory) putExtra(EXTRA_SKIP_CARD_INVENTORY, true)
                }
                context.startForegroundService(intent)
                return true
            } catch (error: IllegalStateException) {
                if (Build.VERSION.SDK_INT < 31 || error !is ForegroundServiceStartNotAllowedException) throw error
                DiagnosticLog.i("MileStoneSync", "Android did not allow starting the Offers refresh service")
                return false
            }
        }
    }
}
