package com.bendourthe.milestone.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class OfferReadStatus { NOT_CHECKED, PARTIAL, COMPLETE, FAILED }
enum class OfferEligibility { UNKNOWN, ELIGIBLE, INELIGIBLE }
enum class OfferEnrollment { UNKNOWN, NOT_ADDED, ADDED }

/** Display data only. An offer id is opaque and is meaningful only with its exact card. */
data class MerchantOffer(
    val card: CardKey,
    val id: String,
    val merchant: String,
    val title: String,
    val description: String? = null,
    val eligibility: OfferEligibility = OfferEligibility.UNKNOWN,
    val enrollment: OfferEnrollment = OfferEnrollment.UNKNOWN,
    val expiryLabel: String? = null,
) {
    init { require(id.isNotBlank()) { "Offer identity is missing" } }
    override fun toString() = "MerchantOffer(eligibility=$eligibility, enrollment=$enrollment)"
}

/** A stored display projection, not a raw issuer read. The future store owns partial-read merging. */
class OfferSnapshot(
    val card: CardKey,
    val status: OfferReadStatus = OfferReadStatus.NOT_CHECKED,
    offers: List<MerchantOffer> = emptyList(),
) {
    val offers: List<MerchantOffer> = offers.toList()
    init {
        require(this.offers.all { it.card == card }) { "Offer snapshot card mismatch" }
        require(this.offers.map { it.id }.distinct().size == this.offers.size) { "Duplicate offer identity on one card" }
        require(status != OfferReadStatus.NOT_CHECKED || this.offers.isEmpty()) { "Unchecked snapshot cannot contain offers" }
    }
    val confirmedEmpty: Boolean get() = status == OfferReadStatus.COMPLETE && offers.isEmpty()
    override fun toString() = "OfferSnapshot(status=$status, count=${offers.size})"
}

/** Read-only boundary. This foundation has no persistence, issuer navigation or enrollment command. */
fun interface OffersRepository {
    fun observeOffers(card: CardKey): Flow<OfferSnapshot>
}

/** Explicit foundation scaffolding until issuer admission and the real store are implemented. */
object NotCheckedOffersRepository : OffersRepository {
    override fun observeOffers(card: CardKey): Flow<OfferSnapshot> = flowOf(OfferSnapshot(card))
}
