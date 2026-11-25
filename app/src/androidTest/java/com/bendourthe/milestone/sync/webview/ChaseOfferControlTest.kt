package com.bendourthe.milestone.sync.webview

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.*
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/** Every request is intercepted. Production admission is synthetic; this never contacts an issuer. */
@RunWith(AndroidJUnit4::class)
class ChaseOfferControlTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private val card = CardKey("chase", "c_0000000000000001")
    private val request = "r_" + "1".repeat(32)
    private val nonce = "a".repeat(32)
    private val frame = OfferCommandFrame("https://secure.chase.com", true)
    private val account = "fixture-account-alpha"
    private val url = ChaseOffersAccount(account, null, null).pageUrl()
    private val keys = BindingHasher(ByteArray(32) { 9 })
    private val normalId = "fixture-offer"
    private fun context(mode: OfferExecutionMode, raw: String = normalId) = OfferCommandContext(card, "chase", request, 1, nonce,
        frame.origin, setOf("secure.chase.com"), bindingVerified = true, readAdmitted = true,
        enrollmentAdmitted = true, mode = mode, eligible = OfferEligibility.ELIGIBLE,
        enrollment = OfferEnrollment.NOT_ADDED, offerHandle = ChaseOffersEnvelope.localId(keys, raw),
        sourceFresh = true, requestPending = true, restrictionCleared = true)
    private fun command(raw: String = normalId) = requireNotNull(OfferCommand.decode(JSONObject().put("version", 1)
        .put("action", "add_offer").put("requestId", request).put("connection", "chase")
        .put("program", "chase").put("card", card.cardId).put("generation", 1)
        .put("nonce", nonce).put("offer", ChaseOffersEnvelope.localId(keys, raw)).toString()))
    private fun html(raw: String) = """<html><head><style>
      [data-testid='commerce-tile']{width:200px;height:100px;background:white}
      [data-testid='commerce-tile-button']{display:block;width:40px;height:40px}
      [role='dialog']{width:100px;height:100px}
      </style></head><body><button id='account' data-testid='account-selector-trigger'>Fixture</button>
      <div class='offerTileGridSectionContainer'><div class='carouselExploreMoreGridContainer' id='grid'></div></div>
      <script>
      window.clicks=0;window.attacks=0;
      window.fiberKey='__reactFiber'+'${'$'}'+'fixture';
      document.getElementById('account')[fiberKey]={dependencies:{firstContext:{memoizedValue:{digitalProfileAccounts:[
        {digitalAccountIdentifier:'fixture-account-alpha',accountNickname:'Fixture',maskedAccountNumber:'1234'}]}}}};
      window.tile=document.createElement('div');tile.id=${JSONObject.quote(raw)};
      tile.setAttribute('data-testid','commerce-tile');tile.setAttribute('aria-label','1 of 1 Fixture');
      tile[fiberKey]={memoizedProps:{accountId:'fixture-account-alpha',moipMerchantOffer:{offerIdentifier:tile.id,offerStatusName:'NEW'}}};
      tile.innerHTML='<span data-testid="commerce-tile-button">+</span>';
      tile.onclick=()=>{window.clicks++};document.getElementById('grid').appendChild(tile);
      </script></body></html>"""
    private suspend fun js(view: WebView, script: String): String = withTimeout(3_000) {
        suspendCancellableCoroutine { c -> view.evaluateJavascript(script) { if(c.isActive)c.resume(it) } }
    }
    private suspend fun page(view: WebView): ChaseOffersPageReader.Page = withTimeout(5_000) {
        val reader = ChaseOffersPageReader(view) { 1 }
        while(true) { reader.manifest()?.let { return@withTimeout it }; delay(50) }
        error("Unreachable")
    }
    private suspend fun arm(control:ChaseOfferControl,view:WebView,page:ChaseOffersPageReader.Page,
                            raw:String=normalId,command:OfferCommand=command()):Boolean {
        val expected=requireNotNull(ChaseOffersPageReader(view){1}.rows(page,listOf(raw)))
        return control.arm(page,raw,command,frame,expected)
    }
    private fun fixture(raw: String = normalId, block: suspend (WebView, ChaseOffersPageReader.Page) -> Unit) = runBlocking {
        withContext(Dispatchers.Main) {
            lateinit var view: WebView
            activity.scenario.onActivity { owner -> view=WebView(owner);owner.setContentView(view) }
            view.settings.javaScriptEnabled=true
            view.webViewClient=object:WebViewClient(){
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                    WebResourceResponse("text/html","UTF-8", ByteArrayInputStream(html(raw).toByteArray()))
            }
            try { view.loadUrl(url);block(view,page(view)) } finally { view.stopLoading();view.destroy() }
        }
    }

    @Test fun exactOrdinaryControlDispatchesOnceWithoutClaimingConfirmation() = fixture { view,page ->
        assertNull(OfferCommandGuard.denial(command(),context(OfferExecutionMode.PRODUCTION),frame))
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        control.dispatchNow(command());control.dispatchNow(command())
        assertEquals("1",js(view,"window.clicks"))
    }
    @Test fun sameTileFiberTermsAndExpiryConflictsDisableTheTarget() = fixture { view,page ->
        for (change in listOf(
            "parent.offerDisplayDetails={termsAndConditionsText:'Offer limited to 1 Visa card.'}",
            "parent.offerDetails={offerEndDate:'2026-01-01'}"
        )) {
            js(view,"(()=>{const parent=JSON.parse(JSON.stringify(tile[fiberKey].memoizedProps.moipMerchantOffer));$change;tile[fiberKey].return={memoizedProps:{accountId:'fixture-account-alpha',moipMerchantOffer:parent}};})()")
            val rows=requireNotNull(ChaseOffersPageReader(view){1}.rows(page,listOf(normalId)))
            assertFalse("Conflicting tile metadata cannot arm",arm(ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)},view,page))
            assertFalse("A conflicting tile makes the snapshot partial",rows.complete)
            assertEquals("0",js(view,"window.clicks"))
        }
    }
    @Test fun ancestorOnlyTermsChangeAfterArmingStopsDispatch() = fixture { view,page ->
        js(view,"tile[fiberKey].return={memoizedProps:JSON.parse(JSON.stringify(tile[fiberKey].memoizedProps))};")
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        js(view,"tile[fiberKey].return.memoizedProps.moipMerchantOffer.offerDisplayDetails={termsAndConditionsText:'Offer limited to 1 Visa card.'};")
        control.dispatchNow(command())
        assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun wrongOpaqueOfferHandleCannotArmVisibleRawTarget() = fixture { view,page ->
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION,"different-offer")}
        assertFalse(arm(control,view,page,command=command("different-offer")))
        control.dispatchNow(command("different-offer"));assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun captureAndTestModesNeverArmOrDispatch() = fixture { view,page ->
        for(mode in listOf(OfferExecutionMode.CAPTURE,OfferExecutionMode.TEST)){
            assertEquals(OfferCommandDenial.MUTATION_DISABLED,OfferCommandGuard.denial(command(),context(mode),frame))
            val control=ChaseOfferControl(view,keys,{true}){context(mode)}
            assertFalse(arm(control,view,page));control.dispatchNow(command())
        }
        assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun nativePauseOrBindingLossAfterArmStopsEnqueue() = fixture { view,page ->
        var native:OfferCommandContext?=context(OfferExecutionMode.PRODUCTION)
        val control=ChaseOfferControl(view,keys,{true}){native}
        assertTrue(arm(control,view,page));native=native!!.copy(globalEnabled=false)
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
        native=null;assertFalse(arm(ChaseOfferControl(view,keys,{true}){native},view,page))
    }
    @Test fun recreatedSameUrlDocumentCannotReuseWitnessEvenIfNativeGenerationIsStale() = fixture { view,page ->
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        view.loadUrl("about:blank");delay(100);view.loadUrl(url);page(view)
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun changedIssuerStateCannotReuseArmedControl() = fixture { view,page ->
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        js(view,"tile[fiberKey].memoizedProps.moipMerchantOffer.offerStatusName='ACTIVATED'")
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun changedTermsAfterAdmissionCannotReuseArmedControl() = fixture { view,page ->
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        js(view,"tile[fiberKey].memoizedProps.moipMerchantOffer.offerDisplayDetails={termsAndConditionsText:'Changed fixture terms'}")
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun duplicateTargetOrBlockingDialogStopsAction() = fixture { view,page ->
        js(view,"window.copy=tile.cloneNode(true);copy[fiberKey]=tile[fiberKey];tile.parentNode.appendChild(copy)")
        assertFalse(arm(ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)},view,page))
        js(view,"copy.remove()")
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        js(view,"window.dialog=document.createElement('div');dialog.setAttribute('role','dialog');document.body.appendChild(dialog)")
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
    }
    private suspend fun addCarouselReplica(view:WebView,terms:String){
        js(view,"""(()=>{
            const carousel=document.createElement('div');carousel.className='carouselOfferTileContainer';
            const visible=tile.cloneNode(true);visible.id='carousel_0_'+tile.id;carousel.appendChild(visible);
            const offer={...tile[fiberKey].memoizedProps.moipMerchantOffer,offerDisplayDetails:{termsAndConditionsText:${JSONObject.quote(terms)}}};
            carousel[fiberKey]={memoizedProps:{carouselCategoryTitleText:'Fixture',carouselCategoryName:'Fixture',sourceRequestComponentName:'Fixture',
                children:[{props:{accountId:'fixture-account-alpha',moipMerchantOffer:offer}}]}};
            document.body.appendChild(carousel);
        })()""")
    }
    @Test fun conflictingCarouselCannotCertifyRestrictedGridTerms() = fixture { view,page ->
        js(view,"tile[fiberKey].memoizedProps.moipMerchantOffer.offerDisplayDetails={termsAndConditionsText:'Offer limited to 1 Visa card.'}")
        addCarouselReplica(view,"Synthetic ordinary offer terms")
        val rows=requireNotNull(ChaseOffersPageReader(view){1}.rows(page,listOf(normalId)))
        assertFalse(rows.complete)
        assertEquals(OfferEnrollment.UNKNOWN,rows.offers(card,keys,true).single().enrollment)
        assertFalse(arm(ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)},view,page))
        assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun gridOnlyTermsChangeCannotHideBehindUnchangedCarouselReplica() = fixture { view,page ->
        js(view,"tile[fiberKey].memoizedProps.moipMerchantOffer.offerDisplayDetails={termsAndConditionsText:'Synthetic ordinary offer terms'}")
        addCarouselReplica(view,"Synthetic ordinary offer terms")
        val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)}
        assertTrue(arm(control,view,page))
        js(view,"tile[fiberKey].memoizedProps.moipMerchantOffer.offerDisplayDetails.termsAndConditionsText='Offer limited to 1 Visa card.'")
        control.dispatchNow(command());assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun disabledNestedControlAndInertWrapperCannotArm() = fixture { view,page ->
        js(view,"tile.innerHTML='<button aria-disabled=\"true\"><span data-testid=\"commerce-tile-button\">+</span></button>'")
        assertFalse(arm(ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)},view,page))
        js(view,"tile.innerHTML='<div inert><span data-testid=\"commerce-tile-button\">+</span></div>'")
        assertFalse(arm(ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION)},view,page))
        assertEquals("0",js(view,"window.clicks"))
    }
    @Test fun placeholderAndScriptTextInRawIdentifierStayInert() {
        val raw="__MILESTONE_OFFER_READ__');window.attacks=1;//"
        fixture(raw) { view,page ->
            val control=ChaseOfferControl(view,keys,{true}){context(OfferExecutionMode.PRODUCTION,raw)}
            assertTrue(arm(control,view,page,raw,command(raw)));control.dispatchNow(command(raw))
            assertEquals("1",js(view,"window.clicks"));assertEquals("0",js(view,"window.attacks"))
        }
    }
}
