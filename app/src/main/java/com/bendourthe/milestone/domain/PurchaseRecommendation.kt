package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.Currency

/**
 * Local purchase comparison (ADR-0011, plan v0.8.0 Phase 4). A pure calculation: no network, storage, issuer action or
 * external model. It estimates the incremental value one purchase earns on each selected owned card, separating
 * confirmed value from conditional value and naming every missing input instead of inventing one.
 *
 * Policies:
 * - Arithmetic is decimal; reward units are kept exact and money is rounded once per component, half-even, to the
 *   currency's minor unit (two digits when the currency is unknown to the platform).
 * - A rule rate is the total per major unit, so base and category never add up twice.
 * - No currency conversion: a card whose currency differs from the purchase is incomplete.
 * - Ties: equal confirmed values keep a stable order by label then card reference, and are flagged as tied.
 */

/** What the person is about to buy. [revision] identifies the query so an obsolete result can be discarded. */
data class PurchaseQuery(
    val amount: BigDecimal,
    val currency: String,
    val category: String?,
    val channel: PurchaseChannel?,
    val date: LocalDate,
    val nowEpochMs: Long,
    val revision: Long,
)

/**
 * Whether an offer is attached to this exact card and in what state the issuer last showed it. NO_LONGER_LISTED means
 * the issuer stopped showing it (used, withdrawn or ended); like EXPIRED it never counts.
 */
enum class OfferState { ADDED, AVAILABLE, DISCOVERED, EXPIRED, REDEEMED, INELIGIBLE, NO_LONGER_LISTED, UNKNOWN }

/** Whether an offer's minimum spend applies to one purchase or accumulates over the campaign. */
enum class ThresholdScope { PER_TRANSACTION, CUMULATIVE }

/** How sure the offer-terms reader is about the values it extracted from offer text. */
enum class ParseConfidence { HIGH, LOW, UNPARSED }

/**
 * One offer for one exact card, already resolved to typed values (Phase 5 builds these from canonical offers).
 * Exactly one of [fixedAmount], [percent] or [points] carries the reward. [maxReward] caps a percentage reward in money.
 * [priorProgress] is verified qualifying spend already made toward a cumulative threshold; null means unknown.
 * [remainingRedemptions] null means unknown. Dates are inclusive epoch days in the issuer's stated zone.
 */
data class OfferInput(
    val offerId: String,
    val merchantMatches: Boolean,
    val state: OfferState,
    val fixedAmount: BigDecimal?,
    val percent: BigDecimal?,
    val points: BigDecimal?,
    val minimumSpend: BigDecimal?,
    val thresholdScope: ThresholdScope?,
    val priorProgress: BigDecimal?,
    val maxReward: BigDecimal?,
    val remainingRedemptions: Int?,
    val channel: PurchaseChannel?,
    val startEpochDay: Long?,
    val endEpochDay: Long?,
    val lastConfirmedEpochMs: Long?,
    val confidence: ParseConfidence,
)

/** One owned card offered to the comparison, with everything already read; the calculator reads nothing itself. */
data class CardCandidate(
    val ref: OwnedCardRef,
    val label: String,
    val product: CardProductRecord?,
    val program: RewardProgram?,
    val custom: CustomProduct?,
    val assumptions: CardAssumptions,
    val offers: List<OfferInput> = emptyList(),
    /** A fee this purchase would add on this card (for example a known transaction fee); null when none is known. */
    val knownFee: BigDecimal? = null,
    /** True when a fee may apply but its amount is not known. */
    val feeUnknown: Boolean = false,
)

/** An input the comparison needs before it can say more. */
enum class MissingInput { CATEGORY, CHANNEL, UNIT_VALUE, BASE_RATE, CURRENCY_MATCH, CAP_USAGE, CARD_RULES, OFFER_PROGRESS }

enum class EstimateStatus { CONFIRMED, CONDITIONAL, INCOMPLETE }

enum class ComponentKind { EARNING, OFFER, FEE }

/**
 * One explained part of an estimate. [value] is money in the purchase currency (negative for a fee); null when it
 * cannot be valued (points without a unit value). [confirmed] false means it is only counted in the conditional total.
 */
data class ValueComponent(
    val kind: ComponentKind,
    val description: String,
    val units: BigDecimal?,
    val value: BigDecimal?,
    val confirmed: Boolean,
    /** The offer this component comes from, for opening its exact stored details; null for earning and fees. */
    val offerId: String? = null,
    /** When the issuer last confirmed this offer's state on a complete read; null when never. Shown beside the offer. */
    val confirmedEpochMs: Long? = null,
)

data class CardEstimate(
    val ref: OwnedCardRef,
    val label: String,
    val status: EstimateStatus,
    /** Confirmed value only; null when incomplete. */
    val confirmedValue: BigDecimal?,
    /** Confirmed plus conditional value; equals [confirmedValue] when nothing is conditional. */
    val possibleValue: BigDecimal?,
    val components: List<ValueComponent>,
    val assumptions: List<String>,
    val missing: Set<MissingInput>,
    val excludedOffers: List<String>,
    val tied: Boolean = false,
    /** When the card's library terms were last reviewed; null for custom or unreviewed cards. Shown beside the estimate. */
    val termsReviewedOn: LocalDate? = null,
)

/** The ordered comparison: complete estimates first by confirmed value, then incomplete ones. */
data class PurchaseComparison(
    val revision: Long,
    val estimates: List<CardEstimate>,
    /** Context the person can add to make more estimates complete; asked only when missing. */
    val requests: Set<MissingInput>,
) {
    /** The single best card, only when its estimate is fully confirmed and not tied; otherwise null. */
    val winner: CardEstimate? get() = estimates.firstOrNull()?.takeIf { it.status == EstimateStatus.CONFIRMED && !it.tied }

    /** The complete estimate with the highest possible value when conditions hold; shown when no winner is confirmed. */
    val bestPossible: CardEstimate? get() = estimates.filter { it.status != EstimateStatus.INCOMPLETE }.maxByOrNull { it.possibleValue ?: BigDecimal.ZERO }
}

/** A rejected query; nothing is calculated for it. */
class InvalidPurchase(val reasons: List<String>) : IllegalArgumentException(reasons.joinToString("; "))

object PurchaseRecommendation {
    /** An offer confirmation older than this is conditional (plan freshness contract). */
    const val OFFER_CONFIRMATION_MS = 24L * 60 * 60 * 1000
    private val MAX_AMOUNT = BigDecimal("1000000000")
    private val CURRENCY = Regex("^[A-Z]{3}$")
    private val HUNDRED = BigDecimal(100)

    fun validate(query: PurchaseQuery): List<String> = buildList {
        if (query.amount.signum() <= 0 || query.amount > MAX_AMOUNT || !ManualWalletLimits.bounded(query.amount)) {
            add("amount must be above 0 and at most 1,000,000,000 with at most 6 decimals")
        }
        if (!CURRENCY.matches(query.currency)) add("currency must be ISO 4217")
        query.category?.let { if (it.isBlank() || it.length > ManualWalletLimits.MAX_LABEL) add("category is not valid") }
    }

    fun compare(query: PurchaseQuery, candidates: List<CardCandidate>): PurchaseComparison {
        val reasons = validate(query)
        if (reasons.isNotEmpty()) throw InvalidPurchase(reasons)
        val estimates = candidates.map { estimate(query, it) }
        val complete = estimates.filter { it.status != EstimateStatus.INCOMPLETE }
            .sortedWith(compareByDescending<CardEstimate> { it.confirmedValue }.thenBy { it.label }.thenBy { it.ref.toString() })
        val tiedValues = complete.groupBy { it.confirmedValue }.filterValues { it.size > 1 }.keys
        val ordered = complete.map { it.copy(tied = it.confirmedValue in tiedValues) } +
            estimates.filter { it.status == EstimateStatus.INCOMPLETE }.sortedWith(compareBy<CardEstimate> { it.label }.thenBy { it.ref.toString() })
        return PurchaseComparison(query.revision, ordered, estimates.flatMap { it.missing }.toSet())
    }

    fun estimate(query: PurchaseQuery, card: CardCandidate): CardEstimate {
        val e = Builder(card)
        val currency = card.product?.currency ?: card.custom?.currency
        val unit = card.program?.unit ?: card.custom?.unit
        if (currency == null || unit == null) return e.incomplete(MissingInput.CARD_RULES, "the card's reward currency is unknown")
        if (currency != query.currency) return e.incomplete(MissingInput.CURRENCY_MATCH, "the card earns in $currency, not ${query.currency}")
        e.unit = unit
        e.currency = currency
        val unitValue = when (unit) {
            RewardUnit.CASH -> BigDecimal.ONE
            else -> card.assumptions.unitValue
        }
        earning(query, card, e)
        if (MissingInput.CARD_RULES !in e.missing && MissingInput.BASE_RATE !in e.missing) {
            card.offers.forEach { offer(query, card, it, unitValue, e) }
            fees(card, e)
        }
        if (unitValue == null) e.missing += MissingInput.UNIT_VALUE
        return e.build(unitValue, query.currency)
    }

    // ------------------------------------------------------------------------------------------------- earning

    private fun earning(query: PurchaseQuery, card: CardCandidate, e: Builder) {
        val category = query.category
        val override = card.assumptions.overrides.firstOrNull { it.category == (category ?: SpendCategory.BASE) }
        if (override != null) {
            e.earn(query.amount.multiply(override.rate), "Your rate: ${e.rate(override.rate)} on ${category ?: "everything else"}", true)
            e.assumptions += "Uses the rate you entered for this card"
            return
        }
        val rules = card.product?.rules ?: card.custom?.rules?.map { EarnRule(it.category, it.rate, PurchaseChannel.ANY, null, null, emptyList(), null, null) }
        if (rules.isNullOrEmpty() || (card.product != null && card.product.coverage == RuleCoverage.UNKNOWN)) {
            e.missing += MissingInput.CARD_RULES
            return
        }
        val baseOverride = card.assumptions.overrides.firstOrNull { it.category == SpendCategory.BASE }
        val base = rules.firstOrNull { it.category == SpendCategory.BASE && usable(card, it, query, e, record = false) }
        if (category == null) {
            e.missing += MissingInput.CATEGORY
            e.assumptions += "Category not given; only the base rate is shown"
        }
        val candidates = if (category == null) emptyList() else rules.filter { it.category == category }
        val chosen = candidates.firstOrNull { usable(card, it, query, e, record = true) }
        when {
            chosen != null -> applyRule(query, card, chosen, e)
            baseOverride != null -> e.earn(query.amount.multiply(baseOverride.rate), "Your rate: ${e.rate(baseOverride.rate)} on everything else", true)
            base != null -> {
                applyRule(query, card, base, e)
                // A partly reviewed card may have a bonus for this category that the library does not hold.
                if (category != null && card.product?.coverage == RuleCoverage.PARTIAL) {
                    e.conditional("The library does not have this card's rate for $category; its base rate is shown")
                }
            }
            else -> e.missing += MissingInput.BASE_RATE
        }
    }

    /** Whether a rule can apply to this purchase; conditions that are only uncertain are recorded and allowed. */
    private fun usable(card: CardCandidate, rule: EarnRule, query: PurchaseQuery, e: Builder, record: Boolean): Boolean {
        val product = card.product
        val freshness = product?.let { RewardRules.freshness(it, rule, query.date) } ?: RuleFreshness.UNREVIEWED
        if (freshness == RuleFreshness.EXPIRED || freshness == RuleFreshness.NOT_YET_EFFECTIVE) return false
        if (rule.channel != PurchaseChannel.ANY) {
            when (query.channel) {
                null -> if (record) {
                    e.conditional("Needs a ${rule.channel.name.lowercase().replace('_', ' ')} purchase")
                    e.missing += MissingInput.CHANNEL
                }
                rule.channel -> Unit
                else -> return false
            }
        }
        if (!record) return true
        when (freshness) {
            RuleFreshness.STALE -> e.conditional("Card terms were last reviewed more than ${RewardRules.MAX_REVIEW_AGE_DAYS} days ago")
            RuleFreshness.UNREVIEWED -> if (product != null) e.conditional("Card terms are not reviewed") else e.assumptions += "Uses the rates you entered for this card"
            else -> Unit
        }
        if (rule.activationRequired == true) e.conditional("Requires activation, which MileStone cannot confirm")
        // Condition text from the issuer's page (a portal, a date, a merchant type) is not machine-checked, so a bonus
        // rule that carries it is only possible. Base-rate notes are descriptive and stay confirmed.
        if (rule.category != SpendCategory.BASE && rule.exclusions.isNotEmpty()) {
            e.conditional("Applies only if: " + rule.exclusions.joinToString("; ").take(160))
        }
        return true
    }

    private fun applyRule(query: PurchaseQuery, card: CardCandidate, rule: EarnRule, e: Builder) {
        if (rule.category == SpendCategory.BASE) usable(card, rule, query, e, record = true)
        val name = if (rule.category == SpendCategory.BASE) "everything else" else rule.category
        val cap = rule.cap
        if (cap == null) {
            e.earn(query.amount.multiply(rule.rate), "${e.rate(rule.rate)} on $name", true)
            return
        }
        val usage = card.assumptions.capUsage.firstOrNull { it.category == rule.category }?.spent
        val used = usage ?: BigDecimal.ZERO
        if (usage == null) {
            e.missing += MissingInput.CAP_USAGE
            e.conditional("Spending already counted toward the ${plain(cap.amount)} cap is not entered; assumed none")
        }
        val room = (cap.amount - used).max(BigDecimal.ZERO)
        val inside = query.amount.min(room)
        val outside = query.amount - inside
        if (inside.signum() > 0) e.earn(inside.multiply(rule.rate), "${e.rate(rule.rate)} on $name up to the cap", true)
        if (outside.signum() > 0) e.earn(outside.multiply(cap.rateAfter), "${e.rate(cap.rateAfter)} beyond the cap", true)
    }

    // -------------------------------------------------------------------------------------------------- offers

    private fun offer(query: PurchaseQuery, card: CardCandidate, offer: OfferInput, unitValue: BigDecimal?, e: Builder) {
        val name = "Offer ${offer.offerId}"
        val today = query.date.toEpochDay()
        if (!offer.merchantMatches) return
        when (offer.state) {
            OfferState.EXPIRED, OfferState.REDEEMED, OfferState.INELIGIBLE, OfferState.NO_LONGER_LISTED ->
                return e.exclude("$name: ${offer.state.name.lowercase().replace('_', ' ')}")
            else -> Unit
        }
        if (offer.endEpochDay != null && today > offer.endEpochDay) return e.exclude("$name: expired")
        if (offer.startEpochDay != null && today < offer.startEpochDay) return e.exclude("$name: not started")
        if (offer.remainingRedemptions == 0) return e.exclude("$name: no redemptions left")
        if (offer.channel != null && offer.channel != PurchaseChannel.ANY && query.channel != null && query.channel != offer.channel) {
            return e.exclude("$name: needs a different purchase channel")
        }

        val reward = offerReward(query, offer, unitValue) ?: return e.exclude("$name: the offer text could not be read")
        val (units, valueBasis) = reward
        val reasons = mutableListOf<String>()
        if (offer.state != OfferState.ADDED) reasons += "not confirmed as added to this card"
        if (offer.confidence != ParseConfidence.HIGH) reasons += "terms read with low confidence"
        val confirmedAt = offer.lastConfirmedEpochMs
        if (confirmedAt == null || confirmedAt > query.nowEpochMs || query.nowEpochMs - confirmedAt > OFFER_CONFIRMATION_MS) {
            reasons += "issuer state not confirmed in the last 24 hours"
        }
        if (offer.remainingRedemptions == null) reasons += "remaining uses unknown"
        // The stored expiry is a calendar day without the issuer's time zone, so its last day may already be over.
        if (offer.endEpochDay != null && today == offer.endEpochDay) reasons += "ends today, and the issuer's time zone is unknown"
        if (offer.channel != null && offer.channel != PurchaseChannel.ANY && query.channel == null) reasons += "needs a ${offer.channel.name.lowercase().replace('_', ' ')} purchase"

        val minimum = offer.minimumSpend
        var qualifies = true
        if (minimum != null) {
            when (offer.thresholdScope) {
                ThresholdScope.PER_TRANSACTION -> qualifies = query.amount >= minimum
                ThresholdScope.CUMULATIVE -> {
                    val prior = offer.priorProgress
                    when {
                        prior == null -> {
                            reasons += "earlier qualifying spend unknown"
                            e.missing += MissingInput.OFFER_PROGRESS
                        }
                        prior >= minimum -> return e.exclude("$name: already qualified earlier, so this purchase adds nothing")
                        else -> qualifies = prior + query.amount >= minimum
                    }
                }
                null -> {
                    reasons += "unclear whether the minimum applies per purchase or in total"
                    qualifies = query.amount >= minimum
                }
            }
        }
        if (!qualifies) {
            e.components += ValueComponent(ComponentKind.OFFER, "$name: below the ${plain(minimum!!)} minimum", BigDecimal.ZERO, BigDecimal.ZERO, true, offer.offerId)
            return
        }
        val confirmed = reasons.isEmpty()
        val description = if (confirmed) "$name: qualifies" else "$name: may apply (${reasons.joinToString("; ")})"
        if (!confirmed) e.hasConditional = true
        e.components += ValueComponent(ComponentKind.OFFER, description, units, valueBasis, confirmed, offer.offerId, offer.lastConfirmedEpochMs)
    }

    /** The offer's reward as (units, money); money null when points have no unit value; null when unreadable. */
    private fun offerReward(query: PurchaseQuery, offer: OfferInput, unitValue: BigDecimal?): Pair<BigDecimal?, BigDecimal?>? {
        if (offer.confidence == ParseConfidence.UNPARSED) return null
        val provided = listOfNotNull(offer.fixedAmount, offer.percent, offer.points)
        if (provided.size != 1) return null
        return when {
            offer.fixedAmount != null -> null to offer.fixedAmount
            offer.percent != null -> {
                val raw = query.amount.multiply(offer.percent).divide(HUNDRED)
                null to (offer.maxReward?.let { raw.min(it) } ?: raw)
            }
            else -> offer.points to unitValue?.let { offer.points!!.multiply(it) }
        }
    }

    // ---------------------------------------------------------------------------------------------------- fees

    private fun fees(card: CardCandidate, e: Builder) {
        card.knownFee?.let { e.components += ValueComponent(ComponentKind.FEE, "Known fee for this purchase", null, it.negate(), true) }
        if (card.feeUnknown) e.conditional("A fee may apply; its amount is unknown")
    }

    private fun plain(value: BigDecimal): String = value.stripTrailingZeros().toPlainString()

    private class Builder(val card: CardCandidate) {
        var unit: RewardUnit? = null
        var currency: String = ""

        /** A rate in the card's own terms: "3 points per 1 USD", "2 miles per 1 CAD" or "1.5% back". */
        fun rate(value: BigDecimal): String = when (unit) {
            RewardUnit.CASH -> "${plain(value.multiply(HUNDRED))}% back"
            RewardUnit.MILES -> "${plain(value)} miles per 1 $currency"
            else -> "${plain(value)} points per 1 $currency"
        }

        val components = mutableListOf<ValueComponent>()
        val assumptions = mutableListOf<String>()
        val missing = mutableSetOf<MissingInput>()
        val excluded = mutableListOf<String>()
        var hasConditional = false
        private var earningConfirmed = true

        fun earn(units: BigDecimal, description: String, confirmed: Boolean) {
            components += ValueComponent(ComponentKind.EARNING, description, units, null, confirmed && earningConfirmed)
        }

        fun conditional(note: String) {
            assumptions += note
            hasConditional = true
            earningConfirmed = false
            components.replaceAll { if (it.kind == ComponentKind.EARNING) it.copy(confirmed = false) else it }
        }

        fun exclude(reason: String) {
            excluded += reason
        }

        fun incomplete(input: MissingInput, note: String): CardEstimate {
            missing += input
            assumptions += note
            return CardEstimate(card.ref, card.label, EstimateStatus.INCOMPLETE, null, null, components, assumptions, missing, excluded,
                termsReviewedOn = card.product?.review?.verifiedOn)
        }

        fun build(unitValue: BigDecimal?, currency: String): CardEstimate {
            val scale = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)
            val valued = components.map { component ->
                val money = when {
                    component.kind == ComponentKind.EARNING -> unitValue?.let { component.units!!.multiply(it) }
                    else -> component.value
                }
                component.copy(value = money?.setScale(scale, RoundingMode.HALF_EVEN))
            }
            // Earning is required; only missing context that blocks a number makes the estimate incomplete.
            val blocking = missing - setOf(MissingInput.CATEGORY, MissingInput.CHANNEL, MissingInput.CAP_USAGE, MissingInput.OFFER_PROGRESS)
            if (blocking.isNotEmpty() || valued.none { it.kind == ComponentKind.EARNING }) {
                return CardEstimate(card.ref, card.label, EstimateStatus.INCOMPLETE, null, null, valued, assumptions, missing, excluded,
                    termsReviewedOn = card.product?.review?.verifiedOn)
            }
            val zero = BigDecimal.ZERO.setScale(scale)
            val confirmedValue = valued.filter { it.confirmed }.fold(zero) { sum, c -> sum + (c.value ?: BigDecimal.ZERO) }
            val possible = valued.fold(zero) { sum, c -> sum + (c.value ?: BigDecimal.ZERO) }
            val status = if (hasConditional || MissingInput.CATEGORY in missing) EstimateStatus.CONDITIONAL else EstimateStatus.CONFIRMED
            return CardEstimate(card.ref, card.label, status, confirmedValue, possible, valued, assumptions, missing, excluded,
                termsReviewedOn = card.product?.review?.verifiedOn)
        }
    }
}
