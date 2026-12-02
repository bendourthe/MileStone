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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshProgress
import com.bendourthe.milestone.sync.RefreshPhase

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
        IconButton(onClick = if (busy) onStop ?: {} else onRequest, enabled = if (busy) onStop != null else enabled,
            modifier = Modifier.testTag("refresh${page.name}").semantics { if (busy) stateDescription = "Refreshing" }) {
            Icon(if (busy) Icons.Filled.Stop else Icons.Filled.Refresh,
                contentDescription = if (busy) "Stop refreshing ${page.pageLabel()}" else "Refresh ${page.pageLabel()}")
        }
    }
}

@Composable
internal fun PageRefreshProgress(progress: RefreshProgress?, programLabel: String? = null, cardLabel: String? = null) {
    val label = progress?.detail?.label() ?: when (progress?.phase) {
        RefreshPhase.QUEUED -> "Waiting for current card refresh"
        RefreshPhase.CONNECTING -> "Connecting"
        RefreshPhase.SIGNING_IN -> "Signing in"
        RefreshPhase.WAITING_FOR_CODE -> "Waiting for a text code"
        RefreshPhase.UPDATING_CARDS -> "Detecting cards"
        RefreshPhase.UPDATING_BENEFITS -> "Opening benefits"
        RefreshPhase.CHECKING_OFFERS -> "Checking offers"
        RefreshPhase.ADDING_OFFERS -> "Checking and adding offers"
        null -> "Refreshing"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("pageRefreshProgress"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        (cardLabel ?: progress?.cardLabel)?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        programLabel?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (progress != null && progress.totalPrograms > 1) {
            LinearProgressIndicator(progress = { progress.completedPrograms.toFloat() / progress.totalPrograms }, modifier = Modifier.fillMaxWidth())
            Text("${progress.completedPrograms} of ${progress.totalPrograms} programs checked", style = MaterialTheme.typography.bodySmall)
        } else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun PageRefreshConfirmation(page: RefreshPage, workload: PageRefreshWorkload, onConfirm: () -> Unit, onDismiss: () -> Unit,
    scopeLabel: String = workload.summary) {
    val updates = when (page) {
        RefreshPage.PROGRAMS -> listOf("Points and cards", "Benefits and trackers", "New and expired offers")
        RefreshPage.BENEFITS -> listOf("Cards, benefits and trackers", "New and expired offers")
        RefreshPage.OFFERS -> listOf("Cards and current offers", "New and expired offers")
    }
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("pageRefreshConfirmation"),
        title = { Text("Refresh ${page.pageLabel()}?") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    Text("Verification or offer additions may take longer.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("Automatic adding follows Settings. Saved data is kept if a connection fails.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } },
        confirmButton = { TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirmPageRefresh")) { Text("Refresh") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
