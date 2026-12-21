package com.bendourthe.milestone.data.db

import androidx.room.withTransaction
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf

/** Owns lifecycle storage only; no navigation, issuer action, credential or raw account key. */
class RoomOffersRepository(private val db: MileStoneDatabase) : OfferStore {
    private val dao = db.offersDao()
    private val links = RoomOfferCardLinkRepository(db)

    override fun observeOffers(card: CardKey): Flow<OfferSnapshot> =
        observeOffers(setOf(card)).map { requireNotNull(it[card]) }

    override fun observeOffers(cards: Set<CardKey>): Flow<Map<CardKey, OfferSnapshot>> {
        val selected = cards.toSet()
        if (selected.isEmpty()) return flowOf(emptyMap())
        // Stay below Android SQLite's minimum 999-variable limit without limiting the selected card set.
        val batches = selected.chunked(900).map { chunk ->
            chunk to chunk.map { "${it.programId.codePointCount(0, it.programId.length)}:${it.programId}${it.cardId}" }
        }
        // Do not deduplicate the count signal: equal row counts can contain changed state or freshness.
        return dao.observeBatchChanges().map {
            db.withTransaction {
                val result = mutableMapOf<CardKey, OfferSnapshot>()
                for ((chunk, keys) in batches) {
                    val snapshots = dao.snapshots(keys).associateBy { CardKey(it.programId, it.cardId) }
                    val rows = dao.offers(keys).groupBy { CardKey(it.programId, it.cardId) }
                    val presence = dao.presence(keys).groupBy { CardKey(it.programId, it.cardId) }
                    val history = dao.history(keys).groupBy { CardKey(it.programId, it.cardId) }
                    chunk.forEach { card -> result[card] = project(card, snapshots[card], rows[card].orEmpty(),
                        presence[card].orEmpty(), history[card].orEmpty()) }
                }
                result.toMap()
            }
        }
    }

    private fun project(card: CardKey, snapshot: OfferSnapshotEntity?, storedRows: List<MerchantOfferEntity>,
                        presence: List<OfferSourcePresenceEntity>, history: List<OfferAdditionEntity>): OfferSnapshot {
        if (snapshot == null) return OfferSnapshot(card)
        val knownPresence = presence.filter { it.present }.mapTo(mutableSetOf()) { it.offerId to it.sourceVersion }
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
        return OfferSnapshot(card, status, rows, snapshot.observedEpochMs,
            history.map { OfferAddition(card, it.offerId,
                it.sourceVersion.takeIf(String::isNotEmpty), it.confirmedEpochMs) })
    }

    /**
     * Removes the programs' current offers, their presence proofs and read snapshots, so the next refresh lists every
     * offer again with its text read afresh (owner request 2026-12-20). Confirmed-addition history stays.
     */
    suspend fun clearCurrentOffers(programs: Set<String>) = db.withTransaction {
        val ids = programs.toList()
        dao.deletePresence(ids)
        dao.deleteOffers(ids)
        dao.deleteSnapshots(ids)
    }

    override suspend fun applyRead(read: OfferRead): OfferWrite = db.withTransaction {
        // Debug builds only: how many offers in one card's read carry terms. Names the program, never the card.
        if (com.bendourthe.milestone.BuildConfig.DEBUG) com.bendourthe.milestone.DiagnosticLog.i("MileStoneOffers",
            "${read.card.programId} offers with terms: ${read.offers.count { !it.terms.isNullOrBlank() }} of ${read.offers.size}")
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
            val presence = if (old?.presence == OfferPresence.EXPIRED.name && !newVersion &&
                old?.expiryEpochDay == offer.expiryEpochDay) OfferPresence.EXPIRED else OfferPresence.LISTED
            MerchantOfferEntity(key.programId, key.cardId, offer.id, offer.merchant, offer.title, offer.description,
                (if (conflict || !offer.sourceFresh) OfferEligibility.UNKNOWN else offer.eligibility).name, enrollment.name, offer.expiryLabel, version, offer.campaignHash, offer.terms,
                offer.category, offer.expiryEpochDay, presence.name, !conflict && offer.sourceFresh && presence == OfferPresence.LISTED,
                read.observedEpochMs, confirmed)
        }
        dao.upsertOffers(updates)
        val scope = "${read.source.connectionId}:${read.source.kind.name}:${read.source.accountHash}"
        val listed = read.offers.mapTo(mutableSetOf()) { it.id }
        dao.upsertPresence(read.offers.map { OfferSourcePresenceEntity(key.programId, key.cardId, it.id, scope, true, it.sourceVersion) })
        if (read.status == OfferReadStatus.COMPLETE && !read.deferCleanup) {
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

    override suspend fun finishManualCleanup(reads: Collection<OfferRead>, today: Long, progress: (Int, Int) -> Unit): Map<CardKey, Int> =
        db.withTransaction {
            val removals = mutableListOf<MerchantOfferEntity>()
            for ((card, cardReads) in reads.filter { it.deferCleanup }.groupBy { it.card }) {
                val latest = dao.snapshot(card.programId, card.cardId) ?: continue
                if (latest.status == OfferReadStatus.FAILED.name) continue
                val valid = cardReads.groupBy { it.source }.values.map { sourceReads -> sourceReads.maxBy { it.observedEpochMs } }
                    .filter { read ->
                    val source = db.offerCardLinkDao().source(read.source.connectionId, read.source.kind.name, read.source.accountHash)
                    source?.generation == read.generation && links.resolve(read.source)?.card == card &&
                        latest.observedEpochMs >= read.observedEpochMs
                }
                if (valid.isEmpty()) continue
                val stored = dao.offers(card.programId, card.cardId)
                val byId = stored.associateBy { it.offerId }
                val membership = dao.presence(card.programId, card.cardId)
                val withdrawn = mutableSetOf<Pair<String, String?>>()
                for (read in valid.filter { it.status == OfferReadStatus.COMPLETE }) {
                    val scope = "${read.source.connectionId}:${read.source.kind.name}:${read.source.accountHash}"
                    val listed = read.offers.mapTo(mutableSetOf()) { it.id }
                    val absent = membership.filter { proof ->
                        proof.present && proof.sourceScope == scope && proof.offerId !in listed &&
                            byId[proof.offerId]?.lastSeenEpochMs?.let { it <= read.observedEpochMs } == true
                    }
                    dao.upsertPresence(absent.map { it.copy(present = false) })
                    absent.forEach { withdrawn += it.offerId to it.sourceVersion }
                }
                val active = dao.presence(card.programId, card.cardId).asSequence()
                    .filter { it.present }.map { it.offerId to it.sourceVersion }.toSet()
                for (row in stored) {
                    if (row.presence != OfferPresence.LISTED.name) continue
                    val identity = row.offerId to row.sourceVersion
                    val result = when {
                        identity in withdrawn && identity !in active -> OfferPresence.NO_LONGER_LISTED
                        row.expiryEpochDay?.let { it < today } == true -> OfferPresence.EXPIRED
                        else -> null
                    }
                    if (result != null) removals += row.copy(presence = result.name, sourceFresh = false)
                }
            }
            progress(0, removals.size)
            removals.chunked(25).forEachIndexed { index, batch ->
                dao.upsertOffers(batch)
                progress((index * 25) + batch.size, removals.size)
            }
            removals.groupingBy { CardKey(it.programId, it.cardId) }.eachCount()
        }
}
