package com.bendourthe.milestone.ui.benefits

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.bendourthe.milestone.sync.background.AndroidReminderNotifier
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.BenefitsGroupingMode
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.MerchantOffer
import com.bendourthe.milestone.ui.MileStoneMark
import com.bendourthe.milestone.ui.theme.HeaderTeal
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.saveable.rememberSaveable
import com.bendourthe.milestone.ui.components.CollapsibleSectionHeader
import com.bendourthe.milestone.domain.CardSegment
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.ui.components.PageRefreshAction
import com.bendourthe.milestone.ui.components.PageRefreshConfirmation
import com.bendourthe.milestone.ui.components.PageRefreshWorkload

/**
 * The header band the dashboard uses, with this screen's title. The centered mark shows only on the tab itself:
 * a card page's title (card name and digits) is long enough to run under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BenefitsHeader(title: String, showMark: Boolean = true, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}, navigationIcon: @Composable () -> Unit = {}) {
    com.bendourthe.milestone.ui.components.MileStoneHeader(title, brand = showMark, actions = actions, navigationIcon = navigationIcon)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenefitsScreen(
    viewModel: BenefitsViewModel,
    onOpenCard: (CardKey) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    programId: String? = null,
    onOpenProgram: (String) -> Unit = {},
    onBackToPrograms: () -> Unit = {},
    onSearch: (() -> Unit)? = null,
    onRefresh: ((com.bendourthe.milestone.sync.RefreshTarget) -> Unit)? = null,
    isRefreshing: Boolean = false,
    onStopRefresh: (() -> Unit)? = null,
    refreshProgress: com.bendourthe.milestone.sync.RefreshProgress? = null,
    /** Issuer sign-ins (ADR-0009), opened from the top bar of a segmented program's page; null hides the button. */
    connections: ConnectionsViewModel? = null,
    /** Opens the site for a newly added sign-in of a program, in its own profile. */
    onAddSignIn: (programId: String, connectionId: String) -> Unit = { _, _ -> },
    /** Opens an exact merchant offer detail route from Category mode. */
    onOpenOffer: (MerchantOffer) -> Unit = {},
    /** Opens one benefit's details from Category mode. */
    onOpenBenefit: ((CardKey, String) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val groupingMode by viewModel.groupingMode.collectAsStateWithLifecycle()
    val groupingError by viewModel.groupingSettingsError.collectAsStateWithLifecycle()
    val categoryState by viewModel.categoryOverview.collectAsStateWithLifecycle()
    var confirmRefresh by rememberSaveable { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var selectedFilter by rememberSaveable(programId) { mutableStateOf<String?>(null) }
    var mostBenefits by rememberSaveable { mutableStateOf(false) }
    var collapsedCategories by rememberSaveable { mutableStateOf(BenefitsOverviewCategory.defaultCollapsedKeys.toList()) }
    var collapsedCards by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val programListState = rememberLazyListState()
    val categoryListState = rememberLazyListState()
    val cardsState = state as? BenefitsUiState.Cards
    val canRefresh = onRefresh != null && cardsState?.programs?.isNotEmpty() == true
    val displayed = remember(state, selectedFilter, mostBenefits, programId) {
        cardsState?.let { current ->
            val totals = current.tiles.groupBy { it.key.programId }.mapValues { (_, rows) -> rows.sumOf { it.benefitCount } }
            val institutions = current.programs.filter { programId != null || selectedFilter == null || it.programId == selectedFilter }
            val tiles = current.tiles.filter { programId == null || selectedFilter == null || it.key.cardId == selectedFilter }
            current.copy(
                programs = if (mostBenefits) institutions.sortedWith(compareByDescending<BenefitsProgramUi> { totals[it.programId] ?: 0 }.thenBy { it.name.lowercase(java.util.Locale.ROOT) })
                    else institutions.sortedBy { it.name.lowercase(java.util.Locale.ROOT) },
                tiles = if (mostBenefits) tiles.sortedWith(compareByDescending<CardTileUi> { it.benefitCount }.thenBy { it.displayName.lowercase(java.util.Locale.ROOT) })
                    else tiles.sortedBy { it.displayName.lowercase(java.util.Locale.ROOT) })
        } ?: state
    }
    LaunchedEffect(cardsState, programId) {
        if (cardsState != null && selectedFilter != null &&
            (if (programId == null) cardsState.programs.none { it.programId == selectedFilter }
             else cardsState.tiles.none { it.key.programId == programId && it.key.cardId == selectedFilter })) selectedFilter = null
        if (cardsState != null && collapsedCards.isNotEmpty()) {
            val activeCards = cardsState.tiles.mapTo(mutableSetOf()) { "${it.key.programId}:${it.key.cardId}" }
            val retained = collapsedCards.filter { key ->
                val suffix = key.substringAfter(':', "")
                suffix in activeCards
            }
            if (retained.size != collapsedCards.size) collapsedCards = retained
        }
    }
    LaunchedEffect(connections) { connections?.messages?.collect { snackbarHostState.showSnackbar(it) } }
    val remindersOn by viewModel.remindersEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = notificationsAllowed(context)
        onPauseOrDispose {}
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val selectedProgram = (state as? BenefitsUiState.Cards)?.programs?.firstOrNull { it.programId == programId }
    val refreshTarget = com.bendourthe.milestone.sync.RefreshTarget(programId ?: selectedFilter,
        if (programId != null && selectedFilter != null) CardKey(programId, selectedFilter!!) else null)
    val refreshCards = cardsState?.tiles.orEmpty().filter {
        (refreshTarget.programId == null || it.key.programId == refreshTarget.programId) && (refreshTarget.card == null || it.key == refreshTarget.card)
    }
    val refreshLabel = refreshTarget.card?.let { card -> refreshCards.firstOrNull { it.key == card }?.displayName }
        ?: cardsState?.programs?.firstOrNull { it.programId == refreshTarget.programId }?.name
    Scaffold(topBar = { Column { BenefitsHeader(if (programId == null) "Benefits" else selectedProgram?.name ?: "Card benefits", showMark = programId == null, actions = {
        PageRefreshAction(RefreshPage.BENEFITS, isRefreshing, canRefresh, onStop = onStopRefresh) { confirmRefresh = true }
        if (connections != null && selectedProgram?.signIns == true) ConnectionsAction(connections, selectedProgram, onAddSignIn)
        Box {
            IconButton(onClick = { filterOpen = true }, enabled = cardsState != null) { Icon(Icons.Filled.FilterAlt, contentDescription = "Filter benefits") }
            DropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false }) {
                DropdownMenuItem(text = { Text(if (programId == null) "All institutions" else "All cards") },
                    onClick = { selectedFilter = null; filterOpen = false }, trailingIcon = { if (selectedFilter == null) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                if (programId == null) cardsState?.programs?.forEach { institution ->
                    DropdownMenuItem(text = { Text(institution.name) }, onClick = { selectedFilter = institution.programId; filterOpen = false },
                        trailingIcon = { if (selectedFilter == institution.programId) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                } else cardsState?.tiles?.filter { it.key.programId == programId }?.forEach { card ->
                    DropdownMenuItem(text = { Column { Text(card.displayName); Text(card.digitsLabel, style = MaterialTheme.typography.bodySmall) } },
                        onClick = { selectedFilter = card.key.cardId; filterOpen = false },
                        trailingIcon = { if (selectedFilter == card.key.cardId) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                }
            }
        }
        Box {
            IconButton(onClick = { sortOpen = true }, enabled = cardsState != null) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort benefits") }
            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                listOf(false to "Alphabetical", true to "Most benefits").forEach { (value, label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = { mostBenefits = value; sortOpen = false },
                        trailingIcon = { if (mostBenefits == value) Icon(Icons.Filled.Check, contentDescription = "Selected") })
                }
            }
        }
        onSearch?.let { com.bendourthe.milestone.ui.search.SearchAction(it) }
    }) {
        if (programId != null) IconButton(onClick = onBackToPrograms) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to institutions")
        }
    }
        if (isRefreshing) com.bendourthe.milestone.ui.components.PageRefreshProgress(refreshProgress,
            cardsState?.programs?.firstOrNull { it.programId == refreshProgress?.programId }?.name,
            cardsState?.tiles?.firstOrNull { it.key == refreshProgress?.card }?.displayName,
            page = com.bendourthe.milestone.sync.RefreshPage.BENEFITS)
    } }, snackbarHost = { SnackbarHost(snackbarHostState) }) { outer ->
        val showBanner = remindersOn && !allowed && (state as? BenefitsUiState.Cards)?.tiles?.isNotEmpty() == true
        Column(Modifier.fillMaxSize().padding(top = outer.calculateTopPadding())) {
            if (showBanner) {
                PermissionBanner(onAllow = {
                    val permissionMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (permissionMissing) {
                        request.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        // Below Android 13, or with the permission but the app's switch off: the system settings page.
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                })
            }
            if (programId == null && cardsState != null) {
                BenefitsGroupingSelector(
                    selectedMode = groupingMode,
                    onSelect = viewModel::setGroupingMode,
                )
                groupingError?.let { error ->
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("benefitsGroupingError"),
                    )
                }
            }
            PullToRefreshBox(isRefreshing = false, onRefresh = { if (!isRefreshing && canRefresh) confirmRefresh = true },
                modifier = Modifier.weight(1f).testTag("benefitsPullRefresh")) {
                if (programId == null && cardsState != null && groupingMode == BenefitsGroupingMode.BY_CATEGORY) {
                    BenefitsCategoryBody(
                        state = categoryState,
                        listState = categoryListState,
                        collapsedCategories = collapsedCategories.toSet(),
                        collapsedCards = collapsedCards.toSet(),
                        onToggleCategory = { category ->
                            val key = category.name
                            collapsedCategories = if (key in collapsedCategories) collapsedCategories - key else collapsedCategories + key
                        },
                        onToggleCard = { group ->
                            val key = group.collapseKey
                            collapsedCards = if (key in collapsedCards) collapsedCards - key else collapsedCards + key
                        },
                        onOpenCard = onOpenCard,
                        onOpenOffer = onOpenOffer,
                        onOpenBenefit = onOpenBenefit,
                        onRetry = viewModel::retryCategoryOverview,
                        padding = PaddingValues(bottom = outer.calculateBottomPadding()),
                        filterProgramId = selectedFilter,
                    )
                } else {
                    BenefitsBody(displayed, onOpenCard, PaddingValues(bottom = outer.calculateBottomPadding()), programId, onOpenProgram, programListState)
                }
            }
        }
    }
    if (confirmRefresh) PageRefreshConfirmation(RefreshPage.BENEFITS,
        PageRefreshWorkload(if (refreshTarget.programId == null) cardsState?.programs?.size ?: 0 else 1, refreshCards.size),
        onConfirm = { confirmRefresh = false; onRefresh?.invoke(refreshTarget) }, onDismiss = { confirmRefresh = false },
        scopeLabel = refreshLabel ?: PageRefreshWorkload(cardsState?.programs?.size ?: 0, refreshCards.size).summary)
}

private fun notificationsAllowed(context: Context): Boolean = AndroidReminderNotifier.notificationsAllowed(context)

/** Shown while reminders are on but the phone does not let MileStone post them; no error otherwise. */
@Composable
private fun PermissionBanner(onAllow: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("reminderPermissionBanner")) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Allow notifications to get a reminder before a card credit expires.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAllow) { Text("Allow") }
        }
    }
}

@Composable
private fun BenefitsBody(state: BenefitsUiState, onOpenCard: (CardKey) -> Unit, padding: PaddingValues,
                         programId: String?, onOpenProgram: (String) -> Unit, listState: LazyListState) {
    when (val s = state) {
        BenefitsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding))
        is BenefitsUiState.NoProgram -> Message(
            "No card benefits yet",
            "Add ${s.programNames.joinToString(" or ")} on the Programs tab to see its cards and their benefits here.",
            Modifier.padding(padding),
        )
        is BenefitsUiState.Cards -> {
            val tiles = s.tiles.filter { it.key.programId == programId }
            val program = s.programs.firstOrNull { it.programId == programId }
            // A segmented page: Personal cards, then Business cards, each section collapsible; Chase's sign-ins open
            // from the top bar (ADR-0009). With no card yet, every program shows the same message below.
            if (program?.segmented == true && tiles.isNotEmpty()) {
                var collapsed by rememberSaveable(programId) { mutableStateOf(emptyList<String>()) }
                val segments = CardSegment.entries.map { it as CardSegment? } + null
                val firstSegment = segments.first { segment -> tiles.any { it.segment == segment } }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize().testTag("benefitsList"),
                ) {
                    segments.forEach { segment ->
                        val members = tiles.filter { it.segment == segment }
                        if (members.isEmpty()) return@forEach
                        val segmentKey = segment?.name ?: "UNCLASSIFIED"
                        val hidden = segmentKey in collapsed
                        item(key = "segment:$segmentKey") {
                            val title = when (segment) { CardSegment.PERSONAL -> "Personal"; CardSegment.BUSINESS -> "Business"; null -> "Unclassified" }
                            CollapsibleSectionHeader(title, members.size, "card", hidden, onToggle = {
                                collapsed = if (hidden) collapsed - segmentKey else collapsed + segmentKey
                            }, modifier = Modifier.padding(top = if (segment == firstSegment) 0.dp else 12.dp).testTag("segment_$title"))
                        }
                        if (!hidden) items(members, key = { "${it.key.programId}/${it.key.cardId}" }) { tile -> CardTile(tile) { onOpenCard(tile.key) } }
                    }
                }
            } else if (programId != null && tiles.isEmpty()) {
                Message(
                    if (program == null) "No card benefits yet" else "Benefits appear after the next ${program.name} refresh",
                    if (program == null) "Return to Benefits to choose an institution." else "MileStone reads your cards and their benefits after it updates the ${program.name} balance.",
                    Modifier.padding(padding),
                )
            } else LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize().testTag(if (programId == null) "benefitsInstitutions" else "benefitsList"),
            ) {
                if (programId == null) items(s.programs, key = { it.programId }) { institution ->
                    BenefitsInstitutionTile(institution) { onOpenProgram(institution.programId) }
                } else items(tiles, key = { "${it.key.programId}/${it.key.cardId}" }) { tile -> CardTile(tile) { onOpenCard(tile.key) } }
            }
        }
    }
}

@Composable
private fun Message(title: String, body: String, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** One TalkBack stop per card carrying the whole tile and its open action; at least 48 dp tall. */
@Composable
private fun CardTile(tile: CardTileUi, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clearAndSetSemantics {
            contentDescription = tile.description
            role = Role.Button
            onClick(label = "Open ${tile.displayName} benefits") { onClick(); true }
        },
    ) {
        // Artwork on the left; to its right the name (with alerts), ending and count, then freshness.
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CardArtwork(tile.key.programId, tile.name, Modifier.width(72.dp), tile.brandColorArgb, tile.lastDigits)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tile.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (tile.alertCount > 0) BenefitsAlertCount(tile.alertCount, compact = true)
                }
                Text("${tile.digitsLabel} · ${tile.benefitCount} benefits", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                val footer = tile.staleNote ?: listOfNotNull(tile.completedLabel, tile.updatedLabel).joinToString(" · ")
                Text(footer, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (tile.staleNote != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                tile.classificationNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
