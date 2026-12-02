package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.bendourthe.milestone.domain.CardKey

@Composable
internal fun OfferCardMatchDialog(state: OfferCardMatchState.Open, onDismiss: () -> Unit, onConfirm: (CardKey) -> Unit) {
    var selected by remember(state.source.key, state.source.generation) { mutableStateOf<CardKey?>(null) }
    val hasContext = !state.source.label.isNullOrBlank() || state.source.lastDigits != null
    AlertDialog(modifier = Modifier.testTag("offerCardMatchDialog"),
        onDismissRequest = { if (!state.busy) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !state.busy, dismissOnClickOutside = !state.busy),
        title = { Text("Match Offers card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.source.label?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                state.source.lastDigits?.let { Text("Issuer card ending $it") }
                Text("Choose the MileStone card shown on the issuer's Offers page. Once matched, automatic adding follows your Offers settings.")
                when {
                    state.loading -> Text("Loading available cards")
                    !hasContext -> Text("Card details are unavailable. Refresh offers before matching this card.")
                    state.candidates.isEmpty() -> Text("No stored card is available through this sign-in. Update its cards before matching.")
                    else -> LazyColumn(Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(state.candidates, key = { it.card.key.cardId }) { candidate ->
                            Row(Modifier.fillMaxWidth().testTag("matchCandidate_${candidate.card.key.cardId}")
                                .selectable(selected == candidate.card.key, enabled = !state.busy, role = Role.RadioButton,
                                    onClick = { selected = candidate.card.key }).padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selected == candidate.card.key, onClick = null, enabled = !state.busy)
                                Column(Modifier.weight(1f)) {
                                    Text(candidate.title, style = MaterialTheme.typography.bodyLarge)
                                    candidate.card.lastDigits?.let { Text("Ending $it", style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(modifier = Modifier.testTag("confirmOfferCardMatch"),
                enabled = hasContext && !state.loading && !state.busy && state.candidates.any { it.card.key == selected },
                onClick = { selected?.let(onConfirm) }) { Text(if (state.busy) "Confirming..." else "Confirm card") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text("Not now") } },
    )
}
