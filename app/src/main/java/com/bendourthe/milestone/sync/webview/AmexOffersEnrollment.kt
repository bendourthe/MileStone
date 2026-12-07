package com.bendourthe.milestone.sync.webview

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import com.bendourthe.milestone.DiagnosticLog
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.OfferAddPass
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BindingHasher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

internal class AmexOffersEnrollment(
    private val source: AmexOffersSource,
    private val profiles: WebViewProfileBackend,
    private val ledger: OfferActionLedger,
    private val store: OfferStore,
    private val choices: AmexEnrollmentChoices,
    private val keys: () -> BindingHasher,
    private val connected: suspend () -> Boolean,
    private val order: suspend () -> List<CardKey>,
    private val intercept: ((WebResourceRequest) -> WebResourceResponse?)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val running = Mutex()

    private class RunStats {
        var clicked = 0
        var settled = 0
        var reloaded = 0
        val skips = linkedMapOf<String, Int>()
        fun skip(reason: String) { skips[reason] = (skips[reason] ?: 0) + 1 }
    }

    private class EnrollmentCampaign(
        val id: String,
        val title: String,
        val cards: List<AmexEnrollmentInventory.CardOffers>,
        val priorAddedCount: Int,
    )

    private class CandidateAnalysis(
        val campaigns: List<EnrollmentCampaign>,
        val eligibleRaw: Int,
        val reofferedAfterAdded: Int,
        val filteredAmbiguous: Int,
        val filteredConflicting: Int,
    )

    private fun analyzeCandidates(inventory: AmexEnrollmentInventory, today: Long): CandidateAnalysis {
        val addedCountById = mutableMapOf<String, Int>()
        val eligible = linkedMapOf<String, MutableList<AmexEnrollmentInventory.CardOffers>>()
        val titles = mutableMapOf<String, String>()
        val conflictingTitles = mutableSetOf<String>()
        val displayKeysByCard = mutableMapOf<String, MutableMap<CardKey, MutableSet<String>>>()
        for (card in inventory.cards) for (row in card.read.offers) {
            if (!row.sourceFresh || row.expiryEpochDay?.let { it < today } == true) continue
            if (row.enrollment == OfferEnrollment.ADDED) {
                addedCountById[row.id] = (addedCountById[row.id] ?: 0) + 1
            }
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
        val ambiguous = displayKeysByCard.values.filter { it.size > 1 && it.values.distinct().size > 1 }
            .flatMapTo(mutableSetOf()) { it.values.flatten() }
        var reofferedAfterAdded = 0
        var filteredAmbiguous = 0
        var filteredConflicting = 0
        val campaigns = mutableListOf<EnrollmentCampaign>()
        for ((id, matches) in eligible) {
            when {
                id in ambiguous -> filteredAmbiguous++
                id in conflictingTitles -> filteredConflicting++
                else -> {
                    val priorAdded = addedCountById[id] ?: 0
                    if (priorAdded > 0) reofferedAfterAdded++
                    campaigns += EnrollmentCampaign(id, titles.getValue(id), matches, priorAdded)
                }
            }
        }
        return CandidateAnalysis(campaigns, eligible.size, reofferedAfterAdded, filteredAmbiguous, filteredConflicting)
    }

    suspend fun run(host: WebViewHost, active: () -> Boolean, progress: (CardKey, Int, Int) -> Unit): OfferAddPass {
        if (!running.tryLock()) return OfferAddPass()
        try {
            if (!active() || !connected() || !ledger.observeControls().first().enabled) {
                choices.clear()
                return OfferAddPass()
            }
            val inventory = source.takeInventory(host) ?: run {
                choices.clear()
                return OfferAddPass()
            }
            var lastTime = 0L
            fun nextTime(): Long {
                lastTime = maxOf(clock(), lastTime + 1)
                return lastTime
            }
            ledger.recoverForProgram("amex", nextTime())
            val sorted = order().withIndex().associate { it.value to it.index }
            val analysis = analyzeCandidates(inventory, LocalDate.now().toEpochDay())
            val campaigns = analysis.campaigns
            val questions = campaigns.filter { it.cards.size > 1 }.map { campaign ->
                AmexEnrollmentChoices.Choice(campaign.id, campaign.title, campaign.cards.map { it.option }
                    .sortedBy { sorted[it.key] ?: Int.MAX_VALUE })
            }
            // Invalidate approvals when live eligible products change. Present new choices after automatic work.
            val scope = keys().hash("amex:offer-member", "amex")
            val confirmed = mutableSetOf<OfferActionTarget>()
            val stats = RunStats()
            val selected = campaigns.mapNotNull { campaign ->
                val eligible = campaign.cards.mapTo(mutableSetOf()) { it.option.binding }
                val binding = eligible.singleOrNull() ?: choices.selected(campaign.id, eligible)
                campaign.cards.singleOrNull { it.option.binding == binding }?.let { card ->
                    val campaignHash = if (campaign.priorAddedCount > 0) {
                        keys().hash("amex:offer-wave", "${campaign.id}:${campaign.priorAddedCount}")
                    } else campaign.id
                    val rule = OfferRestriction.Exclusive(scope, campaignHash, true, eligible, selectedCard = binding)
                    Triple(card, campaign.id, rule)
                }
            }
            var processed = 0
            for (card in inventory.cards) {
                currentCoroutineContext().ensureActive()
                if (!active() || !connected()) break
                val uncertain = ledger.observeCardWork(card.read.card).first().filter {
                    it.state == OfferActionState.UNKNOWN && it.target.source == card.read.source
                }
                val uncertainIds = uncertain.mapTo(hashSetOf()) { it.target.key.offerId }
                // Discovery read both issuer tabs after these earlier attempts. Resolve a positive Add control,
                // but never retry that offer in the same pass that resolved its uncertain outcome.
                val availableIds = card.read.offers.filter { it.sourceFresh && it.enrollment == OfferEnrollment.NOT_ADDED }
                    .mapTo(hashSetOf()) { it.id }
                for (work in uncertain.filter { it.target.key.offerId in availableIds }) {
                    val target = work.target.copy(generation = card.read.generation)
                    ledger.reconcile(work.id, OfferEnrollmentConfirmation(target, card.read.observedEpochMs,
                        OfferEnrollment.NOT_ADDED), maxOf(nextTime(), card.read.observedEpochMs))
                }
                val targets = selected.filter { it.first === card && it.second !in uncertainIds }
                if (targets.isEmpty() && uncertain.isEmpty()) continue
                host.withAttachedWebView { view ->
                    val profile = ConnectionSessions.profileName("amex")
                    WebViewConfig.configure(view, profile)
                    profiles.register(profile, view)
                    try {
                        val document = AmexOffersSource.Document(view, intercept)
                        if (targets.isNotEmpty()) {
                            if (document.onCard(card.page, true)) {
                                for ((index, triple) in targets.withIndex()) {
                                    currentCoroutineContext().ensureActive()
                                    if (!active() || !connected()) break
                                    val (_, id, rule) = triple
                                    progress(card.read.card, processed, selected.size)
                                    add(document, card, id, rule, active, hasMore = index + 1 < targets.size,
                                        nextTime = ::nextTime, stats = stats)
                                    processed++
                                    progress(card.read.card, processed, selected.size)
                                }
                            } else {
                                stats.skip("onCard-available")
                            }
                        }
                        if (active() && connected()) confirm(document, card, confirmed, active, ::nextTime, stats)
                    } finally {
                        view.stopLoading()
                        profiles.unregister(profile, view)
                    }
                }
            }
            if (active() && connected() && ledger.observeControls().first().enabled) choices.publish(questions)
            DiagnosticLog.i("MileStoneOffers",
                "amex enrollment: cards=${inventory.cards.size} eligibleRaw=${analysis.eligibleRaw} " +
                    "reoffered=${analysis.reofferedAfterAdded} filteredAmbiguous=${analysis.filteredAmbiguous} " +
                    "filteredConflicting=${analysis.filteredConflicting} campaigns=${campaigns.size} " +
                    "selected=${selected.size} questions=${questions.size} clicked=${stats.clicked} " +
                    "settled=${stats.settled} reloaded=${stats.reloaded} confirmed=${confirmed.size} skips=${stats.skips}")
            return OfferAddPass(confirmed.size, (selected.size - confirmed.size).coerceAtLeast(0), confirmed)
        } finally { running.unlock() }
    }

    private suspend fun awaitCompleteAvailable(reader: AmexOffersPageReader, card: AmexOffersPageReader.Card,
        active: () -> Boolean, timeoutMs: Long): AmexOffersPageReader.Available? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!active() || !connected()) return null
            val live = reader.available(card)?.takeIf { it.complete }
            if (live != null) return live
            if (System.currentTimeMillis() >= deadline) return null
            delay(150)
        }
    }

    private suspend fun add(document: AmexOffersSource.Document, card: AmexEnrollmentInventory.CardOffers, id: String,
        rule: OfferRestriction.Exclusive, active: () -> Boolean, hasMore: Boolean,
        nextTime: () -> Long, stats: RunStats) {
        val reader = document.reader
        val hasher = keys()
        val live = awaitCompleteAvailable(reader, card.page, active, timeoutMs = 15_000) ?: run {
            stats.skip("available-timeout")
            return
        }
        val row = live.rows.singleOrNull { hasher.hash("amex:offer", it.id) == id } ?: run {
            stats.skip("row-missing")
            return
        }
        val previous = card.read.offers.singleOrNull { it.id == id && it.enrollment == OfferEnrollment.NOT_ADDED } ?: run {
            stats.skip("prev-missing")
            return
        }
        if (row.title != previous.title || row.expiration != previous.expiryLabel || !active() || !connected()) {
            stats.skip("metadata-mismatch")
            return
        }
        val fresh = OfferRead(card.read.source, card.read.card, card.read.generation, nextTime(),
            OfferReadStatus.PARTIAL, listOf(previous))
        if (store.applyRead(fresh) != OfferWrite.APPLIED) {
            stats.skip("apply-rejected")
            return
        }
        ledger.enqueueRead(fresh)
        val work = ledger.observeCardWork(fresh.card).first().singleOrNull { it.target.key.offerId == id } ?: run {
            stats.skip("work-missing")
            return
        }
        val request = "r_" + UUID.randomUUID().toString().replace("-", "")
        val controls = ledger.controls(fresh.card)
        if (!controls.enabled || !controls.cardEnabled) {
            stats.skip("controls-off")
            return
        }
        if (ledger.reserve(work.id, request, rule, nextTime()) !is OfferReservation.Reserved) {
            stats.skip("reserve-denied")
            return
        }
        var attempted = false
        var dispatched = false
        try {
            dispatched = reader.clickReserved(work.target, card.page, hasher, row) {
                if (!active() || !connected()) false
                else {
                    val attemptAt = nextTime()
                    attempted = ledger.markAttempted(work.id, request, controls.revision, attemptAt)
                    attempted && active() && ledger.verifyAttempt(work.id, request, controls.revision, attemptAt)
                }
            }
        } finally {
            withContext(NonCancellable) {
                if (attempted) ledger.markUnknown(work.id, request, nextTime())
                else ledger.releaseBeforeDispatch(work.id, request, OfferPendingReason.UNAVAILABLE, nextTime())
            }
        }
        if (!dispatched) {
            stats.skip("click-false")
            return
        }
        stats.clicked++
        var polls = 0
        var settle = "timeout"
        val deadline = System.currentTimeMillis() + 8_000L
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!active() || !connected()) {
                settle = "inactive"
                break
            }
            val state = reader.actionState(card.page, row.id)
            if (state == "removed" || state == "dialog" || state == "wrong_page") {
                settle = state
                break
            }
            if (System.currentTimeMillis() >= deadline) break
            polls++
            delay(150)
        }
        if (settle == "removed") {
            stats.settled++
            if (hasMore) {
                // Wait briefly for offersList to update; if Amex removed the button without updating
                // offersList in place, reload /offers on this card so the next target sees a complete list.
                val readyAfter = awaitCompleteAvailable(reader, card.page, active, timeoutMs = 2_500)
                if (readyAfter == null && active() && connected()) {
                    stats.reloaded++
                    document.onCard(card.page, true)
                }
            } else if (polls > 0) {
                delay(300)
            }
        } else {
            stats.skip("settle-$settle")
        }
    }

    private suspend fun confirm(document: AmexOffersSource.Document, card: AmexEnrollmentInventory.CardOffers,
        confirmed: MutableSet<OfferActionTarget>, active: () -> Boolean, nextTime: () -> Long, stats: RunStats) {
        val hasher = keys()
        for (attempt in 0..1) {
            val waiting = ledger.observeCardWork(card.read.card).first().filter {
                it.state == OfferActionState.UNKNOWN && it.target.source == card.read.source
            }
            if (waiting.isEmpty()) return
            if (attempt > 0) delay(1_000)
            if (!active() || !connected()) return
            if (!document.onCard(card.page, false)) {
                stats.skip("confirm-onCard")
                return
            }
            val rows = AmexOffersSource.awaitReady { document.reader.added(card.page) } ?: run {
                stats.skip("confirm-added-null")
                return
            }
            if (!connected()) return
            val offers = rows.map { it.stored(card.read.card, hasher, OfferEnrollment.ADDED) }
            val time = nextTime()
            val read = OfferRead(card.read.source, card.read.card, card.read.generation, time, OfferReadStatus.PARTIAL, offers)
            if (store.applyRead(read) != OfferWrite.APPLIED) {
                stats.skip("confirm-apply-rejected")
                return
            }
            val observed = offers.mapTo(hashSetOf()) { it.id }
            val matching = waiting.filter { it.target.key.offerId in observed }
            for (work in matching) {
                val target = work.target.copy(source = read.source, generation = read.generation)
                if (ledger.reconcile(work.id, OfferEnrollmentConfirmation(target, time, OfferEnrollment.ADDED), nextTime()))
                    confirmed += target
            }
            if (matching.size == waiting.size) return
        }
    }
}
