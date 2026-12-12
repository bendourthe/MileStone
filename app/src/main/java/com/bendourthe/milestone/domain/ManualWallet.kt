package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * The manual wallet (ADR-0011): cards a person tracks by hand, offline, without a sign-in.
 *
 * A manual card is never a connection, never a dashboard program and never a balance. It lives in its own tables, so
 * issuer inventory pruning, sign-out and program removal cannot reach it, and it is never merged into a connected card
 * automatically by name, ending or product.
 */

/** A manual card's local identity: a random UUID, distinct in type and storage from a connected [CardKey]. */
@JvmInline
value class ManualCardId(val value: String) {
    init {
        require(runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)) { "manual card id must be a lowercase UUID" }
    }

    companion object {
        fun random(): ManualCardId = ManualCardId(UUID.randomUUID().toString())
    }
}

/** An owned card: either a connected card read from its issuer or a manual card. The tag keeps the two apart. */
sealed interface OwnedCardRef {
    data class Connected(val key: CardKey) : OwnedCardRef
    data class Manual(val id: ManualCardId) : OwnedCardRef
}

/**
 * A product the person describes themselves because the library lacks it. Every field is labeled user supplied;
 * fields left null are unknown, never zero.
 */
data class CustomProduct(
    val institutionName: String,
    val country: String?,
    val productName: String,
    val programName: String?,
    val unit: RewardUnit?,
    val currency: String,
    val rules: List<UserRule>,
)

/**
 * A manually tracked card. [productId] names a library product, or is null when [custom] describes it. A product id the
 * current library no longer holds keeps the card with an unsupported label; it is never deleted for that reason.
 */
data class ManualCard(
    val id: ManualCardId,
    val label: String,
    val productId: String?,
    val custom: CustomProduct?,
    val revision: Long,
    val createdEpochMs: Long,
    val updatedEpochMs: Long,
)

/** A rate the person entered for one category, replacing the library's rate for that card only. */
data class UserRule(val category: String, val rate: BigDecimal, val note: String? = null)

/** How much was already spent toward a category cap in the current period, as the person entered it. */
data class CapUsage(val category: String, val spent: BigDecimal, val periodStart: LocalDate?)

/**
 * The person's own assumptions for one owned card, stored apart from library facts. [unitValue] is what one reward
 * unit is worth in the card's currency (0.015 for 1.5 cents per point); null means not entered, which leaves a
 * comparison incomplete, and zero means worth nothing.
 */
data class CardAssumptions(
    val unitValue: BigDecimal?,
    val overrides: List<UserRule>,
    val capUsage: List<CapUsage>,
    val revision: Long,
    val updatedEpochMs: Long,
) {
    companion object {
        val NONE = CardAssumptions(null, emptyList(), emptyList(), 0, 0)
    }
}

/** The result of a manual wallet write; nothing is partially written in any outcome. */
sealed interface WalletWrite {
    data class Saved(val revision: Long) : WalletWrite

    /** The stored revision moved on since the caller read it; the newer value was kept. */
    data class Conflict(val storedRevision: Long) : WalletWrite

    data object Missing : WalletWrite

    data class Invalid(val reasons: List<String>) : WalletWrite

    /** The database could not complete the write; retrying is safe because nothing changed. */
    data object Failed : WalletWrite
}

/** Field bounds shared by the repository and the screens (plan input bounds). */
object ManualWalletLimits {
    const val MAX_LABEL = 256
    const val MAX_NOTE = 4_096
    const val MAX_RULES = 64
    private val MAX_RATE = BigDecimal(1_000)
    private val MAX_AMOUNT = BigDecimal("1000000000")
    private val COUNTRY = Regex("^[A-Z]{2}$")
    private val CURRENCY = Regex("^[A-Z]{3}$")

    fun check(card: ManualCard): List<String> = buildList {
        label("label", card.label)
        if ((card.productId == null) == (card.custom == null)) add("a manual card needs exactly one of a library product or a custom product")
        card.custom?.let { custom ->
            label("institution", custom.institutionName)
            label("product", custom.productName)
            custom.programName?.let { label("program", it) }
            if (custom.country != null && !COUNTRY.matches(custom.country)) add("country must be ISO 3166 alpha-2")
            if (!CURRENCY.matches(custom.currency)) add("currency must be ISO 4217")
            rules(custom.rules)
        }
    }

    fun check(assumptions: CardAssumptions): List<String> = buildList {
        assumptions.unitValue?.let { if (it.signum() < 0 || it > MAX_RATE || !bounded(it)) add("unit value must be from 0 to 1000") }
        rules(assumptions.overrides)
        if (assumptions.capUsage.size > MAX_RULES) add("too many cap usage entries")
        assumptions.capUsage.forEach { if (it.spent.signum() < 0 || it.spent > MAX_AMOUNT || !bounded(it.spent)) add("cap usage for ${it.category} is out of range") }
        if (assumptions.capUsage.map { it.category }.toSet().size != assumptions.capUsage.size) add("cap usage repeats a category")
    }

    private fun MutableList<String>.rules(rules: List<UserRule>) {
        if (rules.size > MAX_RULES) add("too many rules")
        rules.forEach { rule ->
            if (rule.rate.signum() < 0 || rule.rate > MAX_RATE || !bounded(rule.rate)) add("rate for ${rule.category} must be from 0 to 1000")
            if (rule.note != null && rule.note.length > MAX_NOTE) add("note for ${rule.category} is too long")
            if (rule.category.isBlank() || rule.category.length > MAX_LABEL) add("rule category is not valid")
        }
        if (rules.map { it.category }.toSet().size != rules.size) add("rules repeat a category")
    }

    /** At most 6 fractional digits and 18 significant digits, the plan's numeric input bound. */
    fun bounded(value: BigDecimal): Boolean = value.stripTrailingZeros().let { it.scale() <= 6 && it.precision() <= 18 }

    private fun MutableList<String>.label(what: String, value: String) {
        if (value.isBlank() || value.length > MAX_LABEL) add("$what must be 1 to $MAX_LABEL characters")
    }
}

/** Local storage for manual cards and per-card assumptions; nothing here reaches an issuer. */
interface ManualWalletRepository {
    fun observeCards(): Flow<List<ManualCard>>

    suspend fun card(id: ManualCardId): ManualCard?

    /** Adds a card with a new id; never merges with an existing manual or connected card. */
    suspend fun create(label: String, productId: String?, custom: CustomProduct?, nowEpochMs: Long): Pair<ManualCardId?, WalletWrite>

    /** Replaces label, product or custom details when [expectedRevision] is still the stored one. */
    suspend fun update(card: ManualCard, expectedRevision: Long, nowEpochMs: Long): WalletWrite

    /** Removes one manual card and its assumptions; the screen asks the person to confirm first. */
    suspend fun remove(id: ManualCardId, expectedRevision: Long): WalletWrite

    fun observeAssumptions(ref: OwnedCardRef): Flow<CardAssumptions>

    /** Saves the person's assumptions for any owned card; a connected card's identity and issuer data stay untouched. */
    suspend fun saveAssumptions(ref: OwnedCardRef, assumptions: CardAssumptions, expectedRevision: Long, nowEpochMs: Long): WalletWrite
}
