package com.bendourthe.milestone.ui.offers

import com.bendourthe.milestone.domain.*
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

enum class OfferGrouping(val label: String) { CARD("By card"), MERCHANT("By merchant"), CATEGORY("By category") }
enum class OfferFilter(val label: String) {
    ALL("All states"), AVAILABLE("Available"), ADDED("Added"), EXPIRED("Expired"),
    INELIGIBLE("Ineligible"), ATTENTION("Needs attention"), UNLISTED("No longer listed"),
}

data class StoredOfferRow(val program: Program, val card: OffersCardUi, val offer: MerchantOffer) {
    val key = "${offer.card.programId}:${offer.card.cardId}:${offer.id}"
    val context: String get() = listOf(program.displayName, when (card.card.segment) { CardSegment.PERSONAL -> "Personal"; CardSegment.BUSINESS -> "Business"; null -> "Unclassified" }, card.title,
        card.card.lastDigits?.let { "Ending $it" } ?: "Ending unavailable").joinToString(" | ")
    override fun toString() = "StoredOfferRow(<redacted>)"
}

data class StoredOfferGroup(val key: String, val title: String, val rows: List<StoredOfferRow>)

/** Local display-only projection. Does not call a source, choose a card or issue an enrollment command. */
object OffersBrowsing {
    private val marks = Regex("\\p{M}+")
    fun normalized(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(marks, "").lowercase(Locale.ROOT)

    fun rows(programs: List<OffersProgramUi>): List<StoredOfferRow> = programs.flatMap { program ->
        program.cards.flatMap { card -> card.snapshot.offers.map { StoredOfferRow(program.program, card, it) } }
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

    fun groups(rows: List<StoredOfferRow>, grouping: OfferGrouping, query: String, filter: OfferFilter,
               today: Long = LocalDate.now().toEpochDay()): List<StoredOfferGroup> {
        val tokens = normalized(query.take(256)).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        val filtered = rows.filter { row ->
            (filter == OfferFilter.ALL || state(row.offer, today) == filter) &&
                tokens.all { token -> token in normalized(listOf(row.offer.merchant, row.offer.title,
                    row.offer.description.orEmpty(), row.offer.category ?: "Unclassified", row.card.title,
                    row.program.displayName).joinToString(" ")) }
        }
        val groups = filtered.groupBy { row -> when (grouping) {
            OfferGrouping.CARD -> "card:${row.offer.card.programId}:${row.offer.card.cardId}"
            OfferGrouping.MERCHANT -> "merchant:${normalized(row.offer.merchant.ifBlank { "Merchant unavailable" })}"
            OfferGrouping.CATEGORY -> "category:${normalized(row.offer.category?.takeIf(String::isNotBlank) ?: "Unclassified")}"
        } }
        return groups.map { (key, members) ->
            val first = members.first()
            val title = when (grouping) {
                OfferGrouping.CARD -> first.context
                OfferGrouping.MERCHANT -> first.offer.merchant.ifBlank { "Merchant unavailable" }
                OfferGrouping.CATEGORY -> first.offer.category?.takeIf(String::isNotBlank) ?: "Unclassified"
            }
            StoredOfferGroup(key, title, members.sortedWith(compareBy<StoredOfferRow> { it.offer.expiryEpochDay ?: Long.MAX_VALUE }
                .thenBy { normalized(it.offer.merchant) }.thenBy { normalized(it.card.title) }.thenBy { it.key }))
        }.sortedWith(compareBy<StoredOfferGroup> { normalized(it.title) }.thenBy { it.key })
    }
}
