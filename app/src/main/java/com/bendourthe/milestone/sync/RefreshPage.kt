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

enum class RefreshStep { DETECTING_CARDS, CARDS_FOUND, READING_CARD, READING_TRACKERS, READING_DETAILS, CARD_READ, CARD_PARTIAL, CARD_NOT_READ, READING_TERMS, OFFERS_FOUND, CHECKING_OFFER, ADDING_OFFER, PROCESSING_OFFER, REMOVING_OFFERS }

/** Counts are supplied by completed discovery or the actual current reader, never by elapsed time. */
data class RefreshDetail(val step: RefreshStep, val current: Int? = null, val total: Int? = null,
    val confirmed: Int = 0, val pending: Int = 0) {
    init { require(current == null || current >= 0); require(total == null || total >= 0)
        require(current == null || total == null || current <= total)
        require(confirmed >= 0 && pending >= 0) }
    companion object {
        private val CARD_STEPS = setOf(RefreshStep.READING_CARD, RefreshStep.READING_TRACKERS, RefreshStep.READING_DETAILS,
            RefreshStep.CARD_READ, RefreshStep.CARD_PARTIAL, RefreshStep.CARD_NOT_READ)
        /** A card step that ends a card: the tally counts it once. */
        val OUTCOME_STEPS = setOf(RefreshStep.CARD_READ, RefreshStep.CARD_PARTIAL, RefreshStep.CARD_NOT_READ)
        fun cardOutcome(outcome: String, current: Int, total: Int?) = RefreshDetail(when (outcome) {
            "read" -> RefreshStep.CARD_READ
            "listUnread" -> RefreshStep.CARD_PARTIAL
            else -> RefreshStep.CARD_NOT_READ
        }, current, total)
    }
    /** The step alone; a card step's position is [position], shown on the card row (Phase 3 banner). */
    fun stage(): String {
        val offer = current?.let { " $it" + total?.let { count -> " of $count" }.orEmpty() }.orEmpty()
        return when (step) {
            RefreshStep.DETECTING_CARDS -> "Detecting cards"
            RefreshStep.CARDS_FOUND -> "Found $current ${if (current == 1) "card" else "cards"}"
            RefreshStep.READING_CARD -> "Opening card"
            RefreshStep.READING_TRACKERS -> "Reading spending and credit trackers"
            RefreshStep.READING_DETAILS -> "Reading benefit details"
            RefreshStep.CARD_READ -> "Read benefits"
            RefreshStep.CARD_PARTIAL -> "Some benefits could not be read"
            RefreshStep.CARD_NOT_READ -> "Could not update card benefits"
            RefreshStep.READING_TERMS -> "Reading benefit terms"
            RefreshStep.OFFERS_FOUND -> "Found $current offers to add${total?.let { " ($it offers checked)" }.orEmpty()}"
            RefreshStep.REMOVING_OFFERS -> "Removing outdated offers$offer"
            RefreshStep.CHECKING_OFFER -> "Checking offer$offer"
            RefreshStep.ADDING_OFFER -> "Adding offer$offer"
            RefreshStep.PROCESSING_OFFER -> "Processing offer$offer ($confirmed confirmed, $pending pending)"
        }
    }

    /** "card 2 of 5" for a card step whose position and total are both known; [knownTotal] fills a missing total. */
    fun position(knownTotal: Int? = null): String? {
        val of = total ?: knownTotal
        return if (step in CARD_STEPS && current != null && of != null && current in 1..of) "card $current of $of" else null
    }

    /** One line, as the notification shows it. */
    fun label(): String = stage() + position()?.let { " ($it)" }.orEmpty()
}

/**
 * One program's cards during a Benefits page refresh. [total] is the stored or discovered count (null when neither is
 * known yet); [finished] holds card positions with an outcome, so a repeated outcome counts once. [counted] is true once
 * this refresh found the program's cards (or the program ended): a stored count may miss a new card.
 */
data class CardTally(val total: Int?, val finished: Set<Int> = emptySet(), val counted: Boolean = false) {
    /** The program's part of the page total: 1 while its count is unknown, never below its finished cards. */
    val share: Int get() = maxOf(total ?: 1, finished.size)

    fun withOutcome(position: Int, discovered: Int? = null): CardTally =
        copy(total = discovered ?: total, finished = if (position >= 1) finished + position else finished,
            counted = counted || discovered != null)

    /** A program that ended has no card left to check. */
    fun ended(): CardTally = copy(finished = finished + (1..share), counted = true)
}

/** The steps of one program's Offers page pass, in order; a pass only moves forward. */
enum class OfferPassStage { SIGNING_IN, FINDING_CARDS, READING_CARDS, ADDING_OFFERS, REWRITING_LIST, DONE }

/**
 * One program's place in the Offers page pass (owner rule 2026-12-20: one bar from 0 to 100% over the whole process).
 * Shares of the program's part: sign-in 0-5%, finding cards 5-10%, reading cards 10-50% (per card), adding offers
 * 50-85% (per offer), removing outdated offers and keeping the new list 85-100%. [cards] is the stored card count, or
 * null when none is stored; a card read beyond it raises the count, so the reading share never passes 50% early.
 */
data class OfferPassTally(
    val stage: OfferPassStage = OfferPassStage.SIGNING_IN,
    val cards: Int? = null,
    val read: Set<CardKey> = emptySet(),
    val started: Set<CardKey> = emptySet(),
    val done: Int = 0,
    val total: Int = 0,
) {
    fun advance(to: OfferPassStage, done: Int = 0, total: Int = 0): OfferPassTally = when {
        to < stage -> this
        to == stage && to in COUNTED -> copy(done = done.coerceIn(0, total), total = total)
        to == stage -> this
        else -> copy(stage = to, done = done.coerceIn(0, total), total = total)
    }

    fun cardRead(card: CardKey): OfferPassTally =
        if (stage > OfferPassStage.READING_CARDS) this else copy(stage = OfferPassStage.READING_CARDS, read = read + card)

    /** A reader that reports no result per card (Amex) finished the card before it when it opens the next one. */
    fun cardStarted(card: CardKey): OfferPassTally =
        if (stage > OfferPassStage.READING_CARDS) this else copy(stage = OfferPassStage.READING_CARDS, started = started + card)

    private val cardsRead: Int get() = maxOf(read.size, started.size - 1, 0)

    val fraction: Float get() {
        val part = if (total > 0) done.toFloat() / total else 0f
        return when (stage) {
            OfferPassStage.SIGNING_IN -> 0f
            OfferPassStage.FINDING_CARDS -> 0.05f
            OfferPassStage.READING_CARDS -> 0.10f + 0.40f * cardsRead / maxOf(cards ?: (cardsRead + 1), cardsRead, 1)
            OfferPassStage.ADDING_OFFERS -> 0.50f + 0.35f * part
            OfferPassStage.REWRITING_LIST -> 0.85f + 0.15f * part
            OfferPassStage.DONE -> 1f
        }
    }

    private companion object { val COUNTED = setOf(OfferPassStage.ADDING_OFFERS, OfferPassStage.REWRITING_LIST) }
}

data class RefreshProgress(val target: RefreshTarget, val completedPrograms: Int, val totalPrograms: Int,
    val programId: String? = null, val card: CardKey? = null, val phase: RefreshPhase = RefreshPhase.CONNECTING, val cardLabel: String? = null, val detail: RefreshDetail? = null,
    /** Benefits page only: each program's card tally, so the bar advances per card across programs. */
    val cards: Map<String, CardTally> = emptyMap(),
    /** Offers page only: each program's pass, averaged into one bar from 0 to 100%. */
    val offerPasses: Map<String, OfferPassTally> = emptyMap()) {
    override fun toString() = "RefreshProgress(phase=$phase, completedPrograms=$completedPrograms, totalPrograms=$totalPrograms)"

    /**
     * Cards checked and cards in all, or null when the page keeps no tally, the total is 0, or a program has not been
     * counted yet in this refresh (owner report 2026-12-18: "0 of 7 cards" before any program was checked).
     */
    fun cardCounts(): Pair<Int, Int>? {
        if (countingPrograms() != null) return null
        val total = cards.values.sumOf { it.share }
        return if (total < 1) null else cards.values.sumOf { it.finished.size } to total
    }

    /** Programs whose cards this refresh has counted, and programs in all, while any program is still uncounted. */
    fun countingPrograms(): Pair<Int, Int>? =
        cards.values.count { it.counted }.takeIf { it < cards.size }?.let { it to cards.size }

    /** The whole Offers page pass from 0 to 1, each program weighing the same; null off the Offers page. */
    fun offerPassFraction(): Float? =
        offerPasses.values.takeIf { it.isNotEmpty() }?.map { it.fraction }?.average()?.toFloat()?.coerceIn(0f, 1f)

    /** The shown card's position; a reader that knows no total takes it from the program's tally. */
    fun cardPosition(): String? = detail?.position(programId?.let { cards[it]?.total })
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

internal fun RefreshProgress?.stageLabel(page: RefreshPage? = null, withPosition: Boolean = true): String {
    val detail = this?.detail
    if (detail?.step == RefreshStep.PROCESSING_OFFER) {
        val position = detail.current?.let { " $it" + detail.total?.let { total -> " of $total" }.orEmpty() }.orEmpty()
        return "Adding offers$position"
    }
    if (detail?.step == RefreshStep.OFFERS_FOUND) return "Detecting offers"
    return detail?.let { if (withPosition) it.label() else it.stage() } ?: when (this?.phase) {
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
