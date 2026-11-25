package com.bendourthe.milestone.sync.webview

import android.content.Context
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.session.SessionRecord
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.offers.OfferReadContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
class ChaseOffersSourceTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferenceName = "fixture-offer-run-" + UUID.randomUUID()
    private val keys = BindingHasher(ByteArray(32) { 9 })
    private val connection = Connection("chase", "chase", CardSegment.PERSONAL, 0, 1)
    private val controls = listOf("fixture-account-alpha", "fixture-account-beta")
    private val cards = controls.mapIndexed { index, _ -> CardKey("chase", "c_" + (index + 1).toString().padStart(16, '0')) }
    private val sources = controls.map { OfferSourceKey("chase", OfferSourceKind.CHASE_ACCOUNT, keys.hash("chase:offers-account", it)) }
    private val observations = mutableMapOf<OfferSourceKey, PendingOfferCard>()
    private val reads = mutableListOf<OfferRead>()
    private val requests = CopyOnWriteArrayList<String>()
    private var linked = true
    private var signedIn = true
    private var offerCount = 301
    private var virtual = false
    private var timestamp = 1000L
    private val links = object : OfferCardLinkRepository {
        override fun observePending(programId: String) = flowOf(emptyList<PendingOfferCard>())
        override fun observeCandidates(source: OfferSourceKey) = flowOf(cards)
        override suspend fun sources(connectionId: String) = observations.values.toList()
        override suspend fun recordSource(source: PendingOfferCard): OfferSourceWrite {
            observations[source.key] = source; return OfferSourceWrite.APPLIED
        }
        override suspend fun confirmByUser(source: OfferSourceKey, generation: Long, card: CardKey) = error("No confirmation during discovery")
        override suspend fun resolve(source: OfferSourceKey): OfferCardLink? = if (!linked) null else
            sources.indexOf(source).takeIf { it >= 0 }?.let { OfferCardLink(source, cards[it], OfferLinkMethod.OWNER) }
    }
    private val store = object : OfferStore {
        override fun observeOffers(card: CardKey) = flowOf(OfferSnapshot(card))
        override suspend fun applyRead(read: OfferRead): OfferWrite {
            assertEquals(observations[read.source]?.generation, read.generation)
            assertEquals(links.resolve(read.source)?.card, read.card)
            reads += read; return OfferWrite.APPLIED
        }
    }
    private val sessions = object : SessionStore {
        override suspend fun get(programId: String) = if (signedIn) SessionRecord(1, 1) else null
        override suspend fun all() = emptyMap<String, SessionRecord>()
        override suspend fun markConnected(programId: String, nowEpochMs: Long) = error("No sign-in during discovery")
        override suspend fun markVerified(programId: String, nowEpochMs: Long) = error("No session mutation during discovery")
        override suspend fun clear(programId: String) = error("No session deletion")
        override suspend fun clearAll() = error("No session deletion")
    }
    private val host = object : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
            lateinit var view: WebView
            activity.scenario.onActivity { owner -> view = WebView(owner); owner.setContentView(view) }
            try { block(view) } finally { view.destroy() }
        }
    }
    private fun html(): String = """<html><body>
        <button id="account" data-testid="account-selector-trigger">Fixture</button>
        <div class="offerTileGridSectionContainer"><div class="carouselExploreMoreGridContainer" id="grid"></div></div>
        ${if (virtual) "<div class='carouselExploreMoreVirtualGridContainer'></div>" else ""}
        <script>
        const key='__reactFiber'+'${'$'}'+'fixture';
        const controls=['fixture-account-alpha','fixture-account-beta'];
        const selected=new URLSearchParams(location.hash.split('?')[1]||'').get('accountId')||controls[0];
        const accounts=controls.map(id=>({digitalAccountIdentifier:id,accountNickname:'Fixture card',maskedAccountNumber:'1234'}));
        for(const a of accounts)Object.defineProperty(a,'accountBalance',{get(){throw Error('Private getter');}});
        document.getElementById('account')[key]={dependencies:{firstContext:{memoizedValue:{digitalProfileAccounts:accounts}}}};
        for(let i=0;i<$offerCount;i++){
          const tile=document.createElement('div');tile.setAttribute('data-testid','commerce-tile');tile.id='fixture-offer-'+i;
          tile.setAttribute('aria-label',(i+1)+' of $offerCount Fixture');
          tile.onclick=()=>{throw Error('Unexpected enrollment');};
          tile[key]={memoizedProps:{accountId:selected,moipMerchantOffer:{offerIdentifier:tile.id,offerStatus:'ACTIVATED',
            merchantDetails:{merchantName:'Fixture merchant'},offerDisplayDetails:{offerHeaderText:'Fixture offer '+i}}}};
          document.getElementById('grid').appendChild(tile);
        }
        </script></body></html>"""
    private suspend fun runSource() {
        val source = ChaseOffersSource(WebViewProfileBackend(), sessions, { listOf(connection) }, links, store,
            OfferReadContinuation(context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)), { keys }, { ++timestamp },
            interceptor = { request ->
                val url = request.url.toString()
                if (request.isForMainFrame && request.url.host == "secure.chase.com") {
                    requests += url
                    WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(html().toByteArray()))
                } else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            })
        val program = requireNotNull(StaticCatalogRepository().program("chase"))
        source.read(program, host, 60_000)
    }
    @After fun close() { context.deleteSharedPreferences(preferenceName) }

    @Test fun realWebViewReadsMoreThanOneBatchOnEveryLinkedCardWithoutEnrollment() = runBlocking {
        runSource()
        assertEquals(2, observations.size)
        assertEquals(cards.toSet(), reads.map { it.card }.toSet())
        assertEquals(2, reads.size)
        assertTrue("Each target loads a separate document", requests.size >= 3)
        assertTrue(reads.all { it.status == OfferReadStatus.COMPLETE && it.offers.size == 301 })
        assertTrue(reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.UNKNOWN && it.eligibility == OfferEligibility.UNKNOWN })
        assertTrue(requests.all { it.startsWith("https://secure.chase.com/web/auth/dashboard") })
    }
    @Test fun unknownAliasesRemainPendingWithoutAnyStoredOfferOrConfirmation() = runBlocking {
        linked = false; offerCount = 2
        runSource()
        assertEquals(2, observations.size)
        assertTrue(reads.isEmpty())
    }
    @Test fun unsupportedLayoutStaysPartialAndPriorKnownCardsLoseFreshness() = runBlocking {
        offerCount = 3; runSource(); reads.clear(); virtual = true
        runSource()
        assertEquals(2, reads.count { it.status == OfferReadStatus.FAILED })
        assertEquals(2, reads.count { it.status == OfferReadStatus.PARTIAL && it.offers.size == 3 })
        assertTrue(reads.filter { it.status == OfferReadStatus.FAILED }.all { it.offers.isEmpty() })
    }
    @Test fun disconnectedSignInNeverOpensAnIssuerPage() = runBlocking {
        signedIn = false; runSource()
        assertTrue(requests.isEmpty()); assertTrue(reads.isEmpty()); assertTrue(observations.isEmpty())
    }
}
