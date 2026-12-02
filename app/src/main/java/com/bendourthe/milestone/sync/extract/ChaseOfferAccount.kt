package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.Connection
import com.bendourthe.milestone.domain.OfferCardLinkRepository
import com.bendourthe.milestone.domain.OfferSourceKey
import com.bendourthe.milestone.domain.OfferSourceKind
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** A native source-specific alias. Pending aliases cannot resolve a card. Raw issuer values are never stored. */
data class ChaseOfferCardBinding(
    val connectionId: String,
    val accountHash: String,
    val card: CardKey,
    val verified: Boolean = false,
) {
    override fun toString(): String = "ChaseOfferCardBinding(<redacted>)"
}

/** A native page-route candidate, held in memory only. This does not admit an offer source or action. */
class ChaseOfferAccount private constructor(private val control: String) {
    // Offers account ids and Benefits radio ids are different issuer namespaces, even if values ever coincide.
    fun bindingHash(keys: BindingHasher): String = keys.hash("chase:offers-account", control)

    suspend fun resolveCard(connection: Connection, activeProfileConnectionId: String?, keys: BindingHasher,
                            links: OfferCardLinkRepository): CardKey? = resolveCard(connection, activeProfileConnectionId, keys) { id, hash ->
        val source = OfferSourceKey(id, OfferSourceKind.CHASE_ACCOUNT, hash)
        links.resolve(source)?.takeIf { it.source == source }?.let { ChaseOfferCardBinding(id, hash, it.card, verified = true) }
    }

    /** Requires a verified Offers alias to an existing card, never a Benefits-control or display-text lookup. */
    suspend fun resolveCard(
        connection: Connection,
        activeProfileConnectionId: String?,
        keys: BindingHasher,
        lookup: suspend (String, String) -> ChaseOfferCardBinding?,
    ): CardKey? {
        if (connection.programId != "chase" || activeProfileConnectionId != connection.connectionId) return null
        val hash = bindingHash(keys)
        return lookup(connection.connectionId, hash)?.takeIf {
            it.verified && it.connectionId == connection.connectionId && it.accountHash == hash &&
                it.card.programId == "chase" && LOCAL_CARD.matches(it.card.cardId)
        }?.card
    }

    override fun toString(): String = "ChaseOfferAccount(<redacted>)"

    companion object {
        private val LOCAL_CARD = Regex("c_[0-9a-f]{16}")
        private val POSITIONAL = Regex("mds-select-.*-option-[0-9]+", RegexOption.IGNORE_CASE)
        private val OTHER_ACCOUNT_FIELDS = setOf("accountidentifier", "selectedaccountid", "cardid", "cardidentifier")

        fun fromPage(url: String?): ChaseOfferAccount? {
            if (url == null || url.length > 8192) return null
            return try {
                val page = URI(url)
                if (page.scheme != "https" || !page.host.equals("secure.chase.com", ignoreCase = true) ||
                    page.rawUserInfo != null || page.port !in listOf(-1, 443) ||
                    page.rawPath != "/web/auth/dashboard") return null
                val values = mutableSetOf<String>()
                for (section in listOfNotNull(page.rawQuery, page.rawFragment)) {
                    for (part in section.split('?', '&', ';')) {
                        val separator = part.indexOf('=')
                        if (separator < 0) continue
                        val field = decode(part.substring(0, separator)).lowercase(Locale.ROOT)
                        if (field in OTHER_ACCOUNT_FIELDS) return null
                        if (field != "accountid") continue
                        val value = decode(part.substring(separator + 1))
                        if (value.length < 6 || !ChaseBenefitsReader.isControl(value) || POSITIONAL.matches(value)) return null
                        values += value
                    }
                }
                values.singleOrNull()?.let(::ChaseOfferAccount)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: java.net.URISyntaxException) {
                null
            }
        }

        private fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")
    }
}
