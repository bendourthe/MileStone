package com.bendourthe.milestone.data.db

import android.os.Process
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.CardAssumptions
import com.bendourthe.milestone.domain.CardSegment
import com.bendourthe.milestone.domain.Connection
import com.bendourthe.milestone.domain.ManualCardId
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.UserRule
import com.bendourthe.milestone.domain.WalletWrite
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 3 real-boundary check (plan v0.8.0). Two instances of one product with different assumptions survive a restart
 * and a complete connected-card removal that deletes only the connected card. Everything is synthetic and uses its own
 * database file.
 *
 * With no argument (every connected run) one method seeds, closes and reopens the database, then verifies, so the case
 * always runs and never shows as skipped. With `-e manualWalletRestart seed`, then `am force-stop`, then
 * `-e manualWalletRestart verify`, the same steps run across a real process restart, which verify asserts.
 */
@RunWith(AndroidJUnit4::class)
class ManualWalletDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pidFile = File(context.filesDir, "manual-wallet-device-test.pid")
    private val idsFile = File(context.filesDir, "manual-wallet-device-test.ids")

    private fun open() = Room.databaseBuilder(context, MileStoneDatabase::class.java, DB).build()

    @Test
    fun manualCardsSurviveRestartAndConnectedRemoval(): Unit = runBlocking {
        when (InstrumentationRegistry.getArguments().getString("manualWalletRestart")) {
            "seed" -> seed()
            "verify" -> {
                assertNotEquals("the process must have restarted", pidFile.readText().trim(), Process.myPid().toString())
                verify()
            }
            else -> { seed(); verify() }
        }
    }

    private suspend fun seed() {
        context.deleteDatabase(DB)
        val db = open()
        val wallet = RoomManualWalletRepository(db)
        val (first, _) = wallet.create("Gold for groceries", "us.amex.gold-card", null, 1)
        val (second, _) = wallet.create("Gold for travel", "us.amex.gold-card", null, 2)
        assertEquals(WalletWrite.Saved(1), wallet.saveAssumptions(OwnedCardRef.Manual(first!!), assumptions("0.015", "4"), 0, 3))
        assertEquals(WalletWrite.Saved(1), wallet.saveAssumptions(OwnedCardRef.Manual(second!!), assumptions("0.020", "3"), 0, 3))
        RoomAccountRepository(db).addAccount("amex", AccountStatus.CONNECTED, 1)
        val cards = RoomCardRepository(db)
        assertTrue(cards.addConnection(Connection(CONNECTION, "amex", CardSegment.PERSONAL, 0, 1, null, false)))
        db.cardDao().upsertCard(CardEntity("amex", "1001", "1001", "Gold Card", 0, null, null))
        db.cardDao().upsertCoverage(CardCoverageEntity(CONNECTION, "amex", "1001", "d".repeat(64), 1))
        db.close()
        idsFile.writeText("${first.value}\n${second.value}")
        pidFile.writeText(Process.myPid().toString())
    }

    private suspend fun verify() {
        val (first, second) = idsFile.readLines().map { ManualCardId(it) }
        val db = open()
        val wallet = RoomManualWalletRepository(db)
        val cards = RoomCardRepository(db)
        suspend fun check() {
            val stored = wallet.observeCards().first()
            assertEquals(listOf(first, second), stored.map { it.id })
            assertEquals(listOf("Gold for groceries", "Gold for travel"), stored.map { it.label })
            assertEquals(BigDecimal("0.015"), wallet.observeAssumptions(OwnedCardRef.Manual(first)).first().unitValue)
            assertEquals(BigDecimal("0.020"), wallet.observeAssumptions(OwnedCardRef.Manual(second)).first().unitValue)
        }
        check()
        assertEquals(listOf("1001"), cards.observeCards("amex").first().map { it.cardId })
        cards.removeConnection(CONNECTION)
        assertEquals(emptyList<String>(), cards.observeCards("amex").first().map { it.cardId })
        check()
        db.close()
        context.deleteDatabase(DB)
        pidFile.delete()
        idsFile.delete()
    }

    private fun assumptions(unitValue: String, dining: String) =
        CardAssumptions(BigDecimal(unitValue), listOf(UserRule("dining", BigDecimal(dining))), emptyList(), 0, 0)

    private companion object {
        const val DB = "manual-wallet-device-test.db"
        const val CONNECTION = "amex_device_test"
    }
}
