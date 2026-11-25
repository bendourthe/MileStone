package com.bendourthe.milestone.sync.extract

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.Connection
import com.bendourthe.milestone.domain.OfferEligibility
import com.bendourthe.milestone.domain.OfferEnrollment
import com.bendourthe.milestone.sync.webview.HostPolicy
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter
import java.net.URI

enum class OfferAction(val wire: String) {
    READ_LIST("read_list"), READ_DETAILS("read_details"), ADD_OFFER("add_offer"), CONFIRM_OFFER("confirm_offer"),
}

/** A closed wire contract only. No dispatcher or page-controlled executable fields are exposed. */
class OfferCommand private constructor(
    val action: OfferAction,
    val requestId: String,
    val connection: String,
    val card: CardKey,
    val generation: Long,
    val nonce: String,
    val offer: String?,
) {
    override fun toString() = "OfferCommand(action=$action)"

    fun encode(): String {
        val output = StringWriter()
        JsonWriter(output).use { writer ->
            writer.beginObject()
            writer.name("version").value(1)
            writer.name("action").value(action.wire)
            writer.name("requestId").value(requestId)
            writer.name("connection").value(connection)
            writer.name("program").value(card.programId)
            writer.name("card").value(card.cardId)
            writer.name("generation").value(generation)
            writer.name("nonce").value(nonce)
            if (offer != null) writer.name("offer").value(offer)
            writer.endObject()
        }
        return output.toString()
    }

    companion object {
        private val required = setOf("version", "action", "requestId", "connection", "program", "card", "generation", "nonce")
        private val token = Regex("[0-9a-f]{32}")
        private val request = Regex("r_[0-9a-f]{32}")
        private val offerId = Regex("o_[0-9a-f]{32}")
        private val program = Regex("[a-z][a-z0-9_-]{0,47}")
        private val localCard = Regex("c_[0-9a-f]{16}")

        /** Reject before constructing a command; no input or parser exception is logged. */
        fun decode(json: String): OfferCommand? {
            if (json.length > 2048) return null
            return try {
                JsonReader(StringReader(json)).use { reader ->
                    reader.isLenient = false
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
                    reader.beginObject()
                    val fields = mutableMapOf<String, String>()
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if (name !in required && name != "offer" || name in fields) return null
                        val expected = if (name == "version" || name == "generation") JsonToken.NUMBER else JsonToken.STRING
                        if (reader.peek() != expected) return null
                        fields[name] = reader.nextString()
                    }
                    reader.endObject()
                    if (reader.peek() != JsonToken.END_DOCUMENT || !fields.keys.containsAll(required)) return null
                    if (fields["version"] != "1") return null
                    val action = OfferAction.entries.singleOrNull { it.wire == fields["action"] } ?: return null
                    val offer = fields["offer"]
                    if ((action == OfferAction.READ_LIST) != (offer == null)) return null
                    if (offer != null && !offerId.matches(offer)) return null
                    val generationText = fields.getValue("generation")
                    if (!Regex("[1-9][0-9]{0,18}").matches(generationText)) return null
                    val generation = generationText.toLongOrNull() ?: return null
                    if (!request.matches(fields.getValue("requestId")) || !token.matches(fields.getValue("nonce"))) return null
                    if (!Connection.isValidConnectionId(fields.getValue("connection"))) return null
                    if (!program.matches(fields.getValue("program")) || !localCard.matches(fields.getValue("card"))) return null
                    OfferCommand(action, fields.getValue("requestId"), fields.getValue("connection"),
                        CardKey(fields.getValue("program"), fields.getValue("card")), generation,
                        fields.getValue("nonce"), offer)
                }
            } catch (_: IOException) {
                null
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

enum class OfferExecutionMode { PRODUCTION, CAPTURE, TEST }
enum class OfferCommandDenial {
    MALFORMED, FRAME, BINDING, SOURCE, MUTATION_DISABLED, PAUSED, STATE, DETAILS_MAY_ENROLL, REPLAY, REQUEST_LIMIT,
}

sealed interface OfferCommandClaim {
    data class Accepted(val command: OfferCommand) : OfferCommandClaim
    data class Rejected(val reason: OfferCommandDenial) : OfferCommandClaim
}

/**
 * One native session's bounded, atomic request admission. The provider must read current native state.
 * Claims are consumed before returning, even if the future adapter fails; never retry an uncertain action.
 * This is not dispatch or persistent recovery. A future executor must retain its ledger across process loss
 * and revalidate document/policy state immediately before any issuer action.
 */
class OfferCommandGate(
    private val current: () -> OfferCommandContext?,
    private val maxClaims: Int = 1024,
) {
    init { require(maxClaims in 1..4096) { "Invalid offer request budget" } }
    private val claimed = mutableSetOf<String>()

    @Synchronized
    fun claim(json: String, frame: OfferCommandFrame): OfferCommandClaim {
        val command = OfferCommand.decode(json)
            ?: return OfferCommandClaim.Rejected(OfferCommandDenial.MALFORMED)
        val context = current() ?: return OfferCommandClaim.Rejected(OfferCommandDenial.BINDING)
        OfferCommandGuard.denial(command, context, frame)?.let { return OfferCommandClaim.Rejected(it) }
        if (command.requestId in claimed) return OfferCommandClaim.Rejected(OfferCommandDenial.REPLAY)
        if (claimed.size >= maxClaims) return OfferCommandClaim.Rejected(OfferCommandDenial.REQUEST_LIMIT)
        claimed.add(command.requestId)
        return OfferCommandClaim.Accepted(command)
    }
}

/** All fields come from native session/registry state, never from a page or a decoded command. */
data class OfferCommandContext(
    val card: CardKey,
    val connection: String,
    val requestId: String,
    val generation: Long,
    val nonce: String,
    val origin: String,
    val allowedHosts: Set<String>,
    val bindingVerified: Boolean = false,
    val readAdmitted: Boolean = false,
    val enrollmentAdmitted: Boolean = false,
    val mode: OfferExecutionMode = OfferExecutionMode.TEST,
    val globalEnabled: Boolean = true,
    val cardEnabled: Boolean = true,
    val eligible: OfferEligibility = OfferEligibility.UNKNOWN,
    val enrollment: OfferEnrollment = OfferEnrollment.UNKNOWN,
    val offerHandle: String? = null,
    val sourceFresh: Boolean = false,
    val detailsReadOnly: Boolean = false,
    val requestPending: Boolean = false,
    val restrictionCleared: Boolean = false,
) {
    override fun toString() = "OfferCommandContext(mode=$mode)"
}

/** Browser callback metadata, not claims supplied inside JSON. */
data class OfferCommandFrame(val origin: String, val mainFrame: Boolean) {
    override fun toString() = "OfferCommandFrame(mainFrame=$mainFrame)"
}

/** Validation only. A future native executor must recheck immediately before dispatch and consume requests once. */
object OfferCommandGuard {
    fun denial(command: OfferCommand, context: OfferCommandContext, frame: OfferCommandFrame): OfferCommandDenial? {
        val expectedOrigin = originHost(context.origin)
        if (!frame.mainFrame || expectedOrigin == null || originHost(frame.origin) != expectedOrigin ||
            !HostPolicy.isAllowed(frame.origin, context.allowedHosts)) return OfferCommandDenial.FRAME
        if (!context.requestPending || !context.bindingVerified || command.card != context.card || command.connection != context.connection ||
            command.requestId != context.requestId || command.generation != context.generation ||
            command.nonce != context.nonce || command.offer != context.offerHandle && command.action != OfferAction.READ_LIST) {
            return OfferCommandDenial.BINDING
        }
        if (!context.readAdmitted || !context.sourceFresh) return OfferCommandDenial.SOURCE
        if (command.action == OfferAction.READ_DETAILS && !context.detailsReadOnly) return OfferCommandDenial.DETAILS_MAY_ENROLL
        if (command.action == OfferAction.ADD_OFFER) {
            if (context.mode != OfferExecutionMode.PRODUCTION) return OfferCommandDenial.MUTATION_DISABLED
            if (!context.enrollmentAdmitted) return OfferCommandDenial.SOURCE
            if (!context.globalEnabled || !context.cardEnabled) return OfferCommandDenial.PAUSED
            if (!context.restrictionCleared || context.eligible != OfferEligibility.ELIGIBLE || context.enrollment != OfferEnrollment.NOT_ADDED) {
                return OfferCommandDenial.STATE
            }
        }
        return null
    }

    private fun originHost(value: String): String? {
        val uri = try { URI(value) } catch (_: IllegalArgumentException) { return null }
            catch (_: java.net.URISyntaxException) { return null }
        if (!uri.rawPath.isNullOrEmpty() && uri.rawPath != "/" || uri.rawQuery != null || uri.rawFragment != null) return null
        return HostPolicy.httpsHost(value)
    }
}
