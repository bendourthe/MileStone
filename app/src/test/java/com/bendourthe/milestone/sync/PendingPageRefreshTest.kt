package com.bendourthe.milestone.sync

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.bendourthe.milestone.domain.CardKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PendingPageRefreshTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val record = PendingPageRefresh(RefreshPage.BENEFITS, RefreshTarget(), listOf("amex", "chase", "citi"), setOf("amex"))

    private fun file() = tmp.root.resolve("pending.preferences_pb")
    private fun store(scope: TestScope) = PreferenceDataStoreFactory.create(scope = scope.backgroundScope) { file() }

    @Test fun continueRestartsFromTheFirstUnfinishedProgram() {
        assertEquals(listOf("chase", "citi"), record.remaining)
        assertEquals("Your Benefits refresh did not finish (1 of 3 programs).", record.message)
    }

    @Test fun aRecordRoundTripsWithItsTarget() {
        val card = PendingPageRefresh(RefreshPage.OFFERS, RefreshTarget("chase", CardKey("chase", "12345")), listOf("chase"))
        assertEquals(card, PendingPageRefresh.decode(RefreshPage.OFFERS, card.encode()))
        assertEquals(record, PendingPageRefresh.decode(RefreshPage.BENEFITS, record.encode()))
    }

    @Test fun anUnreadableOrOutdatedRecordIsDiscarded() {
        assertNull(PendingPageRefresh.decode(RefreshPage.BENEFITS, "garbage"))
        assertNull(PendingPageRefresh.decode(RefreshPage.BENEFITS, "0||||"))
        assertNull(PendingPageRefresh.decode(RefreshPage.BENEFITS, "1||||"))
    }

    @Test fun aRemovedProgramIsDroppedAndAPageAlreadyRefreshingDiscardsTheRecord() {
        assertEquals(listOf("amex", "citi"), record.resolve(setOf("amex", "citi"), pageRefreshing = false)?.programs)
        assertNull("Only finished programs left", record.resolve(setOf("amex"), pageRefreshing = false))
        assertNull(record.resolve(setOf("amex", "chase", "citi"), pageRefreshing = true))
        val targeted = record.copy(target = RefreshTarget("chase"))
        assertNull("A target program that was removed discards the record", targeted.resolve(setOf("amex", "citi"), false))
    }

    @Test fun theStoreRecordsProgressAndClears() = runTest(UnconfinedTestDispatcher()) {
        val pending = PendingPageRefreshStore(store(this))
        pending.start(record.copy(done = emptySet()))
        pending.markDone(RefreshPage.BENEFITS, "amex")
        assertEquals(mapOf(RefreshPage.BENEFITS to record), pending.pending.first())
        pending.clear(RefreshPage.BENEFITS)
        assertEquals(emptyMap<RefreshPage, PendingPageRefresh>(), pending.pending.first())
    }

    @Test fun anUnreadableStoredRecordIsLeftOut() = runTest(UnconfinedTestDispatcher()) {
        val data = store(this)
        data.edit { it[stringPreferencesKey("pending_offers")] = "not a record" }
        assertEquals(emptyMap<RefreshPage, PendingPageRefresh>(), PendingPageRefreshStore(data).pending.first())
    }
}
