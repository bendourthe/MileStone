package com.bendourthe.milestone.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshProgress
import com.bendourthe.milestone.sync.offerCompletionFraction
import com.bendourthe.milestone.sync.offerCountsLabel
import com.bendourthe.milestone.sync.stageLabel

internal data class PageRefreshWorkload(val programs: Int, val cards: Int?, val newOffers: Int = 0) {
    val summary: String get() = "$programs ${if (programs == 1) "program" else "programs"}" +
        cards?.let { " and $it ${if (it == 1) "card" else "cards"}" }.orEmpty()
    fun expectedTime(page: RefreshPage): String {
        val knownCards = cards ?: 0
        val longer = programs > 1 || cards == null || knownCards > 1 || newOffers > 0 || page == RefreshPage.BENEFITS && knownCards > 0
        return if (longer) "May take several minutes"
            else "Usually a short check"
    }
}

internal fun RefreshPage.pageLabel(): String = when (this) {
    RefreshPage.PROGRAMS -> "programs"
    RefreshPage.BENEFITS -> "benefits"
    RefreshPage.OFFERS -> "offers"
}

@Composable
internal fun PageRefreshAction(page: RefreshPage, busy: Boolean, enabled: Boolean = true, onStop: (() -> Unit)? = null, onRequest: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        if (busy) CircularProgressIndicator(
            modifier = Modifier.size(34.dp).clearAndSetSemantics {},
            strokeWidth = 2.dp,
        )
        IconButton(onClick = if (busy) onStop ?: {} else onRequest, enabled = if (busy) onStop != null else enabled,
            modifier = Modifier.testTag("refresh${page.name}").semantics { if (busy) stateDescription = "Refreshing" }) {
            Icon(if (busy) Icons.Filled.Stop else Icons.Filled.Refresh,
                contentDescription = if (busy) "Stop refreshing ${page.pageLabel()}" else "Refresh ${page.pageLabel()}")
        }
    }
}

@Composable
internal fun PageRefreshProgress(progress: RefreshProgress?, programLabel: String? = null, cardLabel: String? = null,
    page: RefreshPage? = null) {
    val program = programLabel?.takeIf { it.isNotBlank() }
    val card = (cardLabel ?: progress?.cardLabel)?.takeIf { it.isNotBlank() }?.let { name ->
        val prefix = if (progress?.programId == "chase") "Chase" else program
        when {
            program == null || prefix == null -> name
            name.equals(prefix, ignoreCase = true) -> null
            name.startsWith("$prefix ", ignoreCase = true) -> name.drop(prefix.length).trimStart()
            else -> name
        }
    }
    val counts = progress.offerCountsLabel()
    // Off the Offers page, a card's position moves to the card row, so the stage row never wraps (Phase 3 banner).
    val position = if (page == RefreshPage.OFFERS || counts != null) null else progress?.cardPosition()
    val stage = if (counts != null) "Adding offers" else progress.stageLabel(page, withPosition = position == null)
    val end = counts ?: position?.let { "($it)" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("pageRefreshProgress"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            program?.let { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
            Text(stage, Modifier.weight(1f).testTag("refreshStage"), style = MaterialTheme.typography.labelLarge,
                textAlign = if (program == null) TextAlign.Start else TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (card != null || end != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(card.orEmpty(), Modifier.weight(1f).testTag("refreshCard"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                end?.let { Text(it, Modifier.testTag("refreshPosition"), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        val passFraction = if (page == RefreshPage.OFFERS) progress?.offerPassFraction() else null
        val offerFraction = progress.offerCompletionFraction()
        val cardCounts = if (page == RefreshPage.BENEFITS) progress?.cardCounts() else null
        val counting = if (page == RefreshPage.BENEFITS) progress?.countingPrograms() else null
        if (passFraction != null) {
            // Owner rule 2026-12-20: one bar over the whole Offers refresh, from sign-in to the rewritten list.
            LinearProgressIndicator(progress = { passFraction }, modifier = Modifier.fillMaxWidth().testTag("offerPassBar"))
            Text(offerPassLabel(passFraction), style = MaterialTheme.typography.bodySmall)
        } else if (offerFraction != null) {
            LinearProgressIndicator(progress = { offerFraction }, modifier = Modifier.fillMaxWidth())
        } else if (counting != null) {
            // No card count until every program's cards were found in this refresh, so a new card is never missed.
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("cardCountingBar"))
            Text(countingCardsLabel(counting.first, counting.second), style = MaterialTheme.typography.bodySmall)
        } else if (cardCounts != null) {
            val (checked, total) = cardCounts
            LinearProgressIndicator(progress = { (checked.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().testTag("cardProgressBar"))
            Text("$checked of $total ${if (total == 1) "card" else "cards"} checked", style = MaterialTheme.typography.bodySmall)
        } else if (progress != null && progress.totalPrograms > 1) {
            LinearProgressIndicator(progress = { progress.completedPrograms.toFloat() / progress.totalPrograms }, modifier = Modifier.fillMaxWidth())
            Text("${progress.completedPrograms} of ${progress.totalPrograms} programs checked", style = MaterialTheme.typography.bodySmall)
        } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

/** The Offers banner's share of the whole refresh, rounded down so 100% shows only at the end. */
internal fun offerPassLabel(fraction: Float) = "${(fraction.coerceIn(0f, 1f) * 100).toInt()}% done"

/** The Benefits banner before every program's cards were found. */
internal fun countingCardsLabel(counted: Int, programs: Int) =
    "Counting cards: $counted of $programs ${if (programs == 1) "program" else "programs"} done"

/** What a page refresh updates: only that page's own work (ADR-0013 page scope). */
internal fun pageRefreshUpdates(page: RefreshPage): List<String> = when (page) {
    RefreshPage.PROGRAMS -> listOf("Points, miles and cash back")
    RefreshPage.BENEFITS -> listOf("Cards, benefits and credit trackers", "Benefit terms not read yet")
    RefreshPage.OFFERS -> listOf("Cards and current offers", "New and expired offers")
}

internal const val PAGE_REFRESH_SIGN_IN_NOTE = "May sign in with your saved password"

@Composable
internal fun PageRefreshConfirmation(page: RefreshPage, workload: PageRefreshWorkload, onConfirm: () -> Unit, onDismiss: () -> Unit,
    scopeLabel: String = workload.summary) {
    val updates = pageRefreshUpdates(page)
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("pageRefreshConfirmation"),
        title = { Text("Refresh ${page.pageLabel()}?") },
        text = { if (page == RefreshPage.OFFERS) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Check supported programs for cards, add new offers if enabled, and remove expired offers.")
            updates.forEach { Text("\u2022 $it", style = MaterialTheme.typography.bodyMedium) }
            Text(PAGE_REFRESH_SIGN_IN_NOTE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Scope", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(scopeLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("refreshScope"))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Updates", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                updates.forEach { Text("\u2022 $it", style = MaterialTheme.typography.bodyMedium) }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(workload.expectedTime(page), style = MaterialTheme.typography.labelLarge)
                    Text("Verification may take longer.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(PAGE_REFRESH_SIGN_IN_NOTE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Saved data is kept if a connection fails.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirmPageRefresh")) { Text("Refresh") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

/** The user's answer to an unfinished page refresh (ADR-0013, D2). */
enum class UnfinishedRefreshChoice { CONTINUE, START_OVER, NOT_NOW }

/** Offers to continue a page refresh MileStone's process ended during; nothing contacts an issuer before a choice. */
@Composable
internal fun UnfinishedRefreshDialog(record: com.bendourthe.milestone.sync.PendingPageRefresh, onChoice: (UnfinishedRefreshChoice) -> Unit) {
    AlertDialog(onDismissRequest = { onChoice(UnfinishedRefreshChoice.NOT_NOW) }, modifier = Modifier.testTag("unfinishedRefresh"),
        title = { Text("Refresh did not finish") },
        text = { Text(record.message) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onChoice(UnfinishedRefreshChoice.START_OVER) }) { Text("Start over") }
                TextButton(onClick = { onChoice(UnfinishedRefreshChoice.CONTINUE) }, modifier = Modifier.testTag("continueRefresh")) { Text("Continue") }
            }
        },
        dismissButton = { TextButton(onClick = { onChoice(UnfinishedRefreshChoice.NOT_NOW) }) { Text("Not now") } })
}
