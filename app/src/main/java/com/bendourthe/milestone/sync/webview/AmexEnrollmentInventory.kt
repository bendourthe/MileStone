package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost

internal class AmexEnrollmentInventory(host: WebViewHost, val cards: List<CardOffers>) {
    private val screen = java.lang.ref.WeakReference(host)
    val host: WebViewHost? get() = screen.get()

    class CardOffers(val page: AmexOffersPageReader.Card, val read: OfferRead, val product: String) {
        val option = AmexEnrollmentChoices.CardOption(read.card, product, read.source.accountHash)
    }

    class Campaign(val id: String, val title: String, val cards: List<CardOffers>)

    class Analysis(
        val campaigns: List<Campaign>,
        val eligibleRaw: Int,
        val filteredAdded: Int,
        val filteredAmbiguous: Int,
        val filteredConflicting: Int,
    )

    /** Compare issuer offer IDs across the complete set of cards for one signed-in member. */
    fun candidates(today: Long): List<Campaign> = analyze(today).campaigns

    /** Returns eligible campaigns along with count-only filter reasons (no offer text or IDs). */
    fun analyze(today: Long): Analysis {
        val added = mutableSetOf<String>()
        val eligible = linkedMapOf<String, MutableList<CardOffers>>()
        val titles = mutableMapOf<String, String>()
        val conflictingTitles = mutableSetOf<String>()
        val displayKeysByCard = mutableMapOf<String, MutableMap<CardKey, MutableSet<String>>>()
        for (card in cards) for (row in card.read.offers) {
            if (!row.sourceFresh || row.expiryEpochDay?.let { it < today } == true) continue
            if (row.enrollment == OfferEnrollment.ADDED) added += row.id
            val displayKey = row.merchant.trim().lowercase(java.util.Locale.ROOT) + "\u0000" +
                row.title.trim().lowercase(java.util.Locale.ROOT)
            displayKeysByCard.getOrPut(displayKey) { mutableMapOf() }
                .getOrPut(card.read.card) { mutableSetOf() } += row.id
            if (row.enrollment == OfferEnrollment.NOT_ADDED && row.eligibility == OfferEligibility.ELIGIBLE) {
                eligible.getOrPut(row.id) { mutableListOf() } += card
                val previous = titles.putIfAbsent(row.id, row.title)
                if (previous != null && !previous.trim().equals(row.title.trim(), ignoreCase = true)) conflictingTitles += row.id
            }
        }
        // The same merchant and headline with different issuer IDs on different cards cannot prove uniqueness.
        val ambiguous = displayKeysByCard.values.filter { it.size > 1 && it.values.distinct().size > 1 }
            .flatMapTo(mutableSetOf()) { it.values.flatten() }
        var filteredAdded = 0
        var filteredAmbiguous = 0
        var filteredConflicting = 0
        val campaigns = mutableListOf<Campaign>()
        for ((id, matches) in eligible) {
            when {
                id in added -> filteredAdded++
                id in ambiguous -> filteredAmbiguous++
                id in conflictingTitles -> filteredConflicting++
                else -> campaigns += Campaign(id, titles.getValue(id), matches)
            }
        }
        return Analysis(campaigns, eligible.size, filteredAdded, filteredAmbiguous, filteredConflicting)
    }
}
