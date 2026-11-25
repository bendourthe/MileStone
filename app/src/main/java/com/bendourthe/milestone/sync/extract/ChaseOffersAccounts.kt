package com.bendourthe.milestone.sync.extract

import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader

/** Account controls are transient. Only the binding hash and sanitized display context may be stored. */
internal class ChaseOffersAccount(val control: String, val label: String?, val ending: String?) {
    fun hash(keys: BindingHasher) = keys.hash("chase:offers-account", control)
    fun pageUrl(): String = "$ENTRY?accountId=${Uri.encode(control)}"
    override fun toString() = "ChaseOffersAccount(<redacted>)"
    companion object {
        // Observed current issuer router, not a private API endpoint or a page-supplied link.
        const val ENTRY = "https://secure.chase.com/web/auth/dashboard#/dashboard/merchantOffers/offer-hub"
    }
}

internal class ChaseOffersAccounts private constructor(val complete: Boolean, val accounts: List<ChaseOffersAccount>) {
    override fun toString() = "ChaseOffersAccounts(complete=$complete, count=${accounts.size})"
    companion object {
        fun decode(json: String, nonce: String): ChaseOffersAccounts? {
            if (json.length > 262144 || !Regex("[0-9a-f]{32}").matches(nonce)) return null
            return runCatching {
                JsonReader(StringReader(json)).use { reader ->
                    val seen = mutableSetOf<String>(); var complete = false; val accounts = mutableListOf<ChaseOffersAccount>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val name = reader.nextName(); require(seen.add(name))
                        when (name) {
                            "version" -> require(reader.peek() == JsonToken.NUMBER && reader.nextString() == "1")
                            "nonce" -> require(reader.peek() == JsonToken.STRING && reader.nextString() == nonce)
                            "complete" -> { require(reader.peek() == JsonToken.BOOLEAN); complete = reader.nextBoolean() }
                            "accounts" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    require(accounts.size < 500)
                                    val fields = mutableMapOf<String, String?>(); reader.beginObject()
                                    while (reader.hasNext()) {
                                        val key = reader.nextName(); require(key in setOf("id", "name", "ending") && key !in fields)
                                        fields[key] = if (reader.peek() == JsonToken.NULL) { reader.nextNull(); null } else {
                                            require(reader.peek() == JsonToken.STRING); reader.nextString()
                                        }
                                    }
                                    reader.endObject(); require(fields.keys == setOf("id", "name", "ending"))
                                    val id = requireNotNull(fields["id"])
                                    require(id.length in 6..256 && ChaseBenefitsReader.isControl(id))
                                    val ending = fields["ending"]?.also { require(Regex("[0-9]{4,5}").matches(it)) }
                                    val label = fields["name"]?.takeIf { value -> value.isNotBlank() && value.length <= 160 &&
                                        value.none { it.isDigit() || it.code < 32 || it in "${'$'}\u00a3\u20ac" } }
                                    accounts += ChaseOffersAccount(id, label, ending)
                                }
                                reader.endArray()
                            }
                            else -> error("Unknown account source field")
                        }
                    }
                    reader.endObject()
                    require(reader.peek() == JsonToken.END_DOCUMENT && seen == setOf("version", "nonce", "complete", "accounts"))
                    require(accounts.map { it.control }.distinct().size == accounts.size)
                    require(complete == accounts.isNotEmpty())
                    ChaseOffersAccounts(complete, accounts.toList())
                }
            }.getOrNull()
        }
    }
}
