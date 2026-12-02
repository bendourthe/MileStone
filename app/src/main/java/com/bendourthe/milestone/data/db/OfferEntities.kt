package com.bendourthe.milestone.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(tableName = "merchant_offers", primaryKeys = ["programId", "cardId", "offerId"],
    foreignKeys = [ForeignKey(entity = CardEntity::class, parentColumns = ["programId", "cardId"],
        childColumns = ["programId", "cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("programId", "cardId")])
data class MerchantOfferEntity(
    val programId: String, val cardId: String, val offerId: String,
    val merchant: String, val title: String, val description: String?, val eligibility: String,
    val enrollment: String, val expiryLabel: String?, val sourceVersion: String?, val campaignHash: String?,
    val terms: String?, val category: String?, val expiryEpochDay: Long?, val presence: String,
    val sourceFresh: Boolean, val lastSeenEpochMs: Long, val lastConfirmedAddedEpochMs: Long?,
) {
    override fun toString() = "MerchantOfferEntity(<redacted>)"
}

@Entity(tableName = "offer_snapshots", primaryKeys = ["programId", "cardId"], foreignKeys = [
    ForeignKey(entity = CardEntity::class, parentColumns = ["programId", "cardId"],
        childColumns = ["programId", "cardId"], onDelete = ForeignKey.CASCADE),
    ForeignKey(entity = ConnectionEntity::class, parentColumns = ["connectionId"],
        childColumns = ["connectionId"], onDelete = ForeignKey.SET_NULL),
], indices = [Index("connectionId")])
data class OfferSnapshotEntity(val programId: String, val cardId: String, val connectionId: String?,
                               val generation: Long, val observedEpochMs: Long, val status: String) {
    override fun toString() = "OfferSnapshotEntity(<redacted>)"
}

@Entity(tableName = "offer_additions", primaryKeys = ["programId", "cardId", "offerId", "sourceVersion"],
    foreignKeys = [ForeignKey(entity = CardEntity::class, parentColumns = ["programId", "cardId"],
        childColumns = ["programId", "cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("programId", "cardId")])
data class OfferAdditionEntity(val programId: String, val cardId: String, val offerId: String,
                               val sourceVersion: String, val confirmedEpochMs: Long) {
    override fun toString() = "OfferAdditionEntity(<redacted>)"
}

/** Presence evidence belongs to one native source, independently of confirmed addition history. */
@Entity(tableName = "offer_source_presence", primaryKeys = ["programId", "cardId", "offerId", "sourceScope"],
    foreignKeys = [ForeignKey(entity = MerchantOfferEntity::class,
        parentColumns = ["programId", "cardId", "offerId"], childColumns = ["programId", "cardId", "offerId"],
        onDelete = ForeignKey.CASCADE)])
data class OfferSourcePresenceEntity(val programId: String, val cardId: String, val offerId: String,
                                     val sourceScope: String, val present: Boolean, val sourceVersion: String? = null) {
    override fun toString() = "OfferSourcePresenceEntity(<redacted>)"
}
