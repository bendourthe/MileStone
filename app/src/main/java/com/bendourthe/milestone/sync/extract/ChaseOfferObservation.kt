package com.bendourthe.milestone.sync.extract

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader

/** Display context only, never automatic card identity or an admission to enroll. */
class ChaseOfferObservation private constructor(val label: String?) {
    override fun toString() = "ChaseOfferObservation(<redacted>)"

    companion object {
        private val displayLabel = Regex("[^\\d$\u00a3\u20ac\\p{Cntrl}]{1,150}(?:\\s*\\([^\\d$\u00a3\u20ac\\p{Cntrl}]*[0-9]{4,5}\\))?")
        fun decode(json: String, expectedNonce: String): ChaseOfferObservation? {
            if (json.length > 1024 || !Regex("[0-9a-f]{32}").matches(expectedNonce)) return null
            return try {
                JsonReader(StringReader(json)).use { reader ->
                    reader.isLenient = false
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
                    reader.beginObject()
                    val seen = mutableSetOf<String>()
                    var label: String? = null
                    while (reader.hasNext()) {
                        val name = reader.nextName()
                        if (!seen.add(name)) return null
                        when (name) {
                            "version" -> if (reader.peek() != JsonToken.NUMBER || reader.nextString() != "1") return null
                            "nonce" -> if (reader.peek() != JsonToken.STRING || reader.nextString() != expectedNonce) return null
                            "page" -> if (reader.peek() != JsonToken.STRING || reader.nextString() != "offers") return null
                            "label" -> if (reader.peek() == JsonToken.NULL) reader.nextNull() else {
                                if (reader.peek() != JsonToken.STRING) return null
                                label = reader.nextString().trim().takeIf {
                                    it.length <= 160 && displayLabel.matches(it)
                                } ?: return null
                            }
                            else -> return null
                        }
                    }
                    reader.endObject()
                    if (seen != setOf("version", "nonce", "page", "label") || reader.peek() != JsonToken.END_DOCUMENT) return null
                    ChaseOfferObservation(label)
                }
            } catch (_: java.io.IOException) { null } catch (_: IllegalArgumentException) { null } catch (_: IllegalStateException) { null }
        }
    }
}
