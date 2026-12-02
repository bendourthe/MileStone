package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.BenefitDraft
import com.bendourthe.milestone.domain.BenefitSection
import org.junit.Assert.*
import org.junit.Test

class StandaloneAmexBenefitsTest {
    private fun page(switched: Boolean, stable: Boolean = true) = BridgeMessage.Benefits("42005", "viewAll",
        listOf(BenefitDraft(BenefitSection.LISTED, "Lounge access", null, null, null, null, false, issuerKey = "lounge")),
        PageDiagnostics("viewAll", 0, 1, 100, true, false, false, switched, if (stable) "stable" else "cap"))
    @Test fun switchedStandaloneListCompletesWithoutClaimingTrackerCoverage() {
        val reads = BenefitsCardReads()
        assertEquals(BenefitsCardReads.Step.Done("42005", "read"), reads.onBenefits(page(true), selectedCard = "42005"))
        assertEquals(setOf(BenefitSection.LISTED), reads.sectionsRead["42005"])
        assertEquals(1, reads.benefits.getValue("42005").size)
    }
    @Test fun aFullReloadOrAlreadySelectedRequestedCardDoesNotNeedAPageLocalSwitchFlag() {
        val reads = BenefitsCardReads()
        assertEquals(BenefitsCardReads.Step.Done("42005", "read"), reads.onBenefits(page(false), selectedCard = "42005"))
        assertEquals(setOf(BenefitSection.LISTED), reads.sectionsRead["42005"])
    }
    @Test fun aTrackerRevisitKeepsTheAlreadyQualifiedListWhenItsSecondListFails() {
        val reads = BenefitsCardReads()
        reads.onBenefits(page(false), selectedCard = "42005")
        val tracker = page(false).drafts.single().copy(section = BenefitSection.SPEND_PROGRESS, title = "Spend tracker")
        val rewards = page(false).copy(page = "rewards", drafts = listOf(tracker), next = "viewAll")
        assertEquals(BenefitsCardReads.Step.AwaitingViewAll, reads.onBenefits(rewards, selectedCard = "42005"))
        reads.onViewAllFailed()
        assertEquals(setOf(BenefitSection.LISTED, BenefitSection.SPEND_PROGRESS), reads.benefits.getValue("42005").map { it.section }.toSet())
        assertEquals(com.bendourthe.milestone.sync.BenefitsRead.ALL_SECTIONS, reads.sectionsRead["42005"])
    }
    @Test fun anotherCardsListDoesNotEstablishCoverage() {
        val reads = BenefitsCardReads()
        assertTrue(reads.onBenefits(page(true), selectedCard = "33006") is BenefitsCardReads.Step.Dropped)
        assertFalse(reads.contains("42005"))
    }
    @Test fun switchedFlagWithoutANativeRequestedCardDoesNotEstablishCoverage() {
        val reads = BenefitsCardReads()
        assertTrue(reads.onBenefits(page(true)) is BenefitsCardReads.Step.Dropped)
    }
    @Test fun anUnsettledEmptyStandalonePageCannotEraseStoredBenefits() {
        val reads = BenefitsCardReads()
        val page = page(true, stable = false).copy(drafts = emptyList())
        assertTrue(reads.onBenefits(page, selectedCard = "42005") is BenefitsCardReads.Step.Dropped)
        assertFalse(reads.contains("42005"))
    }
    @Test fun unsolicitedStandalonePageDoesNotEstablishCoverage() {
        val reads = BenefitsCardReads()
        assertTrue(reads.onBenefits(page(false)) is BenefitsCardReads.Step.Dropped)
        assertFalse(reads.contains("42005"))
    }
}
