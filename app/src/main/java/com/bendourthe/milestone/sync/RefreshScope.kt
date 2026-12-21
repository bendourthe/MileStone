package com.bendourthe.milestone.sync

/**
 * The kinds of issuer work a refresh can do for a program. The session read or sign-in that any kind needs is shared:
 * every scope includes it, and its balance is always saved (ADR-0013, D3).
 */
enum class WorkKind { BALANCE, BENEFITS, OFFERS }

/** What one refresh request asks for; a page's refresh does only its own kinds (ADR-0013, page scope). */
typealias RefreshScope = Set<WorkKind>

object RefreshScopes {
    /** Every kind: the scheduled refresh and requests that predate page scopes. */
    val ALL: RefreshScope = WorkKind.entries.toSet()

    /** A Programs page or tile refresh: the balance only. */
    val BALANCE: RefreshScope = setOf(WorkKind.BALANCE)

    /** The one mapping from a page to the work its refresh owns. */
    fun of(page: RefreshPage): RefreshScope = when (page) {
        RefreshPage.PROGRAMS -> setOf(WorkKind.BALANCE)
        RefreshPage.BENEFITS -> setOf(WorkKind.BENEFITS)
        RefreshPage.OFFERS -> setOf(WorkKind.OFFERS)
    }
}
