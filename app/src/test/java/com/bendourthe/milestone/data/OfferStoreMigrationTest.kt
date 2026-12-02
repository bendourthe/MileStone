package com.bendourthe.milestone.data

import kotlinx.coroutines.flow.first
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.db.MileStoneDatabase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfferStoreMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val helper = MigrationTestHelper(instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath("offer-store-migration-test.db"),
        driver = AndroidSQLiteDriver(), databaseClass = MileStoneDatabase::class)

    @Test fun version8PreservesExistingCardCoverageBenefitsAndOfferAliases() {
        val before = helper.createDatabase(6)
        before.execSQL("INSERT INTO loyalty_accounts (programId, consecutiveFailures, sortOrder, status, addedEpochMs) VALUES ('chase', 0, 0, 'CONNECTED', 1)")
        before.execSQL("INSERT INTO cards (programId, cardId, lastDigits, name, sortOrder, benefitsReadGeneration) VALUES ('chase', 'c_0000000000000001', '1008', 'Fixture card', 0, 3)")
        before.execSQL("INSERT INTO issuer_connections (connectionId, programId, segment, sortOrder, addedEpochMs, inventoryComplete) VALUES ('chase', 'chase', 'PERSONAL', 0, 1, 1)")
        before.execSQL("INSERT INTO card_coverage VALUES ('chase', 'chase', 'c_0000000000000001', '${"a".repeat(64)}', 10)")
        before.execSQL("INSERT INTO offer_card_sources VALUES ('chase', 'CHASE_ACCOUNT', '${"b".repeat(64)}', 'chase', 1, 1, 'Fixture source', '1008', 'chase', 'chase', 'c_0000000000000001', 'OWNER')")
        before.execSQL("INSERT INTO benefits (stableKey, programId, cardId, section, position, title, earnedCents, remainingCents, targetCents, periodLabel, periodEndEpochDay, periodLength, completed, description, enrollment) VALUES ('fixture-credit', 'chase', 'c_0000000000000001', 'CREDIT_EARNED', 0, 'Fixture credit', 500, 1000, 1500, 'Monthly', 20100, 'MONTHLY', 0, 'Fixture description', 'ENROLLED')")
        before.execSQL("INSERT INTO benefit_reminders VALUES ('fixture-credit', 20100, 'chase', 'c_0000000000000001', 12)")
        val tables = listOf("loyalty_accounts" to 10, "cards" to 10, "issuer_connections" to 7,
            "card_coverage" to 5, "offer_card_sources" to 12, "benefits" to 15, "benefit_reminders" to 5)
        val expected = tables.associate { (table, columns) -> table to before.rows("SELECT * FROM $table", columns) }
        before.close()
        val after = helper.runMigrationsAndValidate(8)
        for ((table, columns) in tables) assertEquals(expected[table], after.rows("SELECT * FROM $table", columns))
        for (table in listOf("merchant_offers", "offer_snapshots", "offer_additions", "offer_source_presence")) {
            assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM $table", 1))
        }
        assertEquals(emptyList<List<String?>>(), after.rows("PRAGMA foreign_key_check", 4))
        after.close()
    }

    @Test fun version7OffersAndHistoryAreRetainedWithUnknownSourceCoverage() {
        val before = helper.createDatabase(7)
        before.execSQL("INSERT INTO loyalty_accounts (programId, consecutiveFailures, sortOrder, status, addedEpochMs) VALUES ('chase', 0, 0, 'CONNECTED', 1)")
        before.execSQL("INSERT INTO cards (programId, cardId, lastDigits, name, sortOrder, benefitsReadGeneration) VALUES ('chase', 'c_0000000000000001', '1008', 'Fixture card', 0, 3)")
        before.execSQL("INSERT INTO issuer_connections (connectionId, programId, segment, sortOrder, addedEpochMs, inventoryComplete) VALUES ('chase', 'chase', 'PERSONAL', 0, 1, 1)")
        before.execSQL("INSERT INTO merchant_offers (programId, cardId, offerId, merchant, title, eligibility, enrollment, presence, sourceFresh, lastSeenEpochMs, lastConfirmedAddedEpochMs) VALUES ('chase', 'c_0000000000000001', 'fixture-offer', 'Fixture merchant', 'Fixture offer', 'UNKNOWN', 'ADDED', 'LISTED', 1, 10, 10)")
        before.execSQL("INSERT INTO offer_snapshots VALUES ('chase', 'c_0000000000000001', 'chase', 1, 10, 'COMPLETE')")
        before.execSQL("INSERT INTO offer_additions VALUES ('chase', 'c_0000000000000001', 'fixture-offer', '', 10)")
        before.close()
        val after = helper.runMigrationsAndValidate(8)
        assertEquals(listOf(listOf("fixture-offer", "ADDED", "10")), after.rows("SELECT offerId, enrollment, lastConfirmedAddedEpochMs FROM merchant_offers", 3))
        assertEquals(listOf(listOf("1")), after.rows("SELECT COUNT(*) FROM offer_additions", 1))
        assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM offer_source_presence", 1))
        assertEquals(emptyList<List<String?>>(), after.rows("PRAGMA foreign_key_check", 4))
        after.close()
        val db = androidx.room.Room.databaseBuilder(instrumentation.targetContext, MileStoneDatabase::class.java,
            "offer-store-migration-test.db").allowMainThreadQueries().build()
        try {
            kotlinx.coroutines.runBlocking {
                val saved = com.bendourthe.milestone.data.db.RoomOffersRepository(db)
                    .observeOffers(com.bendourthe.milestone.domain.CardKey("chase", "c_0000000000000001")).first()
                assertEquals(com.bendourthe.milestone.domain.OfferReadStatus.PARTIAL, saved.status)
                org.junit.Assert.assertFalse(saved.offers.single().sourceFresh)
                assertEquals(1, saved.additionHistory.size)
            }
        } finally { db.close() }
    }

    @Test fun version9AddsAutomationWithoutChangingStoredOffersOrSourceEvidence() {
        val before = helper.createDatabase(8)
        before.execSQL("INSERT INTO loyalty_accounts (programId, consecutiveFailures, sortOrder, status, addedEpochMs) VALUES ('chase', 0, 0, 'CONNECTED', 1)")
        before.execSQL("INSERT INTO cards (programId, cardId, lastDigits, name, sortOrder, benefitsReadGeneration) VALUES ('chase', 'c_0000000000000001', '1008', 'Fixture card', 0, 3)")
        before.execSQL("INSERT INTO issuer_connections (connectionId, programId, segment, sortOrder, addedEpochMs, inventoryComplete) VALUES ('chase', 'chase', 'PERSONAL', 0, 1, 1)")
        before.execSQL("INSERT INTO merchant_offers (programId, cardId, offerId, merchant, title, eligibility, enrollment, sourceVersion, presence, sourceFresh, lastSeenEpochMs, lastConfirmedAddedEpochMs) VALUES ('chase', 'c_0000000000000001', 'fixture-offer', 'Fixture merchant', 'Fixture offer', 'UNKNOWN', 'ADDED', 'v1', 'LISTED', 1, 10, 10)")
        before.execSQL("INSERT INTO offer_snapshots VALUES ('chase', 'c_0000000000000001', 'chase', 1, 10, 'COMPLETE')")
        before.execSQL("INSERT INTO offer_additions VALUES ('chase', 'c_0000000000000001', 'fixture-offer', 'v1', 10)")
        before.execSQL("INSERT INTO offer_source_presence VALUES ('chase', 'c_0000000000000001', 'fixture-offer', 'fixture-source', 1, 'v1')")
        val tables = listOf("merchant_offers" to 18, "offer_snapshots" to 6, "offer_additions" to 5, "offer_source_presence" to 6)
        val expected = tables.associate { (table, columns) -> table to before.rows("SELECT * FROM $table", columns) }
        before.close()
        val after = helper.runMigrationsAndValidate(9)
        for ((table, columns) in tables) assertEquals(expected[table], after.rows("SELECT * FROM $table", columns))
        for (table in listOf("offer_automation_state", "offer_card_controls", "offer_action_work", "offer_campaign_reservations"))
            assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM $table", 1))
        assertEquals(emptyList<List<String?>>(), after.rows("PRAGMA foreign_key_check", 4))
        after.close()
        val db = androidx.room.Room.databaseBuilder(instrumentation.targetContext, MileStoneDatabase::class.java,
            "offer-store-migration-test.db").allowMainThreadQueries().build()
        try {
            kotlinx.coroutines.runBlocking {
                val ledger = com.bendourthe.milestone.data.db.RoomOfferActionLedger(db)
                // Reading the global default creates its row, but grants no unknown card identity.
                val controls = ledger.controls(com.bendourthe.milestone.domain.CardKey("chase", "c_0000000000000001"))
                org.junit.Assert.assertTrue(controls.enabled)
                org.junit.Assert.assertFalse(controls.cardEnabled)
                assertEquals(1L, controls.revision)
                assertEquals(com.bendourthe.milestone.domain.OfferActionCounts(), ledger.observeCounts("chase").first())
            }
        } finally { db.close() }
    }

    private fun SQLiteConnection.rows(sql: String, columns: Int): List<List<String?>> = prepare(sql).use { statement ->
        buildList { while (statement.step()) add((0 until columns).map { if (statement.isNull(it)) null else statement.getText(it) }) }
    }
}
