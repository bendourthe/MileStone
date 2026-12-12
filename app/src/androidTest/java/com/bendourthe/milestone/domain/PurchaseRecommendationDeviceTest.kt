package com.bendourthe.milestone.domain

import android.net.TrafficStats
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 4 real-boundary check (plan v0.8.0): the actual calculator, run on the device, reproduces the seeding report's
 * synthetic comparison ($4.50 against $12.00 at $100; $1.48 and no fixed credit at $74), and the run sends no network
 * traffic and writes no file. No live issuer terms are implied by these numbers.
 */
@RunWith(AndroidJUnit4::class)
class PurchaseRecommendationDeviceTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val now = 1_800_000_000_000L

    private fun product(id: String, vararg rules: EarnRule) = CardProductRecord(
        id, "us.synthetic", "US", id, emptyList(), CardSegment.PERSONAL, ProductStatus.CURRENT, "synthetic.program", "USD", null,
        RuleCoverage.REVIEWED, rules.toList(), listOf(SourceRef("https://cards.example.com/$id", today)), RecordReview(today, "publisher"), null,
    )

    private fun rule(category: String, rate: String) = EarnRule(category, BigDecimal(rate), PurchaseChannel.ANY, null, null, emptyList(), null, null)

    private val pointsCard = CardCandidate(
        OwnedCardRef.Manual(ManualCardId("00000000-0000-4000-8000-000000000001")), "Points card",
        product("a", rule("base", "1"), rule("dining", "3")), RewardProgram("p", "Points", RewardUnit.POINTS, null, null, null), null,
        CardAssumptions(BigDecimal("0.015"), emptyList(), emptyList(), 1, 0),
    )

    private val cashCard = CardCandidate(
        OwnedCardRef.Connected(CardKey("amex", "1001")), "Cash card",
        product("b", rule("base", "0.02")), RewardProgram("c", "Cash", RewardUnit.CASH, "USD", null, null), null, CardAssumptions.NONE,
        offers = listOf(OfferInput("o1", true, OfferState.ADDED, BigDecimal("10"), null, null, BigDecimal("75"), ThresholdScope.PER_TRANSACTION,
            null, null, 1, null, null, today.toEpochDay() + 30, now - 60_000, ParseConfidence.HIGH)),
    )

    private fun query(amount: String) = PurchaseQuery(BigDecimal(amount), "USD", "dining", PurchaseChannel.IN_PERSON, today, now, 1)

    @Test
    fun theSyntheticComparisonMatchesTheSeedingReportWithoutNetworkOrWrites() {
        val filesDir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        val filesBefore = filesDir.walkTopDown().map(File::getPath).toSet()
        val uid = Process.myUid()
        val txBefore = TrafficStats.getUidTxBytes(uid)

        val at100 = PurchaseRecommendation.compare(query("100"), listOf(pointsCard, cashCard))
        val at74 = PurchaseRecommendation.compare(query("74"), listOf(pointsCard, cashCard))

        assertEquals(BigDecimal("12.00"), at100.estimates.single { it.label == "Cash card" }.confirmedValue)
        assertEquals(BigDecimal("4.50"), at100.estimates.single { it.label == "Points card" }.confirmedValue)
        assertEquals("Cash card", at100.winner!!.label)
        val cash74 = at74.estimates.single { it.label == "Cash card" }
        assertEquals(BigDecimal("1.48"), cash74.confirmedValue)
        assertEquals(BigDecimal("0.00"), cash74.components.single { it.kind == ComponentKind.OFFER }.value)
        assertEquals("Points card", at74.winner!!.label)
        assertNull(at74.estimates.firstOrNull { it.status == EstimateStatus.INCOMPLETE })

        assertEquals("no network traffic", txBefore, TrafficStats.getUidTxBytes(uid))
        assertEquals("no file written", filesBefore, filesDir.walkTopDown().map(File::getPath).toSet())
    }
}
