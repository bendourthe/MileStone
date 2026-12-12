package com.bendourthe.milestone.domain

import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Canonical offers to calculator inputs: exact card, lifecycle states and freshness (plan v0.8.0 T014). */
class PurchaseOfferProjectionTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val now = 1_800_000_000_000L
    private val cardA = CardKey("amex", "1001")
    private val cardB = CardKey("amex", "1002")

    private fun offer(card: CardKey, id: String = "o1", enrollment: OfferEnrollment = OfferEnrollment.ADDED,
                      presence: OfferPresence = OfferPresence.LISTED, eligibility: OfferEligibility = OfferEligibility.ELIGIBLE,
                      expiry: Long? = today.toEpochDay(), title: String = "Spend \$75 or more, get \$10 back",
                      terms: String? = "Valid on a single purchase.", fresh: Boolean = true) =
        MerchantOffer(card, id, "Café Uno", title, terms = terms, eligibility = eligibility, enrollment = enrollment,
            expiryEpochDay = expiry, presence = presence, sourceFresh = fresh)

    private fun snapshot(card: CardKey, vararg offers: MerchantOffer, status: OfferReadStatus = OfferReadStatus.COMPLETE) =
        OfferSnapshot(card, status, offers.toList(), observedEpochMs = now - 60_000)

    private fun project(s: OfferSnapshot, merchant: String? = "cafe uno", amount: String = "100") =
        PurchaseOfferProjection.project(s, merchant, BigDecimal(amount), today.toEpochDay())

    @Test
    fun anAddedFreshSingleUseOfferIsConfirmable() {
        val input = project(snapshot(cardA, offer(cardA))).single()
        assertEquals(OfferState.ADDED, input.state)
        assertEquals(BigDecimal("10"), input.fixedAmount)
        assertEquals(BigDecimal("75"), input.minimumSpend)
        assertEquals(ThresholdScope.PER_TRANSACTION, input.thresholdScope)
        assertEquals(1, input.remainingRedemptions)
        assertEquals(now - 60_000, input.lastConfirmedEpochMs)
        assertEquals(ParseConfidence.HIGH, input.confidence)
    }

    @Test
    fun lifecycleStatesMapConservatively() {
        assertEquals(OfferState.AVAILABLE, project(snapshot(cardA, offer(cardA, enrollment = OfferEnrollment.NOT_ADDED))).single().state)
        assertEquals(OfferState.UNKNOWN, project(snapshot(cardA, offer(cardA, enrollment = OfferEnrollment.UNKNOWN))).single().state)
        assertEquals(OfferState.EXPIRED, project(snapshot(cardA, offer(cardA, presence = OfferPresence.EXPIRED))).single().state)
        assertEquals(OfferState.EXPIRED, project(snapshot(cardA, offer(cardA, expiry = today.toEpochDay() - 1))).single().state)
        assertEquals(OfferState.NO_LONGER_LISTED, project(snapshot(cardA, offer(cardA, presence = OfferPresence.NO_LONGER_LISTED))).single().state)
        assertEquals(OfferState.INELIGIBLE, project(snapshot(cardA, offer(cardA, eligibility = OfferEligibility.INELIGIBLE))).single().state)
    }

    @Test
    fun partialOrStaleReadsAndMultiUseOffersAreNotConfirmed() {
        val partial = project(snapshot(cardA, offer(cardA), status = OfferReadStatus.PARTIAL)).single()
        assertEquals(null, partial.lastConfirmedEpochMs)
        assertEquals(null, partial.remainingRedemptions)
        assertEquals(null, project(snapshot(cardA, offer(cardA, fresh = false))).single().lastConfirmedEpochMs)
        val multi = project(snapshot(cardA, offer(cardA, title = "Get 20% back", terms = "Up to a total of \$40. Up to 3 times."))).single()
        assertEquals(null, multi.remainingRedemptions)
    }

    @Test
    fun onlyTheNamedMerchantCountsAndNoMerchantMeansNoOffer() {
        assertTrue(project(snapshot(cardA, offer(cardA)), merchant = "Cafe Dos").isEmpty())
        assertTrue(project(snapshot(cardA, offer(cardA)), merchant = null).isEmpty())
        assertEquals(1, project(snapshot(cardA, offer(cardA)), merchant = "CAFÉ  UNO!").size)
    }

    @Test
    fun pointsPerDollarBecomePointsForThisPurchaseWithinTheCap() {
        val perDollar = offer(cardA, title = "Earn +3 Membership Rewards points per eligible dollar spent", terms = "Up to 600 points.")
        assertEquals(BigDecimal("300"), project(snapshot(cardA, perDollar), amount = "100").single().points)
        assertEquals(BigDecimal("600"), project(snapshot(cardA, perDollar), amount = "500").single().points)
    }

    @Test
    fun eachCardGetsOnlyItsOwnOffersAndRecomputesOnLifecycleChanges() = runTest {
        val store = MutableStateFlow(mapOf(
            cardA to snapshot(cardA, offer(cardA)),
            cardB to snapshot(cardB, offer(cardB, enrollment = OfferEnrollment.NOT_ADDED)),
        ))
        val repository = OffersRepository { card -> store.map { it.getValue(card) } }
        val manual = OwnedCardRef.Manual(ManualCardId("00000000-0000-4000-8000-000000000009"))
        val refs = listOf(OwnedCardRef.Connected(cardA), OwnedCardRef.Connected(cardB), manual)
        val flow = PurchaseOfferProjection.observe(repository, refs, "Cafe Uno", BigDecimal("100")) { today.toEpochDay() }

        val first = flow.first()
        assertEquals(OfferState.ADDED, first.getValue(OwnedCardRef.Connected(cardA)).single().state)
        assertEquals(OfferState.AVAILABLE, first.getValue(OwnedCardRef.Connected(cardB)).single().state)
        assertEquals(emptyList<OfferInput>(), first.getValue(manual))

        store.value = store.value + (cardA to snapshot(cardA, offer(cardA, presence = OfferPresence.EXPIRED)))
        assertEquals(OfferState.EXPIRED, flow.first().getValue(OwnedCardRef.Connected(cardA)).single().state)
    }
}
