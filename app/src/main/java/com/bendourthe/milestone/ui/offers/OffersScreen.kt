package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.benefits.BenefitsHeader
import com.bendourthe.milestone.ui.benefits.CardArtwork
import com.bendourthe.milestone.ui.components.CollapsibleSectionHeader
import com.bendourthe.milestone.ui.components.ProgramBadge
import com.bendourthe.milestone.ui.search.SearchAction

/** Local offer browsing and identity confirmation. These screens issue no issuer commands. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OffersScreen(
    viewModel: OffersViewModel,
    onOpenProgram: (String) -> Unit,
    onOpenCard: (CardKey) -> Unit,
    programId: String? = null,
    onBack: () -> Unit = {},
    onSearch: (() -> Unit)? = null,
    onOpenOffer: (MerchantOffer) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val programs = (state as? OffersUiState.Ready)?.programs.orEmpty()
    val selected = programs.firstOrNull { it.program.programId == programId }
    val matching by viewModel.matchState.collectAsStateWithLifecycle()
    var allOffers by rememberSaveable(programId) { mutableStateOf(false) }
    Scaffold(topBar = {
        BenefitsHeader(if (programId == null) "Offers" else selected?.program?.displayName ?: "Card offers",
            showMark = programId == null, actions = { onSearch?.let { SearchAction(it) } },
            navigationIcon = { if (programId != null) OffersBack(onBack) })
    }) { padding ->
        when (state) {
            OffersUiState.Loading -> OffersMessage("Loading cards", Modifier.padding(padding))
            OffersUiState.Failed -> OffersMessage("Offers couldn't be loaded", Modifier.padding(padding))
            OffersUiState.NoPrograms -> OffersMessage("Add a supported card program on Rewards to see its stored cards here", Modifier.padding(padding))
            is OffersUiState.Ready -> {
                if (programId != null && selected == null) OffersMessage("Institution is no longer available", Modifier.padding(padding))
                else Column(Modifier.fillMaxSize().padding(padding)) {
                    if (viewModel.automationAvailable && (programId == null || programId == "chase") &&
                        programs.any { it.program.programId == "chase" }) {
                        OfferAutomationPanel(viewModel, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !allOffers, onClick = { allOffers = false }, label = { Text("By program") })
                        FilterChip(selected = allOffers, onClick = { allOffers = true }, label = { Text("All offers") })
                    }
                    if (allOffers) StoredOffersBrowser(if (selected == null) programs else listOf(selected), onOpenOffer, Modifier.weight(1f))
                    else OffersList(programs, selected, onOpenProgram, onOpenCard, viewModel::beginMatch, Modifier.weight(1f))
                }
            }
        }
    }
    (matching as? OfferCardMatchState.Open)?.let { match ->
        OfferCardMatchDialog(match, viewModel::closeMatch, viewModel::confirmMatch)
    }
}

@Composable
private fun OffersList(programs: List<OffersProgramUi>, selected: OffersProgramUi?, onOpenProgram: (String) -> Unit,
                       onOpenCard: (CardKey) -> Unit, onMatch: (OfferSourceKey) -> Unit, modifier: Modifier) {
    val programId = selected?.program?.programId
    var collapsed by rememberSaveable(programId) { mutableStateOf(emptyList<String>()) }
    LazyColumn(modifier.fillMaxSize().testTag(if (selected == null) "offersInstitutions" else "offersCards"),
        contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (selected == null) items(programs, key = { it.program.programId }) { group ->
            val program = group.program
            val count = "${group.cards.size} ${if (group.cards.size == 1) "card" else "cards"}" +
                if (group.pending.isEmpty()) "" else ", ${group.pending.size} ${if (group.pending.size == 1) "account needs" else "accounts need"} matching"
            ElevatedCard(onClick = { onOpenProgram(program.programId) }, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 80.dp)
                .testTag("offersProgram_${program.programId}").clearAndSetSemantics {
                    contentDescription = "${program.displayName}, $count"
                    role = Role.Button
                    onClick(label = "Open ${program.displayName} cards") { onOpenProgram(program.programId); true }
                }) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ProgramBadge(program.monogram, program.logoKey, program.brandColorArgb, size = 56.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(program.displayName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(count, style = MaterialTheme.typography.bodyMedium)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                }
            }
        } else {
            if (selected.pending.isNotEmpty()) {
                item { Text("Match Offers cards", style = MaterialTheme.typography.titleMedium) }
                item { Text("Confirm which MileStone card each account belongs to. Unmatched accounts stay pending.", style = MaterialTheme.typography.bodyMedium) }
                items(selected.pending, key = { "pending_${it.key.connectionId}_${it.key.kind}_${it.key.accountHash}" }) { source ->
                    ElevatedCard(onClick = { onMatch(source.key) }, modifier = Modifier.fillMaxWidth().testTag("pendingOfferCard")) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(source.label ?: "Card details unavailable", style = MaterialTheme.typography.titleSmall)
                            source.lastDigits?.let { Text("Ending $it", style = MaterialTheme.typography.bodySmall) }
                            Text("Match card", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (selected.cards.isEmpty()) item { Text("No stored cards yet", style = MaterialTheme.typography.bodyLarge) }
            else {
            val sections = listOf("Personal" to CardSegment.PERSONAL, "Business" to CardSegment.BUSINESS, "Unclassified" to null)
            for ((label, segment) in sections) {
                val cards = selected.cards.filter { it.card.segment == segment }
                if (segment == null && cards.isEmpty()) continue
                item(key = label) {
                    CollapsibleSectionHeader(label, cards.size, "card", label in collapsed, onToggle = {
                        collapsed = if (label in collapsed) collapsed - label else collapsed + label
                    })
                }
                if (label !in collapsed) items(cards, key = { it.card.key.cardId }) { card ->
                    OffersCardTile(card, selected.program.brandColorArgb) { onOpenCard(card.card.key) }
                }
            }
            }
        }
    }
}

@Composable
private fun OffersCardTile(tile: OffersCardUi, color: Long, onOpen: () -> Unit) {
    val ending = tile.card.lastDigits?.let { "Ending $it" } ?: "Card ending unavailable"
    ElevatedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        .testTag("offersCard_${tile.card.key.programId}_${tile.card.key.cardId}").clearAndSetSemantics {
            contentDescription = "${tile.title}, $ending, ${tile.summary}" + if (tile.card.segment == null) ", Classification not set" else ""
            role = Role.Button
            onClick(label = "Open ${tile.title} offers") { onOpen(); true }
        }) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CardArtwork(tile.card.programId, tile.card.name, Modifier.width(72.dp), color, tile.card.lastDigits)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tile.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$ending | ${tile.summary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (tile.card.segment == null) Text("Classification not set", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
fun CardOffersScreen(viewModel: OffersViewModel, key: CardKey?, onBack: () -> Unit, onSearch: (() -> Unit)? = null,
                     onOpenOffer: (MerchantOffer) -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tile = (state as? OffersUiState.Ready)?.programs?.flatMap { it.cards }?.firstOrNull { it.card.key == key }
    val work by remember(viewModel, key) { viewModel.actionWork(key) }.collectAsStateWithLifecycle(initialValue = emptyList())
    Scaffold(topBar = { BenefitsHeader(tile?.title ?: "Card offers", showMark = false,
        actions = { onSearch?.let { SearchAction(it) } }, navigationIcon = { OffersBack(onBack) }) }) { padding ->
        if (tile == null) OffersMessage(when (state) {
            OffersUiState.Loading -> "Loading cards"
            OffersUiState.Failed -> "Offers couldn't be loaded"
            else -> "Card is no longer available"
        }, Modifier.padding(padding))
        else LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("cardOffers"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (viewModel.automationAvailable && tile.card.programId == "chase")
                item { OfferAutomationPanel(viewModel, tile.card.key) }
            item { Text(tile.summary, style = MaterialTheme.typography.labelLarge) }
            tile.message?.let { message -> item { Text(message, style = MaterialTheme.typography.bodyLarge) } }
            items(tile.snapshot.offers, key = { it.id }) { offer ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StoredOfferTile(offer, tile.title) { onOpenOffer(offer) }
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
private fun OfferAutomationPanel(viewModel: OffersViewModel, card: CardKey? = null, modifier: Modifier = Modifier) {
    val controlFlow = remember(viewModel, card) { viewModel.automationControls(card) }
    val controls by controlFlow.collectAsStateWithLifecycle(initialValue = null)
    val counts by viewModel.actionCounts.collectAsStateWithLifecycle(initialValue = OfferActionCounts())
    val error by viewModel.automationError.collectAsStateWithLifecycle()
    val title = if (card == null) "Automatically add Chase offers" else "Automatically add offers on this card"
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Switch(checked = controls?.let { if (card == null) it.enabled else it.cardEnabled } ?: false,
                    enabled = controls != null, onCheckedChange = { viewModel.setAutomation(it, card) },
                    modifier = Modifier.testTag(if (card == null) "offersAutomationGlobal" else "offersAutomationCard")
                        .semantics { contentDescription = title })
            }
            Text(if (controls?.enabled == false) "Paused for all cards. Previous additions are kept."
                else if (card != null && controls?.cardEnabled == false) "Off for this card. Previous additions are kept."
                else "Only verified eligible offers are added. Unverified offers stay pending.", style = MaterialTheme.typography.bodySmall)
            if (card == null) Text("Added ${counts.added} | Pending ${counts.pending} | Unknown ${counts.unknown} | Failed ${counts.failed}",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("offersActionCounts"))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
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
