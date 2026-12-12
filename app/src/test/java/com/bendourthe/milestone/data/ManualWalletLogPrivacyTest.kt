package com.bendourthe.milestone.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.CardAssumptions
import com.bendourthe.milestone.domain.CustomProduct
import com.bendourthe.milestone.domain.OwnedCardRef
import com.bendourthe.milestone.domain.RewardUnit
import com.bendourthe.milestone.domain.UserRule
import java.math.BigDecimal
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLog

/** Wallet logs name outcomes only: no label, product, institution, rate or value ever reaches the log (plan 3.2). */
@RunWith(AndroidJUnit4::class)
class ManualWalletLogPrivacyTest {
    private lateinit var db: MileStoneDatabase

    @Before
    fun setUp() {
        ShadowLog.clear()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun walletOperationsNeverLogPrivateValues(): Unit = runBlocking {
        val wallet = RoomManualWalletRepository(db)
        val secrets = listOf("Zephyrine Private Card", "Quillon Mutual", "Quillon Everyday", "0.0173", "4.25", "Quillon Points")
        val custom = CustomProduct(secrets[1], "AU", secrets[2], secrets[5], RewardUnit.POINTS, "AUD", listOf(UserRule("base", BigDecimal(secrets[4]))))
        val (id, _) = wallet.create(secrets[0], null, custom, 1)
        val card = wallet.card(id!!)!!
        wallet.saveAssumptions(OwnedCardRef.Manual(id), CardAssumptions(BigDecimal(secrets[3]), emptyList(), emptyList(), 0, 0), 0, 2)
        wallet.update(card.copy(label = "${secrets[0]} renamed"), 1, 3)
        wallet.update(card.copy(label = "x".repeat(300)), 1, 4)
        wallet.remove(id, 2)

        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable ?: ""}" }
        assertTrue("the repository logs its outcomes", logged.contains("ManualWallet"))
        secrets.forEach { assertTrue("log must not contain $it", !logged.contains(it)) }
        assertTrue(!logged.contains(id.value))
    }
}
