package com.bendourthe.milestone.data.db

import androidx.room.withTransaction
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine

/** Durable bookkeeping, never a source of issuer permission and never a dispatcher. */
class RoomOfferActionLedger(private val db: MileStoneDatabase) : OfferActionLedger {
    private val dao get() = db.offerActionDao()
    private val links = RoomOfferCardLinkRepository(db)
    private data class BindingScope(val source: OfferSourceKey, val card: CardKey, val generation: Long, val hash: String) {
        override fun toString() = "OfferBindingScope(<redacted>)"
    }

    override fun observeCounts(programId: String): Flow<OfferActionCounts> = dao.observeWork(programId).map { rows ->
        OfferActionCounts(rows.count { it.state == "ADDED" }, rows.count { it.state in setOf("PENDING", "RESERVED") },
            rows.count { it.state in setOf("ATTEMPTED", "UNKNOWN") }, rows.count { it.state in setOf("FAILED", "UNSUPPORTED") })
    }
    override fun observeCardWork(card: CardKey): Flow<List<OfferActionWork>> =
        combine(dao.observeWork(card.programId), dao.observeCardHashes(card.programId, card.cardId)) { rows, hashes ->
            val hash = hashes.distinct().singleOrNull()
            rows.filter { hash != null && it.bankCardHash == hash }.map { it.work() }
        }
    override suspend fun pendingCount(card: CardKey): Int? = db.withTransaction {
        val hash = bankHash(card) ?: return@withTransaction null
        dao.pendingCount(card.programId, hash)
    }
    override fun observeControls(card: CardKey?): Flow<OfferAutomationControls> {
        if (card == null) return dao.observeControl().map { OfferAutomationControls(it?.enabled ?: true, revision = it?.revision ?: 1) }
        return combine(dao.observeControl(), dao.observeCardControls(), dao.observeCardHashes(card.programId, card.cardId)) { state, controls, hashes ->
            val hash = hashes.distinct().singleOrNull()
            OfferAutomationControls(state?.enabled ?: true, hash != null && controls.none {
                it.programId == card.programId && it.bankCardHash == hash && !it.enabled
            }, state?.revision ?: 1)
        }
    }
    override suspend fun enqueueRead(read: OfferRead) = db.withTransaction {
        if (read.status == OfferReadStatus.FAILED) return@withTransaction
        val snapshot = db.offersDao().snapshot(read.card.programId, read.card.cardId) ?: return@withTransaction
        if (snapshot.connectionId != read.source.connectionId || snapshot.generation != read.generation ||
            snapshot.observedEpochMs != read.observedEpochMs || snapshot.status == "FAILED") return@withTransaction
        val hash = bankHash(read.card) ?: return@withTransaction
        val stored = db.offersDao().offers(read.card.programId, read.card.cardId).associateBy { it.offerId }
        val scope = "${read.source.connectionId}:${read.source.kind.name}:${read.source.accountHash}"
        val presence = db.offersDao().presence(read.card.programId, read.card.cardId)
            .filter { it.present && it.sourceScope == scope }.mapTo(mutableSetOf()) { it.offerId to it.sourceVersion }
        val admitted = read.offers.filter { offer ->
            val row = stored[offer.id]
            row != null && row.sourceFresh == offer.sourceFresh && row.lastSeenEpochMs == read.observedEpochMs &&
                row.sourceVersion == offer.sourceVersion && (row.enrollment == offer.enrollment.name ||
                    !offer.sourceFresh && row.enrollment == OfferEnrollment.UNKNOWN.name) &&
                (offer.id to offer.sourceVersion) in presence
        }
        val targets = admitted.associate { offer -> offer.id to OfferActionTarget(
            OfferActionKey(read.card.programId, hash, offer.id, offer.sourceVersion), read.card, read.source, read.generation) }
        val first = targets.values.firstOrNull() ?: return@withTransaction
        if (!binding(first)) return@withTransaction
        enqueue(targets.values.toList(), read.observedEpochMs)
        for (offer in admitted) {
            // An unqualified read can explain pending work, but can never resolve an issuer outcome.
            if (!offer.sourceFresh || offer.enrollment == OfferEnrollment.UNKNOWN) continue
            val target = targets.getValue(offer.id)
            val row = dao.work(target.key.programId, hash, offer.id, offer.sourceVersion.orEmpty()) ?: continue
            if (row.state in setOf("ATTEMPTED", "UNKNOWN")) {
                val attempted = row.attemptedEpochMs
                // Amex requires a separate post-click issuer read through reconcile().
                if (read.source.kind != OfferSourceKind.AMEX_CARD && attempted != null && read.observedEpochMs > attempted)
                    confirmed(row, offer.enrollment, read.observedEpochMs, read.observedEpochMs)
            } else if (offer.enrollment == OfferEnrollment.ADDED && row.state != "ADDED") {
                // Bank-confirmed prior additions need no new attempt. Retain any explicit campaign hold.
                confirmed(row, offer.enrollment, read.observedEpochMs, read.observedEpochMs)
            }
        }
    }
    private suspend fun state(): OfferAutomationStateEntity = dao.control() ?: OfferAutomationStateEntity().also { dao.control(it) }
    private suspend fun bankHash(card: CardKey): String? = dao.cardHashes(card.programId, card.cardId).distinct().singleOrNull()
    override suspend fun controls(card: CardKey): OfferAutomationControls = db.withTransaction {
        val state = state(); val hash = bankHash(card)
        OfferAutomationControls(state.enabled, hash != null && dao.cardControl(card.programId, hash)?.enabled != false, state.revision)
    }
    override suspend fun setEnabled(enabled: Boolean) = db.withTransaction {
        val old = state()
        if (old.enabled != enabled) dao.control(old.copy(enabled = enabled, revision = Math.addExact(old.revision, 1)))
    }
    override suspend fun setCardEnabled(card: CardKey, enabled: Boolean) = db.withTransaction {
        val hash = requireNotNull(bankHash(card)) { "Unknown native card identity" }
        val old = state()
        if ((dao.cardControl(card.programId, hash)?.enabled ?: true) != enabled) {
            dao.cardControl(OfferCardControlEntity(card.programId, hash, enabled))
            dao.control(old.copy(revision = Math.addExact(old.revision, 1)))
        }
    }
    override suspend fun enqueue(targets: List<OfferActionTarget>, nowEpochMs: Long) = db.withTransaction {
        require(targets.size <= 5000 && nowEpochMs >= 0) { "Invalid bounded action work" }
        // One transaction fixes these identities; repeated offers on a card need one binding lookup.
        val verified = mutableMapOf<BindingScope, Boolean>()
        for (target in targets) {
            val scope = BindingScope(target.source, target.card, target.generation, target.key.bankCardHash)
            val bound = verified[scope] ?: binding(target).also { verified[scope] = it }
            if (!bound) continue
            val key = target.key
            val previous = dao.work(key.programId, key.bankCardHash, key.offerId, key.sourceVersion.orEmpty())
            if (previous == null) {
                dao.insert(OfferActionWorkEntity(programId = key.programId, bankCardHash = key.bankCardHash,
                    offerId = key.offerId, sourceVersion = key.sourceVersion.orEmpty(), cardId = target.card.cardId,
                    connectionId = target.source.connectionId, sourceKind = target.source.kind.name,
                    accountHash = target.source.accountHash, generation = target.generation,
                    createdEpochMs = nowEpochMs, updatedEpochMs = nowEpochMs))
            } else if (previous.state !in setOf("RESERVED", "ATTEMPTED", "ADDED")) {
                val changed = previous.connectionId != target.source.connectionId || previous.accountHash != target.source.accountHash ||
                    previous.generation != target.generation || previous.cardId != target.card.cardId
                dao.update(previous.copy(cardId = target.card.cardId, connectionId = target.source.connectionId,
                    sourceKind = target.source.kind.name, accountHash = target.source.accountHash, generation = target.generation,
                    state = if (changed && previous.state in setOf("FAILED", "UNSUPPORTED")) "PENDING" else previous.state,
                    updatedEpochMs = nowEpochMs))
            }
        }
    }
    override suspend fun next(limit: Int): List<OfferActionWork> = nextSelected(limit, null)
    override suspend fun nextForCard(card: CardKey, limit: Int): List<OfferActionWork> = nextSelected(limit, card)

    override suspend fun nextForProgram(program: String, limit: Int) = nextSelected(limit, null, program)

    private suspend fun nextSelected(limit: Int, card: CardKey?, program: String? = null): List<OfferActionWork> = db.withTransaction {
        require(limit in 1..250) { "Invalid action work limit" }
        val hashes = card?.let { dao.cardHashes(it.programId, it.cardId) }.orEmpty()
        if (card != null && hashes.isEmpty()) return@withTransaction emptyList()
        suspend fun selected(cycle: Long, cutoff: Long) = when {
            card != null -> dao.nextForCard(card.programId, hashes, cycle, cutoff, limit)
            program != null -> dao.nextForProgram(program, cycle, cutoff, limit)
            else -> dao.next(cycle, cutoff, limit)
        }
        var state = state()
        var rows = if (state.cycle > 0) selected(state.cycle, state.cutoff) else emptyList()
        if (rows.isEmpty()) {
            val cutoff = dao.maxPending()
            if (cutoff == 0L) return@withTransaction emptyList()
            state = state.copy(cycle = Math.addExact(state.cycle, 1), cutoff = cutoff)
            dao.control(state)
            rows = selected(state.cycle, state.cutoff)
        }
        rows.map { row -> dao.update(row.copy(lastCycle = state.cycle)); row.work() }
    }
    override suspend fun reserve(id: Long, requestId: String, restriction: OfferRestriction,
                                 nowEpochMs: Long): OfferReservation = db.withTransaction {
        require(Regex("r_[0-9a-f]{32}").matches(requestId) && nowEpochMs >= 0) { "Invalid native request" }
        val row = dao.work(id) ?: return@withTransaction OfferReservation.Pending(OfferPendingReason.IDENTITY_CHANGED)
        suspend fun pending(reason: OfferPendingReason): OfferReservation.Pending {
            if (row.state == "PENDING") dao.update(row.copy(reason = reason.name, updatedEpochMs = nowEpochMs))
            return OfferReservation.Pending(reason)
        }
        if (row.state == "ADDED") return@withTransaction OfferReservation.AlreadyAdded
        if (row.state in setOf("ATTEMPTED", "UNKNOWN") || dao.uncertain(row.programId, row.bankCardHash, row.offerId) > 0)
            return@withTransaction OfferReservation.AwaitConfirmation
        if (row.state != "PENDING" || dao.requestOwner(requestId) != null)
            return@withTransaction pending(OfferPendingReason.NEEDS_CONFIRMATION)
        denial(row, nowEpochMs)?.let { return@withTransaction pending(it) }
        when (restriction) {
            OfferRestriction.Unverified -> return@withTransaction pending(OfferPendingReason.RESTRICTION_UNVERIFIED)
            OfferRestriction.Ordinary -> Unit
            is OfferRestriction.Exclusive -> {
                if (!restriction.coverageComplete || row.bankCardHash !in restriction.eligibleCards)
                    return@withTransaction pending(OfferPendingReason.RESTRICTION_UNVERIFIED)
                if (restriction.addedCards.isNotEmpty()) return@withTransaction pending(OfferPendingReason.CAMPAIGN_HELD)
                val selected = restriction.selectedCard ?: restriction.eligibleCards.singleOrNull()
                    ?: return@withTransaction pending(OfferPendingReason.SELECTION_REQUIRED)
                if (selected != row.bankCardHash) return@withTransaction pending(OfferPendingReason.SELECTION_REQUIRED)
                val held = dao.campaign(row.programId, restriction.scopeHash, restriction.campaignHash)
                if (held != null && held.workId != row.id) return@withTransaction pending(OfferPendingReason.CAMPAIGN_HELD)
                dao.campaign(OfferCampaignReservationEntity(row.programId, restriction.scopeHash, restriction.campaignHash, row.id, nowEpochMs))
            }
        }
        val reserved = row.copy(state = "RESERVED", reason = null, requestId = requestId,
            reservedRevision = state().revision, attemptedEpochMs = null, confirmedEpochMs = null, updatedEpochMs = nowEpochMs)
        dao.update(reserved)
        OfferReservation.Reserved(reserved.work())
    }
    override suspend fun markAttempted(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean = db.withTransaction {
        val row = dao.work(id) ?: return@withTransaction false
        if (row.state != "RESERVED" || row.requestId != requestId || row.reservedRevision != controlsRevision ||
            state().revision != controlsRevision || denial(row, nowEpochMs) != null) return@withTransaction false
        dao.update(row.copy(state = "ATTEMPTED", attemptedEpochMs = nowEpochMs, updatedEpochMs = nowEpochMs,
            reason = "NEEDS_CONFIRMATION"))
        true
    }
    override suspend fun verifyAttempt(id: Long, requestId: String, controlsRevision: Long, nowEpochMs: Long): Boolean = db.withTransaction {
        val row = dao.work(id) ?: return@withTransaction false
        row.state == "ATTEMPTED" && row.requestId == requestId && row.reservedRevision == controlsRevision &&
            state().revision == controlsRevision && denial(row, nowEpochMs) == null
    }
    override suspend fun markUnknown(id: Long, requestId: String, nowEpochMs: Long) = db.withTransaction {
        val row = dao.work(id) ?: return@withTransaction
        if (row.requestId == requestId && row.state == "ATTEMPTED") dao.update(row.copy(state = "UNKNOWN",
            reason = "NEEDS_CONFIRMATION", updatedEpochMs = nowEpochMs))
    }
    override suspend fun releaseBeforeDispatch(id: Long, requestId: String, reason: OfferPendingReason, nowEpochMs: Long) = db.withTransaction {
        require(nowEpochMs >= 0) { "Invalid action time" }
        val row = dao.work(id) ?: return@withTransaction
        if (row.state == "RESERVED" && row.requestId == requestId && row.attemptedEpochMs == null) {
            dao.releaseCampaign(row.id)
            dao.update(row.copy(state = "PENDING", reason = reason.name, requestId = null,
                reservedRevision = null, updatedEpochMs = nowEpochMs))
        }
    }
    override suspend fun reconcile(id: Long, confirmation: OfferEnrollmentConfirmation, nowEpochMs: Long): Boolean = db.withTransaction {
        require(nowEpochMs >= 0) { "Invalid action time" }
        val row = dao.work(id) ?: return@withTransaction false
        val proof = confirmation.target
        val attempted = row.attemptedEpochMs ?: return@withTransaction false
        if (row.state !in setOf("ATTEMPTED", "UNKNOWN") || row.work().target.key != proof.key ||
            !binding(proof) || confirmation.observedEpochMs <= attempted || confirmation.observedEpochMs > nowEpochMs ||
            nowEpochMs - confirmation.observedEpochMs > 30_000) return@withTransaction false
        val snapshot = db.offersDao().snapshot(proof.card.programId, proof.card.cardId) ?: return@withTransaction false
        val offer = db.offersDao().offers(proof.card.programId, proof.card.cardId).firstOrNull { it.offerId == proof.key.offerId }
            ?: return@withTransaction false
        val scope = "${proof.source.connectionId}:${proof.source.kind.name}:${proof.source.accountHash}"
        val present = db.offersDao().presence(proof.card.programId, proof.card.cardId).any {
            it.offerId == proof.key.offerId && it.sourceScope == scope && it.sourceVersion == proof.key.sourceVersion && it.present
        }
        if (snapshot.connectionId != proof.source.connectionId || snapshot.generation != proof.generation || snapshot.status == "FAILED" ||
            snapshot.observedEpochMs != confirmation.observedEpochMs || offer.lastSeenEpochMs != confirmation.observedEpochMs ||
            !offer.sourceFresh || !present || offer.sourceVersion != proof.key.sourceVersion || offer.presence != "LISTED" ||
            offer.enrollment != confirmation.enrollment.name) return@withTransaction false
        confirmed(row, confirmation.enrollment, confirmation.observedEpochMs, nowEpochMs)
        true
    }
    private suspend fun confirmed(row: OfferActionWorkEntity, enrollment: OfferEnrollment, observed: Long, now: Long) {
        val added = enrollment == OfferEnrollment.ADDED
        // An authoritative negative resolves uncertainty, but never schedules an immediate retry.
        if (!added) dao.releaseCampaign(row.id)
        dao.update(row.copy(state = if (added) "ADDED" else "FAILED", reason = if (added) null else "DISPATCH_FAILED",
            reservedRevision = null, confirmedEpochMs = if (added) observed else null, updatedEpochMs = now))
    }
    override suspend fun recover(nowEpochMs: Long) = recoverInterrupted(null, nowEpochMs)
    override suspend fun recoverForProgram(program: String, nowEpochMs: Long) = recoverInterrupted(program, nowEpochMs)
    private suspend fun recoverInterrupted(program: String?, nowEpochMs: Long) = db.withTransaction {
        for (row in dao.interrupted()) {
            if (program != null && row.programId != program) continue
            if (row.state == "ATTEMPTED") dao.update(row.copy(state = "UNKNOWN", reason = "NEEDS_CONFIRMATION", updatedEpochMs = nowEpochMs))
            else {
                dao.releaseCampaign(row.id)
                dao.update(row.copy(state = "PENDING", reason = "SOURCE_UNVERIFIED", requestId = null,
                    reservedRevision = null, updatedEpochMs = nowEpochMs))
            }
        }
    }
    private suspend fun binding(target: OfferActionTarget): Boolean {
        val source = db.offerCardLinkDao().source(target.source.connectionId, target.source.kind.name, target.source.accountHash)
        return source?.generation == target.generation && links.resolve(target.source)?.card == target.card &&
            bankHash(target.card) == target.key.bankCardHash
    }
    private suspend fun denial(row: OfferActionWorkEntity, now: Long): OfferPendingReason? {
        val target = row.work().target
        if (!binding(target)) return OfferPendingReason.IDENTITY_CHANGED
        val controls = controls(target.card)
        if (!controls.enabled) return OfferPendingReason.PAUSED
        if (!controls.cardEnabled) return OfferPendingReason.CARD_OFF
        val snapshot = db.offersDao().snapshot(row.programId, row.cardId) ?: return OfferPendingReason.SOURCE_UNVERIFIED
        val offer = db.offersDao().offers(row.programId, row.cardId).firstOrNull { it.offerId == row.offerId }
            ?: return OfferPendingReason.SOURCE_UNVERIFIED
        // Epoch-day expiry is an absolute date, independent of untrusted display labels.
        if (offer.expiryEpochDay != null && offer.expiryEpochDay < java.lang.Math.floorDiv(now, 86_400_000L))
            return OfferPendingReason.EXPIRED
        val scope = "${row.connectionId}:${row.sourceKind}:${row.accountHash}"
        val present = db.offersDao().presence(row.programId, row.cardId).any {
            it.offerId == row.offerId && it.sourceScope == scope && it.sourceVersion.orEmpty() == row.sourceVersion && it.present
        }
        if (snapshot.connectionId != row.connectionId || snapshot.generation != row.generation || snapshot.status == "FAILED" ||
            !offer.sourceFresh || offer.lastSeenEpochMs != snapshot.observedEpochMs || snapshot.observedEpochMs > now ||
            now - snapshot.observedEpochMs > 30_000 || !present || offer.sourceVersion.orEmpty() != row.sourceVersion ||
            offer.presence != "LISTED" || offer.eligibility != "ELIGIBLE" || offer.enrollment != "NOT_ADDED")
            return OfferPendingReason.SOURCE_UNVERIFIED
        return null
    }
    private fun OfferActionWorkEntity.work(): OfferActionWork {
        val key = OfferActionKey(programId, bankCardHash, offerId, sourceVersion.takeIf(String::isNotEmpty))
        val source = OfferSourceKey(connectionId, OfferSourceKind.valueOf(sourceKind), accountHash)
        return OfferActionWork(id, OfferActionTarget(key, CardKey(programId, cardId), source, generation),
            OfferActionState.valueOf(state), reason?.let(OfferPendingReason::valueOf), requestId)
    }
}
