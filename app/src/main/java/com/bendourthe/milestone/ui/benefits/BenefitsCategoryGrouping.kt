package com.bendourthe.milestone.ui.benefits

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bendourthe.milestone.domain.Benefit
import com.bendourthe.milestone.domain.BenefitsCategory
import com.bendourthe.milestone.domain.BenefitsDisplayPreferences
import com.bendourthe.milestone.domain.BenefitsGroupingMode
import com.bendourthe.milestone.domain.Card
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardNames
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.MerchantOffer
import com.bendourthe.milestone.domain.OfferReadStatus
import com.bendourthe.milestone.domain.OfferSnapshot
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.ui.offers.CategoryOfferTile
import com.bendourthe.milestone.ui.offers.OffersBrowsing
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Fixed display order for the Benefits overview Category > Card > Item layout. */
enum class BenefitsOverviewCategory(
    val title: String,
    val defaultCollapsed: Boolean,
    val emptyMessage: String,
) {
    WELCOME_BONUS("Welcome bonus", defaultCollapsed = true, emptyMessage = "No welcome bonuses across your cards yet"),
    SPEND_TRACKERS("Spending goals", defaultCollapsed = true, emptyMessage = "No spending goals across your cards yet"),
    CREDITS("Credits", defaultCollapsed = true, emptyMessage = "No credits across your cards yet"),
    MERCHANT_OFFERS("Merchant offers", defaultCollapsed = true, emptyMessage = "No merchant offers across your cards yet"),
    OTHER_BENEFITS("Other benefits", defaultCollapsed = true, emptyMessage = "No other benefits across your cards yet");

    companion object {
        val defaultCollapsedKeys: Set<String> = entries.filter { it.defaultCollapsed }.map { it.name }.toSet()

        fun fromBenefitCategory(category: BenefitsCategory): BenefitsOverviewCategory = when (category) {
            BenefitsCategory.WELCOME_BONUS -> WELCOME_BONUS
            BenefitsCategory.CREDITS -> CREDITS
            BenefitsCategory.SPEND_TRACKERS -> SPEND_TRACKERS
            BenefitsCategory.OTHER -> OTHER_BENEFITS
        }
    }
}

sealed interface CategoryOverviewState {
    data object Loading : CategoryOverviewState

    data class Ready(
        val sections: List<CategoryOverviewSection>,
        val readError: String? = null,
    ) : CategoryOverviewState
}

data class CategoryOverviewSection(
    val category: BenefitsOverviewCategory,
    val cards: List<CategoryCardGroup>,
    val itemCount: Int,
    val statusNote: String? = null,
)

data class CategoryCardGroup(
    val category: BenefitsOverviewCategory,
    val key: CardKey,
    val programName: String,
    val segment: CardSegment?,
    val cardName: String,
    val displayName: String,
    val lastDigits: String?,
    val digitsLabel: String,
    val brandColorArgb: Long?,
    val staleNote: String?,
    val items: List<CategoryOverviewItem>,
) {
    val collapseKey: String get() = "${category.name}:${key.programId}:${key.cardId}"

    val contextLine: String
        get() = listOfNotNull(
            programName,
            when (segment) {
                CardSegment.PERSONAL -> "Personal"
                CardSegment.BUSINESS -> "Business"
                null -> null
            },
            digitsLabel.takeIf { it.isNotEmpty() },
        ).joinToString(" \u00B7 ")
}

sealed interface CategoryOverviewItem {
    val listKey: String

    data class BenefitItem(
        override val listKey: String,
        val cardKey: CardKey,
        val benefit: BenefitUi,
    ) : CategoryOverviewItem

    data class OfferItem(
        override val listKey: String,
        val cardKey: CardKey,
        val offer: MerchantOffer,
        val statusLabel: String,
        val expiryText: String?,
    ) : CategoryOverviewItem
}

/** Input tuple for one card's canonical aggregate projection. */
data class CategoryCardSource(
    val program: Program,
    val card: Card,
    val benefits: List<Benefit>,
    val preferences: BenefitsDisplayPreferences,
    val offers: OfferSnapshot?,
)

/**
 * Pure read-only projection from canonical card pages and v0.6 offer snapshots.
 * Reuses [BenefitsViewModel.page] and [OffersBrowsing] without introducing a second classifier,
 * cross-card deduplication, global sort, or offer mutation policy.
 */
object BenefitsCategoryProjection {
    private fun segmentRank(segment: CardSegment?): Int = when (segment) {
        CardSegment.PERSONAL -> 0
        CardSegment.BUSINESS -> 1
        null -> 2
    }

    private val cardGroupOrder = compareBy<CategoryCardGroup> { it.programName.lowercase(Locale.ROOT) }
        .thenBy { segmentRank(it.segment) }
        .thenBy { it.displayName.lowercase(Locale.ROOT) }
        .thenBy { it.key.programId }
        .thenBy { it.key.cardId }

    private fun offerOrder(): Comparator<MerchantOffer> =
        compareBy<MerchantOffer> { OffersBrowsing.normalized(it.merchant) }
            .thenBy { OffersBrowsing.normalized(it.title) }
            .thenBy { it.expiryEpochDay ?: Long.MAX_VALUE }
            .thenBy { it.id }
            .thenBy { it.sourceVersion.orEmpty() }

    fun benefitListKey(category: BenefitsOverviewCategory, card: CardKey, benefitKey: String): String =
        "cat:${category.name}:card:${card.programId}:${card.cardId}:benefit:$benefitKey"

    fun offerListKey(card: CardKey, offer: MerchantOffer): String =
        "cat:${BenefitsOverviewCategory.MERCHANT_OFFERS.name}:card:${card.programId}:${card.cardId}:offer:${offer.id}:${offer.sourceVersion ?: "-"}"

    fun project(
        sources: List<CategoryCardSource>,
        nowMs: Long,
        zone: ZoneId,
        locale: Locale,
        hasOfferSource: Boolean,
        checkActive: () -> Unit = {},
    ): List<CategoryOverviewSection> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().toEpochDay()
        val buckets = BenefitsOverviewCategory.entries.associateWith { mutableListOf<CategoryCardGroup>() }
        var anyFailedOffers = false
        var anyPartialOffers = false
        var checkedOfferCards = 0

        for (source in sources) {
            checkActive()
            val card = source.card
            val program = source.program
            val page = BenefitsViewModel.page(card, source.benefits, nowMs, zone, locale, source.preferences)
            val displayName = CardNames.display(card.programId, program.displayName, card.name)
            val effectiveSegment = if (isSegmented(program)) card.segment ?: CardSegment.PERSONAL else card.segment
            val benefitNote = listOfNotNull(page.staleNote, page.listFreshnessNote).distinct().joinToString(" ").ifEmpty { null }

            for (section in page.sections) {
                checkActive()
                if (section.items.isEmpty()) continue
                val overviewCategory = BenefitsOverviewCategory.fromBenefitCategory(section.category)
                val projectedItems = section.items.map { item ->
                    CategoryOverviewItem.BenefitItem(
                        listKey = benefitListKey(overviewCategory, card.key, item.key),
                        cardKey = card.key,
                        benefit = item,
                    )
                }
                buckets.getValue(overviewCategory) += CategoryCardGroup(
                    category = overviewCategory,
                    key = card.key,
                    programName = program.displayName,
                    segment = effectiveSegment,
                    cardName = card.name,
                    displayName = displayName,
                    lastDigits = card.lastDigits,
                    digitsLabel = BenefitsViewModel.digitsLabel(card.lastDigits),
                    brandColorArgb = program.brandColorArgb,
                    staleNote = benefitNote,
                    items = projectedItems,
                )
            }

            val snapshot = source.offers
            if (hasOfferSource && snapshot != null) {
                when (snapshot.status) {
                    OfferReadStatus.FAILED -> {
                        anyFailedOffers = true
                        checkedOfferCards++
                    }
                    OfferReadStatus.PARTIAL -> {
                        anyPartialOffers = true
                        checkedOfferCards++
                    }
                    OfferReadStatus.COMPLETE -> checkedOfferCards++
                    OfferReadStatus.NOT_CHECKED -> Unit
                }
                val visibleOffers = snapshot.offers
                    .filter { offer -> checkActive(); OffersBrowsing.isCurrent(offer, today) }
                    .sortedWith(offerOrder())
                if (visibleOffers.isNotEmpty()) {
                    val offerNote = when (snapshot.status) {
                        OfferReadStatus.FAILED -> "Offers update unavailable. Showing saved offers."
                        OfferReadStatus.PARTIAL -> "Offers list is incomplete."
                        OfferReadStatus.COMPLETE, OfferReadStatus.NOT_CHECKED -> null
                    }
                    buckets.getValue(BenefitsOverviewCategory.MERCHANT_OFFERS) += CategoryCardGroup(
                        category = BenefitsOverviewCategory.MERCHANT_OFFERS,
                        key = card.key,
                        programName = program.displayName,
                        segment = effectiveSegment,
                        cardName = card.name,
                        displayName = displayName,
                        lastDigits = card.lastDigits,
                        digitsLabel = BenefitsViewModel.digitsLabel(card.lastDigits),
                        brandColorArgb = program.brandColorArgb,
                        staleNote = offerNote,
                        items = visibleOffers.map { offer ->
                            CategoryOverviewItem.OfferItem(
                                listKey = offerListKey(card.key, offer),
                                cardKey = card.key,
                                offer = offer,
                                statusLabel = OffersBrowsing.stateLabel(offer, today),
                                expiryText = OffersBrowsing.expiryText(offer, locale),
                            )
                        },
                    )
                }
            }
        }

        val offersStatusNote = when {
            !hasOfferSource -> null
            anyFailedOffers -> "Some card offers could not be updated."
            anyPartialOffers -> "Some card offer lists are incomplete."
            sources.isNotEmpty() && checkedOfferCards == 0 -> "Offers have not been checked yet."
            else -> null
        }

        return BenefitsOverviewCategory.entries.map { category ->
            checkActive()
            val sortedCards = buckets.getValue(category).sortedWith(cardGroupOrder)
            CategoryOverviewSection(
                category = category,
                cards = sortedCards,
                itemCount = sortedCards.sumOf { it.items.size },
                statusNote = if (category == BenefitsOverviewCategory.MERCHANT_OFFERS) offersStatusNote else null,
            )
        }
    }
}

@Composable
internal fun BenefitsGroupingSelector(
    selectedMode: BenefitsGroupingMode,
    onSelect: (BenefitsGroupingMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = BenefitsGroupingMode.entries
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("benefitsGroupingSelector"),
    ) {
        options.forEachIndexed { index, mode ->
            val isSelected = mode == selectedMode
            SegmentedButton(
                selected = isSelected,
                onClick = { onSelect(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("groupingMode_${mode.name}")
                    .semantics {
                        selected = isSelected
                    },
            ) {
                Text(
                    mode.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun BenefitsCategoryBody(
    state: CategoryOverviewState,
    listState: LazyListState,
    collapsedCategories: Set<String>,
    collapsedCards: Set<String>,
    onToggleCategory: (BenefitsOverviewCategory) -> Unit,
    onToggleCard: (CategoryCardGroup) -> Unit,
    onOpenCard: (CardKey) -> Unit,
    onOpenOffer: (MerchantOffer) -> Unit,
    onRetry: () -> Unit,
    padding: PaddingValues,
    filterProgramId: String? = null,
    onOpenBenefit: ((CardKey, String) -> Unit)? = null,
) {
    when (state) {
        CategoryOverviewState.Loading -> Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("benefitsCategoryLoading"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Loading categorized benefits...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is CategoryOverviewState.Ready -> {
            val sections = if (filterProgramId == null) state.sections else state.sections.map { section ->
                val filteredCards = section.cards.filter { it.key.programId == filterProgramId }
                section.copy(cards = filteredCards, itemCount = filteredCards.sumOf { it.items.size })
            }
            val flatKeys = remember(sections, collapsedCategories, collapsedCards, state.readError) {
                buildList {
                    if (state.readError != null) add("catReadError")
                    sections.forEach { section ->
                        add("catHeader:${section.category.name}")
                        if (section.category.name !in collapsedCategories) {
                            if (section.statusNote != null) add("catStatus:${section.category.name}")
                            if (section.cards.isEmpty()) {
                                add("catEmpty:${section.category.name}")
                            } else {
                                section.cards.forEach { cardGroup ->
                                    add("catCard:${section.category.name}:${cardGroup.key.programId}:${cardGroup.key.cardId}")
                                    if (cardGroup.collapseKey !in collapsedCards) {
                                        cardGroup.items.forEach { add(it.listKey) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            var anchorKey by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(listState) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String }
                    .collect { key -> if (key != null) anchorKey = key }
            }
            LaunchedEffect(flatKeys) {
                if (flatKeys.isEmpty()) return@LaunchedEffect
                val currentAnchor = anchorKey
                val currentIndex = listState.firstVisibleItemIndex
                val currentOffset = listState.firstVisibleItemScrollOffset
                if (currentAnchor != null) {
                    val targetIndex = flatKeys.indexOf(currentAnchor)
                    if (targetIndex >= 0 && targetIndex != currentIndex) {
                        listState.scrollToItem(targetIndex, currentOffset)
                    } else if (targetIndex < 0 && currentIndex >= flatKeys.size) {
                        listState.scrollToItem((flatKeys.size - 1).coerceAtLeast(0), 0)
                    }
                } else if (currentIndex >= flatKeys.size) {
                    listState.scrollToItem((flatKeys.size - 1).coerceAtLeast(0), 0)
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp + padding.calculateTopPadding(),
                    bottom = padding.calculateBottomPadding() + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("benefitsCategoryList"),
            ) {
                state.readError?.let { error ->
                    item(key = "catReadError") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("benefitsCategoryError")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        ) {
                            Row(
                                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onRetry,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }
                sections.forEach { section ->
                    val categoryCollapsed = section.category.name in collapsedCategories
                    item(key = "catHeader:${section.category.name}") {
                        OverviewCategoryHeader(
                            section = section,
                            collapsed = categoryCollapsed,
                            onToggle = { onToggleCategory(section.category) },
                        )
                    }
                    if (!categoryCollapsed) {
                        section.statusNote?.let { note ->
                            item(key = "catStatus:${section.category.name}") {
                                Text(
                                    note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("categoryStatus_${section.category.name}"),
                                )
                            }
                        }
                        if (section.cards.isEmpty()) {
                            item(key = "catEmpty:${section.category.name}") {
                                Text(
                                    section.category.emptyMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp, vertical = 4.dp)
                                        .testTag("categoryEmpty_${section.category.name}"),
                                )
                            }
                        } else {
                            section.cards.forEach { cardGroup ->
                                val cardCollapsed = cardGroup.collapseKey in collapsedCards
                                item(key = "catCard:${section.category.name}:${cardGroup.key.programId}:${cardGroup.key.cardId}") {
                                    CompactCategoryCardHeader(
                                        group = cardGroup,
                                        collapsed = cardCollapsed,
                                        onOpenCard = { onOpenCard(cardGroup.key) },
                                        onToggleCard = { onToggleCard(cardGroup) },
                                    )
                                }
                                if (!cardCollapsed) {
                                    items(cardGroup.items, key = { it.listKey }) { entry ->
                                        when (entry) {
                                            is CategoryOverviewItem.BenefitItem -> Box(Modifier.padding(start = ITEM_INDENT)) {
                                                BenefitRow(entry.benefit, onOpen = onOpenBenefit?.let { open -> { open(cardGroup.key, entry.benefit.key) } })
                                            }
                                            is CategoryOverviewItem.OfferItem -> CategoryOfferTile(
                                                offer = entry.offer,
                                                statusLabel = entry.statusLabel,
                                                expiryText = entry.expiryText,
                                                onOpen = { onOpenOffer(entry.offer) },
                                                modifier = Modifier.padding(start = ITEM_INDENT),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val CARD_INDENT = 12.dp
private val ITEM_INDENT = 24.dp

@Composable
private fun OverviewCategoryHeader(
    section: CategoryOverviewSection,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    val unit = if (section.category == BenefitsOverviewCategory.MERCHANT_OFFERS) {
        if (section.itemCount == 1) "offer" else "offers"
    } else {
        if (section.itemCount == 1) "benefit" else "benefits"
    }
    Surface(
        onClick = onToggle,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("overviewCategory_${section.category.name}")
            .semantics {
                heading()
                stateDescription = if (collapsed) "Collapsed" else "Expanded"
            },
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(section.category.title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${section.itemCount} $unit",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("overviewCategoryCount_${section.category.name}"),
                    )
                }
                Text(
                    if (collapsed) "Show" else "Hide",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Icon(
                    if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                    contentDescription = null,
                )
            }
        }
    }
}

/**
 * Compact card header inside one category.
 * The body opens the exact card page; the right-hand chevron is a separate 48 dp target that only
 * collapses or expands this card within this category.
 */
@Composable
private fun CompactCategoryCardHeader(
    group: CategoryCardGroup,
    collapsed: Boolean,
    onOpenCard: () -> Unit,
    onToggleCard: () -> Unit,
) {
    val openLabel = "Open ${group.displayName} benefits"
    val toggleLabel = "${if (collapsed) "Expand" else "Collapse"} ${group.displayName} in ${group.category.title}"
    OutlinedCard(
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = CARD_INDENT)
            .testTag("categoryCard_${group.category.name}_${group.key.programId}_${group.key.cardId}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpenCard)
                    .padding(vertical = 4.dp)
                    .testTag("categoryCardBody_${group.category.name}_${group.key.programId}_${group.key.cardId}")
                    .clearAndSetSemantics {
                        contentDescription = listOfNotNull(
                            group.displayName,
                            group.contextLine,
                            "${group.items.size} ${if (group.items.size == 1) "item" else "items"}",
                            group.staleNote,
                        ).joinToString(". ")
                        role = Role.Button
                        onClick(label = openLabel) { onOpenCard(); true }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CardArtwork(
                    group.key.programId,
                    group.cardName,
                    Modifier.width(48.dp),
                    group.brandColorArgb,
                    group.lastDigits,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        group.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        group.contextLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    group.staleNote?.let { note ->
                        Text(
                            note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            IconButton(
                onClick = onToggleCard,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("categoryCardToggle_${group.category.name}_${group.key.programId}_${group.key.cardId}")
                    .semantics {
                        contentDescription = toggleLabel
                        stateDescription = if (collapsed) "Collapsed" else "Expanded"
                    },
            ) {
                Icon(
                    if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                    contentDescription = null,
                )
            }
        }
    }
}
