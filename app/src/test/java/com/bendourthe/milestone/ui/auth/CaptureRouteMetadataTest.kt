package com.bendourthe.milestone.ui.auth

import org.junit.Assert.*
import org.junit.Test

class CaptureRouteMetadataTest {
    @Test fun recordsOnlyRecognizedFieldNamesAndCounts() {
        val secret = "syntheticAccountABC"
        val result = captureRouteMetadata("chase", "https://secure.chase.com/web/auth/dashboard?accountId=$secret#/offers;cardId=syntheticCardXYZ")
        assertTrue(result.contains("data-milestone-route-account-fields=\"accountid,cardid\""))
        assertTrue(result.contains("data-milestone-route-account-count=\"2\""))
        assertFalse(result.contains(secret))
        assertFalse(result.contains("syntheticCardXYZ"))
        assertFalse(result.contains("secure.chase.com"))
    }

    @Test fun ignoresCredentialsCodesAndUnrecognizedFields() {
        val result = captureRouteMetadata("chase", "https://secure.chase.com/?code=SECRET_CODE&password=SECRET_PASSWORD&token=SECRET_TOKEN")
        assertTrue(result.contains("data-milestone-route-account-count=\"0\""))
        assertFalse(result.contains("SECRET"))
        assertFalse(result.contains("password"))
    }

    @Test fun rejectsDisplayEndingsPanShapesAndInjectionValues() {
        for (value in listOf("1234", "12345", "1234567890123456", "%3Cscript%3E", "%22%20onclick%3D%22bad")) {
            val result = captureRouteMetadata("chase", "https://secure.chase.com/?accountId=$value")
            assertTrue(result.contains("data-milestone-route-account-count=\"0\""))
        }
    }

    @Test fun reportsConflictingAccountValuesWithoutSelectingOne() {
        val result = captureRouteMetadata("chase", "https://secure.chase.com/?accountId=syntheticAccountABC#/offers?accountId=syntheticAccountXYZ")
        assertTrue(result.contains("data-milestone-route-account-count=\"2\""))
        assertTrue(result.contains("data-milestone-route-account-conflicts=\"1\""))
        assertFalse(result.contains("synthetic"))
    }

    @Test fun rejectsUnexpectedOriginsAndOtherIssuers() {
        for (url in listOf("http://secure.chase.com/?accountId=syntheticAccountABC",
            "https://evilchase.com/?accountId=syntheticAccountABC",
            "https://user@secure.chase.com/?accountId=syntheticAccountABC", "https://secure.chase.com/?accountId=%ZZ", "not a URL")) {
            assertEquals("", captureRouteMetadata("chase", url))
        }
        assertEquals("", captureRouteMetadata("amex", "https://secure.chase.com/?accountId=syntheticAccountABC"))
        assertEquals("", captureRouteMetadata("chase", null))
    }

    @Test fun boundsRouteInputAndCollapsesEqualDuplicateValues() {
        assertEquals("", captureRouteMetadata("chase", "https://secure.chase.com/?" + "x".repeat(8192)))
        val result = captureRouteMetadata("chase", "https://secure.chase.com/?accountId=syntheticAccountABC&accountId=syntheticAccountABC")
        assertTrue(result.contains("data-milestone-route-account-count=\"1\""))
        assertTrue(result.contains("data-milestone-route-account-conflicts=\"0\""))
    }

    @Test fun sessionTagsDistinguishAccountsAndMatchOnReturnWithoutValues() {
        fun metadata(account: String) = captureRouteMetadata("chase", "https://secure.chase.com/?accountId=$account")
        fun tag(input: String) = Regex("data-milestone-route-account-tag=\"([a-f0-9]{64})\"").find(input)?.groupValues?.get(1)
        fun session(input: String) = Regex("data-milestone-route-session=\"([a-f0-9]{32})\"").find(input)?.groupValues?.get(1)
        val first = metadata("syntheticAccountABC")
        val other = metadata("syntheticAccountXYZ")
        val returned = metadata("syntheticAccountABC")
        assertNotNull(tag(first))
        assertNotNull(session(first))
        assertNotEquals(tag(first), tag(other))
        assertEquals(tag(first), tag(returned))
        assertEquals(session(first), session(other))
        assertFalse(first.contains("syntheticAccountABC"))
    }

    @Test fun ambiguousOrNoncanonicalFieldsNeverProduceAccountTags() {
        for (query in listOf("accountId=syntheticAccountABC&accountId=syntheticAccountXYZ",
            "cardId=syntheticAccountABC", "accountId=1234", "accountId=syntheticAccountABC&cardId=syntheticCardXYZ")) {
            assertFalse(captureRouteMetadata("chase", "https://secure.chase.com/?$query").contains("data-milestone-route-account-tag"))
        }
    }
}
