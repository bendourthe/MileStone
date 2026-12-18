package com.bendourthe.milestone.ui.benefits

import com.bendourthe.milestone.ui.components.compactTerms
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.CardKey

/** Everything stored about one benefit, as its details screen shows it. */
data class BenefitDetailsUi(
    val item: BenefitUi,
    val cardName: String,
    val digitsLabel: String,
    val periodEnd: String?,
    val reminder: String,
    /** Stored terms, or null to show [termsNote]. */
    val terms: String? = null,
    val termsNote: String = TERMS_NOT_READ,
    /** "Details read <date>" beside stored terms. */
    val termsReadLabel: String? = null,
    /** True while the card has no stored terms, so "Load terms now" may read them. */
    val canLoadTerms: Boolean = false,
) {
    companion object { const val TERMS_NOT_READ = "Terms not read yet" }
}

sealed interface BenefitDetailsState {
    data object Loading : BenefitDetailsState
    data object Gone : BenefitDetailsState
    data class Shown(val details: BenefitDetailsUi) : BenefitDetailsState
}

/** One benefit's details, opened from a benefit row. Keys stay in memory; nothing here is logged. */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
fun BenefitDetailsScreen(viewModel: BenefitsViewModel, card: CardKey, benefitKey: String, onBack: () -> Unit,
    onLoadTerms: (() -> Unit)? = null, loadingTerms: Boolean = false) {
    val flow = remember(card, benefitKey) { viewModel.benefit(card, benefitKey) }
    val state by flow.collectAsStateWithLifecycle(initialValue = BenefitDetailsState.Loading)
    // A "Load terms now" tap, then the load seen running: a load that ends without terms can then say so.
    var loadRequested by rememberSaveable(card, benefitKey) { mutableStateOf(false) }
    var loadStarted by rememberSaveable(card, benefitKey) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(loadingTerms, loadRequested) { if (loadingTerms && loadRequested) loadStarted = true }
    val loadFailed = loadRequested && loadStarted && !loadingTerms
    Scaffold(topBar = { BenefitsHeader("Benefit details", showMark = false, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
    }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("benefitDetails"), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (val current = state) {
                BenefitDetailsState.Loading -> item { Text("Loading stored benefit") }
                BenefitDetailsState.Gone -> {
                    item { Text("This benefit is no longer listed", Modifier.testTag("benefitGone")) }
                    item { TextButton(onClick = onBack) { Text("Back") } }
                }
                is BenefitDetailsState.Shown -> details(current.details, onLoadTerms, loadingTerms, loadFailed) {
                    loadRequested = true
                    loadStarted = false
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.details(details: BenefitDetailsUi, onLoadTerms: (() -> Unit)?,
    loadingTerms: Boolean, loadFailed: Boolean, onRequested: () -> Unit) {
    val item = details.item
    item("title") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("benefitDetailsTitle"),
                textDecoration = if (item.completed) TextDecoration.LineThrough else null)
            Text(listOf(details.cardName, details.digitsLabel).filter { it.isNotBlank() }.joinToString(" \u00b7 "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item("progress") { BenefitProgress(item.progress, item.amounts, item.inlineProgressAmounts, item.key, item.missingAmountsReason) }
    if (item.completed) item("completed") { Text("Completed", style = MaterialTheme.typography.labelLarge) }
    item.period?.let { item("period") { Text("Period: $it", style = MaterialTheme.typography.bodyMedium) } }
    details.periodEnd?.let { item("periodEnd") { Text(it, style = MaterialTheme.typography.bodyMedium) } }
    item("reminder") { Text(details.reminder, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("benefitReminder")) }
    item.enrollment?.let { item("enrollment") { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("benefitDetailsEnrollment")) } }
    item.description?.let { item("description") { Text(it, style = MaterialTheme.typography.bodyMedium) } }
    item("termsHeading") { Text("Terms", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() }) }
    // Terms are plain text: no links and no markup are rendered.
    item("terms") { Text(details.terms?.let(::compactTerms) ?: details.termsNote, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("benefitTerms")) }
    details.termsReadLabel?.takeIf { details.terms != null }?.let { label ->
        item("termsRead") { Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("benefitTermsRead")) }
    }
    if (details.canLoadTerms && onLoadTerms != null) item("loadTerms") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                loadingTerms -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Loading terms", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("benefitTermsLoading"))
                }
                else -> {
                    if (loadFailed) Text("Terms could not be loaded. Try again later.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("benefitTermsFailed"))
                    OutlinedButton(onClick = { onRequested(); onLoadTerms() }, modifier = Modifier.testTag("loadTerms")) { Text("Load terms now") }
                    Text(com.bendourthe.milestone.ui.components.PAGE_REFRESH_SIGN_IN_NOTE, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
