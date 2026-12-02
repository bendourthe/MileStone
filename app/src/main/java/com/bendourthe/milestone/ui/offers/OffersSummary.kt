package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.benefits.CardArtwork
import com.bendourthe.milestone.ui.components.ProgramBadge

@Composable
internal fun OffersSummary(programs: List<OffersProgramUi>, onMatch: (OfferSourceKey) -> Unit, allowExpand: Boolean = true, inList: Boolean = false) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var matching by remember { mutableStateOf(false) }
    val cards = programs.flatMap { it.cards }
    val pending = programs.flatMap { it.pending }
    val offerCount = cards.sumOf { card -> card.snapshot.offers.count { OffersBrowsing.isCurrent(it) && it.enrollment == OfferEnrollment.ADDED } }
    val summaryModifier = Modifier.fillMaxWidth().padding(horizontal = if (inList) 0.dp else 16.dp, vertical = 8.dp).testTag("offersSummary")
    OutlinedCard(if (allowExpand) summaryModifier.clickable(role = Role.Button) { expanded = !expanded }.semantics {
        stateDescription = if (expanded) "Expanded" else "Collapsed"
    } else summaryModifier) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Offers Dashboard", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (allowExpand) TextButton(onClick = { expanded = !expanded }, Modifier.testTag("offersSummaryToggle")) {
                Text(if (expanded) "Hide details" else "Show details")
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OfferSummaryMetric(programs.size, "Programs", Icons.Filled.AccountBalance,
                Modifier.weight(1f).fillMaxHeight().testTag("offersSummaryPrograms"))
            OfferSummaryMetric(cards.size, "Cards", Icons.Filled.CreditCard,
                Modifier.weight(1f).fillMaxHeight().testTag("offersSummaryCards"))
            OfferSummaryMetric(offerCount, "Offers", Icons.Filled.LocalOffer,
                Modifier.weight(1f).fillMaxHeight().testTag("offersSummaryOffers"))
        }
        if (pending.isNotEmpty()) Box(Modifier.padding(horizontal = 4.dp)) {
            TextButton(onClick = { if (pending.size == 1) onMatch(pending.single().key) else matching = true },
                modifier = Modifier.testTag("matchOfferCards")) { Text("Match cards to load offers (${pending.size})") }
            DropdownMenu(expanded = matching, onDismissRequest = { matching = false }) {
                pending.forEach { source ->
                    DropdownMenuItem(text = { Text(source.label ?: "Card details unavailable") },
                        onClick = { matching = false; onMatch(source.key) })
                }
            }
        }
        if (expanded && allowExpand) Column(Modifier.fillMaxWidth().testTag("offersCards").semantics(mergeDescendants = true) {}) {
            programs.forEach { group ->
                run {
                    ElevatedCard(onClick = { expanded = !expanded },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("offersProgram_${group.program.programId}")) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            ProgramBadge(group.program.monogram, group.program.logoKey, group.program.brandColorArgb, size = 40.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(group.program.displayName, style = MaterialTheme.typography.titleMedium)
                                val count = group.cards.sumOf { card -> card.snapshot.offers.count { OffersBrowsing.isCurrent(it) && it.enrollment == OfferEnrollment.ADDED } }
                                Text("${group.cards.size} cards | $count offers", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                group.cards.forEach { card ->
                    val count = card.snapshot.offers.count { OffersBrowsing.isCurrent(it) && it.enrollment == OfferEnrollment.ADDED }
                    ListItem(
                        leadingContent = { CardArtwork(card.card.key.programId, card.card.name, Modifier.width(56.dp)) },
                        headlineContent = { Text(card.title) },
                        supportingContent = {
                            Text(group.program.displayName + (card.card.lastDigits?.let { " \u00B7 Ending $it" } ?: ""))
                        },
                        trailingContent = { Text("$count offers", style = MaterialTheme.typography.headlineSmall.copy(
                            fontSize = MaterialTheme.typography.headlineSmall.fontSize * 0.75f,
                            lineHeight = MaterialTheme.typography.headlineSmall.lineHeight * 0.75f),
                            modifier = Modifier.testTag("offersAddedCount_${card.card.key.programId}_${card.card.key.cardId}")) },
                        modifier = Modifier.clickable(role = Role.Button) { expanded = !expanded }.testTag("offersCard_${card.card.key.programId}_${card.card.key.cardId}"),
                    )
                }
            }
        }
    }
}


@Composable
private fun OfferSummaryMetric(value: Int, label: String, icon: ImageVector, modifier: Modifier) {
    Surface(modifier.semantics(mergeDescendants = true) {}, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
