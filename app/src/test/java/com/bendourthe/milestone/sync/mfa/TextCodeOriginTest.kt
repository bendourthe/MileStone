package com.bendourthe.milestone.sync.mfa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture texts only; no real code or message. */
class TextCodeOriginTest {
    private val activity = SignInActivity()
    private val chase = TextCodeProgram("chase", "Chase", setOf("chase"))
    private val united = TextCodeProgram("united", "United", setOf("united"))
    private val text = "Chase: your one-time code is 123456. Don't share it."
    private fun active() = listOf(chase, united).filter { it.id in activity.signingIn() }

    @Test fun aCodeTextOutsideAMileStoneSignInIsNeverAnnounced() {
        // Owner report 2026-12-21: the owner's own computer sign-in to Chase was announced as MileStone's.
        assertTrue(mileStoneCodeText(text, active()).isEmpty())
        activity.begin("chase"); activity.end("chase")
        assertTrue("Once the sign-in ended, the text is not MileStone's", mileStoneCodeText(text, active()).isEmpty())
    }

    @Test fun aCodeTextDuringMileStonesSignInToThatProgramIsAnnounced() {
        activity.begin("chase")
        assertEquals(listOf(chase), mileStoneCodeText(text, active()))
    }

    @Test fun aSignInToAnotherProgramDoesNotCoverThisOne() {
        activity.begin("united")
        assertTrue(mileStoneCodeText(text, active()).isEmpty())
    }

    @Test fun onlyCodeTextsCount() {
        activity.begin("chase")
        assertTrue(mileStoneCodeText("Chase: your statement is ready.", active()).isEmpty())
    }

    @Test fun twoOverlappingSignInsKeepTheProgramUntilBothEnd() {
        activity.begin("chase"); activity.begin("chase"); activity.end("chase")
        assertEquals(setOf("chase"), activity.signingIn())
        activity.end("chase")
        assertTrue(activity.signingIn().isEmpty())
    }
}
