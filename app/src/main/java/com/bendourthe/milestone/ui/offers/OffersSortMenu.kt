package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

@Composable
internal fun OffersSortMenu(order: OfferSort, onSelect: (OfferSort) -> Unit, allowCard: Boolean = true, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled, modifier = Modifier.testTag("offersSort").semantics { stateDescription = order.label }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort offers")
        }
        DropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            OfferSort.entries.filter { allowCard || it != OfferSort.CARD }.forEach { choice ->
                DropdownMenuItem(text = { Text(choice.label) }, onClick = { open = false; onSelect(choice) },
                    trailingIcon = { if (choice == order) Icon(Icons.Filled.Check, contentDescription = "Selected") })
            }
        }
    }
}
