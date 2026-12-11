package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.benefits.CardArtwork
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun ExpandableOfferTile(offer: MerchantOffer, program: Program?, card: Card, cardTitle: String) {
    var expanded by rememberSaveable(offer.card, offer.id, offer.sourceVersion) { mutableStateOf(false) }
    OutlinedCard(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag("expandableOffer_${offer.card.cardId}_${offer.id}")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Text(offer.merchant, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(offer.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End, maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            }
            OfferCardContext(offer, program, card, cardTitle)
            Text(if (expanded) "Hide details" else "Show details", style = MaterialTheme.typography.labelMedium)
            if (expanded) {
                offer.description?.takeIf(String::isNotBlank)?.let { Text(it) }
                offer.terms?.takeIf(String::isNotBlank)?.let {
                    Text("Terms and conditions", style = MaterialTheme.typography.titleSmall)
                    Text(it)
                }
            }
        }
    }
}

@Composable
internal fun OfferCardContext(offer: MerchantOffer, program: Program?, card: Card, cardTitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CardArtwork(offer.card.programId, card.name, Modifier.width(64.dp).testTag("offerCardImage:${offer.id}"))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Text(program?.displayName.orEmpty() + (card.lastDigits?.let { " \u00B7 Ending $it" } ?: ""),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OffersBrowsing.expiryText(offer)?.let { Text(it, Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End) }
            }
            Text(cardTitle, style = MaterialTheme.typography.bodyMedium)

        }
    }
}

/** Canonical read-only offer tile reused inside Benefits Category mode; opens the exact offer details route. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryOfferTile(
    offer: MerchantOffer,
    statusLabel: String,
    expiryText: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = "Open ${offer.merchant.ifBlank { offer.title }} offer details"
    ElevatedCard(
        onClick = onOpen,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("categoryOffer_${offer.card.programId}_${offer.card.cardId}_${offer.id}")
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = label) { onOpen(); true }
            },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                offer.merchant.ifBlank { "Merchant unavailable" },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(offer.title, style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = Color.Transparent,
                ) {
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                expiryText?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            offer.description?.takeIf(String::isNotBlank)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
