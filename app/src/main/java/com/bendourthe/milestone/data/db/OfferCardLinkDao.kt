package com.bendourthe.milestone.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface OfferCardLinkDao {
    @Query("SELECT * FROM offer_card_sources WHERE programId = :programId AND (boundConnectionId IS NULL OR boundProgramId IS NULL OR boundCardId IS NULL OR linkMethod IS NULL OR boundConnectionId != connectionId OR boundProgramId != programId OR linkMethod NOT IN ('OWNER', 'ISSUER', 'CATALOG')) ORDER BY observedEpochMs DESC, accountHash")
    fun observePending(programId: String): Flow<List<OfferCardSourceEntity>>

    @Query("SELECT * FROM offer_card_sources WHERE connectionId = :connectionId AND sourceKind = :kind AND accountHash = :hash")
    suspend fun source(connectionId: String, kind: String, hash: String): OfferCardSourceEntity?

    @Query("SELECT cc.cardId FROM card_coverage cc WHERE cc.connectionId = :connectionId AND cc.programId = :programId AND EXISTS (SELECT 1 FROM offer_card_sources s WHERE s.connectionId = :connectionId AND s.programId = :programId AND s.sourceKind = :kind AND s.accountHash = :hash) AND NOT EXISTS (SELECT 1 FROM offer_card_sources linked WHERE linked.connectionId = :connectionId AND linked.sourceKind = :kind AND linked.accountHash != :hash AND linked.boundConnectionId = :connectionId AND linked.boundProgramId = :programId AND linked.boundCardId = cc.cardId AND linked.linkMethod IN ('OWNER', 'ISSUER', 'CATALOG')) ORDER BY cc.cardId")
    fun observeCandidateIds(connectionId: String, programId: String, kind: String, hash: String): Flow<List<String>>

    @Query("SELECT COUNT(*) > 0 FROM offer_card_sources WHERE connectionId = :connectionId AND sourceKind = :kind AND accountHash != :hash AND boundConnectionId = :connectionId AND boundProgramId = :programId AND boundCardId = :cardId AND linkMethod IN ('OWNER', 'ISSUER', 'CATALOG')")
    suspend fun cardAssignedElsewhere(connectionId: String, programId: String, kind: String, hash: String, cardId: String): Boolean

    @Query("SELECT * FROM offer_card_sources WHERE connectionId = :connectionId ORDER BY accountHash")
    suspend fun sources(connectionId: String): List<OfferCardSourceEntity>

    @Upsert
    suspend fun upsert(source: OfferCardSourceEntity)
}
