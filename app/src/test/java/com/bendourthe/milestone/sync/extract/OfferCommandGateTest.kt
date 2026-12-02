package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.OfferEligibility
import com.bendourthe.milestone.domain.OfferEnrollment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Callable
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
class OfferCommandGateTest {
    private val frame = OfferCommandFrame("https://secure.chase.com", true)
    private val request = "r_" + "1".repeat(32)
    private val nonce = "2".repeat(32)
    private val offer = "o_" + "3".repeat(32)
    private val card = CardKey("chase", "c_0123456789abcdef")
    private fun context() = OfferCommandContext(card, "p_0123456789abcdef", request, 1, nonce,
        frame.origin, setOf("chase.com"), bindingVerified = true, readAdmitted = true,
        enrollmentAdmitted = true, mode = OfferExecutionMode.PRODUCTION,
        eligible = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.NOT_ADDED,
        offerHandle = offer, sourceFresh = true, requestPending = true, restrictionCleared = true)
    private fun wire(requestId: String = request, generation: Long = 1) =
        """{"version":1,"action":"add_offer","requestId":"$requestId","connection":"p_0123456789abcdef","program":"chase","card":"${card.cardId}","generation":$generation,"nonce":"$nonce","offer":"$offer"}"""

    @Test fun admitsOnlyOneConcurrentClaim() {
        val gate = OfferCommandGate({ context() })
        val pool = Executors.newFixedThreadPool(4)
        try {
            val results = pool.invokeAll((1..16).map { Callable { gate.claim(wire(), frame) } }).map { it.get() }
            assertEquals(1, results.count { it is OfferCommandClaim.Accepted })
            assertEquals(15, results.count { it == OfferCommandClaim.Rejected(OfferCommandDenial.REPLAY) })
        } finally { pool.shutdownNow() }
    }

    @Test fun readsCurrentNativePauseBeforeEveryClaim() {
        var current = context().copy(globalEnabled = false)
        val gate = OfferCommandGate({ current })
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.PAUSED), gate.claim(wire(), frame))
        current = context().copy(cardEnabled = false)
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.PAUSED), gate.claim(wire(), frame))
        current = context()
        assertTrue(gate.claim(wire(), frame) is OfferCommandClaim.Accepted)
    }

    @Test fun captureAndTestCannotClaimEnrollment() {
        for (mode in listOf(OfferExecutionMode.CAPTURE, OfferExecutionMode.TEST)) {
            val gate = OfferCommandGate({ context().copy(mode = mode) })
            assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.MUTATION_DISABLED), gate.claim(wire(), frame))
        }
    }

    @Test fun staleGenerationAndUnexpectedFrameDoNotConsumeCurrentRequest() {
        val gate = OfferCommandGate({ context() })
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.BINDING), gate.claim(wire(generation = 2), frame))
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.FRAME), gate.claim(wire(), frame.copy(mainFrame = false)))
        assertTrue(gate.claim(wire(), frame) is OfferCommandClaim.Accepted)
    }

    @Test fun malformedInputDoesNotConsultNativeStateAndRetiredSessionDenies() {
        val gate = OfferCommandGate({ error("Malformed input must not consult native state") })
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.MALFORMED), gate.claim("{}", frame))
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.BINDING), OfferCommandGate({ null }).claim(wire(), frame))
    }

    @Test fun boundExhaustionRejectsInsteadOfForgettingOldRequests() {
        var current = context()
        val gate = OfferCommandGate({ current }, maxClaims = 2)
        assertTrue(gate.claim(wire(), frame) is OfferCommandClaim.Accepted)
        val second = "r_" + "4".repeat(32)
        current = current.copy(requestId = second)
        assertTrue(gate.claim(wire(second), frame) is OfferCommandClaim.Accepted)
        val third = "r_" + "5".repeat(32)
        current = current.copy(requestId = third)
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.REQUEST_LIMIT), gate.claim(wire(third), frame))
        current = context()
        assertEquals(OfferCommandClaim.Rejected(OfferCommandDenial.REPLAY), gate.claim(wire(), frame))
    }
}
