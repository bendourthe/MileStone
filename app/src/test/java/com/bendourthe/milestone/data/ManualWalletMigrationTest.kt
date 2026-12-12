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

/** Version 10 only adds the manual wallet tables (ADR-0011): every existing row survives unchanged. */
@RunWith(AndroidJUnit4::class)
class ManualWalletMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = instrumentation.targetContext.getDatabasePath("manual-wallet-migration-test.db"),
        driver = AndroidSQLiteDriver(), databaseClass = MileStoneDatabase::class,
    )

    @Test
    fun version10KeepsEveryExistingRowAndAddsEmptyWalletTables() {
        val before = helper.createDatabase(9)
        before.execSQL("INSERT INTO loyalty_accounts (programId, consecutiveFailures, sortOrder, status, addedEpochMs) VALUES ('amex', 0, 0, 'CONNECTED', 1)")
        before.execSQL("INSERT INTO cards (programId, cardId, lastDigits, name, sortOrder, benefitsReadGeneration) VALUES ('amex', '1001', '1001', 'Fixture card', 0, 2)")
        before.execSQL("INSERT INTO issuer_connections (connectionId, programId, segment, sortOrder, addedEpochMs, inventoryComplete) VALUES ('amex', 'amex', 'PERSONAL', 0, 1, 1)")
        before.execSQL("INSERT INTO card_coverage VALUES ('amex', 'amex', '1001', '${"c".repeat(64)}', 10)")
        val tables = listOf("loyalty_accounts" to 10, "cards" to 10, "issuer_connections" to 7, "card_coverage" to 5)
        val expected = tables.associate { (table, columns) -> table to before.rows("SELECT * FROM $table", columns) }
        before.close()

        val after = helper.runMigrationsAndValidate(10)
        for ((table, columns) in tables) assertEquals(table, expected[table], after.rows("SELECT * FROM $table", columns))
        assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM manual_cards", 1))
        assertEquals(listOf(listOf("0")), after.rows("SELECT COUNT(*) FROM owned_card_assumptions", 1))
        assertEquals(emptyList<List<String?>>(), after.rows("PRAGMA foreign_key_check", 4))
        after.close()
    }

    private fun SQLiteConnection.rows(sql: String, columns: Int): List<List<String?>> = prepare(sql).use { statement ->
        buildList { while (statement.step()) add((0 until columns).map { if (statement.isNull(it)) null else statement.getText(it) }) }
    }
}
