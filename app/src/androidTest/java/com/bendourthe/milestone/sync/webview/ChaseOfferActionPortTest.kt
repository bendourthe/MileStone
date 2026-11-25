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
    private var now=1000L
    private val added=ConcurrentHashMap.newKeySet<String>()
    private val mutations=CopyOnWriteArrayList<String>()
    private var reject=false
    private var lent=0
    private var loanDepth=0
    private var unrelatedRequest=false
    private var enrollmentDelay=0L
    private var watchLifetime=false
    private var poisonRouting=false
    private var poisonRenderer=false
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
    }
    private val host=object:WebViewHost{
        override suspend fun <T> withAttachedWebView(block:suspend(WebView)->T):T=withContext(Dispatchers.Main){
            lateinit var view:WebView
            val isAction=loanDepth==0
            activity.scenario.onActivity{owner->
                view=object:WebView(owner){
                    override fun evaluateJavascript(script:String,callback:android.webkit.ValueCallback<String>?){
                        if(watchLifetime&&isAction&&script.contains("\"phase\":\"dispatch\""))actionOutstanding.set(true)
                        super.evaluateJavascript(script,callback)
                    }
                    override fun loadUrl(url:String){
                        if(watchLifetime&&isAction&&actionOutstanding.get()&&url=="about:blank")prematureInterruption.incrementAndGet()
                        super.loadUrl(url)
                    }
                    override fun stopLoading(){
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
    private fun html()="""<html><style>[data-testid='commerce-tile']{width:200px;height:100px}
      svg{width:40px;height:40px}</style><body>
      <button id='account' data-testid='account-selector-trigger'>Fixture</button>
      <div class='offerTileGridSectionContainer'><div id='grid' class='carouselExploreMoreGridContainer'></div></div>
      ${ChaseOffersFreshness.RENDERERS.filterNot{poisonRenderer&&mutations.isNotEmpty()}.joinToString(""){name->"<script src='https://asset.chase.com/web/library/moip/$name'></script>"}}
      <script>
      const key='__reactFiber'+'${'$'}'+'fixture';
      const selected=new URLSearchParams(location.hash.split('?')[1]||'').get('accountId')||'fixture-account-alpha';
      document.getElementById('account')[key]={dependencies:{firstContext:{memoizedValue:{digitalProfileAccounts:
        ['fixture-account-alpha','fixture-account-beta'].map(id=>({digitalAccountIdentifier:id,accountNickname:'Fixture',maskedAccountNumber:'1234'}))}}}};
      async function populate(){
        const r=await fetch('${ChaseOffersFreshness.READ_PATHS.first()}',{headers:{'path-params':JSON.stringify({primaryDigitalAccountIdentifierList:[${if(poisonRouting&&mutations.isNotEmpty())"'fixture-unrelated-account'"else"selected"}]})}});
        const state=(await r.json()).state,terms=selected==='fixture-account-alpha'?${JSONObject.quote(firstCardTerms?:"Synthetic ordinary offer terms")}:"Synthetic ordinary offer terms",tile=document.createElement('div');tile.id='fixture-offer';
        tile.setAttribute('data-testid','commerce-tile');tile.setAttribute('aria-label','1 of 1 Fixture');
        tile[key]={memoizedProps:{accountId:selected,moipMerchantOffer:{offerIdentifier:tile.id,offerStatusName:state,
          offerDetails:{offerEndDate:'2099-12-31'},offerDisplayDetails:{offerHeaderText:'Fixture offer',termsAndConditionsText:terms},merchantDetails:{merchantName:'Fixture merchant'}}}};
        tile.innerHTML=state==='ACTIVATED'?'<svg data-testid="commerce-tile-icon"></svg>':'<svg data-testid="commerce-tile-button"></svg>';
        tile.onclick=()=>{tile[key].memoizedProps.moipMerchantOffer.offerStatusName='ACTIVATED';${if(unrelatedRequest)"fetch('/fixture-fast-telemetry');"else""}fetch('/fixture-bank-enroll?account='+encodeURIComponent(selected),{method:'POST'})};
        document.getElementById('grid').appendChild(tile);
      }populate();
      </script></body></html>"""
    private fun response(request:WebResourceRequest):WebResourceResponse{
        val path=request.url.path
        if(request.isForMainFrame)return WebResourceResponse("text/html","UTF-8",ByteArrayInputStream(html().toByteArray()))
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
            {true},mode,clock={++now},interceptor=::response)
        OfferAutomationRunner(ledger,port,{true},{++now}).run(limit,60_000)
    }
    @Test fun bothIndependentlyEligibleCardsReceiveMatchingOfferAndFreshBankConfirmation()=runBlocking{
        execute()
        assertEquals(accounts.toSet(),mutations.toSet());assertEquals(2,mutations.size)
        assertEquals(OfferActionCounts(added=2),ledger.observeCounts("chase").first())
        assertEquals(1,store.observeOffers(cards[0]).first().additionHistory.size)
        assertEquals(1,store.observeOffers(cards[1]).first().additionHistory.size)
    }
    @Test fun unverifiedRestrictionOnFirstCardDoesNotBlockIndependentSecondCard()=runBlocking{
        firstCardTerms="This offer is limited to 1 Visa card."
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
