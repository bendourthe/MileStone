package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.domain.*
import java.text.Normalizer
import java.time.LocalDate
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class OfferSort(val label: String) { ALPHABETICAL("Alphabetical"), CARD("By card"), EXPIRY("Expiring soon") }

enum class OfferGrouping(val label: String) { CARD("By card"), MERCHANT("By merchant"), CATEGORY("By category") }
enum class OfferFilter(val label: String) {
    ALL("All states"), AVAILABLE("Available"), ADDED("Added"), EXPIRED("Expired"),
    INELIGIBLE("Ineligible"), ATTENTION("Needs attention"), UNLISTED("No longer listed"),
}

data class StoredOfferRow(val program: Program, val card: OffersCardUi, val offer: MerchantOffer) {
    val key = "${offer.card.programId}:${offer.card.cardId}:${offer.id}"
    val context: String get() = listOf(program.displayName, when (card.card.segment) { CardSegment.PERSONAL -> "Personal"; CardSegment.BUSINESS -> "Business"; null -> "Unclassified" }, card.title,
        card.card.lastDigits?.let { "Ending $it" } ?: "Ending unavailable").joinToString(" | ")
    internal val searchText by lazy { OffersBrowsing.normalized(listOf(offer.merchant, offer.title,
        offer.description.orEmpty(), offer.category ?: "Unclassified", card.title, program.displayName).joinToString(" ")) }
    internal val merchantSortKey by lazy { OffersBrowsing.normalized(offer.merchant) }
    internal val titleSortKey by lazy { OffersBrowsing.normalized(offer.title) }
    internal val contextSortKey by lazy { OffersBrowsing.normalized(context) }
    internal val cardSortKey by lazy { OffersBrowsing.normalized(card.title) }
    internal val merchantGroupKey by lazy { "merchant:${OffersBrowsing.normalized(offer.merchant.ifBlank { "Merchant unavailable" })}" }
    internal val categoryGroupKey by lazy { "category:${OffersBrowsing.normalized(offer.category?.takeIf(String::isNotBlank) ?: "Unclassified")}" }
    override fun toString() = "StoredOfferRow(<redacted>)"
}

data class StoredOfferGroup(val key: String, val title: String, val rows: List<StoredOfferRow>)

/** Local display-only projection. Does not call a source, choose a card or issue an enrollment command. */
object OffersBrowsing {
    private val marks = Regex("\\p{M}+")
    /** Keep issuer wording, but present machine dates as readable expiration dates. */
    fun expiryText(offer: MerchantOffer, locale: Locale = Locale.getDefault()): String? {
        val raw = offer.expiryLabel?.trim()?.takeIf(String::isNotEmpty)
        val date = offer.expiryEpochDay?.let { runCatching { LocalDate.ofEpochDay(it) }.getOrNull() }
            ?: raw?.let { text ->
                runCatching { LocalDate.parse(text) }.getOrNull()
                    ?: runCatching { OffsetDateTime.parse(text).toLocalDate() }.getOrNull()
                    ?: if (text.length in setOf(10, 13) && text.all(Char::isDigit)) runCatching {
                        val instant = if (text.length == 13) Instant.ofEpochMilli(text.toLong()) else Instant.ofEpochSecond(text.toLong())
                        instant.atOffset(ZoneOffset.UTC).toLocalDate()
                    }.getOrNull() else null
            }
        return date?.let { "Ends " + DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(it) } ?: raw
    }

    fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(marks, "").lowercase(Locale.ROOT)

    fun isCurrent(offer: MerchantOffer, today: Long = LocalDate.now().toEpochDay()): Boolean =
        offer.isCurrentAdded(today)

    fun rows(programs: List<OffersProgramUi>, checkActive: () -> Unit = {}): List<StoredOfferRow> = buildList {
        programs.forEach { program -> program.cards.forEach { card -> card.snapshot.offers.forEach { offer ->
            checkActive()
            add(StoredOfferRow(program.program, card, offer))
        } } }
    }

    suspend fun rowsInBackground(programs: List<OffersProgramUi>, currentOnly: Boolean = false,
                                 today: Long = LocalDate.now().toEpochDay()): List<StoredOfferRow> = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        val stored = rows(programs) { context.ensureActive() }
        if (currentOnly) stored.filter { context.ensureActive(); isCurrent(it.offer, today) } else stored
    }

    suspend fun groupsInBackground(rows: List<StoredOfferRow>, grouping: OfferGrouping, query: String, filter: OfferFilter,
                                  today: Long = LocalDate.now().toEpochDay(), order: OfferSort = OfferSort.ALPHABETICAL,
                                  flat: Boolean = false): List<StoredOfferGroup> = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        groups(rows, grouping, query, filter, today, order, flat) { context.ensureActive() }
    }

    suspend fun sortedCardOffers(offers: List<MerchantOffer>, order: OfferSort): List<MerchantOffer> = withContext(Dispatchers.Default) {
        val context = currentCoroutineContext()
        val prepared = offers.map { offer -> context.ensureActive(); Triple(offer, normalized(offer.merchant), normalized(offer.title)) }
        val alphabetical = compareBy<Triple<MerchantOffer, String, String>> { it.second }.thenBy { it.third }
            .thenBy { it.first.expiryEpochDay ?: Long.MAX_VALUE }.thenBy { it.first.id }
        val comparator = if (order == OfferSort.EXPIRY)
            compareBy<Triple<MerchantOffer, String, String>> { it.first.expiryEpochDay ?: Long.MAX_VALUE }.then(alphabetical) else alphabetical
        prepared.sortedWith { left, right -> context.ensureActive(); comparator.compare(left, right) }
            .map { context.ensureActive(); it.first }
    }

    fun state(offer: MerchantOffer, today: Long = LocalDate.now().toEpochDay()): OfferFilter = when {
        offer.presence == OfferPresence.NO_LONGER_LISTED -> OfferFilter.UNLISTED
        offer.expiryEpochDay?.let { it < today } == true -> OfferFilter.EXPIRED
        !offer.sourceFresh -> OfferFilter.ATTENTION
        offer.enrollment == OfferEnrollment.ADDED -> OfferFilter.ADDED
        offer.eligibility == OfferEligibility.INELIGIBLE -> OfferFilter.INELIGIBLE
        offer.eligibility == OfferEligibility.ELIGIBLE && offer.enrollment == OfferEnrollment.NOT_ADDED -> OfferFilter.AVAILABLE
        else -> OfferFilter.ATTENTION
    }

    fun stateLabel(offer: MerchantOffer, today: Long = LocalDate.now().toEpochDay()): String {
        val state = state(offer, today)
        return if (state == OfferFilter.ATTENTION && offer.lastConfirmedAddedEpochMs != null) "Added previously; needs update" else state.label
    }

    /** Retain unchanged display rows while background work replaces a snapshot, using current admission and metadata. */
    fun retainedGroups(previous: List<StoredOfferGroup>, programs: List<OffersProgramUi>, currentOnly: Boolean,
                       filter: OfferFilter = OfferFilter.ALL, today: Long = LocalDate.now().toEpochDay()): List<StoredOfferGroup> {
        val current = rows(programs).associateBy { it.key }
        return previous.mapNotNull { group ->
            val retained = group.rows.mapNotNull row@ { old ->
                val fresh = current[old.key] ?: return@row null
                if (!sameVisibleOffer(old.offer, fresh.offer) || old.context != fresh.context ||
                    old.card.card.name != fresh.card.card.name ||
                    currentOnly && !isCurrent(fresh.offer, today) ||
                    filter != OfferFilter.ALL && state(fresh.offer, today) != filter) null else fresh
            }
            if (retained.isEmpty()) null else group.copy(rows = retained)
        }
    }

    fun retainedCardOffers(previous: List<MerchantOffer>, current: List<MerchantOffer>,
                           today: Long = LocalDate.now().toEpochDay()): List<MerchantOffer> {
        val byId = current.associateBy { it.id }
        return previous.mapNotNull { old -> byId[old.id]?.takeIf { fresh ->
            sameVisibleOffer(old, fresh) && isCurrent(fresh, today)
        } }
    }

    // Freshness, eligibility and confirmation timestamps are not tile content; current filters are checked separately.
    private fun sameVisibleOffer(old: MerchantOffer, fresh: MerchantOffer): Boolean =
        old.card == fresh.card && old.id == fresh.id && old.sourceVersion == fresh.sourceVersion &&
            old.merchant == fresh.merchant && old.title == fresh.title && old.description == fresh.description &&
            old.terms == fresh.terms && old.expiryLabel == fresh.expiryLabel && old.expiryEpochDay == fresh.expiryEpochDay &&
            old.category == fresh.category

    fun groups(rows: List<StoredOfferRow>, grouping: OfferGrouping, query: String, filter: OfferFilter,
               today: Long = LocalDate.now().toEpochDay(), order: OfferSort = OfferSort.ALPHABETICAL,
               flat: Boolean = false, checkActive: () -> Unit = {}): List<StoredOfferGroup> {
        val tokens = normalized(query.take(256)).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        val membersByKey = linkedMapOf<String, MutableList<StoredOfferRow>>()
        rows.forEach { row ->
            checkActive()
            if ((filter == OfferFilter.ALL || state(row.offer, today) == filter) && tokens.all { it in row.searchText }) {
                val key = if (flat) "all" else when (grouping) {
                    OfferGrouping.CARD -> "card:${row.offer.card.programId}:${row.offer.card.cardId}"
                    OfferGrouping.MERCHANT -> row.merchantGroupKey
                    OfferGrouping.CATEGORY -> row.categoryGroupKey
                }
                membersByKey.getOrPut(key) { mutableListOf() }.add(row)
            }
        }
        val alphabetical = compareBy<StoredOfferRow> { it.merchantSortKey }.thenBy { it.titleSortKey }
            .thenBy { it.offer.expiryEpochDay ?: Long.MAX_VALUE }.thenBy { it.cardSortKey }.thenBy { it.key }
        val rowOrder = when (order) {
            OfferSort.ALPHABETICAL -> alphabetical
            OfferSort.CARD -> compareBy<StoredOfferRow> { it.cardSortKey }.thenBy { it.contextSortKey }
                .thenBy { it.offer.card.cardId }.then(alphabetical)
            OfferSort.EXPIRY -> compareBy<StoredOfferRow> { it.offer.expiryEpochDay ?: Long.MAX_VALUE }.then(alphabetical)
        }
        val groups = membersByKey.map { (key, members) ->
            checkActive()
            val first = members.first()
            val title = if (flat) "All offers" else when (grouping) {
                OfferGrouping.CARD -> first.context
                OfferGrouping.MERCHANT -> first.offer.merchant.ifBlank { "Merchant unavailable" }
                OfferGrouping.CATEGORY -> first.offer.category?.takeIf(String::isNotBlank) ?: "Unclassified"
            }
            val sorted = members.sortedWith { left, right -> checkActive(); rowOrder.compare(left, right) }
            val titleSortKey = if (flat) "" else when (grouping) {
                OfferGrouping.CARD -> first.contextSortKey
                OfferGrouping.MERCHANT -> first.merchantGroupKey.removePrefix("merchant:")
                OfferGrouping.CATEGORY -> first.categoryGroupKey.removePrefix("category:")
            }
            titleSortKey to StoredOfferGroup(key, title, sorted)
        }
        val groupOrder = compareBy<Pair<String, StoredOfferGroup>> { it.first }.thenBy { it.second.key }
        return groups.sortedWith { left, right -> checkActive(); groupOrder.compare(left, right) }.map { checkActive(); it.second }
    }
}
