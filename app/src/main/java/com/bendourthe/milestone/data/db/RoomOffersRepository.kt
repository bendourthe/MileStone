package com.bendourthe.milestone.data.db

import androidx.room.withTransaction
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Owns lifecycle storage only; no navigation, issuer action, credential or raw account key. */
class RoomOffersRepository(private val db: MileStoneDatabase) : OfferStore {
    private val dao = db.offersDao()
    private val links = RoomOfferCardLinkRepository(db)

    override fun observeOffers(card: CardKey): Flow<OfferSnapshot> = dao.observeChanges(card.programId, card.cardId).map {
        db.withTransaction {
            val snapshot = dao.snapshot(card.programId, card.cardId)
            if (snapshot == null) OfferSnapshot(card) else {
                val storedRows = dao.offers(card.programId, card.cardId)
                val knownPresence = dao.presence(card.programId, card.cardId).filter { it.present }.mapTo(mutableSetOf()) { it.offerId to it.sourceVersion }
                val recordedStatus = if (snapshot.connectionId == null) OfferReadStatus.FAILED else
                    OfferReadStatus.entries.firstOrNull { it.name == snapshot.status } ?: OfferReadStatus.FAILED
                val status = if (recordedStatus == OfferReadStatus.COMPLETE && storedRows.any {
                    it.presence == OfferPresence.LISTED.name && (it.offerId to it.sourceVersion) !in knownPresence
                }) OfferReadStatus.PARTIAL else recordedStatus
                val rows = storedRows.map { row ->
                    MerchantOffer(card, row.offerId, row.merchant, row.title, row.description,
                        OfferEligibility.entries.firstOrNull { it.name == row.eligibility } ?: OfferEligibility.UNKNOWN,
                        OfferEnrollment.entries.firstOrNull { it.name == row.enrollment } ?: OfferEnrollment.UNKNOWN,
                        row.expiryLabel, row.sourceVersion, row.campaignHash, row.terms, row.category, row.expiryEpochDay,
                        OfferPresence.entries.firstOrNull { it.name == row.presence } ?: OfferPresence.NO_LONGER_LISTED,
                        row.sourceFresh && (row.offerId to row.sourceVersion) in knownPresence && snapshot.connectionId != null && status != OfferReadStatus.FAILED &&
                            row.lastSeenEpochMs == snapshot.observedEpochMs,
                        row.lastConfirmedAddedEpochMs)
                }
                OfferSnapshot(card, status, rows, snapshot.observedEpochMs,
                    dao.history(card.programId, card.cardId).map { OfferAddition(card, it.offerId,
                        it.sourceVersion.takeIf(String::isNotEmpty), it.confirmedEpochMs) })
            }
        }
    }

    override suspend fun applyRead(read: OfferRead): OfferWrite = db.withTransaction {
        val source = db.offerCardLinkDao().source(read.source.connectionId, read.source.kind.name, read.source.accountHash)
        if (source?.generation != read.generation || links.resolve(read.source)?.card != read.card) return@withTransaction OfferWrite.BINDING
        val key = read.card
        val previous = dao.snapshot(key.programId, key.cardId)
        if (previous != null && read.observedEpochMs <= previous.observedEpochMs) return@withTransaction OfferWrite.STALE
        val existing = dao.offers(key.programId, key.cardId).associateBy { it.offerId }
        val history = dao.history(key.programId, key.cardId)
        val versionConflicts = mutableSetOf<String>()
        val updates = read.offers.map { offer ->
            val old = existing[offer.id]
            val differentVersion = old != null && old.sourceVersion != offer.sourceVersion
            val newVersion = differentVersion && offer.sourceVersion != null && read.verifiedNewVersions[offer.id] == offer.sourceVersion &&
                history.none { it.offerId == offer.id && it.sourceVersion == offer.sourceVersion }
            if (differentVersion && !newVersion) {
                versionConflicts += offer.id
                return@map requireNotNull(old).copy(eligibility = OfferEligibility.UNKNOWN.name,
                    enrollment = if (old.lastConfirmedAddedEpochMs != null) OfferEnrollment.ADDED.name else OfferEnrollment.UNKNOWN.name,
                    sourceFresh = false)
            }
            // Storage cannot turn an unqualified display read into issuer-state evidence.
            val observedEnrollment = if (offer.sourceFresh) offer.enrollment else OfferEnrollment.UNKNOWN
            val retainedAddition = old?.lastConfirmedAddedEpochMs?.takeUnless { newVersion }
            val conflict = retainedAddition != null && observedEnrollment != OfferEnrollment.ADDED
            val confirmed = if (conflict) retainedAddition else if (observedEnrollment == OfferEnrollment.ADDED) retainedAddition ?: read.observedEpochMs else null
            val enrollment = if (conflict) {
                if (retainedAddition != null) OfferEnrollment.ADDED else OfferEnrollment.UNKNOWN
            } else observedEnrollment
            val version = if (conflict) old?.sourceVersion else offer.sourceVersion
            if (!conflict && observedEnrollment == OfferEnrollment.ADDED) dao.addHistory(OfferAdditionEntity(key.programId, key.cardId,
                offer.id, version.orEmpty(), confirmed ?: read.observedEpochMs))
            MerchantOfferEntity(key.programId, key.cardId, offer.id, offer.merchant, offer.title, offer.description,
                (if (conflict || !offer.sourceFresh) OfferEligibility.UNKNOWN else offer.eligibility).name, enrollment.name, offer.expiryLabel, version, offer.campaignHash, offer.terms,
                offer.category, offer.expiryEpochDay, OfferPresence.LISTED.name, !conflict && offer.sourceFresh,
                read.observedEpochMs, confirmed)
        }
        dao.upsertOffers(updates)
        val scope = "${read.source.connectionId}:${read.source.kind.name}:${read.source.accountHash}"
        val listed = read.offers.mapTo(mutableSetOf()) { it.id }
        dao.upsertPresence(read.offers.map { OfferSourcePresenceEntity(key.programId, key.cardId, it.id, scope, true, it.sourceVersion) })
        if (read.status == OfferReadStatus.COMPLETE) {
            val membership = dao.presence(key.programId, key.cardId)
            dao.upsertPresence(membership.filter { it.sourceScope == scope && it.offerId !in listed }.map { it.copy(present = false) })
            val after = dao.presence(key.programId, key.cardId).groupBy { it.offerId }
            dao.upsertOffers(existing.values.filter { old ->
                old.offerId !in listed && after[old.offerId]?.filter { it.sourceVersion == old.sourceVersion }?.let { proofs ->
                    proofs.isNotEmpty() && proofs.none { it.present }
                } == true
            }.map { it.copy(presence = OfferPresence.NO_LONGER_LISTED.name, sourceFresh = false) })
        }
        // Another sign-in's retained rows, or migrated rows without scope proof, keep the whole-card result partial.
        val status = if (read.status == OfferReadStatus.COMPLETE && (versionConflicts.isNotEmpty() ||
            dao.offers(key.programId, key.cardId).any { it.presence == OfferPresence.LISTED.name && it.offerId !in listed }
        )) OfferReadStatus.PARTIAL else read.status
        dao.upsertSnapshot(OfferSnapshotEntity(key.programId, key.cardId, read.source.connectionId,
            read.generation, read.observedEpochMs, status.name))
        OfferWrite.APPLIED
    }
}
