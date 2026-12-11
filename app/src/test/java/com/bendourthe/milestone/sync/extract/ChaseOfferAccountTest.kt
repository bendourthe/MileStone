package com.bendourthe.milestone.sync.extract

import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.Connection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChaseOfferAccountTest {
    private val raw = "syntheticAccountABC"
    private val url = "https://secure.chase.com/web/auth/dashboard#/offers?accountId=$raw"
    private val keys = BindingHasher(ByteArray(32) { 7 })
    private val connection = Connection("p_synthetic", "chase", CardSegment.PERSONAL, 0, 1)
    private val card = CardKey("chase", "c_0123456789abcdef")

    @Test fun usesExistingNativeBindingHashWithoutExposingTheIdentifier() {
        val account = requireNotNull(ChaseOfferAccount.fromPage(url))
        assertEquals(keys.hash("chase:offers-account", raw), account.bindingHash(keys))
        assertNotEquals(keys.hash("chase", raw), account.bindingHash(keys))
        assertFalse(account.toString().contains(raw))
        assertFalse(account.toString().contains("https"))
    }

    @Test fun equalEncodedDuplicatesAreOneAccountAndConflictsAreRejected() {
        val duplicate = "https://secure.chase.com/web/auth/dashboard?accountId=$raw#/offers;accountId=synthetic%41ccountABC"
        assertEquals(keys.hash("chase:offers-account", raw), requireNotNull(ChaseOfferAccount.fromPage(duplicate)).bindingHash(keys))
        assertNull(ChaseOfferAccount.fromPage(duplicate.replace("synthetic%41ccountABC", "syntheticAccountXYZ")))
        assertNull(ChaseOfferAccount.fromPage(url + "&cardId=syntheticCardXYZ"))
    }

    @Test fun rejectsUnexpectedPagesOriginsAndMalformedOrDisplayIdentifiers() {
        for (input in listOf(url.replace("https:", "http:"), url.replace("secure.chase.com", "evilchase.com"),
            url.replace("secure.chase.com", "www.chase.com"), url.replace("secure.chase.com", "user@secure.chase.com"),
            url.replace("dashboard", "login"), url.replace(raw, "1234"), url.replace(raw, "12345"),
            url.replace(raw, "1234567890123456"), url.replace(raw, "mds-select-1-option-0"),
            url.replace(raw, "%ZZ"), url.replace(raw, "%3Cscript%3E"), url + "x".repeat(8192))) {
            assertNull(ChaseOfferAccount.fromPage(input))
        }
        assertNull(ChaseOfferAccount.fromPage(null))
    }

    @Test fun resolvesOnlyThroughAVerifiedOffersAliasToTheExistingCard() = runBlocking {
        val account = requireNotNull(ChaseOfferAccount.fromPage(url))
        var calls = 0
        val resolved = account.resolveCard(connection, connection.connectionId, keys) { connectionId, hash ->
            calls++
            assertEquals(connection.connectionId, connectionId)
            assertEquals(keys.hash("chase:offers-account", raw), hash)
            ChaseOfferCardBinding(connectionId, hash, card, verified = true)
        }
        assertEquals(card, resolved)
        assertEquals(1, calls)
    }

    @Test fun wrongProfileOrProgramDoesNotEvenQueryTheRegistry() = runBlocking {
        val account = requireNotNull(ChaseOfferAccount.fromPage(url))
        val forbidden: suspend (String, String) -> ChaseOfferCardBinding? = { _, _ -> error("Unexpected registry query") }
        assertNull(account.resolveCard(connection, "p_other", keys, forbidden))
        assertNull(account.resolveCard(connection, null, keys, forbidden))
        assertNull(account.resolveCard(connection.copy(programId = "amex"), connection.connectionId, keys, forbidden))
    }

    @Test fun missingAmbiguousForeignAndLegacyBindingsStayUnresolved() = runBlocking {
        val account = requireNotNull(ChaseOfferAccount.fromPage(url))
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { _, _ -> null })
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { id, hash -> ChaseOfferCardBinding(id, hash, CardKey("amex", card.cardId), true) })
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { id, hash -> ChaseOfferCardBinding(id, hash, CardKey("chase", "1234"), true) })
    }

    @Test fun rejectsPendingOtherConnectionAndBenefitsNamespaceAliases() = runBlocking {
        val account = requireNotNull(ChaseOfferAccount.fromPage(url))
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { id, hash -> ChaseOfferCardBinding(id, hash, card) })
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { _, hash -> ChaseOfferCardBinding("p_other", hash, card, true) })
        assertNull(account.resolveCard(connection, connection.connectionId, keys) { id, _ -> ChaseOfferCardBinding(id, keys.hash("chase", raw), card, true) })
        val alias = ChaseOfferCardBinding(connection.connectionId, account.bindingHash(keys), card, true)
        assertFalse(alias.toString().contains(raw))
        assertFalse(alias.toString().contains(alias.accountHash))
    }
}
