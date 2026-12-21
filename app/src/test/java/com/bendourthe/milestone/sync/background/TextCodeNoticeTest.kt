package com.bendourthe.milestone.sync.background

import org.junit.Assert.assertEquals
import org.junit.Test

class TextCodeNoticeTest {
    @Test fun theNoticeSaysWhetherMileStoneRequestedTheCode() {
        // Owner request 2026-12-21: know at any time whether a program's code text came from MileStone.
        assertEquals("MileStone requested this United code" to
            "MileStone was signing in to United for you when this code was sent. You don't need to do anything.",
            Notifications.textCodeNotice("United", byMileStone = true))
        assertEquals("MileStone did not request this United code" to
            "MileStone was not signing in to United. If you didn't request this code yourself, check your United account.",
            Notifications.textCodeNotice("United", byMileStone = false))
    }
}
