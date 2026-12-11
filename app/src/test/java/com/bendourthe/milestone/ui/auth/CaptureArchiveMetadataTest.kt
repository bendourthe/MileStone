package com.bendourthe.milestone.ui.auth

import org.junit.Assert.*
import org.junit.Test

class CaptureArchiveMetadataTest {
    private val control = "syntheticAccountABC"
    private val url = "https://secure.chase.com/web/auth/dashboard?accountId=$control"

    @Test fun emitsEqualityWithoutTheSavedOrCurrentValue() {
        val metadata = captureRouteMetadata("chase", url, control)
        assertTrue(metadata.contains("data-milestone-benefits-archive-control-comparison=\"match\""))
        assertTrue(metadata.contains("data-milestone-benefits-archive-control-available=\"1\""))
        assertFalse(metadata.contains(control))
    }

    @Test fun missingAndDifferentEvidenceRemainDistinct() {
        assertTrue(captureRouteMetadata("chase", url).contains("archive-control-comparison=\"unknown\""))
        val metadata = captureRouteMetadata("chase", url, "syntheticOtherAccount")
        assertTrue(metadata.contains("archive-control-comparison=\"different\""))
        assertFalse(metadata.contains("syntheticOtherAccount"))
    }

    @Test fun conflictingOrUnexpectedRouteCannotMatchTheArchive() {
        for (page in listOf(url + "&accountId=syntheticOtherAccount", url + "&cardId=syntheticOtherAccount",
            url.replace("secure.chase.com", "www.chase.com"), url.replace("dashboard", "login"))) {
            assertFalse(captureRouteMetadata("chase", page, control).contains("archive-control-comparison=\"match\""))
        }
    }
}
