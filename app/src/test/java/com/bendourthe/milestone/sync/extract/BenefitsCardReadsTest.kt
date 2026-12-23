package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.sync.BenefitsRead
import com.bendourthe.milestone.sync.extract.BenefitsCardReads.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The per-card state table of ADR-0008's 2026-11-12 amendment, one transition per test. */
class BenefitsCardReadsTest {
    private val reads = BenefitsCardReads()

    private fun tracker(title: String) = BenefitDraft(BenefitSection.CREDIT_EARNED, title, 0, 5_000, 5_000, null, completed = false)
    private fun listed(key: String) = BenefitDraft(BenefitSection.LISTED, key, null, null, null, null, completed = false, issuerKey = key)
    private fun ready(kind: String, reason: String = "stable") = PageDiagnostics(kind, 0, 0, 0, true, false, true, false, reason)

    private fun rewards(digits: String, next: String? = null) =
        BridgeMessage.Benefits(digits, "rewards", listOf(tracker("Hotel Credit")), ready("rewards"), next)

    private fun viewAll(digits: String, vararg keys: String, reason: String = "stable") =
        BridgeMessage.Benefits(digits, "viewAll", listOf(tracker("Repeated tracker")) + keys.map(::listed), ready("viewAll", reason))

    @Test
    fun aRewardsReadWithoutNextCompletesTheCardForTheTrackerSectionsOnly() {
        assertEquals(Step.Done("42005", "read"), reads.onBenefits(rewards("42005")))
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])
    }

    @Test
    fun aFinishedRewardsTrackerIsNamedFromTheJoinedViewAllList() {
        val finished = BenefitDraft(BenefitSection.SPEND_PROGRESS, "Congratulations!", null, null, null, null, completed = true,
            description = "You've earned a Free Night Reward.")
        reads.onBenefits(BridgeMessage.Benefits("42005", "rewards", listOf(finished), ready("rewards"), "viewAll"))
        assertEquals(listOf("Congratulations!"), reads.benefits.getValue("42005").map { it.title })
        val list = BenefitDraft(BenefitSection.LISTED, "Earn a Free Night Reward", null, null, null, null, completed = false, issuerKey = "free-night")
        reads.onBenefits(BridgeMessage.Benefits("42005", "viewAll", listOf(list), ready("viewAll")))
        assertEquals(listOf("Earn a Free Night Reward", "Earn a Free Night Reward"), reads.benefits.getValue("42005").map { it.title })
    }

    @Test
    fun anActivityReadCoversEverySection() {
        val step = reads.onBenefits(BridgeMessage.Benefits("71008", "activity", listOf(tracker("A"), listed("lounge")), ready("activity")))
        assertEquals(Step.Done("71008", "read"), step)
        assertEquals(BenefitsRead.ALL_SECTIONS, reads.sectionsRead["71008"])
    }

    @Test
    fun theViewAllListJoinsTheHeldTrackers() {
        assertEquals(Step.AwaitingViewAll, reads.onBenefits(rewards("42005", next = "viewAll")))
        assertEquals("42005", reads.awaitingViewAll)
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])

        assertEquals(Step.Done("42005", "read"), reads.onBenefits(viewAll("42005", "lounge", "status")))
        // The view-all page's own trackers are ignored: the Rewards page supplied them.
        assertEquals(listOf("Hotel Credit", "lounge", "status"), reads.benefits.getValue("42005").map { it.title })
        assertEquals(BenefitsRead.ALL_SECTIONS, reads.sectionsRead["42005"])
        assertNull(reads.awaitingViewAll)
    }

    @Test
    fun aListPageShowingMoreTrackersThanRewardsSuppliesTheTrackers() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        val opened = listOf("Flight Credit", "Resort Credit", "Property Credit", "Hotel Credit").map(::tracker) + listed("lounge")
        assertEquals(Step.Done("42005", "read"), reads.onBenefits(BridgeMessage.Benefits("42005", "viewAll", opened, ready("viewAll"))))
        assertEquals(listOf("Flight Credit", "Resort Credit", "Property Credit", "Hotel Credit", "lounge"),
            reads.benefits.getValue("42005").map { it.title })
        assertEquals(BenefitsRead.ALL_SECTIONS, reads.sectionsRead["42005"])
    }

    @Test
    fun aListPageCutAtItsCapNeverReplacesTheRewardsTrackers() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        val cut = listOf("A", "B", "C").map(::tracker) + listed("lounge")
        reads.onBenefits(BridgeMessage.Benefits("42005", "viewAll", cut, ready("viewAll", reason = "cap")))
        assertEquals(listOf("Hotel Credit", "lounge"), reads.benefits.getValue("42005").map { it.title })
    }

    @Test
    fun aDirectListPageClaimsOnlyTheListSoTheRewardsRevisitSuppliesTrackers() {
        val page = listOf(tracker("Flight Credit"), listed("lounge"))
        assertEquals(Step.Done("42005", "read"),
            reads.onBenefits(BridgeMessage.Benefits("42005", "viewAll", page, ready("viewAll")), selectedCard = "42005"))
        assertEquals(setOf(BenefitSection.LISTED), reads.sectionsRead["42005"])
    }

    @Test
    fun aViewAllPageForAnotherCardIsDroppedAndTheListStaysUnread() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        assertEquals(Step.Done("42005", "mismatch"), reads.onBenefits(viewAll("33006", "lounge")))
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])
        assertFalse(reads.contains("33006"))
    }

    @Test
    fun aLateRewardsMessageDuringTheViewAllStepIsDroppedAndCounted() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        assertEquals(Step.Dropped("late"), reads.onBenefits(rewards("42005")))
        assertEquals("42005", reads.awaitingViewAll)
        assertEquals(1, reads.dropped)
        assertEquals(Step.Done("42005", "read"), reads.onBenefits(viewAll("42005", "lounge")))
    }

    @Test
    fun aViewAllMessageOutsideTheViewAllStepIsDropped() {
        assertEquals(Step.Dropped("unexpected"), reads.onBenefits(viewAll("42005", "lounge")))
        assertFalse(reads.contains("42005"))
    }

    @Test
    fun anEmptyListReplacesTheStoredOneOnlyFromASettledPage() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        assertEquals(Step.Done("42005", "listUnread"), reads.onBenefits(viewAll("42005", reason = "cap")))
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])

        reads.onBenefits(rewards("33006", next = "viewAll"))
        assertEquals(Step.Done("33006", "read"), reads.onBenefits(viewAll("33006", reason = "stable")))
        assertEquals(BenefitsRead.ALL_SECTIONS, reads.sectionsRead["33006"])
    }

    @Test
    fun aFailedViewAllPageLeavesTheListUnreadButTheCardRead() {
        assertNull(reads.onViewAllFailed())
        reads.onBenefits(rewards("42005", next = "viewAll"))
        assertEquals(Step.Done("42005", "listUnread"), reads.onViewAllFailed())
        assertTrue(reads.contains("42005"))
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])
    }

    @Test
    fun aFullListIsReportedAsACapHit() {
        reads.onBenefits(rewards("42005", next = "viewAll"))
        val keys = (1..BenefitsReader.MAX_LISTED).map { "k$it" }.toTypedArray()
        assertEquals(Step.Done("42005", "read", listCapped = true), reads.onBenefits(viewAll("42005", *keys)))
    }
    private fun unreadRewards() = BridgeMessage.Benefits(
        "42005", "rewards", emptyList(),
        PageDiagnostics("rewards", 0, 0, 20_000, false, false, true, true, "timeout"), "viewAll",
    )

    @Test
    fun anUnreadyRewardsPageOnlyClaimsTheListReadOnViewAll() {
        assertEquals(Step.AwaitingViewAll, reads.onBenefits(unreadRewards()))
        assertEquals(emptySet<BenefitSection>(), reads.sectionsRead.getValue("42005"))
        assertEquals(Step.Done("42005", "read"), reads.onBenefits(viewAll("42005", "lounge")))
        assertEquals(setOf(BenefitSection.LISTED), reads.sectionsRead.getValue("42005"))
        assertEquals(listOf("lounge"), reads.benefits.getValue("42005").map { it.title })
    }

    @Test
    fun aFailedUnreadyRewardsFallbackClaimsNoTrackerCoverage() {
        reads.onBenefits(unreadRewards())
        assertEquals(Step.Done("42005", "listUnread"), reads.onViewAllFailed())
        assertEquals(emptySet<BenefitSection>(), reads.sectionsRead.getValue("42005"))
        assertTrue(reads.benefits.getValue("42005").isEmpty())
    }

    @Test
    fun aWrongCardViewAllAfterUnreadyRewardsClaimsNoCoverage() {
        reads.onBenefits(unreadRewards())
        assertEquals(Step.Done("42005", "mismatch"), reads.onBenefits(viewAll("33006", "wrong-card")))
        assertEquals(emptySet<BenefitSection>(), reads.sectionsRead.getValue("42005"))
        assertFalse(reads.contains("33006"))
    }


    @Test
    fun aRewardsPageWhoseActivityPageWasCutSuppliesNoTrackerCoverage() {
        val reads = BenefitsCardReads()
        // Still showing its activity link means the page posted only its own partial set of trackers.
        val cut = BridgeMessage.Benefits("71008", "rewards", listOf(tracker("Partial Credit")),
            PageDiagnostics("rewards", 1, 0, 0, true, true, false, false, "stable"))
        assertEquals(Step.Done("71008", "read"), reads.onBenefits(cut, selectedCard = "71008"))
        assertEquals(emptySet<BenefitSection>(), reads.sectionsRead["71008"])
        assertTrue("no partial tracker replaces the stored ones", reads.benefits.getValue("71008").isEmpty())
        assertEquals("kept apart for a card with none stored", listOf("Partial Credit"), reads.partialTrackers.getValue("71008").map { it.title })
        // Its activity page read later in the same run is the full set.
        reads.onBenefits(BridgeMessage.Benefits("71008", "activity", listOf(tracker("A")), ready("activity")))
        assertTrue(reads.partialTrackers.isEmpty())
    }

    @Test
    fun aRewardsPageWithoutAnActivityLinkStillSuppliesTrackerCoverage() {
        val reads = BenefitsCardReads()
        reads.onBenefits(rewards("42005"), selectedCard = "42005")
        assertEquals(BenefitsRead.TRACKER_SECTIONS, reads.sectionsRead["42005"])
    }

    @Test
    fun anEmptyRewardsPageAtItsCapKeepsTheStoredTrackers() {
        val reads = BenefitsCardReads()
        val capped = BridgeMessage.Benefits("42005", "rewards", emptyList(), ready("rewards", reason = "cap"))
        assertEquals(Step.Done("42005", "read"), reads.onBenefits(capped, selectedCard = "42005"))
        assertEquals("no tracker coverage from an unsettled empty page", emptySet<BenefitSection>(), reads.sectionsRead["42005"])
        assertTrue(reads.partialTrackers.isEmpty())
    }

    @Test
    fun aSettledEmptyRewardsPageIsBelievedAndAPageWithTrackersAtItsCapStillCounts() {
        val settled = BenefitsCardReads()
        settled.onBenefits(BridgeMessage.Benefits("33006", "rewards", emptyList(), ready("rewards", reason = "empty")), selectedCard = "33006")
        assertEquals(BenefitsRead.TRACKER_SECTIONS, settled.sectionsRead["33006"])
        val capped = BenefitsCardReads()
        capped.onBenefits(BridgeMessage.Benefits("42005", "rewards", listOf(tracker("Hotel Credit")), ready("rewards", reason = "cap")), selectedCard = "42005")
        assertEquals(BenefitsRead.TRACKER_SECTIONS, capped.sectionsRead["42005"])
    }
}
