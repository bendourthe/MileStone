package com.bendourthe.milestone.ui

import com.bendourthe.milestone.sync.RefreshPage

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.activity.compose.LocalActivity
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.LocalOffer
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import com.bendourthe.milestone.MileStoneApplication
import com.bendourthe.milestone.domain.CardKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bendourthe.milestone.ui.benefits.BenefitsScreen
import com.bendourthe.milestone.ui.benefits.BenefitsViewModel
import com.bendourthe.milestone.ui.benefits.CardBenefitsScreen
import kotlinx.coroutines.launch
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.bendourthe.milestone.domain.SearchTarget
import com.bendourthe.milestone.ui.search.SearchValidation
import com.bendourthe.milestone.ui.search.message
import androidx.compose.runtime.remember
import androidx.navigation.NavBackStackEntry
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.sync.webview.LoginBridge
import com.bendourthe.milestone.ui.auth.SignInHost
import com.bendourthe.milestone.ui.auth.SignInMenuItems
import com.bendourthe.milestone.ui.auth.SignInViewModel
import com.bendourthe.milestone.ui.catalog.CatalogViewModel
import com.bendourthe.milestone.ui.catalog.ProgramCatalogScreen
import com.bendourthe.milestone.ui.dashboard.DashboardScreen
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import com.bendourthe.milestone.ui.dashboard.RetryAction
import com.bendourthe.milestone.ui.settings.SettingsScreen
import com.bendourthe.milestone.ui.settings.SettingsViewModel
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable
data object Dashboard

@Serializable
data object Settings

@Serializable
data object Catalog

@Serializable
data object Search

@Serializable
data object Benefits

@Serializable
data object Offers

@Serializable
data class ProgramOffers(val programId: String)

@Serializable
data class CardOffers(val programId: String, val cardId: String)

@Serializable
data class OfferDetails(val programId: String, val cardId: String, val offerId: String, val sourceVersion: String? = null)

@Serializable
data class ProgramBenefits(val programId: String)

/** Purchase comparison opened from Search (ADR-0011); its own route, not a Search tab. */
@Serializable
data object Purchase

/** Card library and manual cards, opened from Purchase. */
@Serializable
data object CardLibrary

/** One card's benefits page; the card is named by its program and last digits only. */
@Serializable
data class CardBenefits(val programId: String, val cardId: String)

/** One benefit's details. In-app only: no deep link, and the route (it carries the benefit key) is never logged. */
@Serializable
data class BenefitDetails(val programId: String, val cardId: String, val key: String)

private data class TopLevel(
    val route: Any,
    val routeClass: KClass<*>,
    val label: String,
    val selected: ImageVector,
    val unselected: ImageVector,
    /** Routes below this tab that keep it selected. */
    val children: List<KClass<*>> = emptyList(),
)

private val topLevels = listOf(
    TopLevel(Dashboard, Dashboard::class, "Programs", Icons.Filled.EmojiEvents, Icons.Outlined.EmojiEvents),
    TopLevel(Benefits, Benefits::class, "Benefits", Icons.Filled.CreditCard, Icons.Outlined.CreditCard, listOf(ProgramBenefits::class, CardBenefits::class)),
    TopLevel(Offers, Offers::class, "Offers", Icons.Filled.LocalOffer, Icons.Outlined.LocalOffer, listOf(ProgramOffers::class, CardOffers::class, OfferDetails::class)),
    TopLevel(Settings, Settings::class, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun MileStoneApp(
    dashboardViewModel: DashboardViewModel,
    catalogViewModel: CatalogViewModel,
    settingsViewModel: SettingsViewModel,
    catalog: CatalogRepository,
    versionName: String,
    navController: NavHostController = rememberNavController(),
    signIn: SignInViewModel? = null,
    createBridge: ((Context, Program) -> LoginBridge)? = null,
    /** Built from the application's container when not given (tests pass their own). */
    benefitsViewModel: BenefitsViewModel? = null,
    createSearchViewModel: (() -> com.bendourthe.milestone.ui.search.SearchViewModel)? = null,
    /** Issuer sign-ins for Personal and Business pages (ADR-0009); null hides them (tests). */
    connections: com.bendourthe.milestone.ui.benefits.ConnectionsViewModel? = null,
    offersViewModel: com.bendourthe.milestone.ui.offers.OffersViewModel? = null,
    /** Purchase comparison and card library (ADR-0011); built from the container when not given. */
    createPurchaseViewModel: (() -> com.bendourthe.milestone.ui.purchase.PurchaseViewModel)? = null,
    createCardLibraryViewModel: (() -> com.bendourthe.milestone.ui.cards.CardLibraryViewModel)? = null,
    /** Short notices from page refreshes, such as a program skipped after a refused password. */
    pageNotices: kotlinx.coroutines.flow.Flow<String> = kotlinx.coroutines.flow.emptyFlow(),
    /** Page refreshes MileStone's process ended during, offered on their own page (ADR-0013, D2). */
    unfinishedRefreshes: kotlinx.coroutines.flow.StateFlow<Map<RefreshPage, com.bendourthe.milestone.sync.PendingPageRefresh>> =
        kotlinx.coroutines.flow.MutableStateFlow(emptyMap()),
    onUnfinishedRefresh: (com.bendourthe.milestone.sync.PendingPageRefresh, com.bendourthe.milestone.ui.components.UnfinishedRefreshChoice) -> Unit = { _, _ -> },
    /** The card a tapped benefit reminder asked for; opened once, after any sign-in window closes. */
    pendingCard: kotlinx.coroutines.flow.StateFlow<CardKey?> = kotlinx.coroutines.flow.MutableStateFlow(null),
    onCardOpened: (CardKey) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(pageNotices) {
        pageNotices.collect { snackbarHostState.showSnackbar(it, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long) }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val showBar = listOf(Catalog::class, Search::class, Purchase::class, CardLibrary::class).none { destination?.hasRoute(it) == true }
    val benefits = benefitsViewModel ?: appBenefitsViewModel()
    val refreshingPages by dashboardViewModel.refreshingPages.collectAsStateWithLifecycle()
    val refreshProgress by dashboardViewModel.refreshProgress.collectAsStateWithLifecycle()
    val offersRefreshResult by dashboardViewModel.offersRefreshResult.collectAsStateWithLifecycle()
    val refreshCardCount by benefits.refreshCardCount.collectAsStateWithLifecycle()

    val navigationScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val approvalContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var bottomBarHeight by remember { mutableStateOf(0.dp) }
    val openSearchFor: (com.bendourthe.milestone.domain.SearchTab?) -> Unit = { tab ->
        navController.navigate(Search) { launchSingleTop = true }
        navController.currentBackStackEntry?.savedStateHandle?.set("searchScope", tab?.name)
    }
    val openSearch: () -> Unit = { openSearchFor(null) }
    val openBenefitsSearch: () -> Unit = { openSearchFor(com.bendourthe.milestone.domain.SearchTab.BENEFITS) }
    val openOffersSearch: () -> Unit = { openSearchFor(com.bendourthe.milestone.domain.SearchTab.OFFERS) }
    val unfinished by unfinishedRefreshes.collectAsStateWithLifecycle()
    val currentPage = when (topLevels.firstOrNull { top ->
        destination?.hierarchy?.any { d -> (listOf(top.routeClass) + top.children).any { d.hasRoute(it) } } == true }?.route) {
        Dashboard -> RefreshPage.PROGRAMS
        Benefits -> RefreshPage.BENEFITS
        Offers -> RefreshPage.OFFERS
        else -> null
    }
    unfinished[currentPage]?.let { record ->
        com.bendourthe.milestone.ui.components.UnfinishedRefreshDialog(record) { choice -> onUnfinishedRefresh(record, choice) }
    }

    Scaffold(
        bottomBar = {
            if (showBar) {
                NavigationBar(modifier = Modifier.onSizeChanged { bottomBarHeight = with(density) { it.height.toDp() } }) {
                    topLevels.forEach { top ->
                        val selected = destination?.hierarchy?.any { d -> (listOf(top.routeClass) + top.children).any { d.hasRoute(it) } } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                // Benefits and Offers open on their institution pages; other tabs come back where they were.
                                // Programs is the start page and is never removed, so restoring there would bring
                                // back the pages just saved (a Benefits card) instead of the Programs page.
                                val start = navController.graph.findStartDestination()
                                val fresh = top.route == Benefits || top.route == Offers || start.hasRoute(top.routeClass)
                                navController.navigate(top.route) {
                                    popUpTo(start.id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = !fresh
                                }
                            },
                            icon = { Icon(if (selected) top.selected else top.unselected, contentDescription = null) },
                            label = { Text(top.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = true,
                        )
                    }
                }
            }
        },
    ) { padding ->
        // The outgoing page keeps its viewport when Search hides the bar, so end-of-list positions cannot clamp.
        val bottom = PaddingValues(bottom = maxOf(bottomBarHeight, padding.calculateBottomPadding()))
        val systemBottom = PaddingValues(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
        val isTabRoot: (NavBackStackEntry) -> Boolean = { entry -> topLevels.any { entry.destination.hasRoute(it.routeClass) } }
        val swipes = rememberPageSwipes(navController, isTabRoot)
        val pageMotion = remember { PageMotion(isTabRoot) }
        NavHost(navController, startDestination = Dashboard, modifier = swipes,
            enterTransition = { pageMotion.enter(this, back = false) }, exitTransition = { pageMotion.exit(this, back = false) },
            popEnterTransition = { pageMotion.enter(this, back = true) }, popExitTransition = { pageMotion.exit(this, back = true) },
            predictivePopEnterTransition = { pageMotion.enter(this, back = true) }, predictivePopExitTransition = { pageMotion.exit(this, back = true) }) {
            composable<Dashboard> { entry ->
                DestinationInsets(bottom) {
                    val resultSearch = resultSearchViewModel(navController, entry, createSearchViewModel)
                    val request = resultSearch?.reveal?.takeIf { it.target is SearchTarget.ProgramTarget }

                    DashboardScreen(
                        dashboardViewModel,
                        onAddProgram = { navController.navigate(Catalog) { launchSingleTop = true } },
                        snackbarHostState = snackbarHostState,
                        tileMenuItems = { tile, close ->
                            if (tile.canSync) {
                                DropdownMenuItem(text = { Text("Refresh") }, enabled = !tile.isSyncing, onClick = {
                                    close()
                                    if (tile.isConnected || tile.hasSavedSignIn) dashboardViewModel.refresh(tile.programId)
                                    else signIn?.connect(tile.programId)
                                })
                            }
                            signIn?.let { SignInMenuItems(tile, it, close) }
                        },
                        benefitsPrograms = catalog.programs.filter { it.benefits != null }.map { it.programId }.toSet(),
                        onOpenBenefits = { programId ->
                            navController.navigate(Benefits) { launchSingleTop = true }
                            navController.navigate(ProgramBenefits(programId)) { launchSingleTop = true }
                        },
                        onSignIn = { programId -> signIn?.connect(programId) },
                        onApproveSignIn = { programId -> com.bendourthe.milestone.sync.background.ApprovalSignInService.start(approvalContext, programId) },
                        onCancelApproval = { programId -> com.bendourthe.milestone.sync.background.ApprovalSignInService.cancel(approvalContext, programId) },
                        onRetry = { programId, action ->
                            when (action) {
                                RetryAction.READ_AGAIN -> dashboardViewModel.readAgain(programId)
                                // The tap makes the user present, so this one sign-in may also choose app approval.
                                RetryAction.SIGN_IN_ONCE -> {
                                    dashboardViewModel.markPresent(programId)
                                    signIn?.connect(programId)
                                }
                                RetryAction.OPEN_SIGN_IN -> signIn?.open(programId)
                            }
                        },
                        onSearch = openSearch,
                        refreshCardCount = refreshCardCount,
                        refreshingPage = RefreshPage.PROGRAMS in refreshingPages,
                        reveal = request,
                        validateReveal = { resultSearch?.validateReveal(it) ?: SearchValidation.UNAVAILABLE },
                        onRevealInvalid = { result -> navigationScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                            request?.invalidate()
                            resultSearch?.report(result)
                            if (navController.currentBackStackEntry == entry) navController.popBackStack()
                        } },
                    )
                }
            }
            composable<Offers> {
                DestinationInsets(bottom) {
                    com.bendourthe.milestone.ui.offers.OffersScreen(offersViewModel ?: appOffersViewModel(),
                        refreshResult = offersRefreshResult, onDismissRefreshResult = dashboardViewModel.dismissOffersRefreshResult,
                        onRefresh = { dashboardViewModel.refreshPage(RefreshPage.OFFERS) }, isRefreshing = RefreshPage.OFFERS in refreshingPages,
                        onStopRefresh = { dashboardViewModel.stopPage(RefreshPage.OFFERS) }, refreshProgress = refreshProgress[RefreshPage.OFFERS],
                        onOpenProgram = { navController.navigate(ProgramOffers(it)) { launchSingleTop = true } },
                        onOpenCard = { navController.navigate(CardOffers(it.programId, it.cardId)) { launchSingleTop = true } },
                        onOpenOffer = { navController.navigate(OfferDetails(it.card.programId, it.card.cardId, it.id, it.sourceVersion)) { launchSingleTop = true } })
                }
            }
            composable<ProgramOffers> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<ProgramOffers>()
                    com.bendourthe.milestone.ui.offers.OffersScreen(offersViewModel ?: appOffersViewModel(),
                        onRefresh = { dashboardViewModel.refreshPage(RefreshPage.OFFERS) }, isRefreshing = RefreshPage.OFFERS in refreshingPages,
                        onStopRefresh = { dashboardViewModel.stopPage(RefreshPage.OFFERS) }, refreshProgress = refreshProgress[RefreshPage.OFFERS],
                        onOpenProgram = { navController.navigate(ProgramOffers(it)) { launchSingleTop = true } },
                        onOpenCard = { navController.navigate(CardOffers(it.programId, it.cardId)) { launchSingleTop = true } },
                        programId = route.programId, onBack = { navController.popBackStack() },
                        onOpenOffer = { navController.navigate(OfferDetails(it.card.programId, it.card.cardId, it.id, it.sourceVersion)) { launchSingleTop = true } })
                }
            }
            composable<CardOffers> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<CardOffers>()
                    val key = remember(route) { runCatching { CardKey(route.programId, route.cardId) }.getOrNull() }
                    com.bendourthe.milestone.ui.offers.CardOffersScreen(offersViewModel ?: appOffersViewModel(), key,
                        onBack = { navController.popBackStack() }, onSearch = openOffersSearch,
                        onOpenOffer = { navController.navigate(OfferDetails(it.card.programId, it.card.cardId, it.id, it.sourceVersion)) { launchSingleTop = true } })
                }
            }
            composable<OfferDetails> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<OfferDetails>()
                    val key = remember(route) { runCatching { CardKey(route.programId, route.cardId) }.getOrNull() }
                    val resultSearch = resultSearchViewModel(navController, entry, createSearchViewModel)
                    val request = resultSearch?.reveal?.takeIf {
                        val target = it.target as? SearchTarget.OfferTarget
                        target != null && target.card == key && target.offerId == route.offerId && target.sourceVersion == route.sourceVersion
                    }
                    com.bendourthe.milestone.ui.offers.OfferDetailsScreen(offersViewModel ?: appOffersViewModel(), key,
                        route.offerId, route.sourceVersion, onBack = { navController.popBackStack() }, reveal = request,
                        validateReveal = { resultSearch?.validateReveal(it) ?: SearchValidation.READ_ERROR },
                        onRevealInvalid = { result -> navigationScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                            request?.invalidate()
                            resultSearch?.report(result)
                            if (navController.currentBackStackEntry == entry) navController.popBackStack()
                        } })
                }
            }
            composable<Benefits> {
                DestinationInsets(bottom) {
                    BenefitsScreen(
                        benefits,
                        onOpenCard = { key -> navController.navigate(CardBenefits(key.programId, key.cardId)) { launchSingleTop = true } },
                        snackbarHostState = snackbarHostState,
                        onOpenProgram = { programId -> navController.navigate(ProgramBenefits(programId)) { launchSingleTop = true } },
                        onSearch = openBenefitsSearch,
                        onRefresh = { target -> dashboardViewModel.refreshPage(RefreshPage.BENEFITS, target) }, isRefreshing = RefreshPage.BENEFITS in refreshingPages,
                        onStopRefresh = { dashboardViewModel.stopPage(RefreshPage.BENEFITS) }, refreshProgress = refreshProgress[RefreshPage.BENEFITS],
                        onOpenBenefit = { card, benefitKey -> navController.navigate(BenefitDetails(card.programId, card.cardId, benefitKey)) { launchSingleTop = true } },
                    )
                }
            }
            composable<ProgramBenefits> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<ProgramBenefits>()
                    BenefitsScreen(benefits, onOpenCard = { key -> navController.navigate(CardBenefits(key.programId, key.cardId)) { launchSingleTop = true } },
                        snackbarHostState = snackbarHostState, programId = route.programId, onBackToPrograms = { navController.popBackStack() }, onSearch = openBenefitsSearch,
                        onRefresh = { target -> dashboardViewModel.refreshPage(RefreshPage.BENEFITS, target) }, isRefreshing = RefreshPage.BENEFITS in refreshingPages,
                        onStopRefresh = { dashboardViewModel.stopPage(RefreshPage.BENEFITS) }, refreshProgress = refreshProgress[RefreshPage.BENEFITS],
                        connections = connections, onAddSignIn = { programId, connectionId -> signIn?.openConnection(programId, connectionId) },
                        onOpenBenefit = { card, benefitKey -> navController.navigate(BenefitDetails(card.programId, card.cardId, benefitKey)) { launchSingleTop = true } },)
                }
            }
            composable<CardBenefits> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<CardBenefits>()
                    val key = remember(route) { runCatching { CardKey(route.programId, route.cardId) }.getOrNull() }
                    val resultSearch = resultSearchViewModel(navController, entry, createSearchViewModel)
                    val request = resultSearch?.reveal?.takeIf { request -> when (val target = request.target) {
                        is SearchTarget.ProgramTarget -> false
                        is SearchTarget.CardTarget -> target.card == key
                        is SearchTarget.BenefitTarget -> target.card == key
                        is SearchTarget.OfferTarget -> false
                    } }
                    val invalid: (SearchValidation) -> Unit = { result -> navigationScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        val alreadyShown = request?.consumed == true
                        request?.invalidate()
                        if (!alreadyShown) {
                            resultSearch?.report(result)
                            if (navController.currentBackStackEntry == entry) navController.popBackStack()
                        } else snackbarHostState.showSnackbar(result.message())
                    } }
                    val gone: () -> Unit = { navigationScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                        if (resultSearch != null) {
                            request?.invalidate()
                            resultSearch.report(SearchValidation.UNAVAILABLE)
                            if (navController.currentBackStackEntry == entry) navController.popBackStack()
                        } else {
                            if (!navController.popBackStack(ProgramBenefits(route.programId), inclusive = false)) navController.popBackStack(Benefits, inclusive = false)
                            snackbarHostState.showSnackbar("That card is no longer on your account")
                        }
                    } }
                    if (key == null) LaunchedEffect(Unit) { gone() } else {
                        CardBenefitsScreen(benefits, key, onBack = { navController.popBackStack() }, onGone = gone, onSearch = openBenefitsSearch,
                            onRefresh = { dashboardViewModel.refreshPage(RefreshPage.BENEFITS, com.bendourthe.milestone.sync.RefreshTarget(key.programId, key)) },
                            onStopRefresh = { dashboardViewModel.stopPage(RefreshPage.BENEFITS) }, isRefreshing = RefreshPage.BENEFITS in refreshingPages,
                            refreshProgress = refreshProgress[RefreshPage.BENEFITS],
                            onOpenBenefit = { benefitKey -> navController.navigate(BenefitDetails(key.programId, key.cardId, benefitKey)) { launchSingleTop = true } },
                            reveal = request, validateReveal = { visit, source -> resultSearch?.validateReveal(visit, source) ?: SearchValidation.UNAVAILABLE }, onRevealInvalid = invalid, snackbarHostState = snackbarHostState)
                    }
                }
            }
            composable<BenefitDetails> { entry ->
                DestinationInsets(bottom) {
                    val route = entry.toRoute<BenefitDetails>()
                    val key = remember(route) { runCatching { CardKey(route.programId, route.cardId) }.getOrNull() }
                    if (key == null) LaunchedEffect(Unit) { navController.popBackStack() }
                    // "Load terms now" is a single-card Benefits refresh, which reads the card's terms while they are missing.
                    else com.bendourthe.milestone.ui.benefits.BenefitDetailsScreen(benefits, key, route.key, onBack = { navController.popBackStack() },
                        onLoadTerms = { dashboardViewModel.refreshPage(RefreshPage.BENEFITS, com.bendourthe.milestone.sync.RefreshTarget(key.programId, key)) },
                        // Any running Benefits refresh that covers this card reads its missing terms, so the screen shows it loading.
                        loadingTerms = RefreshPage.BENEFITS in refreshingPages && refreshProgress[RefreshPage.BENEFITS]?.target.let { target ->
                            target == null || target.card == key || target.card == null && (target.programId == null || target.programId == key.programId)
                        })
                }
            }
            composable<Search> { entry ->
                DestinationInsets(systemBottom) {
                    val search = appSearchViewModel(entry, createSearchViewModel)
                    val scope = rememberCoroutineScope()
                    var selecting by remember { mutableStateOf(false) }
                    com.bendourthe.milestone.ui.search.SearchScreen(search, onBack = { navController.popBackStack() }, selecting = selecting,
                        onlyTab = entry.savedStateHandle.get<String>("searchScope")?.let { value -> runCatching { com.bendourthe.milestone.domain.SearchTab.valueOf(value) }.getOrNull() },
                        onPurchase = { if (navController.currentBackStackEntry == entry) navController.navigate(Purchase) { launchSingleTop = true } },
                        onSelect = { target ->
                        if (!selecting && navController.currentBackStackEntry == entry) {
                            selecting = true
                            scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                                val queryVersion = search.queryVersion
                                try {
                                    val result = search.prepare(target)
                                    if (search.queryVersion == queryVersion && navController.currentBackStackEntry == entry) {
                                        if (result != SearchValidation.CURRENT) search.report(result) else {
                                            val route: Any = when (target) {
                                                is SearchTarget.ProgramTarget -> Dashboard
                                                is SearchTarget.CardTarget -> CardBenefits(target.card.programId, target.card.cardId)
                                                is SearchTarget.BenefitTarget -> CardBenefits(target.card.programId, target.card.cardId)
                                                is SearchTarget.OfferTarget -> OfferDetails(target.card.programId, target.card.cardId, target.offerId, target.sourceVersion)
                                            }
                                            navController.navigate(route) { launchSingleTop = true }
                                        }
                                    }
                                } finally { selecting = false }
                            }
                        }
                    })
                }
            }

            composable<Settings> {
                DestinationInsets(bottom) {
                    val reminders by benefits.remindersEnabled.collectAsStateWithLifecycle()
                    SettingsScreen(
                        settingsViewModel,
                        versionName,
                        onBack = {
                            navController.navigate(Dashboard) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        benefitReminders = reminders.takeIf { benefits.hasReminderSetting },
                        onBenefitReminders = benefits::setRemindersEnabled,
                        offerSettings = { com.bendourthe.milestone.ui.offers.OfferAutomationSettings(offersViewModel ?: appOffersViewModel()) },
                    )
                }
            }
            composable<Purchase> {
                DestinationInsets(systemBottom) {
                    com.bendourthe.milestone.ui.purchase.PurchaseScreen(appPurchaseViewModel(createPurchaseViewModel),
                        onBack = { navController.popBackStack() },
                        onOpenLibrary = { navController.navigate(CardLibrary) { launchSingleTop = true } },
                        onOpenOffer = { route -> navController.navigate(OfferDetails(route.programId, route.cardId, route.offerId, route.sourceVersion)) { launchSingleTop = true } })
                }
            }
            composable<CardLibrary> {
                DestinationInsets(systemBottom) {
                    com.bendourthe.milestone.ui.cards.CardLibraryScreen(appCardLibraryViewModel(createCardLibraryViewModel),
                        onBack = { navController.popBackStack() })
                }
            }
            composable<Catalog> {
                DestinationInsets(systemBottom) {
                    ProgramCatalogScreen(
                        viewModel = catalogViewModel,
                        onBack = { navController.popBackStack() },
                        onConnect = { programId -> signIn?.connect(programId) },
                    )
                }
            }
        }
    }

    // The first destination shows once the pages exist; navigating earlier crashes. A sign-in window covers the pages:
    // the card waits until it closes.
    val requestedCard by pendingCard.collectAsStateWithLifecycle()
    val signInWindow = signIn?.active?.collectAsStateWithLifecycle()?.value
    // A finished sign-in asks for the Programs page after its window closes, which must not close the card just opened.
    var openedCard by remember { mutableStateOf(false) }
    val onCardPage = destination?.hasRoute(CardBenefits::class) == true
    LaunchedEffect(signInWindow != null, onCardPage) { if (signInWindow != null || !onCardPage) openedCard = false }
    LaunchedEffect(requestedCard, signInWindow == null, destination == null) {
        val card = requestedCard ?: return@LaunchedEffect
        if (signInWindow != null || destination == null) return@LaunchedEffect
        // From the start page, as the Benefits tab does: the tab left behind must not keep this card, nor a second tap stack it.
        navController.navigate(Benefits) {
            popUpTo(navController.graph.findStartDestination().id)
            launchSingleTop = true
        }
        if (CardKey.isValidLastDigits(card.cardId)) navController.navigate(ProgramBenefits(card.programId))
        navController.navigate(CardBenefits(card.programId, card.cardId))
        openedCard = true
        onCardOpened(card)
    }

    if (signIn != null && createBridge != null) {
        SignInHost(signIn, createBridge, snackbarHostState, onReturnToDashboard = {
            val keepCard = openedCard && navController.currentDestination?.hasRoute(CardBenefits::class) == true
            openedCard = false
            if (!keepCard) navController.popBackStack(Dashboard, inclusive = false)
        })
    }
}

/** The activity-scoped Benefits view model, built from the application's container. */
@Composable
private fun appBenefitsViewModel(): BenefitsViewModel {
    val container = (LocalContext.current.applicationContext as MileStoneApplication).container
    val owner = LocalActivity.current as ViewModelStoreOwner
    return viewModel(viewModelStoreOwner = owner) {
        BenefitsViewModel(
            container.cards,
            container.catalog,
            container.accounts,
            reminders = container.reminderSettings,
            displaySettings = container.benefitsDisplaySettings,
        )
    }
}

/** Uses local card/account observation only; the foundation offer source is explicitly not checked. */
@Composable
private fun appOffersViewModel(): com.bendourthe.milestone.ui.offers.OffersViewModel {
    val appContext = LocalContext.current.applicationContext
    val container = (appContext as MileStoneApplication).container
    val owner = LocalActivity.current as ViewModelStoreOwner
    return viewModel(viewModelStoreOwner = owner) {
        com.bendourthe.milestone.ui.offers.OffersViewModel(container.cards, container.catalog, container.accounts,
            offers = container.offers, cardLinks = container.offerCardLinks, actions = container.offerActions,
            amexChoices = container.amexOfferChoices,
            resumeAmexEnrollment = {
                if (!com.bendourthe.milestone.sync.background.ManualPageRefreshService.start(appContext, RefreshPage.OFFERS,
                        com.bendourthe.milestone.sync.RefreshTarget(programId = "amex"), skipCardInventory = true)) {
                    container.syncManager.refreshPage(RefreshPage.OFFERS,
                        com.bendourthe.milestone.sync.RefreshTarget(programId = "amex"))
                }
            },
            onCardMatched = { container.syncManager.refreshOffers(it, afterCurrent = true) })
    }
}

/** The prior Search entry owns the visit through a result page and across configuration changes. */
@Composable
private fun resultSearchViewModel(nav: NavHostController, entry: androidx.navigation.NavBackStackEntry,
    create: (() -> com.bendourthe.milestone.ui.search.SearchViewModel)?): com.bendourthe.milestone.ui.search.SearchViewModel? {
    val owner = remember(entry) { nav.previousBackStackEntry?.takeIf { it.destination.hasRoute(Search::class) } }
    return owner?.let { appSearchViewModel(it, create) }
}

@Composable
private fun appSearchViewModel(owner: ViewModelStoreOwner, create: (() -> com.bendourthe.milestone.ui.search.SearchViewModel)?): com.bendourthe.milestone.ui.search.SearchViewModel {
    val container = if (create == null) (LocalContext.current.applicationContext as MileStoneApplication).container else null
    return viewModel(viewModelStoreOwner = owner) {
        create?.invoke() ?: com.bendourthe.milestone.ui.search.SearchViewModel(container!!.accounts, container.cards, container.catalog, container.benefitsDisplaySettings, offers = container.offers)
    }
}

@Composable
private fun appPurchaseViewModel(create: (() -> com.bendourthe.milestone.ui.purchase.PurchaseViewModel)?): com.bendourthe.milestone.ui.purchase.PurchaseViewModel {
    val container = if (create == null) (LocalContext.current.applicationContext as MileStoneApplication).container else null
    return viewModel {
        create?.invoke() ?: com.bendourthe.milestone.ui.purchase.PurchaseViewModel({ container!!.cardLibrary.current }, container!!.accounts,
            container.cards, container.manualWallet, container.offers, saved = createSavedStateHandle())
    }
}

@Composable
private fun appCardLibraryViewModel(create: (() -> com.bendourthe.milestone.ui.cards.CardLibraryViewModel)?): com.bendourthe.milestone.ui.cards.CardLibraryViewModel {
    val container = if (create == null) (LocalContext.current.applicationContext as MileStoneApplication).container else null
    return viewModel {
        create?.invoke() ?: com.bendourthe.milestone.ui.cards.CardLibraryViewModel({ container!!.cardLibrary.current }, container!!.manualWallet)
    }
}

@Composable
private fun DestinationInsets(bottom: PaddingValues, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) { content() }
}
