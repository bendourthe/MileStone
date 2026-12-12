package com.bendourthe.milestone.ui.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.ManualCard
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.ui.theme.HeaderTeal

/**
 * Browse the card library and manage manual cards (plan v0.8.0 T017). Adding a card here only stores it on this phone;
 * it never adds a program, opens a bank page or creates a sign-in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardLibraryScreen(viewModel: CardLibraryViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var addingName by rememberSaveable { mutableStateOf("") }
    var custom by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Card library") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = HeaderTeal))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding().testTag("libraryList")) {
            state.message?.let { note ->
                item {
                    Row(Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(note, Modifier.weight(1f).padding(top = 12.dp))
                        TextButton(onClick = viewModel::dismissMessage) { Text("OK") }
                    }
                }
            }
            item { Section("Your manual cards") }
            if (state.manual.isEmpty()) item { Text("None yet. Pick a card below or describe your own.", Modifier.padding(horizontal = 16.dp)) }
            items(state.manual, key = { it.card.id.value }) { row ->
                // One node for the card's name and details, so a screen reader reads them together; the buttons stay separate.
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) {}.testTag("manualCard")) {
                    Text(row.card.label, style = MaterialTheme.typography.titleSmall)
                    Text(row.detail, style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { renaming = row.card.id.value }) { Text("Rename") }
                        TextButton(onClick = { removing = row.card.id.value }) { Text("Remove") }
                    }
                }
            }
            item {
                OutlinedButton(onClick = { custom = true }, modifier = Modifier.padding(16.dp).heightIn(min = 48.dp).testTag("libraryAddCustom")) {
                    Text("Add a card that is not in the library")
                }
            }
            item { HorizontalDivider() }
            item { Section("Find a card") }
            item {
                OutlinedTextField(state.query, viewModel::setQuery, label = { Text("Bank, card, program or region") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("libraryQuery"))
            }
            item {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.country == null, onClick = { viewModel.setCountry(null) }, label = { Text("All regions") })
                    state.countries.forEach { code ->
                        FilterChip(selected = state.country == code, onClick = { viewModel.setCountry(code) }, label = { Text(code) })
                    }
                }
            }
            item {
                val shown = state.results.size
                Text(if (state.matchCount > shown) "Showing $shown of ${state.matchCount} matches; type more to narrow them." else "$shown matches",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("libraryCount"), style = MaterialTheme.typography.bodySmall)
            }
            items(state.results, key = { it.productId }) { row ->
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Add ${row.name}") {
                    adding = row.productId; addingName = row.name
                }.padding(horizontal = 16.dp, vertical = 8.dp).testTag("libraryProduct")) {
                    Text(row.name)
                    Text("${row.institution}, ${row.country}. ${row.coverage}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    adding?.let { productId ->
        LabelDialog("Add $addingName", addingName, confirm = "Add", onDismiss = { adding = null }) { label ->
            viewModel.addFromLibrary(productId, label); adding = null
        }
    }
    renaming?.let { id ->
        state.manual.firstOrNull { it.card.id.value == id }?.card?.let { card ->
            LabelDialog("Rename card", card.label, confirm = "Save", onDismiss = { renaming = null }) { label ->
                viewModel.rename(card, label); renaming = null
            }
        }
    }
    removing?.let { id ->
        state.manual.firstOrNull { it.card.id.value == id }?.card?.let { card -> RemoveDialog(card, onDismiss = { removing = null }) {
            viewModel.remove(card); removing = null
        } }
    }
    if (custom) CustomCardDialog(viewModel, onDismiss = { custom = false })
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun LabelDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var label by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        OutlinedTextField(label, { label = it.take(256) }, label = { Text("Name on this phone") }, singleLine = true,
            modifier = Modifier.testTag("libraryLabel"))
    }, confirmButton = { TextButton(onClick = { onConfirm(label) }, enabled = label.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun RemoveDialog(card: ManualCard, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Remove ${card.label}?") },
        text = { Text("This removes the card and your values for it from this phone. Connected cards and sign-ins are not affected.") },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("libraryConfirmRemove")) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep") } })
}

@Composable
private fun CustomCardDialog(viewModel: CardLibraryViewModel, onDismiss: () -> Unit) {
    var form by rememberSaveable(stateSaver = FORM_SAVER) { mutableStateOf(CustomCardForm()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val errorFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(error) { if (error != null) errorFocus.requestFocus() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Describe your card") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Everything here is labeled as your own information. Leave unknown fields empty.", style = MaterialTheme.typography.bodySmall)
            Field("Bank or provider", form.institution, "customInstitution") { form = form.copy(institution = it) }
            Field("Card name", form.product, "customProduct") { form = form.copy(product = it) }
            Field("Country code, e.g. AU (optional)", form.country, "customCountry") { form = form.copy(country = it.take(2)) }
            Field("Reward program (optional)", form.program, "customProgram") { form = form.copy(program = it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RewardUnit.entries.forEach { unit ->
                    FilterChip(selected = form.unit == unit, onClick = { form = form.copy(unit = unit) },
                        label = { Text(when (unit) { RewardUnit.POINTS -> "Points"; RewardUnit.MILES -> "Miles"; RewardUnit.CASH -> "Cash back" }) })
                }
            }
            Field("Currency code, e.g. USD", form.currency, "customCurrency") { form = form.copy(currency = it.take(3)) }
            val unitHint = if (form.unit == RewardUnit.CASH) "percent" else "per dollar"
            OutlinedTextField(form.baseRate, { form = form.copy(baseRate = it.take(256)); error = null }, label = { Text("Rate on everything ($unitHint)") },
                singleLine = true, isError = error != null, supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().focusRequester(errorFocus).testTag("customBaseRate"))
            Text("Optional bonus category", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                viewModel.categories.filter { it.id != "base" }.take(12).forEach { cat ->
                    FilterChip(selected = form.category == cat.id, onClick = { form = form.copy(category = if (form.category == cat.id) null else cat.id) },
                        label = { Text(cat.name) })
                }
            }
            if (form.category != null) Field("Bonus rate ($unitHint)", form.categoryRate, "customCategoryRate", numeric = true) { form = form.copy(categoryRate = it) }
            Field("Name on this phone (optional)", form.label, "customLabel") { form = form.copy(label = it) }
        }
    }, confirmButton = {
        TextButton(onClick = {
            // Check first: an invalid form keeps the dialog and the typed values, with the error on screen.
            error = viewModel.checkCustom(form)
            if (error == null) { viewModel.addCustom(form); onDismiss() }
        },
            enabled = form.institution.isNotBlank() && form.product.isNotBlank() && form.baseRate.isNotBlank(),
            modifier = Modifier.testTag("customSave")) { Text("Add card") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun Field(label: String, value: String, tag: String, numeric: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.take(256)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth().testTag(tag))
}

/** Saves the custom card form across configuration changes and process death. */
private val FORM_SAVER = androidx.compose.runtime.saveable.listSaver<CustomCardForm, String>(
    save = { listOf(it.label, it.institution, it.country, it.product, it.program, it.unit.name, it.currency, it.baseRate, it.category.orEmpty(), it.categoryRate) },
    restore = { v -> CustomCardForm(v[0], v[1], v[2], v[3], v[4], RewardUnit.valueOf(v[5]), v[6], v[7], v[8].ifEmpty { null }, v[9]) },
)
