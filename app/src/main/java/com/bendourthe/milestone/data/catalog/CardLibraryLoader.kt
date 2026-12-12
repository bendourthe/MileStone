package com.bendourthe.milestone.data.catalog

import com.bendourthe.milestone.domain.CapPeriod
import com.bendourthe.milestone.domain.CardLibrary
import com.bendourthe.milestone.domain.CardLibraryValidator
import com.bendourthe.milestone.domain.CardProductRecord
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.EarnCap
import com.bendourthe.milestone.domain.EarnRule
import com.bendourthe.milestone.domain.Institution
import com.bendourthe.milestone.domain.LegacyProductLink
import com.bendourthe.milestone.domain.ProductStatus
import com.bendourthe.milestone.domain.PurchaseChannel
import com.bendourthe.milestone.domain.RecordReview
import com.bendourthe.milestone.domain.RewardProgram
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.RuleCoverage
import com.bendourthe.milestone.domain.SourceRef
import com.bendourthe.milestone.domain.SpendCategory
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The outcome of reading one catalog text. */
sealed interface CardLibraryLoad {
    data class Loaded(val library: CardLibrary) : CardLibraryLoad
    data class Rejected(val reasons: List<String>) : CardLibraryLoad
}

/**
 * Reads the bundled card library (`assets/card-products.json`, ADR-0011). Unknown fields are rejected, so a record
 * can never smuggle a host, selector or action into the app; decimals are strings checked against the plan's input
 * bounds before any [BigDecimal] is built. Nothing here touches the network.
 */
object CardLibraryLoader {
    const val ASSET = "card-products.json"
    const val SCHEMA = 1

    /** The largest catalog text accepted; a bigger one is rejected before parsing. */
    const val MAX_CHARS = 8 * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = false; isLenient = false }

    /** Ordinary decimal notation: at most 6 digits after the point, no sign or exponent; 18 significant digits are checked after. */
    private val DECIMAL = Regex("^(\\d{1,18})(?:\\.(\\d{1,6}))?$")

    fun parse(text: String): CardLibraryLoad {
        if (text.length > MAX_CHARS) return CardLibraryLoad.Rejected(listOf("catalog is larger than $MAX_CHARS characters"))
        val dto = try {
            json.decodeFromString(CatalogDto.serializer(), text)
        } catch (e: Exception) {
            // The parser message can quote catalog text; report only its kind.
            return CardLibraryLoad.Rejected(listOf("catalog is not valid: ${e::class.simpleName}"))
        }
        if (dto.schema != SCHEMA) return CardLibraryLoad.Rejected(listOf("catalog schema ${dto.schema} is not supported"))
        val reasons = mutableListOf<String>()
        val library = dto.toDomain(reasons)
        if (library == null || reasons.isNotEmpty()) return CardLibraryLoad.Rejected(reasons.ifEmpty { listOf("catalog is not valid") })
        val issues = CardLibraryValidator.validate(library)
        return if (issues.isEmpty()) CardLibraryLoad.Loaded(library) else CardLibraryLoad.Rejected(issues)
    }

    private fun CatalogDto.toDomain(reasons: MutableList<String>): CardLibrary? {
        val published = date(publishedOn, "publishedOn", reasons) ?: return null
        return CardLibrary(
            revision = revision,
            publishedOn = published,
            institutions = institutions.map { Institution(it.id, it.name, it.country, it.legalIssuer, it.brandOf, it.aliases, it.connectorProgramId) },
            programs = programs.map { RewardProgram(it.id, it.name, it.unit, it.currency, it.institutionId, it.connectorProgramId) },
            categories = categories.map { SpendCategory(it.id, it.name) },
            products = products.map { it.toDomain(reasons) },
        )
    }

    private fun ProductDto.toDomain(reasons: MutableList<String>): CardProductRecord {
        val where = "product $id"
        return CardProductRecord(
            id = id,
            institutionId = institutionId,
            country = country,
            name = name,
            aliases = aliases,
            segment = segment,
            status = status,
            rewardProgramId = rewardProgramId,
            currency = currency,
            annualFee = annualFee?.let { decimal(it, "$where annualFee", reasons) },
            coverage = coverage,
            rules = rules.map { rule ->
                val at = "$where rule ${rule.category}"
                EarnRule(
                    category = rule.category,
                    rate = decimal(rule.rate, "$at rate", reasons) ?: BigDecimal.ZERO,
                    channel = rule.channel,
                    cap = rule.cap?.let { cap ->
                        EarnCap(
                            amount = decimal(cap.amount, "$at cap amount", reasons) ?: BigDecimal.ZERO,
                            period = cap.period,
                            rateAfter = decimal(cap.rateAfter, "$at cap rateAfter", reasons) ?: BigDecimal.ZERO,
                        )
                    },
                    activationRequired = rule.activationRequired,
                    exclusions = rule.exclusions,
                    effectiveFrom = rule.effectiveFrom?.let { date(it, "$at effectiveFrom", reasons) },
                    effectiveTo = rule.effectiveTo?.let { date(it, "$at effectiveTo", reasons) },
                )
            },
            sources = sources.mapNotNull { s -> date(s.retrievedOn, "$where source date", reasons)?.let { SourceRef(s.url, it) } },
            review = review?.let { r -> date(r.verifiedOn, "$where review date", reasons)?.let { RecordReview(it, r.reviewer) } },
            legacy = legacy?.let { LegacyProductLink(it.programId, it.name) },
        )
    }

    /** A bounded decimal, or null with a reason; the length check runs before the pattern and the parse. */
    internal fun decimal(text: String, what: String, reasons: MutableList<String>): BigDecimal? {
        val match = text.takeIf { it.length <= 32 }?.let(DECIMAL::matchEntire)
        val value = match?.let { BigDecimal(text) }?.takeIf { it.stripTrailingZeros().precision() <= 18 }
        if (value == null) {
            reasons += "$what is not an ordinary decimal"
            return null
        }
        return value
    }

    private fun date(text: String, what: String, reasons: MutableList<String>): LocalDate? =
        text.takeIf { it.length == 10 }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: null.also { reasons += "$what is not a yyyy-mm-dd date" }

    @Serializable
    private data class CatalogDto(
        val schema: Int,
        val revision: Int,
        val publishedOn: String,
        val institutions: List<InstitutionDto>,
        val programs: List<ProgramDto>,
        val categories: List<CategoryDto>,
        val products: List<ProductDto>,
    )

    @Serializable
    private data class InstitutionDto(
        val id: String,
        val name: String,
        val country: String,
        val legalIssuer: String? = null,
        val brandOf: String? = null,
        val aliases: List<String> = emptyList(),
        val connectorProgramId: String? = null,
    )

    @Serializable
    private data class ProgramDto(
        val id: String,
        val name: String,
        val unit: RewardUnit,
        val currency: String? = null,
        val institutionId: String? = null,
        val connectorProgramId: String? = null,
    )

    @Serializable
    private data class CategoryDto(val id: String, val name: String)

    @Serializable
    private data class ProductDto(
        val id: String,
        val institutionId: String,
        val country: String,
        val name: String,
        val aliases: List<String> = emptyList(),
        val segment: CardSegment,
        val status: ProductStatus,
        val rewardProgramId: String? = null,
        val currency: String,
        val annualFee: String? = null,
        val coverage: RuleCoverage,
        val rules: List<RuleDto> = emptyList(),
        val sources: List<SourceDto> = emptyList(),
        val review: ReviewDto? = null,
        val legacy: LegacyDto? = null,
    )

    @Serializable
    private data class RuleDto(
        val category: String,
        val rate: String,
        val channel: PurchaseChannel = PurchaseChannel.ANY,
        val cap: CapDto? = null,
        val activationRequired: Boolean? = null,
        val exclusions: List<String> = emptyList(),
        val effectiveFrom: String? = null,
        val effectiveTo: String? = null,
    )

    @Serializable
    private data class CapDto(val amount: String, val period: CapPeriod, @SerialName("rateAfter") val rateAfter: String)

    @Serializable
    private data class SourceDto(val url: String, val retrievedOn: String)

    @Serializable
    private data class ReviewDto(val verifiedOn: String, val reviewer: String)

    @Serializable
    private data class LegacyDto(val programId: String, val name: String)
}

/**
 * Holds the one library the app reads. A new catalog replaces it whole or not at all: a rejected or older catalog
 * leaves the previous valid one in place, so readers never see a half-applied revision.
 */
class CardLibraryStore(initial: CardLibrary = CardLibrary.EMPTY) {
    @Volatile
    var current: CardLibrary = initial
        private set

    /** Applies [text] when it is valid and newer than the current revision; returns what happened. */
    @Synchronized
    fun offer(text: String): CardLibraryLoad = when (val load = CardLibraryLoader.parse(text)) {
        is CardLibraryLoad.Rejected -> load
        is CardLibraryLoad.Loaded ->
            if (load.library.revision <= current.revision && current !== CardLibrary.EMPTY) {
                CardLibraryLoad.Rejected(listOf("revision ${load.library.revision} is not newer than ${current.revision}"))
            } else {
                current = load.library
                load
            }
    }

    companion object {
        /**
         * A store holding the catalog bundled with the app. An unreadable or rejected bundle leaves the store empty,
         * which readers treat as no library coverage rather than a crash.
         */
        fun bundled(read: () -> String): CardLibraryStore = CardLibraryStore().also { store ->
            runCatching(read).onSuccess { store.offer(it) }
        }
    }
}
