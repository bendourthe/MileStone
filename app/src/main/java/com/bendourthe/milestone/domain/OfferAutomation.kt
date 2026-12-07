package com.bendourthe.milestone.domain

import kotlinx.coroutines.flow.Flow

/** Stable native identity. Neither merchant text nor a connection alone identifies an action target. */
data class OfferActionKey(val programId: String, val bankCardHash: String, val offerId: String,
                          val sourceVersion: String? = null) {
    init {
        val validOffer = when (programId) {
            "chase" -> OFFER.matches(offerId)
            "amex" -> HASH.matches(offerId)
            else -> false
        }
        require(validOffer && HASH.matches(bankCardHash)) { "Invalid offer action identity" }
        require(sourceVersion == null || sourceVersion.isNotBlank() && sourceVersion.length <= 128) { "Invalid offer action version" }
    }
    override fun toString() = "OfferActionKey(<redacted>)"
    companion object {
        private val HASH = Regex("[0-9a-f]{64}")
        private val OFFER = Regex("o_[0-9a-f]{32}")
    }
}

/** Raw issuer controls, URLs and session nonces never enter the durable work record. */
data class OfferActionTarget(val key: OfferActionKey, val card: CardKey, val source: OfferSourceKey,
                             val generation: Long) {
    init {
        val cardKindMatches = when (source.kind) {
            OfferSourceKind.CHASE_ACCOUNT -> card.displayDigits == null
            OfferSourceKind.AMEX_CARD -> source.connectionId == "amex" && card.displayDigits != null &&
                key.bankCardHash == source.accountHash
        }
        require(card.programId == key.programId && source.programId == key.programId &&
            cardKindMatches && generation > 0) { "Invalid offer action binding" }
    }
    override fun toString() = "OfferActionTarget(<redacted>)"
}

enum class OfferActionState { PENDING, RESERVED, ATTEMPTED, UNKNOWN, ADDED, FAILED, UNSUPPORTED }
enum class OfferPendingReason {
    SOURCE_UNVERIFIED, ROLE_UNVERIFIED, RESTRICTION_UNVERIFIED, SELECTION_REQUIRED, CAMPAIGN_HELD,
    PAUSED, CARD_OFF, IDENTITY_CHANGED, EXPIRED, UNAVAILABLE, DISPATCH_FAILED, NEEDS_CONFIRMATION,
}

data class OfferAutomationControls(val enabled: Boolean = true, val cardEnabled: Boolean = true, val revision: Long = 1)
data class OfferActionCounts(val added: Int = 0, val pending: Int = 0, val unknown: Int = 0, val failed: Int = 0)

/** Explicit native rule evidence only. Shared campaign text never creates this rule. */
sealed interface OfferRestriction {
    data object Unverified : OfferRestriction
    data object Ordinary : OfferRestriction
    class Exclusive(val scopeHash: String, val campaignHash: String, val coverageComplete: Boolean,
                    eligibleCards: Set<String>, addedCards: Set<String> = emptySet(), val selectedCard: String? = null) : OfferRestriction {
        val eligibleCards = eligibleCards.toSet()
        val addedCards = addedCards.toSet()
        init {
            val hash = Regex("[0-9a-f]{64}")
            require(hash.matches(scopeHash) && hash.matches(campaignHash) && this.eligibleCards.size <= 5000 &&
                this.addedCards.size <= 5000 && (this.eligibleCards + this.addedCards).all(hash::matches) &&
                (selectedCard == null || selectedCard in this.eligibleCards)) { "Invalid exclusive offer rule" }
        }
        override fun toString() = "ExclusiveOfferRule(<redacted>)"
    }
}

class OfferActionWork(val id: Long, val target: OfferActionTarget, val state: OfferActionState,
                      val reason: OfferPendingReason?, val requestId: String? = null) {
    override fun toString() = "OfferActionWork(state=$state, reason=$reason)"
}

sealed interface OfferReservation {
    class Reserved(val work: OfferActionWork) : OfferReservation
    class Pending(val reason: OfferPendingReason) : OfferReservation
    data object AlreadyAdded : OfferReservation
    data object AwaitConfirmation : OfferReservation
}

/** Created only by the native issuer-state verifier after a fresh, cache-independent read.
 * Display reads, click completion and HTTP status must never construct this proof.
 * The ledger additionally checks that the same read is stored under its current native binding.
 */
class OfferEnrollmentConfirmation internal constructor(val target: OfferActionTarget,
    val observedEpochMs: Long, val enrollment: OfferEnrollment) {
    init { require(observedEpochMs >= 0 && enrollment != OfferEnrollment.UNKNOWN) { "Invalid issuer confirmation" } }
    override fun toString() = "OfferEnrollmentConfirmation(enrollment=$enrollment)"
}

interface OfferActionLedger {
    fun observeCounts(programId: String): Flow<OfferActionCounts>
    fun observeCardWork(card: CardKey): Flow<List<OfferActionWork>>
    /** Current queued rows for one unambiguous native card identity; null when a count is unavailable. */
    suspend fun pendingCount(card: CardKey): Int? = null
    fun observeControls(card: CardKey? = null): Flow<OfferAutomationControls>
    suspend fun enqueueRead(read: OfferRead)
    suspend fun controls(card: CardKey): OfferAutomationControls
    suspend fun setEnabled(enabled: Boolean)
    suspend fun setCardEnabled(card: CardKey, enabled: Boolean)
    suspend fun enqueue(targets: List<OfferActionTarget>, nowEpochMs: Long)
    /** Visits only one frozen cycle. Visiting never claims a bank action completed. */
    suspend fun next(limit: Int): List<OfferActionWork>
    suspend fun nextForProgram(program: String, limit: Int) = next(limit).filter { it.target.key.programId == program }
    /** Exact-card selection must not advance or dispatch another card's work. */
    suspend fun nextForCard(card: CardKey, limit: Int): List<OfferActionWork> = emptyList()
    suspend fun reserve(id: Long, requestId: String, restriction: OfferRestriction, nowEpochMs: Long): OfferReservation
    suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean
    suspend fun verifyAttempt(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean
    suspend fun markUnknown(id: Long, requestId: String, nowEpochMs: Long)
    /** Release only work that has not crossed the possible-side-effect boundary. */
    suspend fun releaseBeforeDispatch(id: Long, requestId: String, reason: OfferPendingReason, nowEpochMs: Long)
    /** Never promotes a display-only observation to issuer confirmation. */
    suspend fun reconcile(id: Long, confirmation: OfferEnrollmentConfirmation, nowEpochMs: Long): Boolean
    /** Startup recovery preserves uncertain attempts and their explicit campaign reservations. */
    suspend fun recover(nowEpochMs: Long)
    suspend fun recoverForProgram(program: String, nowEpochMs: Long) = recover(nowEpochMs)
}
