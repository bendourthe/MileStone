package com.bendourthe.milestone.domain

import java.time.LocalDate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class OfferReadStatus { NOT_CHECKED, PARTIAL, COMPLETE, FAILED }
enum class OfferEligibility { UNKNOWN, ELIGIBLE, INELIGIBLE }
enum class OfferEnrollment { UNKNOWN, NOT_ADDED, ADDED }
enum class OfferPresence { LISTED, NO_LONGER_LISTED, EXPIRED }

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
    val sourceVersion: String? = null,
    val campaignHash: String? = null,
    val terms: String? = null,
    val category: String? = null,
    val expiryEpochDay: Long? = null,
    val presence: OfferPresence = OfferPresence.LISTED,
    val sourceFresh: Boolean = false,
    val lastConfirmedAddedEpochMs: Long? = null,
) {
    init {
        require(id.isNotBlank() && id.length <= 256) { "Invalid offer identity" }
        require(merchant.length <= 256 && title.length <= 1024 && (description?.length ?: 0) <= 8192 &&
            (terms?.length ?: 0) <= 16384 && (category?.length ?: 0) <= 128 && (expiryLabel?.length ?: 0) <= 256) { "Offer display data exceeds bounds" }
        require(sourceVersion == null || sourceVersion.isNotBlank() && sourceVersion.length <= 128) { "Invalid offer version" }
        require(campaignHash == null || Regex("[0-9a-f]{64}").matches(campaignHash)) { "Invalid offer campaign binding" }
        require(lastConfirmedAddedEpochMs == null || lastConfirmedAddedEpochMs >= 0) { "Invalid offer confirmation time" }
    }
    override fun toString() = "MerchantOffer(eligibility=$eligibility, enrollment=$enrollment)"
}

/** The shared user-facing offer set; pending enrollment and history stay in the canonical store. */
fun MerchantOffer.isCurrentAdded(today: Long = LocalDate.now().toEpochDay()): Boolean =
    enrollment == OfferEnrollment.ADDED && presence == OfferPresence.LISTED &&
        (expiryEpochDay == null || expiryEpochDay >= today)

/** A stored display projection, not a raw issuer read. The store owns partial-read merging. */
class OfferSnapshot(
    val card: CardKey,
    val status: OfferReadStatus = OfferReadStatus.NOT_CHECKED,
    offers: List<MerchantOffer> = emptyList(),
    val observedEpochMs: Long? = null,
    additionHistory: List<OfferAddition> = emptyList(),
) {
    val offers: List<MerchantOffer> = offers.toList()
    val additionHistory: List<OfferAddition> = additionHistory.toList()
    init {
        require(this.offers.all { it.card == card }) { "Offer snapshot card mismatch" }
        require(this.offers.map { it.id }.distinct().size == this.offers.size) { "Duplicate offer identity on one card" }
        require(status != OfferReadStatus.NOT_CHECKED || this.offers.isEmpty()) { "Unchecked snapshot cannot contain offers" }
        require(this.additionHistory.all { it.card == card }) { "Offer history card mismatch" }
    }
    val confirmedEmpty: Boolean get() = status == OfferReadStatus.COMPLETE && offers.none { it.presence == OfferPresence.LISTED }
    override fun toString() = "OfferSnapshot(status=$status, count=${offers.size})"
}

/** Read-only display boundary. Observing stored snapshots never navigates or enrolls. */
fun interface OffersRepository {
    fun observeOffers(card: CardKey): Flow<OfferSnapshot>

    /** Batch display boundary; persistent stores can read all selected cards in one transaction. */
    fun observeOffers(cards: Set<CardKey>): Flow<Map<CardKey, OfferSnapshot>> =
        if (cards.isEmpty()) flowOf(emptyMap()) else combine(cards.map { observeOffers(it) }) { snapshots ->
            cards.zip(snapshots.toList()).toMap()
        }
}

/** Conservative fallback for callers without admitted persistent data. */
object NotCheckedOffersRepository : OffersRepository {
    override fun observeOffers(card: CardKey): Flow<OfferSnapshot> = flowOf(OfferSnapshot(card))
}

/** Native-admitted source read. The store rechecks its alias/generation inside the write transaction. */
class OfferRead(val source: OfferSourceKey, val card: CardKey, val generation: Long,
                val observedEpochMs: Long, val status: OfferReadStatus, offers: List<MerchantOffer>,
                verifiedNewVersions: Map<String, String> = emptyMap(), val deferCleanup: Boolean = false) {
    val offers = offers.toList()
    /** Native per-target proof, never inferred from a changed string or page-controlled boolean. */
    val verifiedNewVersions = verifiedNewVersions.toMap()
    init {
        require(card.programId == source.programId && generation > 0 && observedEpochMs >= 0) { "Invalid offer read binding" }
        require(status != OfferReadStatus.NOT_CHECKED) { "Offer read has no result" }
        require(status != OfferReadStatus.FAILED || this.offers.isEmpty()) { "Failed offer read cannot supply rows" }
        require(this.offers.size <= 5000 && this.offers.all { it.card == card } && this.offers.map { it.id }.distinct().size == this.offers.size) { "Invalid bounded offer read" }
        require(this.verifiedNewVersions.all { (id, version) -> this.offers.any { it.id == id && it.sourceVersion == version } }) { "Unbound offer version transition" }
    }
    override fun toString() = "OfferRead(status=$status, count=${offers.size})"
}

data class OfferAddition(val card: CardKey, val offerId: String, val sourceVersion: String?, val confirmedEpochMs: Long) {
    override fun toString() = "OfferAddition(<redacted>)"
}

enum class OfferWrite { APPLIED, STALE, BINDING }

interface OfferStore : OffersRepository {
    suspend fun applyRead(read: OfferRead): OfferWrite
    suspend fun finishManualCleanup(reads: Collection<OfferRead>, today: Long, progress: (Int, Int) -> Unit): Map<CardKey, Int> = emptyMap()
}
