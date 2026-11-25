package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.*

@Composable
internal fun StoredOffersBrowser(programs: List<OffersProgramUi>, onOpen: (MerchantOffer) -> Unit, modifier: Modifier = Modifier) {
    var grouping by rememberSaveable { mutableStateOf(OfferGrouping.CARD) }
    val queries = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf("", "", "") }
    val filters = rememberSaveable(saver = listSaver<SnapshotStateList<OfferFilter>, Int>(
        save = { it.map { filter -> filter.ordinal } }, restore = { it.map { index -> OfferFilter.entries[index] }.toMutableStateList() })) { mutableStateListOf(OfferFilter.ALL, OfferFilter.ALL, OfferFilter.ALL) }
    val cardList = rememberLazyListState()
    val merchantList = rememberLazyListState()
    val categoryList = rememberLazyListState()
    val list = when (grouping) { OfferGrouping.CARD -> cardList; OfferGrouping.MERCHANT -> merchantList; OfferGrouping.CATEGORY -> categoryList }
    val query = queries[grouping.ordinal]
    val filter = filters[grouping.ordinal]
    val rows = remember(programs) { OffersBrowsing.rows(programs) }
    val groups = remember(rows, grouping, query, filter) { OffersBrowsing.groups(rows, grouping, query, filter) }
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(query, { queries[grouping.ordinal] = it.take(256); list.requestScrollToItem(0) }, label = { Text("Search stored offers") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("offersQuery"))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OfferChoice(grouping.label, OfferGrouping.entries.map { it.label }, { grouping = OfferGrouping.entries[it] }, Modifier.weight(1f))
            OfferChoice(filter.label, OfferFilter.entries.map { it.label }, { filters[grouping.ordinal] = OfferFilter.entries[it]; list.requestScrollToItem(0) }, Modifier.weight(1f))
        }
        val incomplete = programs.flatMap { it.cards }.any { it.snapshot.status != OfferReadStatus.COMPLETE }
        if (incomplete) Text("Some cards have incomplete or unavailable updates. Saved offers are retained.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.fillMaxSize().testTag("storedOffers"), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("count") { Text("${groups.sumOf { it.rows.size }} stored offers", style = MaterialTheme.typography.labelLarge) }
            if (groups.isEmpty()) item("empty") { Text(if (rows.isEmpty()) "No stored offers yet" else "No offers match these filters") }
            groups.forEach { group ->
                item("header:${group.key}") { Text(group.title, style = MaterialTheme.typography.titleMedium) }
                items(group.rows, key = { it.key }) { row -> StoredOfferTile(row.offer, row.context) { onOpen(row.offer) } }
            }
        }
    }
}

@Composable
private fun OfferChoice(label: String, choices: List<String>, onSelect: (Int) -> Unit, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(label) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEachIndexed { index, text -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(index) }) }
        }
    }
}

@Composable
internal fun StoredOfferTile(offer: MerchantOffer, context: String, onOpen: () -> Unit) {
    ElevatedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth().testTag("merchantOffer")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(offer.merchant.ifBlank { "Merchant unavailable" }, style = MaterialTheme.typography.titleMedium)
            Text(offer.title, style = MaterialTheme.typography.bodyLarge)
            Text(context, style = MaterialTheme.typography.bodySmall)
            Text(OffersBrowsing.stateLabel(offer), style = MaterialTheme.typography.labelMedium)
            Text(when (offer.enrollment) {
                OfferEnrollment.UNKNOWN -> "Enrollment not checked"
                OfferEnrollment.NOT_ADDED -> "Not added"
                OfferEnrollment.ADDED -> "Added"
            }, style = MaterialTheme.typography.labelSmall)
            Text(when (offer.eligibility) {
                OfferEligibility.UNKNOWN -> "Eligibility not checked"
                OfferEligibility.ELIGIBLE -> "Eligible"
                OfferEligibility.INELIGIBLE -> "Not eligible"
            }, style = MaterialTheme.typography.labelSmall)
            offer.expiryLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
