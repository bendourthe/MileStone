package com.bendourthe.milestone.sync

import android.os.SystemClock
import com.bendourthe.milestone.DiagnosticLog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/** Decides when coming back to MileStone counts as opening it afresh; lives as long as the process. */
class ReturnTracker(private val clock: () -> Long = SystemClock::elapsedRealtime, private val awayMs: Long = AWAY_MS) {
    private var leftAt: Long? = null

    fun left() {
        leftAt = clock()
    }

    /** True on the first start of the process and after at least [awayMs] away from the screen. */
    fun isFreshOpen(): Boolean = leftAt?.let { clock() - it >= awayMs } ?: true

    companion object {
        const val AWAY_MS = 15 * 60_000L
    }
}

/**
 * Refreshes each time the app comes on screen and stops screen-owned headless work when it leaves the screen.
 * A sign-in a service owns, such as an approval wait while the user is in the issuer's app, keeps running:
 * [cancelHeadless] skips it, and the return refresh skips a program that is still connecting.
 */
class ForegroundSyncObserver(
    private val host: WebViewHost,
    private val setHost: (WebViewHost?) -> Unit,
    private val returns: ReturnTracker,
    /** [freshOpen] asks for a summary of the programs that could not reconnect. */
    private val refreshAll: (freshOpen: Boolean) -> Unit,
    /** Cancels work that needs the activity's display; work a service owns continues. */
    private val cancelHeadless: () -> Unit,
    private val deviceUnlocked: () -> Boolean = { true },
) : LifecycleEventObserver {
    private var refreshedThisVisit = false
    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> {
                if (refreshedThisVisit || !deviceUnlocked()) return
                refreshedThisVisit = true
                setHost(host)
                try {
                    refreshAll(returns.isFreshOpen())
                } catch (e: Exception) {
                    DiagnosticLog.w(TAG, "Foreground refresh did not start: ${e.javaClass.simpleName}")
                }
            }
            Lifecycle.Event.ON_STOP -> {
                refreshedThisVisit = false
                returns.left()
                cancelHeadless()
                setHost(null)
            }
            else -> Unit
        }
    }

    private companion object {
        const val TAG = "MileStoneSync"
    }
}
