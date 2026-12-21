package com.bendourthe.milestone.sync

/**
 * Presence from explicit taps, with limits on app-approval pushes (ADR-0012, D5). Only a tap on "Approve sign-in" (or,
 * from Phase 7, Retry then Continue) is recorded; opening or resuming the app never is. A tap counts for [windowMs] on
 * the monotonic [elapsed] clock, so a clock change cannot stretch it, and each push uses up the tap that allowed it.
 * At most one push per program per [minGapMs] and [perDay] per local day, counted across restarts by [onPush].
 */
class ApprovalPresence(
    private val elapsed: () -> Long,
    private val epochDay: () -> Long,
    private val onPush: (programId: String, epochDay: Long, count: Int, elapsedMs: Long) -> Unit = { _, _, _, _ -> },
    private val windowMs: Long = WINDOW_MS,
    private val minGapMs: Long = MIN_GAP_MS,
    private val perDay: Int = PER_DAY,
) : PresenceGate {
    private class Pushes(var day: Long, var count: Int, var lastElapsed: Long?)

    private val taps = mutableMapOf<String, Long>()
    private val pushes = mutableMapOf<String, Pushes>()

    @Synchronized
    fun recordTap(programId: String) {
        taps[programId] = elapsed()
    }

    /** Restores the counted pushes saved for a program, once, when the app starts. */
    @Synchronized
    fun restore(programId: String, day: Long?, count: Int, lastElapsed: Long?) {
        if (day == null || programId in pushes) return
        pushes[programId] = Pushes(day, count, lastElapsed)
    }

    @Synchronized
    fun pushAllowed(programId: String): Boolean {
        val record = pushes[programId] ?: return true
        val now = elapsed()
        // A last push "in the future" of the monotonic clock means the phone restarted; the gap no longer applies.
        val gapOk = record.lastElapsed?.let { it > now || now - it >= minGapMs } ?: true
        val countToday = if (record.day == epochDay()) record.count else 0
        return gapOk && countToday < perDay
    }

    @Synchronized
    override fun isPresent(programId: String): Boolean {
        val tappedAt = taps[programId] ?: return false
        val now = elapsed()
        return now >= tappedAt && now - tappedAt <= windowMs && pushAllowed(programId)
    }

    /** Counts one push and uses up the tap that allowed it: another push needs another tap. */
    @Synchronized
    fun recordPush(programId: String) {
        taps.remove(programId)
        val today = epochDay()
        val record = pushes.getOrPut(programId) { Pushes(today, 0, null) }
        if (record.day != today) { record.day = today; record.count = 0 }
        record.count++
        record.lastElapsed = elapsed()
        onPush(programId, today, record.count, record.lastElapsed!!)
    }

    companion object {
        const val WINDOW_MS = 2 * 60_000L
        const val MIN_GAP_MS = 10 * 60_000L
        const val PER_DAY = 3
    }
}
