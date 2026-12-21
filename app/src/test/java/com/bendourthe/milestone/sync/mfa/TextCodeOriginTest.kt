package com.bendourthe.milestone.sync.mfa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixture texts only; no real code or message. */
class TextCodeOriginTest {
    private var now = 1_000_000L
    private val saved = mutableMapOf<String, Long>()
    private val activity = SignInActivity(object : SignInActivity.Store {
        override fun get(programId: String) = saved[programId]
        override fun put(programId: String, epochMs: Long) { saved[programId] = epochMs }
    }) { now }
    private val united = TextCodeProgram("united", "United", setOf("united"))
    private val amex = TextCodeProgram("amex", "American Express", setOf("american express", "amex"))
    private val text = "Your United verification code is 123456. This code will expire in 5 minutes."

    @Test fun aCodeDuringOrJustAfterAMileStoneSignInIsMileStones() {
        activity.begin("united")
        assertEquals(listOf(TextCodeOrigin(united, true)), textCodeOrigins(text, listOf(united, amex), activity))
        activity.end("united")
        now += SignInActivity.WINDOW_MS
        assertTrue(textCodeOrigins(text, listOf(united), activity).single().byMileStone)
    }

    @Test fun aCodeWithNoMileStoneSignInIsFlagged() {
        assertFalse(textCodeOrigins(text, listOf(united), activity).single().byMileStone)
        activity.begin("united"); activity.end("united")
        now += SignInActivity.WINDOW_MS + 1
        assertFalse("A later code is not MileStone's", textCodeOrigins(text, listOf(united), activity).single().byMileStone)
    }

    @Test fun aSignInToAnotherProgramDoesNotCoverThisOne() {
        activity.begin("amex")
        assertFalse(textCodeOrigins(text, listOf(united, amex), activity).single().byMileStone)
    }

    @Test fun onlyCodeTextsNamingAnAddedProgramCount() {
        assertTrue(textCodeOrigins("United: your flight UA 123 boards at gate 4.", listOf(united), activity).isEmpty())
        assertTrue(textCodeOrigins("Your verification code is 123456.", listOf(united), activity).isEmpty())
        assertTrue(textCodeOrigins("Your Delta verification code is 123456.", listOf(united, amex), activity).isEmpty())
    }

    @Test fun twoOverlappingSignInsKeepTheProgramActiveUntilBothEnd() {
        activity.begin("united"); activity.begin("united"); activity.end("united")
        now += SignInActivity.WINDOW_MS * 5
        assertTrue(activity.byMileStone("united"))
    }
}
