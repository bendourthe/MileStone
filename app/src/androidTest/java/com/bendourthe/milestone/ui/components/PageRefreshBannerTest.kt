package com.bendourthe.milestone.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.sync.CardTally
import com.bendourthe.milestone.sync.RefreshDetail
import com.bendourthe.milestone.sync.RefreshPage
import com.bendourthe.milestone.sync.RefreshPhase
import com.bendourthe.milestone.sync.RefreshProgress
import com.bendourthe.milestone.sync.RefreshStep
import com.bendourthe.milestone.sync.RefreshTarget
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Benefits banner on a narrow phone: two one-line text rows above a determinate card bar (v0.10.0 Phase 3). */
@RunWith(AndroidJUnit4::class)
class PageRefreshBannerTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val cardName = "Platinum Card Business Rewards"

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    @Test fun twoOneLineRowsSitAboveADeterminateCardBarAt360Dp() {
        assertEquals("The fixture card name has 30 characters", 30, cardName.length)
        val progress = RefreshProgress(RefreshTarget(), 0, 2, programId = "amex", card = CardKey("amex", "12345"),
            phase = RefreshPhase.UPDATING_BENEFITS, cardLabel = cardName, detail = RefreshDetail(RefreshStep.READING_TRACKERS, 2, 5),
            cards = mapOf("amex" to CardTally(5, setOf(1), counted = true), "chase" to CardTally(2, setOf(1, 2), counted = true)))
        rule.setContent {
            MileStoneTheme { Box(Modifier.width(360.dp)) {
                PageRefreshProgress(progress, "American Express", page = RefreshPage.BENEFITS)
            } }
        }
        val stage = rule.onNodeWithTag("refreshStage", useUnmergedTree = true)
        val card = rule.onNodeWithTag("refreshCard", useUnmergedTree = true)
        val position = rule.onNodeWithTag("refreshPosition", useUnmergedTree = true)
        assertEquals(1, stage.layout().lineCount)
        assertEquals(1, card.layout().lineCount)
        assertEquals("(card 2 of 5)", position.fetchSemanticsNode().config[SemanticsProperties.Text].single().text)
        val positionLayout = position.layout()
        val needed = positionLayout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue("The position is never cut (needs $needed, has ${positionLayout.size.width})",
            needed <= positionLayout.size.width + 1f)
        assertFalse("The position is never ellipsized", positionLayout.isLineEllipsized(0))
        assertFalse("The stage row carries no position", stage.layout().layoutInput.text.text.contains("card 2"))

        val program = rule.onNodeWithText("American Express", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val stageBounds = stage.fetchSemanticsNode().boundsInRoot
        val cardBounds = card.fetchSemanticsNode().boundsInRoot
        val bar = rule.onNodeWithTag("cardProgressBar", useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("Program and stage share the first row", program.top, stageBounds.top, 1f)
        assertTrue("The card row is the second row", cardBounds.top >= stageBounds.bottom)
        // Material 3 widens the indicator's semantics bounds vertically, so compare its center line.
        assertTrue("Both rows sit above the bar", bar.boundsInRoot.center.y > cardBounds.bottom)

        val range = bar.config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue("The bar is determinate", range != ProgressBarRangeInfo.Indeterminate)
        assertEquals(3f / 7f, range.current, 0.001f)
        rule.onNodeWithText("3 of 7 cards checked").assertExists()
    }
}
