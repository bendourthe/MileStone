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
        val ordinary = clauses.filter(::isOrdinaryInstruction).toSet()
        val cardConditions = Regex("[^.!?;\\n\\r]+").replace(viewerAccounts.replace(normalized, "streaming features")) { clause ->
            if (clause.value.trim().replace(Regex("\\s+"), " ") in ordinary) "purchase" else clause.value
        }.replace(Regex("\\s+"), " ").trim().replace(perCardRedemption, "purchase")
            .replace(purchaseQuantity, "purchase").replace(oneTimeRedemption, "redemption")
            .replace(eligibleInstruments, "purchase")
        if (!Regex("\\boffer\\b").containsMatchIn(restrictionText))
            return unverified(ChaseOfferRestrictionReason.MISSING_OFFER_MARKER)
        if (selection.containsMatchIn(cardConditions) ||
            qualifiedCardLimit.containsMatchIn(cardConditions) || uncertainCardCapacity.containsMatchIn(cardConditions) ||
            cardGroup.containsMatchIn(cardConditions))
            return unverified(ChaseOfferRestrictionReason.CARD_CAPACITY)
        for (sentence in clauses) {
            if (paidAction.containsMatchIn(sentence) || immediateFee.containsMatchIn(sentence) ||
                separateEnrollment.containsMatchIn(sentence) || addConsent.containsMatchIn(sentence) ||
                enrollmentFee.containsMatchIn(sentence))
                return unverified(ChaseOfferRestrictionReason.ACTIVATION_CLAUSE)
            if (chooseCard.containsMatchIn(sentence) || otherCard.containsMatchIn(sentence))
                return unverified(ChaseOfferRestrictionReason.CARD_CAPACITY)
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
    // A streaming product's household viewer allowance is independent of offer enrollment.
    private val viewerAccounts = Regex(
        "\\bcomes\\s+with\\s+\\p{N}+\\s+(?:(?:viewer|streaming)\\s+)?(?:accounts|profiles)\\s+per\\s+household" +
            "(?=,?\\s+so\\s+everyone\\s+can\\s+(?:watch|stream)\\b)")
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
        "\\b$capacityPrefix\\s+(?:$capacityWord\\s+){0,32}(?:cards?|accounts?)\\b")
    private val cardGroup = Regex("\\b(?:a|an)\\s+(?:$capacityWord\\s+){1,6}of\\s+(?:$capacityWord\\s+){0,8}(?:cards|accounts)\\b")
    private val paidAction = Regex("\\b(?:this|the) (?:action|addition|activation|enrollment|registration) (?:(?:will|does) )?(?:costs?|charges?|requires? (?:a )?(?:fee|payment))\\b")
    private val immediateFee = Regex(
        "(?<!no )\\b(?:fees?|payments?)\\b[^.!?;\\r\\n]{0,80}\\b(?:charged|collected|due|payable)\\b[^.!?;\\r\\n]{0,80}\\b(?:immediately|upfront|automatically)\\b" +
        "|\\b(?:charged|collected)\\b[^.!?;\\r\\n]{0,60}(?<!no )\\bfees? (?:immediately|upfront|automatically)\\b")
    // Shopping copy often uses "select", "choose", and "link". These words do not
    // require a new action unless they refer to payment, consent, registration or a different card.
    private val separateEnrollment = Regex(
        "\\b(?:enroll\\w*|register\\w*|subscribe\\w*|opt[ -]?in)\\b[^.!?;\\r\\n]{0,100}\\b" +
            "(?:membership|subscription|merchant|retailer|service|website|account|profile|program|plan)\\b" +
        "|\\b(?:link|assign|attach)\\s+(?:(?:this|the|your|an)\\s+)?(?:account|profile|card|membership|subscription|offer)\\b" +
        "|\\b(?:activate|claim)\\b[^.!?;\\r\\n]{0,60}\\b(?:with|on|through|via|at)\\s+(?:the |a )?" +
            "(?:merchant|retailer|website|partner)\\b")
    private val addConsent = Regex(
        "\\bby (?:adding|activating|enrolling|registering|claiming)\\b[^.!?;\\r\\n]{0,100}\\b" +
            "(?:agree|consent|authorize|accept|commit)\\b")
    private val enrollmentFee = Regex(
        "\\b(?:pay|incur|requires?)\\b[^.!?;\\r\\n]{0,50}\\b(?:activation|enrollment|registration)\\s+fees?\\b")
    private val otherCard = Regex(
        "\\b(?:add\\w*|activat\\w*)\\b[^.!?;\\r\\n]{0,60}\\b(?:to|on|with)\\s+(?:a\\s+)?" +
            "(?:another|different|alternate|separate|other)\\s+$cardModifiers(?:card|account)\\b")
    private val chooseCard = Regex(
        "\\b(?:choose|select|pick|assign)\\s+(?:which\\s+|any\\s+|one\\s+of\\s+)?" +
            "(?:(?:a|an|the|your|this)\\s+)?$cardModifiers(?:cards?|accounts?)\\b" +
        "|\\b(?:selection|choice)\\s+of\\s+(?:(?:a|an|the|your)\\s+)?$cardModifiers(?:cards?|accounts?)\\b" +
        "|\\b(?:card|account)\\s+of\\s+your\\s+choice\\b")
    private fun isOrdinaryInstruction(sentence: String): Boolean =
        beforePurchase.matches(sentence) || passiveBeforePurchase.matches(sentence) || oneRedemption.matches(sentence)

    private const val exactCard = "your ${cardModifiers}card"
    private const val purchase = "(?:(?:a|an) )?(?:(?:qualifying|eligible) )?purchase"
    private const val addOffer = "(?:add|activate) (?:this|the) offer(?: to $exactCard)?"
    private val passiveBeforePurchase = Regex(
        "(?:(?:this|the) )?offer must be (?:added|activated)(?: (?:to|on) $exactCard)? " +
        "before (?:(?:making|completing) $purchase(?: with $exactCard)?|(?:purchase|purchasing)|(?:using|paying with) $exactCard)")
    private val oneRedemption = Regex(
        "(?:(?:this|the) )?offer (?:(?:is )?valid(?: for)?|(?:may|can) be redeemed) " +
        "(?:one[ -]time(?: only)?|only once|once(?: only)?)" +
        "(?: per ${cardModifiers}card| (?:on|when making) $purchase(?: made)? with $exactCard)?")
    private val beforePurchase = Regex("(?:you (?:must|need to|will need to) )?(?:first )?$addOffer " +
        "(?:before (?:(?:you (?:make|complete)|making|completing) $purchase(?: with $exactCard)?|(?:you (?:use|pay with)|using|paying with) $exactCard)" +
        "|and then (?:make|complete) $purchase(?: with $exactCard)?)")
}
