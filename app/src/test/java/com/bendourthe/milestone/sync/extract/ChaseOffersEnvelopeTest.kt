package com.bendourthe.milestone.sync.extract

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ChaseOffersEnvelopeTest {
    private val nonce = "a".repeat(32)
    private val id = "fixture-private-offer"
    private val card = CardKey("chase", "c_0000000000000001")
    private val keys = BindingHasher(ByteArray(32) { 9 })
    private fun row(state: String = "NEW", add: Boolean = true, check: Boolean = false) = JSONObject()
        .put("id", id).put("category", JSONObject.NULL).put("merchant", "Literal <script> merchant")
        .put("title", "Fixture offer").put("description", "<b>Fixture description</b>")
        .put("terms", "<b>Read</b> <a href='javascript:fixture()'>details</a>")
        .put("endDate", "2026-12-31").put("endTimestamp", JSONObject.NULL)
        .put("state", state).put("add", add).put("check", check)
    private fun packet(rows: JSONArray = JSONArray().put(row())) = JSONObject().put("version", 1).put("nonce", nonce)
        .put("complete", true).put("limited", false).put("accountsComplete", false).put("accounts", JSONArray())
        .put("ids", JSONArray().put(id)).put("rows", rows)
    private fun decode(value: JSONObject = packet()) = ChaseOffersEnvelope.decode(value.toString(), nonce)

    @Test fun validPacketUsesOpaqueStoredIdentityAndKeepsUnknownEligibility() {
        val source = requireNotNull(decode())
        assertTrue(source.complete)
        assertEquals(setOf(id), source.rowIds)
        val offer = source.offers(card, keys, true).single()
        assertTrue(Regex("o_[0-9a-f]{32}").matches(offer.id))
        assertFalse(offer.id.contains(id))
        assertEquals(OfferEligibility.UNKNOWN, offer.eligibility)
        assertEquals(OfferEnrollment.NOT_ADDED, offer.enrollment)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), offer.expiryEpochDay)
        assertNull(offer.category)
        assertEquals("Literal <script> merchant", offer.merchant)
        assertEquals("Fixture description", offer.description)
        assertTrue(offer.terms!!.contains("Read"))
        assertFalse(offer.terms!!.contains("javascript:"))
        assertFalse(offer.terms!!.contains("<"))
        val other = source.offers(CardKey("chase", "c_0000000000000002"), keys, true).single()
        assertEquals(offer.id, other.id)
        assertNotEquals(offer.card, other.card)
    }

    @Test fun timestampOnlyExpiryUsesTheIssuerCalendarDate() {
        for (timestamp in listOf("2026-12-31T23:59:59Z", "2026-12-31T23:59:59.999-08:00", "2026-12-31T23:59:59")) {
            val value = row().put("endDate", JSONObject.NULL).put("endTimestamp", timestamp)
            val offer = requireNotNull(decode(packet(JSONArray().put(value)))).offers(card, keys, true).single()
            assertEquals(timestamp, offer.expiryLabel)
            assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), offer.expiryEpochDay)
            assertEquals(OfferEligibility.UNKNOWN, offer.eligibility)
        }
    }

    @Test fun malformedDatesStayUnknownAndTimestampCannotOverrideExplicitDate() {
        for (timestamp in listOf("2026-02-30T23:59:59Z", "2026-12-31T25:00:00Z", "2026-12-31T23:59:59Z trailing", "1798761599000", "12/31/2026", "")) {
            val value = row().put("endDate", JSONObject.NULL).put("endTimestamp", timestamp)
            assertNull(requireNotNull(decode(packet(JSONArray().put(value)))).offers(card, keys, true).single().expiryEpochDay)
        }
        val validTimestamp = "2099-12-31T23:59:59Z"
        val invalidDate = row().put("endDate", "invalid").put("endTimestamp", validTimestamp)
        assertNull(requireNotNull(decode(packet(JSONArray().put(invalidDate)))).offers(card, keys, true).single().expiryEpochDay)
        val explicitDate = row().put("endTimestamp", validTimestamp)
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), requireNotNull(decode(packet(JSONArray().put(explicitDate)))).offers(card, keys, true).single().expiryEpochDay)
    }

    @Test fun optimisticOrUnknownStatesCannotBecomeConfirmedAdded() {
        val added = requireNotNull(decode(packet(JSONArray().put(row("ACTIVATED", false, true)))))
        assertEquals(OfferEnrollment.ADDED, added.offers(card, keys, true).single().enrollment)
        assertEquals(OfferEnrollment.UNKNOWN, added.offers(card, keys, false).single().enrollment)
        for (value in listOf(row("UNKNOWN"), row("ACTIVATED", true, true), row("NEW", false, true))) {
            assertEquals(OfferEnrollment.UNKNOWN, requireNotNull(decode(packet(JSONArray().put(value)))).offers(card, keys, true).single().enrollment)
        }
    }

    @Test fun unknownDuplicateAndWronglyTypedFieldsAreRejected() {
        assertNull(decode(packet().put("callback", "fixture()")))
        assertNull(decode(packet(JSONArray().put(row().put("callback", "fixture()")))))
        assertNull(decode(packet().put("complete", "true")))
        assertNull(decode(packet(JSONArray().put(row().put("add", "true")))))
        val duplicate = packet().toString().replace("\"id\":\"$id\"", "\"id\":\"$id\",\"i\\u0064\":\"other\"")
        assertNull(ChaseOffersEnvelope.decode(duplicate, nonce))
        assertNull(ChaseOffersEnvelope.decode(packet().toString().replace("\"version\":1", "\"version\":1.0"), nonce))
        assertNull(ChaseOffersEnvelope.decode(packet().toString() + " {}", nonce))
    }

    @Test fun staleNonceConflictingCollectionsAndUnknownStateNamesAreRejected() {
        assertNull(ChaseOffersEnvelope.decode(packet().toString(), "b".repeat(32)))
        assertNull(decode(packet().put("limited", true)))
        assertNull(decode(packet().put("accountsComplete", true)))
        assertNull(decode(packet().put("ids", JSONArray().put(id).put(id))))
        assertNull(decode(packet(JSONArray().put(row()).put(row()))))
        assertNull(decode(packet().put("ids", JSONArray().put("different"))))
        assertNull(decode(packet(JSONArray().put(row("OTHER_BACKEND_STATE")))))
    }

    @Test fun arraysAndFieldsHaveExplicitCapsAndMissingDataIsNotAvailable() {
        val excessive = JSONArray()
        repeat(5001) { excessive.put("fixture-$it") }
        assertNull(decode(packet().put("ids", excessive)))
        assertNull(decode(packet(JSONArray().put(row().put("terms", "x".repeat(16385))))))
        val missing = row("UNKNOWN").put("merchant", JSONObject.NULL).put("title", JSONObject.NULL)
            .put("endDate", "12/31/2026")
        val offer = requireNotNull(decode(packet(JSONArray().put(missing)))).offers(card, keys, true).single()
        assertEquals("Merchant unavailable", offer.merchant)
        assertEquals("Offer details unavailable", offer.title)
        assertEquals(OfferEnrollment.UNKNOWN, offer.enrollment)
        assertNull(offer.expiryEpochDay)
    }

    @Test fun manifestAndDiagnosticsDoNotInventRowsOrExposeSourceValues() {
        val manifest = requireNotNull(decode(packet(JSONArray())))
        assertTrue(manifest.offers(card, keys, false).isEmpty())
        for (value in listOf(manifest.toString(), requireNotNull(decode()).toString(), requireNotNull(decode()).offers(card, keys, true).single().toString())) {
            assertFalse(value.contains(id))
            assertFalse(value.contains("Fixture"))
            assertFalse(value.contains(nonce))
        }
        assertNull(decode(packet().put("accountsComplete", true).put("accounts", JSONArray().put("fixture-account").put("fixture-account"))))
    }

    @Test fun debugFactsAreCountsWithNamesThatCannotCarryOfferContent() {
        // Owner report 2026-12-18: every Chase offer came back UNKNOWN; the debug read counts status names and failed checks.
        val facts = JSONObject().put("status:NEW", 160).put("incomplete:endTimestamp", 160).put("conflict", 2)
        val decoded = requireNotNull(decode(packet().put("limitFlags", 0).put("facts", facts)))
        assertEquals(mapOf("status:NEW" to 160, "incomplete:endTimestamp" to 160, "conflict" to 2), decoded.facts)
        assertTrue(requireNotNull(decode()).facts.isEmpty())
        // A name with text beyond letters and underscores, or a count out of range, is refused.
        assertNull(decode(packet().put("facts", JSONObject().put("status:Coffee Co 10%", 1))))
        assertNull(decode(packet().put("facts", JSONObject().put("status:NEW", -1))))
        assertNull(decode(packet().put("facts", JSONObject().put("status:NEW", "1"))))
    }
}
