package com.bendourthe.milestone.ui.purchase

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.Card
import com.bendourthe.milestone.domain.CardAssumptions
import com.bendourthe.milestone.domain.CardCandidate
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardLibrary
import com.bendourthe.milestone.domain.CardProducts
import com.bendourthe.milestone.domain.CardRepository
import com.bendourthe.milestone.domain.ManualCard
import com.bendourthe.milestone.domain.ManualWalletLimits
import com.bendourthe.milestone.domain.ManualWalletRepository
import com.bendourthe.milestone.domain.MerchantOffer
import com.bendourthe.milestone.domain.OfferSnapshot
import com.bendourthe.milestone.domain.OffersRepository
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.PurchaseChannel
import com.bendourthe.milestone.domain.PurchaseComparison
import com.bendourthe.milestone.domain.PurchaseOfferProjection
import com.bendourthe.milestone.domain.PurchaseQuery
import com.bendourthe.milestone.domain.PurchaseRecommendation
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.SpendCategory
import com.bendourthe.milestone.domain.WalletWrite
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the person typed; kept as text so an invalid edit never replaces the last valid comparison silently. */
data class PurchaseInput(
    val merchant: String = "",
    val category: String? = null,
    val amount: String = "",
    val currency: String = "USD",
    val channel: PurchaseChannel? = null,
    val excluded: Set<OwnedCardRef> = emptySet(),
)

enum class PurchaseField { MERCHANT, AMOUNT }

/** The exact route of one stored offer, for opening its canonical details page. */
data class OfferRoute(val programId: String, val cardId: String, val offerId: String, val sourceVersion: String?)

/**
 * One owned card the person can include or exclude. [earnsUnits] is true for points or miles cards, whose value per unit
 * the person sets; [unitValue] is the saved value, null when not entered.
 */
data class OwnedCardRow(
    val ref: OwnedCardRef,
    val label: String,
    val detail: String,
    val included: Boolean,
    val earnsUnits: Boolean = false,
    val unitValue: BigDecimal? = null,
)

data class PurchaseUiState(
    val input: PurchaseInput = PurchaseInput(),
    val errors: Map<PurchaseField, String> = emptyMap(),
    val categories: List<SpendCategory> = emptyList(),
    val currencies: List<String> = listOf("USD", "CAD"),
    val cards: List<OwnedCardRow> = emptyList(),
    /** Null until a valid amount is entered; never a result for a different, obsolete input. */
    val comparison: PurchaseComparison? = null,
    val offerRoutes: Map<Pair<OwnedCardRef, String>, OfferRoute> = emptyMap(),
    val loading: Boolean = true,
)

/**
 * The Purchase screen's state (ADR-0011, plan Phase 6). Reads stored cards, the person's assumptions, stored offers and
 * the bundled library; never refreshes, navigates to a bank, adds an offer or applies for a card. Each input change gets
 * a new revision and only the comparison for the current revision is published.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PurchaseViewModel(
    private val library: () -> CardLibrary,
    private val accounts: AccountRepository,
    private val cards: CardRepository,
    private val wallet: ManualWalletRepository,
    private val offers: OffersRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    worker: CoroutineDispatcher = Dispatchers.Default,
    /** Keeps typed inputs across process death; card selection starts fresh. */
    private val saved: SavedStateHandle? = null,
) : ViewModel() {
    private val input = MutableStateFlow(
        PurchaseInput(
            merchant = saved?.get<String>(KEY_MERCHANT).orEmpty(),
            category = saved?.get<String>(KEY_CATEGORY),
            amount = saved?.get<String>(KEY_AMOUNT).orEmpty(),
            currency = saved?.get<String>(KEY_CURRENCY) ?: "USD",
            channel = saved?.get<String>(KEY_CHANNEL)?.let { runCatching { PurchaseChannel.valueOf(it) }.getOrNull() },
        ),
    )
    private var revision = 0L

    private val connectedCards: Flow<List<Card>> = accounts.observeAccounts().flatMapLatest { accountList ->
        val programs = accountList.map { it.programId }.distinct().sorted()
        if (programs.isEmpty()) flowOf(emptyList()) else combine(programs.map { cards.observeCards(it) }) { lists -> lists.flatMap { it.toList() } }
    }

    private data class Owned(
        val ref: OwnedCardRef,
        val label: String,
        val detail: String,
        val earnsUnits: Boolean,
        val build: (CardAssumptions) -> CardCandidate,
    )

    private val owned: Flow<List<Owned>> = combine(connectedCards, wallet.observeCards()) { connected, manual ->
        val lib = library()
        connected.map { owned(lib, it) } + manual.map { owned(lib, it) }
    }

    private val ownedWithAssumptions: Flow<List<Pair<Owned, CardAssumptions>>> = owned.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { o -> wallet.observeAssumptions(o.ref).map { o to it } }) { it.toList() }
    }

    private val snapshots: Flow<Map<CardKey, OfferSnapshot>> = connectedCards.flatMapLatest { list ->
        val keys = list.map { CardKey(it.programId, it.cardId) }.toSet()
        if (keys.isEmpty()) flowOf(emptyMap()) else offers.observeOffers(keys)
    }

    val state: StateFlow<PurchaseUiState> = combine(input, ownedWithAssumptions, snapshots) { typed, ownedList, snaps ->
        compute(typed, ownedList, snaps)
    }.flowOn(worker).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PurchaseUiState())

    private fun compute(typed: PurchaseInput, ownedList: List<Pair<Owned, CardAssumptions>>, snaps: Map<CardKey, OfferSnapshot>): PurchaseUiState {
        val lib = library()
        val errors = validate(typed)
        val rows = ownedList.map { (o, a) -> OwnedCardRow(o.ref, o.label, o.detail, o.ref !in typed.excluded, o.earnsUnits, a.unitValue) }
        val currencies = (listOf("USD", "CAD") + lib.products.map { it.currency }).distinct()
        val base = PurchaseUiState(typed, errors, lib.categories, currencies, rows, loading = false)
        val amount = parseAmount(typed.amount) ?: return base
        if (errors.isNotEmpty()) return base
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val routes = mutableMapOf<Pair<OwnedCardRef, String>, OfferRoute>()
        val merchant = typed.merchant.trim().ifEmpty { null }
        val candidates = ownedList.filter { (o, _) -> o.ref !in typed.excluded }.map { (o, assumptions) ->
            val candidate = o.build(assumptions)
            val key = (o.ref as? OwnedCardRef.Connected)?.key
            val snapshot = key?.let { snaps[it] }
            if (snapshot == null) candidate else {
                val projected = PurchaseOfferProjection.project(snapshot, merchant, amount, today.toEpochDay())
                // Routes only for the offers that matched this merchant, not for every stored offer on the card.
                if (projected.isNotEmpty()) {
                    val ids = projected.mapTo(HashSet()) { it.offerId }
                    snapshot.offers.forEach { offer: MerchantOffer ->
                        if (offer.id in ids) routes[o.ref to offer.id] = OfferRoute(offer.card.programId, offer.card.cardId, offer.id, offer.sourceVersion)
                    }
                }
                candidate.copy(offers = projected)
            }
        }
        val query = PurchaseQuery(amount, typed.currency, typed.category, typed.channel, today, now, revision)
        val comparison = runCatching { PurchaseRecommendation.compare(query, candidates) }.getOrNull()
        return base.copy(comparison = comparison, offerRoutes = routes)
    }

    private fun owned(lib: CardLibrary, card: Card): Owned {
        val key = CardKey(card.programId, card.cardId)
        // A connected card reaches its template only through the frozen legacy recognizer (ADR-0011).
        val product = CardProducts.match(card.programId, card.name)?.let(lib::productForLegacy)
        val program = product?.rewardProgramId?.let(lib::program)
        val ending = key.displayDigits?.let { " ending $it" } ?: ""
        val label = (product?.name ?: card.name) + ending
        val detail = product?.let { lib.institution(it.institutionId)?.name } ?: "Card rules not in the library"
        val ref = OwnedCardRef.Connected(key)
        return Owned(ref, label, detail, program?.unit.let { it == RewardUnit.POINTS || it == RewardUnit.MILES }) { a ->
            CardCandidate(ref, label, product, program, null, a)
        }
    }

    private fun owned(lib: CardLibrary, card: ManualCard): Owned {
        val product = card.productId?.let(lib::product)
        val program = product?.rewardProgramId?.let(lib::program)
        val detail = when {
            card.custom != null -> "${card.custom.institutionName} (your own rates)"
            product == null -> "Product no longer in the library"
            else -> lib.institution(product.institutionId)?.name ?: product.institutionId
        }
        val ref = OwnedCardRef.Manual(card.id)
        val unit = program?.unit ?: card.custom?.unit
        return Owned(ref, card.label, detail, unit == RewardUnit.POINTS || unit == RewardUnit.MILES) { a ->
            CardCandidate(ref, card.label, product, program, card.custom, a)
        }
    }

    private fun update(change: (PurchaseInput) -> PurchaseInput) {
        revision += 1
        val next = change(input.value)
        input.value = next
        saved?.let {
            it[KEY_MERCHANT] = next.merchant
            it[KEY_AMOUNT] = next.amount
            it[KEY_CATEGORY] = next.category
            it[KEY_CURRENCY] = next.currency
            it[KEY_CHANNEL] = next.channel?.name
        }
    }

    fun setMerchant(text: String) = update { it.copy(merchant = text.take(MAX_TYPED)) }
    fun setAmount(text: String) = update { it.copy(amount = text.take(MAX_TYPED)) }
    fun setCategory(id: String?) = update { it.copy(category = id) }
    fun setCurrency(code: String) = update { it.copy(currency = code) }
    fun setChannel(channel: PurchaseChannel?) = update { it.copy(channel = channel) }
    fun setIncluded(ref: OwnedCardRef, included: Boolean) = update { it.copy(excluded = if (included) it.excluded - ref else it.excluded + ref) }

    /** Saves what one reward unit is worth for this card; returns a message for an invalid or conflicting value. */
    fun setUnitValue(ref: OwnedCardRef, text: String, onResult: (String?) -> Unit) {
        val value = parseDecimal(text)
        if (value == null || value > BigDecimal(1_000)) {
            onResult("Enter a value from 0 to 1000, for example 0.015")
            return
        }
        viewModelScope.launch {
            val current = wallet.observeAssumptions(ref).first()
            val result = wallet.saveAssumptions(ref, current.copy(unitValue = value), current.revision, clock())
            onResult(when (result) {
                is WalletWrite.Saved -> null
                is WalletWrite.Conflict -> "This value changed elsewhere; try again"
                is WalletWrite.Invalid -> result.reasons.first()
                WalletWrite.Missing -> "This card was removed"
                WalletWrite.Failed -> "Could not save; try again"
            })
        }
    }

    companion object {
        /** Longer typed text is cut before any parsing (plan input bounds). */
        const val MAX_TYPED = 256
        private const val KEY_MERCHANT = "purchase.merchant"
        private const val KEY_AMOUNT = "purchase.amount"
        private const val KEY_CATEGORY = "purchase.category"
        private const val KEY_CURRENCY = "purchase.currency"
        private const val KEY_CHANNEL = "purchase.channel"
        private val DECIMAL = Regex("^\\d{1,18}(?:\\.\\d{1,6})?$")
        private val MAX_AMOUNT = BigDecimal("1000000000")

        /** Commas only as thousands grouping ("1,250.50"); "12,50" or "0,015" is refused, never read as 1250 or 15. */
        private val GROUPED = Regex("^[1-9]\\d{0,2}(?:,\\d{3})+(?:\\.\\d{1,6})?$")

        /**
         * An ordinary decimal of at most 32 characters (checked first), at most 18 significant digits and 6 fractional
         * digits, with no sign or exponent.
         */
        fun parseDecimal(text: String): BigDecimal? {
            val typed = text.trim()
            if (typed.length > 32) return null
            val plain = if (',' in typed) typed.takeIf(GROUPED::matches)?.replace(",", "") ?: return null else typed
            if (!DECIMAL.matches(plain)) return null
            return BigDecimal(plain).takeIf { it.stripTrailingZeros().precision() <= 18 }
        }

        fun parseAmount(text: String): BigDecimal? =
            parseDecimal(text)?.takeIf { it.signum() > 0 && it <= MAX_AMOUNT && ManualWalletLimits.bounded(it) }

        fun validate(input: PurchaseInput): Map<PurchaseField, String> = buildMap {
            if (input.amount.isNotBlank() && parseAmount(input.amount) == null) put(PurchaseField.AMOUNT, "Enter an amount above 0, up to 1,000,000,000, with at most 6 decimals")
            if (input.merchant.length > ManualWalletLimits.MAX_LABEL) put(PurchaseField.MERCHANT, "Use at most 256 characters")
        }
    }
}
