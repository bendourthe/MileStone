package com.bendourthe.milestone.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.bendourthe.milestone.data.settings.DataStoreBenefitsDisplaySettings
import com.bendourthe.milestone.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class DataStoreBenefitsDisplaySettingsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val first = CardKey("amex", "1234")
    private val second = CardKey("amex", "5678")

    @Test fun defaultsAndCardScopedChangesSurviveReopeningTheStore() = runTest(UnconfinedTestDispatcher()) {
        val job = SupervisorJob()
        val file = tmp.root.resolve("benefits.preferences_pb")
        val repo = DataStoreBenefitsDisplaySettings(PreferenceDataStoreFactory.create(scope = CoroutineScope(coroutineContext + job)) { file })
        assertEquals(setOf(BenefitsCategory.OTHER), repo.observe(first).first().collapsed)
        repo.setCompletedLast(first, true)
        repo.setSort(first, BenefitsSort.DEADLINE)
        repo.setCollapsed(first, BenefitsCategory.OTHER, false)
        repo.setCollapsed(first, BenefitsCategory.CREDITS, true)
        repo.acknowledge(first, "enrollment:offer", 100)
        val welcome = WelcomeBonusSetup(10_000, 100_000, LocalDate.of(2027, 1, 1), "Welcome reward")
        repo.setWelcomeBonus(first, welcome)
        assertEquals(BenefitsDisplayPreferences(), repo.observe(second).first())
        job.cancelAndJoin()
        val reopened = DataStoreBenefitsDisplaySettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        val value = reopened.observe(first).first()
        assertTrue(value.completedLast)
        assertEquals(BenefitsSort.DEADLINE, value.sort)
        assertEquals(setOf(BenefitsCategory.CREDITS), value.collapsed)
        assertEquals(welcome, value.welcomeBonus)
        assertTrue(value.isAcknowledged("enrollment:offer", 100))
        assertFalse(value.isAcknowledged("enrollment:offer", 101))
        reopened.setWelcomeBonus(first, null)
        assertNull(reopened.observe(first).first().welcomeBonus)
        assertTrue(reopened.observe(first).first().completedLast)
    }

    @Test fun updatingOneAcknowledgementPreservesTheOthersAndAlertIdentityMayContainSeparators() = runTest(UnconfinedTestDispatcher()) {
        val repo = DataStoreBenefitsDisplaySettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("ack.preferences_pb") })
        repo.acknowledge(first, "one\u001efield", 100)
        repo.acknowledge(first, "two", 100)
        repo.acknowledge(first, "one\u001efield", 101)
        val value = repo.observe(first).first()
        assertEquals(mapOf("one\u001efield" to 101L, "two" to 100L), value.acknowledged)
        assertFalse(value.isAcknowledged("one\u001efield", 100))
    }

    @Test fun groupingDefaultsToByProgramAndSurvivesRestartWithoutChangingPerCardPreferences() = runTest(UnconfinedTestDispatcher()) {
        val job = SupervisorJob()
        val file = tmp.root.resolve("grouping.preferences_pb")
        val opaque = CardKey("chase", "c_0123456789abcdef")
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(coroutineContext + job)) { file }
        val repo = DataStoreBenefitsDisplaySettings(store)

        // Seed legacy per-card preferences across both legacy-digits and opaque-id cards.
        repo.setSort(first, BenefitsSort.REMAINING)
        repo.setCompletedLast(first, true)
        repo.setCollapsed(first, BenefitsCategory.CREDITS, true)
        repo.acknowledge(first, "alert:1", 42)
        val welcome = WelcomeBonusSetup(50_000, 400_000, LocalDate.of(2027, 3, 15), "60k points")
        repo.setWelcomeBonus(first, welcome)
        repo.recordReadOutcome(first, 1_700_000_000_000L, 7, setOf(BenefitSection.CREDIT_EARNED, BenefitSection.LISTED))
        repo.setSort(opaque, BenefitsSort.NAME_DESC)
        repo.setCompletedLast(opaque, true)

        val beforeFirst = repo.observe(first).first()
        val beforeOpaque = repo.observe(opaque).first()
        assertEquals(BenefitsGroupingMode.DEFAULT, repo.observeGroupingMode().first())
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, BenefitsGroupingMode.DEFAULT)

        repo.setGroupingMode(BenefitsGroupingMode.BY_PROGRAM)
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, repo.observeGroupingMode().first())
        job.cancelAndJoin()

        val reopenedStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        val reopened = DataStoreBenefitsDisplaySettings(reopenedStore)
        assertEquals(BenefitsGroupingMode.BY_PROGRAM, reopened.observeGroupingMode().first())
        assertEquals(beforeFirst, reopened.observe(first).first())
        assertEquals(beforeOpaque, reopened.observe(opaque).first())

        // Switching back to By category also leaves every per-card preference intact.
        reopened.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        assertEquals(BenefitsGroupingMode.BY_CATEGORY, reopened.observeGroupingMode().first())
        assertEquals(beforeFirst, reopened.observe(first).first())
        assertEquals(beforeOpaque, reopened.observe(opaque).first())
    }

    @Test fun invalidStoredGroupingResolvesToDefaultWithoutDestructiveWrite() = runTest(UnconfinedTestDispatcher()) {
        val file = tmp.root.resolve("invalid_grouping.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        val repo = DataStoreBenefitsDisplaySettings(store)
        repo.setSort(first, BenefitsSort.DEADLINE)
        store.edit { it[DataStoreBenefitsDisplaySettings.GROUPING_MODE_KEY] = "LEGACY_CORRUPT_VALUE" }

        assertEquals(BenefitsGroupingMode.DEFAULT, repo.observeGroupingMode().first())
        // Reading an invalid value must not perform a destructive write or alter per-card keys.
        assertEquals("LEGACY_CORRUPT_VALUE", store.data.first()[DataStoreBenefitsDisplaySettings.GROUPING_MODE_KEY])
        assertEquals(BenefitsSort.DEADLINE, repo.observe(first).first().sort)
    }

    @Test fun unreadableGroupingStoreSurfacesIoExceptionWithoutMaskingFailure() = runTest(UnconfinedTestDispatcher()) {
        val failing = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("storage offline") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                throw IOException("write offline")
            }
        }
        val repo = DataStoreBenefitsDisplaySettings(failing)
        assertThrows(IOException::class.java) { runBlockingTestFirst(repo) }
        var writeFailed = false
        try {
            repo.setGroupingMode(BenefitsGroupingMode.BY_CATEGORY)
        } catch (_: IOException) {
            writeFailed = true
        }
        assertTrue(writeFailed)
    }

    @Test fun concurrentGroupingWritesSerializeAndPreservePerCardSettings() = runTest(UnconfinedTestDispatcher()) {
        val file = tmp.root.resolve("concurrent_grouping.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        val repo = DataStoreBenefitsDisplaySettings(store)
        repo.setSort(first, BenefitsSort.DEADLINE)
        repo.setCompletedLast(first, true)

        val sequence = listOf(
            BenefitsGroupingMode.BY_CATEGORY,
            BenefitsGroupingMode.BY_PROGRAM,
            BenefitsGroupingMode.BY_CATEGORY,
            BenefitsGroupingMode.BY_PROGRAM,
            BenefitsGroupingMode.BY_CATEGORY,
        )
        sequence.map { mode -> async { repo.setGroupingMode(mode) } }.awaitAll()
        val settled = repo.observeGroupingMode().first()
        assertTrue(settled in BenefitsGroupingMode.entries)
        assertEquals(BenefitsSort.DEADLINE, repo.observe(first).first().sort)
        assertTrue(repo.observe(first).first().completedLast)
    }

    private fun runBlockingTestFirst(repo: DataStoreBenefitsDisplaySettings): BenefitsGroupingMode =
        kotlinx.coroutines.runBlocking { repo.observeGroupingMode().first() }
}
