package com.bendourthe.milestone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val ACTION_CARD_HASHES = """
    SELECT bindingHash FROM card_coverage WHERE programId = :program AND cardId = :card
    UNION
    SELECT s.accountHash FROM offer_card_sources s
    JOIN offer_snapshots snap ON snap.programId = s.programId AND snap.connectionId = s.connectionId
        AND snap.generation = s.generation AND snap.cardId = s.lastDigits
    WHERE :program = 'amex' AND s.programId = :program AND s.connectionId = 'amex'
        AND s.sourceKind = 'AMEX_CARD' AND snap.cardId = :card AND snap.status != 'FAILED'
"""

@Dao
interface OfferActionDao {
    @Query("SELECT * FROM offer_automation_state WHERE id = 1") suspend fun control(): OfferAutomationStateEntity?
    @Upsert suspend fun control(value: OfferAutomationStateEntity)
    @Query("SELECT * FROM offer_automation_state WHERE id = 1") fun observeControl(): Flow<OfferAutomationStateEntity?>
    @Query("SELECT * FROM offer_card_controls") fun observeCardControls(): Flow<List<OfferCardControlEntity>>
    @Query(ACTION_CARD_HASHES)
    fun observeCardHashes(program: String, card: String): Flow<List<String>>
    @Query("SELECT * FROM offer_card_controls WHERE programId = :program AND bankCardHash = :hash")
    suspend fun cardControl(program: String, hash: String): OfferCardControlEntity?
    @Upsert suspend fun cardControl(value: OfferCardControlEntity)
    @Query(ACTION_CARD_HASHES)
    suspend fun cardHashes(program: String, card: String): List<String>
    @Query("SELECT * FROM offer_action_work WHERE id = :id") suspend fun work(id: Long): OfferActionWorkEntity?
    @Query("SELECT * FROM offer_action_work WHERE programId = :program AND bankCardHash = :hash AND offerId = :offer AND sourceVersion = :version")
    suspend fun work(program: String, hash: String, offer: String, version: String): OfferActionWorkEntity?
    @Query("SELECT id FROM offer_action_work WHERE requestId = :request") suspend fun requestOwner(request: String): Long?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(work: OfferActionWorkEntity): Long
    @Upsert suspend fun update(work: OfferActionWorkEntity)
    @Query("SELECT COALESCE(MAX(id), 0) FROM offer_action_work WHERE state IN ('PENDING', 'UNKNOWN')")
    suspend fun maxPending(): Long
    @Query("SELECT * FROM offer_action_work WHERE id <= :cutoff AND lastCycle < :cycle AND state IN ('PENDING', 'UNKNOWN') ORDER BY id LIMIT :limit")
    suspend fun next(cycle: Long, cutoff: Long, limit: Int): List<OfferActionWorkEntity>
    @Query("SELECT * FROM offer_action_work WHERE programId = :program AND id <= :cutoff AND lastCycle < :cycle AND state IN ('PENDING', 'UNKNOWN') ORDER BY id LIMIT :limit")
    suspend fun nextForProgram(program: String, cycle: Long, cutoff: Long, limit: Int): List<OfferActionWorkEntity>
    @Query("SELECT * FROM offer_action_work WHERE programId = :program AND bankCardHash IN (:hashes) AND id <= :cutoff AND lastCycle < :cycle AND state IN ('PENDING', 'UNKNOWN') ORDER BY id LIMIT :limit")
    suspend fun nextForCard(program: String, hashes: List<String>, cycle: Long, cutoff: Long, limit: Int): List<OfferActionWorkEntity>
    @Query("SELECT * FROM offer_action_work WHERE state IN ('RESERVED', 'ATTEMPTED')")
    suspend fun interrupted(): List<OfferActionWorkEntity>
    @Query("SELECT COUNT(*) FROM offer_action_work WHERE programId = :program AND bankCardHash = :hash AND offerId = :offer AND state IN ('ATTEMPTED', 'UNKNOWN')")
    suspend fun uncertain(program: String, hash: String, offer: String): Int
    @Query("SELECT COUNT(*) FROM offer_action_work WHERE programId = :program AND bankCardHash = :hash AND state IN ('PENDING', 'UNKNOWN', 'RESERVED', 'ATTEMPTED')")
    suspend fun pendingCount(program: String, hash: String): Int
    @Query("SELECT * FROM offer_action_work WHERE programId = :program")
    fun observeWork(program: String): Flow<List<OfferActionWorkEntity>>
    @Query("SELECT * FROM offer_campaign_reservations WHERE programId = :program AND scopeHash = :scope AND campaignHash = :campaign")
    suspend fun campaign(program: String, scope: String, campaign: String): OfferCampaignReservationEntity?
    @Upsert suspend fun campaign(value: OfferCampaignReservationEntity)
    @Query("DELETE FROM offer_campaign_reservations WHERE workId = :id") suspend fun releaseCampaign(id: Long)
}
