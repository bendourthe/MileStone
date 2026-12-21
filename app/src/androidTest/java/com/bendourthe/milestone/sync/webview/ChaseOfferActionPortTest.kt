package com.bendourthe.milestone.sync.webview

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.room.Room
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.db.*
import com.bendourthe.milestone.data.session.SessionRecord
import com.bendourthe.milestone.data.session.SessionStore
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.WebViewHost
import com.bendourthe.milestone.sync.ForegroundSyncObserver
import com.bendourthe.milestone.sync.ReturnTracker
import androidx.lifecycle.Lifecycle
import com.bendourthe.milestone.sync.extract.*
import com.bendourthe.milestone.sync.offers.OfferAutomationRunner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Production port against an intercepted synthetic issuer, actual WebView and actual Room.
 * The production qualifier sees only synthetic terms; no real issuer is contacted.
 */
@RunWith(AndroidJUnit4::class)
class ChaseOfferActionPortTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val keys=BindingHasher(ByteArray(32){9})
    private val connection=Connection("chase","chase",CardSegment.PERSONAL,0,1)
    private val accounts=listOf("fixture-account-alpha","fixture-account-beta")
    private val cards=accounts.indices.map{CardKey("chase","c_"+(it+1).toString().padStart(16,'0'))}
    private val sources=accounts.map{OfferSourceKey("chase",OfferSourceKind.CHASE_ACCOUNT,keys.hash("chase:offers-account",it))}
    private val offerId=ChaseOffersEnvelope.localId(keys,"fixture-offer")
    private lateinit var db:MileStoneDatabase
    private lateinit var links:RoomOfferCardLinkRepository
    private lateinit var store:RoomOffersRepository
    private lateinit var ledger:RoomOfferActionLedger
    @Volatile private var foregroundHost:WebViewHost?=null
    private var now=1000L
    private val added=ConcurrentHashMap.newKeySet<String>()
    private val mutations=CopyOnWriteArrayList<String>()
    private val actionCards=CopyOnWriteArrayList<CardKey>()
    private var reject=false
    private var lent=0
    private val discoveryLoads=AtomicInteger(0)
    private var loanDepth=0
    private var unrelatedRequest=false
    private var enrollmentDelay=0L
    private var watchLifetime=false
    private var poisonRouting=false
    private var poisonRenderer=false
    private enum class SnapshotHydration { NONE, IDS, ACCOUNTS, CHURN, REMOVE_TARGET, LATE_TARGET }
    private var nativeFallbackOnly=false
    private var rendererOnFirstViewLoadOnly=false
    private val pageLoadsInView=AtomicInteger(0)
    private var mirrorSetupDelay=0L
    private var confirmationDocumentDelay=0L
    private val documentRequests=AtomicInteger(0)
    private val canonicalTransitions=AtomicInteger(0)
    private var lateBlankFinish=false
    private var blankCommitDelayMs=100L
    private var withholdBlankCommit=false
    private val earlyTargetNavigations=AtomicInteger(0)
    private var snapshotHydration=SnapshotHydration.NONE
    private val hydrationTransitions=AtomicInteger(0)
    private var timestampOnly=false
    private var decorativePlus=false
    private var inaccessibleTile=false
    private var firstCardDescription:String?=null
    private var firstCardTerms:String?=null
    private val initialReads=mutableListOf<OfferRead>()
    private val mirrorOpened=CompletableDeferred<Unit>()
    private val postSeen=CompletableDeferred<Unit>()
    private val actionOutstanding=AtomicBoolean(false)
    private val prematureInterruption=AtomicInteger(0)
    private val sessions=object:SessionStore{
        override suspend fun get(programId:String)=SessionRecord(1,1)
        override suspend fun all()=emptyMap<String,SessionRecord>()
        override suspend fun markConnected(programId:String,nowEpochMs:Long)=error("No sign-in")
        override suspend fun markVerified(programId:String,nowEpochMs:Long)=error("No session mutation")
        override suspend fun clear(programId:String)=error("No session deletion")
        override suspend fun clearAll()=error("No session deletion")
        override suspend fun claimReSignIn(programId:String)=error("No background sign-in")
        override suspend fun recordReSignInOutcome(programId:String,outcome:String)=error("No background sign-in")
    }
    private val host=object:WebViewHost{
        override suspend fun <T> withAttachedWebView(block:suspend(WebView)->T):T=withContext(Dispatchers.Main){
            pageLoadsInView.set(0)
            lateinit var view:WebView
            val isAction=loanDepth==0
            if(!isAction&&mirrorSetupDelay>0)kotlinx.coroutines.delay(mirrorSetupDelay)
            activity.scenario.onActivity{owner->
                view=object:WebView(owner){
                    private var provisionalBlank=false
                    private var deferredBlank:Runnable?=null
                    override fun getUrl():String?=if(provisionalBlank) "about:blank" else super.getUrl()
                    override fun evaluateJavascript(script:String,callback:android.webkit.ValueCallback<String>?){
                        if(watchLifetime&&isAction&&script.contains("\"phase\":\"dispatch\""))actionOutstanding.set(true)
                        if(nativeFallbackOnly&&script.contains("\"mode\":\"manifest\"")){
                            val alreadyCanonical=super.getUrl()?.contains("fixtureCanonical=1")==true
                            super.evaluateJavascript(canonicalManifest(script)){value->
                                if(super.getUrl()?.contains("fixtureCanonical=1")==true){
                                    canonicalTransitions.incrementAndGet()
                                    ChaseOffersFreshness.RENDERERS.forEach{name->webViewClient.onLoadResource(this,"https://asset.chase.com/web/library/moip/$name")}
                                }
                                callback?.onReceiveValue(if(alreadyCanonical)value else "null")
                            }
                        }else if(isAction&&snapshotHydration!=SnapshotHydration.NONE&&script.contains("\"mode\":\"manifest\"")){
                            super.evaluateJavascript(hydratingManifest(script)){value->
                                hydrationTransitions.incrementAndGet();callback?.onReceiveValue(value)
                            }
                        }else super.evaluateJavascript(script,callback)
                    }
                    override fun loadUrl(url:String){
                        if(url==ChaseOffersAccount.ENTRY)discoveryLoads.incrementAndGet()
                        // A delayed callback from an earlier host document must not certify this blank.
                        val previous=super.getUrl()?:if(lateBlankFinish&&isAction)ChaseOffersAccount.ENTRY else null
                        if(lateBlankFinish&&isAction&&url=="about:blank"&&previous?.startsWith("https://secure.chase.com/")==true){
                            provisionalBlank=true
                            // Model a pending URL whose old document finishes before the blank commits.
                            webViewClient.onPageFinished(this,previous)
                            if(!withholdBlankCommit){
                                val commit=Runnable{provisionalBlank=false;deferredBlank=null;super.loadUrl("about:blank")}
                                deferredBlank=commit;postDelayed(commit,blankCommitDelayMs)
                            }
                            return
                        }
                        if(provisionalBlank&&url!="about:blank"){
                            earlyTargetNavigations.incrementAndGet()
                            deferredBlank?.let{removeCallbacks(it)};deferredBlank=null;provisionalBlank=false
                        }
                        if(watchLifetime&&isAction&&actionOutstanding.get()&&url=="about:blank")prematureInterruption.incrementAndGet()
                        super.loadUrl(url)
                    }
                    override fun stopLoading(){
                        deferredBlank?.let{removeCallbacks(it)};deferredBlank=null;provisionalBlank=false
                        if(watchLifetime&&isAction&&actionOutstanding.get())prematureInterruption.incrementAndGet()
                        super.stopLoading()
                    }
                }
                owner.findViewById<android.view.ViewGroup>(android.R.id.content).addView(view,0,
                    android.widget.FrameLayout.LayoutParams(-1,-1))
            }
            lent++;loanDepth++
            if(!isAction)mirrorOpened.complete(Unit)
            try{block(view)}finally{
                loanDepth--;view.stopLoading()
                activity.scenario.onActivity{owner->owner.findViewById<android.view.ViewGroup>(android.R.id.content).removeView(view)}
                view.destroy()
            }
        }
    }
    @Before fun setup()=runBlocking{
        foregroundHost=host
        db=Room.inMemoryDatabaseBuilder(context,MileStoneDatabase::class.java).build()
        RoomAccountRepository(db).addAccount("chase",AccountStatus.CONNECTED,1)
        RoomCardRepository(db).addConnection(connection)
        links=RoomOfferCardLinkRepository(db);store=RoomOffersRepository(db);ledger=RoomOfferActionLedger(db)
        for((index,card)in cards.withIndex()){
            db.cardDao().upsertCard(CardEntity("chase",card.cardId,"1234","Fixture card",index,1,null))
            db.cardDao().upsertCoverage(CardCoverageEntity("chase","chase",card.cardId,(index+1).toString().repeat(64),1))
            links.recordSource(PendingOfferCard(sources[index],1,1,"Fixture card","1234"))
            assertEquals(OfferLinkConfirmation.CONFIRMED,links.confirmByUser(sources[index],1,card))
            val read=OfferRead(sources[index],card,1,++now,OfferReadStatus.COMPLETE,listOf(
                MerchantOffer(card,offerId,"Fixture merchant","Fixture offer",eligibility=OfferEligibility.ELIGIBLE,
                    enrollment=OfferEnrollment.NOT_ADDED,expiryEpochDay=47481,sourceFresh=true)))
            assertEquals(OfferWrite.APPLIED,store.applyRead(read));initialReads+=read
        }
    }
    @After fun cleanup(){db.close()}
    private fun canonicalManifest(script:String)="""(function(){
        if(!location.hash.includes('fixtureCanonical=1'))history.replaceState(null,'',location.href+'&fixtureCanonical=1');
        return ${script.trim().removeSuffix(";")};
    })()"""
    private fun hydratingManifest(script:String):String {
        val before=when(snapshotHydration){
            SnapshotHydration.ACCOUNTS->"""
            const accountNode=document.getElementById('account'),fiberName=Object.getOwnPropertyNames(accountNode).find(n=>n.startsWith('__reactFiber'));
            const accountContext=accountNode[fiberName].dependencies.firstContext.memoizedValue;
            window.fixtureAccounts=window.fixtureAccounts||accountContext.digitalProfileAccounts;
            window.fixtureManifestReads=(window.fixtureManifestReads||0)+1;
            accountContext.digitalProfileAccounts=window.fixtureManifestReads<4?[]:window.fixtureAccounts;
            """
            SnapshotHydration.LATE_TARGET->"""
                const target=document.getElementById('fixture-offer'), substitute=target.cloneNode(true);
                if(!window.fixtureHydrated){
                    const fiberName=Object.getOwnPropertyNames(target).find(n=>n.startsWith('__reactFiber'));
                    const props=target[fiberName].memoizedProps;
                    substitute.id='fixture-other-offer';
                    substitute.setAttribute('aria-label','2 of 2 Fixture');
                    substitute[fiberName]={memoizedProps:{...props,moipMerchantOffer:{...props.moipMerchantOffer,offerIdentifier:substitute.id}}};
                    target.replaceWith(substitute);
                }
            """
            else->""
        }
        val after=when(snapshotHydration){
            SnapshotHydration.ACCOUNTS->""
            SnapshotHydration.LATE_TARGET->"if(!window.fixtureHydrated)substitute.replaceWith(target);"
            SnapshotHydration.REMOVE_TARGET->"if(data&&data.ids.length&&!window.fixtureHydrated)document.getElementById('fixture-offer').remove();"
            SnapshotHydration.IDS,SnapshotHydration.CHURN->"""
                if(data&&data.ids.length&&${if(snapshotHydration==SnapshotHydration.CHURN)"true"else"!window.fixtureHydrated"}){
                    const original=document.getElementById('fixture-offer'),fiberName=Object.getOwnPropertyNames(original).find(n=>n.startsWith('__reactFiber'));
                    const extra=original.cloneNode(true);extra.id='fixture-late-offer-'+document.getElementById('grid').children.length;
                    const props=original[fiberName].memoizedProps;
                    extra[fiberName]={memoizedProps:{...props,moipMerchantOffer:{...props.moipMerchantOffer,offerIdentifier:extra.id}}};
                    document.getElementById('grid').appendChild(extra);
                    const tiles=Array.from(document.getElementById('grid').children);
                    tiles.forEach((tile,index)=>tile.setAttribute('aria-label',(index+1)+' of '+tiles.length+' Fixture'));
                }
            """
            SnapshotHydration.NONE->""
        }
        return """(function(){ $before
            const result=${script.trim().removeSuffix(";")};
            const data=typeof result==='string'?JSON.parse(result):null;
            $after
            if(data&&data.ids.length)window.fixtureHydrated=true;
            return result;
        })()"""
    }
    private fun html(includeRenderers:Boolean=true)="""<html><style>[data-testid='commerce-tile']{width:200px;height:100px}
      svg{width:40px;height:40px}</style><body>
      <button id='account' data-testid='account-selector-trigger'>Fixture</button>
      <div class='offerTileGridSectionContainer'><div id='grid' class='carouselExploreMoreGridContainer'></div></div>
      ${ChaseOffersFreshness.RENDERERS.filterNot{!includeRenderers||nativeFallbackOnly||poisonRenderer&&mutations.isNotEmpty()}.joinToString(""){name->"<script src='https://asset.chase.com/web/library/moip/$name'></script>"}}
      <script>
      const key='__reactFiber'+'${'$'}'+'fixture';
      const selected=new URLSearchParams(location.hash.split('?')[1]||'').get('accountId')||'fixture-account-alpha';
      document.getElementById('account')[key]={dependencies:{firstContext:{memoizedValue:{digitalProfileAccounts:
        ['fixture-account-alpha','fixture-account-beta'].map(id=>({digitalAccountIdentifier:id,accountNickname:'Fixture',maskedAccountNumber:'1234'}))}}}};
      async function populate(){
        const r=await fetch('${ChaseOffersFreshness.READ_PATHS.first()}',{headers:{'path-params':JSON.stringify({primaryDigitalAccountIdentifierList:[${if(poisonRouting&&mutations.isNotEmpty())"'fixture-unrelated-account'"else"selected"}]})}});
        const state=(await r.json()).state,terms=selected==='fixture-account-alpha'?${JSONObject.quote(firstCardTerms?:"Synthetic ordinary offer terms")}:"Synthetic ordinary offer terms",tile=document.createElement('div');tile.id='fixture-offer';
        tile.setAttribute('data-testid','commerce-tile');tile.setAttribute('aria-label','1 of 1 Fixture');tile.setAttribute('role','button');tile.tabIndex=0;${if(inaccessibleTile)"tile.setAttribute('aria-hidden','true');"else""}
        tile[key]={memoizedProps:{accountId:selected,moipMerchantOffer:{offerIdentifier:tile.id,offerStatusName:state,
          offerDetails:{${if(timestampOnly)"offerEndTimestamp:'2099-12-31T23:59:59Z'"else"offerEndDate:'2099-12-31'"}},offerDisplayDetails:{offerHeaderText:'Fixture offer',termsAndConditionsText:terms,marketingCopyText:selected==='fixture-account-alpha'?${JSONObject.quote(firstCardDescription?:"")}:''},merchantDetails:{merchantName:'Fixture merchant'}}}};
        tile.innerHTML=state==='ACTIVATED'?'<svg data-testid="commerce-tile-icon"></svg>':'<svg data-testid="commerce-tile-button" ${if(decorativePlus)"aria-hidden=\"true\""else""}></svg>';
        tile.onclick=()=>{tile[key].memoizedProps.moipMerchantOffer.offerStatusName='ACTIVATED';${if(unrelatedRequest)"fetch('/fixture-fast-telemetry');"else""}fetch('/fixture-bank-enroll?account='+encodeURIComponent(selected),{method:'POST'})};
        document.getElementById('grid').appendChild(tile);
      }populate();
      </script></body></html>"""
    private fun response(request:WebResourceRequest):WebResourceResponse{
        val path=request.url.path
        if(request.isForMainFrame){
            if(documentRequests.incrementAndGet()>=3&&confirmationDocumentDelay>0)Thread.sleep(confirmationDocumentDelay)
            val firstLoad=pageLoadsInView.getAndIncrement()==0
            return WebResourceResponse("text/html","UTF-8",ByteArrayInputStream(html(!rendererOnFirstViewLoadOnly||firstLoad).toByteArray()))
        }
        if(path=="/fixture-bank-enroll"){
            assertEquals("POST",request.method)
            val account=requireNotNull(request.url.getQueryParameter("account"));require(account in accounts)
            mutations+=account
            if(enrollmentDelay>0)Thread.sleep(enrollmentDelay)
            if(!reject)added+=account
            actionOutstanding.set(false);postSeen.complete(Unit)
            return WebResourceResponse("application/json","UTF-8",ByteArrayInputStream("{}".toByteArray()))
        }
        if(path in ChaseOffersFreshness.READ_PATHS){
            val route=request.requestHeaders.entries.single{it.key.equals("path-params",true)}.value
            val account=JSONObject(route).getJSONArray("primaryDigitalAccountIdentifierList").getString(0)
            val state=if(account in added || (poisonRouting||poisonRenderer)&&mutations.isNotEmpty())"ACTIVATED" else "SERVED"
            return WebResourceResponse("application/json","UTF-8",ByteArrayInputStream("{\"state\":\"$state\"}".toByteArray()))
        }
        return WebResourceResponse("application/javascript","UTF-8",ByteArrayInputStream(ByteArray(0)))
    }
    private suspend fun execute(mode:OfferExecutionMode=OfferExecutionMode.PRODUCTION,limit:Int=2,order:List<Int> = listOf(0,1)){
        for(index in order)ledger.enqueueRead(initialReads[index])
        val port=ChaseOfferActionPort(host,WebViewProfileBackend(),sessions,{listOf(connection)},links,store,ledger,keys,
            {foregroundHost===host},mode,clock={++now},interceptor=::response)
        OfferAutomationRunner(ledger,port,{foregroundHost===host},{++now},onTarget={actionCards+=it}).run(limit,60_000)
    }
    @Test fun onePassReusesOnlyAccountDiscoveryAndFreshlyConfirmsEachCard()=runBlocking{
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        assertEquals("Account discovery is read once; every action and confirmation still uses a fresh card document",1,discoveryLoads.get())
        assertEquals(cards.toSet(),actionCards.toSet())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun onePurchaseTermsStillAddOnEveryIndependentlyEligibleCard()=runBlocking{
        firstCardTerms="Offer rewards one qualifying purchase with your card. Offer expires next month."
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun firstLoadRendererCallbacksStillRequireFreshCardAndMirrorConfirmation()=runBlocking{
        rendererOnFirstViewLoadOnly=true
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun nativeRendererFallbackSurvivesSameDocumentRouting()=runBlocking{
        nativeFallbackOnly=true
        execute()
        assertTrue(canonicalTransitions.get()>=accounts.size)
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun confirmationUsesTheRemainingActionWindowForTheActualIssuerRead()=runBlocking{
        confirmationDocumentDelay=6_000
        execute(limit=1,order=listOf(0))
        assertEquals(listOf(accounts.first()),mutations.toList())
        assertEquals(OfferActionCounts(added=1),ledger.observeCounts("chase").first())
        assertEquals(1,store.observeOffers(cards.first()).first().additionHistory.size)
    }
    @Test fun confirmationReadBudgetStartsAfterTheMirrorViewIsReady()=runBlocking{
        mirrorSetupDelay=5_100
        execute(limit=1,order=listOf(0))
        assertEquals("views=$lent mirror=${mirrorOpened.isCompleted} counts=${ledger.observeCounts("chase").first()}",
            listOf(accounts.first()),mutations.toList())
        assertTrue("Native mirror setup must not consume the issuer-read budget",mirrorOpened.isCompleted)
        assertEquals(OfferActionCounts(added=1),ledger.observeCounts("chase").first())
        assertEquals(1,store.observeOffers(cards.first()).first().additionHistory.size)
    }
    @Test fun stalePageFinishCannotCertifyThePendingBlankDocument()=runBlocking{
        lateBlankFinish=true
        execute()
        assertEquals(0,earlyTargetNavigations.get())
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun delayedBlankCommitUsesRemainingDocumentDeadline()=runBlocking{
        lateBlankFinish=true;blankCommitDelayMs=2_500
        execute(limit=1,order=listOf(0))
        assertEquals(0,earlyTargetNavigations.get())
        assertEquals(listOf(accounts.first()),mutations.toList())
        assertEquals(OfferActionCounts(added=1),ledger.observeCounts("chase").first())
        assertEquals(1,store.observeOffers(cards.first()).first().additionHistory.size)
    }
    @Test fun aBlankThatNeverCommitsCannotReuseTheIssuerDocument()=runBlocking{
        lateBlankFinish=true;withholdBlankCommit=true
        execute(limit=1,order=listOf(0))
        assertEquals(0,earlyTargetNavigations.get())
        assertTrue(mutations.isEmpty())
        for(card in cards)assertTrue(store.observeOffers(card).first().additionHistory.isEmpty())
    }
    @Test fun growingOfferSnapshotSettlesBeforeExactCardAdding()=runBlocking{
        snapshotHydration=SnapshotHydration.IDS
        execute()
        assertTrue(hydrationTransitions.get()>=accounts.size)
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun accountCoverageHydrationSettlesBeforeExactCardAdding()=runBlocking{
        snapshotHydration=SnapshotHydration.ACCOUNTS
        execute()
        assertTrue(hydrationTransitions.get()>=accounts.size)
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
    }
    @Test fun exactOfferCanAppearAfterAnIncompleteFirstManifest()=runBlocking{
        snapshotHydration=SnapshotHydration.LATE_TARGET
        execute(limit=1,order=listOf(0))
        assertEquals(listOf(accounts.first()),mutations.toList())
        assertEquals(OfferActionCounts(added=1),ledger.observeCounts("chase").first())
    }
    @Test fun constantlyChangingOfferSnapshotNeverDispatches()=runBlocking{
        snapshotHydration=SnapshotHydration.CHURN
        execute()
        assertTrue(hydrationTransitions.get()>=accounts.size)
        assertTrue(mutations.isEmpty())
        assertEquals(OfferActionCounts(pending=2),ledger.observeCounts("chase").first())
    }
    @Test fun aTargetRemovedDuringHydrationCannotBecomeAnotherOffer()=runBlocking{
        snapshotHydration=SnapshotHydration.REMOVE_TARGET
        execute()
        assertTrue(hydrationTransitions.get()>=accounts.size)
        assertTrue(mutations.isEmpty())
        assertEquals(OfferActionCounts(pending=2),ledger.observeCounts("chase").first())
    }
    @Test fun decorativePlusDoesNotHideTheActualIssuerTileButton()=runBlocking{
        decorativePlus=true
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
    }
    @Test fun timestampOnlyOffersStillNeedExactCardIssuerConfirmation()=runBlocking{
        timestampOnly=true;decorativePlus=true
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun timestampAndMarketingTermsUseFreshExactCardConfirmation()=runBlocking{
        timestampOnly=true;decorativePlus=true;firstCardTerms=""
        firstCardDescription="Earn cash back on a qualifying purchase. Offer expires next month."
        execute()
        assertEquals(accounts.toSet(),mutations.toSet())
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun oversizedMarketingCannotConcealACardRestriction()=runBlocking{
        firstCardDescription="Offer limited to one card per customer. "+"x".repeat(8193)
        execute()
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertTrue(store.observeOffers(cards[0]).first().additionHistory.isEmpty())
        assertEquals(1,store.observeOffers(cards[1]).first().additionHistory.size)
    }
    @Test fun marketingRestrictionCannotBeHiddenByDedicatedOrdinaryTerms()=runBlocking{
        timestampOnly=true;firstCardDescription="Offer limited to one card per customer."
        execute()
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    @Test fun timestampOnlyDoesNotBypassMissingTerms()=runBlocking{
        timestampOnly=true;firstCardTerms=""
        execute()
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    @Test fun anAriaHiddenInteractiveTileCannotDispatch()=runBlocking{
        decorativePlus=true;inaccessibleTile=true
        execute()
        assertTrue(mutations.isEmpty())
        assertEquals(OfferActionCounts(pending=2),ledger.observeCounts("chase").first())
    }
    @Test fun bothIndependentlyEligibleCardsReceiveMatchingOfferAndFreshBankConfirmation()=runBlocking{
        execute()
        assertEquals(accounts.toSet(),mutations.toSet());assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        assertEquals(1,store.observeOffers(cards[0]).first().additionHistory.size)
        assertEquals(1,store.observeOffers(cards[1]).first().additionHistory.size)
    }
    @Test fun perCardPurchaseLimitStillAddsBothEligibleCards()=runBlocking{
        firstCardTerms="Offer limited to one purchase per card."
        execute()
        assertEquals(accounts.toSet(),mutations.toSet());assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun ordinaryAddBeforePayingStillConfirmsEveryExactCard()=runBlocking{
        firstCardTerms="You must first add this offer to your card and then make a qualifying purchase. " +
            "Offer must be added to your eligible Chase card before making a qualifying purchase."
        execute(order=listOf(1,0))
        assertEquals(accounts.toSet(),mutations.toSet());assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        for(card in cards)assertEquals(1,store.observeOffers(card).first().additionHistory.size)
    }
    @Test fun unverifiedRestrictionOnFirstCardDoesNotBlockIndependentSecondCard()=runBlocking{
        firstCardTerms="This offer is limited to 1 Visa card."
        execute()
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    @Test fun unfamiliarCardCapacityStaysPendingWithoutBlockingTheIndependentCard()=runBlocking{
        firstCardTerms="Only a pair of eligible cards may receive this offer."
        execute(order=listOf(1,0))
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    @Test fun shortAvailabilityLimitStaysPendingWithoutBlockingTheIndependentCard()=runBlocking{
        firstCardTerms="Offer valid for a few eligible cards."
        execute()
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    @Test fun numericRestrictionRemainsPendingWithReversedDiscoveryOrder()=runBlocking{
        firstCardTerms="This offer is limited to 1 U.S. Bank credit card."
        execute(order=listOf(1,0))
        assertEquals(listOf(accounts[1]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
        assertEquals(OfferPendingReason.RESTRICTION_UNVERIFIED,ledger.observeCardWork(cards[0]).first().single().reason)
    }
    private suspend fun verifyBadMirror(){
        execute(limit=1)
        assertEquals(OfferActionCounts(unknown=1,pending=1),ledger.observeCounts("chase").first())
        assertTrue(store.observeOffers(cards[0]).first().additionHistory.isEmpty())
        poisonRouting=false;poisonRenderer=false
        execute(limit=2)
        assertEquals(1,mutations.count{it==accounts[0]})
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
    }
    @Test fun wrongAccountMirrorCannotConfirmPoisonedActivatedDisplay()=runBlocking{
        poisonRouting=true;verifyBadMirror()
    }
    @Test fun missingRendererMirrorCannotConfirmPoisonedActivatedDisplay()=runBlocking{
        poisonRenderer=true;verifyBadMirror()
    }
    @Test fun cancellingNestedMirrorClosesBothViewsAndReconcilesWithoutResendingTarget()=runBlocking{
        poisonRouting=true
        val job=launch{execute(limit=1)}
        withTimeout(15_000){mirrorOpened.await();postSeen.await()}
        job.cancelAndJoin()
        assertEquals(0,loanDepth)
        assertTrue(lent>=2)
        assertEquals(OfferActionCounts(unknown=1,pending=1),ledger.observeCounts("chase").first())
        assertTrue(store.observeOffers(cards[0]).first().additionHistory.isEmpty())
        poisonRouting=false
        execute(limit=2)
        assertEquals(1,mutations.count{it==accounts[0]})
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
    }
    @Test fun realLifecycleStopClosesNativeViewsAndReturnReconcilesWithoutResending()=runBlocking {
        poisonRouting=true
        var refreshJob:Job?=null
        var stops=0
        val refreshTurns=kotlinx.coroutines.channels.Channel<Job>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        lateinit var observer:ForegroundSyncObserver
        activity.scenario.onActivity { owner ->
            observer=ForegroundSyncObserver(host,{foregroundHost=it},ReturnTracker(),
                refreshAll={refreshJob=launch{execute(limit=2)};refreshTurns.trySend(requireNotNull(refreshJob))},cancelHeadless={stops++})
            owner.lifecycle.addObserver(observer)
        }
        try {
            val firstTurn=withTimeout(15_000){refreshTurns.receive()}
            withTimeout(15_000){mirrorOpened.await();postSeen.await()}
            activity.scenario.moveToState(Lifecycle.State.CREATED)
            withTimeout(30_000){firstTurn.join()}
            assertNull(foregroundHost)
            assertTrue(stops>0)
            assertEquals(0,loanDepth)
            assertEquals(listOf(accounts[0]),mutations.toList())
            assertEquals(OfferActionCounts(unknown=1,pending=1),ledger.observeCounts("chase").first())
            poisonRouting=false
            activity.scenario.moveToState(Lifecycle.State.RESUMED)
            val returnedTurn=withTimeout(15_000){refreshTurns.receive()}
            withTimeout(30_000){returnedTurn.join()}
            assertTrue(foregroundHost===host)
            assertEquals(1,mutations.count{it==accounts[0]})
            assertEquals(1,mutations.count{it==accounts[1]})
            assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
            assertEquals(0,loanDepth)
        } finally {
            refreshJob?.cancelAndJoin()
            activity.scenario.onActivity { it.lifecycle.removeObserver(observer) }
        }
    }
    @Test fun unrelatedFastRequestCannotInterruptDelayedEnrollmentOnOriginalPage()=runBlocking{
        unrelatedRequest=true;enrollmentDelay=1500;watchLifetime=true
        execute(limit=1)
        assertEquals(0,prematureInterruption.get())
        assertEquals(listOf(accounts[0]),mutations.toList())
        assertEquals(OfferActionCounts(added=1,pending=1),ledger.observeCounts("chase").first())
    }
    @Test fun captureAndTestPortsNeverOpenPagesOrEnqueueIssuerActions()=runBlocking{
        execute(OfferExecutionMode.CAPTURE);execute(OfferExecutionMode.TEST)
        assertEquals(0,lent);assertTrue(mutations.isEmpty())
        assertEquals(OfferActionCounts(pending=2),ledger.observeCounts("chase").first())
    }
    @Test fun completedRequestAndOptimisticUiCannotConfirmRejectedBankAdditionOrCauseResend()=runBlocking{
        reject=true
        execute()
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(unknown=2),ledger.observeCounts("chase").first())
        assertTrue(store.observeOffers(cards[0]).first().additionHistory.isEmpty())
        execute()
        assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(failed=2),ledger.observeCounts("chase").first())
    }
}
