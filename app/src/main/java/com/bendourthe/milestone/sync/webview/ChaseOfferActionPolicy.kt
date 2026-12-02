package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import java.text.Normalizer
import java.util.Locale

internal enum class ChaseOfferRestrictionReason {
    CONTEXT, TEXT_SIZE, EMPTY_TEXT, UNSAFE_TEXT, UNSUPPORTED_SCRIPT, MISSING_OFFER_MARKER, CARD_CAPACITY, ACTIVATION_CLAUSE
}

/** Native policy for the pinned ordinary Chase Add control, after a fresh exact-card issuer view.
 * Chase's published rule is per-card, with no unused-offer penalty or offer-count ceiling.
 * Purchase/redemption conditions do not select another card or enroll a paid service here.
 * Unsupported activation clauses and possible cross-card selection stay visibly unverified.
 * This policy alone cannot grant a role, source binding, command, or browser action permission.
 */
internal object ChaseOfferActionPolicy {
    fun restriction(offer: MerchantOffer, hasAddControl: Boolean, nowEpochMs: Long,
                    onUnverified: (ChaseOfferRestrictionReason) -> Unit = {}): OfferRestriction {
        fun unverified(reason: ChaseOfferRestrictionReason): OfferRestriction {
            onUnverified(reason)
            return OfferRestriction.Unverified
        }
        if (offer.card.programId != "chase" || !offer.sourceFresh || !hasAddControl || offer.enrollment != OfferEnrollment.NOT_ADDED ||
            offer.expiryEpochDay?.let { it >= Math.floorDiv(nowEpochMs, 86_400_000L) } != true)
            return unverified(ChaseOfferRestrictionReason.CONTEXT)
        // The pinned issuer details component displays reward/marketing copy and dedicated terms together.
        if (offer.description.orEmpty().length > 8192 || offer.terms.orEmpty().length > 16_384)
            return unverified(ChaseOfferRestrictionReason.TEXT_SIZE)
        val terms = listOfNotNull(offer.description, offer.terms).filter(String::isNotBlank).distinct()
            .joinToString("\n\n").takeIf(String::isNotBlank) ?: return unverified(ChaseOfferRestrictionReason.EMPTY_TEXT)
        // Invisible directional/format characters cannot conceal an activation or selection clause.
        if (terms.any { Character.getType(it) == Character.FORMAT.toInt() || it.isISOControl() && it !in "\n\r\t" })
            return unverified(ChaseOfferRestrictionReason.UNSAFE_TEXT)
        val normalized = Normalizer.normalize(terms, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        if (normalized.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN })
            return unverified(ChaseOfferRestrictionReason.UNSUPPORTED_SCRIPT)
        val restrictionText = normalized.replace(Regex("\\s+"), " ").trim()
        val clauses = normalized.split(Regex("[.!?;\\n\\r]+")).map { it.trim().replace(Regex("\\s+"), " ") }
        // Recognized purchase/redemption conditions do not limit how many cards may add the offer.
        // Unsupported-action checks below still inspect every original clause.
        var cardConditions = restrictionText.replace(perCardRedemption, "purchase")
            .replace(purchaseQuantity, "purchase").replace(oneTimeRedemption, "redemption")
            .replace(eligibleInstruments, "purchase")
        for (sentence in clauses) if (beforePurchase.matches(sentence))
            cardConditions = cardConditions.replace(sentence, "purchase")
        if (!Regex("\\boffer\\b").containsMatchIn(restrictionText))
            return unverified(ChaseOfferRestrictionReason.MISSING_OFFER_MARKER)
        if (selection.containsMatchIn(cardConditions) ||
            qualifiedCardLimit.containsMatchIn(cardConditions) || uncertainCardCapacity.containsMatchIn(cardConditions) ||
            cardGroup.containsMatchIn(cardConditions))
            return unverified(ChaseOfferRestrictionReason.CARD_CAPACITY)
        for (sentence in clauses) {
            if (paidAction.containsMatchIn(sentence) || immediateFee.containsMatchIn(sentence) ||
                activation.containsMatchIn(sentence) && !beforePurchase.matches(sentence))
                return unverified(ChaseOfferRestrictionReason.ACTIVATION_CLAUSE)
        }
        return OfferRestriction.Ordinary
    }
    private const val cardModifiers = "(?:(?:eligible|qualifying|participating|chase|credit|debit)\\s+){0,4}"
    private val perCardRedemption = Regex(
        "\\b(?:(?:one|single)[ -]time(?:\\s+only)?|(?:one|single|first|initial)(?:[ -]time)?\\s+(?:(?:qualifying|eligible)\\s+)?(?:purchase|transaction|payment|redemption|use|statement\\s+credit|cash\\s*back|rebate|credit|bonus)(?:\\s+only)?)\\s+per\\s+${cardModifiers}card\\b(?=\\s*(?:[.!?;,]|$))")
    private val eligibleInstruments = Regex(
        "\\b(?:only\\s+)?(?:valid|available)\\s+(?:only\\s+)?(?:on|for)\\s+(?:(?:your|the|all)\\s+)?$cardModifiers(?:cards?|accounts?)\\b(?:\\s+only)?(?=\\s*(?:[.!?;]|$))")
    private val purchaseQuantity = Regex("\\b(?:one|single|first|initial)\\s+(?:(?:qualifying|eligible)\\s+)?(?:purchase|transaction|payment)\\b(?=\\s+(?:with|using|made|at|from|on)\\b)")
    private val oneTimeRedemption = Regex("\\bone[ -]time\\s+(?:cash\\s*back|rebate|credit|bonus)\\b")
    private val selection = Regex(
        "\\b(?:one|single|first|initial|sole|unique|either|whichever)\\b[^.!?;\\n\\r]{0,200}\\b(?:cards?|accounts?|customers?|cardmembers?|cardholders?|households?|persons?)\\b" +
        "|\\b(?:across|between|combined|shared)\\b[^.!?;\\n\\r]{0,120}\\b(?:cards|accounts|cardmembers|cardholders)\\b" +
        "|\\bper\\s+(?:customer|person|household|card(?:[\\s\\p{Pd}]*|['\\u2019]s\\s+)(?:member|holder))\\b" +
        "|\\b(?:\\p{N}+|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|several|both)[\\s-]+(?:of\\s+(?:your|the)\\s+)?(?:(?:eligible|qualifying|participating|connected|chase|credit|debit)\\s+){0,4}(?:cards?|accounts?)\\b" +
        "|\\baccount[ -]wide\\b")
    // Unknown brands/adjectives do not turn an explicit card-count limit into an ordinary offer.
    // Currency/percentage amounts are not card counts; periods remain allowed for issuer abbreviations.
    private val qualifiedCardLimit = Regex("\\b(?:limit(?:ed)?\\s+(?:to|of)|maximum(?:\\s+of)?|at\\s+most|no\\s+more\\s+than|up\\s+to|restricted\\s+to|capped\\s+at|(?:valid|available)\\s+(?:on|for))\\s+(?:\\p{N}+|one|two|three|four|five|six|seven|eight|nine|ten)[\\s-]+[^%\\p{Sc};\\r\\n]{0,160}\\b(?:cards?|accounts?)\\b")
    // Quantity words are open-ended. Keep explicit card-capacity noun phrases pending,
    // while purchase/payment verbs and monetary amounts cannot become card counts.
    private const val capacityWord = "(?!(?:purchas\\w*|transactions?|payments?|pay\\w*|spend\\w*|charg\\w*|when|if|using|with|made|make|before|after|during|gift)\\b)[\\p{L}\\p{N}][\\p{L}\\p{N}.'-]*"
    private const val capacityPrefix = "(?:limit(?:ed)?\\s+(?:to|of)|maximum(?:\\s+of)?|at\\s+most|no\\s+more\\s+than|up\\s+to|restricted\\s+to|capped\\s+at|only|(?:valid|available)\\s+(?:on|for))"
    private val uncertainCardCapacity = Regex(
        "\\b$capacityPrefix\\s+(?:$capacityWord\\s+){0,12}(?:cards?|accounts?)\\b" +
        // Longer ambiguous capacity clauses never become proof of ordinary terms.
        "|\\b$capacityPrefix\\s+(?:$capacityWord\\s+){13}" +
        "|\\b(?:valid|available)\\s+(?:on|for)\\s+(?:$capacityWord\\s+){7}")
    private val cardGroup = Regex("\\b(?:a|an)\\s+(?:$capacityWord\\s+){1,6}of\\s+(?:$capacityWord\\s+){0,8}(?:cards|accounts)\\b")
    private val paidAction = Regex("\\b(?:this|the) (?:action|addition|activation|enrollment|registration) (?:(?:will|does) )?(?:costs?|charges?|requires? (?:a )?(?:fee|payment))\\b")
    private val immediateFee = Regex(
        "(?<!no )\\b(?:fees?|payments?)\\b[^.!?;\\r\\n]{0,80}\\b(?:charged|collected|due|payable)\\b[^.!?;\\r\\n]{0,80}\\b(?:immediately|upfront|automatically)\\b" +
        "|\\b(?:charged|collected)\\b[^.!?;\\r\\n]{0,60}(?<!no )\\bfees? (?:immediately|upfront|automatically)\\b")
    private val activation = Regex("\\b(?:add(?:ed|ing|s)?|activat\\w*|enroll\\w*|register\\w*|select\\w*|choos\\w*|choic\\w*|pick\\w*|opt[ -]?in|assign\\w*|attach\\w*|claim\\w*|elect\\w*|link\\w*)\\b")
    private const val exactCard = "your ${cardModifiers}card"
    private const val purchase = "(?:(?:a|an) )?(?:(?:qualifying|eligible) )?purchase"
    private const val addOffer = "(?:add|activate) (?:this|the) offer(?: to $exactCard)?"
    private val beforePurchase = Regex("(?:you (?:must|need to|will need to) )?(?:first )?$addOffer " +
        "(?:before (?:(?:you (?:make|complete)|making|completing) $purchase(?: with $exactCard)?|(?:you (?:use|pay with)|using|paying with) $exactCard)" +
        "|and then (?:make|complete) $purchase(?: with $exactCard)?)")
}
