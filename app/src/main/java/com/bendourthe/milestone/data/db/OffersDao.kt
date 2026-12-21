package com.bendourthe.milestone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface OffersDao {
    // Every participating table invalidates this signal. The repository reads the projection in one transaction.
    @Query("SELECT (SELECT COUNT(*) FROM offer_snapshots WHERE programId = :programId AND cardId = :cardId) + (SELECT COUNT(*) FROM merchant_offers WHERE programId = :programId AND cardId = :cardId) + (SELECT COUNT(*) FROM offer_additions WHERE programId = :programId AND cardId = :cardId) + (SELECT COUNT(*) FROM offer_source_presence WHERE programId = :programId AND cardId = :cardId)")
    fun observeChanges(programId: String, cardId: String): Flow<Int>

    @Query("SELECT * FROM offer_snapshots WHERE programId = :programId AND cardId = :cardId")
    suspend fun snapshot(programId: String, cardId: String): OfferSnapshotEntity?

    @Query("SELECT * FROM merchant_offers WHERE programId = :programId AND cardId = :cardId ORDER BY offerId")
    suspend fun offers(programId: String, cardId: String): List<MerchantOfferEntity>

    @Query("SELECT * FROM offer_additions WHERE programId = :programId AND cardId = :cardId ORDER BY confirmedEpochMs, offerId, sourceVersion")
    suspend fun history(programId: String, cardId: String): List<OfferAdditionEntity>

    @Query("SELECT * FROM offer_source_presence WHERE programId = :programId AND cardId = :cardId")
    suspend fun presence(programId: String, cardId: String): List<OfferSourcePresenceEntity>

    // Length-prefixed program identity keeps exact pairs distinct, including shared card ids across programs.
    @Query("SELECT (SELECT COUNT(*) FROM offer_snapshots) + (SELECT COUNT(*) FROM merchant_offers) + (SELECT COUNT(*) FROM offer_additions) + (SELECT COUNT(*) FROM offer_source_presence)")
    fun observeBatchChanges(): Flow<Int>

    @Query("SELECT * FROM offer_snapshots WHERE (length(programId) || ':' || programId || cardId) IN (:keys)")
    suspend fun snapshots(keys: List<String>): List<OfferSnapshotEntity>

    @Query("SELECT * FROM merchant_offers WHERE (length(programId) || ':' || programId || cardId) IN (:keys) ORDER BY offerId")
    suspend fun offers(keys: List<String>): List<MerchantOfferEntity>

    @Query("SELECT * FROM offer_additions WHERE (length(programId) || ':' || programId || cardId) IN (:keys) ORDER BY confirmedEpochMs, offerId, sourceVersion")
    suspend fun history(keys: List<String>): List<OfferAdditionEntity>

    @Query("SELECT * FROM offer_source_presence WHERE (length(programId) || ':' || programId || cardId) IN (:keys)")
    suspend fun presence(keys: List<String>): List<OfferSourcePresenceEntity>

    @Upsert suspend fun upsertPresence(rows: List<OfferSourcePresenceEntity>)
    @Upsert suspend fun upsertSnapshot(snapshot: OfferSnapshotEntity)
    @Upsert suspend fun upsertOffers(offers: List<MerchantOfferEntity>)
    @Query("UPDATE merchant_offers SET presence = 'NO_LONGER_LISTED', sourceFresh = 0 WHERE programId = :programId AND cardId = :cardId")
    suspend fun retireProductOffers(programId: String, cardId: String)
    @Query("UPDATE offer_source_presence SET present = 0 WHERE programId = :programId AND cardId = :cardId")
    suspend fun retireProductPresence(programId: String, cardId: String)
    @Query("UPDATE offer_snapshots SET status = 'FAILED' WHERE programId = :programId AND cardId = :cardId")
    suspend fun invalidateProductSnapshot(programId: String, cardId: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addHistory(addition: OfferAdditionEntity)
    @Query("DELETE FROM merchant_offers WHERE programId IN (:programs)") suspend fun deleteOffers(programs: List<String>)
    @Query("DELETE FROM offer_source_presence WHERE programId IN (:programs)") suspend fun deletePresence(programs: List<String>)
    @Query("DELETE FROM offer_snapshots WHERE programId IN (:programs)") suspend fun deleteSnapshots(programs: List<String>)
}
