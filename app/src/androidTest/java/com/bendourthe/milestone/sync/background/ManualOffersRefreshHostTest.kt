package com.bendourthe.milestone.sync.background

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshPhase
import com.bendourthe.milestone.sync.RefreshProgress
import com.bendourthe.milestone.sync.RefreshTarget
import com.bendourthe.milestone.sync.stageLabel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume

@RunWith(AndroidJUnit4::class)
class ManualOffersRefreshHostTest {
    @Test fun ongoingNotificationShowsProgressAndAnAppOwnedStopAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val progress = RefreshProgress(RefreshTarget(), 0, 1, programId = "chase", phase = RefreshPhase.CHECKING_OFFERS,
            cardLabel = "Chase Sapphire Reserve")
        val notification = Notifications.refreshingPage(context, RefreshPage.OFFERS, "manual-refresh-test", progress)
        val stop = notification.actions.single()
        assertEquals("MileStone is refreshing offers", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Chase \u00B7 Sapphire Reserve", notification.extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString())
        assertEquals(null, notification.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(progress.stageLabel(RefreshPage.OFFERS), notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val dismiss = requireNotNull(notification.deleteIntent)
        assertEquals(context.packageName, dismiss.creatorPackage)
        assertTrue(dismiss.isImmutable)
        assertNotEquals(stop.actionIntent, dismiss)
        assertEquals(Notification.FLAG_ONGOING_EVENT, notification.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals("Stop", stop.title.toString())
        assertEquals(context.packageName, stop.actionIntent.creatorPackage)
        assertTrue(stop.actionIntent.isImmutable)
    }

    @Test fun benefitsRefreshInTheServiceShowsAnOngoingNotificationWithStop() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val notification = Notifications.refreshingPage(context, RefreshPage.BENEFITS, "page-refresh-test", null)
        assertEquals("MileStone is refreshing benefits", notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        assertEquals("Starting refresh", notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        assertEquals(Notification.FLAG_ONGOING_EVENT, notification.flags and Notification.FLAG_ONGOING_EVENT)
        val stop = notification.actions.single()
        assertEquals("Stop", stop.title.toString())
        assertTrue(stop.actionIntent.isImmutable)
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun dismissedBenefitsProgressStaysHiddenWhileTheRefreshKeepsUpdating() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val manager = context.getSystemService(NotificationManager::class.java)
        val page = RefreshPage.BENEFITS
        val initial = RefreshProgress(RefreshTarget(), 0, 1)
        val stages = MutableStateFlow(mapOf(page to initial))
        val finished = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val refresh = launch {
            Notifications.trackPageRefresh(context, page, stages, { stopped.complete(Unit) }) {
                finished.await()
            }
        }
        fun notice() = manager.activeNotifications.firstOrNull {
            it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "Benefits refresh"
        }
        suspend fun stage(label: String) = withTimeout(5_000) {
            var item = notice()
            while (item?.notification?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() != label) {
                delay(50)
                item = notice()
            }
            requireNotNull(item)
        }
        try {
            stage("Connecting")
            stages.value = mapOf(page to initial.copy(phase = RefreshPhase.UPDATING_BENEFITS))
            val current = stage("Opening benefits")
            // Deliver the same callback Android sends after the user removes this notification.
            val dismissed = CompletableDeferred<Unit>()
            requireNotNull(current.notification.deleteIntent).send(0, { _, _, _, _, _ -> dismissed.complete(Unit) }, null)
            withTimeout(5_000) { dismissed.await() }
            withTimeout(5_000) { while (notice() != null) delay(25) }
            stages.value = mapOf(page to initial.copy(phase = RefreshPhase.CHECKING_OFFERS))
            delay(350)
            assertEquals(null, notice())
            assertTrue(refresh.isActive)
            assertTrue(!stopped.isCompleted)
        } finally {
            finished.complete(Unit)
            refresh.join()
        }
    }

    @Test fun sharedWindowRendersSeparateDocumentsAfterActivityStops() = runBlocking {
        ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
            val host = VirtualDisplayWebViewHost(ApplicationProvider.getApplicationContext())
            host.withSharedDisplay { shared ->
                shared.withAttachedWebView { action ->
                    action.settings.javaScriptEnabled = true
                    action.loadData("<title>Action</title>", "text/html", "UTF-8")
                    assertEquals("\"Action\"", title(action))
                    withContext(Dispatchers.IO) { activity.moveToState(Lifecycle.State.CREATED) }
                    shared.withAttachedWebView { confirmation ->
                        confirmation.settings.javaScriptEnabled = true
                        confirmation.loadData("<title>Confirmation</title>", "text/html", "UTF-8")
                        assertEquals("\"Confirmation\"", title(confirmation))
                        assertEquals("\"Action\"", title(action))
                        assertEquals(action.display.displayId, confirmation.display.displayId)
                        assertNotEquals(action, confirmation)
                    }
                    assertEquals("\"Action\"", title(action))
                }
            }
        }
    }

    private suspend fun title(view: WebView): String = withTimeout(15_000) {
        var result = "\"\""
        while (result == "\"\"" || result == "null") {
            result = suspendCancellableCoroutine { continuation ->
                view.evaluateJavascript("document.title") {
                    if (continuation.isActive) continuation.resume(it)
                }
            }
            if (result == "\"\"" || result == "null") delay(20)
        }
        result
    }
}
