package com.bendourthe.milestone.ui.offers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

sealed interface OffersUiState {
    data object Loading : OffersUiState
    data object NoPrograms : OffersUiState
    data object Failed : OffersUiState
    data class Ready(val programs: List<OffersProgramUi>) : OffersUiState
}

data class OffersProgramUi(val program: Program, val cards: List<OffersCardUi>)

data class OffersCardUi(val card: Card, val title: String, val snapshot: OfferSnapshot) {
    private val countLabel = "${snapshot.offers.size} ${if (snapshot.offers.size == 1) "offer" else "offers"}"
    val summary = when (snapshot.status) {
        OfferReadStatus.NOT_CHECKED -> "Not checked"
        OfferReadStatus.PARTIAL -> "${snapshot.offers.size} shown; list incomplete"
        OfferReadStatus.COMPLETE -> countLabel
        OfferReadStatus.FAILED -> if (snapshot.offers.isEmpty()) "Update unavailable" else "$countLabel saved; update unavailable"
    }
    val message: String? = when (snapshot.status) {
        OfferReadStatus.NOT_CHECKED -> "Offers have not been checked"
        OfferReadStatus.PARTIAL -> "Offers list is incomplete"
        OfferReadStatus.FAILED -> "Offers couldn't be updated"
        OfferReadStatus.COMPLETE -> if (snapshot.confirmedEmpty) "No offers" else null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OffersViewModel(
    private val cards: CardRepository,
    private val catalog: CatalogRepository,
    accounts: AccountRepository,
    private val offers: OffersRepository = NotCheckedOffersRepository,
) : ViewModel() {
    // Issuer coverage is a product capability, never a captured card/product inventory.
    private val supported = setOf("amex", "chase")

    private fun observeProgram(program: Program): Flow<OffersProgramUi> = cards.observeCards(program.programId).flatMapLatest { stored ->
        if (stored.isEmpty()) flowOf(OffersProgramUi(program, emptyList())) else combine(stored.map { current ->
            offers.observeOffers(current.key).map { snapshot ->
                card(current, program, snapshot.takeIf { it.card == current.key } ?: OfferSnapshot(current.key, OfferReadStatus.FAILED))
            }.catch { error ->
                if (error is CancellationException) throw error
                emit(card(current, program, OfferSnapshot(current.key, OfferReadStatus.FAILED)))
            }
        }) { projected -> OffersProgramUi(program, projected.toList()) }
    }

    val uiState: StateFlow<OffersUiState> = accounts.observeAccounts()
        .map { rows -> rows.map { it.programId }.filter { it in supported }.distinct() }.distinctUntilChanged()
        .flatMapLatest { ids ->
            val programs = ids.mapNotNull(catalog::program)
            if (programs.isEmpty()) flowOf<OffersUiState>(OffersUiState.NoPrograms)
            else combine(programs.map(::observeProgram)) { OffersUiState.Ready(it.toList()) as OffersUiState }
        }.catch { error ->
            if (error is CancellationException) throw error
            emit(OffersUiState.Failed)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OffersUiState.Loading)

    companion object {
        fun card(card: Card, program: Program, snapshot: OfferSnapshot): OffersCardUi {
            require(snapshot.card == card.key) { "Offer snapshot card mismatch" }
            return OffersCardUi(card, CardNames.display(card.programId, program.displayName, card.name), snapshot)
        }
    }
}
