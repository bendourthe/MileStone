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
@Composable
fun OffersScreen(
    viewModel: OffersViewModel,
    onOpenProgram: (String) -> Unit,
    onOpenCard: (CardKey) -> Unit,
    programId: String? = null,
    onBack: () -> Unit = {},
    onSearch: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val programs = (state as? OffersUiState.Ready)?.programs.orEmpty()
    val selected = programs.firstOrNull { it.program.programId == programId }
    val matching by viewModel.matchState.collectAsStateWithLifecycle()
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
                else OffersList(programs, selected, onOpenProgram, onOpenCard, viewModel::beginMatch, Modifier.padding(padding))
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
fun CardOffersScreen(viewModel: OffersViewModel, key: CardKey?, onBack: () -> Unit, onSearch: (() -> Unit)? = null) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tile = (state as? OffersUiState.Ready)?.programs?.flatMap { it.cards }?.firstOrNull { it.card.key == key }
    Scaffold(topBar = { BenefitsHeader(tile?.title ?: "Card offers", showMark = false,
        actions = { onSearch?.let { SearchAction(it) } }, navigationIcon = { OffersBack(onBack) }) }) { padding ->
        if (tile == null) OffersMessage(when (state) {
            OffersUiState.Loading -> "Loading cards"
            OffersUiState.Failed -> "Offers couldn't be loaded"
            else -> "Card is no longer available"
        }, Modifier.padding(padding))
        else LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("cardOffers"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(tile.summary, style = MaterialTheme.typography.labelLarge) }
            tile.message?.let { message -> item { Text(message, style = MaterialTheme.typography.bodyLarge) } }
            items(tile.snapshot.offers, key = { it.id }) { offer ->
                ElevatedCard(Modifier.fillMaxWidth().testTag("merchantOffer")) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(offer.merchant, style = MaterialTheme.typography.titleMedium)
                        Text(offer.title, style = MaterialTheme.typography.bodyLarge)
                        offer.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        offer.expiryLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Text(when (offer.enrollment) {
                            OfferEnrollment.UNKNOWN -> "Enrollment not checked"
                            OfferEnrollment.NOT_ADDED -> "Not added"
                            OfferEnrollment.ADDED -> "Added"
                        }, style = MaterialTheme.typography.labelMedium)
                        Text(when (offer.eligibility) {
                            OfferEligibility.UNKNOWN -> "Eligibility not checked"
                            OfferEligibility.ELIGIBLE -> "Eligible"
                            OfferEligibility.INELIGIBLE -> "Not eligible"
                        }, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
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
