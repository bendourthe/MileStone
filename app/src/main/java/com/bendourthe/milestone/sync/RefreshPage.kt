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

enum class RefreshStep { DETECTING_CARDS, CARDS_FOUND, READING_CARD, READING_TRACKERS, READING_DETAILS, CARD_READ, CARD_PARTIAL, CARD_NOT_READ, READING_TERMS, READING_OFFER_TERMS, OFFERS_FOUND, CHECKING_OFFER, ADDING_OFFER, PROCESSING_OFFER, REMOVING_OFFERS }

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
            RefreshStep.READING_OFFER_TERMS -> "Reading offer terms$offer"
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
 * One program's place in the Offers page pass (owner rules 2026-12-20: one bar from 0 to 100% over the whole process,
 * and the bar follows time, so counting cannot fill most of it when many offers remain to add). Work is weighed in
 * estimated seconds from phone logs: a sign-in about 15 s, a card's offers about 4 s, an added offer about 4 s, and an
 * offer opened for its terms about 2 s (Chase, once per offer).
 * [cards] is the stored card count, or null when none is stored; a card read beyond it raises the count.
 */
data class OfferPassTally(
    val stage: OfferPassStage = OfferPassStage.SIGNING_IN,
    val cards: Int? = null,
    val read: Set<CardKey> = emptySet(),
    val started: Set<CardKey> = emptySet(),
    /** Per card: offers opened for their terms, and offers missing terms. */
    val terms: Map<CardKey, Pair<Int, Int>> = emptyMap(),
    val added: Int = 0,
    val toAdd: Int = 0,
    val cleaned: Int = 0,
    val toClean: Int = 0,
) {
    /** Moves to [to] (never back); [done] of [total] are offers added, or outdated offers removed. */
    fun advance(to: OfferPassStage, done: Int = 0, total: Int = 0): OfferPassTally {
        if (to < stage) return this
        val next = if (to > stage) copy(stage = to) else this
        return when (to) {
            OfferPassStage.ADDING_OFFERS -> next.copy(added = done.coerceIn(0, maxOf(total, 0)), toAdd = maxOf(total, 0))
            OfferPassStage.REWRITING_LIST -> next.copy(cleaned = done.coerceIn(0, maxOf(total, 0)), toClean = maxOf(total, 0))
            else -> next
        }
    }

    fun cardRead(card: CardKey): OfferPassTally =
        if (stage > OfferPassStage.READING_CARDS) this else copy(stage = OfferPassStage.READING_CARDS, read = read + card)

    /** A reader that reports no result per card (Amex) finished the card before it when it opens the next one. */
    fun cardStarted(card: CardKey): OfferPassTally =
        if (stage > OfferPassStage.READING_CARDS) this else copy(stage = OfferPassStage.READING_CARDS, started = started + card)

    fun termsRead(card: CardKey, done: Int, total: Int): OfferPassTally = if (stage > OfferPassStage.READING_CARDS) this
        else copy(stage = OfferPassStage.READING_CARDS, terms = terms + (card to (done.coerceIn(0, maxOf(total, 0)) to maxOf(total, 0))))

    private val cardsRead: Int get() = maxOf(read.size, started.size - 1, 0)
    private val termsOpened: Int get() = terms.values.sumOf { it.first }
    private val termsMissing: Int get() = terms.values.sumOf { it.second }

    /** True once this program knows how many offers it must add: its cards are all read. */
    val counted: Boolean get() = stage >= OfferPassStage.ADDING_OFFERS

    /** Seconds of counting work (sign-in, finding cards, reading each card) and the part already done. */
    val countTotal: Float get() = SIGN_IN + FIND + CARD * maxOf(cards ?: (cardsRead + 1), cardsRead, 1) + TERMS * termsMissing
    val countDone: Float get() = when (stage) {
        OfferPassStage.SIGNING_IN -> 0f
        OfferPassStage.FINDING_CARDS -> SIGN_IN
        OfferPassStage.READING_CARDS -> SIGN_IN + FIND + CARD * cardsRead + TERMS * termsOpened
        else -> countTotal
    }

    /** Seconds of action work (adding offers, then removing outdated ones), known once [counted]. */
    val actionTotal: Float get() = ADD * toAdd + CLEANUP
    val actionDone: Float get() = when (stage) {
        OfferPassStage.ADDING_OFFERS -> ADD * added
        OfferPassStage.REWRITING_LIST -> ADD * toAdd + CLEANUP * (if (toClean > 0) cleaned.toFloat() / toClean else 0f)
        OfferPassStage.DONE -> actionTotal
        else -> 0f
    }

    internal companion object {
        const val SIGN_IN = 15f
        const val FIND = 3f
        const val CARD = 4f
        const val ADD = 4f
        const val TERMS = 2f
        const val CLEANUP = 3f
        /** The bar's part for counting while any program has not finished counting. */
        const val COUNTING_SHARE = 0.2f
    }
}

data class RefreshProgress(val target: RefreshTarget, val completedPrograms: Int, val totalPrograms: Int,
    val programId: String? = null, val card: CardKey? = null, val phase: RefreshPhase = RefreshPhase.CONNECTING, val cardLabel: String? = null, val detail: RefreshDetail? = null,
    /** Benefits page only: each program's card tally, so the bar advances per card across programs. */
    val cards: Map<String, CardTally> = emptyMap(),
    /** Offers page only: each program's pass, combined into one bar from 0 to 100%. */
    val offerPasses: Map<String, OfferPassTally> = emptyMap(),
    /** The bar's last shown value: newly found work (more terms to read) never moves it back. */
    val offerPassFloor: Float = 0f) {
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

    /**
     * The whole Offers page pass from 0 to 1, by estimated time; null off the Offers page. Until every program has
     * counted its offers, counting fills up to [OfferPassTally.COUNTING_SHARE]; then the known adding work sets the
     * rest, and the bar never shows less than that counting share.
     */
    fun offerPassFraction(): Float? {
        val passes = offerPasses.values.takeIf { it.isNotEmpty() } ?: return null
        val countTotal = passes.sumOf { it.countTotal.toDouble() }
        val countDone = passes.sumOf { it.countDone.toDouble() }
        val shown = if (!passes.all { it.counted })
            (OfferPassTally.COUNTING_SHARE * countDone / countTotal).toFloat().coerceIn(0f, OfferPassTally.COUNTING_SHARE)
        else {
            val actionTotal = passes.sumOf { it.actionTotal.toDouble() }
            val actionDone = passes.sumOf { it.actionDone.toDouble() }
            ((countTotal + actionDone) / (countTotal + actionTotal)).toFloat().coerceIn(OfferPassTally.COUNTING_SHARE, 1f)
        }
        return maxOf(shown, offerPassFloor).coerceAtMost(1f)
    }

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
