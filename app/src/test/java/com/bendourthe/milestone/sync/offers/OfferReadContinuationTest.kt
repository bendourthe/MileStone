package com.bendourthe.milestone.sync.offers

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OfferReadContinuationTest {
    private lateinit var preferences: SharedPreferences
    private lateinit var cursor: OfferReadContinuation
    private val name = "fixture-read-cursor-${UUID.randomUUID()}"
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val connection = Connection("chase", "chase", CardSegment.PERSONAL, 0, 1)
    private val source = OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, "a".repeat(64))
    private val card = CardKey("chase", "c_0000000000000001")
    private fun id(value: Int) = value.toString(16).padStart(64, '0')
    @Before fun setup() { preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE); cursor = OfferReadContinuation(preferences) }
    @After fun close() { context.deleteSharedPreferences(name) }

    @Test fun growingEarlyPrefixDoesNotStarveLaterCardsOrSignIns() = runTest {
        val original = (1000 until 1010).map(::id).toSet()
        val cardVisits = mutableSetOf<String>(); val signInVisits = mutableSetOf<String>()
        repeat(10) { step ->
            val current = original + (0 until step * 10).map(::id)
            cardVisits += requireNotNull(cursor.takeAccounts(connection, current, true)).ids
            signInVisits += requireNotNull(cursor.takeConnections("chase", current)).ids
        }
        assertEquals(original, cardVisits)
        assertEquals(original, signInVisits)
    }

    @Test fun growingEarlyPrefixDoesNotStarveLaterOffers() = runTest {
        val original = (1000 until 1100).map(::id).toSet()
        val visited = mutableSetOf<String>()
        repeat(10) { step ->
            val current = original + (0 until step * 20).map(::id)
            val batch = requireNotNull(cursor.takeOffers(source, card, current, true, 10))
            assertEquals(10, batch.ids.size)
            assertTrue(batch.ids.all { it in original })
            assertTrue(visited.intersect(batch.ids.toSet()).isEmpty())
            visited += batch.ids
        }
        assertEquals(original, visited)
        val next = requireNotNull(cursor.takeOffers(source, card, original + (0 until 200).map(::id), true, 10))
        assertTrue(next.ids.all { it !in original })
    }

    @Test fun recreatingTheStoreContinuesTheSamePendingCycle() = runTest {
        val current = (0 until 100).map(::id).toSet()
        val first = requireNotNull(cursor.takeOffers(source, card, current, true, 12))
        val reopened = OfferReadContinuation(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val second = requireNotNull(reopened.takeOffers(source, card, current, true, 12))
        assertEquals((12 until 24).map(::id), second.ids)
        assertTrue(first.ids.intersect(second.ids.toSet()).isEmpty())
        assertEquals(76, second.remaining)
    }

    @Test fun partialManifestKeepsUnseenPendingWorkAndFullManifestPrunesRemovedIdentities() = runTest {
        val current = (0 until 6).map(::id).toSet()
        cursor.takeOffers(source, card, current, true, 2)
        val partial = requireNotNull(cursor.takeOffers(source, card, setOf(id(0)), false, 2))
        assertEquals(listOf(id(0)), partial.ids)
        assertEquals(4, partial.remaining)
        val full = requireNotNull(cursor.takeOffers(source, card, setOf(id(3), id(5)), true, 2))
        assertEquals(listOf(id(3), id(5)), full.ids)
        assertEquals(0, full.remaining)
    }

    @Test fun accountsOffersCardsAndConnectionsKeepIndependentProgress() = runTest {
        val current = (0 until 20).map(::id).toSet()
        val other = card.copy(cardId = "c_0000000000000002")
        assertEquals(listOf(id(0)), requireNotNull(cursor.takeAccounts(connection, current, true)).ids)
        assertEquals(listOf(id(0)), requireNotNull(cursor.takeOffers(source, card, current, true, 1)).ids)
        assertEquals(listOf(id(0)), requireNotNull(cursor.takeOffers(source, other, current, true, 1)).ids)
        assertEquals(listOf(id(1)), requireNotNull(cursor.takeAccounts(connection, current, true)).ids)
        assertEquals(listOf(id(0)), requireNotNull(cursor.takeAccounts(connection.copy(connectionId = "chase_2"), current, true)).ids)
        assertTrue(cursor.forgetConnection("chase"))
        assertEquals(listOf(id(1)), requireNotNull(cursor.takeAccounts(connection.copy(connectionId = "chase_2"), current, true)).ids)
        assertEquals(listOf(id(0)), requireNotNull(cursor.takeOffers(source, card, current, true, 1)).ids)
    }

    @Test fun simultaneousReadersReserveDisjointWorkWithinTheCycle() = runTest {
        val current = (0 until 100).map(::id).toSet()
        val batches = (0 until 10).map { async { requireNotNull(cursor.takeOffers(source, card, current, true, 5)).ids } }.awaitAll()
        assertEquals(50, batches.flatten().distinct().size)
    }

    @Test fun malformedStateAndFailedDurableWriteCannotClaimProgress() = runTest {
        val current = setOf(id(1), id(2))
        cursor.takeOffers(source, card, current, true, 1)
        val key = preferences.all.keys.single()
        preferences.edit().putString(key, "malformed").commit()
        assertNull(cursor.takeOffers(source, card, current, true, 1))
        preferences.edit().clear().commit()
        val failed = object : SharedPreferences by preferences {
            override fun edit(): SharedPreferences.Editor {
                val pending = preferences.edit()
                return object : SharedPreferences.Editor by pending {
                    override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                        pending.putString(key, value)
                        return this
                    }
                    override fun commit() = false
                }
            }
        }
        assertNull(OfferReadContinuation(failed).takeOffers(source, card, current, true, 1))
        assertTrue(preferences.all.isEmpty())
    }

    @Test fun rejectsUnhashedContinuationAndForeignCardScope() = runTest {
        try { cursor.takeOffers(source, card, setOf("raw-account-key"), true); fail("Unhashed identifier accepted") }
        catch (_: IllegalArgumentException) { }
        try { cursor.takeOffers(source, CardKey("amex", card.cardId), setOf(id(1)), true); fail("Foreign scope accepted") }
        catch (_: IllegalArgumentException) { }
        assertTrue(preferences.all.isEmpty())
        val batch = requireNotNull(cursor.takeOffers(source, card, setOf(id(1)), true))
        assertFalse(batch.toString().contains(id(1)))
    }
    @Test fun aPartialSnapshotWithOnlyNewRowsCanStillMakeProgress() = runTest {
        val old = (0 until 20).map(::id).toSet()
        cursor.takeOffers(source, card, old, true, 2)
        val current = (100 until 701).map(::id).toSet()
        val seen = mutableSetOf<String>()
        repeat(3) { seen += requireNotNull(cursor.takeOffers(source, card, current, false, 250)).ids }
        assertEquals(current, seen)
        assertEquals((2 until 20).map(::id), requireNotNull(cursor.takeOffers(source, card, old, false, 250)).ids)
    }

    @Test fun aDisjointPartialSnapshotAtTheQueueBoundRemainsReadableAfterReopen() = runTest {
        cursor.takeOffers(source, card, (0 until 5000).map(::id).toSet(), true, 1)
        val current = (5000 until 10000).map(::id).toSet()
        val first = requireNotNull(cursor.takeOffers(source, card, current, false, 250))
        assertEquals(250, first.ids.size)
        val reopened = OfferReadContinuation(context.getSharedPreferences(name, Context.MODE_PRIVATE))
        val second = requireNotNull(reopened.takeOffers(source, card, current, false, 250))
        assertEquals(250, second.ids.size)
        assertTrue(first.ids.intersect(second.ids.toSet()).isEmpty())
    }

}
