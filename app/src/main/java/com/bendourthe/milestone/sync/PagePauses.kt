package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.LoyaltyAccount
import com.bendourthe.milestone.domain.SignInStopReason

/**
 * What a page refresh does with paused saved sign-ins (ADR-0005, ADR-0013). [lift] are the paused programs the refresh
 * resumes; [skip] are the programs it leaves out, so a password the site refused is never typed again from a page that
 * only reads benefits or offers.
 */
data class PagePauses(val lift: Set<String>, val skip: Set<String>) {
    companion object {
        const val REFUSED_NOTICE = "Sign-in paused: password refused. Refresh from Programs or update the password."
        const val PAUSED_NOTICE = "Sign-in paused. Refresh from Programs or update the saved sign-in."

        /** The notice for the [skipped] programs: it names a refused password only when each one's reason was recorded. */
        fun notice(skipped: Set<String>, accounts: List<LoyaltyAccount>): String =
            if (skipped.all { id -> accounts.any { it.programId == id && it.pauseReasonRecorded } }) REFUSED_NOTICE else PAUSED_NOTICE

        /**
         * The Programs page, like a tile's Refresh, is the user asking to try again and lifts every pause. The Benefits
         * and Offers pages lift other pauses but skip a program paused after a refused password.
         */
        fun of(page: RefreshPage, programIds: Collection<String>, blocked: Set<String>, accounts: List<LoyaltyAccount>): PagePauses {
            val paused = programIds.filter { it in blocked }.toSet()
            if (page == RefreshPage.PROGRAMS) return PagePauses(lift = paused, skip = emptySet())
            val reasons = accounts.associate { it.programId to it.pauseReason }
            // A paused program with no account record reads as refused: the safe reading never retypes a password.
            val refused = paused.filter { (reasons[it] ?: SignInStopReason.REFUSED) == SignInStopReason.REFUSED }.toSet()
            return PagePauses(lift = paused - refused, skip = refused)
        }
    }
}
