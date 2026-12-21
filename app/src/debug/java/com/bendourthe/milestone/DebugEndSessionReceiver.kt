package com.bendourthe.milestone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.bendourthe.milestone.sync.webview.SessionProfiles
import com.bendourthe.milestone.sync.webview.WebViewProfileBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug builds only: ends one program's issuer session so the keep-alive's background sign-in can be exercised
 * (ADR-0012). Declared with the DUMP permission, so only the shell can send it. Android delivers a broadcast to a
 * receiver declared in the manifest only when it names the component:
 * `adb shell am broadcast -a com.bendourthe.milestone.debug.END_SESSION -n com.bendourthe.milestone/.DebugEndSessionReceiver --es program <id>`.
 * It erases the program's cookies and site storage and keeps MileStone's session record, so the next keep-alive
 * read lands on the sign-in page exactly as when the issuer ends a session.
 */
class DebugEndSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val container = (context.applicationContext as MileStoneApplication).container
        val programId = intent.getStringExtra(EXTRA_PROGRAM)?.takeIf { container.catalog.program(it) != null }
        if (programId == null) {
            DiagnosticLog.w(TAG, "Debug end-session ignored: unknown program")
            return
        }
        val pending = goAsync()
        container.scope.launch(Dispatchers.Main) {
            try {
                val backend = WebViewProfileBackend()
                val profile = SessionProfiles.profileName(programId)
                // WebView throws instead of returning null when asked for a profile that was never created.
                if (profile in backend.profileNames()) {
                    backend.clearProfileData(profile)
                    DiagnosticLog.i(TAG, "$programId debug end-session: cookies and site storage erased")
                } else {
                    DiagnosticLog.i(TAG, "$programId debug end-session: no session profile to erase")
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "com.bendourthe.milestone.debug.END_SESSION"
        const val EXTRA_PROGRAM = "program"
        private const val TAG = "MileStoneSync"
    }
}
