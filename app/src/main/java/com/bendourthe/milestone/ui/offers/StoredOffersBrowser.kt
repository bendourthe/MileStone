package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.*

private class PreparedOffers(val source: List<OffersProgramUi>, val rows: List<StoredOfferRow>, val currentOnly: Boolean)
private class BrowseRequest(val prepared: PreparedOffers?, val grouping: OfferGrouping, val query: String, val filter: OfferFilter, val order: OfferSort, val flat: Boolean) {
    fun sameView(other: BrowseRequest) = grouping == other.grouping && query == other.query &&
        filter == other.filter && order == other.order && flat == other.flat
}
private class BrowseResult(val request: BrowseRequest, val groups: List<StoredOfferGroup>)

@Composable
internal fun StoredOffersBrowser(programs: List<OffersProgramUi>, onOpen: (MerchantOffer) -> Unit, modifier: Modifier = Modifier,
                                 searchRequests: Int = 0, simple: Boolean = false, emptyMessage: String = "No stored offers yet",
                                 header: (@Composable () -> Unit)? = null, sortOrder: OfferSort? = null) {
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focusedRequest by rememberSaveable { mutableIntStateOf(0) }
    var dismissedRequest by rememberSaveable { mutableIntStateOf(0) }
    var grouping by rememberSaveable { mutableStateOf(OfferGrouping.CARD) }
    var localOrder by rememberSaveable { mutableStateOf(OfferSort.ALPHABETICAL) }
    val order = sortOrder ?: localOrder
    val queries = rememberSaveable(saver = listSaver<SnapshotStateList<String>, String>(
        save = { it.toList() }, restore = { it.toMutableStateList() })) { mutableStateListOf("", "", "") }
    val filters = rememberSaveable(saver = listSaver<SnapshotStateList<OfferFilter>, Int>(
        save = { it.map { filter -> filter.ordinal } }, restore = { it.map { index -> OfferFilter.entries[index] }.toMutableStateList() })) { mutableStateListOf(OfferFilter.ALL, OfferFilter.ALL, OfferFilter.ALL) }
    val cardList = rememberLazyListState()
    val merchantList = rememberLazyListState()
    val categoryList = rememberLazyListState()
    val activeGrouping = if (simple) OfferGrouping.CARD else grouping
    val list = when (activeGrouping) { OfferGrouping.CARD -> cardList; OfferGrouping.MERCHANT -> merchantList; OfferGrouping.CATEGORY -> categoryList }
    LaunchedEffect(searchRequests) {
        if (searchRequests > focusedRequest) {
            list.scrollToItem(0)
            withFrameNanos { }
            searchFocus.requestFocus()
            keyboard?.show()
            focusedRequest = searchRequests
        }
    }
    var scrolledOrder by remember { mutableStateOf(order) }
    LaunchedEffect(order) {
        if (scrolledOrder != order) { list.requestScrollToItem(0); scrolledOrder = order }
    }
    val query = queries[activeGrouping.ordinal]
    val filter = if (simple) OfferFilter.ALL else filters[grouping.ordinal]
    val source = remember(programs) { programs }
    val prepared by produceState<PreparedOffers?>(null, source, simple) {
        value = PreparedOffers(source, OffersBrowsing.rowsInBackground(source, currentOnly = simple), simple)
    }
    val currentRows = prepared?.takeIf { it.currentOnly == simple }
    val request = remember(currentRows, activeGrouping, query, filter, order, simple) { BrowseRequest(currentRows, activeGrouping, query, filter, order, simple) }
    val result by produceState<BrowseResult?>(null, request) {
        request.prepared?.let {
            value = BrowseResult(request, OffersBrowsing.groupsInBackground(it.rows, request.grouping, request.query, request.filter, order = request.order, flat = request.flat))
        }
    }
    // Keep matching content during source replacement, but never reuse another query/filter or a withdrawn row.
    val groups = remember(result, request, source) {
        result?.takeIf { it.request.sameView(request) }?.let { previous ->
            if (previous.request.prepared?.source === source) previous.groups
            else OffersBrowsing.retainedGroups(previous.groups, source, currentOnly = simple, filter = filter)
        }
    }
    LazyColumn(modifier.fillMaxSize().testTag("storedOffers"), state = list, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!simple || searchRequests > dismissedRequest) item("query") {
            OutlinedTextField(query, { queries[activeGrouping.ordinal] = it.take(256); list.requestScrollToItem(0) },
                label = { Text("Search offers") }, singleLine = true,
                trailingIcon = { if (simple) IconButton(onClick = {
                    queries[activeGrouping.ordinal] = ""; dismissedRequest = searchRequests
                    keyboard?.hide(); list.requestScrollToItem(0)
                }) { Icon(Icons.Filled.Close, contentDescription = "Close offer search") } },
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).testTag("offersQuery"))
        }
        if (query.isBlank()) header?.let { content -> item("dashboard") { content() } }
        if (!simple) item("selectors") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OfferChoice(grouping.label, OfferGrouping.entries.map { it.label }, { grouping = OfferGrouping.entries[it] }, Modifier.weight(1f))
                OfferChoice(filter.label, OfferFilter.entries.map { it.label }, { filters[grouping.ordinal] = OfferFilter.entries[it]; list.requestScrollToItem(0) }, Modifier.weight(1f))
            }
        }
        if (groups == null) item("updating") {
            Text("Updating stored offers...", Modifier.testTag("storedOffersUpdating"))
        } else {
            item("count") {
                val count = groups.sumOf { it.rows.size }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("$count stored ${if (count == 1) "offer" else "offers"}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    if (sortOrder == null) OffersSortMenu(order, { localOrder = it; list.requestScrollToItem(0) })
                }
            }
            if (groups.isEmpty()) item("empty") { Text(if (currentRows?.rows.isNullOrEmpty()) emptyMessage else "No offers match these filters") }
            groups.forEach { group ->
                if (!simple) item("header:${group.key}") { Text(group.title, style = MaterialTheme.typography.titleMedium) }
                items(group.rows, key = { it.key + ":" + (it.offer.sourceVersion?.let { version -> "${version.length}:$version" } ?: "-") }) { row -> if (simple) OfferTile(row.offer, row.program, row.card.card, row.card.title) { onOpen(row.offer) } else StoredOfferTile(row.offer, row.context) { onOpen(row.offer) } }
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
        Column(Modifier.padding(16.dp).testTag("storedOffer_${offer.card.programId}:${offer.card.cardId}:${offer.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(offer.merchant.ifBlank { "Merchant unavailable" }, style = MaterialTheme.typography.titleMedium)
            Text(offer.title, style = MaterialTheme.typography.bodyLarge)
            Text(context, style = MaterialTheme.typography.bodySmall)
            OffersBrowsing.expiryText(offer)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
