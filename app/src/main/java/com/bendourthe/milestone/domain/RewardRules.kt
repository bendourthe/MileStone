package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The card library (ADR-0011): public institutions, reward programs, card products and their earning rules.
 *
 * The library is reference data only. A record never names a host, a selector or an action, never adds a program to
 * the dashboard and never implies an account, a balance or a personalized offer. Owned cards live elsewhere: a
 * connected card keeps its [CardKey], and a manual card has its own identity. [CardProducts] stays the frozen legacy
 * recognizer for connected cards; a product reaches it only through [LegacyProductLink].
 */
data class CardLibrary(
    val revision: Int,
    val publishedOn: LocalDate,
    val institutions: List<Institution>,
    val programs: List<RewardProgram>,
    val categories: List<SpendCategory>,
    val products: List<CardProductRecord>,
) {
    private val institutionsById = institutions.associateBy { it.id }
    private val programsById = programs.associateBy { it.id }
    private val categoriesById = categories.associateBy { it.id }
    private val productsById = products.associateBy { it.id }

    fun institution(id: String): Institution? = institutionsById[id]
    fun program(id: String): RewardProgram? = programsById[id]
    fun category(id: String): SpendCategory? = categoriesById[id]
    fun product(id: String): CardProductRecord? = productsById[id]

    /**
     * Products whose name, aliases, institution or reward program contain every word of [query], optionally limited to
     * one [country]; current products first, then by institution and name. Matching ignores case, accents and marks.
     */
    fun search(query: String, country: String? = null): List<CardProductRecord> {
        val words = searchWords(query)
        return products.asSequence()
            .filter { country == null || it.country == country }
            .filter { product ->
                val institution = institution(product.institutionId)
                val haystack = searchWords(buildList {
                    add(product.name); addAll(product.aliases); add(product.country)
                    institution?.let { add(it.name); addAll(it.aliases); it.legalIssuer?.let(::add) }
                    product.rewardProgramId?.let(::program)?.let { add(it.name) }
                }.joinToString(" ")).toSet()
                words.all { word -> haystack.any { it.startsWith(word) } }
            }
            .sortedWith(compareBy<CardProductRecord> { it.status != ProductStatus.CURRENT }
                .thenBy { institution(it.institutionId)?.name ?: it.institutionId }.thenBy { it.name.lowercase() })
            .toList()
    }

    /** The library product mapped to a legacy [CardProducts.Product], or null when none is mapped. */
    fun productForLegacy(legacy: CardProducts.Product): CardProductRecord? =
        products.firstOrNull { it.legacy?.programId == legacy.programId && it.legacy.name == legacy.name }

    companion object {
        val EMPTY = CardLibrary(0, LocalDate.of(1970, 1, 1), emptyList(), emptyList(), emptyList(), emptyList())

        private val MARKS = Regex("\\p{Mn}+")
        private val WORD = Regex("[a-z0-9]+")

        /** Lowercase words without accents ("Visa Infinite+" becomes visa, infinite). */
        internal fun searchWords(text: String): List<String> {
            val plain = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(MARKS, "")
            return WORD.findAll(plain).map { it.value }.toList()
        }
    }
}

/**
 * A bank or other card provider in one region. [brandOf] names the institution whose brand this one trades under
 * when the legal issuer differs (a co-brand or a regional subsidiary); it never implies shared sign-in.
 * [connectorProgramId] names the existing dashboard program whose adapters decide the automatic capabilities; null
 * means no connector exists, which is normal for a newly added provider.
 */
data class Institution(
    val id: String,
    val name: String,
    val country: String,
    val legalIssuer: String?,
    val brandOf: String?,
    val aliases: List<String>,
    val connectorProgramId: String?,
)

/** How a reward program counts what a card earns. */
enum class RewardUnit { POINTS, MILES, CASH }

/**
 * A currency a card earns: a bank's points, an airline's miles, a hotel's points, or cash back. A program can exist
 * without a co-brand card, and many products can earn one program's units. [currency] is the ISO 4217 code of cash
 * back; points and miles have none.
 */
data class RewardProgram(
    val id: String,
    val name: String,
    val unit: RewardUnit,
    val currency: String?,
    val institutionId: String?,
    val connectorProgramId: String?,
)

/** A purchase category the rules can name. [BASE] is the rate on everything no other rule covers. */
data class SpendCategory(val id: String, val name: String) {
    companion object {
        const val BASE = "base"
    }
}

/** Whether a product is advertised today or only kept so cards people still hold are recognized. */
enum class ProductStatus { CURRENT, LEGACY }

/**
 * How far a product's earning rules were reviewed. UNKNOWN means the record exists (for recognition or artwork)
 * but has no reviewed earning rules, so it never produces a value; PARTIAL means some categories are reviewed and
 * the rest are unknown, not zero.
 */
enum class RuleCoverage { REVIEWED, PARTIAL, UNKNOWN }

/** The existing [CardProducts] entry this library product continues; matching stays with [CardProducts.match]. */
data class LegacyProductLink(val programId: String, val name: String)

/** A dated public source for a record. */
data class SourceRef(val url: String, val retrievedOn: LocalDate)

/** Who last checked a record against its sources, and when. */
data class RecordReview(val verifiedOn: LocalDate, val reviewer: String)

data class CardProductRecord(
    val id: String,
    val institutionId: String,
    val country: String,
    val name: String,
    val aliases: List<String>,
    val segment: CardSegment,
    val status: ProductStatus,
    val rewardProgramId: String?,
    val currency: String,
    val annualFee: BigDecimal?,
    val coverage: RuleCoverage,
    val rules: List<EarnRule>,
    val sources: List<SourceRef>,
    val review: RecordReview?,
    val legacy: LegacyProductLink?,
)

/** How long a cap's spending window lasts. */
enum class CapPeriod { MONTH, QUARTER, CALENDAR_YEAR, CARDMEMBER_YEAR }

/** Where a purchase has to happen for a rule to apply. */
enum class PurchaseChannel { ANY, ONLINE, IN_PERSON, ISSUER_TRAVEL_PORTAL }

/** Spending in a category up to [amount] (in the product's currency) per [period]; beyond it [rateAfter] applies. */
data class EarnCap(val amount: BigDecimal, val period: CapPeriod, val rateAfter: BigDecimal)

/**
 * One earning rule. [rate] is the TOTAL units earned per one major currency unit spent (3 means 3 points per
 * dollar including the base point), never a bonus on top of the base, so rules never double count.
 * [activationRequired] null means the source does not say.
 */
data class EarnRule(
    val category: String,
    val rate: BigDecimal,
    val channel: PurchaseChannel,
    val cap: EarnCap?,
    val activationRequired: Boolean?,
    val exclusions: List<String>,
    val effectiveFrom: LocalDate?,
    val effectiveTo: LocalDate?,
)

/** What the library can say about one provider for one capability. */
enum class CapabilityState { AVAILABLE, NOT_AVAILABLE, UNKNOWN }

/**
 * The four independent things MileStone can do for a provider. Catalog comes from the library; balance, benefits
 * and offers come only from an existing connector's adapters, never from library data.
 */
data class ProviderCapabilities(
    val catalog: CapabilityState,
    val balance: CapabilityState,
    val benefits: CapabilityState,
    val offers: CapabilityState,
)

/** Whether a product's rules can be used without a staleness note today. */
enum class RuleFreshness { CURRENT, STALE, UNREVIEWED, NOT_YET_EFFECTIVE, EXPIRED }

object RewardRules {
    /** The longest a reviewed rule stays usable without a staleness note (plan freshness contract). */
    const val MAX_REVIEW_AGE_DAYS = 30L

    /**
     * A rule's freshness on [today]: outside its effective dates it is EXPIRED or NOT_YET_EFFECTIVE; otherwise its
     * product's review decides. A review dated after [today] is not trusted. The limit is inclusive: day 30 is still
     * current and day 31 is stale.
     */
    fun freshness(product: CardProductRecord, rule: EarnRule, today: LocalDate): RuleFreshness {
        if (rule.effectiveFrom != null && today.isBefore(rule.effectiveFrom)) return RuleFreshness.NOT_YET_EFFECTIVE
        if (rule.effectiveTo != null && today.isAfter(rule.effectiveTo)) return RuleFreshness.EXPIRED
        val review = product.review ?: return RuleFreshness.UNREVIEWED
        if (product.coverage == RuleCoverage.UNKNOWN) return RuleFreshness.UNREVIEWED
        val age = ChronoUnit.DAYS.between(review.verifiedOn, today)
        return when {
            age < 0 -> RuleFreshness.UNREVIEWED
            age > MAX_REVIEW_AGE_DAYS -> RuleFreshness.STALE
            else -> RuleFreshness.CURRENT
        }
    }

    /** The catalog capability of an institution: available once the library holds at least one of its products. */
    fun catalogCapability(library: CardLibrary, institutionId: String): CapabilityState =
        if (library.products.any { it.institutionId == institutionId }) CapabilityState.AVAILABLE else CapabilityState.NOT_AVAILABLE

    /**
     * An institution's capabilities, with the automatic ones read from its connector program's adapters. Without a
     * connector those are NOT_AVAILABLE; a connector whose program is missing reports UNKNOWN rather than guessing.
     * [offerProgramIds] are the programs with an offers reader wired in the app container.
     */
    fun capabilities(
        library: CardLibrary,
        institution: Institution,
        catalog: CatalogRepository,
        offerProgramIds: Set<String>,
    ): ProviderCapabilities {
        val catalogState = catalogCapability(library, institution.id)
        val connectorId = institution.connectorProgramId
            ?: return ProviderCapabilities(catalogState, CapabilityState.NOT_AVAILABLE, CapabilityState.NOT_AVAILABLE, CapabilityState.NOT_AVAILABLE)
        val program = catalog.program(connectorId)
            ?: return ProviderCapabilities(catalogState, CapabilityState.UNKNOWN, CapabilityState.UNKNOWN, CapabilityState.UNKNOWN)
        fun state(available: Boolean) = if (available) CapabilityState.AVAILABLE else CapabilityState.NOT_AVAILABLE
        return ProviderCapabilities(
            catalog = catalogState,
            balance = state(program.syncCapability is SyncCapability.Automatic),
            benefits = state(program.benefits != null),
            offers = state(connectorId in offerProgramIds),
        )
    }
}
