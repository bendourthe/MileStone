package com.bendourthe.milestone.sync

import com.bendourthe.milestone.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap

/**
 * Admission for WebView work, in separate lanes so a long read never holds up a session read or a sign-in (DF-40).
 *
 * Permits each step takes, in this order, released in reverse:
 * - session read: program step lock, read lane, WebView cap.
 * - background sign-in: program step lock, a background sign-in slot (tap-free programs first), WebView cap.
 * - user-started sign-in (Refresh, connect, Approve sign-in): program step lock, any sign-in slot, WebView cap.
 * - long read (Benefits, Offers, card inventory, one card): long-read lane, WebView cap.
 *
 * The step lock keeps one program's session reads and sign-ins one at a time, so a cancelled step has released its
 * WebView before a new sign-in for that program types a password. Long reads keep their existing scheduling: they
 * take no step lock, so Offers still runs beside a slow Benefits read and a session check beside either (v0.10.0
 * owns that scheduling). No step waits for a lock while holding a lane, so no cycle exists. The cap equals the sum
 * of the lanes, so it binds only if a lane grows.
 */
class SyncLanes(private val elapsed: () -> Long) {
    enum class Kind { SESSION_READ, SIGN_IN, USER_SIGN_IN, LONG_READ }

    private val steps = ConcurrentHashMap<String, Mutex>()
    private val reads = Semaphore(READ_SLOTS)
    private val signIns = SignInLane(SIGN_IN_SLOTS, BACKGROUND_SIGN_IN_SLOTS)
    private val longReads = Semaphore(LONG_READ_SLOTS)
    private val cap = Semaphore(WEBVIEW_CAP)

    /**
     * Runs [block] once every permit for [kind] is held and passes it the milliseconds spent waiting. [onQueued] runs
     * once if any permit is not free at once. A lower [priority] goes first among queued background sign-ins.
     */
    suspend fun <T> run(
        programId: String,
        kind: Kind,
        label: String = kind.name.lowercase().replace('_', '-'),
        priority: Int = 0,
        onQueued: () -> Unit = {},
        block: suspend (waitMs: Long) -> T,
    ): T {
        val requested = elapsed()
        val held = ArrayDeque<() -> Unit>()
        var queued = false
        fun queue() { if (!queued) { queued = true; onQueued() } }
        suspend fun take(semaphore: Semaphore) {
            if (!semaphore.tryAcquire()) { queue(); semaphore.acquire() }
            held += { semaphore.release() }
        }
        suspend fun takeStep() {
            val step = steps.getOrPut(programId) { Mutex() }
            if (!step.tryLock()) { queue(); step.lock() }
            held += { step.unlock() }
        }
        suspend fun takeSignIn(user: Boolean) {
            if (!signIns.tryAcquire(user)) { queue(); signIns.acquire(user, priority) }
            held += { signIns.release(user) }
        }
        try {
            when (kind) {
                Kind.LONG_READ -> take(longReads)
                Kind.SESSION_READ -> { takeStep(); take(reads) }
                Kind.USER_SIGN_IN -> { takeStep(); takeSignIn(user = true) }
                Kind.SIGN_IN -> { takeStep(); takeSignIn(user = false) }
            }
            take(cap)
            val started = elapsed()
            val waitMs = (started - requested).coerceAtLeast(0)
            try {
                return block(waitMs)
            } finally {
                // Waiting for a lane is not issuer work: each step's own budget starts after admission.
                DiagnosticLog.i(TAG, "$programId $label wait=$waitMs work=${(elapsed() - started).coerceAtLeast(0)}")
            }
        } finally {
            while (held.isNotEmpty()) held.removeLast()()
        }
    }

    companion object {
        private const val TAG = "MileStoneSync"
        const val READ_SLOTS = 2

        /** Two sign-in slots; background sign-ins use at most one, so one is always left for the user. */
        const val SIGN_IN_SLOTS = 2
        const val BACKGROUND_SIGN_IN_SLOTS = 1
        const val LONG_READ_SLOTS = 2
        const val WEBVIEW_CAP = READ_SLOTS + SIGN_IN_SLOTS + LONG_READ_SLOTS
    }
}

/**
 * Sign-in slots: user-started sign-ins may use any slot; background ones at most [backgroundSlots]. Queued user
 * sign-ins go first, then background ones by priority (lowest first), then in arrival order.
 */
internal class SignInLane(private val slots: Int, private val backgroundSlots: Int) {
    private class Waiter(val user: Boolean, val priority: Int, val seq: Long) { val granted = CompletableDeferred<Unit>() }

    private val order = compareBy<Waiter>({ if (it.user) 0 else 1 }, { it.priority }, { it.seq })
    private val lock = Any()
    private var held = 0
    private var backgroundHeld = 0
    private var nextSeq = 0L
    private val waiters = mutableListOf<Waiter>()

    private fun fits(user: Boolean) = held < slots && (user || backgroundHeld < backgroundSlots)
    private fun take(user: Boolean) { held++; if (!user) backgroundHeld++ }

    /** A waiter that fits is granted on every release, so a newcomer that fits never overtakes one. */
    fun tryAcquire(user: Boolean): Boolean = synchronized(lock) { fits(user).also { if (it) take(user) } }

    suspend fun acquire(user: Boolean, priority: Int) {
        val waiter = synchronized(lock) {
            if (fits(user)) { take(user); return }
            Waiter(user, priority, nextSeq++).also { waiters += it }
        }
        try {
            waiter.granted.await()
        } catch (e: CancellationException) {
            // Still queued: leave the queue. Already granted as the cancellation arrived: pass the slot on.
            val granted = synchronized(lock) { !waiters.remove(waiter) }
            if (granted) release(user)
            throw e
        }
    }

    fun release(user: Boolean) {
        val granted = synchronized(lock) {
            held--
            if (!user) backgroundHeld--
            buildList {
                while (true) {
                    val next = waiters.sortedWith(order).firstOrNull { fits(it.user) } ?: break
                    waiters.remove(next)
                    take(next.user)
                    add(next)
                }
            }
        }
        granted.forEach { it.granted.complete(Unit) }
    }
}
