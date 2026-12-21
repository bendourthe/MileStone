package com.bendourthe.milestone.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One benefit's terms (v0.10.0 Phase 5), apart from the benefit rows so a section-scoped benefit replacement never
 * touches them. [termsKey] is the benefit's title key (`BenefitTitleKey`); removing the card removes its terms.
 */
@Entity(
    tableName = "benefit_terms",
    primaryKeys = ["programId", "cardId", "termsKey"],
    foreignKeys = [
        ForeignKey(
            entity = CardEntity::class,
            parentColumns = ["programId", "cardId"],
            childColumns = ["programId", "cardId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("programId", "cardId")],
)
data class BenefitTermsEntity(
    val programId: String,
    val cardId: String,
    val termsKey: String,
    val terms: String,
    val readEpochMs: Long,
)

@Dao
interface BenefitTermsDao {
    @Query("SELECT * FROM benefit_terms WHERE programId = :programId AND cardId = :cardId ORDER BY termsKey")
    fun observe(programId: String, cardId: String): Flow<List<BenefitTermsEntity>>

    @Upsert
    suspend fun upsert(rows: List<BenefitTermsEntity>)

    @Query("DELETE FROM benefit_terms WHERE programId = :programId AND cardId = :cardId")
    suspend fun deleteForCard(programId: String, cardId: String)

    @Query("SELECT MAX(readEpochMs) FROM benefit_terms WHERE programId = :programId AND cardId = :cardId")
    suspend fun lastRead(programId: String, cardId: String): Long?
}
