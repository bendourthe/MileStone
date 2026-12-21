package com.bendourthe.milestone.sync

/**
 * The time budget of one sign-in (ADR-0012). Active page work may use [activeMs] in total. While a texted or emailed
 * code, or an app approval, is awaited the active clock pauses; each wait is bounded by its own limit, and the whole
 * sign-in by [hardCapMs]. Built on a monotonic clock ([nowMs]), so changing the phone's clock never stretches it.
 * Not thread-safe by itself: one sign-in uses it from its own coroutines on the main thread.
 */
class SignInDeadline(
    private val activeMs: Long = ACTIVE_MS,
    private val hardCapMs: Long = HARD_CAP_MS,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    enum class Wait { CODE, APPROVAL }

    private val startedAt = nowMs()
    private var waitedMs = 0L
    private var openWait: Pair<Long, Long>? = null

    val waiting: Boolean get() = openWait != null

    /** Pauses the active clock for a wait of at most [limitMs]; a wait still open is closed first. */
    fun beginWait(@Suppress("UNUSED_PARAMETER") kind: Wait, limitMs: Long) {
        endWait()
        openWait = nowMs() to limitMs.coerceAtLeast(0)
    }

    /** Closes the open wait; only the part within its limit is excused from the active clock. */
    fun endWait() {
        val (began, limit) = openWait ?: return
        waitedMs += (nowMs() - began).coerceIn(0, limit)
        openWait = null
    }

    private fun currentWaitMs(): Long = openWait?.let { (began, limit) -> (nowMs() - began).coerceIn(0, limit) } ?: 0

    /** Active page time left; 0 once spent. */
    fun remainingActiveMs(): Long {
        val elapsed = nowMs() - startedAt
        val active = elapsed - waitedMs - currentWaitMs()
        val untilCap = hardCapMs - elapsed
        return minOf(activeMs - active, untilCap).coerceAtLeast(0)
    }

    /** True once active time is spent, an open wait passed its own limit, or the hard cap is reached. */
    fun expired(): Boolean {
        val wait = openWait
        if (wait != null && nowMs() - wait.first > wait.second) return true
        return remainingActiveMs() <= 0
    }

    /** How long a watchdog may sleep before the next check. */
    fun nextCheckMs(): Long = remainingActiveMs().coerceIn(MIN_CHECK_MS, MAX_CHECK_MS)

    companion object {
        const val ACTIVE_MS = 180_000L
        const val HARD_CAP_MS = 360_000L
        private const val MIN_CHECK_MS = 50L
        private const val MAX_CHECK_MS = 1_000L
    }
}
