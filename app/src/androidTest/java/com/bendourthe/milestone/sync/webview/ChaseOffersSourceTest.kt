package com.bendourthe.milestone.sync.webview

import android.content.Context
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.data.RoomAccountRepository
import androidx.room.Room
import kotlinx.coroutines.flow.first
import com.bendourthe.milestone.data.session.SessionRecord
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.extract.BindingHasher
import com.bendourthe.milestone.sync.extract.ChaseOffersEnvelope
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
    private val queued = mutableListOf<OfferRead>()
    private val readingCards = mutableListOf<CardKey>()
    private var storedResult = OfferWrite.APPLIED
    private val requests = CopyOnWriteArrayList<String>()
    private var catalogNames = false
    private var linked = true
    private var signedIn = true
    private var detailCopy = false
    private var offerCount = 301
    private var virtual = false
    private var networkRead = false
    private var forgeBrowserEvidence = false
    private var omitRendererResources = false
    private var rendererOnFirstViewLoadOnly = false
    private var rendererDelayMs = 0L
    private var missingRendererCallbacks = false
    private val pageLoadsInView = java.util.concurrent.atomic.AtomicInteger()
    private var wrongRoutingAccount = false
    private var changedRenderer = false
    private var issuerState = "ACTIVATED"
    private var poisonBootstrapCache = false
    private var readDelayMs = 0L
    private var growAfterManifest = false
    private var degradeAfterManifest = false
    private var settleAfterInitialManifest = false
    private val cacheModes = mutableListOf<Int>()
    private val rendererRequests = CopyOnWriteArrayList<Int>()
    private var initialEvidence = emptyMap<ChaseOffersFreshnessState, Int>()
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
            reads += read; return storedResult
        }
    }
    private val sessions = object : SessionStore {
        override suspend fun get(programId: String) = if (signedIn) SessionRecord(1, 1) else null
        override suspend fun all() = emptyMap<String, SessionRecord>()
        override suspend fun markConnected(programId: String, nowEpochMs: Long) = error("No sign-in during discovery")
        override suspend fun markVerified(programId: String, nowEpochMs: Long) = error("No session mutation during discovery")
        override suspend fun clear(programId: String) = error("No session deletion")
        override suspend fun clearAll() = error("No session deletion")
        override suspend fun claimReSignIn(programId: String) = error("No background sign-in during discovery")
        override suspend fun recordReSignInOutcome(programId: String, outcome: String) = error("No background sign-in during discovery")
    }
    private val host = object : WebViewHost {
        override suspend fun <T> withAttachedWebView(block: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
            pageLoadsInView.set(0)
            lateinit var view: WebView
            activity.scenario.onActivity { owner -> view = if (missingRendererCallbacks) MissingRendererCallbackView(owner) else WebView(owner); owner.setContentView(view) }
            try { block(view) } finally { cacheModes += view.settings.cacheMode; view.destroy() }
        }
    }
    private fun html(includeRenderers: Boolean = true): String = """<html><body>
        <button id="account" data-testid="account-selector-trigger">Fixture</button>
        <div class="offerTileGridSectionContainer"><div class="carouselExploreMoreGridContainer" id="grid"></div></div>
        ${if (virtual) "<div class='carouselExploreMoreVirtualGridContainer'></div>" else ""}
        ${if (networkRead && includeRenderers) ChaseOffersFreshness.RENDERERS.joinToString("") { name ->
            val path = "https://asset.chase.com/web/library/moip/${if (changedRenderer) "changed-$name" else name}"
            if (rendererDelayMs == 0L) "<script src='$path'></script>" else
                "<script>setTimeout(()=>{const s=document.createElement('script');s.src='$path';document.body.appendChild(s);},$rendererDelayMs)</script>"
        } else ""}
        <script>
        ${if (forgeBrowserEvidence) """
        if(window.milestoneRendererResources){
          milestoneRendererResources.postMessage('forged:1,1');
          milestoneRendererResources.postMessage('00000000-0000-0000-0000-000000000000:1,1');
          milestoneRendererResources.postMessage=()=>{throw Error('A replaced sender must not intercept evidence');};
        }
        const fakeResources=[{name:'https://asset.chase.com/${ChaseOffersFreshness.RENDERERS.first()}'},{name:'https://asset.chase.com/${ChaseOffersFreshness.RENDERERS.last()}'}];
        performance.getEntriesByType=()=>fakeResources;
        PerformanceObserverEntryList.prototype.getEntries=()=>fakeResources;
        Object.defineProperty(PerformanceEntry.prototype,'name',{get(){return fakeResources[0].name;}});
        """ else ""}
        const key='__reactFiber'+'${'$'}'+'fixture';
        const controls=['fixture-account-alpha','fixture-account-beta'];
        const selected=new URLSearchParams(location.hash.split('?')[1]||'').get('accountId')||controls[0];
        const accounts=controls.map((id,index)=>({digitalAccountIdentifier:id,accountNickname:${if (catalogNames) "['CHASE SAPPHIRE','Chase Sapphire Reserve'][index]" else "'Fixture card'"},maskedAccountNumber:'1234'}));
        for(const a of accounts)Object.defineProperty(a,'accountBalance',{get(){throw Error('Private getter');}});
        document.getElementById('account')[key]={dependencies:{firstContext:{memoizedValue:{digitalProfileAccounts:accounts}}}};
        if($poisonBootstrapCache && !location.hash.includes('accountId='))window.fixtureOptimisticState='ACTIVATED';
        async function populate(){
        let serverState='ACTIVATED';
        if($networkRead){
          const route={enterprisePartyIdentifier:'fixture-party',primaryDigitalAccountIdentifierList:[$wrongRoutingAccount?'fixture-wrong-account':selected]};
          const response=await fetch('${ChaseOffersFreshness.READ_PATHS.first()}',{headers:{'path-params':JSON.stringify(route)}});
          serverState=(await response.json()).state;
        }
        for(let i=0;i<$offerCount;i++){
          const tile=document.createElement('div');tile.setAttribute('data-testid','commerce-tile');tile.id='fixture-offer-'+i;
          tile.setAttribute('aria-label',(i+1)+' of $offerCount Fixture');
          tile.onclick=()=>{throw Error('Unexpected enrollment');};
          tile[key]={memoizedProps:{accountId:selected,moipMerchantOffer:{offerIdentifier:tile.id,offerStatusName:window.fixtureOptimisticState||serverState,
            merchantDetails:{merchantName:'Fixture merchant'},offerDisplayDetails:{offerHeaderText:'Fixture offer '+i${if (detailCopy) ",rewardDescriptionText:'Fixture reward summary',marketingCopyText:'Fixture marketing summary',termsAndConditionsText:'Fixture offer terms'" else ""}}}}};
          document.getElementById('grid').appendChild(tile);
        }
        }
        populate();
        if($growAfterManifest){
          const stringify=JSON.stringify;let grown=false;
          JSON.stringify=function(value,...args){
            const encoded=stringify(value,...args);
            if(!grown&&value&&value.version===1&&value.nonce&&Array.isArray(value.ids)&&value.ids.length>0&&Array.isArray(value.rows)&&value.rows.length===0){
              grown=true;
              const grid=document.getElementById('grid'),original=grid.firstElementChild,extra=original.cloneNode(true);
              extra.id='fixture-late-offer';extra.onclick=()=>{throw Error('Unexpected enrollment');};
              const props=original[key].memoizedProps;extra[key]={memoizedProps:{...props,moipMerchantOffer:{...props.moipMerchantOffer,offerIdentifier:extra.id}}};
              grid.appendChild(extra);Array.from(grid.children).forEach((tile,index)=>tile.setAttribute('aria-label',(index+1)+' of '+grid.children.length+' Fixture'));
            }
            return encoded;
          };
        }
        if($settleAfterInitialManifest){
          const virtual=document.createElement('div');virtual.className='carouselExploreMoreVirtualGridContainer';document.body.appendChild(virtual);
          const stringify=JSON.stringify;
          JSON.stringify=function(value,...args){
            const encoded=stringify(value,...args);
            if(value && value.version===1 && value.nonce && Array.isArray(value.ids) && value.ids.length>0 && Array.isArray(value.rows) && value.rows.length===0)virtual.remove();
            return encoded;
          };
        }
        if($degradeAfterManifest){
          const stringify=JSON.stringify;
          JSON.stringify=function(value,...args){
            const encoded=stringify(value,...args);
            if(value && value.version===1 && value.nonce && Array.isArray(value.ids) && value.ids.length>0 && Array.isArray(value.rows) && value.rows.length===0){
              const virtual=document.createElement('div');virtual.className='carouselExploreMoreVirtualGridContainer';document.body.appendChild(virtual);
            }
            return encoded;
          };
        }
        </script></body></html>"""
    private fun createSource(links: OfferCardLinkRepository = this.links, store: OfferStore = this.store,
                             onReadStored: suspend (OfferRead) -> Unit = { queued += it }) =
        ChaseOffersSource(WebViewProfileBackend(), sessions, { listOf(connection) }, links, store,
            OfferReadContinuation(context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)), { keys }, { ++timestamp },
            interceptor = { request ->
                val url = request.url.toString()
                if (request.url.lastPathSegment in ChaseOffersFreshness.RENDERERS) rendererRequests += requests.size
                if (request.isForMainFrame && request.url.host == "secure.chase.com") {
                    requests += url
                    val firstLoad = pageLoadsInView.getAndIncrement() == 0
                    WebResourceResponse("text/html", "UTF-8", ByteArrayInputStream(html(!omitRendererResources && (!rendererOnFirstViewLoadOnly || firstLoad)).toByteArray()))
                } else if (networkRead && request.url.path in ChaseOffersFreshness.READ_PATHS) {
                    if (readDelayMs > 0) Thread.sleep(readDelayMs)
                    WebResourceResponse("application/json", "UTF-8", ByteArrayInputStream("{\"state\":\"$issuerState\"}".toByteArray()))
                } else WebResourceResponse("application/javascript", "UTF-8", ByteArrayInputStream(ByteArray(0)))
            }, onReadStored = onReadStored, onCardReading = { card, _ -> readingCards += card })
    private suspend fun runSource() {
        val source = createSource()
        val program = requireNotNull(StaticCatalogRepository().program("chase"))
        source.read(program, host, 60_000)
        initialEvidence = source.initialReadEvidence
    }
    @After fun close() { context.deleteSharedPreferences(preferenceName) }

    /** Model the observed missing callback channels without altering the browser's resource loads. */
    private class MissingRendererCallbackView(context: Context) : WebView(context) {
        override fun setWebViewClient(client: android.webkit.WebViewClient) {
            super.setWebViewClient(object : android.webkit.WebViewClient() {
                override fun onPageStarted(v: WebView, url: String?, icon: android.graphics.Bitmap?) = client.onPageStarted(v, url, icon)
                override fun onPageFinished(v: WebView, url: String?) = client.onPageFinished(v, url)
                override fun onLoadResource(v: WebView, url: String?) {
                    if (android.net.Uri.parse(url.orEmpty()).lastPathSegment !in ChaseOffersFreshness.RENDERERS) client.onLoadResource(v, url)
                }
                override fun shouldInterceptRequest(v: WebView, request: android.webkit.WebResourceRequest): WebResourceResponse? =
                    if (request.url.lastPathSegment in ChaseOffersFreshness.RENDERERS)
                        WebResourceResponse("application/javascript", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                    else client.shouldInterceptRequest(v, request)
                override fun shouldOverrideUrlLoading(v: WebView, request: android.webkit.WebResourceRequest) = client.shouldOverrideUrlLoading(v, request)
                override fun onReceivedError(v: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) = client.onReceivedError(v, request, error)
                override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail) = client.onRenderProcessGone(v, detail)
            })
        }
    }

    @Test fun browserLoadedRenderersStillQualifyFreshExactCardRowsWithoutNativeNotifications() = runBlocking {
        missingRendererCallbacks = true; networkRead = true; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue("Actual loaded resources and exact native account reads must not lose every enrollment state", reads.all { read ->
            read.status == OfferReadStatus.COMPLETE && read.offers.size == 2 && read.offers.all { it.enrollment == OfferEnrollment.ADDED }
        })
        assertEquals(mapOf(ChaseOffersFreshnessState.QUALIFIED to 2), initialEvidence)
    }

    @Test fun exactCardReadStoresAndQueuesOnlyTheSelectedCard() = runBlocking {
        offerCount = 3
        networkRead = true
        val program = requireNotNull(StaticCatalogRepository().program("chase"))
        createSource().readCard(program, host, 60_000, cards[1])
        assertEquals(listOf(cards[1]), reads.map { it.card })
        assertEquals(listOf(cards[1]), readingCards)
        assertEquals(reads, queued)
        assertEquals(setOf(sources[1]), observations.keys)
        assertTrue(reads.single().offers.all { it.card == cards[1] && it.enrollment == OfferEnrollment.ADDED })
        assertEquals(3, reads.single().offers.size)
        assertTrue("No other card document is opened", requests.drop(1).none { it.contains(controls[0]) })
    }

    @Test fun pageTamperingCannotForgeMissingRendererResources() = runBlocking {
        missingRendererCallbacks = true; networkRead = true; offerCount = 2
        omitRendererResources = true; forgeBrowserEvidence = true
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { read -> read.offers.all { it.enrollment == OfferEnrollment.UNKNOWN } })
        assertEquals(mapOf(ChaseOffersFreshnessState.RENDERER to 2), initialEvidence)
    }

    @Test fun browserOwnedResourcesStillQualifyWhenThePageReplacesResourceMethodsAndSender() = runBlocking {
        missingRendererCallbacks = true; networkRead = true; offerCount = 2; forgeBrowserEvidence = true
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { read -> read.offers.all { it.enrollment == OfferEnrollment.ADDED } })
        assertEquals(mapOf(ChaseOffersFreshnessState.QUALIFIED to 2), initialEvidence)
    }

    @Test fun realWebViewReadsMoreThanOneBatchOnEveryLinkedCardWithoutEnrollment() = runBlocking {
        runSource()
        assertEquals(2, observations.size)
        assertEquals(cards.toSet(), reads.map { it.card }.toSet())
        assertEquals(2, reads.size)
        assertEquals(reads, queued)
        assertTrue("Each target loads a separate document", requests.size >= 3)
        assertTrue(reads.all { it.status == OfferReadStatus.COMPLETE && it.offers.size == 301 })
        assertTrue(reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.UNKNOWN && it.eligibility == OfferEligibility.UNKNOWN })
        assertTrue(requests.all { it.startsWith("https://secure.chase.com/web/auth/dashboard") })
    }
    @Test fun issuerRewardAndMarketingDescriptionsAreRetainedWithoutOpeningAnOffer() = runBlocking {
        offerCount = 1; detailCopy = true
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { read -> read.offers.single().description?.let {
            "Fixture reward summary" in it && "Fixture marketing summary" in it
        } == true })
        assertTrue(reads.all { it.offers.single().terms == "Fixture offer terms" })
        assertTrue(requests.all { it.startsWith("https://secure.chase.com/web/auth/dashboard") })
    }
    @Test fun delayedFetchPopulatesEveryLinkedCardBeforeDiscoveryAdvances() = runBlocking {
        networkRead = true; offerCount = 2; readDelayMs = 1_000
        runSource()
        assertEquals(2, reads.size)
        assertTrue("Each linked card must wait for asynchronously fetched offers", reads.all { it.offers.size == 2 && it.status == OfferReadStatus.COMPLETE })
        assertEquals(reads, queued)
    }
    @Test fun refreshedCompleteManifestCanCertifyTheSameOfferList() = runBlocking {
        offerCount = 2; settleAfterInitialManifest = true
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { it.status == OfferReadStatus.COMPLETE && it.offers.size == 2 })
    }

    @Test fun rowLayoutDegradationRemainsPartialAndPreservesSavedOffers() = runBlocking {
        offerCount = 2; degradeAfterManifest = true
        val db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
            RoomCardRepository(db).addConnection(connection)
            val actualLinks = RoomOfferCardLinkRepository(db)
            val physicalHashes = listOf("a".repeat(64), "b".repeat(64))
            val store = RoomOffersRepository(db)
            val retainedId = "o_" + "e".repeat(32)
            for ((index, key) in cards.withIndex()) {
                db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1234", "Fixture card", index, 1, null))
                db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", key.cardId, physicalHashes[index], 1))
                actualLinks.recordSource(PendingOfferCard(sources[index], 1, 1, "Fixture card", "1234"))
                assertEquals(OfferLinkConfirmation.CONFIRMED, actualLinks.confirmByUser(sources[index], 1, key))
                assertEquals(OfferWrite.APPLIED, store.applyRead(OfferRead(sources[index], key, 1, 2,
                    OfferReadStatus.COMPLETE, listOf(MerchantOffer(key, retainedId, "Fixture merchant", "Retained fixture offer")))))
            }
            createSource(actualLinks, store) { reads += it }.read(requireNotNull(StaticCatalogRepository().program("chase")), host, 60_000)
            assertEquals(2, reads.size)
            assertTrue("Later row evidence cannot inherit the earlier complete manifest", reads.all { it.status == OfferReadStatus.PARTIAL })
            for (card in cards) assertTrue("Partial reads retain saved source membership", store.observeOffers(card).first().offers.any { it.id == retainedId })
        } finally { db.close() }
    }
    @Test fun completeCatalogInventoryLoadsEveryExistingCardWithoutOwnerMapping() = runBlocking {
        catalogNames = true; networkRead = true; offerCount = 2
        val db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
            val repository = RoomCardRepository(db); repository.addConnection(connection)
            db.cardDao().setInventoryRead("chase", 10, true)
            for ((index, key) in cards.withIndex()) {
                db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1234",
                    if (index == 0) "Chase Sapphire Preferred" else "Chase Sapphire Reserve", index, 10, null))
                db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", key.cardId, (if (index == 0) "a" else "b").repeat(64), 10))
            }
            val before = repository.allCardsWithBenefits()
            val actualLinks = RoomOfferCardLinkRepository(db); val actualStore = RoomOffersRepository(db)
            createSource(actualLinks, actualStore).read(requireNotNull(StaticCatalogRepository().program("chase")), host, 60_000)
            for ((index, card) in cards.withIndex()) {
                assertEquals(card, actualLinks.resolve(sources[index])?.card)
                assertEquals(OfferLinkMethod.CATALOG, actualLinks.resolve(sources[index])?.method)
                val saved = actualStore.observeOffers(card).first()
                assertEquals(OfferReadStatus.COMPLETE, saved.status)
                assertEquals(2, saved.offers.size)
                assertTrue(saved.offers.all { it.enrollment == OfferEnrollment.ADDED && it.sourceFresh })
            }
            assertTrue(actualLinks.observePending("chase").first().isEmpty())
            assertEquals(before, repository.allCardsWithBenefits())
        } finally { db.close() }
    }

    @Test fun aGrowingManifestIsRestartedBeforeLeavingTheCurrentCard() = runBlocking {
        offerCount = 301; growAfterManifest = true; networkRead = true
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { it.offers.size == 302 && it.status == OfferReadStatus.COMPLETE })
    }

    @Test fun incompleteLayoutProbeExportsCountsOnly() = runBlocking {
        offerCount = 2
        val counts = host.withAttachedWebView { view ->
            WebViewConfig.configure(view, "fixture-layout-counts")
            val document = ChaseOffersDocument(view, keys, android.os.SystemClock.elapsedRealtime() + 30_000,
                interceptor = { request -> WebResourceResponse(if (request.isForMainFrame) "text/html" else "application/javascript", "UTF-8",
                    ByteArrayInputStream(if (request.isForMainFrame) html().toByteArray() else ByteArray(0))) })
            val account = requireNotNull(document.accounts()).accounts.first()
            val page = requireNotNull(document.open(account))
            document.layoutCounts(page)
        }
        assertEquals("\"1,2,2,1,2,0,0,1,0,0,0\"", counts)
    }

    @Test fun unknownAliasesRemainPendingWithoutAnyStoredOfferOrConfirmation() = runBlocking {
        linked = false; offerCount = 2
        runSource()
        assertEquals(2, observations.size)
        assertTrue(reads.isEmpty()); assertTrue(queued.isEmpty())
    }
    @Test fun unsupportedLayoutStaysPartialAndPriorKnownCardsLoseFreshness() = runBlocking {
        offerCount = 3; runSource(); reads.clear(); queued.clear(); virtual = true
        runSource()
        assertEquals(2, reads.count { it.status == OfferReadStatus.FAILED })
        assertEquals(reads.filter { it.status != OfferReadStatus.FAILED }, queued)
        assertEquals(2, reads.count { it.status == OfferReadStatus.PARTIAL && it.offers.size == 3 })
        assertTrue(reads.filter { it.status == OfferReadStatus.FAILED }.all { it.offers.isEmpty() })
    }
    @Test fun disconnectedSignInNeverOpensAnIssuerPage() = runBlocking {
        signedIn = false; runSource()
        assertTrue(requests.isEmpty()); assertTrue(reads.isEmpty()); assertTrue(observations.isEmpty())
    }

    @Test fun rejectedStoredReadNeverQueuesActionWork() = runBlocking {
        offerCount = 2
        for (rejected in listOf(OfferWrite.STALE, OfferWrite.BINDING)) {
            storedResult = rejected; reads.clear(); queued.clear()
            runSource()
            assertTrue(reads.any { it.offers.isNotEmpty() })
            assertTrue(queued.isEmpty())
        }
    }

    @Test fun lateRendererCallbacksQualifyRowsBeforeTheCardViewIsReleased() = runBlocking {
        networkRead = true; rendererDelayMs = 3_000; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue("Rows appearing before native renderer callbacks must wait within the existing read budget",
            reads.all { read -> read.offers.size == 2 && read.offers.all { it.enrollment == OfferEnrollment.ADDED } })
        assertTrue(initialEvidence[ChaseOffersFreshnessState.QUALIFIED] == 2)
    }

    @Test fun firstLoadRendererCallbacksQualifyEveryCardOnlyInAFreshView() = runBlocking {
        networkRead = true; rendererOnFirstViewLoadOnly = true; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue("Each card must acquire its own native renderer evidence without inheriting discovery evidence",
            reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.ADDED && it.sourceFresh })
        assertTrue(reads.all { it.status == OfferReadStatus.COMPLETE })
    }

    @Test fun freshUncachedInitialReadConfirmsAddedWithoutAnyEnrollmentAction() = runBlocking {
        networkRead = true; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { it.offers.size == 2 && it.status == OfferReadStatus.COMPLETE })
        assertTrue("Initial-read evidence: $initialEvidence; script requests by document: ${rendererRequests.groupingBy { it }.eachCount()}", reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.ADDED })
        assertTrue(reads.flatMap { it.offers }.all { it.eligibility == OfferEligibility.UNKNOWN })
        assertTrue(cacheModes.all { it == android.webkit.WebSettings.LOAD_NO_CACHE })
    }
    @Test fun recreatedDocumentDropsOldOptimisticStateBeforeConfirmingNotAdded() = runBlocking {
        networkRead = true; poisonBootstrapCache = true; issuerState = "SERVED"; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.all { it.offers.size == 2 && it.status == OfferReadStatus.COMPLETE })
        assertTrue("Initial-read evidence: $initialEvidence; script requests by document: ${rendererRequests.groupingBy { it }.eachCount()}", reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.NOT_ADDED })
        assertTrue(requests.size >= 3)
    }
    @Test fun wrongAccountRequestAndChangedRendererCannotConfirmCachedAddedState() = runBlocking {
        networkRead = true; wrongRoutingAccount = true; offerCount = 2
        runSource()
        assertEquals(2, reads.size)
        assertTrue(reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.UNKNOWN })
        reads.clear(); queued.clear(); wrongRoutingAccount = false; changedRenderer = true
        runSource()
        assertEquals("Stored counts/statuses: ${reads.map { it.status to it.offers.size }}; documents: ${requests.size}; evidence: $initialEvidence", 2, reads.count { it.offers.isNotEmpty() })
        assertTrue(reads.flatMap { it.offers }.all { it.enrollment == OfferEnrollment.UNKNOWN })
    }

    @Test fun freshWebViewReadReconcilesPersistedUnknownThroughTheProductionStoreCallback() = runBlocking {
        networkRead = true; offerCount = 2
        val db = Room.inMemoryDatabaseBuilder(context, MileStoneDatabase::class.java).build()
        try {
            RoomAccountRepository(db).addAccount("chase", AccountStatus.CONNECTED, 1)
            val cardStore = RoomCardRepository(db)
            cardStore.addConnection(connection)
            val actualLinks = RoomOfferCardLinkRepository(db)
            val physicalHashes = listOf("a".repeat(64), "b".repeat(64))
            for ((index, key) in cards.withIndex()) {
                db.cardDao().upsertCard(CardEntity("chase", key.cardId, "1234", "Fixture card", index, 1, null))
                db.cardDao().upsertCoverage(CardCoverageEntity("chase", "chase", key.cardId, physicalHashes[index], 1))
                actualLinks.recordSource(PendingOfferCard(sources[index], 1, 1, "Fixture card", "1234"))
                assertEquals(OfferLinkConfirmation.CONFIRMED, actualLinks.confirmByUser(sources[index], 1, key))
            }
            val store = RoomOffersRepository(db)
            val ledger = RoomOfferActionLedger(db)
            val id = ChaseOffersEnvelope.localId(keys, "fixture-offer-0")
            val initial = OfferRead(sources[0], cards[0], 1, 900, OfferReadStatus.COMPLETE,
                listOf(MerchantOffer(cards[0], id, "Fixture merchant", "Fixture offer",
                    eligibility = OfferEligibility.ELIGIBLE, enrollment = OfferEnrollment.NOT_ADDED, sourceFresh = true)))
            assertEquals(OfferWrite.APPLIED, store.applyRead(initial))
            ledger.enqueueRead(initial)
            val work = ledger.next(1).single()
            val request = "r_" + "1".repeat(32)
            assertTrue(ledger.reserve(work.id, request, OfferRestriction.Ordinary, 901) is OfferReservation.Reserved)
            assertTrue(ledger.markAttempted(work.id, request, 1, 902))
            ledger.markUnknown(work.id, request, 903)
            assertEquals("UNKNOWN", db.offerActionDao().work(work.id)!!.state)
            val source = createSource(actualLinks, store, ledger::enqueueRead)
            source.read(requireNotNull(StaticCatalogRepository().program("chase")), host, 60_000)
            assertEquals("ADDED", db.offerActionDao().work(work.id)!!.state)
            assertEquals(OfferActionCounts(added = 4), ledger.observeCounts("chase").first())
            assertEquals(2, store.observeOffers(cards[0]).first().additionHistory.size)
            assertEquals(2, store.observeOffers(cards[1]).first().additionHistory.size)
        } finally { db.close() }
    }
}
