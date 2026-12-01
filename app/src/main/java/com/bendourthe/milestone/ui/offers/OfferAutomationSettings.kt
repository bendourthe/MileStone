package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.CardKey

@Composable
internal fun OfferAutomationSettings(viewModel: OffersViewModel) {
    if (!viewModel.automationAvailable) return
    val controls by remember(viewModel) { viewModel.automationControls() }.collectAsStateWithLifecycle(initialValue = null)
    val error by viewModel.automationError.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCards by rememberSaveable { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("Automatically add offers") },
        trailingContent = { Switch(checked = controls?.enabled ?: false, onCheckedChange = null, enabled = controls != null) },
        modifier = Modifier.toggleable(value = controls?.enabled ?: false, enabled = controls != null,
            role = Role.Switch, onValueChange = { viewModel.setAutomation(it) }).testTag("offersAutomationGlobal"),
    )
    error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
    val groups = (state as? OffersUiState.Ready)?.programs.orEmpty()
    if (groups.any { it.cards.isNotEmpty() }) {
        TextButton(onClick = { showCards = !showCards }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(if (showCards) "Hide per-card settings" else "Per-card automatic adding")
        }
        if (showCards) Column(Modifier.fillMaxWidth()) {
            groups.forEach { group ->
                group.cards.forEach { card ->
                    CardOfferSetting(viewModel, card.card.key, card.title,
                        group.program.displayName + (card.card.lastDigits?.let { " | Ending $it" } ?: ""))
                }
            }
        }
    }
}

@Composable
private fun CardOfferSetting(viewModel: OffersViewModel, key: CardKey, title: String, context: String) {
    val controls by remember(viewModel, key) { viewModel.automationControls(key) }.collectAsStateWithLifecycle(initialValue = null)
    ListItem(headlineContent = { Text(title) }, supportingContent = { Text(context) },
        trailingContent = { Switch(checked = controls?.cardEnabled ?: false, onCheckedChange = null, enabled = controls != null) },
        modifier = Modifier.toggleable(value = controls?.cardEnabled ?: false, enabled = controls != null,
            role = Role.Switch, onValueChange = { viewModel.setAutomation(it, key) }).testTag("offersAutomationCard_${key.programId}_${key.cardId}"))
}
