package com.bendourthe.milestone.domain

import android.net.TrafficStats
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 5 real-boundary check (plan v0.8.0): canonical synthetic offer snapshots for two cards with the same merchant
 * text; only the exact card whose offer is added and eligible contributes confirmed value; expiring it recomputes the
 * comparison. The repository exposes reads only, the read count is recorded, and the run sends no network traffic.
 */
@RunWith(AndroidJUnit4::class)
class PurchaseOfferLifecycleDeviceTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val now = 1_800_000_000_000L
    private val added = CardKey("amex", "1001")
    private val available = CardKey("amex", "1002")

    private fun offer(card: CardKey, enrollment: OfferEnrollment, presence: OfferPresence = OfferPresence.LISTED) =
        MerchantOffer(card, "fixture-$card", "Café Uno", "Spend \$75 or more, get \$10 back", terms = "Valid on a single purchase.",
            eligibility = OfferEligibility.ELIGIBLE, enrollment = enrollment, expiryEpochDay = today.toEpochDay() + 30, presence = presence,
            sourceFresh = true)

    private fun snapshot(card: CardKey, offer: MerchantOffer) = OfferSnapshot(card, OfferReadStatus.COMPLETE, listOf(offer), now - 60_000)

    private fun cashCard(key: CardKey) = CardCandidate(
        OwnedCardRef.Connected(key), "Card ${key.cardId}",
        CardProductRecord("p$key".lowercase().filter(Char::isLetterOrDigit), "us.synthetic", "US", "Cash", emptyList(), CardSegment.PERSONAL,
            ProductStatus.CURRENT, "c", "USD", null, RuleCoverage.REVIEWED,
            listOf(EarnRule("base", BigDecimal("0.02"), PurchaseChannel.ANY, null, null, emptyList(), null, null)),
            listOf(SourceRef("https://cards.example.com", today)), RecordReview(today, "publisher"), null),
        RewardProgram("c", "Cash", RewardUnit.CASH, "USD", null, null), null, CardAssumptions.NONE,
    )

    @Test
    fun onlyTheExactAddedCardContributesAndExpiryRecomputes() = runBlocking {
        val store = MutableStateFlow(mapOf(
            added to snapshot(added, offer(added, OfferEnrollment.ADDED)),
            available to snapshot(available, offer(available, OfferEnrollment.NOT_ADDED)),
        ))
        val reads = AtomicInteger()
        val repository = object : OffersRepository {
            override fun observeOffers(card: CardKey): Flow<OfferSnapshot> {
                reads.incrementAndGet()
                return store.map { it.getValue(card) }
            }
        }
        val txBefore = TrafficStats.getUidTxBytes(Process.myUid())
        val cards = listOf(cashCard(added), cashCard(available))
        val query = PurchaseQuery(BigDecimal("100"), "USD", "dining", PurchaseChannel.IN_PERSON, today, now, 1)
        suspend fun compare() = PurchaseOfferProjection.observe(repository, cards.map { it.ref }, "cafe uno", query.amount) { today.toEpochDay() }
            .first().let { inputs -> PurchaseRecommendation.compare(query, cards.map { it.copy(offers = inputs.getValue(it.ref)) }) }

        val before = compare()
        assertEquals(BigDecimal("12.00"), before.estimates.single { it.label == "Card 1001" }.confirmedValue)
        val notAdded = before.estimates.single { it.label == "Card 1002" }
        assertEquals(BigDecimal("2.00"), notAdded.confirmedValue)
        assertEquals(BigDecimal("12.00"), notAdded.possibleValue)
        assertEquals("Card 1001", before.winner!!.label)

        store.value = store.value + (added to snapshot(added, offer(added, OfferEnrollment.ADDED, OfferPresence.EXPIRED)))
        val after = compare()
        assertEquals(BigDecimal("2.00"), after.estimates.single { it.label == "Card 1001" }.confirmedValue)
        assertEquals(BigDecimal("2.00"), after.estimates.single { it.label == "Card 1001" }.possibleValue)

        assertEquals("no network traffic", txBefore, TrafficStats.getUidTxBytes(Process.myUid()))
        assertEquals("two reads per comparison, one per connected card, and nothing else", 4, reads.get())
    }
}
