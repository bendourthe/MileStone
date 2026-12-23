package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.sync.BenefitsRead

/**
 * The per-card state of a benefits read (ADR-0008, 2026-11-12 amendment): which drafts each card's pages gave and which
 * sections they covered. A card without an activity page posts its Rewards trackers with `next=viewAll`, then its
 * view-all list joins them. Pure, so every transition is testable without a WebView; not safe for concurrent use.
 */
class BenefitsCardReads {
    /** What the source does after a message. */
    sealed interface Step {
        /** The card is finished; [outcome] is read, listUnread, or mismatch (for the log line). */
        data class Done(val lastDigits: String, val outcome: String, val listCapped: Boolean = false) : Step

        /** Trackers are held; the card's view-all page comes next. */
        data object AwaitingViewAll : Step

        /** The message was dropped; [why] is late or unexpected (for the log line). */
        data class Dropped(val why: String) : Step
    }

    private val drafts = linkedMapOf<String, List<BenefitDraft>>()
    private val sections = linkedMapOf<String, Set<BenefitSection>>()
    private val partial = linkedMapOf<String, List<BenefitDraft>>()
    private var droppedCount = 0

    /** The card whose view-all page is awaited, or null. */
    var awaitingViewAll: String? = null
        private set

    /** Each card's drafts, with finished "Congratulations" trackers named from that card's list when it was read. */
    val benefits: Map<String, List<BenefitDraft>> get() = drafts.mapValues { (_, list) -> BenefitsReader.nameFinished(list) }
    val sectionsRead: Map<String, Set<BenefitSection>> get() = sections.toMap()

    /** Trackers of a Rewards page that gave no tracker coverage: better than none on a card's first read (DF-42). */
    val partialTrackers: Map<String, List<BenefitDraft>> get() = partial.toMap()
    val dropped: Int get() = droppedCount

    fun contains(lastDigits: String): Boolean = lastDigits in drafts

    fun onBenefits(message: BridgeMessage.Benefits, selectedCard: String? = null): Step {
        if (selectedCard != null && message.lastDigits != selectedCard) return drop("mismatch")
        val waiting = awaitingViewAll
        if (waiting != null) {
            if (message.page != "viewAll") return drop("late")
            awaitingViewAll = null
            if (message.lastDigits != waiting) return Step.Done(waiting, "mismatch")
            val listed = message.drafts.filter { it.section == BenefitSection.LISTED }
            // An empty list is believed only from a page that settled on it; otherwise the stored list stays.
            if (listed.isEmpty() && message.ready?.reason != "stable") return Step.Done(waiting, "listUnread")
            val kept = drafts[waiting].orEmpty().filter { it.section != BenefitSection.LISTED }
            // A settled list page that shows more trackers than the Rewards page did (opened by its "Show more")
            // supplies the card's trackers (ADR-0008, 2026-12-13): the card's page with the most trackers wins.
            // Only against a Rewards page that was read: after an unread one the stored trackers stay, as before.
            val rewardsRead = sections[waiting].orEmpty().containsAll(BenefitsRead.TRACKER_SECTIONS)
            val listTrackers = settledTrackers(message)
            val listWins = rewardsRead && listTrackers.size > kept.size
            drafts[waiting] = (if (listWins) listTrackers else kept) + listed
            sections[waiting] = sections[waiting].orEmpty() + BenefitSection.LISTED
            return Step.Done(waiting, "read", listCapped = listed.size >= BenefitsReader.MAX_LISTED)
        }
        if (message.page == "viewAll") {
            // A card selector or already-selected card can land directly on its list, including a full reload.
            // Native code must supply the requested card and parse the current qualified View-all page;
            // this establishes listed benefits only, never tracker coverage from another page.
            if (selectedCard != message.lastDigits || message.ready?.kind != "viewAll") return drop("unexpected")
            val listed = message.drafts.filter { it.section == BenefitSection.LISTED }
            if (listed.isEmpty() && message.ready.reason != "stable") return drop("unexpected")
            // Its trackers are not taken here: unopened, a list page shows only some of them, so the Rewards revisit
            // (which opens its own "Show more") supplies them.
            drafts[message.lastDigits] = listed
            sections[message.lastDigits] = setOf(BenefitSection.LISTED)
            return Step.Done(message.lastDigits, "read", listCapped = listed.size >= BenefitsReader.MAX_LISTED)
        }
        val digits = message.lastDigits
        if (message.page == "rewards") {
            // A timed-out Rewards page may still lead to its qualified list, but supplies no tracker coverage. Nor does
            // one that still shows its activity link: its activity page was cut, so it posted only its own partial set,
            // which must not replace the activity trackers stored by an earlier read (ADR-0008, 2026-12-12).
            // An empty tracker set is believed only from a page that settled ("stable" or "empty"), as for lists: a
            // Rewards page still loading at its cap must not erase the card's stored trackers.
            val noTrackers = message.drafts.none { it.section != BenefitSection.LISTED }
            val unreadTrackers = message.ready?.reason == "timeout" || message.ready?.activityLink == true ||
                (noTrackers && message.ready?.reason == "cap")
            val priorList = drafts[digits].orEmpty().filter { it.section == BenefitSection.LISTED }
            val priorCoverage = sections[digits].orEmpty().intersect(setOf(BenefitSection.LISTED))
            val trackers = message.drafts.filter { it.section != BenefitSection.LISTED }
            if (unreadTrackers && trackers.isNotEmpty()) partial[digits] = trackers else partial.remove(digits)
            drafts[digits] = priorList + if (unreadTrackers) emptyList() else trackers
            sections[digits] = priorCoverage + if (unreadTrackers) emptySet() else BenefitsRead.TRACKER_SECTIONS
            if (message.next == "viewAll") {
                awaitingViewAll = digits
                return Step.AwaitingViewAll
            }
            return Step.Done(digits, "read")
        }
        partial.remove(digits)
        drafts[digits] = message.drafts
        sections[digits] = BenefitsRead.ALL_SECTIONS
        return Step.Done(digits, "read", listCapped = message.drafts.count { it.section == BenefitSection.LISTED } >= BenefitsReader.MAX_LISTED)
    }

    /**
     * The awaited view-all page failed (unreadable, or no message in time): the card keeps its new trackers and its
     * stored list. Null when no view-all page is awaited.
     */
    fun onViewAllFailed(): Step.Done? {
        val waiting = awaitingViewAll ?: return null
        awaitingViewAll = null
        return Step.Done(waiting, "listUnread")
    }

    /** The trackers of a list page that settled ("stable"); none from a page cut at its cap or timed out. */
    private fun settledTrackers(message: BridgeMessage.Benefits): List<BenefitDraft> =
        if (message.ready?.reason == "stable") message.drafts.filter { it.section != BenefitSection.LISTED } else emptyList()

    private fun drop(why: String): Step {
        droppedCount++
        return Step.Dropped(why)
    }
}
