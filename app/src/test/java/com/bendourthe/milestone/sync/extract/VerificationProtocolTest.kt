package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.sync.mfa.VerificationMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.9.0 Phase 1: the verification inventory, already-sent states and robot checks the page script reports. */
class VerificationProtocolTest {
    private val nonce = "n-1"

    private fun parse(json: String) = BridgeProtocol.parse(json, nonce)

    @Test
    fun methodsAreParsedAsKnownNamesAndCounts() {
        assertEquals(
            BridgeMessage.MethodsOffered(3, mapOf(VerificationMethod.APP_APPROVAL to 1, VerificationMethod.SMS_CODE to 2), anotherWay = true),
            parse("""{"type":"methods","nonce":"n-1","inventoryId":3,"counts":{"APP_APPROVAL":1,"SMS_CODE":2},"anotherWay":true}"""),
        )
        assertEquals(
            BridgeMessage.MethodsOffered(1, emptyMap(), anotherWay = false),
            parse("""{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{},"anotherWay":false}"""),
        )
    }

    @Test
    fun aMalformedOrForgedInventoryIsDropped() {
        listOf(
            // Unknown method name, an out-of-range count, text in place of a count, a label smuggled in as a field.
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"FAX":1},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"SMS_CODE":10},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"SMS_CODE":0},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"SMS_CODE":"1"},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"SMS_CODE":1},"anotherWay":false,"label":"Text me at 555"}""",
            // Missing fields, a text inventory id, an id out of range, the wrong nonce.
            """{"type":"methods","nonce":"n-1","counts":{"SMS_CODE":1},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":"1","counts":{"SMS_CODE":1},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":0,"counts":{"SMS_CODE":1},"anotherWay":false}""",
            """{"type":"methods","nonce":"n-1","inventoryId":1,"counts":{"SMS_CODE":1},"anotherWay":"yes"}""",
            """{"type":"methods","nonce":"other","inventoryId":1,"counts":{"SMS_CODE":1},"anotherWay":false}""",
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test
    fun codeSentNamesOnlyCodeChannels() {
        assertEquals(BridgeMessage.CodeSent(setOf(VerificationMethod.SMS_CODE, VerificationMethod.EMAIL_CODE)),
            parse("""{"type":"codeSent","nonce":"n-1","channels":["SMS_CODE","EMAIL_CODE"]}"""))
        listOf(
            """{"type":"codeSent","nonce":"n-1","channels":[]}""",
            """{"type":"codeSent","nonce":"n-1","channels":["APP_APPROVAL"]}""",
            """{"type":"codeSent","nonce":"n-1","channels":["SMS_CODE","SMS_CODE"]}""",
            """{"type":"codeSent","nonce":"n-1","channels":["SMS_CODE"],"to":"555"}""",
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test
    fun fieldlessStatesAcceptExactlyTypeAndNonce() {
        assertEquals(BridgeMessage.ApprovalPending, parse("""{"type":"approvalPending","nonce":"n-1"}"""))
        assertEquals(BridgeMessage.UnknownStep, parse("""{"type":"unknownStep","nonce":"n-1"}"""))
        assertEquals(BridgeMessage.Challenge, parse("""{"type":"challenge","nonce":"n-1"}"""))
        listOf("approvalPending", "unknownStep", "challenge").forEach { type ->
            assertNull(parse("""{"type":"$type","nonce":"n-1","text":"x"}"""))
            assertNull(parse("""{"type":"$type","nonce":"other"}"""))
        }
    }
}
