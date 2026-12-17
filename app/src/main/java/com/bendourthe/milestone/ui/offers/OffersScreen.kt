package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.benefits.CardArtwork
import com.bendourthe.milestone.ui.components.ProgramBadge
import com.bendourthe.milestone.ui.benefits.BenefitsHeader
import com.bendourthe.milestone.ui.search.SearchAction
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.bendourthe.milestone.sync.OffersRefreshResult
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshPhase
import com.bendourthe.milestone.ui.components.PageRefreshAction
import com.bendourthe.milestone.ui.components.PageRefreshConfirmation
import com.bendourthe.milestone.ui.components.PageRefreshWorkload

private val OfferWarningYellow = Color(0xFFFFD54F)
private val OfferWarningInk = Color(0xFF3B2A00)

@Composable
private fun OffersRefreshResultCard(result: OffersRefreshResult, dismiss: () -> Unit) {
    var expanded by remember(result) { mutableStateOf(false) }
    val allUnadded = remember(result) {
        result.programs.flatMap { program ->
            program.cards.flatMap { card -> card.unaddedOffers.map { card.name to it } }
        }
    }
    ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        .testTag("offersRefreshResult").semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Offers refresh summary", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = dismiss) { Icon(Icons.Filled.Close, contentDescription = "Dismiss refresh summary") }
            }
            OfferRefreshMetrics(result.found, result.alreadyAdded, result.added, result.removed)
            if (result.pending > 0 || allUnadded.isNotEmpty()) {
                UnaddedOffersAlert(maxOf(result.pending, allUnadded.size), allUnadded, showCardName = true)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (result.incomplete) {
                        Text("Some card results are incomplete", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (result.programs.isNotEmpty()) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Hide refresh details" else "Show refresh details")
                    }
                }
            }
            if (expanded) {
                Column(Modifier.padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    result.programs.forEach { program ->
                        HorizontalDivider()
                        Text(program.name, style = MaterialTheme.typography.titleSmall)
                        program.cards.forEach { card ->
                            OutlinedCard(Modifier.fillMaxWidth()
                                .testTag("refreshDetailCard_${program.programId}_${card.name}")) {
                                Column(Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CardArtwork(program.programId, card.name, Modifier.width(56.dp),
                                            brandColorArgb = program.brandColorArgb, lastDigits = card.lastDigits)
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(card.name, style = MaterialTheme.typography.titleSmall)
                                            if (card.incomplete) {
                                                Text("Offer list partially read", style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    OfferRefreshMetrics(card.found, card.alreadyAdded, card.added, card.removed)
                                    if (card.stillUnadded > 0 || card.unaddedOffers.isNotEmpty()) {
                                        UnaddedOffersAlert(maxOf(card.stillUnadded, card.unaddedOffers.size),
                                            card.unaddedOffers.map { card.name to it }, showCardName = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfferRefreshMetrics(found: Int, alreadyAdded: Int, added: Int, removed: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OfferRefreshMetric(found, "Found")
        OfferRefreshMetric(alreadyAdded, "Already added")
        OfferRefreshMetric(added, "Newly added")
        OfferRefreshMetric(removed, "Removed")
    }
}

@Composable
private fun RowScope.OfferRefreshMetric(count: Int, label: String) {
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count.toString(), style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun UnaddedOffersAlert(count: Int, offers: List<Pair<String, MerchantOffer>>, showCardName: Boolean) {
    var expanded by remember(count, offers) { mutableStateOf(false) }
    var selected by remember(count, offers) { mutableStateOf<Pair<String, MerchantOffer>?>(null) }
    val label = "$count ${if (count == 1) "offer" else "offers"} not added"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            onClick = { if (offers.isNotEmpty()) expanded = !expanded },
            enabled = offers.isNotEmpty(),
            color = OfferWarningYellow,
            contentColor = OfferWarningInk,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().testTag("unaddedOffersAlert"),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(label, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                if (offers.isNotEmpty()) {
                    Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Hide unadded offers" else "Show unadded offers",
                        modifier = Modifier.size(20.dp))
                }
            }
        }
        if (expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                offers.forEach { entry ->
                    val (cardName, offer) = entry
                    TextButton(onClick = { selected = entry.takeUnless { it == selected } }) {
                        Text(if (showCardName) "${offer.merchant} ($cardName)" else offer.merchant)
                    }
                    if (selected == entry) {
                        Text(offer.title, style = MaterialTheme.typography.titleSmall)
                        offer.description?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                        offer.terms?.takeIf { it.isNotBlank() }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private class OrderedCardOffers(val source: List<MerchantOffer>, val order: OfferSort, val offers: List<MerchantOffer>)

/** Local offer browsing and identity confirmation. These screens issue no issuer commands. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OffersScreen(
    viewModel: OffersViewModel,
    onOpenProgram: (String) -> Unit,
    onOpenCard: (CardKey) -> Unit,
    programId: String? = null,
    onBack: () -> Unit = {},
    onOpenOffer: (MerchantOffer) -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false,
    onStopRefresh: (() -> Unit)? = null,
    refreshProgress: com.bendourthe.milestone.sync.RefreshProgress? = null,
    refreshResult: OffersRefreshResult? = null,
    onDismissRefreshResult: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val programs = (state as? OffersUiState.Ready)?.programs.orEmpty()
    val matching by viewModel.matchState.collectAsStateWithLifecycle()
    var byProgram by rememberSaveable { mutableStateOf(false) }
    var confirmRefresh by rememberSaveable { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var filterProgram by rememberSaveable { mutableStateOf<String?>(null) }
    var filterCard by rememberSaveable { mutableStateOf<String?>(null) }
    var searchRequests by rememberSaveable { mutableIntStateOf(0) }
    var order by rememberSaveable { mutableStateOf(OfferSort.ALPHABETICAL) }
    val visible = if (programId == null) programs else programs.filter { it.program.programId == programId }
    val filtered = remember(visible, filterProgram, filterCard) {
        if (filterProgram == null && filterCard == null) visible else visible.mapNotNull { group ->
            if (filterProgram != null && group.program.programId != filterProgram) null
            else group.copy(cards = group.cards.filter { filterCard == null || it.card.key.cardId == filterCard })
                .takeIf { it.cards.isNotEmpty() }
        }
    }
    val chosenProgram = programs.firstOrNull { it.program.programId == filterProgram }
    val chosenCard = chosenProgram?.cards?.firstOrNull { it.card.key.cardId == filterCard }
    val filterLabel = chosenCard?.let { card -> listOfNotNull(chosenProgram?.program?.displayName, card.title,
        card.card.lastDigits?.let { "Ending $it" }).joinToString(", ") }
        ?: chosenProgram?.program?.displayName ?: "All offers"
    Scaffold(topBar = { Column {
        BenefitsHeader(if (programId == null) "Offers" else visible.firstOrNull()?.program?.displayName ?: "Offers",
            showMark = programId == null,
            navigationIcon = { if (programId != null) OffersBack(onBack) },
            actions = {
                val ready = state is OffersUiState.Ready
                PageRefreshAction(RefreshPage.OFFERS, isRefreshing, onRefresh != null && programs.isNotEmpty(), onStop = onStopRefresh) { confirmRefresh = true }
                if (programId == null) Box {
                    IconButton(onClick = { filterOpen = true }, enabled = ready, modifier = Modifier.semantics {
                        stateDescription = if (byProgram) "By program" else filterLabel
                        }) { Icon(Icons.Filled.FilterAlt, contentDescription = "Filter offers") }
                        DropdownMenu(expanded = filterOpen && ready, onDismissRequest = { filterOpen = false }) {
                            val choices = listOf(false to "All offers", true to "By program")
                            choices.forEach { (id, label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = { byProgram = id; if (id && order == OfferSort.CARD) order = OfferSort.ALPHABETICAL; filterProgram = null; filterCard = null; filterOpen = false },
                                    trailingIcon = { if (id == byProgram && filterProgram == null && filterCard == null) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Programs") }, onClick = {}, enabled = false)
                            programs.forEach { group ->
                                DropdownMenuItem(text = { Text(group.program.displayName) },
                                    modifier = Modifier.testTag("filterOfferProgram_${group.program.programId}"),
                                    onClick = { filterProgram = group.program.programId; filterCard = null; byProgram = false; filterOpen = false },
                                    trailingIcon = { if (filterProgram == group.program.programId && filterCard == null) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Cards") }, onClick = {}, enabled = false)
                            programs.forEach { group -> group.cards.forEach { card ->
                                DropdownMenuItem(text = { Column {
                                    Text(card.title)
                                    Text(group.program.displayName + (card.card.lastDigits?.let { " \u00B7 Ending $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                                } },
                                    modifier = Modifier.testTag("filterOfferCard_${card.card.key.programId}_${card.card.key.cardId}"),
                                    onClick = { filterProgram = group.program.programId; filterCard = card.card.key.cardId; byProgram = false; filterOpen = false },
                                    trailingIcon = { if (filterProgram == card.card.key.programId && filterCard == card.card.key.cardId) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                            } }
                        }
                    }
                if (programId == null) OffersSortMenu(order, { order = it }, allowCard = !byProgram, enabled = ready)
                if (programId == null) SearchAction(enabled = ready) { byProgram = false; searchRequests++ }
            })
        if (isRefreshing) {
            val visibleProgress = refreshProgress?.let { progress ->
                if (progress.phase == RefreshPhase.ADDING_OFFERS) progress else progress.copy(card = null, cardLabel = null)
            }
            com.bendourthe.milestone.ui.components.PageRefreshProgress(visibleProgress,
                programs.firstOrNull { it.program.programId == visibleProgress?.programId }?.program?.displayName,
                programs.flatMap { it.cards }.firstOrNull { it.card.key == visibleProgress?.card }?.title,
                page = RefreshPage.OFFERS)
        }
    } }) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = { if (!isRefreshing && onRefresh != null && programs.isNotEmpty()) confirmRefresh = true },
            modifier = Modifier.fillMaxSize().padding(padding).testTag("offersPullRefresh")) {
        when (state) {
            OffersUiState.Loading -> OffersMessage("Loading offers", Modifier)
            OffersUiState.Failed -> OffersMessage("Offers couldn't be loaded", Modifier)
            OffersUiState.NoPrograms -> OffersMessage("Add a supported program to load its offers", Modifier)
            is OffersUiState.Ready -> Column(Modifier.fillMaxSize()) {
                if (!isRefreshing && (programId == null || programId == "amex"))
                    AmexOfferChoiceDialog(viewModel.amexChoices, viewModel::chooseAmexCard)
                if (programId == null && refreshResult != null) OffersRefreshResultCard(refreshResult, onDismissRefreshResult)
                when {
                    programId != null -> {
                        if (visible.any { it.pending.isNotEmpty() }) OffersSummary(visible, viewModel::beginMatch, allowExpand = false)
                        LazyColumn(Modifier.weight(1f).testTag("programOfferCards")) {
                            items(visible.flatMap { it.cards }, key = { it.card.key.cardId }) { card ->
                                OutlinedCard(onClick = { onOpenCard(card.card.key) }, modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("offersCard_${card.card.key.programId}_${card.card.key.cardId}")) {
                                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CardArtwork(card.card.key.programId, card.card.name, Modifier.width(72.dp).testTag("offersCardImage:${card.card.key.cardId}"))
                                        Column(Modifier.weight(1f)) { Text(card.title); Text(card.summary) }
                                    }
                                }
                            }
                        }
                    }
                    byProgram -> LazyColumn(Modifier.weight(1f).testTag("offersPrograms")) {
                        items(if (order == OfferSort.EXPIRY) visible.sortedWith(compareBy<OffersProgramUi> { group ->
                            group.cards.flatMap { it.snapshot.offers }.mapNotNull { it.expiryEpochDay }.minOrNull() ?: Long.MAX_VALUE
                        }.thenBy { it.program.displayName.lowercase(java.util.Locale.ROOT) }) else visible.sortedBy { it.program.displayName.lowercase(java.util.Locale.ROOT) },
                            key = { it.program.programId }) { group ->
                            OutlinedCard(onClick = { onOpenProgram(group.program.programId) }, modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("offersProgram_${group.program.programId}")) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ProgramBadge(group.program.monogram, group.program.logoKey, group.program.brandColorArgb,
                                        Modifier.testTag("offersProgramImage:${group.program.programId}"), size = 56.dp)
                                    Column(Modifier.weight(1f)) { Text(group.program.displayName); Text("${group.cards.size} cards") }
                                }
                            }
                        }
                    }
                    else -> {
                        StoredOffersBrowser(filtered, onOpenOffer, Modifier.weight(1f), searchRequests = searchRequests, simple = true, sortOrder = order,
                            emptyMessage = if (visible.any { it.pending.isNotEmpty() }) "Match your cards above to load their offers" else "No current offers",
                            header = { OffersSummary(visible, viewModel::beginMatch, inList = true) })
                    }
                }
            }
        }
        }
    }
    if (confirmRefresh) PageRefreshConfirmation(RefreshPage.OFFERS,
        PageRefreshWorkload(programs.size, programs.sumOf { it.cards.size }, programs.sumOf { group -> group.cards.sumOf { card ->
            card.snapshot.offers.count { it.presence == OfferPresence.LISTED && it.enrollment == OfferEnrollment.NOT_ADDED }
        } }), onConfirm = { confirmRefresh = false; onRefresh?.invoke() }, onDismiss = { confirmRefresh = false })
    (matching as? OfferCardMatchState.Open)?.let { match ->
        OfferCardMatchDialog(match, viewModel::closeMatch, viewModel::confirmMatch)
    }
}

@Composable
fun CardOffersScreen(viewModel: OffersViewModel, key: CardKey?, onBack: () -> Unit, onSearch: (() -> Unit)? = null,
                     onOpenOffer: (MerchantOffer) -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tile = (state as? OffersUiState.Ready)?.programs?.flatMap { it.cards }?.firstOrNull { it.card.key == key }
    val work by remember(viewModel, key) { viewModel.actionWork(key) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var order by rememberSaveable(key) { mutableStateOf(OfferSort.ALPHABETICAL) }
    val today = java.time.LocalDate.now().toEpochDay()
    val source = remember(tile?.snapshot?.offers, today) { tile?.snapshot?.offers.orEmpty().filter { OffersBrowsing.isCurrent(it, today) } }
    val ordered by produceState<OrderedCardOffers?>(null, source, order) {
        value = OrderedCardOffers(source, order, OffersBrowsing.sortedCardOffers(source, order))
    }
    val visibleOffers = remember(ordered, source, order, today) {
        ordered?.takeIf { it.order == order }?.let { previous ->
            if (previous.source === source) previous.offers else OffersBrowsing.retainedCardOffers(previous.offers, source, today)
        }
    }
    val unpublishedActions = remember(tile?.snapshot?.offers, work, today) {
        val pendingRows = tile?.snapshot?.offers.orEmpty().filter { offer ->
            offer.enrollment != OfferEnrollment.ADDED && offer.presence == OfferPresence.LISTED &&
                (offer.expiryEpochDay == null || offer.expiryEpochDay >= today)
        }.mapTo(mutableSetOf()) { it.id to it.sourceVersion }
        work.filter { action -> action.target.card == tile?.card?.key && action.state != OfferActionState.ADDED &&
            (action.target.key.offerId to action.target.key.sourceVersion) in pendingRows }.groupBy(::actionMessage)
    }
    Scaffold(topBar = { BenefitsHeader(tile?.title ?: "Card offers", showMark = false,
        actions = {
            if (tile != null) OffersSortMenu(order, { order = it }, allowCard = false)
            onSearch?.let { SearchAction(it) }
        }, navigationIcon = { OffersBack(onBack) }) }) { padding ->
        if (tile == null) OffersMessage(when (state) {
            OffersUiState.Loading -> "Loading cards"
            OffersUiState.Failed -> "Offers couldn't be loaded"
            else -> "Card is no longer available"
        }, Modifier.padding(padding))
        else LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("cardOffers"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Text(visibleOffers?.let { "${it.size} ${if (it.size == 1) "offer" else "offers"}" } ?: "Updating offers...", Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelLarge)
            }
            tile.message?.let { message -> item { Text(message, style = MaterialTheme.typography.bodyLarge) } }
            if (unpublishedActions.isNotEmpty()) item("adding-status") {
                Column(Modifier.fillMaxWidth().testTag("cardOfferAddingStatus"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automatic adding", style = MaterialTheme.typography.titleSmall)
                    unpublishedActions.forEach { (message, actions) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(message, Modifier.weight(1f).testTag("offerActionReason"), style = MaterialTheme.typography.bodySmall)
                            Text("${actions.size} ${if (actions.size == 1) "addition" else "additions"}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (visibleOffers == null) item { Text("Updating stored offers...") }
            else if (visibleOffers.isEmpty()) item { Text("No current offers") }
            items(visibleOffers.orEmpty(), key = { it.id }) { offer ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OfferTile(offer, (state as? OffersUiState.Ready)?.programs?.firstOrNull { it.program.programId == key?.programId }?.program, tile.card, tile.title) { onOpenOffer(offer) }
                    work.firstOrNull { it.target.key.offerId == offer.id && it.target.key.sourceVersion == offer.sourceVersion }
                        ?.let { action -> Text(actionMessage(action), style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("offerActionReason")) }
                }
            }
        }
    }
}

private fun actionMessage(work: OfferActionWork): String = when (work.state) {
    OfferActionState.ADDED -> "Addition confirmed by issuer"
    OfferActionState.ATTEMPTED, OfferActionState.UNKNOWN -> "Addition outcome unknown. Awaiting issuer confirmation."
    OfferActionState.FAILED -> "Addition failed. Awaiting a fresh check."
    OfferActionState.UNSUPPORTED -> "Automatic adding is unavailable for this offer"
    OfferActionState.RESERVED -> "Preparing addition"
    OfferActionState.PENDING -> when (work.reason) {
        OfferPendingReason.ROLE_UNVERIFIED -> "Pending: cardholder eligibility verification"
        OfferPendingReason.RESTRICTION_UNVERIFIED -> "Pending: issuer restriction verification"
        OfferPendingReason.SELECTION_REQUIRED -> "Pending: card selection for this restricted offer"
        OfferPendingReason.CAMPAIGN_HELD -> "Pending: restricted offer outcome on another card"
        OfferPendingReason.PAUSED -> "Paused for all cards"
        OfferPendingReason.CARD_OFF -> "Automatic adding is off for this card"
        OfferPendingReason.IDENTITY_CHANGED -> "Pending: card identity verification"
        OfferPendingReason.EXPIRED -> "Offer expired before automatic adding"
        OfferPendingReason.UNAVAILABLE -> "Offer is currently unavailable"
        OfferPendingReason.DISPATCH_FAILED -> "Addition unavailable. Awaiting a fresh check."
        OfferPendingReason.NEEDS_CONFIRMATION -> "Pending: issuer confirmation"
        OfferPendingReason.SOURCE_UNVERIFIED, null -> "Pending: source verification"
    }
}

@Composable
private fun OffersBack(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
}

@Composable
private fun OffersMessage(text: String, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
