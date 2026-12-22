package com.bendourthe.milestone.sync.background

import org.junit.Assert.assertEquals
import org.junit.Test

class TextCodeNoticeTest {
    @Test fun theNoticeNamesTheProgramAndTheRefresh() {
        // Owner rule 2026-12-21: only a code text a MileStone refresh triggered is announced, as MileStone's.
        assertEquals("MileStone requested this United code" to
            "MileStone was refreshing United and signing in for you when this code was sent. You don't need to do anything.",
            Notifications.textCodeNotice("United"))
    }
}
