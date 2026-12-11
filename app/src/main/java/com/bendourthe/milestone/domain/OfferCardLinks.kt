package com.bendourthe.milestone.domain

import kotlinx.coroutines.flow.Flow

enum class OfferSourceKind(val programId: String) { CHASE_ACCOUNT("chase"), AMEX_CARD("amex") }

/** Source identity is a keyed hash in its own namespace, never an issuer key or display detail. */
data class OfferSourceKey(val connectionId: String, val kind: OfferSourceKind, val accountHash: String) {
    val programId: String get() = kind.programId
    init {
        require(Connection.isValidConnectionId(connectionId)) { "Invalid offer connection" }
        require(Regex("[0-9a-f]{64}").matches(accountHash)) { "Invalid offer source hash" }
    }
    override fun toString() = "OfferSourceKey(<redacted>)"
}

/** Card display context from an admitted native read. Catalog reconciliation may associate it with one uniquely matching, existing card. */
data class PendingOfferCard(
    val key: OfferSourceKey,
    val generation: Long,
    val observedEpochMs: Long,
    val label: String? = null,
    val lastDigits: String? = null,
) {
    init {
        require(generation > 0 && observedEpochMs >= 0) { "Invalid offer observation" }
        require(label == null || label.length <= 160) { "Offer card label too long" }
        require(lastDigits == null || CardKey.isValidLastDigits(lastDigits)) { "Invalid display ending" }
    }
    override fun toString() = "PendingOfferCard(<redacted>)"
}

enum class OfferLinkMethod { OWNER, ISSUER, CATALOG }

data class OfferCardLink(val source: OfferSourceKey, val card: CardKey, val method: OfferLinkMethod) {
    override fun toString() = "OfferCardLink(<redacted>)"
}

enum class OfferSourceWrite { APPLIED, STALE, UNKNOWN_CONNECTION }
enum class OfferLinkConfirmation { CONFIRMED, ALREADY_CONFIRMED, STALE, MISSING_SOURCE, INVALID_CARD, CONFLICT }

interface OfferCardLinkRepository {
    fun observePending(programId: String): Flow<List<PendingOfferCard>>
    fun observeCandidates(source: OfferSourceKey): Flow<List<CardKey>>
    suspend fun sources(connectionId: String): List<PendingOfferCard>
    suspend fun recordSource(source: PendingOfferCard): OfferSourceWrite
    /** Called from the native confirmation UI only. Does not issue an issuer command. */
    suspend fun confirmByUser(source: OfferSourceKey, generation: Long, card: CardKey): OfferLinkConfirmation
    /** Both issuer and Benefits inventories must be complete, with unique catalog product/ending matches in this connection. */
    suspend fun reconcileIssuerInventory(connectionId: String, sources: List<PendingOfferCard>, complete: Boolean): Int = 0
    suspend fun resolve(source: OfferSourceKey): OfferCardLink?
}
