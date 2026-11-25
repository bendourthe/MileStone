package com.bendourthe.milestone.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "offer_automation_state")
data class OfferAutomationStateEntity(@PrimaryKey val id: Int = 1, val enabled: Boolean = true,
    val revision: Long = 1, val cycle: Long = 0, val cutoff: Long = 0)

/** Keyed card identity keeps Off sticky across source connections and canonical-card recreation. */
@Entity(tableName = "offer_card_controls", primaryKeys = ["programId", "bankCardHash"])
data class OfferCardControlEntity(val programId: String, val bankCardHash: String, val enabled: Boolean) {
    override fun toString() = "OfferCardControlEntity(enabled=$enabled)"
}

/** No card/connection cascade: removing a source must not erase an uncertain issuer effect. */
@Entity(tableName = "offer_action_work", indices = [
    Index(value = ["programId", "bankCardHash", "offerId", "sourceVersion"], unique = true),
    Index(value = ["requestId"], unique = true), Index(value = ["state", "lastCycle", "id"]),
])
data class OfferActionWorkEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0,
    val programId: String, val bankCardHash: String, val offerId: String, val sourceVersion: String,
    val cardId: String, val connectionId: String, val sourceKind: String, val accountHash: String,
    val generation: Long, val state: String = "PENDING", val reason: String? = "SOURCE_UNVERIFIED",
    val requestId: String? = null, val reservedRevision: Long? = null, val lastCycle: Long = 0,
    val createdEpochMs: Long, val updatedEpochMs: Long, val attemptedEpochMs: Long? = null,
    val confirmedEpochMs: Long? = null) {
    override fun toString() = "OfferActionWorkEntity(state=$state, reason=$reason)"
}

@Entity(tableName = "offer_campaign_reservations", primaryKeys = ["programId", "scopeHash", "campaignHash"],
    indices = [Index("workId")])
data class OfferCampaignReservationEntity(val programId: String, val scopeHash: String, val campaignHash: String,
    val workId: Long, val reservedEpochMs: Long) {
    override fun toString() = "OfferCampaignReservationEntity(<redacted>)"
}
