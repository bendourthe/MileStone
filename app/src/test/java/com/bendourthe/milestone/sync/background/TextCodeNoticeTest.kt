package com.bendourthe.milestone.sync.background

import org.junit.Assert.assertEquals
import org.junit.Test

class TextCodeNoticeTest {
    @Test fun theNoticeNamesTheProgramAndSaysNothingIsNeeded() {
        // Owner request 2026-12-21: a texted code caused by MileStone must not look like someone else signing in.
        assertEquals("MileStone asked American Express for a sign-in code" to
            "If American Express texts you a code now, MileStone requested it while signing in for you. You don't need to do anything.",
            Notifications.textCodeNotice("American Express"))
    }
}
