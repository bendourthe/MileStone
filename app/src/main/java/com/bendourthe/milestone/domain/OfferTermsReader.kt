package com.bendourthe.milestone.domain

import java.math.BigDecimal

/**
 * Reads typed values from an offer's stored title, description and terms (plan v0.8.0 T013/T014, owner decision
 * 2026-12-11). The shipped v0.6 offer model keeps the reward only as text, so this reader recognizes a small set of
 * documented phrasings (development/offer-contract.md) and reports how sure it is.
 *
 * It never throws and never guesses: text it cannot read is UNPARSED; text whose parts disagree, or whose minimum spend
 * does not say whether it applies per purchase or in total, is LOW. Only HIGH readings can become confirmed value.
 * It reads text only; it never changes, fetches or acts on an offer.
 */
data class OfferTerms(
    val fixedAmount: BigDecimal?,
    val percent: BigDecimal?,
    val points: BigDecimal?,
    val pointsPerDollar: BigDecimal?,
    val minimumSpend: BigDecimal?,
    val thresholdScope: ThresholdScope?,
    /** The most money (fixed or percent offers) or points (per-dollar offers) the offer pays in total. */
    val maxReward: BigDecimal?,
    /** How many times the offer can be used; null when the text does not say. */
    val maxUses: Int?,
    val channel: PurchaseChannel?,
    val confidence: ParseConfidence,
) {
    companion object {
        val UNPARSED = OfferTerms(null, null, null, null, null, null, null, null, null, ParseConfidence.UNPARSED)
    }
}

object OfferTermsReader {
    /** Longer text than this is not read at all; the stored model already bounds each field below it. */
    private const val MAX_CHARS = 32_768

    private const val MONEY = """\$\s?(\d{1,3}(?:,\d{3})+|\d{1,9})(?:\.(\d{2}))?"""
    private const val COUNT = """(\d{1,3}(?:,\d{3})+|\d{1,9})"""

    private val SPEND_GET = Regex("""spend\s+$MONEY\s+or\s+more[^.;]*?(?:get|receive)\s+$MONEY\s+back""", RegexOption.IGNORE_CASE)
    private val SPEND_EARN_POINTS = Regex("""spend\s+$MONEY\s+or\s+more[^.;]*?earn\s+$COUNT\s+(?:bonus\s+)?(?:[a-z+ ]+\s)?points""", RegexOption.IGNORE_CASE)
    private val CASH_ON_PURCHASE = Regex("""$MONEY\s+(?:cash\s+)?back\s+on\s+(?:a\s+(?:single\s+)?purchase|purchases)\s+of\s+$MONEY\s+or\s+more""", RegexOption.IGNORE_CASE)
    // The lookbehind keeps "150%" from being read as "50%".
    private val PERCENT_BACK = Regex("""(?<![\d.,])(\d{1,2}(?:\.\d{1,2})?)\s?%\s+(?:cash\s+)?back""", RegexOption.IGNORE_CASE)
    private val POINTS_PER_DOLLAR = Regex("""earn\s+\+?\s?(\d{1,2})\s+(?:[a-z+ ]+\s)?points?\s+per\s+(?:eligible\s+)?dollar""", RegexOption.IGNORE_CASE)
    /** A minimum spend stated for any kind of reward ("on a single purchase of $100 or more", "spend $50 or more"). */
    private val MINIMUM = Regex("""(?:spend|purchases?\s+of)\s+$MONEY\s+or\s+more""", RegexOption.IGNORE_CASE)
    /** A cap on qualifying spending ("on up to $500 of purchases"), not on the reward. */
    private val SPEND_CAP = Regex("""up\s+to\s+$MONEY\s+(?:of|in)\s+(?:eligible\s+|qualifying\s+)?(?:purchases|spend(?:ing)?)""", RegexOption.IGNORE_CASE)
    private val OR_MORE = Regex("""\bor\s+more\b""", RegexOption.IGNORE_CASE)
    private val UP_TO_MONEY = Regex("""up\s+to\s+(?:a\s+total\s+of\s+)?$MONEY""", RegexOption.IGNORE_CASE)
    private val UP_TO_POINTS = Regex("""up\s+to\s+(?:a\s+total\s+of\s+)?$COUNT\s+(?:[a-z+ ]+\s)?points""", RegexOption.IGNORE_CASE)
    private val TIMES = Regex("""up\s+to\s+(\d{1,2})\s+times""", RegexOption.IGNORE_CASE)
    private val ONCE = Regex("""\b(?:one[- ]time|limit(?:ed)?\s+(?:to\s+)?(?:one|1)\s+(?:use|redemption|time))\b""", RegexOption.IGNORE_CASE)
    private val PER_TRANSACTION = Regex("""\b(?:single\s+(?:purchase|transaction)|one\s+transaction|in\s+one\s+purchase|a\s+purchase\s+of|per\s+(?:purchase|transaction))\b""", RegexOption.IGNORE_CASE)
    private val CUMULATIVE = Regex("""\b(?:one\s+or\s+more\s+(?:purchases|transactions)|in\s+total|cumulative(?:ly)?|total\s+(?:eligible\s+)?(?:spend|purchases))\b""", RegexOption.IGNORE_CASE)
    private val ONLINE = Regex("""\bonline\s+only\b|\bvalid\s+(?:only\s+)?online\b""", RegexOption.IGNORE_CASE)
    private val IN_PERSON = Regex("""\bin[- ]store\s+only\b|\bvalid\s+(?:only\s+)?in[- ]store\b""", RegexOption.IGNORE_CASE)

    fun read(title: String, description: String?, terms: String?): OfferTerms {
        val text = listOfNotNull(title, description, terms).joinToString(" \n ")
        if (text.length > MAX_CHARS || text.isBlank()) return OfferTerms.UNPARSED
        var conflict = false

        // The reward: exactly one kind must be found, with one consistent value.
        val spendGet = SPEND_GET.findAll(text).map { money(it, 1) to money(it, 3) }.toSet()
        val spendPoints = SPEND_EARN_POINTS.findAll(text).map { money(it, 1) to count(it.groupValues[3]) }.toSet()
        val cashOnPurchase = CASH_ON_PURCHASE.findAll(text).map { money(it, 3) to money(it, 1) }.toSet()
        val percents = PERCENT_BACK.findAll(text).map { BigDecimal(it.groupValues[1]) }.toSet()
        val perDollar = POINTS_PER_DOLLAR.findAll(text).map { BigDecimal(it.groupValues[1]) }.toSet()

        val fixedPairs = spendGet + cashOnPurchase
        val kinds = listOf(fixedPairs.isNotEmpty(), spendPoints.isNotEmpty(), percents.isNotEmpty(), perDollar.isNotEmpty()).count { it }
        if (kinds == 0) return OfferTerms.UNPARSED
        if (kinds > 1 || fixedPairs.size > 1 || spendPoints.size > 1 || percents.size > 1 || perDollar.size > 1) conflict = true

        var fixed: BigDecimal? = null
        var points: BigDecimal? = null
        var percent: BigDecimal? = null
        var rate: BigDecimal? = null
        var minimum: BigDecimal? = null
        when {
            fixedPairs.isNotEmpty() -> fixedPairs.first().let { (min, reward) -> minimum = min; fixed = reward }
            spendPoints.isNotEmpty() -> spendPoints.first().let { (min, reward) -> minimum = min; points = reward }
            percents.isNotEmpty() -> percent = percents.first()
            else -> rate = perDollar.first()
        }
        if (percent != null && percent!! > BigDecimal(100)) return OfferTerms.UNPARSED

        // Percentage and per-dollar offers can also state a minimum spend; it must never be dropped.
        if (minimum == null) {
            val minima = MINIMUM.findAll(text).map { money(it, 1) }.toSet()
            if (minima.size > 1) conflict = true
            minimum = minima.firstOrNull()
        }
        // "or more" that no pattern explained may be a threshold this reader cannot read: never HIGH.
        if (minimum == null && OR_MORE.containsMatchIn(text)) conflict = true

        val spendCaps = SPEND_CAP.findAll(text).toList()
        if (spendCaps.map { money(it, 1) }.toSet().size > 1) conflict = true
        val capRanges = spendCaps.map { it.range }
        val maxMoney = UP_TO_MONEY.findAll(text).filter { m -> capRanges.none { m.range.first in it } }.map { money(it, 1) }.toSet()
        val maxPoints = UP_TO_POINTS.findAll(text).map { count(it.groupValues[1]) }.toSet()
        val spendCapReward = spendCaps.firstOrNull()?.let { cap -> percent?.let { money(cap, 1).multiply(it).divide(BigDecimal(100)) } }
        val maxReward = when {
            // A spend cap and a stated reward cap together: the smaller one binds; several reward caps conflict.
            percent != null && spendCapReward != null -> {
                if (maxMoney.size > 1) conflict = true
                (maxMoney + spendCapReward).min()
            }
            percent != null -> maxMoney.singleOrNull().also { if (maxMoney.size > 1) conflict = true }
            rate != null -> maxPoints.singleOrNull().also { if (maxPoints.size > 1) conflict = true }
            else -> null
        }
        val times = TIMES.findAll(text).map { it.groupValues[1].toInt() }.toSet()
        if (times.size > 1) conflict = true
        val uses = times.singleOrNull() ?: if (ONCE.containsMatchIn(text)) 1 else null

        val perTransaction = PER_TRANSACTION.containsMatchIn(text)
        val cumulative = CUMULATIVE.containsMatchIn(text)
        val scope = when {
            minimum == null -> null
            perTransaction && !cumulative -> ThresholdScope.PER_TRANSACTION
            cumulative && !perTransaction -> ThresholdScope.CUMULATIVE
            else -> null
        }
        val online = ONLINE.containsMatchIn(text)
        val inPerson = IN_PERSON.containsMatchIn(text)
        val channel = when {
            online && inPerson -> { conflict = true; null }
            online -> PurchaseChannel.ONLINE
            inPerson -> PurchaseChannel.IN_PERSON
            else -> PurchaseChannel.ANY
        }
        val confidence = if (conflict || (minimum != null && scope == null)) ParseConfidence.LOW else ParseConfidence.HIGH
        return OfferTerms(fixed, percent, points, rate, minimum, scope, maxReward, uses, channel, confidence)
    }

    private fun money(match: MatchResult, group: Int): BigDecimal {
        val whole = match.groupValues[group].replace(",", "")
        val cents = match.groupValues[group + 1]
        return BigDecimal(if (cents.isEmpty()) whole else "$whole.$cents")
    }

    private fun count(text: String): BigDecimal = BigDecimal(text.replace(",", ""))
}
