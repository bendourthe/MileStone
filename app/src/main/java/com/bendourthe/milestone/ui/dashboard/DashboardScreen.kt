package com.bendourthe.milestone.ui.dashboard

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FilterAlt
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.ui.components.PageRefreshAction
import com.bendourthe.milestone.ui.components.PageRefreshConfirmation
import com.bendourthe.milestone.ui.components.PageRefreshWorkload
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.bendourthe.milestone.ui.components.CollapsibleSectionHeader
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.domain.SortMode
import com.bendourthe.milestone.ui.MileStoneMark
import com.bendourthe.milestone.ui.theme.HeaderTeal
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onAddProgram: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    tileMenuItems: @Composable (tile: TileUiState, closeMenu: () -> Unit) -> Unit = { _, _ -> },
    benefitsPrograms: Set<String> = emptySet(),
    onOpenBenefits: (programId: String) -> Unit = {},
    onSignIn: (programId: String) -> Unit = {},
    /** "Approve sign-in" on a tile: one tap that starts one sign-in allowed to send an app approval (ADR-0012). */
    onApproveSignIn: (programId: String) -> Unit = {},
    onCancelApproval: (programId: String) -> Unit = {},
    /** Continue in a tile's Retry dialog (ADR-0012, D7). */
    onRetry: (programId: String, action: RetryAction) -> Unit = { _, _ -> },
    onSearch: (() -> Unit)? = null,
    refreshCardCount: Int? = null,
    refreshingPage: Boolean = false,
    reveal: com.bendourthe.milestone.ui.search.SearchReveal? = null,
    validateReveal: suspend (com.bendourthe.milestone.ui.search.SearchReveal) -> com.bendourthe.milestone.ui.search.SearchValidation = { com.bendourthe.milestone.ui.search.SearchValidation.UNAVAILABLE },
    onRevealInvalid: (com.bendourthe.milestone.ui.search.SearchValidation) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmPullRefresh by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var filterCategory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val busy = refreshingPage || state.isRefreshing
    val refreshProgress by viewModel.refreshProgress.collectAsStateWithLifecycle()
    val visibleState = if (filterCategory == null) state else state.copy(tiles = state.tiles.filter { it.categoryLabel == filterCategory })
    LaunchedEffect(reveal) { if (reveal != null) filterCategory = null }
    LaunchedEffect(reveal, state.isLoading, state.tiles) {
        val request = reveal
        val target = request?.target as? com.bendourthe.milestone.domain.SearchTarget.ProgramTarget
        if (request != null && target != null && !request.consumed && !request.invalidated && !state.isLoading && state.tiles.none { it.programId == target.programId })
            onRevealInvalid(com.bendourthe.milestone.ui.search.SearchValidation.UNAVAILABLE)
    }
    LaunchedEffect(reveal) {
        if (reveal != null) {
            kotlinx.coroutines.delay(10_000)
            if (!reveal.consumed && !reveal.invalidated) onRevealInvalid(com.bendourthe.milestone.ui.search.SearchValidation.READ_ERROR)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long) }
    }

    Scaffold(
        topBar = {
          Column {
            com.bendourthe.milestone.ui.components.MileStoneHeader(
                title = "Programs", brand = true,
                actions = {
                    PageRefreshAction(RefreshPage.PROGRAMS, busy, state.canRefresh, onStop = { viewModel.stopPage(RefreshPage.PROGRAMS) }) { confirmPullRefresh = true }
                    Box {
                        IconButton(onClick = { filterOpen = true }, modifier = Modifier.semantics { stateDescription = filterCategory ?: "All programs" }) {
                            Icon(Icons.Filled.FilterAlt, contentDescription = "Filter programs")
                        }
                        DropdownMenu(expanded = filterOpen, onDismissRequest = { filterOpen = false }) {
                            (listOf<String?>(null) + state.tiles.map { it.categoryLabel }.filter { it.isNotBlank() }.distinct().sorted()).forEach { category ->
                                DropdownMenuItem(text = { Text(category ?: "All programs") },
                                    trailingIcon = { if (category == filterCategory) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                                    onClick = { filterCategory = category; filterOpen = false })
                            }
                        }
                    }
                    SortMenu(state.sortMode, viewModel::setSortMode)
                    onSearch?.let { com.bendourthe.milestone.ui.search.SearchAction(it) }
                },
            )
            if (busy) com.bendourthe.milestone.ui.components.PageRefreshProgress(refreshProgress[RefreshPage.PROGRAMS],
                state.tiles.firstOrNull { it.programId == refreshProgress[RefreshPage.PROGRAMS]?.programId }?.displayName)
          }
        },
        floatingActionButton = {
            androidx.compose.material3.FloatingActionButton(onClick = onAddProgram) { Icon(Icons.Filled.Add, contentDescription = "Add program") }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.isLoading -> Box(Modifier.fillMaxSize().padding(padding))
            state.isEmpty -> EmptyDashboard(Modifier.padding(padding))
            // Header and top-of-list pull share the same confirmation; only the header carries the work indicator.
            else -> PullToRefreshBox(
                isRefreshing = false,
                onRefresh = { if (!busy && state.canRefresh) confirmPullRefresh = true },
                modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).testTag("programsPullRefresh"),
            ) {
                TileList(visibleState, viewModel, tileMenuItems, onSignIn, benefitsPrograms, onOpenBenefits, PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 80.dp), reveal, validateReveal, onRevealInvalid, allowReorder = filterCategory == null,
                    onApproveSignIn = onApproveSignIn, onCancelApproval = onCancelApproval, onRetry = onRetry)
            }
        }
    }
    if (confirmPullRefresh) PageRefreshConfirmation(RefreshPage.PROGRAMS,
        PageRefreshWorkload(state.tiles.count { it.canSync }, refreshCardCount),
        onConfirm = { confirmPullRefresh = false; viewModel.refreshPage(RefreshPage.PROGRAMS) },
        onDismiss = { confirmPullRefresh = false })
}

@Composable
private fun SortMenu(current: SortMode, onSelect: (SortMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort programs") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(mode.label) },
                    trailingIcon = { if (mode == current) Icon(Icons.Filled.Check, contentDescription = "Selected") },
                    onClick = {
                        open = false
                        onSelect(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyDashboard(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No programs yet", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Tap + to track your points and miles in one place.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun TileList(
    state: DashboardUiState,
    viewModel: DashboardViewModel,
    tileMenuItems: @Composable (tile: TileUiState, closeMenu: () -> Unit) -> Unit,
    onSignIn: (programId: String) -> Unit,
    benefitsPrograms: Set<String>,
    onOpenBenefits: (String) -> Unit,
    contentPadding: PaddingValues,
    reveal: com.bendourthe.milestone.ui.search.SearchReveal?,
    validateReveal: suspend (com.bendourthe.milestone.ui.search.SearchReveal) -> com.bendourthe.milestone.ui.search.SearchValidation,
    onRevealInvalid: (com.bendourthe.milestone.ui.search.SearchValidation) -> Unit,
    allowReorder: Boolean = true,
    onApproveSignIn: (programId: String) -> Unit = {},
    onCancelApproval: (programId: String) -> Unit = {},
    /** Continue in a tile's Retry dialog (ADR-0012, D7). */
    onRetry: (programId: String, action: RetryAction) -> Unit = { _, _ -> },
) {
    val listState = rememberLazyListState()
    var highlightedProgram by remember(reveal) { mutableStateOf<String?>(null) }
    LaunchedEffect(highlightedProgram) {
        if (highlightedProgram != null) { kotlinx.coroutines.delay(4_000); highlightedProgram = null }
    }
    /** Category or type sections the user hid; their headers stay, their programs do not. */
    var collapsedSections by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(emptyList<String>()) }
    var observedSort by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<SortMode?>(null) }
    LaunchedEffect(state.sortMode) {
        if (observedSort != null && observedSort != state.sortMode) listState.scrollToItem(0)
        observedSort = state.sortMode
    }
    LaunchedEffect(reveal, state.tiles, state.sortMode) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
            val request = reveal ?: return@withContext
            if (request.consumed || request.invalidated) return@withContext
            val target = request.target as? com.bendourthe.milestone.domain.SearchTarget.ProgramTarget ?: return@withContext
            val result = kotlinx.coroutines.withTimeoutOrNull(10_000) {
                val validation = validateReveal(request)
                if (validation != com.bendourthe.milestone.ui.search.SearchValidation.CURRENT) { onRevealInvalid(validation); return@withTimeoutOrNull true }
                // A result inside a hidden category opens that category first.
                val hiddenTarget = state.tiles.firstOrNull { it.programId == target.programId }?.let(state::sectionOf)?.takeIf { it in collapsedSections }
                if (hiddenTarget != null) {
                    collapsedSections = collapsedSections - hiddenTarget
                    // Let the list compose the opened section before scrolling to a row inside it.
                    androidx.compose.runtime.withFrameNanos { }
                }
                var slot = 0
                var targetSlot: Int? = null
                state.tiles.forEachIndexed { index, tile ->
                    val section = state.sectionOf(tile)
                    if (section != null && state.tiles.getOrNull(index - 1)?.let(state::sectionOf) != section) slot++
                    if (section != null && section in collapsedSections) return@forEachIndexed
                    if (tile.programId == target.programId) targetSlot = slot
                    slot++
                }
                val index = targetSlot
                if (index == null) onRevealInvalid(com.bendourthe.milestone.ui.search.SearchValidation.UNAVAILABLE)
                else { listState.scrollToItem(index); highlightedProgram = target.programId; request.complete() }
                true
            }
            if (result == null) onRevealInvalid(com.bendourthe.milestone.ui.search.SearchValidation.READ_ERROR)
        }
    }
    val haptics = LocalHapticFeedback.current
    val reorderState = rememberReorderableLazyListState(listState) { from, to -> viewModel.onMove(from.index, to.index) }
    LazyColumn(state = listState, contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize().testTag("dashboardList")) {
        state.tiles.forEachIndexed { index, tile ->
            val section = state.sectionOf(tile)
            if (section != null && state.tiles.getOrNull(index - 1)?.let(state::sectionOf) != section) {
                item(key = "section:$section") {
                    val hidden = section in collapsedSections
                    CollapsibleSectionHeader(
                        section,
                        state.tiles.count { state.sectionOf(it) == section },
                        "program",
                        hidden,
                        onToggle = { collapsedSections = if (hidden) collapsedSections - section else collapsedSections + section },
                        modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp).testTag("section_$section"),
                    )
                }
            }
            if (section != null && section in collapsedSections) return@forEachIndexed
            item(key = tile.programId) {
                ReorderableItem(reorderState, key = tile.programId, enabled = (state.canReorder && allowReorder)) {
                    val moveActions = if ((state.canReorder && allowReorder)) {
                        listOfNotNull(
                            if (index > 0) CustomAccessibilityAction("Move up") { viewModel.onMove(index, index - 1); viewModel.onDragEnd(); true } else null,
                            if (index < state.tiles.lastIndex) CustomAccessibilityAction("Move down") { viewModel.onMove(index, index + 1); viewModel.onDragEnd(); true } else null,
                        )
                    } else {
                        emptyList()
                    }
                    ProgramTile(
                        tile = tile,
                        showDragHandle = (state.canReorder && allowReorder),
                        onRemove = { viewModel.remove(tile.programId) },
                        onErrorClick = { onSignIn(tile.programId) },
                        onApprove = { onApproveSignIn(tile.programId) },
                        onCancelApproval = { onCancelApproval(tile.programId) },
                        onRetry = { action -> onRetry(tile.programId, action) },
                        onOpen = if (tile.programId in benefitsPrograms) ({ onOpenBenefits(tile.programId) }) else null,
                        extraMenuItems = { close -> tileMenuItems(tile, close) },
                        modifier = Modifier
                            .then(if (highlightedProgram == tile.programId && reveal?.invalidated == false)
                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium)
                                    .testTag("searchProgramHighlight").semantics { stateDescription = "Search result" }
                                else Modifier)
                            .longPressDraggableHandle(
                                enabled = (state.canReorder && allowReorder),
                                onDragStarted = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragStopped = { viewModel.onDragEnd() },
                            )
                            .semantics { if (moveActions.isNotEmpty()) customActions = moveActions },
                    )
                }
            }
        }
    }
}
