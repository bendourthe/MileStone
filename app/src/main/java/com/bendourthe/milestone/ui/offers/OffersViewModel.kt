package com.bendourthe.milestone.ui.offers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.*

sealed interface OffersUiState {
    data object Loading : OffersUiState
    data object NoPrograms : OffersUiState
    data object Failed : OffersUiState
    data class Ready(val programs: List<OffersProgramUi>) : OffersUiState
}

data class OffersProgramUi(val program: Program, val cards: List<OffersCardUi>, val pending: List<PendingOfferCard> = emptyList())

data class OfferMatchCandidate(val card: Card, val title: String)
sealed interface OfferCardMatchState {
    data object Closed : OfferCardMatchState
    data class Open(val source: PendingOfferCard, val candidates: List<OfferMatchCandidate> = emptyList(),
                    val loading: Boolean = true, val busy: Boolean = false, val error: String? = null) : OfferCardMatchState
}

data class OffersCardUi(val card: Card, val title: String, val snapshot: OfferSnapshot) {
    private val listedCount = snapshot.offers.count { OffersBrowsing.isCurrent(it) }
    private val countLabel = "${listedCount} ${if (listedCount == 1) "offer" else "offers"}"
    val summary = when (snapshot.status) {
        OfferReadStatus.NOT_CHECKED -> "Not checked"
        OfferReadStatus.PARTIAL -> if (snapshot.offers.isEmpty()) "Update incomplete" else "$countLabel; update incomplete"
        OfferReadStatus.COMPLETE -> countLabel
        OfferReadStatus.FAILED -> if (snapshot.offers.isEmpty()) "Update unavailable" else "$countLabel; update unavailable"
    }
    val message: String? = when (snapshot.status) {
        OfferReadStatus.NOT_CHECKED -> "Offers have not been checked"
        OfferReadStatus.PARTIAL -> "Offers list is incomplete"
        OfferReadStatus.FAILED -> "Offers couldn't be updated"
        OfferReadStatus.COMPLETE -> if (snapshot.confirmedEmpty) {
            if (snapshot.offers.isEmpty()) "No offers" else "No current offers. Saved history is retained."
        } else null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OffersViewModel(
    private val cards: CardRepository,
    private val catalog: CatalogRepository,
    accounts: AccountRepository,
    private val offers: OffersRepository = NotCheckedOffersRepository,
    private val cardLinks: OfferCardLinkRepository? = null,
    private val actions: OfferActionLedger? = null,
    private val offerPrograms: Set<String> = setOf("chase", "amex"),
    val amexChoices: AmexEnrollmentChoices = AmexEnrollmentChoices(),
    private val resumeAmexEnrollment: () -> Unit = {},
    private val onCardMatched: (String) -> Unit = {},
) : ViewModel() {
    fun chooseAmexCard(choice: AmexEnrollmentChoices.Choice, card: AmexEnrollmentChoices.CardOption, remaining: Boolean) {
        if (amexChoices.choose(choice, card, remaining) && amexChoices.waiting.value.isEmpty()) resumeAmexEnrollment()
    }

    val automationAvailable: Boolean get() = actions != null
    private val controlError = MutableStateFlow<String?>(null)
    val automationError: StateFlow<String?> = controlError.asStateFlow()
    fun automationControls(card: CardKey? = null): Flow<OfferAutomationControls> =
        actions?.observeControls(card) ?: flowOf(OfferAutomationControls(enabled = false, cardEnabled = false))
    fun actionWork(card: CardKey?): Flow<List<OfferActionWork>> = if (card == null) flowOf(emptyList())
        else actions?.observeCardWork(card) ?: flowOf(emptyList())
    val actionCounts: Flow<OfferActionCounts> = actions?.observeCounts("chase") ?: flowOf(OfferActionCounts())
    fun setAutomation(enabled: Boolean, card: CardKey? = null) {
        val ledger = actions ?: return
        viewModelScope.launch {
            try {
                if (card == null) ledger.setEnabled(enabled) else ledger.setCardEnabled(card, enabled)
                controlError.value = null
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                controlError.value = "Automatic adding setting couldn't be saved"
            }
        }
    }
    // Issuer coverage is a product capability, never a captured card/product inventory.

    private fun observeProgramCards(program: Program): Flow<OffersProgramUi> = cards.observeCards(program.programId).flatMapLatest { stored ->
        offers.observeOffers(stored.mapTo(mutableSetOf()) { it.key }).map { snapshots ->
            OffersProgramUi(program, stored.map { current ->
                card(current, program, snapshots[current.key]?.takeIf { it.card == current.key }
                    ?: OfferSnapshot(current.key, OfferReadStatus.FAILED))
            })
        }.catch { error ->
            if (error is CancellationException) throw error
            // Keep healthy cards visible if a fallback repository fails on just one card.
            emitAll(if (stored.isEmpty()) flowOf(OffersProgramUi(program, emptyList())) else combine(stored.map { current ->
                offers.observeOffers(current.key).map { snapshot ->
                    card(current, program, snapshot.takeIf { it.card == current.key } ?: OfferSnapshot(current.key, OfferReadStatus.FAILED))
                }.catch { cardError ->
                    if (cardError is CancellationException) throw cardError
                    emit(card(current, program, OfferSnapshot(current.key, OfferReadStatus.FAILED)))
                }
            }) { projected -> OffersProgramUi(program, projected.toList()) })
        }
    }

    private fun observeProgram(program: Program): Flow<OffersProgramUi> = combine(observeProgramCards(program),
        cardLinks?.observePending(program.programId) ?: flowOf(emptyList())) { group, pending -> group.copy(pending = pending) }

    private val match = MutableStateFlow<OfferCardMatchState>(OfferCardMatchState.Closed)
    val matchState: StateFlow<OfferCardMatchState> = match.asStateFlow()
    private var candidateJob: Job? = null

    fun beginMatch(key: OfferSourceKey) {
        val repository = cardLinks ?: return
        val source = (uiState.value as? OffersUiState.Ready)?.programs?.flatMap { it.pending }?.firstOrNull { it.key == key } ?: return
        candidateJob?.cancel()
        match.value = OfferCardMatchState.Open(source)
        candidateJob = viewModelScope.launch {
            try {
                combine(repository.observeCandidates(key), cards.observeCards(key.programId), repository.observePending(key.programId)) { allowed, stored, pending ->
                    val program = catalog.program(key.programId)
                    val choices = stored.filter { it.key in allowed }.map {
                        OfferMatchCandidate(it, CardNames.display(it.programId, program?.displayName ?: "Card", it.name))
                    }
                    choices to pending.firstOrNull { it.key == key }
                }.collect { (choices, latest) ->
                    val current = match.value as? OfferCardMatchState.Open ?: return@collect
                    if (current.source.key != key) return@collect
                    if (latest == null) closeMatch()
                    else match.value = current.copy(source = latest, candidates = choices, loading = false,
                        busy = if (latest.generation != current.source.generation) false else current.busy,
                        error = if (latest.generation != current.source.generation) "Card data changed. Review your selection again." else current.error)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val current = match.value as? OfferCardMatchState.Open
                if (current?.source?.key == key) match.value = current.copy(loading = false, candidates = emptyList(), error = "Card matching couldn't be loaded")
            }
        }
    }

    fun closeMatch() {
        candidateJob?.cancel()
        candidateJob = null
        match.value = OfferCardMatchState.Closed
    }

    fun confirmMatch(card: CardKey) {
        val repository = cardLinks ?: return
        val current = match.value as? OfferCardMatchState.Open ?: return
        if (current.busy || current.loading || current.candidates.none { it.card.key == card } ||
            (current.source.label.isNullOrBlank() && current.source.lastDigits == null)) return
        match.value = current.copy(busy = true, error = null)
        viewModelScope.launch {
            val result = try { repository.confirmByUser(current.source.key, current.source.generation, card) }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            if (result == OfferLinkConfirmation.CONFIRMED || result == OfferLinkConfirmation.ALREADY_CONFIRMED) {
                if ((match.value as? OfferCardMatchState.Open)?.source?.key == current.source.key) closeMatch()
                onCardMatched(card.programId)
                return@launch
            }
            val shown = match.value as? OfferCardMatchState.Open ?: return@launch
            if (shown.source.key != current.source.key || shown.source.generation != current.source.generation) return@launch
            match.value = shown.copy(busy = false, error = when (result) {
                OfferLinkConfirmation.STALE -> "Card data changed. Reopen card matching."
                OfferLinkConfirmation.INVALID_CARD -> "That card is no longer available for this sign-in."
                OfferLinkConfirmation.CONFLICT -> "Card matching changed. Reopen it and review the available cards."
                OfferLinkConfirmation.MISSING_SOURCE -> "This source card is no longer available."
                else -> "The card couldn't be matched. Try again."
            })
        }
    }

    val uiState: StateFlow<OffersUiState> = accounts.observeAccounts()
        .map { rows -> rows.map { it.programId }.filter { it in offerPrograms }.distinct() }.distinctUntilChanged()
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
