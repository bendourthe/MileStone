package com.bendourthe.milestone.ui.offers

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OffersLiveUpdateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val program = StaticCatalogRepository().program("chase")!!
    private val card = Card("chase", "1008", "Fixture Card", 0, null, null, cardId = "c_0000000000000001")
    private fun offer(id: String = "fixture", merchant: String = "Fixture merchant") = MerchantOffer(card.key, id,
        merchant, "Fixture offer", description = "Fixture description", terms = "Fixture terms", enrollment = OfferEnrollment.ADDED)
    private fun source(offers: List<MerchantOffer>, observed: Long) = listOf(OffersProgramUi(program,
        listOf(OffersCardUi(card, card.name, OfferSnapshot(card.key, OfferReadStatus.COMPLETE, offers, observed)))))
    private fun tile(id: String = "fixture") = "expandableOffer_${card.cardId}_$id"
    private fun waitTile(id: String = "fixture") = rule.waitUntil(10_000) {
        rule.onAllNodesWithTag(tile(id)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun metadataUpdateKeepsTheTileAndExpandedDetailsInTheIntermediateFrame() {
        val offers = listOf(offer())
        var programs by mutableStateOf(source(offers, 1))
        rule.setContent { MileStoneTheme { StoredOffersBrowser(programs, {}, simple = true) } }
        waitTile()
        rule.onNodeWithTag(tile()).performClick()
        rule.onNodeWithText("Fixture description", useUnmergedTree = true).assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle { programs = source(offers.map { it.copy(sourceFresh = true,
                eligibility = OfferEligibility.ELIGIBLE, lastConfirmedAddedEpochMs = 2) }, 2) }
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag(tile()).assertIsDisplayed()
            rule.onNodeWithText("Fixture description", useUnmergedTree = true).assertIsDisplayed()
            rule.onNodeWithTag("storedOffersUpdating").assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun confirmedAdditionKeepsTheScrollAnchorWhileTheNewProjectionBuilds() {
        val offers = (0 until 30).map { offer("fixture-$it", "Merchant ${it.toString().padStart(3, '0')}") }
        var programs by mutableStateOf(source(offers, 1))
        rule.setContent { MileStoneTheme { StoredOffersBrowser(programs, {}, simple = true) } }
        waitTile("fixture-0")
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasTestTag(tile("fixture-20")))
        rule.onNodeWithTag(tile("fixture-20")).assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle { programs = source(offers + offer("new", "AAA newly added"), 2) }
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag(tile("fixture-20")).assertIsDisplayed()
            rule.onNodeWithTag("storedOffersUpdating").assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
        rule.waitForIdle()
        rule.onNodeWithTag(tile("fixture-20")).assertIsDisplayed()
        rule.onNodeWithTag("storedOffers").performScrollToNode(hasTestTag(tile("new")))
        rule.onNodeWithTag(tile("new")).assertIsDisplayed()
    }

    @Test fun aNewQueryCannotReuseThePreviousVisibleResult() {
        val programs = source(listOf(offer()), 1)
        rule.setContent { MileStoneTheme { StoredOffersBrowser(programs, {}, simple = false) } }
        rule.waitUntil(10_000) { rule.onAllNodesWithText("Fixture merchant").fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.autoAdvance = false
        try {
            rule.onNodeWithTag("offersQuery").performTextReplacement("no matching merchant")
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithText("Fixture merchant").assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }

    @Test fun withdrawnEnrollmentCannotRemainVisibleDuringProjectionReplacement() {
        val original = offer()
        var programs by mutableStateOf(source(listOf(original), 1))
        rule.setContent { MileStoneTheme { StoredOffersBrowser(programs, {}, simple = true) } }
        waitTile()
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnIdle { programs = source(listOf(original.copy(enrollment = OfferEnrollment.NOT_ADDED)), 2) }
            rule.mainClock.advanceTimeByFrame()
            rule.onNodeWithTag(tile()).assertDoesNotExist()
        } finally { rule.mainClock.autoAdvance = true }
    }
}
