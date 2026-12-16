package com.bendourthe.milestone.sync.background

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.MileStoneApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs one user-started sign-in that may need an app approval, on a window this service owns (ADR-0012, D5). The user
 * leaves MileStone to approve in the issuer's app; an Activity-owned WebView would be cancelled at that moment, so this
 * sign-in lives here until the account page appears, the approval window ends, or the user taps Cancel.
 */
class ApprovalSignInService : Service() {
    private val container get() = (application as MileStoneApplication).container
    private var task: Job? = null
    private var programId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requested = intent?.getStringExtra(EXTRA_PROGRAM_ID)?.takeIf { it.isNotBlank() }
        if (intent?.action == ACTION_CANCEL) {
            if (requested == programId) task?.cancel()
            if (task?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        // Every startForegroundService call must be answered with startForeground, even one this service ignores (a
        // second Approve tap while a sign-in runs); otherwise Android ends the process a few seconds later.
        startForeground(Notifications.APPROVAL_SIGN_IN_ID, Notifications.refreshing(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (requested == null || task?.isActive == true) {
            if (task?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        programId = requested
        task = container.scope.launch(Dispatchers.Main.immediate) {
            try {
                container.vaultReady()
                VirtualDisplayWebViewHost(this@ApprovalSignInService).withSharedDisplay { host ->
                    container.syncManager.connect(requested, serviceHost = host)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DiagnosticLog.w("MileStoneSync", "Approval sign-in for $requested stopped: ${error.javaClass.simpleName}")
            } finally {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        task?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        task?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val ACTION_CANCEL = "com.bendourthe.milestone.action.CANCEL_APPROVAL_SIGN_IN"
        private const val EXTRA_PROGRAM_ID = "programId"

        /** Records the tap as presence, then starts the sign-in. Opening or resuming the app never calls this. */
        fun start(context: Context, programId: String) {
            (context.applicationContext as MileStoneApplication).container.approvalPresence.recordTap(programId)
            context.startForegroundService(Intent(context, ApprovalSignInService::class.java).putExtra(EXTRA_PROGRAM_ID, programId))
        }

        fun cancel(context: Context, programId: String) {
            context.startService(Intent(context, ApprovalSignInService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_PROGRAM_ID, programId))
        }
    }
}
