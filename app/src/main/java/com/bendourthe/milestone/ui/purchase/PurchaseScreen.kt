package com.bendourthe.milestone.ui.purchase

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.CardEstimate
import com.bendourthe.milestone.domain.ComponentKind
import com.bendourthe.milestone.domain.EstimateStatus
import com.bendourthe.milestone.domain.MissingInput
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.PurchaseChannel
import com.bendourthe.milestone.ui.theme.HeaderTeal

/**
 * Compare owned cards for one purchase (plan v0.8.0 T016). Read-only: it shows stored data and estimates and never
 * refreshes, opens a bank page, adds an offer or applies for a card.
 */
@Composable
fun PurchaseScreen(viewModel: PurchaseViewModel, onBack: () -> Unit, onOpenLibrary: () -> Unit, onOpenOffer: (OfferRoute) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    PurchaseContent(state, onBack, onOpenLibrary, onOpenOffer,
        onMerchant = viewModel::setMerchant, onAmount = viewModel::setAmount, onCategory = viewModel::setCategory,
        onCurrency = viewModel::setCurrency, onChannel = viewModel::setChannel, onIncluded = viewModel::setIncluded,
        onUnitValue = viewModel::setUnitValue)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PurchaseContent(
    state: PurchaseUiState,
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenOffer: (OfferRoute) -> Unit,
    onMerchant: (String) -> Unit,
    onAmount: (String) -> Unit,
    onCategory: (String?) -> Unit,
    onCurrency: (String) -> Unit,
    onChannel: (PurchaseChannel?) -> Unit,
    onIncluded: (OwnedCardRef, Boolean) -> Unit,
    onUnitValue: (OwnedCardRef, String, (String?) -> Unit) -> Unit,
) {
    Scaffold(topBar = {
        TopAppBar(title = { Text("Compare cards") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        }, actions = {
            IconButton(onClick = onOpenLibrary, modifier = Modifier.testTag("purchaseOpenLibrary")) {
                Icon(Icons.AutoMirrored.Filled.LibraryBooks, contentDescription = "Card library and your manual cards")
            }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = HeaderTeal))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding().testTag("purchaseList"),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Inputs(state, onMerchant, onAmount, onCategory, onCurrency, onChannel) }
            item { Text("Cards to compare", Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
            if (state.cards.isEmpty() && !state.loading) item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text("No cards yet. Add a card from the library, or connect a program.")
                    TextButton(onClick = onOpenLibrary) { Text("Open the card library") }
                }
            }
            items(state.cards, key = { it.ref.toString() }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = row.included, onCheckedChange = { onIncluded(row.ref, it) },
                        modifier = Modifier.semantics { contentDescription = "Include ${row.label}" })
                    Column { Text(row.label); Text(row.detail, style = MaterialTheme.typography.bodySmall) }
                }
            }
            val comparison = state.comparison
            if (comparison == null) item {
                Text(if (state.input.amount.isBlank()) "Enter an amount to compare your cards." else "Fix the amount to see a comparison.",
                    Modifier.padding(16.dp).testTag("purchaseNoResult"))
            } else {
                item { Requests(comparison.requests) }
                item {
                    val winner = comparison.winner
                    val possible = comparison.bestPossible
                    Text(when {
                        winner != null -> "Best confirmed estimate: ${winner.label}"
                        comparison.estimates.any { it.tied && it.status == EstimateStatus.CONFIRMED } -> "Two or more cards tie on confirmed value."
                        possible != null -> "Highest possible estimate: ${possible.label}, if the conditions shown hold"
                        else -> "No card has a complete estimate yet."
                    }, Modifier.padding(horizontal = 16.dp).testTag("purchaseSummary").semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium)
                }
                items(comparison.estimates, key = { "estimate-" + it.ref.toString() }) { estimate ->
                    EstimateCard(estimate, state.input.currency, state.offerRoutes, state.cards.firstOrNull { it.ref == estimate.ref },
                        onOpenOffer, onUnitValue)
                }
                item {
                    Text("Estimates only: they use the card terms and offers stored on this phone and are not posted savings.",
                        Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Inputs(state: PurchaseUiState, onMerchant: (String) -> Unit, onAmount: (String) -> Unit, onCategory: (String?) -> Unit,
                   onCurrency: (String) -> Unit, onChannel: (PurchaseChannel?) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val amountError = state.errors[PurchaseField.AMOUNT]
        val amountFocus = remember { FocusRequester() }
        // A new error moves focus to the field it belongs to, so a screen reader announces it there.
        LaunchedEffect(amountError != null) { if (amountError != null) amountFocus.requestFocus() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(state.input.amount, onAmount, label = { Text("Amount") }, singleLine = true, isError = amountError != null,
                supportingText = amountError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f).focusRequester(amountFocus).testTag("purchaseAmount"))
            Choice("Currency", state.input.currency, state.currencies.map { it to it }, { onCurrency(it!!) }, Modifier.weight(1f).testTag("purchaseCurrency"))
        }
        OutlinedTextField(state.input.merchant, onMerchant, label = { Text("Merchant (optional, for offers)") }, singleLine = true,
            isError = state.errors[PurchaseField.MERCHANT] != null, supportingText = state.errors[PurchaseField.MERCHANT]?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth().testTag("purchaseMerchant"))
        Choice("Category", state.categories.firstOrNull { it.id == state.input.category }?.name ?: "Not chosen",
            listOf<Pair<String?, String>>(null to "Not chosen") + state.categories.map { it.id to it.name }, onCategory,
            Modifier.fillMaxWidth().testTag("purchaseCategory"))
        Text("Where", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "Not sure", PurchaseChannel.IN_PERSON to "In person", PurchaseChannel.ONLINE to "Online",
                PurchaseChannel.ISSUER_TRAVEL_PORTAL to "Card travel site").forEach { (channel, label) ->
                FilterChip(selected = state.input.channel == channel, onClick = { onChannel(channel) }, label = { Text(label) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(label: String, shown: String, options: List<Pair<T, String>>, onPick: (T) -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(shown, {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { onPick(value); expanded = false }) }
        }
    }
}

@Composable
private fun Requests(requests: Set<MissingInput>) {
    val asks = requests.mapNotNull {
        when (it) {
            MissingInput.CATEGORY -> "Choose a category for category bonuses."
            MissingInput.CHANNEL -> "Say where you are buying for channel-only rates."
            MissingInput.UNIT_VALUE -> "Set what a point or mile is worth to value points cards."
            MissingInput.CAP_USAGE -> "Some caps assume nothing spent yet this period."
            MissingInput.OFFER_PROGRESS -> "Earlier spending toward an offer is unknown."
            else -> null
        }
    }
    if (asks.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp).testTag("purchaseRequests")) { asks.forEach { Text(it) } }
}

@Composable
private fun EstimateCard(estimate: CardEstimate, currency: String, routes: Map<Pair<OwnedCardRef, String>, OfferRoute>, row: OwnedCardRow?,
                         onOpenOffer: (OfferRoute) -> Unit, onUnitValue: (OwnedCardRef, String, (String?) -> Unit) -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("purchaseEstimate")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(estimate.label, style = MaterialTheme.typography.titleSmall)
            val status = when (estimate.status) {
                EstimateStatus.CONFIRMED -> "Confirmed estimate"
                EstimateStatus.CONDITIONAL -> "Depends on conditions below"
                EstimateStatus.INCOMPLETE -> "Needs more information"
            }
            val value = estimate.confirmedValue?.let { "$currency ${it.toPlainString()}" } ?: "No estimate"
            val possible = estimate.possibleValue?.takeIf { it != estimate.confirmedValue }?.let { ", up to $currency ${it.toPlainString()} if conditions hold" } ?: ""
            Text("$value$possible" + if (estimate.tied) " (tie)" else "", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { contentDescription = "${estimate.label}: $status. $value$possible" })
            Text(status, style = MaterialTheme.typography.bodySmall)
            estimate.termsReviewedOn?.let { Text("Card terms reviewed on $it", style = MaterialTheme.typography.bodySmall) }
            estimate.components.forEach { c ->
                val money = c.value?.let { " ($currency ${it.toPlainString()})" } ?: ""
                Text("${if (c.confirmed) "" else "May apply: "}${c.description}$money", style = MaterialTheme.typography.bodySmall)
                c.confirmedEpochMs?.let { at ->
                    Text("Issuer state last confirmed ${CONFIRMED_AT.format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()))}",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (c.kind == ComponentKind.OFFER && c.offerId != null) {
                    routes[estimate.ref to c.offerId]?.let { route ->
                        TextButton(onClick = { onOpenOffer(route) }) { Text("Open this offer") }
                    }
                }
            }
            estimate.assumptions.forEach { Text("Note: $it", style = MaterialTheme.typography.bodySmall) }
            estimate.excludedOffers.forEach { Text("Not counted: $it", style = MaterialTheme.typography.bodySmall) }
            if (MissingInput.UNIT_VALUE in estimate.missing || row?.earnsUnits == true) UnitValueEditor(estimate, row?.unitValue, currency, onUnitValue)
            if (MissingInput.CARD_RULES in estimate.missing) Text("The library has no reviewed rules for this card yet.", style = MaterialTheme.typography.bodySmall)
            if (MissingInput.CURRENCY_MATCH in estimate.missing) Text("This card earns in another currency; MileStone does not convert.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun UnitValueEditor(estimate: CardEstimate, saved: java.math.BigDecimal?, currency: String,
                            onUnitValue: (OwnedCardRef, String, (String?) -> Unit) -> Unit) {
    var text by rememberSaveable(estimate.ref.toString(), saved?.toPlainString()) { mutableStateOf(saved?.toPlainString().orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(error) { if (error != null) focus.requestFocus() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(text, { text = it.take(PurchaseViewModel.MAX_TYPED) }, label = { Text("$currency value of one point or mile, e.g. 0.015") },
            singleLine = true, isError = error != null, supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f).focusRequester(focus).testTag("purchaseUnitValue"))
        TextButton(onClick = { onUnitValue(estimate.ref, text) { error = it } }) { Text("Save") }
    }
}

private val CONFIRMED_AT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
