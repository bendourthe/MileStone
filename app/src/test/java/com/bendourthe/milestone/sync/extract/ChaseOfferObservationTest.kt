package com.bendourthe.milestone.sync.extract

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChaseOfferObservationTest {
    private val nonce = "a".repeat(32)
    private fun message(label: String = "null") = """{"version":1,"nonce":"$nonce","page":"offers","label":$label}"""

    @Test fun acceptsDisplayContextAndExplicitMissingContext() {
        assertEquals("Fixture card", ChaseOfferObservation.decode(message("\"Fixture card\""), nonce)?.label)
        assertEquals("Fixture card (...1008)", ChaseOfferObservation.decode(message("\"Fixture card (...1008)\""), nonce)?.label)
        assertNotNull(ChaseOfferObservation.decode(message(), nonce))
        assertNull(ChaseOfferObservation.decode(message(), nonce)?.label)
    }

    @Test fun rejectsStaleNonceUnknownFieldsDuplicatesAndTrailingData() {
        for (wire in listOf(message().replace(nonce, "b".repeat(32)), message().dropLast(1) + ",\"execute\":\"add\"}",
            message().dropLast(1) + ",\"version\":1}", message() + " {}", message().replace("1,", "1.0,"))) {
            assertNull(ChaseOfferObservation.decode(wire, nonce))
        }
    }

    @Test fun rejectsUnexpectedTypesPageAndMissingFields() {
        for (wire in listOf(message("true"), message("[]"), message().replace("offers", "benefits"),
            message().replace(",\"label\":null", ""), "[]", "null")) assertNull(ChaseOfferObservation.decode(wire, nonce))
    }

    @Test fun rejectsNumbersMoneyControlsAndOversizedPayloads() {
        for (label in listOf("\"Fixture 1234\"", "\"Balance $12\"", "\"line\\nline\"", "\"${"a".repeat(161)}\"", "\"\"")) {
            assertNull(ChaseOfferObservation.decode(message(label), nonce))
        }
        assertNull(ChaseOfferObservation.decode(" ".repeat(1025), nonce))
        assertNull(ChaseOfferObservation.decode(message(), "bad"))
    }

    @Test fun diagnosticsNeverExposeContext() {
        val value = ChaseOfferObservation.decode(message("\"Private fixture name\""), nonce)!!
        assertFalse(value.toString().contains("Private"))
    }
}
