package com.bendourthe.milestone.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * A manually tracked card (ADR-0011). It has no foreign key to `loyalty_accounts`, `cards` or `issuer_connections`, so
 * no issuer inventory, sign-out or program removal can cascade into it. [customJson] holds a user-described product.
 */
@Entity(tableName = "manual_cards", primaryKeys = ["id"])
data class ManualCardEntity(
    val id: String,
    val label: String,
    val productId: String?,
    val customJson: String?,
    val revision: Long,
    val createdEpochMs: Long,
    val updatedEpochMs: Long,
)

/**
 * The person's assumptions for one owned card. [refKind] is `manual` or `connected`; for a connected card
 * [refProgramId] and [refCardId] are its CardKey, read and never written back. Only manual rows cascade, so removing a
 * manual card removes its assumptions; issuer deletions never touch this table.
 */
@Entity(
    tableName = "owned_card_assumptions",
    primaryKeys = ["refKind", "refProgramId", "refCardId"],
    foreignKeys = [
        ForeignKey(entity = ManualCardEntity::class, parentColumns = ["id"], childColumns = ["manualCardId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [androidx.room.Index("manualCardId")],
)
data class OwnedCardAssumptionEntity(
    val refKind: String,
    val refProgramId: String,
    val refCardId: String,
    /** The manual card for a manual row, null for a connected row; drives the cascade. */
    val manualCardId: String?,
    val assumptionsJson: String,
    val revision: Long,
    val updatedEpochMs: Long,
)

@Dao
interface ManualWalletDao {
    // Cards created in the same millisecond keep the order they were added (rowid), never their random ids' order.
    @Query("SELECT * FROM manual_cards ORDER BY createdEpochMs, rowid")
    fun observeCards(): Flow<List<ManualCardEntity>>

    @Query("SELECT * FROM manual_cards WHERE id = :id")
    suspend fun card(id: String): ManualCardEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCard(card: ManualCardEntity)

    @Query(
        "UPDATE manual_cards SET label = :label, productId = :productId, customJson = :customJson, revision = :revision, " +
            "updatedEpochMs = :updatedEpochMs WHERE id = :id AND revision = :expectedRevision",
    )
    suspend fun updateCard(id: String, label: String, productId: String?, customJson: String?, revision: Long, updatedEpochMs: Long, expectedRevision: Long): Int

    @Query("DELETE FROM manual_cards WHERE id = :id AND revision = :expectedRevision")
    suspend fun deleteCard(id: String, expectedRevision: Long): Int

    @Query("SELECT * FROM owned_card_assumptions WHERE refKind = :kind AND refProgramId = :programId AND refCardId = :cardId")
    fun observeAssumptions(kind: String, programId: String, cardId: String): Flow<OwnedCardAssumptionEntity?>

    @Query("SELECT * FROM owned_card_assumptions WHERE refKind = :kind AND refProgramId = :programId AND refCardId = :cardId")
    suspend fun assumptions(kind: String, programId: String, cardId: String): OwnedCardAssumptionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putAssumptions(row: OwnedCardAssumptionEntity)
}
