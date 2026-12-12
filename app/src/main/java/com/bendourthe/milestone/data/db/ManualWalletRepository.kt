package com.bendourthe.milestone.data.db

import android.database.SQLException
import android.util.Log
import androidx.room.withTransaction
import com.bendourthe.milestone.domain.CapUsage
import com.bendourthe.milestone.domain.CardAssumptions
import com.bendourthe.milestone.domain.CustomProduct
import com.bendourthe.milestone.domain.ManualCard
import com.bendourthe.milestone.domain.ManualCardId
import com.bendourthe.milestone.domain.ManualWalletLimits
import com.bendourthe.milestone.domain.ManualWalletRepository
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.UserRule
import com.bendourthe.milestone.domain.WalletWrite
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Room storage for the manual wallet (ADR-0011). Every write checks the stored revision inside one transaction, so a
 * stale edit is refused rather than overwriting a newer value, and a failed write changes nothing. Logs carry counts and
 * outcomes only, never labels, products or values.
 */
class RoomManualWalletRepository(private val db: MileStoneDatabase) : ManualWalletRepository {
    private val dao = db.manualWalletDao()

    override fun observeCards(): Flow<List<ManualCard>> = dao.observeCards().map { rows -> rows.mapNotNull { it.toDomain() } }

    override suspend fun card(id: ManualCardId): ManualCard? = dao.card(id.value)?.toDomain()

    override suspend fun create(label: String, productId: String?, custom: CustomProduct?, nowEpochMs: Long): Pair<ManualCardId?, WalletWrite> {
        val id = ManualCardId.random()
        val card = ManualCard(id, label, productId, custom, revision = 1, createdEpochMs = nowEpochMs, updatedEpochMs = nowEpochMs)
        val reasons = ManualWalletLimits.check(card)
        if (reasons.isNotEmpty()) return null to WalletWrite.Invalid(reasons)
        return guarded("manual card create") {
            dao.insertCard(card.toEntity())
            WalletWrite.Saved(1)
        }.let { write -> (if (write is WalletWrite.Saved) id else null) to write }
    }

    override suspend fun update(card: ManualCard, expectedRevision: Long, nowEpochMs: Long): WalletWrite {
        val reasons = ManualWalletLimits.check(card)
        if (reasons.isNotEmpty()) return WalletWrite.Invalid(reasons)
        return guarded("manual card update") {
            db.withTransaction {
                val stored = dao.card(card.id.value) ?: return@withTransaction WalletWrite.Missing
                if (stored.revision != expectedRevision) return@withTransaction WalletWrite.Conflict(stored.revision)
                val next = expectedRevision + 1
                val entity = card.toEntity()
                dao.updateCard(card.id.value, entity.label, entity.productId, entity.customJson, next, nowEpochMs, expectedRevision)
                WalletWrite.Saved(next)
            }
        }
    }

    override suspend fun remove(id: ManualCardId, expectedRevision: Long): WalletWrite = guarded("manual card removal") {
        db.withTransaction {
            val stored = dao.card(id.value) ?: return@withTransaction WalletWrite.Missing
            if (stored.revision != expectedRevision) return@withTransaction WalletWrite.Conflict(stored.revision)
            dao.deleteCard(id.value, expectedRevision)
            WalletWrite.Saved(expectedRevision)
        }
    }

    override fun observeAssumptions(ref: OwnedCardRef): Flow<CardAssumptions> {
        val (kind, programId, cardId) = key(ref)
        return dao.observeAssumptions(kind, programId, cardId).map { row -> row?.toDomain() ?: CardAssumptions.NONE }
    }

    override suspend fun saveAssumptions(ref: OwnedCardRef, assumptions: CardAssumptions, expectedRevision: Long, nowEpochMs: Long): WalletWrite {
        val reasons = ManualWalletLimits.check(assumptions)
        if (reasons.isNotEmpty()) return WalletWrite.Invalid(reasons)
        val (kind, programId, cardId) = key(ref)
        return guarded("card assumptions save") {
            db.withTransaction {
                if (ref is OwnedCardRef.Manual && dao.card(ref.id.value) == null) return@withTransaction WalletWrite.Missing
                val stored = dao.assumptions(kind, programId, cardId)?.revision ?: 0
                if (stored != expectedRevision) return@withTransaction WalletWrite.Conflict(stored)
                val next = expectedRevision + 1
                dao.putAssumptions(
                    OwnedCardAssumptionEntity(
                        refKind = kind, refProgramId = programId, refCardId = cardId,
                        manualCardId = (ref as? OwnedCardRef.Manual)?.id?.value,
                        assumptionsJson = json.encodeToString(AssumptionsJson.serializer(), assumptions.toJson()),
                        revision = next, updatedEpochMs = nowEpochMs,
                    ),
                )
                WalletWrite.Saved(next)
            }
        }
    }

    private suspend fun guarded(what: String, block: suspend () -> WalletWrite): WalletWrite = try {
        block().also { Log.i(TAG, "$what: ${it::class.simpleName}") }
    } catch (e: SQLException) {
        Log.w(TAG, "$what failed: ${e::class.simpleName}")
        WalletWrite.Failed
    } catch (e: IllegalStateException) {
        Log.w(TAG, "$what failed: ${e::class.simpleName}")
        WalletWrite.Failed
    }

    companion object {
        private const val TAG = "ManualWallet"
        const val MANUAL = "manual"
        const val CONNECTED = "connected"

        /** Manual rows use an empty program id so they can never equal a connected card's key. */
        fun key(ref: OwnedCardRef): Triple<String, String, String> = when (ref) {
            is OwnedCardRef.Manual -> Triple(MANUAL, "", ref.id.value)
            is OwnedCardRef.Connected -> Triple(CONNECTED, ref.key.programId, ref.key.cardId)
        }

        private val json = Json { ignoreUnknownKeys = false; encodeDefaults = true }
        private val DECIMAL = Regex("^\\d{1,18}(?:\\.\\d{1,6})?$")

        private fun decimal(text: String): BigDecimal = BigDecimal(text.also { require(it.length <= 32 && DECIMAL.matches(it)) })

        private fun ManualCard.toEntity() = ManualCardEntity(
            id = id.value, label = label, productId = productId,
            customJson = custom?.let { json.encodeToString(CustomJson.serializer(), it.toJson()) },
            revision = revision, createdEpochMs = createdEpochMs, updatedEpochMs = updatedEpochMs,
        )

        /** A row whose stored JSON cannot be read is left out of the list rather than shown with invented values. */
        private fun ManualCardEntity.toDomain(): ManualCard? = runCatching {
            ManualCard(
                id = ManualCardId(id), label = label, productId = productId,
                custom = customJson?.let { json.decodeFromString(CustomJson.serializer(), it).toDomain() },
                revision = revision, createdEpochMs = createdEpochMs, updatedEpochMs = updatedEpochMs,
            )
        }.getOrNull()

        private fun OwnedCardAssumptionEntity.toDomain(): CardAssumptions = runCatching {
            json.decodeFromString(AssumptionsJson.serializer(), assumptionsJson).toDomain(revision, updatedEpochMs)
        }.getOrElse { CardAssumptions.NONE.copy(revision = revision, updatedEpochMs = updatedEpochMs) }

        private fun UserRule.toJson() = RuleJson(category, rate.toPlainString(), note)
        private fun RuleJson.toDomain() = UserRule(category, decimal(rate), note)

        private fun CustomProduct.toJson() = CustomJson(institutionName, country, productName, programName, unit?.name, currency, rules.map { it.toJson() })
        private fun CustomJson.toDomain() = CustomProduct(
            institutionName, country, productName, programName, unit?.let(RewardUnit::valueOf), currency, rules.map { it.toDomain() },
        )

        private fun CardAssumptions.toJson() = AssumptionsJson(
            unitValue?.toPlainString(), overrides.map { it.toJson() },
            capUsage.map { CapJson(it.category, it.spent.toPlainString(), it.periodStart?.toString()) },
        )

        private fun AssumptionsJson.toDomain(revision: Long, updated: Long) = CardAssumptions(
            unitValue = unitValue?.let(::decimal),
            overrides = overrides.map { it.toDomain() },
            capUsage = capUsage.map { CapUsage(it.category, decimal(it.spent), it.periodStart?.let(LocalDate::parse)) },
            revision = revision, updatedEpochMs = updated,
        )
    }

    @Serializable
    private data class RuleJson(val category: String, val rate: String, val note: String? = null)

    @Serializable
    private data class CustomJson(
        val institutionName: String, val country: String?, val productName: String, val programName: String?,
        val unit: String?, val currency: String, val rules: List<RuleJson>,
    )

    @Serializable
    private data class CapJson(val category: String, val spent: String, val periodStart: String?)

    @Serializable
    private data class AssumptionsJson(val unitValue: String?, val overrides: List<RuleJson>, val capUsage: List<CapJson>)
}
