package com.bendourthe.milestone.ui.offers

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AmexOfferChoiceDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun picksTheDefaultOrAnotherCardAndAppliesOnlyWhereEligible() {
        fun card(id: String) = AmexEnrollmentChoices.CardOption(CardKey("amex", id), "Card $id", id)
        val a = card("10001")
        val b = card("10002")
        val c = card("10003")
        val choices = AmexEnrollmentChoices()
        val one = AmexEnrollmentChoices.Choice("one", "First merchant", listOf(a,b))
        val two = AmexEnrollmentChoices.Choice("two", "Second merchant", listOf(b,c))
        val three = AmexEnrollmentChoices.Choice("three", "Third merchant", listOf(c,a))
        choices.publish(listOf(one,two,three))
        compose.setContent { MaterialTheme { AmexOfferChoiceDialog(choices) { offer, target, all ->
            choices.choose(offer, target, all)
        } } }
        compose.onNodeWithText(a.product).assertIsSelected()
        compose.onNodeWithText(b.product).performClick()
        compose.onNode(isToggleable()).performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Third merchant").assertIsDisplayed()
        compose.onNodeWithText(c.product).assertIsSelected()
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Choose cards for Amex offers (1)").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle {
            assertEquals(b.binding, choices.selected("one",setOf(a.binding,b.binding)))
            assertEquals(b.binding, choices.selected("two",setOf(b.binding,c.binding)))
            assertEquals(c.binding, choices.selected("three",setOf(c.binding,a.binding)))
            assertNull(choices.selected("one",setOf(a.binding,c.binding)))
            assertTrue(choices.waiting.value.isEmpty())
        }
    }
}
