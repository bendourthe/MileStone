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

    @Upsert suspend fun upsertPresence(rows: List<OfferSourcePresenceEntity>)
    @Upsert suspend fun upsertSnapshot(snapshot: OfferSnapshotEntity)
    @Upsert suspend fun upsertOffers(offers: List<MerchantOfferEntity>)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addHistory(addition: OfferAdditionEntity)
}
