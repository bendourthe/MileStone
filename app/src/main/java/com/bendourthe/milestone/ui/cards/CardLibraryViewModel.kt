package com.bendourthe.milestone.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.CardLibrary
import com.bendourthe.milestone.domain.CardProductRecord
import com.bendourthe.milestone.domain.CustomProduct
import com.bendourthe.milestone.domain.ManualCard
import com.bendourthe.milestone.domain.ManualWalletRepository
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.RuleCoverage
import com.bendourthe.milestone.domain.SpendCategory
import com.bendourthe.milestone.domain.UserRule
import com.bendourthe.milestone.domain.WalletWrite
import com.bendourthe.milestone.ui.purchase.PurchaseViewModel
import java.math.BigDecimal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One library product as the picker shows it. */
data class LibraryRow(val productId: String, val name: String, val institution: String, val country: String, val coverage: String)

/** One manual card with what the library says about its product. */
data class ManualRow(val card: ManualCard, val detail: String)

data class CardLibraryUiState(
    val query: String = "",
    val country: String? = null,
    val countries: List<String> = emptyList(),
    val results: List<LibraryRow> = emptyList(),
    /** Every match, so a shortened list says how many it leaves out instead of hiding them. */
    val matchCount: Int = 0,
    val manual: List<ManualRow> = emptyList(),
    val message: String? = null,
)

/** The fields of a card the person describes themselves; rates are typed as shown on screen. */
data class CustomCardForm(
    val label: String = "",
    val institution: String = "",
    val country: String = "",
    val product: String = "",
    val program: String = "",
    val unit: RewardUnit = RewardUnit.POINTS,
    val currency: String = "USD",
    /** Points or miles per dollar, or percent for cash back. */
    val baseRate: String = "",
    val category: String? = null,
    val categoryRate: String = "",
)

/**
 * The card library and manual wallet screen (plan v0.8.0 T017). Library browsing never adds a program, permits a host
 * or creates a sign-in; adding a card here creates only a manual card on this phone.
 */
class CardLibraryViewModel(
    private val library: () -> CardLibrary,
    private val wallet: ManualWalletRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val country = MutableStateFlow<String?>(null)
    private val message = MutableStateFlow<String?>(null)

    val categories: List<SpendCategory> get() = library().categories

    val state: StateFlow<CardLibraryUiState> = combine(query, country, wallet.observeCards(), message) { q, c, manual, note ->
        val lib = library()
        val matches = if (q.isBlank()) lib.products.filter { c == null || it.country == c }.sortedBy { it.name.lowercase() } else lib.search(q, c)
        CardLibraryUiState(
            query = q, country = c, countries = lib.institutions.map { it.country }.distinct().sorted(),
            results = matches.take(MAX_ROWS).map { row(lib, it) }, matchCount = matches.size,
            manual = manual.map { ManualRow(it, detail(lib, it)) }, message = note,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardLibraryUiState())

    fun setQuery(text: String) { query.value = text.take(PurchaseViewModel.MAX_TYPED) }
    fun setCountry(code: String?) { country.value = code }
    fun dismissMessage() { message.value = null }

    fun addFromLibrary(productId: String, label: String) = write("Card added") {
        wallet.create(label.trim(), productId, null, clock()).second
    }

    fun addCustom(form: CustomCardForm) {
        val custom = toCustom(form)
        if (custom == null) {
            message.value = "Enter the rates as plain numbers, for example 2 or 1.5"
            return
        }
        write("Card added") { wallet.create(form.label.trim().ifEmpty { form.product.trim() }, null, custom, clock()).second }
    }

    /** The first problem with a custom card form, or null when it can be saved; the dialog stays open until then. */
    fun checkCustom(form: CustomCardForm): String? {
        val custom = toCustom(form) ?: return "Enter each rate as a plain number, for example 2 or 1.5"
        val draft = ManualCard(com.bendourthe.milestone.domain.ManualCardId.random(), form.label.trim().ifEmpty { form.product.trim() },
            null, custom, 1, 0, 0)
        return com.bendourthe.milestone.domain.ManualWalletLimits.check(draft).firstOrNull()?.replaceFirstChar { it.uppercase() }
    }

    fun rename(card: ManualCard, label: String) = write("Card renamed") {
        wallet.update(card.copy(label = label.trim()), card.revision, clock())
    }

    /** Called only after the screen's confirmation dialog. */
    fun remove(card: ManualCard) = write("Card removed") { wallet.remove(card.id, card.revision) }

    private fun write(done: String, block: suspend () -> WalletWrite) {
        viewModelScope.launch {
            message.value = when (val result = block()) {
                is WalletWrite.Saved -> done
                is WalletWrite.Invalid -> result.reasons.first().replaceFirstChar { it.uppercase() }
                is WalletWrite.Conflict -> "This card changed elsewhere; nothing was overwritten"
                WalletWrite.Missing -> "This card no longer exists"
                WalletWrite.Failed -> "Could not save; try again"
            }
        }
    }

    companion object {
        /** The picker shows at most this many rows and says how many more matched. */
        const val MAX_ROWS = 100

        fun row(lib: CardLibrary, product: CardProductRecord) = LibraryRow(
            product.id, product.name, lib.institution(product.institutionId)?.name ?: product.institutionId, product.country,
            when (product.coverage) {
                RuleCoverage.REVIEWED -> "Rules reviewed"
                RuleCoverage.PARTIAL -> "Some rules reviewed"
                RuleCoverage.UNKNOWN -> "Rules not in the library"
            },
        )

        fun detail(lib: CardLibrary, card: ManualCard): String = when {
            card.custom != null -> "${card.custom.institutionName}, your own rates"
            else -> card.productId?.let(lib::product)?.let { "${it.name}, ${lib.institution(it.institutionId)?.name ?: it.institutionId}" }
                ?: "Product no longer in the library; kept as entered"
        }

        /** A custom product from the form, or null when a rate is not a plain number; cash back percent becomes a fraction. */
        fun toCustom(form: CustomCardForm): CustomProduct? {
            fun rate(text: String): BigDecimal? = PurchaseViewModel.parseDecimal(text)?.let {
                if (form.unit == RewardUnit.CASH) it.divide(BigDecimal(100)) else it
            }
            val base = rate(form.baseRate) ?: return null
            val rules = buildList {
                add(UserRule(SpendCategory.BASE, base, "user supplied"))
                if (form.category != null && form.categoryRate.isNotBlank()) add(UserRule(form.category, rate(form.categoryRate) ?: return null, "user supplied"))
            }
            return CustomProduct(form.institution.trim(), form.country.trim().uppercase().ifEmpty { null }, form.product.trim(),
                form.program.trim().ifEmpty { null }, form.unit, form.currency.trim().uppercase(), rules)
        }
    }
}
