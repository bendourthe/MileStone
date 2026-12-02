package com.bendourthe.milestone.ui.search

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import com.bendourthe.milestone.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class OfferSearchProjectionTest {
    private val program = StaticCatalogRepository().program("chase")!!
    private val first = Card("chase", "1008", "Fixture first", 0, null, null, cardId = "c_0000000000000001")
    private val second = Card("chase", "1008", "Fixture second", 1, null, null, cardId = "c_0000000000000002")
    private fun offer(card: Card = first, version: String? = null) = MerchantOffer(card.key, "private-source-key", "Caf\u00e9", "Literal <script> offer", sourceVersion = version, enrollment = OfferEnrollment.ADDED)
    private fun input(offers: Map<CardKey, SearchOfferSource> = mapOf(
        first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer()), 10),
        second.key to SearchOfferSource(OfferReadStatus.PARTIAL, listOf(offer(second)), 10),
    )) = SearchInput(listOf(SearchProgramSource(program, 1, AccountStatus.CONNECTED)), mapOf(first to emptyList(), second to emptyList()), emptyMap(), offers)
    private fun factory() = SearchSnapshotFactory({ 0 }, ZoneId.of("UTC"), Locale.US)

    @Test fun repeatedMerchantAndCampaignProduceIndependentExactCardTargets() {
        val snapshot = factory().build(input())
        val results = GlobalSearch.match("cafe", snapshot.prepared)
        assertEquals(2, results.count(SearchTab.OFFERS))
        assertEquals(0, results.count(SearchTab.BENEFITS))
        assertEquals(0, results.count(SearchTab.REWARDS))
        assertEquals(SearchTab.OFFERS, results.initialTab)
        val targets = results.groups(SearchTab.OFFERS).flatMap { it.hits }.map { it.entry.target as SearchTarget.OfferTarget }
        assertEquals(setOf(first.key, second.key), targets.map { it.card }.toSet())
        assertEquals(1, targets.map { it.offerId }.toSet().size)
    }

    @Test fun accentedAndLiteralTextMatchWhilePrivateKeysAndCardEndingsDoNot() {
        val snapshot = factory().build(input())
        assertEquals(2, GlobalSearch.match("CAF\u00c9", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(2, GlobalSearch.match("script", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(0, GlobalSearch.match("private-source-key", snapshot.prepared).count)
        assertEquals(0, GlobalSearch.match("1008", snapshot.prepared).count)
        assertEquals(2, GlobalSearch.match("unclassified", snapshot.prepared).count(SearchTab.OFFERS))
    }

    @Test fun partialConfirmedRowsKeepFreshnessWithoutInventingEligibility() {
        val snapshot = factory().build(input())
        val entries = snapshot.entries.filter { it.kind == SearchKind.OFFER }
        assertTrue(entries.all { it.enrollment == "Needs attention" })
        assertEquals("Offers list incomplete", entries.single { (it.target as SearchTarget.OfferTarget).card == second.key }.freshnessNote)
        assertEquals(2, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.OFFERS))
        assertEquals(1, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.REWARDS))
        assertEquals(2, GlobalSearch.match("chase", snapshot.prepared).count(SearchTab.BENEFITS))
    }

    @Test fun versionChangeAndCardRemovalRejectTheOldExactDestination() {
        val factory = factory()
        val original = input(mapOf(first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer(version = "v1")), 10)))
        val snapshot = factory.build(original)
        val target = snapshot.entries.single { it.kind == SearchKind.OFFER }.target
        assertTrue(factory.contains(original, target))
        val changed = input(mapOf(first.key to SearchOfferSource(OfferReadStatus.COMPLETE, listOf(offer(version = "v2")), 20)))
        assertFalse(factory.contains(changed, target))
        assertNotSame(snapshot.revision, factory.build(changed).revision)
        assertFalse(factory.contains(original.copy(cards = emptyMap()), target))
        assertEquals(0, factory.build(original.copy(cards = emptyMap())).entries.count { it.kind == SearchKind.OFFER })
    }
    @Test fun realSearchReusesCollectedOfferBatchAndValidatesWithOneFreshBatch(): Unit = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MileStoneDatabase::class.java)
            .allowMainThreadQueries().build()
        val models = ViewModelStore()
        var collector: Job? = null
        var modelJob: Job? = null
        try {
            val accounts = RoomAccountRepository(db)
            accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
            val selected = (1..24).map { CardKey("chase", "c_" + it.toString(16).padStart(16, '0')) }
            for (key in selected) {
                db.cardDao().upsertCard(CardEntity(key.programId, key.cardId, "1008", "Search fixture", 0, 1, null))
                db.offersDao().upsertSnapshot(OfferSnapshotEntity(key.programId, key.cardId, null, 1, 10, OfferReadStatus.FAILED.name))
            }
            val key = selected.first()
            val row = MerchantOfferEntity(key.programId, key.cardId, "offer", "Merchant", "Original batch content",
                null, OfferEligibility.UNKNOWN.name, OfferEnrollment.ADDED.name, null, null, null, null, null, null,
                OfferPresence.LISTED.name, false, 10, null)
            db.offersDao().upsertOffers(listOf(row))
            val room = RoomOffersRepository(db)
            val batchCalls = AtomicInteger()
            val singleCalls = AtomicInteger()
            val repository = object : OffersRepository {
                override fun observeOffers(card: CardKey): Flow<OfferSnapshot> {
                    singleCalls.incrementAndGet()
                    return room.observeOffers(card)
                }
                override fun observeOffers(cards: Set<CardKey>): Flow<Map<CardKey, OfferSnapshot>> {
                    assertEquals(selected.toSet(), cards)
                    batchCalls.incrementAndGet()
                    return room.observeOffers(cards)
                }
            }
            val model = SearchViewModel(accounts, RoomCardRepository(db), StaticCatalogRepository(),
                clock = { 100 }, zone = ZoneId.of("UTC"), locale = Locale.US, worker = Dispatchers.Unconfined, offers = repository)
            modelJob = model.viewModelScope.coroutineContext[Job]
            models.put("search", model)
            collector = launch(Dispatchers.Unconfined) { model.state.collect() }
            model.setQuery("batch content")
            suspend fun result(title: String) = withTimeout(10_000) {
                model.state.filterIsInstance<SearchUiState.Results>().first { state ->
                    state.results.groups(SearchTab.OFFERS).flatMap { it.hits }.any { it.entry.title.contains(title) }
                }
            }
            val initial = result("Original")
            assertEquals(1, initial.results.count(SearchTab.OFFERS))
            assertEquals(1, batchCalls.get())
            assertEquals(0, singleCalls.get())
            db.offersDao().upsertOffers(listOf(row.copy(title = "Changed batch content")))
            val updated = result("Changed")
            assertEquals(1, updated.results.count(SearchTab.OFFERS))
            assertEquals("Offer updates must reuse the collected batch", 1, batchCalls.get())
            val target = updated.results.groups(SearchTab.OFFERS).single().hits.single().entry.target
            assertEquals(SearchValidation.CURRENT, model.validate(target))
            assertEquals("Validation reads one fresh batch", 2, batchCalls.get())
            assertEquals(0, singleCalls.get())
        } finally {
            collector?.cancelAndJoin()
            models.clear()
            modelJob?.join()
            db.close()
            Dispatchers.resetMain()
        }
    }

}
