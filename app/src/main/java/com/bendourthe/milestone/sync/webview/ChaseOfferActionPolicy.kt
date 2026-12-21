package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import java.text.Normalizer
import java.util.Locale

internal enum class ChaseOfferRestrictionReason {
    CONTEXT, TEXT_SIZE, EMPTY_TEXT, UNSAFE_TEXT, UNSUPPORTED_SCRIPT, MISSING_OFFER_MARKER, ACTIVATION_CLAUSE
}

/** Native policy for the pinned ordinary Chase Add control, after a fresh exact-card issuer view.
 * Chase's published rule is per-card, with no unused-offer penalty or offer-count ceiling.
 * Purchase/redemption conditions do not select another card or enroll a paid service here.
 * Unsupported activation clauses stay visibly unverified. Card-count wording ("one per customer", "only one card")
 * no longer holds an offer back: it is added on every card that shows it (owner decision 2026-12-18).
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
        if (!Regex("\\boffer\\b").containsMatchIn(restrictionText))
            return unverified(ChaseOfferRestrictionReason.MISSING_OFFER_MARKER)
        for (sentence in clauses) {
            if (paidAction.containsMatchIn(sentence) || immediateFee.containsMatchIn(sentence) ||
                separateEnrollment.containsMatchIn(sentence) || addConsent.containsMatchIn(sentence) ||
                enrollmentFee.containsMatchIn(sentence))
                return unverified(ChaseOfferRestrictionReason.ACTIVATION_CLAUSE)
        }
        return OfferRestriction.Ordinary
    }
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
}
