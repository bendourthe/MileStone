package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import java.text.Normalizer
import java.util.Locale

/** Native policy for the pinned ordinary Chase Add control, after a fresh exact-card issuer view.
 * Chase's published rule is per-card, with no unused-offer penalty or offer-count ceiling.
 * Purchase/redemption conditions do not select another card or enroll a paid service here.
 * Unsupported activation clauses and possible cross-card selection stay visibly unverified.
 * This policy alone cannot grant a role, source binding, command, or browser action permission.
 */
internal object ChaseOfferActionPolicy {
    fun restriction(offer: MerchantOffer, hasAddControl: Boolean, nowEpochMs: Long): OfferRestriction {
        if (offer.card.programId != "chase" || !offer.sourceFresh || !hasAddControl || offer.enrollment != OfferEnrollment.NOT_ADDED ||
            offer.expiryEpochDay?.let { it >= Math.floorDiv(nowEpochMs, 86_400_000L) } != true)
            return OfferRestriction.Unverified
        val terms = offer.terms?.takeIf { it.isNotBlank() && it.length <= 16_384 } ?: return OfferRestriction.Unverified
        // Invisible directional/format characters cannot conceal an activation or selection clause.
        if (terms.any { Character.getType(it) == Character.FORMAT.toInt() || it.isISOControl() && it !in "\n\r\t" })
            return OfferRestriction.Unverified
        val normalized = Normalizer.normalize(terms, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        if (normalized.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN })
            return OfferRestriction.Unverified
        if (!Regex("\\boffer\\b").containsMatchIn(normalized) || selection.containsMatchIn(normalized) ||
            qualifiedCardLimit.containsMatchIn(normalized))
            return OfferRestriction.Unverified
        for (clause in normalized.split(Regex("[.!?;\\n\\r]+"))) {
            val sentence = clause.trim().replace(Regex("\\s+"), " ")
            if (activation.containsMatchIn(sentence) && !beforePurchase.matches(sentence))
                return OfferRestriction.Unverified
        }
        return OfferRestriction.Ordinary
    }
    private val selection = Regex(
        "\\b(?:one|single|first|initial|sole|unique|either|whichever)\\b[^.!?;\\n\\r]{0,200}\\b(?:cards?|accounts?|customers?|cardmembers?|cardholders?|households?|persons?)\\b" +
        "|\\b(?:across|between|combined|shared)\\b[^.!?;\\n\\r]{0,120}\\b(?:cards|accounts|cardmembers|cardholders)\\b" +
        "|\\bper\\s+(?:customer|person|household|cardmember|cardholder)\\b" +
        "|\\b(?:\\p{N}+|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|several|both)[\\s-]+(?:of\\s+(?:your|the)\\s+)?(?:(?:eligible|qualifying|participating|connected|chase|credit|debit)\\s+){0,4}(?:cards?|accounts?)\\b" +
        "|\\baccount[ -]wide\\b")
    // Unknown brands/adjectives do not turn an explicit card-count limit into an ordinary offer.
    // Currency/percentage amounts are not card counts; periods remain allowed for issuer abbreviations.
    private val qualifiedCardLimit = Regex("\\b(?:limit(?:ed)?\\s+(?:to|of)|maximum(?:\\s+of)?|at\\s+most|no\\s+more\\s+than|up\\s+to|restricted\\s+to|capped\\s+at|(?:valid|available)\\s+(?:on|for))\\s+(?:\\p{N}+|one|two|three|four|five|six|seven|eight|nine|ten)[\\s-]+[^%\\p{Sc};\\r\\n]{0,160}\\b(?:cards?|accounts?)\\b")
    private val activation = Regex("\\b(?:add(?:ed|ing|s)?|activat\\w*|enroll\\w*|register\\w*|select\\w*|choos\\w*|choic\\w*|pick\\w*|opt[ -]?in|assign\\w*|attach\\w*|claim\\w*|elect\\w*|link\\w*)\\b")
    private val beforePurchase = Regex("(?:you (?:must|need to|will need to) )?(?:add|activate) (?:this|the) offer to your (?:eligible )?(?:chase )?card before (?:you make|making|completing) (?:a )?(?:qualifying|eligible) purchase")
}
