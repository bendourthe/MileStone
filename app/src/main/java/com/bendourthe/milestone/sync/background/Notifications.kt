package com.bendourthe.milestone.sync.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.bendourthe.milestone.R
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.stageLabel
import com.bendourthe.milestone.sync.offerCompletionFraction
import com.bendourthe.milestone.sync.RefreshProgress
import com.bendourthe.milestone.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID

/** The quiet "refreshing" notification and the per-program "needs you" notification. Neither shows a balance. */
object Notifications {
    const val REFRESHING_ID = 1
    const val MANUAL_OFFERS_ID = 2
    // 3 and 4 are the Programs and Benefits page-refresh notices.
    const val APPROVAL_SIGN_IN_ID = 6
    // Owner rule 2026-12-19: a refresh shows its icon in the status bar, and the app never plays a sound. Pixel hides
    // the status bar icon of low-importance notifications, so these channels use default importance with no sound.
    // Android fixes a channel's importance and sound at creation, so changed channels get new ids and the old ones go.
    private const val MANUAL_OFFERS_CHANNEL = "offers_refresh_status"
    private const val PAGE_REFRESH_CHANNEL = "page_refresh_status"
    // Owner rule 2026-12-22: every refresh shows its icon, the background ones too (it was IMPORTANCE_MIN, never shown).
    private const val REFRESH_CHANNEL = "background_refresh_status"
    private const val NEEDS_YOU_CHANNEL = "sign_in_needed_silent"
    private const val TEXT_CODE_CHANNEL = "sign_in_code_notice"
    private val RETIRED_CHANNELS = listOf("manual_offers_refresh", "manual_page_refresh",
        "manual_offers_refresh_alert", "manual_page_refresh_alert", "needs_you", "background_refresh")

    /** Android 12 and later hold a service notice back up to 10 s; earlier versions show it at once already. */
    private fun Notification.Builder.showServiceNoticeAtOnce(): Notification.Builder = apply {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
    }

    /** No sound and no vibration on [channel]; the app never makes a sound (owner rule 2026-12-19). */
    internal fun soundless(channel: NotificationChannel): NotificationChannel = channel.apply {
        setSound(null, null)
        enableVibration(false)
    }
    private val trackedPages = mutableSetOf<RefreshPage>()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            soundless(NotificationChannel(REFRESH_CHANNEL, "Background refresh", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shown while MileStone refreshes or checks your programs in the background"
                setShowBadge(false)
            }),
        )
        RETIRED_CHANNELS.forEach(manager::deleteNotificationChannel)
        manager.createNotificationChannel(
            soundless(NotificationChannel(MANUAL_OFFERS_CHANNEL, "Offers refresh", NotificationManager.IMPORTANCE_DEFAULT)),
        )
        manager.createNotificationChannel(
            soundless(NotificationChannel(PAGE_REFRESH_CHANNEL, "Manual refresh", NotificationManager.IMPORTANCE_DEFAULT)),
        )
        manager.createNotificationChannel(
            soundless(NotificationChannel(NEEDS_YOU_CHANNEL, "Sign-in needed", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A program needs you to finish signing in"
            }),
        )
        manager.createNotificationChannel(
            soundless(NotificationChannel(TEXT_CODE_CHANNEL, "Sign-in codes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A program texted a code because a MileStone refresh was signing in"
            }),
        )
    }

    /**
     * The background service's notice: a scheduled refresh (nightly, or the app-open catch-up), or a keep-alive round
     * that checks sign-ins. Shown at once, since Android otherwise delays a service notice by up to 10 s and a short
     * round would end unseen (owner rule 2026-12-22: every refresh is visible).
     */
    fun refreshing(context: Context, scheduled: Boolean = false): Notification =
        Notification.Builder(context, REFRESH_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (scheduled) "MileStone is refreshing programs" else "MileStone is checking your programs' sign-ins")
            .setCategory(Notification.CATEGORY_PROGRESS)
            .showServiceNoticeAtOnce()
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()

    private fun offerProgressCard(progress: RefreshProgress?): String? = progress?.cardLabel?.let { name ->
        progress.programId?.let { CardProducts.match(it, name)?.name }
    }

    /** The notification id of a page refresh; the Offers page keeps its earlier id. */
    internal fun pageNotificationId(page: RefreshPage): Int = when (page) {
        RefreshPage.PROGRAMS -> 3
        RefreshPage.BENEFITS -> 4
        RefreshPage.OFFERS -> MANUAL_OFFERS_ID
    }

    /** The ongoing notification of a page refresh the page refresh service owns, with its Stop action (ADR-0013, D2). */
    internal fun refreshingPage(context: Context, page: RefreshPage, stopId: String, progress: RefreshProgress?): Notification {
        val id = pageNotificationId(page)
        val stop = PendingIntent.getService(context, stopId.hashCode(), ManualPageRefreshService.stopIntent(context, page, stopId),
            PendingIntent.FLAG_IMMUTABLE)
        val dismiss = PendingIntent.getService(context, stopId.hashCode() + 1,
            ManualPageRefreshService.dismissIntent(context, page, stopId), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stage = progress?.stageLabel(page) ?: "Starting refresh"
        val builder = Notification.Builder(context, if (page == RefreshPage.OFFERS) MANUAL_OFFERS_CHANNEL else PAGE_REFRESH_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setDeleteIntent(dismiss)
            .setShowWhen(false)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            // A progress category keeps Android's notification organizer from filing the refresh as a silent
            // "Suggested" item (owner report 2026-12-22: a Programs refresh showed no status bar icon).
            .setCategory(Notification.CATEGORY_PROGRESS)
            .showServiceNoticeAtOnce()
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
        if (page != RefreshPage.OFFERS) return builder
            .setContentTitle(if (page == RefreshPage.PROGRAMS) "MileStone is refreshing programs" else "MileStone is refreshing benefits")
            .setContentText(stage)
            .setStyle(Notification.BigTextStyle().bigText(stage))
            .setProgress(0, 0, true)
            .build()
        val program = if (progress?.programId == "chase") "Chase" else null
        val card = offerProgressCard(progress)
        val fraction = progress?.offerPassFraction() ?: progress.offerCompletionFraction()
        return builder
            .setContentTitle("MileStone is refreshing offers")
            .setStyle(Notification.BigTextStyle()
                .setBigContentTitle(listOfNotNull(program, card?.removePrefix("$program ")).distinct().joinToString(" \u00B7 ").ifEmpty { null })
                .bigText(stage))
            .setProgress(if (fraction == null) 0 else 100, ((fraction ?: 0f) * 100).toInt(), fraction == null)
            .build()
    }

    internal suspend fun trackPageRefresh(
        context: Context,
        page: RefreshPage,
        progress: Flow<Map<RefreshPage, RefreshProgress>>,
        stop: () -> Unit,
        refresh: suspend () -> Unit,
    ) = withContext(Dispatchers.Main.immediate) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (page == RefreshPage.OFFERS || !manager.areNotificationsEnabled()) {
            refresh()
            return@withContext
        }
        if (!trackedPages.add(page)) return@withContext
        val title = when (page) {
            RefreshPage.PROGRAMS -> "Programs refresh"
            RefreshPage.BENEFITS -> "Benefits refresh"
            RefreshPage.OFFERS -> error("Offers has a service notification")
        }
        val id = pageNotificationId(page)
        val action = "${context.packageName}.REFRESH_NOTICE.${UUID.randomUUID()}"
        val dismissAction = "$action.DISMISS"
        var dismissed = false
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    dismissAction -> {
                        dismissed = true
                        manager.cancel(id)
                    }
                    action -> stop()
                }
            }
        }
        val filter = IntentFilter(action).apply { addAction(dismissAction) }
        try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (error: SecurityException) {
            trackedPages.remove(page)
            refresh()
            return@withContext
        }
        val observer = launch {
            fun noticeAction(name: String) = PendingIntent.getBroadcast(context, id,
                Intent(name).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
            val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            val dismiss = noticeAction(dismissAction)
            val stopAction = noticeAction(action)
            progress.map { it[page]?.stageLabel(page) }.distinctUntilChanged().collect { stage ->
                if (stage != null && !dismissed) {
                    manager.notify(id, Notification.Builder(context, PAGE_REFRESH_CHANNEL)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setCategory(Notification.CATEGORY_PROGRESS)
                        .setContentTitle(title)
                        .setContentText(stage)
                        .setStyle(Notification.BigTextStyle().bigText(stage))
                        .setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setShowWhen(false)
                        .setOnlyAlertOnce(true)
                        .setContentIntent(open)
                        .setDeleteIntent(dismiss)
                        .setProgress(0, 0, true)
                        .addAction(Notification.Action.Builder(null, "Stop", stopAction).build())
                        .build())
                }
            }
        }
        try {
            refresh()
        } finally {
            observer.cancel()
            trackedPages.remove(page)
            context.unregisterReceiver(receiver)
            manager.cancel(id)
        }
    }

    fun needsYou(context: Context, program: Program) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(
            context, program.programId.hashCode(),
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_SIGN_IN)
                .putExtra(MainActivity.EXTRA_PROGRAM_ID, program.programId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, NEEDS_YOU_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${program.displayName} needs you")
            .setContentText("Tap to finish signing in. MileStone keeps it connected afterward.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(needsYouId(program.programId), notification)
    }

    /**
     * Owner rule 2026-12-21: a code text a MileStone refresh triggered is announced as MileStone's, so it is not
     * mistaken for someone else signing in. Posted only during MileStone's own sign-ins; silent, private on the lock
     * screen, with the time shown; one per program, replaced by the next.
     */
    fun textCodeFromMileStone(context: Context, program: com.bendourthe.milestone.sync.mfa.TextCodeProgram) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val open = PendingIntent.getActivity(context, textCodeId(program.id),
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val (title, text) = textCodeNotice(program.name)
        val notification = Notification.Builder(context, TEXT_CODE_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setShowWhen(true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(textCodeId(program.id), notification)
    }

    /** The notice's title and text; names the program only, never a code. */
    internal fun textCodeNotice(program: String): Pair<String, String> =
        "MileStone requested this $program code" to
            "MileStone was refreshing $program and signing in for you when this code was sent. You don't need to do anything."

    private fun textCodeId(programId: String) = 2000 + (programId.hashCode() and 0xFFFF)

    fun clearNeedsYou(context: Context, programId: String) {
        context.getSystemService(NotificationManager::class.java).cancel(needsYouId(programId))
    }

    const val ACTION_SIGN_IN = "com.bendourthe.milestone.action.SIGN_IN"

    private fun needsYouId(programId: String) = 1000 + (programId.hashCode() and 0xFFFF)
}
