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
    private var droppedCount = 0

    /** The card whose view-all page is awaited, or null. */
    var awaitingViewAll: String? = null
        private set

    /** Each card's drafts, with finished "Congratulations" trackers named from that card's list when it was read. */
    val benefits: Map<String, List<BenefitDraft>> get() = drafts.mapValues { (_, list) -> BenefitsReader.nameFinished(list) }
    val sectionsRead: Map<String, Set<BenefitSection>> get() = sections.toMap()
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
            drafts[waiting] = drafts[waiting].orEmpty().filter { it.section != BenefitSection.LISTED } + listed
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
            drafts[message.lastDigits] = listed
            sections[message.lastDigits] = setOf(BenefitSection.LISTED)
            return Step.Done(message.lastDigits, "read", listCapped = listed.size >= BenefitsReader.MAX_LISTED)
        }
        val digits = message.lastDigits
        if (message.page == "rewards") {
            // A timed-out Rewards page may still lead to its qualified list, but supplies no tracker coverage.
            val unreadTrackers = message.ready?.reason == "timeout"
            val priorList = drafts[digits].orEmpty().filter { it.section == BenefitSection.LISTED }
            val priorCoverage = sections[digits].orEmpty().intersect(setOf(BenefitSection.LISTED))
            drafts[digits] = priorList + if (unreadTrackers) emptyList() else message.drafts.filter { it.section != BenefitSection.LISTED }
            sections[digits] = priorCoverage + if (unreadTrackers) emptySet() else BenefitsRead.TRACKER_SECTIONS
            if (message.next == "viewAll") {
                awaitingViewAll = digits
                return Step.AwaitingViewAll
            }
            return Step.Done(digits, "read")
        }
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

    private fun drop(why: String): Step {
        droppedCount++
        return Step.Dropped(why)
    }
}
