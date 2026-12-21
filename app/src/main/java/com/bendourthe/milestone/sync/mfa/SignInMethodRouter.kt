package com.bendourthe.milestone.sync.mfa

/** What one sign-in does next on a verification page. */
sealed interface RouterChoice {
    data class Use(val method: VerificationMethod) : RouterChoice

    /** Press the page's own "Try another way" style control to reveal more methods. */
    data object NavigateAnotherWay : RouterChoice

    data class Stop(val reason: Reason) : RouterChoice

    enum class Reason {
        /** The page offered nothing MileStone recognizes. */
        UNKNOWN_STEP,

        /** Every allowed method was tried, the limits were reached, or nothing offered is allowed now. */
        EXHAUSTED,
    }
}

/**
 * Picks the next verification method from what the page offers, what this sign-in may use, and what it already tried
 * (ADR-0012). Pure and stateless: the bridge session keeps the tried list for one sign-in.
 *
 * Order: the program's [preferred] method when allowed, then texted code, emailed code, app approval. Voice calls,
 * authenticator apps and passkeys are never chosen. At most [MAX_METHODS] methods per sign-in, each at most once, and
 * at most [MAX_NAVIGATIONS] "another way" presses. App approval also needs [approvalAllowedNow] at the moment of choice.
 */
object SignInMethodRouter {
    const val MAX_METHODS = 3
    const val MAX_NAVIGATIONS = 2

    val DEFAULT_ORDER = listOf(VerificationMethod.SMS_CODE, VerificationMethod.EMAIL_CODE, VerificationMethod.APP_APPROVAL)
    private val CHOOSABLE = DEFAULT_ORDER.toSet()

    fun next(
        offered: Map<VerificationMethod, Int>,
        anotherWay: Boolean,
        allowed: Set<VerificationMethod>,
        approvalAllowedNow: Boolean,
        tried: List<VerificationMethod>,
        navigations: Int,
        preferred: VerificationMethod?,
    ): RouterChoice {
        // A forged or broken inventory (a count outside 1..9) is treated as nothing recognized.
        val valid = offered.filterValues { it in 1..9 }
        if (valid.isEmpty() && !anotherWay) return RouterChoice.Stop(RouterChoice.Reason.UNKNOWN_STEP)
        if (tried.size >= MAX_METHODS) return RouterChoice.Stop(RouterChoice.Reason.EXHAUSTED)
        val order = (listOfNotNull(preferred?.takeIf { it in CHOOSABLE }) + DEFAULT_ORDER).distinct()
        val pick = order.firstOrNull { method ->
            method !in tried &&
                valid[method] == 1 &&
                method in allowed &&
                (method != VerificationMethod.APP_APPROVAL || approvalAllowedNow)
        }
        return when {
            pick != null -> RouterChoice.Use(pick)
            anotherWay && navigations < MAX_NAVIGATIONS -> RouterChoice.NavigateAnotherWay
            valid.isEmpty() -> RouterChoice.Stop(RouterChoice.Reason.UNKNOWN_STEP)
            else -> RouterChoice.Stop(RouterChoice.Reason.EXHAUSTED)
        }
    }
}
