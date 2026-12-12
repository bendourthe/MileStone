package com.bendourthe.milestone.domain

import java.math.BigDecimal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Turns the canonical v0.6 offer snapshots into calculator inputs (plan v0.8.0 T014, development/offer-contract.md).
 *
 * Read-only by construction: it consumes [OffersRepository] snapshots and stored text, and never fetches, navigates,
 * adds or removes an offer. Each card's inputs come only from that exact card's own snapshot, so a different card with
 * the same merchant text never contributes. Manual cards have no issuer offers.
 */
object PurchaseOfferProjection {
    private val WORD = Regex("[a-z0-9]+")

    /**
     * Stored merchant names repeat on every recompute; their normalized words are kept, bounded, so a keystroke does not
     * normalize every stored offer again.
     */
    private val merchantCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private const val MERCHANT_CACHE_LIMIT = 20_000

    private fun merchantWords(name: String): List<String> = merchantCache[name] ?: CardLibrary.searchWords(name).also {
        if (merchantCache.size >= MERCHANT_CACHE_LIMIT) merchantCache.clear()
        merchantCache[name] = it
    }

    /** Merchants match when their words are equal, ignoring case, accents and punctuation ("Café Uno" = "cafe uno"). */
    fun sameMerchant(a: String, b: String): Boolean {
        val wa = CardLibrary.searchWords(a)
        return wa.isNotEmpty() && wa == CardLibrary.searchWords(b)
    }

    /**
     * Calculator inputs for one card's snapshot and one purchase. [merchant] null means the person named no merchant,
     * so no offer can apply. An offer counts as confirmed only from a complete, source-fresh read; anything else keeps it
     * conditional or excluded through its state and confirmation time.
     */
    fun project(snapshot: OfferSnapshot, merchant: String?, amount: BigDecimal, today: Long): List<OfferInput> {
        if (merchant.isNullOrBlank()) return emptyList()
        // Normalize the typed merchant once, not once per stored offer.
        val wanted = CardLibrary.searchWords(merchant).takeIf { it.isNotEmpty() } ?: return emptyList()
        return snapshot.offers.filter { merchantWords(it.merchant) == wanted }.map { offer ->
            val terms = OfferTermsReader.read(offer.title, offer.description, offer.terms)
            val confirmedAt = snapshot.observedEpochMs.takeIf { snapshot.status == OfferReadStatus.COMPLETE && offer.sourceFresh }
            val state = state(offer, today)
            // An added offer the issuer still lists on a fresh complete read has not been used up when it is single-use;
            // a multi-use offer's remaining count is unknown, so it stays conditional (offer-contract.md, assumption A2).
            val remaining = when {
                state != OfferState.ADDED || confirmedAt == null -> null
                terms.maxUses == null || terms.maxUses == 1 -> 1
                else -> null
            }
            val points = terms.points ?: terms.pointsPerDollar?.let { rate ->
                val earned = rate.multiply(amount)
                terms.maxReward?.let(earned::min) ?: earned
            }
            OfferInput(
                offerId = offer.id,
                merchantMatches = true,
                state = state,
                fixedAmount = terms.fixedAmount,
                percent = terms.percent,
                points = points,
                minimumSpend = terms.minimumSpend,
                thresholdScope = terms.thresholdScope,
                priorProgress = null,
                maxReward = terms.maxReward.takeIf { terms.percent != null },
                remainingRedemptions = remaining,
                channel = terms.channel,
                startEpochDay = null,
                endEpochDay = offer.expiryEpochDay,
                lastConfirmedEpochMs = confirmedAt,
                confidence = terms.confidence,
            )
        }
    }

    private fun state(offer: MerchantOffer, today: Long): OfferState = when {
        offer.presence == OfferPresence.EXPIRED -> OfferState.EXPIRED
        offer.expiryEpochDay != null && offer.expiryEpochDay < today -> OfferState.EXPIRED
        offer.presence == OfferPresence.NO_LONGER_LISTED -> OfferState.NO_LONGER_LISTED
        offer.eligibility == OfferEligibility.INELIGIBLE -> OfferState.INELIGIBLE
        offer.enrollment == OfferEnrollment.ADDED -> OfferState.ADDED
        offer.enrollment == OfferEnrollment.NOT_ADDED -> OfferState.AVAILABLE
        else -> OfferState.UNKNOWN
    }

    /**
     * Calculator inputs for every connected card, recomputed whenever any card's stored snapshot changes, so a lifecycle
     * change (added, expired, no longer listed) replaces the previous result. Manual cards map to no offers.
     */
    fun observe(
        offers: OffersRepository,
        cards: List<OwnedCardRef>,
        merchant: String?,
        amount: BigDecimal,
        today: () -> Long,
    ): Flow<Map<OwnedCardRef, List<OfferInput>>> {
        val connected = cards.filterIsInstance<OwnedCardRef.Connected>().map { it.key }.toSet()
        val manualOnly = cards.associateWith { emptyList<OfferInput>() }
        if (connected.isEmpty()) return flowOf(manualOnly)
        return offers.observeOffers(connected).map { snapshots ->
            val day = today()
            manualOnly + snapshots.entries.associate { (key, snapshot) ->
                OwnedCardRef.Connected(key) to project(snapshot, merchant, amount, day)
            }
        }
    }
}
