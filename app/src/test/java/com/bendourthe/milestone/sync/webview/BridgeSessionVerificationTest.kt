package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.SignInStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.0 Phase 1: a hidden sign-in stops at a robot check; verification reports are logged, never acted on yet. */
class BridgeSessionVerificationTest {
    private val program = testProgram(
        "amex",
        capability = SyncCapability.Automatic(ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login"))),
    ).copy(allowedHosts = setOf("www.americanexpress.com"))
    private val origin = "https://www.americanexpress.com"
    private var nonces = 0

    private fun session(headless: Boolean) =
        BridgeSession(program, headless = headless, autoSignIn = AutoSignInPlan(canFill = true, readTexts = true)) { "nonce-${++nonces}" }

    private fun BridgeSession.send(json: String) = onMessage(json, origin, isMainFrame = true)
    private fun BridgeSession.ready() = send("""{"type":"ready"}""")

    @Test
    fun aHiddenSignInStopsAtTheFirstRobotCheck() {
        val hidden = session(headless = true).apply { ready() }
        assertEquals(
            BridgeAction.Emit(BridgeEvent.AutoSignInStopped(SignInStop.CHALLENGE)),
            hidden.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""),
        )
        assertTrue(hidden.finished)
        // Nothing after the stop, not even a second challenge report, changes the outcome.
        assertNull(hidden.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""))
    }

    @Test
    fun aVisibleSignInLeavesTheRobotCheckToTheUser() {
        val visible = session(headless = false).apply { ready() }
        assertNull(visible.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""))
        assertFalse(visible.finished)
    }

    @Test
    fun verificationReportsAreLoggedAsNamesAndCountsOnly() {
        val hidden = session(headless = true).apply { ready() }
        val logged = hidden.send(
            """{"type":"methods","nonce":"nonce-$nonces","inventoryId":2,"counts":{"SMS_CODE":2,"APP_APPROVAL":1},"anotherWay":true}""",
        )
        assertEquals(BridgeAction.Log("methods=APP_APPROVAL:1,SMS_CODE:2 another=1 inventory=2"), logged)
        assertEquals(BridgeAction.Log("code-sent channels=SMS_CODE,EMAIL_CODE"),
            hidden.send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["EMAIL_CODE","SMS_CODE"]}"""))
        assertEquals(BridgeAction.Log("approval-pending"), hidden.send("""{"type":"approvalPending","nonce":"nonce-$nonces"}"""))
        assertEquals(BridgeAction.Log("unknown-step"), hidden.send("""{"type":"unknownStep","nonce":"nonce-$nonces"}"""))
        assertFalse(hidden.finished)
    }
}
