package com.bendourthe.milestone.data.db

import androidx.room.withTransaction
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Preserves existing cards and Benefits. Only source observations and explicitly confirmed aliases are written. */
class RoomOfferCardLinkRepository(private val db: MileStoneDatabase) : OfferCardLinkRepository {
    private val dao = db.offerCardLinkDao()
    private val cards = db.cardDao()

    override fun observePending(programId: String): Flow<List<PendingOfferCard>> = dao.observePending(programId).map { rows ->
        rows.map { row -> PendingOfferCard(row.key(), row.generation, row.observedEpochMs, row.label, row.lastDigits) }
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
        dao.upsert(OfferCardSourceEntity(key.connectionId, key.kind.name, key.accountHash, key.programId,
            source.generation, source.observedEpochMs, source.label?.trim()?.takeIf { it.isNotEmpty() }, source.lastDigits,
            old?.boundConnectionId, old?.boundProgramId, old?.boundCardId, old?.linkMethod))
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

    override suspend fun resolve(source: OfferSourceKey): OfferCardLink? = db.withTransaction {
        row(source)?.let { verified(it, source) }
    }

    private suspend fun row(key: OfferSourceKey) = dao.source(key.connectionId, key.kind.name, key.accountHash)

    private suspend fun verified(row: OfferCardSourceEntity, key: OfferSourceKey): OfferCardLink? {
        if (row.programId != key.programId || row.boundConnectionId != key.connectionId || row.boundProgramId != key.programId) return null
        val id = row.boundCardId?.takeIf { CardKey.isValidCardId(it) && !CardKey.isValidLastDigits(it) } ?: return null
        val method = OfferLinkMethod.entries.firstOrNull { it.name == row.linkMethod } ?: return null
        val card = CardKey(key.programId, id)
        return if (reachable(key, card)) OfferCardLink(key, card, method) else null
    }

    private suspend fun reachable(key: OfferSourceKey, card: CardKey): Boolean =
        cards.connection(key.connectionId)?.programId == key.programId &&
            cards.card(card.programId, card.cardId) != null &&
            cards.coverageOf(key.connectionId).any { it.programId == card.programId && it.cardId == card.cardId }

    private fun OfferCardSourceEntity.key() = OfferSourceKey(connectionId, OfferSourceKind.valueOf(sourceKind), accountHash)
}
