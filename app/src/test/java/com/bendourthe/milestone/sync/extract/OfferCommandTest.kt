package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.OfferEligibility
import com.bendourthe.milestone.domain.OfferEnrollment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OfferCommandTest {
    private val request = "r_" + "1".repeat(32)
    private val nonce = "2".repeat(32)
    private val offer = "o_" + "3".repeat(32)
    private val card = CardKey("chase", "c_0123456789abcdef")
    private fun wire(action: String = "add_offer", extra: String = "") =
        """{"version":1,"action":"$action","requestId":"$request","connection":"p_0123456789abcdef","program":"chase","card":"${card.cardId}","generation":1,"nonce":"$nonce"${if (action == "read_list") "" else ",\"offer\":\"$offer\""}$extra}"""
    private fun context() = OfferCommandContext(
        card = card, connection = "p_0123456789abcdef", requestId = request,
        generation = 1, nonce = nonce, origin = "https://secure.chase.com",
        allowedHosts = setOf("chase.com"), bindingVerified = true,
        readAdmitted = true, enrollmentAdmitted = true, mode = OfferExecutionMode.PRODUCTION,
        eligible = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.NOT_ADDED,
        offerHandle = offer, sourceFresh = true, detailsReadOnly = true,
        requestPending = true, restrictionCleared = true,
    )
    private val frame = OfferCommandFrame("https://secure.chase.com", true)
    private fun check(wire: String = wire(), context: OfferCommandContext = context(), frame: OfferCommandFrame = this.frame) =
        OfferCommandGuard.denial(requireNotNull(OfferCommand.decode(wire)), context, frame)

    @Test fun roundTripsClosedOperations() {
        for (action in listOf("read_list", "read_details", "add_offer", "confirm_offer")) {
            val command = requireNotNull(OfferCommand.decode(wire(action)))
            assertEquals(command.encode(), requireNotNull(OfferCommand.decode(command.encode())).encode())
            assertNull(check(wire(action)))
        }
    }

    @Test fun rejectsMalformedOrExtendedObjects() {
        val valid = wire()
        for (input in listOf("", "[]", "null", "$valid {}", valid.dropLast(1),
            wire(extra = ",\"script\":\"alert(1)\""), wire("navigate"),
            wire(extra = ",\"version\":1"), wire(extra = ",\"vers\\u0069on\":1"),
            valid.replace("\"version\":1", "\"version\":\"1\""),
            valid.replace("\"generation\":1", "\"generation\":1.0"),
            valid.replace("\"generation\":1", "\"generation\":0"),
            valid.replace("\"generation\":1", "\"generation\":9223372036854775808"),
            valid.replace(request, "https://evil.example"), wire("read_list", ",\"offer\":\"$offer\""),
            " ".repeat(2049) + valid)) assertNull(OfferCommand.decode(input))
    }

    @Test fun rejectsEachStaleOrForgedBinding() {
        val base = context()
        for (changed in listOf(
            base.copy(card = CardKey("amex", card.cardId)),
            base.copy(card = CardKey("chase", "c_fedcba9876543210")),
            base.copy(connection = "p_fedcba9876543210"), base.copy(requestId = "r_" + "4".repeat(32)),
            base.copy(generation = 2), base.copy(nonce = "5".repeat(32)),
            base.copy(bindingVerified = false), base.copy(offerHandle = "o_" + "6".repeat(32)),
            base.copy(requestPending = false),
        )) assertNotNull(check(context = changed))
    }

    @Test fun rejectsUnexpectedFramesAndOrigins() {
        for (changed in listOf(frame.copy(mainFrame = false), frame.copy(origin = "https://evilchase.com"),
            frame.copy(origin = "http://secure.chase.com"), frame.copy(origin = "https://secure.chase.com/other"),
            frame.copy(origin = "https://user@secure.chase.com"))) assertNotNull(check(frame = changed))
        assertNotNull(check(context = context().copy(allowedHosts = emptySet())))
    }

    @Test fun captureAndTestAlwaysDenyEnrollment() {
        for (mode in listOf(OfferExecutionMode.CAPTURE, OfferExecutionMode.TEST)) {
            assertEquals(OfferCommandDenial.MUTATION_DISABLED, check(context = context().copy(mode = mode)))
            assertNull(check(wire("read_list"), context().copy(mode = mode)))
        }
    }

    @Test fun admissionAndCurrentPolicyAreRequired() {
        val base = context()
        for (changed in listOf(base.copy(readAdmitted = false), base.copy(enrollmentAdmitted = false),
            base.copy(globalEnabled = false), base.copy(cardEnabled = false), base.copy(sourceFresh = false),
            base.copy(restrictionCleared = false),
            base.copy(eligible = OfferEligibility.UNKNOWN), base.copy(eligible = OfferEligibility.INELIGIBLE),
            base.copy(enrollment = OfferEnrollment.UNKNOWN), base.copy(enrollment = OfferEnrollment.ADDED))) {
            assertNotNull(check(context = changed))
        }
        assertNotNull(check(wire("read_details"), base.copy(detailsReadOnly = false)))
    }

    @Test fun defaultContextDoesNotAdmitSources() {
        val closed = OfferCommandContext(card, "p_0123456789abcdef", request, 1, nonce,
            "https://secure.chase.com", setOf("chase.com"))
        assertNotNull(check(wire("read_list"), closed))
        assertFalse(requireNotNull(OfferCommand.decode(wire())).toString().contains(request))
        assertFalse(context().toString().contains(nonce))
    }

    @Test fun rejectsMissingFieldsCoercionAndExecutableData() {
        val valid = wire()
        for (input in listOf(
            valid.replace("\"version\":1,", ""), valid.replace("\"version\":1", "\"version\":2"),
            valid.replace("\"generation\":1", "\"generation\":true"),
            valid.replace("\"generation\":1", "\"generation\":1e0"),
            valid.replace("\"generation\":1", "\"generation\":-1"),
            valid.replace("\"nonce\":\"$nonce\"", "\"nonce\":null"),
            valid.replace(card.cardId, "1234"), valid.replace(offer, "o_" + "3".repeat(33)),
            valid.replace("\"connection\":\"p_0123456789abcdef\"", "\"connection\":[]"),
            wire(extra = ",\"enrollmentAdmitted\":true"),
            wire(extra = ",\"url\":\"javascript:alert(1)\""),
            wire(extra = ",\"selector\":\"#private\""),
            valid.replace("\"action\":\"add_offer\"", "\"action\":\"add_offer;alert(1)\""),
        )) assertNull(OfferCommand.decode(input))
    }
}
