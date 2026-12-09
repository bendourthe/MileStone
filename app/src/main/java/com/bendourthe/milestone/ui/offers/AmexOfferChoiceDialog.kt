package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.AmexEnrollmentChoices

@Composable
internal fun AmexOfferChoiceDialog(choices: AmexEnrollmentChoices,
    onSelect: (AmexEnrollmentChoices.Choice, AmexEnrollmentChoices.CardOption, Boolean) -> Unit) {
    val waiting by choices.waiting.collectAsStateWithLifecycle()
    val offer = waiting.firstOrNull() ?: return
    var later by remember(offer) { mutableStateOf(false) }
    var selected by remember(offer) { mutableStateOf(offer.cards.first()) }
    var useForAll by remember(offer) { mutableStateOf(false) }
    if (later) {
        TextButton(onClick = { later = false }) { Text("Choose cards for Amex offers (${waiting.size})") }
        return
    }
    AlertDialog(onDismissRequest = { later = true }, title = { Text("Choose a card for this offer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(offer.title, style = MaterialTheme.typography.titleMedium)
                offer.cards.forEach { card ->
                    Row(Modifier.fillMaxWidth().selectable(selected == card, role = Role.RadioButton,
                        onClick = { selected = card }).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == card, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(card.product)
                            Text("Ending ${card.key.displayDigits}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (waiting.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = useForAll, onCheckedChange = { useForAll = it })
                    Text("Use this card for remaining offers where eligible")
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSelect(offer, selected, useForAll) }) {
            Text(if (waiting.size == 1 || useForAll && waiting.all { selected in it.cards }) "Confirm" else "Next")
        } },
        dismissButton = { TextButton(onClick = { later = true }) { Text("Later") } })
}
