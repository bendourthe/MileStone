package com.bendourthe.milestone.ui.benefits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bendourthe.milestone.domain.AccountRepository
import com.bendourthe.milestone.domain.Benefit
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.CardNames
import com.bendourthe.milestone.domain.BenefitsDisplaySettings
import com.bendourthe.milestone.domain.BenefitsGroupingMode
import com.bendourthe.milestone.domain.OfferReadStatus
import com.bendourthe.milestone.domain.OfferSnapshot
import com.bendourthe.milestone.domain.OffersRepository
import com.bendourthe.milestone.domain.WelcomeBonusSetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import com.bendourthe.milestone.domain.BenefitsSort
import com.bendourthe.milestone.domain.BenefitsCategory
import com.bendourthe.milestone.domain.BenefitsDisplayPreferences
import com.bendourthe.milestone.domain.Card
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardRepository
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.Enrollment
import com.bendourthe.milestone.domain.ReminderSettings
import kotlinx.coroutines.launch
import com.bendourthe.milestone.ui.dashboard.DashboardViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.bendourthe.milestone.sync.extract.BenefitAmountParser

/** What the Benefits tab shows. */
sealed interface BenefitsUiState {
    data object Loading : BenefitsUiState

    /** No program with a benefits page is added; [programNames] say which ones could be. */
    data class NoProgram(val programNames: List<String>) : BenefitsUiState

    data class Cards(val tiles: List<CardTileUi>, val programs: List<BenefitsProgramUi>) : BenefitsUiState
}

/**
 * One institution tile. [segmented] is true for a program whose page lists Personal cards, then Business cards, under
 * collapsible headers; [signIns] for one whose page also offers its issuer sign-ins from the top bar (ADR-0009).
 */
data class BenefitsProgramUi(
    val programId: String, val name: String, val monogram: String, val logoKey: String?,
    val brandColorArgb: Long, val cardCount: Int, val alertCount: Int,
    val segmented: Boolean = false,
    val signIns: Boolean = false,
)

data class CardTileUi(
    val key: CardKey,
    val name: String,
    val digitsLabel: String,
    val nextCredit: String,
    val completedLabel: String?,
    val lastReadLabel: String,
    val staleNote: String?,
    val programName: String = key.programId,
    val benefitCount: Int = 0,
    val alertCount: Int = 0,
    /** The card's own ending as stored; null when the issuer showed none. */
    val lastDigits: String? = key.displayDigits,
    /** The section this card is listed under on a segmented program's page; null on other programs. */
    val segment: CardSegment? = null,
    /** Shown when the card's Personal or Business section is not known yet. */
    val classificationNote: String? = null,
    /** The issuer's color, for the drawn card face of a card without bundled artwork. */
    val brandColorArgb: Long? = null,
    /** The compact freshness line, such as "Updated 5 min ago". */
    val updatedLabel: String = lastReadLabel,
) {
    /** The card name as shown: the product name only, in capitalized words. */
    val displayName: String get() = CardNames.display(key.programId, programName, name)

    /** The whole tile as TalkBack reads it, in one stop. */
    val description: String =
        listOfNotNull("$displayName, card ending ${lastDigits ?: "unknown"}", "$benefitCount benefits", "$alertCount ${if (alertCount == 1) "alert" else "alerts"}", classificationNote, completedLabel, staleNote ?: lastReadLabel).joinToString(". ")
}

/** True for a program whose cards are listed in Personal and Business sections: every program with a benefits reader. */
fun isSegmented(program: com.bendourthe.milestone.domain.Program?): Boolean = program?.benefits != null

/** True for a program with several issuer sign-ins (ADR-0009), whose sections follow those sign-ins. */
fun hasSignIns(program: com.bendourthe.milestone.domain.Program?): Boolean =
    program?.benefits?.adapter == com.bendourthe.milestone.domain.BenefitsAdapter.CHASE

/** The committed inputs behind this rendered page, used only for in-memory exact-result validation. */
data class CardPageSource(val card: Card, val benefits: List<Benefit>, val preferences: BenefitsDisplayPreferences)

data class CardPageUi(
    val name: String,
    val digitsLabel: String,
    val staleNote: String?,
    val sections: List<SectionUi>,
    val preferences: BenefitsDisplayPreferences = BenefitsDisplayPreferences(),
    val settingsError: String? = null,
    val alerts: List<BenefitAlertUi> = emptyList(),
    val listFreshnessNote: String? = null,
    val source: CardPageSource? = null,
    /** True on a program with Personal and Business tiles (ADR-0009), where [segment] can be changed by the user. */
    val segmented: Boolean = false,
    val segment: CardSegment? = null,
    /** The card's program, for its catalog product name. */
    val programId: String = "",
) {
    /** The card name as shown: the product name only, in capitalized words. */
    val displayName: String get() = CardNames.display(programId, "", name)
}

data class SectionUi(val category: BenefitsCategory, val title: String, val items: List<BenefitUi>)

data class BenefitUi(
    val key: String,
    val title: String,
    /** Earned over target, 0 to 1, when both amounts are known. */
    val progress: Float?,
    val amounts: String?,
    val period: String?,
    val completed: Boolean,
    val noReminder: Boolean,
    val enrollment: String?,
    val description: String?,
    val inlineProgressAmounts: Boolean = false,
    /** Why a credit shows no amounts, in place of a tracker; null when it shows amounts or progress. */
    val missingAmountsReason: String? = null,
)

/**
 * What a card's stored read says about its trackers, so a credit without amounts can say why (derived at run time
 * from stored data). [notReadDate] is set when the card's last benefits read did not cover its tracker sections.
 */
data class MissingAmountsContext(val notReadDate: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class BenefitsViewModel(
    private val cards: CardRepository,
    private val catalog: CatalogRepository,
    accounts: AccountRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
    private val reminders: ReminderSettings? = null,
    private val displaySettings: BenefitsDisplaySettings? = null,
    private val offers: OffersRepository? = null,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val programs = catalog.programs.filter { it.benefits != null }
    /** Confirmation needs card metadata only, not benefit rows or their complete presentation. */
    val refreshCardCount: StateFlow<Int?> = accounts.observeAccounts()
        .map { rows -> rows.map { it.programId }.filter { id -> programs.any { it.programId == id } }.distinct() }
        .flatMapLatest { added ->
            val counts: Flow<Int?> = if (added.isEmpty()) flowOf(0)
                else combine(added.map { id -> cards.observeCards(id).map { it.size } }) { it.sum() }
            counts.catch { error -> if (error is CancellationException) throw error; emit(null) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    // Production supplies DataStore; previews and existing test callers can keep an in-memory state.
    private val temporaryPreferences = MutableStateFlow<Map<CardKey, BenefitsDisplayPreferences>>(emptyMap())
    private val settingsErrors = MutableStateFlow<Map<CardKey, String>>(emptyMap())
    // Only used when no settings store is supplied (tests and previews); the app always persists and defaults to BenefitsGroupingMode.DEFAULT.
    private val temporaryGrouping = MutableStateFlow(BenefitsGroupingMode.BY_PROGRAM)
    private val groupingError = MutableStateFlow<String?>(null)
    val groupingSettingsError: StateFlow<String?> = groupingError.asStateFlow()
    private val groupingWriteSeq = AtomicLong(0)
    private val groupingRetry = MutableStateFlow(0)
    @Volatile private var lastGoodGrouping: BenefitsGroupingMode = BenefitsGroupingMode.DEFAULT
    private val categoryRetry = MutableStateFlow(0)
    private val projectionSeq = AtomicLong(0)
    @Volatile private var lastGoodCategories: List<CategoryOverviewSection>? = null

    val groupingMode: StateFlow<BenefitsGroupingMode> = if (displaySettings == null) {
        temporaryGrouping.asStateFlow()
    } else {
        groupingRetry.flatMapLatest {
            displaySettings.observeGroupingMode()
                .onEach { mode ->
                    lastGoodGrouping = mode
                    groupingError.value = null
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    groupingError.value = "Could not load grouping preference. Showing last available view."
                    emit(lastGoodGrouping)
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BenefitsGroupingMode.DEFAULT)
    }

    fun setGroupingMode(mode: BenefitsGroupingMode) {
        val settings = displaySettings
        if (settings == null) {
            lastGoodGrouping = mode
            temporaryGrouping.value = mode
            groupingError.value = null
            return
        }
        val token = groupingWriteSeq.incrementAndGet()
        viewModelScope.launch {
            try {
                settings.setGroupingMode(mode)
                if (groupingWriteSeq.get() == token) {
                    lastGoodGrouping = mode
                    val hadError = groupingError.value != null
                    groupingError.value = null
                    if (hadError) groupingRetry.update { it + 1 }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (groupingWriteSeq.get() == token) {
                    groupingError.value = "Could not save grouping preference. Please try again."
                }
            }
        }
    }

    fun retryCategoryOverview() {
        categoryRetry.update { it + 1 }
        if (groupingError.value != null) groupingRetry.update { it + 1 }
    }

    private fun preferences(key: CardKey) = displaySettings?.observe(key)
        ?: temporaryPreferences.map { it[key] ?: BenefitsDisplayPreferences() }

    private fun saveDisplay(key: CardKey, temporary: (BenefitsDisplayPreferences) -> BenefitsDisplayPreferences,
                            persistent: suspend (BenefitsDisplaySettings) -> Unit) {
        val settings = displaySettings
        if (settings == null) {
            temporaryPreferences.update { it + (key to temporary(it[key] ?: BenefitsDisplayPreferences())) }
            return
        }
        viewModelScope.launch {
            try {
                persistent(settings)
                settingsErrors.update { it - key }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                settingsErrors.update { it + (key to "Could not save this change. Please try again.") }
            }
        }
    }

    fun setSort(key: CardKey, sort: BenefitsSort) = saveDisplay(key,
        { it.copy(sort = sort) }, { it.setSort(key, sort) })

    fun setCompletedLast(key: CardKey, enabled: Boolean) = saveDisplay(key,
        { it.copy(completedLast = enabled) }, { it.setCompletedLast(key, enabled) })

    fun setCollapsed(key: CardKey, category: BenefitsCategory, collapsed: Boolean) = saveDisplay(key,
        { it.copy(collapsed = if (collapsed) it.collapsed + category else it.collapsed - category) },
        { it.setCollapsed(key, category, collapsed) })

    fun acknowledge(key: CardKey, alertId: String, generation: Long) = saveDisplay(key,
        { it.copy(acknowledged = it.acknowledged + (alertId to generation)) },
        { it.acknowledge(key, alertId, generation) })

    fun setWelcomeBonus(key: CardKey, setup: WelcomeBonusSetup?) = saveDisplay(key,
        { it.copy(welcomeBonus = setup) }, { it.setWelcomeBonus(key, setup) })

    /** The "Benefit reminders" setting; false when this screen has no setting to show. */
    val remindersEnabled: StateFlow<Boolean> =
        (reminders?.enabled ?: flowOf(false)).stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val hasReminderSetting: Boolean get() = reminders != null

    fun setRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch { reminders?.setEnabled(enabled) }
    }

    val uiState: StateFlow<BenefitsUiState> = accounts.observeAccounts()
        .map { list -> list.map { it.programId }.filter { id -> programs.any { it.programId == id } } }
        .flatMapLatest { added ->
            if (added.isEmpty()) return@flatMapLatest flowOf<BenefitsUiState>(BenefitsUiState.NoProgram(programs.map { it.displayName }))
            combine(added.map { id -> cardsWithBenefits(id) }) { perProgram ->
                val tiles = perProgram.flatMap { it }.map { (card, benefits, prefs) ->
                    val program = catalog.program(card.programId)
                    val segmented = isSegmented(program)
                    tile(card, benefits, clock(), zone, locale, prefs).copy(
                        programName = program?.displayName ?: card.programId,
                        brandColorArgb = program?.brandColorArgb,
                        benefitCount = page(card, benefits, clock(), zone, locale, prefs).sections.sumOf { it.items.size },
                        alertCount = BenefitsAlerts.active(card, benefits, prefs, clock(), zone, locale).size,
                        // An unclassified card is listed under Personal; on a program with sign-ins, with a note, until a
                        // sign-in or the user decides. Elsewhere only the product name or the user can make it Business.
                        segment = if (segmented) card.segment ?: CardSegment.PERSONAL else null,
                        classificationNote = if (hasSignIns(program) && card.segment == null) "Needs Personal or Business" else null,
                    )
                }
                BenefitsUiState.Cards(tiles, added.map { id ->
                    val program = programs.first { it.programId == id }
                    val cards = tiles.filter { it.key.programId == id }
                    BenefitsProgramUi(id, program.displayName, program.monogram, program.logoKey, program.brandColorArgb,
                        cards.size, cards.sumOf { it.alertCount }, segmented = isSegmented(program), signIns = hasSignIns(program))
                })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BenefitsUiState.Loading)

    /** Read-only five-category aggregate across all added programs, projected off the main thread. */
    val categoryOverview: StateFlow<CategoryOverviewState> = categoryRetry
        .flatMapLatest {
            accounts.observeAccounts()
                .map { list -> list.map { it.programId }.filter { id -> programs.any { it.programId == id } }.distinct() }
                .flatMapLatest { added ->
                    if (added.isEmpty()) {
                        return@flatMapLatest flowOf<CategoryOverviewState>(
                            CategoryOverviewState.Ready(
                                BenefitsCategoryProjection.project(emptyList(), clock(), zone, locale, hasOfferSource = offers != null),
                            ),
                        )
                    }
                    combine(added.map { id -> cardsWithBenefits(id) }) { perProgram ->
                        perProgram.flatMap { it }
                    }.flatMapLatest { entries ->
                        val cardKeys = entries.mapTo(mutableSetOf()) { it.first.key }
                        observeOfferSnapshots(cardKeys).mapLatest { snapshots ->
                            val seq = projectionSeq.incrementAndGet()
                            val sources = entries.mapNotNull { (card, benefits, prefs) ->
                                catalog.program(card.programId)?.let { program ->
                                    CategoryCardSource(program, card, benefits, prefs, snapshots[card.key])
                                }
                            }
                            val sections = withContext(worker) {
                                val ctx = currentCoroutineContext()
                                BenefitsCategoryProjection.project(
                                    sources = sources,
                                    nowMs = clock(),
                                    zone = zone,
                                    locale = locale,
                                    hasOfferSource = offers != null,
                                    checkActive = { ctx.ensureActive() },
                                )
                            }
                            if (projectionSeq.get() == seq) {
                                lastGoodCategories = sections
                                CategoryOverviewState.Ready(sections)
                            } else {
                                CategoryOverviewState.Ready(lastGoodCategories ?: sections)
                            }
                        }
                    }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    val retained = lastGoodCategories
                    emit(
                        CategoryOverviewState.Ready(
                            sections = retained ?: BenefitsCategoryProjection.project(emptyList(), clock(), zone, locale, hasOfferSource = false),
                            readError = "Could not load categorized benefits. Showing last available content.",
                        ),
                    )
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryOverviewState.Loading)

    private fun observeOfferSnapshots(cardKeys: Set<CardKey>): Flow<Map<CardKey, OfferSnapshot>> {
        val repository = offers ?: return flowOf(emptyMap())
        if (cardKeys.isEmpty()) return flowOf(emptyMap())
        return repository.observeOffers(cardKeys).map { snapshots ->
            cardKeys.associateWith { key ->
                snapshots[key]?.takeIf { it.card == key } ?: OfferSnapshot(key, OfferReadStatus.FAILED)
            }
        }.catch { error ->
            if (error is CancellationException) throw error
            emitAll(
                combine(cardKeys.map { key ->
                    repository.observeOffers(key).map { snapshot ->
                        key to (snapshot.takeIf { it.card == key } ?: OfferSnapshot(key, OfferReadStatus.FAILED))
                    }.catch { cardError ->
                        if (cardError is CancellationException) throw cardError
                        emit(key to OfferSnapshot(key, OfferReadStatus.FAILED))
                    }
                }) { it.toMap() },
            )
        }
    }

    /** One card's page, or null once the card is no longer stored (removed from the account or signed out). */
    fun card(key: CardKey): Flow<CardPageUi?> =
        combine(cards.observeCards(key.programId), cards.observeBenefits(key), preferences(key), settingsErrors) { list, benefits, prefs, errors ->
            list.firstOrNull { it.key == key }?.let { page(it, benefits, clock(), zone, locale, prefs).copy(settingsError = errors[key], source = CardPageSource(it, benefits.toList(), prefs),
                segmented = isSegmented(catalog.program(key.programId)), segment = it.segment) }
        }

    /**
     * One benefit's details, kept current while open: a refresh that replaces the card's rows updates it in place, and
     * a benefit or card no longer stored gives [BenefitDetailsState.Gone].
     */
    fun benefit(key: CardKey, benefitKey: String): Flow<BenefitDetailsState> {
        val issuer = catalog.program(key.programId)?.displayName.orEmpty()
        return combine(cards.observeCards(key.programId), cards.observeBenefits(key), preferences(key), remindersEnabled,
            cards.observeTerms(key)) { list, benefits, prefs, on, terms ->
            list.firstOrNull { it.key == key }?.let { card -> details(card, benefits, prefs, benefitKey, on, clock(), zone, locale, terms, issuer) }
                ?.let { BenefitDetailsState.Shown(it) } ?: BenefitDetailsState.Gone
        }
    }

    /** The user's Personal or Business choice for one card; it wins over the sign-ins' declarations and survives refreshes. */
    fun setSegment(key: CardKey, segment: CardSegment) {
        viewModelScope.launch {
            try {
                cards.setCardSegmentOverride(key, segment)
                settingsErrors.update { it - key }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                settingsErrors.update { it + (key to "Could not save this change. Please try again.") }
            }
        }
    }

    private fun cardsWithBenefits(programId: String): Flow<List<Triple<Card, List<Benefit>, BenefitsDisplayPreferences>>> =
        cards.observeCards(programId).flatMapLatest { list ->
            if (list.isEmpty()) flowOf(emptyList())
            else combine(list.map { card -> combine(cards.observeBenefits(card.key), preferences(card.key)) { benefits, prefs -> Triple(card, benefits, prefs) } }) { it.toList() }
        }

    companion object {
        /** A card read longer ago than this shows a stale note and gets no reminder (plan 4.1 and 5.2). */
        const val STALE_AFTER_MS = 8L * 24 * 60 * 60 * 1000
        private val completedCreditAmount = Regex("""^\s*(\$\s?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{2})?)(?=\s|$)""")

        fun digitsLabel(lastDigits: String?) = lastDigits?.let { "…$it" }.orEmpty()

        fun money(cents: Long, locale: Locale): String {
            val format = NumberFormat.getCurrencyInstance(Locale.US)
            if (cents % 100 == 0L) format.maximumFractionDigits = 0
            return format.format(cents / 100.0)
        }

        /** "Not updated since Nov 4" when the card's benefits are old or its last read failed; null otherwise. */
        fun staleNote(card: Card, nowMs: Long, zone: ZoneId, locale: Locale): String? {
            val read = card.benefitsReadEpochMs ?: return "Benefits not read yet"
            val failedSince = card.cardListReadEpochMs?.let { it > read } == true
            if (!failedSince && nowMs - read <= STALE_AFTER_MS) return null
            val date = Instant.ofEpochMilli(read).atZone(zone).toLocalDate()
            val lastUpdated = date.format(DateTimeFormatter.ofPattern("MMM d", locale))
            return if (failedSince) "Benefits update incomplete. Last updated $lastUpdated" else "Not updated since $lastUpdated"
        }

        /** Credits with money left whose period has not ended by [today] (an unknown end counts as open). */
        private fun openCredits(benefits: List<Benefit>, today: LocalDate) = benefits.filter {
            it.section == BenefitSection.CREDIT_EARNED && !it.completed && (it.remainingCents ?: 0) > 0 &&
                it.periodEnd?.isBefore(today) != true
        }

        fun nextCredit(benefits: List<Benefit>, today: LocalDate, locale: Locale): String {
            val open = openCredits(benefits, today)
            if (open.isEmpty()) return "No open credits"
            val next = open.sortedWith(compareBy<Benefit, LocalDate?>(nullsLast()) { it.periodEnd }).first()
            val ends = next.periodEnd?.let { ", ends ${it.format(DateTimeFormatter.ofPattern("MMM d", locale))}" }
                ?: next.periodLabel?.let { " ($it)" }.orEmpty()
            return "${next.title}: ${money(next.remainingCents!!, locale)} left$ends"
        }

        private fun trackerFreshness(card: Card, preferences: BenefitsDisplayPreferences): String? {
            val state = preferences.readState
            if (state.generation == 0L || state.readEpochMs != card.benefitsReadEpochMs || state.cardGeneration != card.benefitsReadGeneration) return null
            return if (com.bendourthe.milestone.sync.BenefitsRead.TRACKER_SECTIONS.any { state.generationOf(it) != state.generation })
                "Spending and credit trackers were not updated." else null
        }

        fun tile(card: Card, benefits: List<Benefit>, nowMs: Long, zone: ZoneId, locale: Locale,
                 preferences: BenefitsDisplayPreferences = BenefitsDisplayPreferences()): CardTileUi {
            val completed = benefits.count { it.section != BenefitSection.LISTED && it.completed }
            return CardTileUi(
                key = card.key,
                name = card.name,
                lastDigits = card.lastDigits,
                digitsLabel = digitsLabel(card.lastDigits),
                nextCredit = nextCredit(benefits, Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate(), locale),
                completedLabel = if (completed == 0) null else "$completed ${if (completed == 1) "benefit" else "benefits"} completed",
                lastReadLabel = DashboardViewModel.lastUpdatedLabel(card.benefitsReadEpochMs, nowMs),
                staleNote = trackerFreshness(card, preferences) ?: staleNote(card, nowMs, zone, locale),
                updatedLabel = DashboardViewModel.age(card.benefitsReadEpochMs, nowMs)?.let { "Updated $it" } ?: "Not read yet",
            )
        }

        fun page(card: Card, benefits: List<Benefit>, nowMs: Long, zone: ZoneId, locale: Locale,
                 preferences: BenefitsDisplayPreferences = BenefitsDisplayPreferences()): CardPageUi {
            val welcome = welcomeBenefit(card, preferences)
            val context = missingAmountsContext(card, preferences, zone, locale)
            return CardPageUi(
            name = card.name,
            programId = card.key.programId,
            digitsLabel = digitsLabel(card.lastDigits),
            staleNote = trackerFreshness(card, preferences) ?: staleNote(card, nowMs, zone, locale),
            sections = BenefitsPresentation.groups(benefits + listOfNotNull(welcome), preferences.completedLast, preferences.sort).map { (category, list) ->
                SectionUi(category, category.title, list.map { item(it, locale, context, Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) })
            },
            preferences = preferences,
            alerts = BenefitsAlerts.active(card, benefits, preferences, nowMs, zone, locale),
            listFreshnessNote = BenefitsAlerts.listFreshness(card, benefits, preferences),
        )
        }

        /** The welcome bonus the user set up on this card, shown as a benefit; stored on the phone only. */
        fun welcomeBenefit(card: Card, preferences: BenefitsDisplayPreferences): Benefit? = preferences.welcomeBonus?.let { setup ->
            Benefit(card.key, WELCOME_KEY, BenefitSection.SPEND_PROGRESS, 0, "Welcome bonus",
                setup.spentCents, (setup.targetCents - setup.spentCents).coerceAtLeast(0), setup.targetCents,
                setup.deadline?.toString(), setup.deadline, null, setup.spentCents >= setup.targetCents,
                description = setup.rewardLabel.takeIf { it.isNotBlank() }?.let(::rewardDisplayText))
        }

        const val WELCOME_KEY = "local:welcome"

        /**
         * What the details screen says about reminders, by the same rules that post them
         * ([com.bendourthe.milestone.sync.background.BenefitReminders.isDue]).
         */
        fun reminderStatus(card: Card, benefit: Benefit, remindersOn: Boolean, nowMs: Long, zone: ZoneId, locale: Locale): String {
            if (benefit.section != BenefitSection.CREDIT_EARNED) return "No reminders for this kind of benefit"
            if (benefit.completed) return "No reminder: completed"
            if ((benefit.remainingCents ?: 0) <= 0) return "No reminder: nothing left to use"
            val end = benefit.periodEnd
            val length = benefit.periodLength
            if (end == null || length == null) return "No reminder for this credit"
            if (!remindersOn) return "Reminders are off in Settings"
            val read = card.benefitsReadEpochMs
            if (read == null || nowMs - read > STALE_AFTER_MS) return "No reminder until this card's benefits are refreshed"
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            if (today.isAfter(end)) return "No reminder: the period has ended"
            val from = end.minusDays(com.bendourthe.milestone.sync.background.BenefitReminders.leadDays(length))
            return "Reminder from ${from.format(DateTimeFormatter.ofPattern("MMM d", locale))}"
        }

        /** The details screen for one benefit, or null when no shown item matches [benefitKey]. */
        fun details(card: Card, benefits: List<Benefit>, preferences: BenefitsDisplayPreferences, benefitKey: String,
                    remindersOn: Boolean, nowMs: Long, zone: ZoneId, locale: Locale,
                    terms: List<com.bendourthe.milestone.domain.BenefitTerms> = emptyList(), issuer: String = ""): BenefitDetailsUi? {
            val welcome = welcomeBenefit(card, preferences)
            val benefit = (if (benefitKey == WELCOME_KEY) welcome else BenefitsPresentation.resolve(benefits, benefitKey)) ?: return null
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            return BenefitDetailsUi(
                item = item(benefit, locale, missingAmountsContext(card, preferences, zone, locale), today),
                cardName = CardNames.display(card.key.programId, "", card.name),
                digitsLabel = digitsLabel(card.lastDigits),
                periodEnd = benefit.periodEnd?.let { "Ends ${it.format(DateTimeFormatter.ofPattern("MMM d, yyyy", locale))}" },
                reminder = reminderStatus(card, benefit, remindersOn, nowMs, zone, locale),
            ).withTerms(benefit, terms, issuer, zone, locale)
        }

        /**
         * The details' terms area (v0.10.0 Phase 5): the stored terms and when they were read, else why there are
         * none. "Load terms now" is offered only while the card has no stored terms at all.
         */
        private fun BenefitDetailsUi.withTerms(benefit: Benefit, terms: List<com.bendourthe.milestone.domain.BenefitTerms>,
                                                issuer: String, zone: ZoneId, locale: Locale): BenefitDetailsUi {
            if (benefit.stableKey == WELCOME_KEY) return copy(termsNote = "No issuer terms for a welcome bonus you set up")
            val found = com.bendourthe.milestone.domain.BenefitTerms.find(terms, benefit.title)
            return when {
                found != null -> copy(terms = found.terms, termsReadLabel = "Details read " +
                    Instant.ofEpochMilli(found.readEpochMs).atZone(zone).toLocalDate().format(DateTimeFormatter.ofPattern("MMM d, yyyy", locale)))
                terms.isEmpty() -> copy(canLoadTerms = true)
                else -> copy(termsNote = "${issuer.ifBlank { "The issuer" }} does not publish terms for this benefit")
            }
        }

        fun missingAmountsContext(card: Card, preferences: BenefitsDisplayPreferences, zone: ZoneId, locale: Locale): MissingAmountsContext {
            val state = preferences.readState
            // Only a read outcome recorded for the card's current stored read is evidence about its trackers.
            val current = state.generation != 0L && state.readEpochMs == card.benefitsReadEpochMs &&
                state.cardGeneration == card.benefitsReadGeneration
            val trackersMissed = current && com.bendourthe.milestone.sync.BenefitsRead.TRACKER_SECTIONS.any { state.generationOf(it) != state.generation }
            val notReadDate = card.benefitsReadEpochMs?.takeIf { trackersMissed }?.let {
                Instant.ofEpochMilli(it).atZone(zone).toLocalDate().format(DateTimeFormatter.ofPattern("MMM d", locale))
            }
            return MissingAmountsContext(notReadDate)
        }

        /**
         * The reason a credit with no amounts and no progress shows instead (see [MissingAmountsContext]). Amex and Chase
         * show a tracker for every credit, so a missing amount is never blamed on the issuer.
         */
        fun missingAmountsReason(context: MissingAmountsContext): String =
            if (context.notReadDate != null) "Not read in the last refresh (${context.notReadDate})" else AMOUNTS_NOT_READ

        const val AMOUNTS_NOT_READ = "Amounts not read yet"

        // Issuer text often puts a no-break space after an amount ("$120 - Max value"), so any space ends it.
        private val leadingAmount = Regex("""^[\s ]*\$[\s ]?((?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{2})?)(?![\d,]|\.\d)""")
        private val anyAmount = Regex("""\$[\s ]?((?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{2})?)(?![\d,]|\.\d|[kKmMbB]\b)""")

        /** The dollar amount leading [text] ("$250 Airbnb...", "$120 - Max value"), in cents; null otherwise. */
        private fun statedAmount(text: String): Long? =
            leadingAmount.find(text)?.groupValues?.get(1)?.let { BenefitAmountParser.parse("$$it") }?.takeIf { it > 0 }

        /**
         * The largest dollar amount in a description ("Receive either a $120 ... or up to $85" gives $120): an unused
         * credit's description names its maximum value as its largest amount.
         */
        private val monthlyWords = Regex("""\b(monthly|per month|each month|a month|every month)\b""", RegexOption.IGNORE_CASE)

        /** The first dollar amount of a description that states a monthly credit ("a monthly statement credit of $12.95"). */
        private fun monthlyAmount(text: String): Long? = text.takeIf { monthlyWords.containsMatchIn(it) }
            ?.let { anyAmount.find(it)?.groupValues?.get(1) }?.let { BenefitAmountParser.parse("$$it") }?.takeIf { it > 0 }

        private fun largestAmount(text: String): Long? =
            anyAmount.findAll(text).mapNotNull { BenefitAmountParser.parse("$" + it.groupValues[1]) }.filter { it > 0 }.maxOrNull()

        fun item(benefit: Benefit, locale: Locale, context: MissingAmountsContext? = null, today: LocalDate? = null): BenefitUi {
            val credit = BenefitsPresentation.category(benefit) == BenefitsCategory.CREDITS
            val knownLeft = benefit.remainingCents
            // Completed issuer tiles may omit the earned figure and progress element.
            // A single leading dollar credit title supplies a display-only fallback.
            val combined = if (credit && benefit.earnedCents != null && knownLeft != null && benefit.earnedCents >= 0 && knownLeft >= 0 && benefit.earnedCents <= Long.MAX_VALUE - knownLeft) benefit.earnedCents + knownLeft else null
            val readTarget = benefit.targetCents?.takeIf { it > 0 } ?: combined?.takeIf { it > 0 } ?: if (credit && benefit.completed) {
                benefit.title
                    .takeIf { it.count { c -> c == '$' } == 1 }
                    ?.let { completedCreditAmount.find(it)?.groupValues?.get(1) }
                    ?.let(BenefitAmountParser::parse)?.takeIf { it > 0 }
            } else null
            // A credit the issuer shows no tracker for has not been used yet ("Not Unlocked", not enrolled, not
            // activated): it shows $0 of its stated amount until a tracker with real numbers replaces it (owner
            // decision 2026-12-13). The amount is the one leading the title, else the one leading the description.
            // Chase can state a credit's maximum ("$120 - Max value") with no use at all, so a read target alone still
            // starts at $0.
            val untracked = credit && !benefit.completed && benefit.earnedCents == null && knownLeft == null
            val statedTarget = if (untracked && readTarget == null) {
                statedAmount(benefit.title) ?: benefit.description?.let { statedAmount(it) ?: largestAmount(it) }
            } else null
            // A monthly credit stated only as earned this year (Walmart+) has an implied yearly maximum: 12 months of its
            // monthly cost including tax, the tax estimated from this year's earnings so far, never under the stated
            // monthly amount and never under what was already earned (owner decision 2026-12-13).
            val earnedSoFar = benefit.earnedCents
            val impliedYearly = if (credit && !benefit.completed && readTarget == null && knownLeft == null &&
                earnedSoFar != null && earnedSoFar > 0 && today != null) {
                benefit.description?.let(::monthlyAmount)
                    ?.let { base -> maxOf(base, earnedSoFar / today.monthValue) * 12 }
                    ?.let { maxOf(it, earnedSoFar) }
            } else null
            val target = readTarget ?: statedTarget ?: impliedYearly
            val inferredEarned = if (credit && target != null && knownLeft != null && knownLeft in 0..target) target - knownLeft else null
            val earned = if (credit && benefit.completed) target ?: benefit.earnedCents
                else benefit.earnedCents ?: inferredEarned ?: if (untracked && target != null) 0L else null
            val left = knownLeft ?: if (credit && target != null && earned != null && earned in 0..target) target - earned else null
            // The reader files every amount the issuer calls "earned" as a credit, so any other tracker's amount is spending.
            val amountLabel = if (credit || benefit.section == BenefitSection.CREDIT_EARNED) "earned" else "spent"
            val amounts = if (credit && earned != null && target != null) "${money(earned, locale)}/${money(target, locale)}" else listOfNotNull(earned?.let { "${money(it, locale)} $amountLabel" }, left?.let { "${money(it, locale)} left" })
                .joinToString(" · ").ifEmpty { null }
            val progress = if (credit && benefit.completed) 1f else if (earned != null && target != null && target > 0) (earned.toFloat() / target).coerceIn(0f, 1f) else null
            return BenefitUi(
                key = benefit.stableKey,
                title = benefit.title,
                progress = progress,
                amounts = amounts,
                period = benefit.periodLabel,
                completed = benefit.completed,
                noReminder = benefit.section == BenefitSection.CREDIT_EARNED && !benefit.completed && benefit.periodEnd == null,
                enrollment = when (benefit.enrollment) {
                    Enrollment.ENROLLED -> "Enrolled"
                    Enrollment.ENROLLMENT_REQUIRED -> "Enrollment required"
                    null -> null
                },
                description = benefit.description,
                inlineProgressAmounts = credit,
                missingAmountsReason = if (credit && progress == null && amounts == null) context?.let { missingAmountsReason(it) } else null,
            )
        }
    }
}
