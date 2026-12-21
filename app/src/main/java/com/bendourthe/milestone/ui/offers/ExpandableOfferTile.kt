package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

/** An Offers page tile; a tap opens the exact offer's details screen (v0.10.0, like [CategoryOfferTile]). */
@Composable
internal fun OfferTile(offer: MerchantOffer, program: Program?, card: Card, cardTitle: String, onOpen: () -> Unit) {
    val label = "Open ${offer.merchant.ifBlank { offer.title }} offer details"
    OutlinedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth().testTag("offerTile_${offer.card.cardId}_${offer.id}")
        .semantics { role = Role.Button; onClick(label = label) { onOpen(); true } }) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Text(offer.merchant, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(offer.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            OfferCardContext(offer, program, card, cardTitle)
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
