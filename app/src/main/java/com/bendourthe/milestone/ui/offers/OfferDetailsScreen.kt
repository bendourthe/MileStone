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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.search.SearchReveal
import com.bendourthe.milestone.ui.search.SearchValidation
import com.bendourthe.milestone.ui.benefits.BenefitsHeader

@Composable
fun OfferDetailsScreen(viewModel: OffersViewModel, card: CardKey?, offerId: String, sourceVersion: String?, onBack: () -> Unit,
                       reveal: SearchReveal? = null, validateReveal: (suspend (SearchReveal) -> SearchValidation)? = null,
                       onRevealInvalid: (SearchValidation) -> Unit = {}) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val programs = (state as? OffersUiState.Ready)?.programs.orEmpty()
    val row = OffersBrowsing.rows(programs).singleOrNull {
        it.offer.card == card && it.offer.id == offerId && it.offer.sourceVersion == sourceVersion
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
                item { Text(row.context, style = MaterialTheme.typography.bodyMedium) }
                item { Text(row.offer.merchant, style = MaterialTheme.typography.titleLarge) }
                item { Text(row.offer.title, style = MaterialTheme.typography.titleMedium) }
                item { Text(OffersBrowsing.stateLabel(row.offer), style = MaterialTheme.typography.labelLarge) }
                if (!row.offer.sourceFresh || row.card.snapshot.status != OfferReadStatus.COMPLETE) item {
                    Text("This is saved information. The latest issuer update is incomplete or unavailable.")
                }
                row.offer.description?.let { description -> item { Text(description) } }
                row.offer.expiryLabel?.let { expiry -> item { Text(expiry) } }
                item { Text(row.offer.category ?: "Unclassified", style = MaterialTheme.typography.bodySmall) }
                item { Text(when (row.offer.eligibility) {
                    OfferEligibility.UNKNOWN -> "Eligibility not checked"
                    OfferEligibility.ELIGIBLE -> "Eligible"
                    OfferEligibility.INELIGIBLE -> "Not eligible"
                }) }
                item { Text(when (row.offer.enrollment) {
                    OfferEnrollment.UNKNOWN -> "Enrollment not checked"
                    OfferEnrollment.NOT_ADDED -> "Not added"
                    OfferEnrollment.ADDED -> "Added"
                }) }
                val history = row.card.snapshot.additionHistory.filter { it.offerId == offerId }
                if (history.isNotEmpty()) item { Text("Confirmed addition history is retained", style = MaterialTheme.typography.bodySmall) }
                item { Text("Terms", style = MaterialTheme.typography.titleMedium) }
                item { Text(row.offer.terms ?: "Terms have not been read. Check the issuer before using this offer.") }
            }
        }
    }
}
