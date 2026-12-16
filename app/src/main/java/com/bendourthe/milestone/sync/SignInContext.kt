package com.bendourthe.milestone.sync

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Why one fetch runs and who is there to act, carried in the coroutine context of that fetch (ADR-0012), so the code
 * that builds the sign-in plan sees it without widening every balance-source signature. [presence] is read at each
 * verification choice, never cached, so a user tap during a background sign-in can lift its limits.
 */
class SignInContext(
    val reason: RefreshReason,
    val programId: String,
    val deadline: SignInDeadline,
    val presence: () -> Boolean = { false },
) : AbstractCoroutineContextElement(Key) {
    /** A background run with nobody watching: the keep-alive and the scheduled refresh. */
    val background: Boolean get() = reason == RefreshReason.KEEP_ALIVE || reason == RefreshReason.SCHEDULED

    companion object Key : CoroutineContext.Key<SignInContext>
}

/** Whether the user is present for a program (CONTEXT.md, "Presence"). Phase 3 records the taps that make it true. */
fun interface PresenceGate {
    fun isPresent(programId: String): Boolean

    companion object {
        val NEVER = PresenceGate { false }
    }
}
