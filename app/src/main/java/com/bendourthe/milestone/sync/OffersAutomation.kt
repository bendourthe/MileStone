package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.Program

/** Separate from read-only discovery. A native foreground host and execution mode must admit every run.
 * Implementations retain exact-card actions before dispatch and confirm only from fresh issuer state.
 */
interface OffersAutomation {
    fun enabled(program: Program, host: WebViewHost): Boolean
    suspend fun run(program: Program, host: WebViewHost, budgetMs: Long)
}
