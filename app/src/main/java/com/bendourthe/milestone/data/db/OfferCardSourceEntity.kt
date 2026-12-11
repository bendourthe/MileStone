package com.bendourthe.milestone.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "offer_card_sources",
    primaryKeys = ["connectionId", "sourceKind", "accountHash"],
    foreignKeys = [
        ForeignKey(entity = ConnectionEntity::class, parentColumns = ["connectionId"], childColumns = ["connectionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CardCoverageEntity::class,
            parentColumns = ["connectionId", "programId", "cardId"],
            childColumns = ["boundConnectionId", "boundProgramId", "boundCardId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("connectionId"), Index("programId"), Index(value = ["boundConnectionId", "boundProgramId", "boundCardId"])],
)
data class OfferCardSourceEntity(
    val connectionId: String,
    val sourceKind: String,
    val accountHash: String,
    val programId: String,
    val generation: Long,
    val observedEpochMs: Long,
    val label: String?,
    val lastDigits: String?,
    val boundConnectionId: String? = null,
    val boundProgramId: String? = null,
    val boundCardId: String? = null,
    val linkMethod: String? = null,
) {
    override fun toString() = "OfferCardSourceEntity(<redacted>)"
}
