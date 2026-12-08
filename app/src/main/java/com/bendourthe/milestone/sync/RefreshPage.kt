package com.bendourthe.milestone.sync

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.MerchantOffer
import com.bendourthe.milestone.domain.OfferActionTarget

/** The data requested by an explicit page refresh; automatic refresh policies remain independent. */
enum class RefreshPage { PROGRAMS, BENEFITS, OFFERS }

data class RefreshTarget(val programId: String? = null, val card: CardKey? = null) {
    init { require(card == null || card.programId == programId) }
}

data class OfferAddPass(
    val confirmed: Int = 0,
    val pending: Int = 0,
    val confirmations: Set<OfferActionTarget> = emptySet(),
)

data class OffersRefreshResult(
    val found: Int,
    val alreadyAdded: Int,
    val removed: Int,
    val added: Int,
    val pending: Int,
    val incomplete: Boolean = false,
    val programs: List<ProgramOffersRefreshResult> = emptyList(),
)

data class ProgramOffersRefreshResult(
    val name: String,
    val cards: List<CardOffersRefreshResult>,
    val programId: String = "",
    val brandColorArgb: Long? = null,
)

data class CardOffersRefreshResult(
    val name: String,
    val found: Int,
    val alreadyAdded: Int,
    val added: Int,
    val removed: Int,
    val stillUnadded: Int,
    val incomplete: Boolean,
    val unaddedOffers: List<MerchantOffer> = emptyList(),
    val lastDigits: String? = null,
)

enum class RefreshPhase {
    QUEUED, CONNECTING, SIGNING_IN, WAITING_FOR_CODE, UPDATING_CARDS, UPDATING_BENEFITS, CHECKING_OFFERS, ADDING_OFFERS
}

enum class RefreshStep { DETECTING_CARDS, CARDS_FOUND, READING_CARD, READING_TRACKERS, READING_DETAILS, CARD_READ, CARD_PARTIAL, CARD_NOT_READ, OFFERS_FOUND, CHECKING_OFFER, ADDING_OFFER, PROCESSING_OFFER, REMOVING_OFFERS }

/** Counts are supplied by completed discovery or the actual current reader, never by elapsed time. */
data class RefreshDetail(val step: RefreshStep, val current: Int? = null, val total: Int? = null,
    val confirmed: Int = 0, val pending: Int = 0) {
    init { require(current == null || current >= 0); require(total == null || total >= 0)
        require(current == null || total == null || current <= total)
        require(confirmed >= 0 && pending >= 0) }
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
            RefreshStep.REMOVING_OFFERS -> "Removing outdated offers$offer"
            RefreshStep.CHECKING_OFFER -> "Checking offer$offer"
            RefreshStep.ADDING_OFFER -> "Adding offer$offer"
            RefreshStep.PROCESSING_OFFER -> "Processing offer$offer ($confirmed confirmed, $pending pending)"
        }
    }
}

data class RefreshProgress(val target: RefreshTarget, val completedPrograms: Int, val totalPrograms: Int,
    val programId: String? = null, val card: CardKey? = null, val phase: RefreshPhase = RefreshPhase.CONNECTING, val cardLabel: String? = null, val detail: RefreshDetail? = null) {
    override fun toString() = "RefreshProgress(phase=$phase, completedPrograms=$completedPrograms, totalPrograms=$totalPrograms)"
}

internal fun RefreshProgress?.offerCountsLabel(): String? = this?.detail
    ?.takeIf { it.step == RefreshStep.PROCESSING_OFFER && (it.total ?: 0) > 0 }
    ?.let {
        val total = requireNotNull(it.total)
        val processed = (it.confirmed + it.pending).coerceAtMost(total)
        "$processed of $total (${processed * 100L / total}%)"
    }

internal fun RefreshProgress?.offerCompletionFraction(): Float? = this?.detail
    ?.takeIf { (it.step == RefreshStep.PROCESSING_OFFER || it.step == RefreshStep.REMOVING_OFFERS) && (it.total ?: 0) > 0 }
    ?.let { val done = if (it.step == RefreshStep.REMOVING_OFFERS) it.current ?: 0 else it.confirmed + it.pending
        (done.toFloat() / requireNotNull(it.total)).coerceIn(0f, 1f) }

internal fun RefreshProgress?.stageLabel(page: RefreshPage? = null): String {
    val detail = this?.detail
    if (detail?.step == RefreshStep.PROCESSING_OFFER) {
        val position = detail.current?.let { " $it" + detail.total?.let { total -> " of $total" }.orEmpty() }.orEmpty()
        return "Adding offers$position"
    }
    if (detail?.step == RefreshStep.OFFERS_FOUND) return "Detecting offers"
    return detail?.label() ?: when (this?.phase) {
    RefreshPhase.QUEUED -> when {
        page == RefreshPage.OFFERS -> "Preparing offers refresh"
        this?.target?.card == null -> "Waiting for an earlier refresh"
        else -> "Waiting for current card refresh"
    }
    RefreshPhase.CONNECTING -> "Connecting"
    RefreshPhase.SIGNING_IN -> "Signing in"
    RefreshPhase.WAITING_FOR_CODE -> "Waiting for a text code"
    RefreshPhase.UPDATING_CARDS -> "Detecting cards"
    RefreshPhase.UPDATING_BENEFITS -> "Opening benefits"
    RefreshPhase.CHECKING_OFFERS -> "Detecting offers"
    RefreshPhase.ADDING_OFFERS -> "Adding offers"
    null -> "Refreshing"
    }
}
