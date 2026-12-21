package com.bendourthe.milestone.ui.offers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.search.SearchReveal
import com.bendourthe.milestone.ui.search.SearchValidation
import com.bendourthe.milestone.ui.benefits.BenefitsHeader
import com.bendourthe.milestone.ui.components.compactTerms

@Composable
fun OfferDetailsScreen(viewModel: OffersViewModel, card: CardKey?, offerId: String, sourceVersion: String?, onBack: () -> Unit,
                       reveal: SearchReveal? = null, validateReveal: (suspend (SearchReveal) -> SearchValidation)? = null,
                       onRevealInvalid: (SearchValidation) -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val programs = (state as? OffersUiState.Ready)?.programs.orEmpty()
    val row = OffersBrowsing.rows(programs).singleOrNull {
        it.offer.card == card && it.offer.id == offerId && it.offer.sourceVersion == sourceVersion && it.offer.isCurrentAdded()
    }
    LaunchedEffect(reveal, state, row?.offer) {
        val request = reveal
        if (request != null && !request.invalidated && state != OffersUiState.Loading) {
            val result = validateReveal?.invoke(request) ?: SearchValidation.READ_ERROR
            if (result == SearchValidation.CURRENT) request.complete() else onRevealInvalid(result)
        }
    }
    Scaffold(topBar = { BenefitsHeader("Offer details", showMark = false, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
    }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("offerDetails"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (row == null) item {
                Text(if (state == OffersUiState.Loading) "Loading stored offer" else "This offer changed or is no longer available")
            } else {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                        Text(row.offer.merchant, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        Text(row.offer.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                    }
                }
                item { OfferCardContext(row.offer, row.program, row.card.card, row.card.title) }
                // The details screen opens only an offer currently added to this card (isCurrentAdded).
                item { Text("Added to card", style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag("offerStatus")) }
                // Owner rule 2026-12-20: every offer shows an Offer details section and a Terms and conditions section.
                item { Text("Offer details", style = MaterialTheme.typography.titleMedium) }
                item { Text(row.offer.description?.takeIf(String::isNotBlank)?.let(::compactTerms) ?: offerDetailsMissing(row.program.displayName),
                    modifier = Modifier.testTag("offerDescription")) }
                item { Text("Terms and conditions", style = MaterialTheme.typography.titleMedium) }
                // Terms are plain text: no links and no markup are rendered.
                item { Text(row.offer.terms?.takeIf(String::isNotBlank)?.let(::compactTerms) ?: offerTermsMissing(row.program.displayName),
                    modifier = Modifier.testTag("offerTerms")) }
            }
        }
    }
}

/** The issuer's list gave no description for this offer. */
internal fun offerDetailsMissing(issuer: String) =
    "MileStone could not read this offer's details. See the offer on the ${issuer.ifBlank { "issuer's" }} site."

/** The reader found no terms in the offer it read; the issuer may still show them with the offer. */
internal fun offerTermsMissing(issuer: String) =
    "MileStone could not read this offer's terms. See the offer on the ${issuer.ifBlank { "issuer's" }} site."
