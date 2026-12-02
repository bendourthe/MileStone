package com.bendourthe.milestone.data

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
class OfferLinkMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule val helper = MigrationTestHelper(instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath("offer-link-migration-test.db"),
        driver = AndroidSQLiteDriver(), databaseClass = MileStoneDatabase::class)

    @Test fun version6AddsEmptySourceLinksAndPreservesExistingRows() {
        val before = helper.createDatabase(5)
        before.execSQL("INSERT INTO loyalty_accounts (programId, consecutiveFailures, sortOrder, status, addedEpochMs) VALUES ('chase', 0, 0, 'CONNECTED', 1)")
        before.execSQL("INSERT INTO cards (programId, cardId, lastDigits, name, sortOrder, cardListReadEpochMs, benefitsReadEpochMs, benefitsReadGeneration, segment, segmentOverride) VALUES ('chase', 'c_0000000000000001', '1008', 'Fixture card', 0, 10, 11, 3, 'PERSONAL', 'BUSINESS')")
        before.execSQL("INSERT INTO issuer_connections (connectionId, programId, segment, sortOrder, addedEpochMs, inventoryReadEpochMs, inventoryComplete) VALUES ('chase', 'chase', 'PERSONAL', 0, 1, 10, 1)")
        before.execSQL("INSERT INTO card_coverage VALUES ('chase', 'chase', 'c_0000000000000001', '${"a".repeat(64)}', 10)")
        before.execSQL("INSERT INTO benefits (stableKey, programId, cardId, section, position, title, earnedCents, remainingCents, targetCents, periodLabel, periodEndEpochDay, periodLength, completed, description, enrollment) VALUES ('fixture-credit', 'chase', 'c_0000000000000001', 'CREDIT_EARNED', 0, 'Fixture credit', 500, 1000, 1500, 'Monthly', 20100, 'MONTHLY', 0, 'Fixture description', 'ENROLLED')")
        before.execSQL("INSERT INTO benefit_reminders VALUES ('fixture-credit', 20100, 'chase', 'c_0000000000000001', 12)")
        val tables = listOf("loyalty_accounts" to 10, "cards" to 10, "issuer_connections" to 7,
            "card_coverage" to 5, "benefits" to 15, "benefit_reminders" to 5)
        val expected = tables.associate { (table, columns) -> table to before.rows("SELECT * FROM $table", columns) }
        before.close()
        val after = helper.runMigrationsAndValidate(6)
        for ((table, columns) in tables) assertEquals(expected[table], after.rows("SELECT * FROM $table", columns))
        assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM offer_card_sources", 1))
        assertEquals(emptyList<List<String?>>(), after.rows("PRAGMA foreign_key_check", 4))
        after.close()
    }

    private fun SQLiteConnection.rows(sql: String, columns: Int): List<List<String?>> = prepare(sql).use { statement ->
        buildList { while (statement.step()) add((0 until columns).map { if (statement.isNull(it)) null else statement.getText(it) }) }
    }
}
