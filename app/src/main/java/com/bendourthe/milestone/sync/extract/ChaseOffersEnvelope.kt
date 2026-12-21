package com.bendourthe.milestone.sync.extract

import android.util.JsonReader
import android.util.JsonToken
import androidx.core.text.HtmlCompat
import com.bendourthe.milestone.domain.*
import java.io.StringReader
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Transient read transport. Raw issuer identifiers are hashed before storage and never logged. */
internal class ChaseOffersEnvelope private constructor(
    val complete: Boolean,
    val limited: Boolean,
    val accountsComplete: Boolean,
    val accounts: List<String>,
    val ids: List<String>,
    private val rows: List<Row>,
    /** Debug-only counts: Chase status names and failed detail checks; never offer content. */
    val facts: Map<String, Int> = emptyMap(),
) {
    private class Row(val fields: Map<String, String?>, val add: Boolean, val check: Boolean) {
        override fun toString() = "ChaseOfferRow(<redacted>)"
    }
    val rowIds: Set<String> get() = rows.mapTo(mutableSetOf()) { it.fields.getValue("id")!! }
    override fun toString() = "ChaseOffersEnvelope(complete=$complete, count=${ids.size}, rows=${rows.size})"

    /** Ephemeral witness from a typed, nonce-bound row. Never persist or log this object. */
    internal fun actionWitness(rawId: String): org.json.JSONObject? {
        val row = rows.singleOrNull { it.fields["id"] == rawId } ?: return null
        return org.json.JSONObject().put("description", row.fields["description"] ?: org.json.JSONObject.NULL)
            .put("terms", row.fields["terms"] ?: org.json.JSONObject.NULL)
            .put("endDate", row.fields["endDate"] ?: org.json.JSONObject.NULL)
            .put("endTimestamp", row.fields["endTimestamp"] ?: org.json.JSONObject.NULL)
            .put("state", row.fields["state"]).put("add", row.add).put("check", row.check)
    }

    fun offers(card: CardKey, keys: BindingHasher, serverReadFresh: Boolean, checkActive: () -> Unit = {}): List<MerchantOffer> = rows.map { row ->
        checkActive()
        val raw = row.fields.getValue("id")!!
        val status = row.fields.getValue("state")
        val enrollment = when {
            !serverReadFresh -> OfferEnrollment.UNKNOWN
            status == "ACTIVATED" && !row.add -> OfferEnrollment.ADDED
            status in setOf("NEW", "SERVED") && !row.check -> OfferEnrollment.NOT_ADDED
            else -> OfferEnrollment.UNKNOWN
        }
        val date = row.fields["endDate"]
        val expiry = if (date != null) runCatching { LocalDate.parse(date).toEpochDay() }.getOrNull()
            else row.fields["endTimestamp"]?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.ISO_DATE_TIME).toEpochDay() }.getOrNull() }
        // Owner report 2026-12-20: without termsAndConditionsText, Chase puts the terms at the end of the marketing copy.
        val listedTerms = row.fields["terms"]?.let(::plain)?.takeIf(String::isNotBlank)
        val copy = row.fields["description"]?.let(::plain)
        val (description, terms) = if (listedTerms != null) copy to listedTerms else splitChaseCopy(copy)
        MerchantOffer(card, localId(keys, raw), row.fields["merchant"]?.takeIf(String::isNotBlank) ?: "Merchant unavailable",
            row.fields["title"]?.takeIf(String::isNotBlank) ?: "Offer details unavailable",
            description, OfferEligibility.UNKNOWN, enrollment,
            date ?: row.fields["endTimestamp"], terms = terms,
            category = row.fields["category"]?.takeIf(String::isNotBlank), expiryEpochDay = expiry,
            sourceFresh = serverReadFresh)
    }

    companion object {
        private val topKeys = setOf("version", "nonce", "complete", "limited", "accountsComplete", "accounts", "ids", "rows")
        /** Sent only when the request asks for diagnostics. */
        private val optionalKeys = setOf("limitFlags", "facts")
        private val FACT_NAME = Regex("^[a-zA-Z]{1,16}:[A-Za-z_]{1,40}$|^conflict$")
        private val textBounds = mapOf("id" to 256, "category" to 128, "merchant" to 256, "title" to 1024,
            "description" to 8192, "terms" to 16384, "endDate" to 64, "endTimestamp" to 64, "state" to 16)
        private val rowKeys = textBounds.keys + setOf("add", "check")
        private class Invalid : RuntimeException()
        private fun valid(value: String) = value.isNotBlank() && value.length <= 256 && value.all { it.code in 32..126 }
        fun localId(keys: BindingHasher, raw: String): String = "o_" + keys.hash("chase:offer", raw).take(32)
        private fun plain(value: String): String = HtmlCompat.fromHtml(value, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()

        fun decode(json: String, expectedNonce: String): ChaseOffersEnvelope? {
            if (json.length > 2_097_152 || !Regex("[0-9a-f]{32}").matches(expectedNonce)) return null
            return try {
                JsonReader(StringReader(json)).use { reader ->
                    val seen = mutableSetOf<String>()
                    var complete = false; var limited = false; var accountsComplete = false
                    var accounts: List<String> = emptyList(); var ids: List<String> = emptyList(); var rows: List<Row> = emptyList()
                    var facts: Map<String, Int> = emptyMap()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if (key !in topKeys && key !in optionalKeys || !seen.add(key)) throw Invalid()
                        when (key) {
                            "version" -> if (reader.peek() != JsonToken.NUMBER || reader.nextString() != "1") throw Invalid()
                            "nonce" -> if (reader.peek() != JsonToken.STRING || reader.nextString() != expectedNonce) throw Invalid()
                            "complete" -> complete = boolean(reader)
                            "limited" -> limited = boolean(reader)
                            "accountsComplete" -> accountsComplete = boolean(reader)
                            "limitFlags" -> if (reader.peek() != JsonToken.NUMBER) throw Invalid() else reader.skipValue()
                            "facts" -> facts = counts(reader)
                            "accounts" -> accounts = strings(reader, 500).also { values ->
                                if (values.any { it.length < 6 || !ChaseBenefitsReader.isControl(it) }) throw Invalid()
                            }
                            "ids" -> ids = strings(reader, 5000)
                            "rows" -> {
                                val parsed = mutableListOf<Row>()
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    if (parsed.size >= 250) throw Invalid()
                                    parsed += row(reader)
                                }
                                reader.endArray(); rows = parsed
                            }
                        }
                    }
                    reader.endObject()
                    val rowIds = rows.map { it.fields.getValue("id")!! }
                    if (reader.peek() != JsonToken.END_DOCUMENT || seen - optionalKeys != topKeys || complete && limited ||
                        accountsComplete != accounts.isNotEmpty() || rowIds.toSet().size != rowIds.size ||
                        !ids.toSet().containsAll(rowIds)) return null
                    ChaseOffersEnvelope(complete, limited, accountsComplete, accounts, ids, rows, facts)
                }
            } catch (_: Invalid) { null }
            catch (_: java.io.IOException) { null }
            catch (_: IllegalStateException) { null }
            catch (_: IllegalArgumentException) { null }
        }

        private fun counts(reader: JsonReader): Map<String, Int> {
            val values = mutableMapOf<String, Int>()
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                if (values.size >= 64 || !FACT_NAME.matches(name) || reader.peek() != JsonToken.NUMBER) throw Invalid()
                values[name] = reader.nextInt().also { if (it < 0 || it > 5000) throw Invalid() }
            }
            reader.endObject()
            return values
        }
        private fun boolean(reader: JsonReader): Boolean {
            if (reader.peek() != JsonToken.BOOLEAN) throw Invalid()
            return reader.nextBoolean()
        }
        private fun strings(reader: JsonReader, limit: Int): List<String> {
            val values = mutableListOf<String>()
            reader.beginArray()
            while (reader.hasNext()) {
                if (values.size >= limit || reader.peek() != JsonToken.STRING) throw Invalid()
                values += reader.nextString().also { if (!valid(it)) throw Invalid() }
            }
            reader.endArray()
            if (values.toSet().size != values.size) throw Invalid()
            return values
        }
        private fun row(reader: JsonReader): Row {
            val seen = mutableSetOf<String>(); val fields = mutableMapOf<String, String?>()
            var add = false; var check = false
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                if (key !in rowKeys || !seen.add(key)) throw Invalid()
                when (key) {
                    "add" -> add = boolean(reader)
                    "check" -> check = boolean(reader)
                    else -> {
                        fields[key] = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); null } else {
                            if (reader.peek() != JsonToken.STRING) throw Invalid()
                            reader.nextString().also { if (it.length > textBounds.getValue(key)) throw Invalid() }
                        }
                    }
                }
            }
            reader.endObject()
            if (seen != rowKeys || fields["id"]?.let(::valid) != true || fields["state"] !in setOf("ACTIVATED", "NEW", "SERVED", "UNKNOWN")) throw Invalid()
            return Row(fields, add, check)
        }
    }
}

/**
 * Splits Chase marketing copy into the offer's details and its terms (owner screenshots 2026-12-20: "Offer expires
 * 12/31/2026. Offer valid on first payment only..." follows the description and the merchant's blurb). The terms start at
 * the first line, after at least one line of details, that opens like Chase terms; failing that, at the first such
 * sentence inside the text. Copy that only opens like terms is all terms; copy with no such start is all details.
 */
internal fun splitChaseCopy(copy: String?): Pair<String?, String?> {
    val text = copy?.trim()?.takeIf(String::isNotEmpty) ?: return null to null
    if (CHASE_TERMS_START.containsMatchIn(text)) return null to text
    val lines = text.split('\n')
    val line = (1 until lines.size).firstOrNull { CHASE_TERMS_START.containsMatchIn(lines[it].trimStart()) }
    val at = if (line != null) lines.take(line).sumOf { it.length + 1 }
        else CHASE_TERMS_SENTENCE.find(text)?.range?.first?.takeIf { it > 0 }
    if (at == null) return text to null
    val details = text.substring(0, at).trim().takeIf(String::isNotEmpty)
    val terms = text.substring(at).trim().takeIf(String::isNotEmpty)
    return if (details == null || terms == null) text to null else details to terms
}

private val CHASE_TERMS_START = Regex(
    "^(offers?\\s+(only\\s+)?(expires?|valid|ends?|not\\s+valid|available)\\b|valid\\s+(only|on|through|until)\\b|expires?\\s|terms\\b)",
    RegexOption.IGNORE_CASE)
private val CHASE_TERMS_SENTENCE = Regex("(?<=[.!?]\\s)offers?\\s+(only\\s+)?(expires?|valid)\\b", RegexOption.IGNORE_CASE)

