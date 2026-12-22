package com.bendourthe.milestone.ui.purchase

import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.CardLibraryLoader
import com.bendourthe.milestone.data.catalog.CardLibraryStore
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.db.RoomManualWalletRepository
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.ui.theme.AuroraBackground
import com.bendourthe.milestone.ui.theme.MileStoneTheme
import java.math.BigDecimal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * Purchase recommendation timing (plan v0.8.0 T018): from an amount edit to the first frame drawn with that edit's
 * comparison, over 100 owned cards (80 manual, 20 connected) and 2,000 canonical synthetic offers. Three warmups, then
 * thirty measured samples; p95 must be at most 200 ms. Emulator-only; the app's own database is never used.
 */
class PurchaseLatencyScenario(private val activity: ComponentActivity) {
    private val context get() = activity.applicationContext
    private lateinit var db: MileStoneDatabase
    private lateinit var model: PurchaseViewModel
    private val store = ViewModelStore()
    private val drawnRevision = AtomicLong(-1)
    private val drawnAtNs = AtomicLong(0)
    @Volatile private var waiting: Pair<Long, CountDownLatch>? = null

    private val connected = (0 until CONNECTED).map { CardKey("amex", (1000 + it).toString()) }
    private val today = java.time.LocalDate.now().toEpochDay()

    private val offers = object : OffersRepository {
        override fun observeOffers(card: CardKey): Flow<OfferSnapshot> {
            val index = connected.indexOf(card)
            val rows = (0 until OFFERS_PER_CARD).map { row ->
                val merchant = if (row == 0) "Cafe Uno" else "Fixture Merchant ${index * OFFERS_PER_CARD + row}"
                MerchantOffer(card, "o$index-$row", merchant, "Spend \$${50 + row} or more, get \$${5 + row % 20} back",
                    terms = "Valid on a single purchase.", eligibility = OfferEligibility.ELIGIBLE,
                    enrollment = if (row % 3 == 0) OfferEnrollment.ADDED else OfferEnrollment.NOT_ADDED,
                    expiryEpochDay = today + 30, sourceFresh = true)
            }
            return flowOf(OfferSnapshot(card, OfferReadStatus.COMPLETE, rows, System.currentTimeMillis() - 60_000))
        }
    }

    fun setup(): Unit = runBlocking {
        check(Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")) { "emulator only" }
        db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        val accounts = RoomAccountRepository(db)
        val cards = RoomCardRepository(db)
        val wallet = RoomManualWalletRepository(db)
        val library = CardLibraryStore.bundled { context.assets.open(CardLibraryLoader.ASSET).bufferedReader().use { it.readText() } }.current
        check(library.revision >= 1) { "bundled library missing" }
        accounts.addAccount("amex", AccountStatus.CONNECTED, 1)
        cards.applyCardList("amex", CardList.from(connected.map { CardDraft("American Express Gold Card", it.cardId) }, true), 1)
        val products = library.products.filter { it.currency == "USD" && it.coverage == RuleCoverage.REVIEWED }
        check(products.size >= 10) { "too few reviewed products" }
        repeat(MANUAL) { index ->
            val (id, _) = wallet.create("Fixture card $index", products[index % products.size].id, null, 1)
            wallet.saveAssumptions(OwnedCardRef.Manual(requireNotNull(id)), CardAssumptions(BigDecimal("0.01"), emptyList(), emptyList(), 0, 0), 0, 1)
        }
        connected.forEach { key ->
            wallet.saveAssumptions(OwnedCardRef.Connected(key), CardAssumptions(BigDecimal("0.015"), emptyList(), emptyList(), 0, 0), 0, 1)
        }
        model = PurchaseViewModel({ library }, accounts, cards, wallet, offers)
        val shown = CountDownLatch(1)
        activity.runOnUiThread {
            activity.setContent {
                MileStoneTheme { AuroraBackground(Modifier.fillMaxSize()) {
                    val state by model.state.collectAsStateWithLifecycle()
                    PurchaseContent(state, {}, {}, {}, model::setMerchant, model::setAmount, model::setCategory, model::setCurrency,
                        model::setChannel, model::setIncluded, model::setUnitValue)
                    val revision = state.comparison?.revision ?: -1
                    SideEffect {
                        // The frame after this composition is the first one drawn with this revision's result.
                        Choreographer.getInstance().postFrameCallback {
                            if (drawnRevision.get() < revision) {
                                drawnAtNs.set(SystemClock.elapsedRealtimeNanos())
                                drawnRevision.set(revision)
                                waiting?.let { (target, latch) -> if (revision >= target) latch.countDown() }
                            }
                        }
                        if (state.cards.size == MANUAL + CONNECTED) shown.countDown()
                    }
                } }
            }
            model.setMerchant("Cafe Uno")
            model.setCategory("dining")
            model.setChannel(PurchaseChannel.IN_PERSON)
        }
        check(shown.await(60, TimeUnit.SECONDS)) { "owned cards did not load" }
    }

    /** One edit and the time until the frame showing its result; the edit is applied on the main thread like typing. */
    private fun sample(amount: String): Double {
        val latch = CountDownLatch(1)
        val start = AtomicLong(0)
        activity.runOnUiThread {
            // The target is taken before the edit: the worker can publish this edit's result before a later read on a
            // busy emulator, which then waited for a revision that never came (CI #61 and #65, "result frame not drawn").
            val target = maxOf((model.state.value.comparison?.revision ?: -1L) + 1, drawnRevision.get() + 1)
            waiting = target to latch
            start.set(SystemClock.elapsedRealtimeNanos())
            model.setAmount(amount)
        }
        check(latch.await(10, TimeUnit.SECONDS)) { "result frame not drawn" }
        return (drawnAtNs.get() - start.get()) / 1_000_000.0
    }

    fun run(): JSONObject {
        repeat(WARMUPS) { sample("${90 + it}") }
        val observations = (0 until SAMPLES).map { index -> sample("${100 + index}.${index % 10}0") }
        val ordered = observations.sorted()
        val p95 = ordered[ceil(ordered.size * 0.95).toInt() - 1]
        val comparison = requireNotNull(model.state.value.comparison)
        return JSONObject()
            .put("scenario_contract", "purchase-input-to-result-v1")
            .put("owned_instances", MANUAL + CONNECTED).put("manual_instances", MANUAL).put("connected_instances", CONNECTED)
            .put("offers", CONNECTED * OFFERS_PER_CARD).put("compared_cards", comparison.estimates.size)
            .put("samples", SAMPLES).put("warmups", WARMUPS).put("limit_ms", LIMIT_MS)
            .put("frame_clock", "Android Choreographer")
            .put("p95_ms", p95).put("minimum_ms", ordered.first()).put("maximum_ms", ordered.last())
            .put("observations", JSONArray(observations.map { JSONObject().put("elapsed_ms", it) }))
    }

    fun close() {
        store.clear()
        if (::db.isInitialized) db.close()
    }

    companion object {
        const val MANUAL = 80
        const val CONNECTED = 20
        const val OFFERS_PER_CARD = 100
        const val WARMUPS = 3
        const val SAMPLES = 30
        const val LIMIT_MS = 200
    }
}
