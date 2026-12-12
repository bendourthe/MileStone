package com.bendourthe.milestone.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.CapUsage
import com.bendourthe.milestone.domain.CardAssumptions
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CustomProduct
import com.bendourthe.milestone.domain.ManualCardId
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.UserRule
import com.bendourthe.milestone.domain.WalletWrite
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Manual cards and per-card assumptions (ADR-0011): identity, revisions, conflicts and isolation from issuer data. */
@RunWith(AndroidJUnit4::class)
class ManualWalletRepositoryTest {
    private lateinit var db: MileStoneDatabase
    private lateinit var wallet: RoomManualWalletRepository

    private val custom = CustomProduct("Wattle Mutual", "AU", "Wattle Everyday", "Wattle Points", RewardUnit.POINTS, "AUD",
        listOf(UserRule("base", BigDecimal.ONE), UserRule("groceries", BigDecimal(2), "user supplied")))

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        wallet = RoomManualWalletRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun create(label: String = "Groceries card", productId: String? = "us.amex.gold-card"): ManualCardId {
        val (id, write) = wallet.create(label, productId, null, nowEpochMs = 10)
        assertEquals(WalletWrite.Saved(1), write)
        return id!!
    }

    @Test
    fun twoInstancesOfOneProductStayDistinct() = runTest {
        val first = create("Gold one")
        val second = create("Gold two")
        assertNotEquals(first, second)
        val cards = wallet.observeCards().first()
        assertEquals(listOf("Gold one", "Gold two"), cards.map { it.label })
        assertEquals(setOf("us.amex.gold-card"), cards.map { it.productId }.toSet())
    }

    @Test
    fun aCustomProductRoundTripsWithItsUserRules() = runTest {
        val (id, write) = wallet.create("Travel card", null, custom, 10)
        assertEquals(WalletWrite.Saved(1), write)
        assertEquals(custom, wallet.card(id!!)!!.custom)
    }

    @Test
    fun aStaleEditIsRefusedAndTheNewerValueKept() = runTest {
        val id = create()
        val card = wallet.card(id)!!
        assertEquals(WalletWrite.Saved(2), wallet.update(card.copy(label = "Renamed"), expectedRevision = 1, nowEpochMs = 20))
        assertEquals(WalletWrite.Conflict(2), wallet.update(card.copy(label = "Stale"), expectedRevision = 1, nowEpochMs = 30))
        assertEquals("Renamed", wallet.card(id)!!.label)
        assertEquals(WalletWrite.Conflict(2), wallet.remove(id, expectedRevision = 1))
        assertEquals("Renamed", wallet.card(id)!!.label)
    }

    @Test
    fun invalidInputChangesNothing() = runTest {
        val id = create()
        val card = wallet.card(id)!!
        val tooLong = wallet.update(card.copy(label = "x".repeat(257)), 1, 20)
        assertTrue(tooLong is WalletWrite.Invalid)
        val both = wallet.update(card.copy(custom = custom), 1, 20)
        assertTrue(both is WalletWrite.Invalid)
        val (none, write) = wallet.create("Bad", null, custom.copy(currency = "dollars"), 10)
        assertNull(none)
        assertTrue(write is WalletWrite.Invalid)
        assertEquals(card, wallet.card(id))
        assertEquals(1, wallet.observeCards().first().size)
    }

    @Test
    fun assumptionsAreBoundedRevisionedAndScopedToOneCard() = runTest {
        val id = create()
        val ref = OwnedCardRef.Manual(id)
        val assumptions = CardAssumptions(BigDecimal("0.015"), listOf(UserRule("dining", BigDecimal(4))),
            listOf(CapUsage("dining", BigDecimal("250.50"), LocalDate.of(2026, 12, 1))), 0, 0)
        assertEquals(WalletWrite.Saved(1), wallet.saveAssumptions(ref, assumptions, 0, 40))
        val stored = wallet.observeAssumptions(ref).first()
        assertEquals(BigDecimal("0.015"), stored.unitValue)
        assertEquals(BigDecimal("250.50"), stored.capUsage.single().spent)
        assertEquals(1, stored.revision)
        assertEquals(WalletWrite.Conflict(1), wallet.saveAssumptions(ref, assumptions.copy(unitValue = BigDecimal.ZERO), 0, 50))
        assertTrue(wallet.saveAssumptions(ref, assumptions.copy(unitValue = BigDecimal("-1")), 1, 50) is WalletWrite.Invalid)
        assertTrue(wallet.saveAssumptions(ref, assumptions.copy(unitValue = BigDecimal("0.0000001")), 1, 50) is WalletWrite.Invalid)
        assertEquals(BigDecimal("0.015"), wallet.observeAssumptions(ref).first().unitValue)
        assertEquals(CardAssumptions.NONE, wallet.observeAssumptions(OwnedCardRef.Manual(create("Other"))).first())
    }

    @Test
    fun removingAManualCardRemovesOnlyItsOwnAssumptions() = runTest {
        val gone = create("Gone")
        val kept = create("Kept")
        val sample = CardAssumptions(BigDecimal("0.01"), emptyList(), emptyList(), 0, 0)
        wallet.saveAssumptions(OwnedCardRef.Manual(gone), sample, 0, 1)
        wallet.saveAssumptions(OwnedCardRef.Manual(kept), sample, 0, 1)
        assertEquals(WalletWrite.Saved(1), wallet.remove(gone, 1))
        assertNull(wallet.card(gone))
        assertEquals(CardAssumptions.NONE, wallet.observeAssumptions(OwnedCardRef.Manual(gone)).first())
        assertEquals(BigDecimal("0.01"), wallet.observeAssumptions(OwnedCardRef.Manual(kept)).first().unitValue)
        assertEquals(WalletWrite.Missing, wallet.remove(gone, 1))
    }

    @Test
    fun issuerRemovalNeverReachesManualCardsOrConnectedAssumptions() = runTest {
        val accounts = RoomAccountRepository(db)
        val cards = RoomCardRepository(db)
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        db.cardDao().upsertCard(com.bendourthe.milestone.data.db.CardEntity("amex", "1001", "1001", "Gold Card", 0, null, null, 0, null, null))
        val manual = create("Manual gold")
        val connected = OwnedCardRef.Connected(CardKey("amex", "1001"))
        wallet.saveAssumptions(connected, CardAssumptions(BigDecimal("0.02"), emptyList(), emptyList(), 0, 0), 0, 1)

        cards.deleteProgramCards("amex")
        accounts.removeAccount("amex")

        assertEquals(listOf(manual), wallet.observeCards().first().map { it.id })
        assertEquals(BigDecimal("0.02"), wallet.observeAssumptions(connected).first().unitValue)
        assertEquals(emptyList<Any>(), cards.observeCards("amex").first())
    }

    @Test
    fun manualAndConnectedKeysCannotCollide() {
        val manual = RoomManualWalletRepository.key(OwnedCardRef.Manual(ManualCardId("00000000-0000-4000-8000-000000000001")))
        val connected = RoomManualWalletRepository.key(OwnedCardRef.Connected(CardKey("amex", "1001")))
        assertEquals("manual", manual.first)
        assertEquals("", manual.second)
        assertEquals("connected", connected.first)
    }
}
