package com.bendourthe.milestone.sync.extract

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChaseOffersAccountsTest {
    private val nonce = "a".repeat(32)
    private fun account(id: String = "fixture-account-alpha") = JSONObject().put("id", id)
        .put("name", "Fixture card").put("ending", "1234")
    private fun packet() = JSONObject().put("version", 1).put("nonce", nonce).put("complete", true)
        .put("accounts", JSONArray().put(account()))
    private fun decode(value: JSONObject) = ChaseOffersAccounts.decode(value.toString(), nonce)

    @Test fun accountsStayTransientAndBuildOnlyFixedIssuerRoute() {
        val value = requireNotNull(decode(packet())).accounts.single()
        assertEquals("Fixture card", value.label)
        assertEquals("1234", value.ending)
        assertEquals(ChaseOffersAccount.ENTRY + "?accountId=fixture-account-alpha", value.pageUrl())
        assertEquals(64, value.hash(BindingHasher(ByteArray(32) { 9 })).length)
        assertFalse(value.toString().contains("fixture"))
    }
    @Test fun unknownContextIsIncompleteRatherThanConfirmedEmpty() {
        assertFalse(requireNotNull(decode(packet().put("complete", false).put("accounts", JSONArray()))).complete)
        assertNull(decode(packet().put("accounts", JSONArray())))
        assertNull(decode(packet().put("complete", false)))
    }
    @Test fun strictSchemaRejectsDuplicatesWrongNonceAndUntrustedControls() {
        assertNull(decode(packet().put("accounts", JSONArray().put(account()).put(account()))))
        assertNull(decode(packet().put("callback", "fixture")))
        assertNull(decode(packet().put("nonce", "b".repeat(32))))
        assertNull(decode(packet().put("accounts", JSONArray().put(account("https://example.com")))))
        assertNull(ChaseOffersAccounts.decode(packet().toString() + " {}", nonce))
        assertNull(ChaseOffersAccounts.decode(packet().toString().replace("\"version\":1", "\"version\":1,\"version\":1"), nonce))
    }
    @Test fun displayContextNeverAdmitsFinancialValuesAsCardName() {
        val row = account().put("name", "Balance $123")
        assertNull(requireNotNull(decode(packet().put("accounts", JSONArray().put(row)))).accounts.single().label)
        assertNull(decode(packet().put("accounts", JSONArray().put(account().put("ending", 1234)))))
    }
}
