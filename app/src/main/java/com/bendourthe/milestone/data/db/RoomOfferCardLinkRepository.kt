package com.bendourthe.milestone.data.db

import androidx.room.withTransaction
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Preserves existing cards and Benefits. Associates complete, unique catalog identities without creating or merging canonical cards. */
class RoomOfferCardLinkRepository(private val db: MileStoneDatabase) : OfferCardLinkRepository {
    private val dao = db.offerCardLinkDao()
    private val cards = db.cardDao()

    override fun observePending(programId: String): Flow<List<PendingOfferCard>> = dao.observePending(programId).map { rows ->
        rows.filterNot { it.sourceKind == OfferSourceKind.AMEX_CARD.name }.map { row -> PendingOfferCard(row.key(), row.generation, row.observedEpochMs, row.label, row.lastDigits) }
    }

    override fun observeCandidates(source: OfferSourceKey): Flow<List<CardKey>> =
        dao.observeCandidateIds(source.connectionId, source.programId, source.kind.name, source.accountHash).map { ids ->
            ids.filter { CardKey.isValidCardId(it) && !CardKey.isValidLastDigits(it) }.map { CardKey(source.programId, it) }
        }

    override suspend fun sources(connectionId: String): List<PendingOfferCard> =
        dao.sources(connectionId).map { PendingOfferCard(it.key(), it.generation, it.observedEpochMs, it.label, it.lastDigits) }

    override suspend fun recordSource(source: PendingOfferCard): OfferSourceWrite = db.withTransaction {
        val key = source.key
        if (cards.connection(key.connectionId)?.programId != key.programId) return@withTransaction OfferSourceWrite.UNKNOWN_CONNECTION
        val old = row(key)
        if (old != null && source.generation <= old.generation) return@withTransaction OfferSourceWrite.STALE
        val keepBinding = old == null || old.linkMethod != OfferLinkMethod.CATALOG.name || catalogIdentityMatches(old, source)
        dao.upsert(OfferCardSourceEntity(key.connectionId, key.kind.name, key.accountHash, key.programId,
            source.generation, source.observedEpochMs, source.label?.trim()?.takeIf { it.isNotEmpty() }, source.lastDigits,
            old?.boundConnectionId.takeIf { keepBinding }, old?.boundProgramId.takeIf { keepBinding },
            old?.boundCardId.takeIf { keepBinding }, old?.linkMethod.takeIf { keepBinding }))
        OfferSourceWrite.APPLIED
    }

    override suspend fun confirmByUser(source: OfferSourceKey, generation: Long, card: CardKey): OfferLinkConfirmation = db.withTransaction {
        val observed = row(source) ?: return@withTransaction OfferLinkConfirmation.MISSING_SOURCE
        if (observed.generation != generation) return@withTransaction OfferLinkConfirmation.STALE
        if (card.programId != source.programId || card.displayDigits != null || !reachable(source, card)) {
            return@withTransaction OfferLinkConfirmation.INVALID_CARD
        }
        val existing = verified(observed, source)
        if (existing != null) return@withTransaction if (existing.card == card) OfferLinkConfirmation.ALREADY_CONFIRMED else OfferLinkConfirmation.CONFLICT
        if (dao.cardAssignedElsewhere(source.connectionId, source.programId, source.kind.name, source.accountHash, card.cardId)) {
            return@withTransaction OfferLinkConfirmation.CONFLICT
        }
        dao.upsert(observed.copy(boundConnectionId = source.connectionId, boundProgramId = card.programId,
            boundCardId = card.cardId, linkMethod = OfferLinkMethod.OWNER.name))
        OfferLinkConfirmation.CONFIRMED
    }

    override suspend fun reconcileIssuerInventory(connectionId: String, sources: List<PendingOfferCard>, complete: Boolean): Int = db.withTransaction {
        val connection = cards.connection(connectionId) ?: return@withTransaction 0
        if (!complete || !connection.inventoryComplete || connection.inventoryReadEpochMs == null ||
            sources.isEmpty() || sources.any { it.key.connectionId != connectionId || it.key.programId != connection.programId }) return@withTransaction 0
        val observed = sources.associateWith { row(it.key) }
        if (observed.any { (source, row) -> row == null || row.generation != source.generation ||
                row.label != source.label?.trim() || row.lastDigits != source.lastDigits }) return@withTransaction 0
        val stored = cards.coverageOf(connectionId).mapNotNull { coverage -> cards.card(coverage.programId, coverage.cardId)?.let {
            it.reconciliationCard()
        } }
        var linked = 0
        for ((source, card) in OfferCardReconciliation.matches(sources, stored, complete = true)) {
            val current = observed.entries.single { it.key.key == source }.value ?: continue
            if (current.boundCardId != null || dao.cardAssignedElsewhere(connectionId, card.programId, source.kind.name, source.accountHash, card.cardId)) continue
            dao.upsert(current.copy(boundConnectionId = connectionId, boundProgramId = card.programId,
                boundCardId = card.cardId, linkMethod = OfferLinkMethod.CATALOG.name))
            linked++
        }
        linked
    }

    override suspend fun resolve(source: OfferSourceKey): OfferCardLink? = db.withTransaction {
        val observed = row(source) ?: return@withTransaction null
        if (source.kind == OfferSourceKind.AMEX_CARD) resolveAmex(observed, source) else verified(observed, source)
    }

    /** Benefits keeps Amex cards under their display ending in the original program profile.
     * Recheck the catalog product on every write because a product upgrade can reuse that ending.
     * Leave Benefits coverage untouched so its complete inventory still retires canceled cards. */
    private suspend fun resolveAmex(row: OfferCardSourceEntity, source: OfferSourceKey): OfferCardLink? {
        if (source.connectionId != "amex" || row.programId != "amex" ||
            cards.connection(source.connectionId)?.programId != "amex") return null
        val ending = row.lastDigits?.takeIf(CardKey::isValidLastDigits) ?: return null
        val saved = cards.card("amex", ending) ?: return null
        if (saved.lastDigits != ending || cards.coverageOfCard("amex", ending).isNotEmpty()) return null
        val observed = row.label?.let { CardProducts.match("amex", it) } ?: return null
        if (CardProducts.match("amex", saved.name)?.name != observed.name) return null
        return OfferCardLink(source, CardKey("amex", ending), OfferLinkMethod.CATALOG)
    }

    private suspend fun row(key: OfferSourceKey) = dao.source(key.connectionId, key.kind.name, key.accountHash)

    private suspend fun verified(row: OfferCardSourceEntity, key: OfferSourceKey): OfferCardLink? {
        if (row.programId != key.programId || row.boundConnectionId != key.connectionId || row.boundProgramId != key.programId) return null
        val id = row.boundCardId?.takeIf { CardKey.isValidCardId(it) && !CardKey.isValidLastDigits(it) } ?: return null
        val method = OfferLinkMethod.entries.firstOrNull { it.name == row.linkMethod } ?: return null
        val card = CardKey(key.programId, id)
        if (method == OfferLinkMethod.CATALOG && !catalogIdentityMatches(row,
                PendingOfferCard(key, row.generation, row.observedEpochMs, row.label, row.lastDigits))) return null
        return if (reachable(key, card)) OfferCardLink(key, card, method) else null
    }

    private suspend fun catalogIdentityMatches(row: OfferCardSourceEntity, source: PendingOfferCard): Boolean {
        if (row.boundConnectionId != source.key.connectionId || row.boundProgramId != source.key.programId) return false
        val id = row.boundCardId ?: return false
        val card = cards.card(source.key.programId, id)?.reconciliationCard() ?: return false
        return OfferCardReconciliation.matches(listOf(source), listOf(card), complete = true)[source.key] == card.key
    }

    private fun CardEntity.reconciliationCard() = Card(programId, lastDigits, name, sortOrder,
        cardListReadEpochMs, benefitsReadEpochMs, cardId = cardId)

    private suspend fun reachable(key: OfferSourceKey, card: CardKey): Boolean =
        cards.connection(key.connectionId)?.programId == key.programId &&
            cards.card(card.programId, card.cardId) != null &&
            cards.coverageOf(key.connectionId).any { it.programId == card.programId && it.cardId == card.cardId }

    private fun OfferCardSourceEntity.key() = OfferSourceKey(connectionId, OfferSourceKind.valueOf(sourceKind), accountHash)
}
