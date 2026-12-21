package com.bendourthe.milestone.sync.extract

/**
 * One deadline for a whole benefits read (ADR-0008, 2026-11-12 and 2026-12-12 clarifications). [deadlineAt] is on
 * the caller's clock; every method takes the current time on that clock, so the rules are testable without a WebView.
 *
 * Every card keeps a reserved slot for its first page (Rewards, which posts trackers). When time runs short a card's
 * view-all page is cut first, because its trackers were already posted from Rewards; its activity page, which holds
 * most of its trackers, is kept while the waiting cards' first pages still fit. Each card is decided on its own, so a
 * cut for one card never cuts a later card that fits. Last, no new card starts, so the cards left are reported unread
 * and keep their stored benefits. Not safe for concurrent use; the source calls it from the main thread only.
 */
class BenefitsReadBudget(private val deadlineAt: Long) {
    fun timeLeftMs(now: Long): Long = deadlineAt - now

    /** What one page may take: [MAX_PAGE_MS] at most, never past the deadline (at least 1 s, so a page can report). */
    /**
     * A benefit terms page starts only with a whole page's time left. Terms run after every card's progress pages, so
     * they never take time from progress (v0.10.0 Phase 5).
     */
    fun allowsTermsPage(now: Long): Boolean = timeLeftMs(now) >= TERMS_PAGE_RESERVE_MS

    fun pageTimeoutMs(now: Long): Long = (timeLeftMs(now) - MARGIN_MS).coerceIn(1_000L, MAX_PAGE_MS)

    /**
     * Whether the card whose Rewards page starts now may follow its activity link, with [cardsAfter] cards still
     * waiting after it: the time left must cover this card's first and activity pages plus one first page per waiting
     * card.
     */
    fun allowsActivityPage(now: Long, cardsAfter: Int): Boolean =
        timeLeftMs(now) - MARGIN_MS >= ACTIVITY_PAGE_RESERVE_MS + (cardsAfter.coerceAtLeast(0) + 1) * FIRST_PAGE_RESERVE_MS

    /**
     * Whether that card may open its view-all page instead: the time left must also keep an activity page for every
     * waiting card, because any of them may have one. So view-all pages are always cut before activity pages.
     */
    fun allowsViewAllPage(now: Long, cardsAfter: Int): Boolean {
        val waiting = cardsAfter.coerceAtLeast(0)
        return timeLeftMs(now) - MARGIN_MS >= VIEW_ALL_PAGE_RESERVE_MS + (waiting + 1) * FIRST_PAGE_RESERVE_MS + waiting * ACTIVITY_PAGE_RESERVE_MS
    }

    /** Whether another card may start; false ends the read with the remaining cards unread. */
    fun allowsNewCard(now: Long): Boolean = timeLeftMs(now) - MARGIN_MS >= CARD_START_MIN_MS

    companion object {
        const val MARGIN_MS = 2_000L
        const val MAX_PAGE_MS = 20_000L
        const val FIRST_PAGE_RESERVE_MS = 20_000L
        const val ACTIVITY_PAGE_RESERVE_MS = 20_000L
        const val VIEW_ALL_PAGE_RESERVE_MS = 20_000L
        const val TERMS_PAGE_RESERVE_MS = 20_000L
        const val CARD_START_MIN_MS = 10_000L

        /** Loading the entry page and switching to a card, which every card's first page also spends. */
        const val CARD_NAVIGATION_MS = 10_000L

        /** No program gets less than the fixed budget it had before the read was sized by card count. */
        const val MIN_TOTAL_MS = 120_000L

        /** The hard upper limit: a long read holds a long-read lane slot (SyncLanes) for its whole length. */
        const val MAX_TOTAL_MS = 8 * 60_000L

        /**
         * The whole read's budget for [cardCount] stored cards (a missing or empty list counts as one): each card's
         * first page, activity page, and navigation, plus a margin, never below [MIN_TOTAL_MS] or above [MAX_TOTAL_MS].
         */
        fun totalMs(cardCount: Int): Long {
            val cards = cardCount.coerceAtLeast(1).toLong()
            val sized = cards * (FIRST_PAGE_RESERVE_MS + ACTIVITY_PAGE_RESERVE_MS + CARD_NAVIGATION_MS) + 2 * MARGIN_MS
            return sized.coerceIn(MIN_TOTAL_MS, MAX_TOTAL_MS)
        }
    }
}
