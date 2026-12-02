package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.CardKey

/** The data requested by an explicit page refresh; automatic refresh policies remain independent. */
enum class RefreshPage { PROGRAMS, BENEFITS, OFFERS }

data class RefreshTarget(val programId: String? = null, val card: CardKey? = null) {
    init { require(card == null || card.programId == programId) }
}

enum class RefreshPhase { QUEUED, CONNECTING, SIGNING_IN, WAITING_FOR_CODE, UPDATING_CARDS, UPDATING_BENEFITS, CHECKING_OFFERS, ADDING_OFFERS }

enum class RefreshStep { DETECTING_CARDS, CARDS_FOUND, READING_CARD, READING_TRACKERS, READING_DETAILS, CARD_READ, CARD_PARTIAL, CARD_NOT_READ, OFFERS_FOUND, CHECKING_OFFER, ADDING_OFFER }

/** Counts are supplied by completed discovery or the actual current reader, never by elapsed time. */
data class RefreshDetail(val step: RefreshStep, val current: Int? = null, val total: Int? = null) {
    init { require(current == null || current >= 0); require(total == null || total >= 0)
        require(current == null || total == null || current <= total) }
    companion object {
        fun cardOutcome(outcome: String, current: Int, total: Int?) = RefreshDetail(when (outcome) {
            "read" -> RefreshStep.CARD_READ
            "listUnread" -> RefreshStep.CARD_PARTIAL
            else -> RefreshStep.CARD_NOT_READ
        }, current, total)
    }
    fun label(): String {
        val card = if (current != null && total != null) " (card $current of $total)" else ""
        val offer = current?.let { " $it" + total?.let { count -> " of $count" }.orEmpty() }.orEmpty()
        return when (step) {
            RefreshStep.DETECTING_CARDS -> "Detecting cards"
            RefreshStep.CARDS_FOUND -> "Found $current ${if (current == 1) "card" else "cards"}"
            RefreshStep.READING_CARD -> "Opening card$card"
            RefreshStep.READING_TRACKERS -> "Reading spending and credit trackers$card"
            RefreshStep.READING_DETAILS -> "Reading benefit details$card"
            RefreshStep.CARD_READ -> "Read benefits$card"
            RefreshStep.CARD_PARTIAL -> "Some benefits could not be read$card"
            RefreshStep.CARD_NOT_READ -> "Could not update card benefits$card"
            RefreshStep.OFFERS_FOUND -> "Found $current offers to add${total?.let { " ($it offers checked)" }.orEmpty()}"
            RefreshStep.CHECKING_OFFER -> "Checking offer$offer"
            RefreshStep.ADDING_OFFER -> "Adding offer$offer"
        }
    }
}

data class RefreshProgress(val target: RefreshTarget, val completedPrograms: Int, val totalPrograms: Int,
    val programId: String? = null, val card: CardKey? = null, val phase: RefreshPhase = RefreshPhase.CONNECTING, val cardLabel: String? = null, val detail: RefreshDetail? = null) {
    override fun toString() = "RefreshProgress(phase=$phase, completedPrograms=$completedPrograms, totalPrograms=$totalPrograms)"
}
