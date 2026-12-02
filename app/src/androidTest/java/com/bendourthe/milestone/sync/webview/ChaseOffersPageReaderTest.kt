package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.BindingHasher
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ChaseOffersPageReaderTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)
    private lateinit var view: WebView
    private val url = "https://secure.chase.com/web/auth/dashboard?accountId=fixture-account-alpha"
    private val keys = BindingHasher(ByteArray(32) { 9 })
    private val card = CardKey("chase", "c_0000000000000001")

    private fun load(wrongCard: Boolean = false, virtual: Boolean = false, page: String = url) {
        val loaded = CountDownLatch(1)
        val sourceAccount = if (wrongCard) "fixture-account-other" else "fixture-account-alpha"
        val html = """<html><body>
            <button id="account" data-testid="account-selector-trigger" onclick="window.enrolled++">Fixture card</button>
            <div class="offerTileGridSectionContainer"><div class="carouselExploreMoreGridContainer">
              <div data-testid="commerce-tile" id="fixture-offer-0" aria-label="1 of 2 Fixture" onclick="window.enrolled++"><svg data-testid="commerce-tile-button"></svg></div>
              <div data-testid="commerce-tile" id="fixture-offer-1" aria-label="2 of 2 Fixture" onclick="window.enrolled++"><svg data-testid="commerce-tile-icon"></svg></div>
            </div></div>
            <div class="carouselOfferTileContainer" id="carousel">
              <div data-testid="commerce-tile" id="carousel_2_fixture-offer-0" aria-label="1 of 3 Fixture" onclick="window.enrolled++"></div>
              <div data-testid="commerce-tile" id="carousel_2_fixture-offer-1" aria-label="2 of 3 Fixture" onclick="window.enrolled++"></div>
            </div>${if (virtual) "<div class='carouselExploreMoreVirtualGridContainer'></div>" else ""}
            <script>
              window.enrolled=0;window.secretReads=0;
              const trap=()=>{window.secretReads++;throw Error('Unexpected private getter');};
              const key='__reactFiber'+'${'$'}'+'fixture';
              window.sourceOffers=Array.from({length:3},(_,i)=>({offerIdentifier:'fixture-offer-'+i,
                offerStatusName:i===0?'NEW':i===1?'ACTIVATED':'UNMAPPED',merchantDetails:{merchantName:'Fixture merchant '+i},
                offerDisplayDetails:{offerHeaderText:'Fixture title '+i,termsAndConditionsText:'<b>Fixture terms</b>'},offerDetails:{offerEndDate:'2026-12-31'}}));
              const props=sourceOffers.map(o=>({moipMerchantOffer:o,accountId:'$sourceAccount'}));
              for(const p of props){Object.defineProperty(p,'onClick',{get:trap});Object.defineProperty(p,'customerOfferSessionTokenIdentifier',{get:trap});}
              for(let i=0;i<2;i++)document.getElementById('fixture-offer-'+i)[key]={memoizedProps:props[i]};
              document.getElementById('carousel')[key]={memoizedProps:{carouselCategoryTitleText:'Fixture',carouselCategoryName:'Fixture',
                sourceRequestComponentName:'OFFERS_HUB_CAROUSELS',children:props.map(p=>({props:p}))}};
              const accounts=[{digitalAccountIdentifier:'fixture-account-alpha'},{digitalAccountIdentifier:'fixture-account-beta'}];
              for(const a of accounts)Object.defineProperty(a,'accountBalance',{get:trap});
              const context={digitalProfileAccounts:accounts};Object.defineProperty(context,'customerECI',{get:trap});
              document.getElementById('account')[key]={dependencies:{firstContext:{memoizedValue:context}}};
            </script></body></html>"""
        activity.scenario.onActivity { host ->
            view = WebView(host)
            view.settings.javaScriptEnabled = true
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { loaded.countDown() }
            }
            host.setContentView(view)
            view.loadDataWithBaseURL(page, html, "text/html", "UTF-8", page)
        }
        assertTrue("Synthetic page loaded", loaded.await(30, TimeUnit.SECONDS))
    }

    private fun evaluate(script: String): String? {
        val done = CountDownLatch(1); var value: String? = null
        activity.scenario.onActivity { view.evaluateJavascript(script) { value = it; done.countDown() } }
        assertTrue("Synthetic callback returned", done.await(10, TimeUnit.SECONDS))
        return value
    }
    private fun assertUntouched() {
        assertEquals("0", evaluate("window.enrolled"))
        assertEquals("0", evaluate("window.secretReads"))
    }
    @After fun close() {
        if (::view.isInitialized) InstrumentationRegistry.getInstrumentation().runOnMainSync { view.destroy() }
    }

    @Test fun readsCompleteUnionAndAccountManifestThroughActualWebViewWithoutMutation() = runBlocking {
        load()
        val reader = ChaseOffersPageReader(view) { 1 }
        val page = requireNotNull(reader.manifest())
        assertTrue(page.data.complete)
        assertTrue(page.data.accountsComplete)
        assertEquals(3, page.data.ids.size)
        assertEquals(2, page.data.accounts.size)
        assertEquals(keys.hash("chase:offers-account", "fixture-account-alpha"), page.account.bindingHash(keys))
        val rows = requireNotNull(reader.rows(page, page.data.ids))
        assertEquals(3, rows.offers(card, keys, true).size)
        assertEquals(1, rows.offers(card, keys, true).count { it.enrollment == OfferEnrollment.ADDED })
        assertTrue(rows.offers(card, keys, false).all { it.enrollment == OfferEnrollment.UNKNOWN })
        assertTrue(rows.offers(card, keys, true).all { it.eligibility == OfferEligibility.UNKNOWN })
        assertUntouched()
    }

    @Test fun unsupportedVirtualLayoutRemainsPartialAndPreservesKnownRows() = runBlocking {
        load(virtual = true)
        val reader = ChaseOffersPageReader(view) { 1 }
        val page = requireNotNull(reader.manifest())
        assertFalse(page.data.complete)
        assertEquals(3, requireNotNull(reader.rows(page, page.data.ids)).rowIds.size)
        assertUntouched()
    }

    @Test fun wrongCardAndOriginRejectWithoutIssuerActions() = runBlocking {
        load(wrongCard = true)
        assertNull(ChaseOffersPageReader(view) { 1 }.manifest())
        assertUntouched()
        activity.scenario.onActivity { view.destroy() }
        load(page = "https://example.com/web/auth/dashboard?accountId=fixture-account-alpha")
        assertNull(ChaseOffersPageReader(view) { 1 }.manifest())
        assertUntouched()
    }

    @Test fun generationAndManifestChangesInvalidateTheRead() = runBlocking {
        load()
        var generation = 1L
        val reader = ChaseOffersPageReader(view) { generation }
        val page = requireNotNull(reader.manifest())
        generation = 2
        assertNull(reader.rows(page, page.data.ids))
        val next = requireNotNull(reader.manifest())
        evaluate("window.sourceOffers[2].offerIdentifier='fixture-new-offer'")
        assertNull(reader.rows(next, next.data.ids))
        assertUntouched()
    }

    @Test fun accountBootstrapWorksWithoutSelectedCardButNeverAdmitsOfferRows() = runBlocking {
        load(page = "https://secure.chase.com/web/auth/dashboard#/dashboard/merchantOffers/offer-hub")
        val reader = ChaseOffersPageReader(view) { 1 }
        val accounts = requireNotNull(reader.accounts())
        assertTrue(accounts.complete)
        assertEquals(2, accounts.accounts.size)
        assertNull(reader.manifest())
        assertUntouched()
    }

    @Test fun unreadablePolicyTextNeverGrantsAddEvidenceOrInvokesGetters() = runBlocking {
        load()
        val reader=ChaseOffersPageReader(view){1}
        val page=requireNotNull(reader.manifest())
        val variants=listOf(
            "{termsAndConditionsText:'Ordinary offer terms',rewardDescriptionText:'x'.repeat(8193)}",
            "{termsAndConditionsText:'Ordinary offer terms',marketingCopyText:'x'.repeat(8193)}",
            "{termsAndConditionsText:'x'.repeat(16385),marketingCopyText:'Ordinary offer terms'}",
            "{termsAndConditionsText:'Ordinary offer terms',marketingCopyText:17}",
            "{termsAndConditionsText:'Ordinary offer terms',get marketingCopyText(){window.secretReads++;return 'Offer limited to one card.'}}",
            "{termsAndConditionsText:'Ordinary offer terms',rewardDescriptionText:'a'.repeat(4100),marketingCopyText:'b'.repeat(4100)}",
            "Object.assign(Object.create({marketingCopyText:'Offer limited to one card.'}),{termsAndConditionsText:'Ordinary offer terms'})",
        )
        val observed=mutableListOf<OfferEnrollment>()
        for(details in variants){
            evaluate("window.sourceOffers[0].offerDisplayDetails=$details;void 0")
            val rows=requireNotNull(reader.rows(page,listOf("fixture-offer-0")))
            assertTrue(requireNotNull(rows.actionWitness("fixture-offer-0")).optBoolean("add"))
            observed+=rows.offers(card,keys,true).single().enrollment
        }
        assertEquals(List(variants.size){OfferEnrollment.UNKNOWN},observed)
        evaluate("window.sourceOffers[0].offerStatusName='ACTIVATED'")
        val contradictory=requireNotNull(reader.rows(page,listOf("fixture-offer-0")))
        assertEquals(OfferEnrollment.UNKNOWN,contradictory.offers(card,keys,true).single().enrollment)
        evaluate("window.sourceOffers[1].offerDisplayDetails={get marketingCopyText(){window.secretReads++;return 'unreadable'}};void 0")
        val added=requireNotNull(reader.rows(page,listOf("fixture-offer-1")))
        assertEquals(OfferEnrollment.ADDED,added.offers(card,keys,true).single().enrollment)
        assertTrue(requireNotNull(added.actionWitness("fixture-offer-1")).optBoolean("check"))
        assertUntouched()
    }
    @Test fun explicitUnreadableDateCannotUseTimestampFallback() = runBlocking {
        load()
        val reader=ChaseOffersPageReader(view){1}
        val page=requireNotNull(reader.manifest())
        evaluate("window.sourceOffers[0].offerDetails={offerEndTimestamp:'2099-12-31T23:59:59Z'}")
        val supported=requireNotNull(reader.rows(page,listOf("fixture-offer-0")))
        assertNotNull(supported.offers(card,keys,true).single().expiryEpochDay)
        assertTrue(requireNotNull(supported.actionWitness("fixture-offer-0")).optBoolean("add"))
        val variants=listOf(
            "{offerEndDate:'x'.repeat(65),offerEndTimestamp:'2099-12-31T23:59:59Z'}",
            "{offerEndDate:17,offerEndTimestamp:'2099-12-31T23:59:59Z'}",
            "{get offerEndDate(){window.secretReads++;return 'invalid'},offerEndTimestamp:'2099-12-31T23:59:59Z'}",
            "Object.assign(Object.create({offerEndDate:'invalid'}),{offerEndTimestamp:'2099-12-31T23:59:59Z'})",
        )
        val refused=mutableListOf<Boolean>()
        for(details in variants){
            evaluate("window.sourceOffers[0].offerDetails=$details;void 0")
            val rows=requireNotNull(reader.rows(page,listOf("fixture-offer-0")))
            val offer=rows.offers(card,keys,true).single()
            assertTrue(requireNotNull(rows.actionWitness("fixture-offer-0")).optBoolean("add"))
            refused+=offer.expiryEpochDay==null && offer.enrollment==OfferEnrollment.UNKNOWN
        }
        assertEquals(List(variants.size){true},refused)
        assertUntouched()
    }
    @Test fun arbitraryAndDuplicateRequestedTargetsAreNotEvaluated() = runBlocking {
        load()
        val reader = ChaseOffersPageReader(view) { 1 }
        val page = requireNotNull(reader.manifest())
        assertNull(reader.rows(page, listOf("unlisted-fixture")))
        assertNull(reader.rows(page, listOf(page.data.ids.first(), page.data.ids.first())))
        assertUntouched()
    }
}
