package com.bendourthe.milestone.sync

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.activity.ComponentActivity
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewAssetLoader
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.db.RoomCardRepository
import com.bendourthe.milestone.data.session.TinkSessionStore
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.BenefitSection
import com.bendourthe.milestone.domain.BenefitsSpec
import com.bendourthe.milestone.domain.CardKey
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.ProgramCategory
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.sync.webview.ActivityWebViewHost
import com.bendourthe.milestone.sync.webview.HeadlessWebViewBalanceSource
import com.bendourthe.milestone.sync.webview.HeadlessWebViewBenefitsSource
import com.bendourthe.milestone.sync.webview.WebViewProfileBackend
import com.google.crypto.tink.Aead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Refreshes a connected fixture account through a hidden WebView inside a visible activity. */
@RunWith(AndroidJUnit4::class)
class HeadlessSyncFixtureTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val testAssets = InstrumentationRegistry.getInstrumentation().context
    private val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(testAssets)).build()
    private val db = Room.inMemoryDatabaseBuilder(app, MileStoneDatabase::class.java).build()
    private val accounts = RoomAccountRepository(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessionFile = File(app.cacheDir, "headless-fixture-sessions.pb").apply { delete() }
    private val sessions = TinkSessionStore(sessionFile, PassThroughAead, scope) {}
    private val scenario = ActivityScenario.launch(ComponentActivity::class.java)

    private val program = Program(
        programId = "fixture",
        displayName = "Fixture Rewards",
        category = ProgramCategory.HOTEL,
        monogram = "FR",
        logoKey = null,
        isPopular = false,
        brandColorArgb = 0xFF336699,
        unitLabel = "pts",
        loginUrl = "https://$HOST/assets/fixtures/login-at-dashboard.html",
        dashboardUrl = "https://$HOST/assets/fixtures/dashboard.html",
        allowedHosts = setOf(HOST),
        identityProviderHosts = emptySet(),
        syncCapability = SyncCapability.Automatic(
            ExtractionSpec.Selector(SelectorStrategy.CSS, ".points-balance", loggedInUrlPattern = Regex("/fixtures/"), loginUrlPattern = Regex("/signin")),
        ),
    )
    private val catalog = object : CatalogRepository {
        override val programs = listOf(program)
        override fun program(programId: String) = programs.firstOrNull { it.programId == programId }
        override fun search(query: String) = programs
    }

    @After
    fun tearDown() {
        scenario.close()
        db.close()
        scope.cancel()
        sessionFile.delete()
    }

    @Test
    fun connectedAccountRefreshesWhileActivityIsVisible() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val manager = SyncManager(
            accounts, sessions, catalog,
            HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) }),
            scope, host = { host },
        )
        accounts.addAccount("fixture", AccountStatus.CONNECTED, 1)
        sessions.markConnected("fixture", 1)

        withTimeout(40_000) { manager.refreshAll(RefreshReason.SCHEDULED).join() }

        val account = accounts.observeAccounts().first().single()
        assertEquals(142_500L, account.balance)
        assertEquals(AccountStatus.CONNECTED, account.status)
        assertTrue(sessions.get("fixture")!!.lastVerifiedEpochMs > 1)
    }

    private suspend fun readSignedOutAccountMarker(marker: Boolean, becomesSignedIn: Boolean = false): com.bendourthe.milestone.domain.SyncResult {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val clicks = java.util.concurrent.atomic.AtomicInteger()
        val url = "https://$HOST/assets/fixtures/account-marker.html"
        val spec = ExtractionSpec.Selector(SelectorStrategy.CSS, ".points-balance", Regex("/account-overview"), Regex("/signin"),
            signedOutSelector = ".ac-account-menu-button-not-logged-in")
        val source = HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { request ->
            if (request.url.path == "/unexpected-sign-in-click") clicks.incrementAndGet()
            val html = """<html><body><input type="search" aria-label="Search flights">
                <header class="${if (marker) "ac-account-menu-button-not-logged-in" else "footer-signin"}">
                <button onclick="location.href='/unexpected-sign-in-click'">Sign in</button></header>
                ${if (becomesSignedIn) "<script>setTimeout(()=>{document.querySelector('header').remove();const p=document.createElement('span');p.className='points-balance';p.textContent='10';document.body.appendChild(p);},500)</script>" else ""}
                </body></html>"""
            WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
        })
        val observed = withTimeout(40_000) {
            source.fetch(program.copy(programId = "aeroplan", loginUrl = url, dashboardUrl = url,
                syncCapability = SyncCapability.Automatic(spec)), host, 10_000, false)
        }
        assertEquals("A session check reports account state without opening a sign-in control", 0, clicks.get())
        return observed
    }

    @Test fun explicitSignedOutAccountMenuRequestsReconnectWithoutClicking() = runBlocking {
        assertEquals(com.bendourthe.milestone.domain.SyncResult.NeedsReconnect, readSignedOutAccountMarker(true))
    }
    @Test fun transientSignedOutMarkerCannotInterruptAValidSession() = runBlocking {
        assertTrue(readSignedOutAccountMarker(true, becomesSignedIn = true) is com.bendourthe.milestone.domain.SyncResult.Success)
    }
    @Test fun genericSignInLinkDoesNotProveTheSessionIsSignedOut() = runBlocking {
        assertEquals(com.bendourthe.milestone.domain.SyncResult.Failure(com.bendourthe.milestone.domain.FailureReason.NeedsAttention),
            readSignedOutAccountMarker(false))
    }

    @Test fun headlessSourceReturnsItsViewForOneDetachedHostDestroy() = runBlocking {
        val destroyed = java.util.concurrent.atomic.AtomicInteger()
        val destroyedWhileAttached = java.util.concurrent.atomic.AtomicInteger()
        lateinit var activity: ComponentActivity
        scenario.onActivity { activity = it }
        val host = object : WebViewHost {
            override suspend fun <T> withAttachedWebView(block: suspend (android.webkit.WebView) -> T): T =
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    val parent = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                    val view = object : android.webkit.WebView(activity) {
                        override fun destroy() {
                            destroyed.incrementAndGet()
                            if (this.parent != null) destroyedWhileAttached.incrementAndGet()
                            super.destroy()
                        }
                    }
                    parent.addView(view, 0, android.widget.FrameLayout.LayoutParams(-1, -1))
                    try { block(view) } finally {
                        parent.removeView(view)
                        view.destroy()
                    }
                }
        }
        val url = "https://$HOST/assets/fixtures/signin-empty.html"
        val source = HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { request ->
            if (request.url.toString() == url)
                WebResourceResponse("text/html", "UTF-8", "<html><body>Fixture sign-in</body></html>".byteInputStream())
            else loader.shouldInterceptRequest(request.url)
        })
        val observed = withTimeout(40_000) {
            source.fetch(program.copy(programId = "ownership-fixture", loginUrl = url, dashboardUrl = url), host, 6_000, false)
        }
        assertEquals(com.bendourthe.milestone.domain.SyncResult.NeedsReconnect, observed)
        assertEquals("The lending host owns native destruction", 1, destroyed.get())
        assertEquals("Detach before native destruction", 0, destroyedWhileAttached.get())
    }

    @Test fun aStandaloneBridgeDetachesBeforeItsSingleNativeDestroy() {
        val destroyed = java.util.concurrent.atomic.AtomicInteger()
        val destroyedWhileAttached = java.util.concurrent.atomic.AtomicInteger()
        scenario.onActivity { activity ->
            val view = object : android.webkit.WebView(activity) {
                override fun destroy() {
                    destroyed.incrementAndGet()
                    if (parent != null) destroyedWhileAttached.incrementAndGet()
                    super.destroy()
                }
            }
            activity.setContentView(view)
            val bridge = com.bendourthe.milestone.sync.webview.LoginBridge(view, program, WebViewProfileBackend())
            try {
                bridge.destroy()
                bridge.destroy()
            } finally {
                // The bridge is the owner in this mode; the activity is closed by tearDown.
                bridge.destroy()
            }
        }
        assertEquals("Bridge destruction is idempotent", 1, destroyed.get())
        assertEquals("Detach before native destruction", 0, destroyedWhileAttached.get())
    }

    @Test fun aSlowInitialLoginDocumentReceivesOnlyRemainingReadTime() = runBlocking {
        val configuredTimeout = kotlinx.coroutines.CompletableDeferred<Long>()
        val host = object : WebViewHost {
            override suspend fun <T> withAttachedWebView(block: suspend (android.webkit.WebView) -> T): T =
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    lateinit var view: android.webkit.WebView
                    lateinit var parent: android.view.ViewGroup
                    scenario.onActivity { owner ->
                        parent = owner.findViewById(android.R.id.content)
                        view = object : android.webkit.WebView(owner) {
                            private var observing = false
                            override fun loadUrl(url: String) {
                                if (!observing) {
                                    observing = true
                                    val origins = setOf("https://$HOST")
                                    androidx.webkit.WebViewCompat.addWebMessageListener(this, "FixtureBudget", origins) { _, message, _, mainFrame, _ ->
                                        if (mainFrame) message.data?.toLongOrNull()?.takeIf { it in 1L..30_000L }?.let { configuredTimeout.complete(it) }
                                    }
                                    // Ordered after the production document-start script, before any reply task.
                                    androidx.webkit.WebViewCompat.addDocumentStartJavaScript(this, """(function(){
                                        var receive=window.MileStoneBridge.onmessage;
                                        window.MileStoneBridge.onmessage=function(event){
                                            var config;try{config=JSON.parse(event.data)}catch(_){}
                                            if(config&&Number.isInteger(config.timeoutMs))FixtureBudget.postMessage(String(config.timeoutMs));
                                            return receive.call(this,event);
                                        };
                                    })()""", origins)
                                }
                                super.loadUrl(url)
                            }
                        }
                        parent.addView(view, 0, android.widget.FrameLayout.LayoutParams(-1, -1))
                    }
                    try { block(view) } finally { parent.removeView(view); view.destroy() }
                }
        }
        val url = "https://$HOST/assets/fixtures/signin-empty.html"
        val source = HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { request ->
            if (request.url.toString() == url) {
                Thread.sleep(4_000)
                WebResourceResponse("text/html", "UTF-8", "<html><body>Fixture sign-in</body></html>".byteInputStream())
            } else loader.shouldInterceptRequest(request.url)
        })
        // Observe the six-second read contract without timing cold native setup/cleanup against it.
        val (observed, pageBudget) = withTimeout(40_000) {
            source.fetch(program.copy(programId = "deadline-fixture", loginUrl = url, dashboardUrl = url), host, 6_000, false) to
                configuredTimeout.await()
        }
        assertEquals(com.bendourthe.milestone.domain.SyncResult.NeedsReconnect, observed)
        assertEquals("Four seconds of loading consume the read budget and its existing native margin", 1L, pageBudget)
    }

    /** A manager whose benefits read goes through [intercept], over the synthetic Rewards, activity, and view-all pages. */
    private fun benefitsManager(host: WebViewHost, intercept: (WebResourceRequest) -> WebResourceResponse?): Pair<SyncManager, RoomCardRepository> {
        val spec = BenefitsSpec(
            entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html",
            host = HOST,
            paths = setOf("/assets/fixtures"),
            selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']",
                "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity",
                "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all",
            ),
        )
        val withBenefits = program.copy(benefits = spec)
        val cards = RoomCardRepository(db)
        val manager = SyncManager(
            accounts, sessions,
            object : CatalogRepository {
                override val programs = listOf(withBenefits)
                override fun program(programId: String) = programs.firstOrNull { it.programId == programId }
                override fun search(query: String) = programs
            },
            HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = intercept),
            scope, host = { host },
            benefitsSource = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = intercept),
            cards = cards,
        )
        return manager to cards
    }

    private suspend fun storedAfter(cards: RoomCardRepository, afterEpochMs: Long) = withTimeout(120_000) {
        cards.observeCards("fixture").first { list -> list.size == 3 && list.all { (it.benefitsReadEpochMs ?: 0) > afterEpochMs } }
    }

    private suspend fun sections(cards: RoomCardRepository, digits: String) =
        cards.observeBenefits(CardKey("fixture", digits)).first().groupingBy { if (it.section == BenefitSection.LISTED) "listed" else "trackers" }.eachCount()

    @Test
    fun amexAdapterSelectedCardReadsOnlyThatCardsBenefitsAndProductMetadata() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val spec = BenefitsSpec(entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html", host = HOST,
            paths = setOf("/assets/fixtures"), selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']", "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity", "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all"))
        val readingCards = mutableListOf<CardKey>()
        val source = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) },
            onCardReading = { key, _ -> readingCards += key })
        val inventory = source.readInventory(program.copy(benefits = spec), host, 120_000)
        assertEquals(null, inventory.stop)
        assertTrue(inventory.cards?.complete == true)
        assertEquals(3, inventory.cards?.cards?.size)
        assertTrue(inventory.benefits.isEmpty())
        assertTrue(readingCards.isEmpty())
        val read = source.readCard(program.copy(benefits = spec), host, 120_000, CardKey("fixture", "42005"), emptySet())
        assertEquals(null, read.stop)
        assertEquals(setOf("42005"), read.benefits.keys)
        assertTrue(readingCards.isNotEmpty())
        assertEquals(setOf(CardKey("fixture", "42005")), readingCards.toSet())
        assertEquals(listOf("42005"), read.cards?.cards?.map { it.lastDigits })
        assertTrue(read.cards?.complete == true)
        assertEquals("Fixture Hotel Card", read.cards?.cards?.single()?.name)
        assertEquals(8, read.benefits.getValue("42005").size)
    }

    @Test
    fun theTermsPageIsReadOnceAfterEveryCardsProgress() = runBlocking {
        val log = java.io.File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "terms-test.log").apply { delete() }
        com.bendourthe.milestone.DiagnosticLog.init(log)
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val spec = BenefitsSpec(entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html", host = HOST,
            paths = setOf("/assets/fixtures", "/card-benefits/terms"), selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']", "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity", "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all"))
        val termsLoads = java.util.concurrent.atomic.AtomicInteger()
        val source = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = { request ->
            if (request.url.path == "/card-benefits/terms/fixture-product") {
                termsLoads.incrementAndGet()
                loader.shouldInterceptRequest(android.net.Uri.parse("https://$HOST/assets/fixtures/benefit-terms.html"))
            } else loader.shouldInterceptRequest(request.url)
        })
        val read = source.read(program.copy(benefits = spec), host, com.bendourthe.milestone.sync.extract.BenefitsReadBudget.totalMs(3),
            termsWanted = setOf("71008", "42005"))
        assertEquals(null, read.stop)
        assertEquals(setOf("71008", "42005", "33006"), read.benefits.keys)
        assertEquals("Both wanted cards share the product's one terms page", setOf("71008", "42005"), read.terms.keys)
        assertEquals(setOf("hotel", "airline fee"), read.terms.getValue("71008").keys)
        assertFalse(read.terms.getValue("71008").values.any { "71008" in it })
        assertEquals(1, termsLoads.get())
        delay(1_000)
        val lines = log.readLines()
        val lastCard = lines.indexOfLast { " benefits card: " in it }
        val termsPage = lines.indexOfFirst { " benefits terms page: " in it }
        assertTrue("The terms page comes after every card's progress: $lines", lastCard in 0 until termsPage)
        assertEquals(3, lines.count { " benefits card: " in it })

        termsLoads.set(0)
        val skipped = source.read(program.copy(benefits = spec), host, com.bendourthe.milestone.sync.extract.BenefitsReadBudget.totalMs(3))
        assertTrue("A read that wants no terms opens no terms page", skipped.terms.isEmpty() && termsLoads.get() == 0)
    }

    @Test
    fun aTermsAddressThatLandsOnABenefitsPageEndsTheTermsTierWithoutReadingAgain() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val spec = BenefitsSpec(entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html", host = HOST,
            paths = setOf("/assets/fixtures", "/card-benefits/terms"), selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']", "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity", "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all"))
        val termsLoads = java.util.concurrent.atomic.AtomicInteger()
        val source = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = { request ->
            if (request.url.path == "/card-benefits/terms/fixture-product") {
                termsLoads.incrementAndGet()
                // The terms address serves a benefits list, as a redirect to View all would.
                loader.shouldInterceptRequest(android.net.Uri.parse("https://$HOST/assets/fixtures/benefits-view-all.html"))
            } else loader.shouldInterceptRequest(request.url)
        })
        val read = source.read(program.copy(benefits = spec), host, com.bendourthe.milestone.sync.extract.BenefitsReadBudget.totalMs(3),
            termsWanted = setOf("71008", "42005"))
        assertEquals(null, read.stop)
        assertEquals(setOf("71008", "42005", "33006"), read.benefits.keys)
        assertTrue("No terms come from a benefits page", read.terms.isEmpty())
        assertEquals("The terms address is opened once, never again from the page it led to", 1, termsLoads.get())
    }

    @Test
    fun aSizedThreeCardReadOpensEachCardsSecondPageAndLogsCountOnlyCoverage() = runBlocking {
        val log = java.io.File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "coverage-test.log").apply { delete() }
        com.bendourthe.milestone.DiagnosticLog.init(log)
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val spec = BenefitsSpec(entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html", host = HOST,
            paths = setOf("/assets/fixtures"), selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']", "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity", "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all"))
        val source = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) })
        val read = source.read(program.copy(benefits = spec), host, com.bendourthe.milestone.sync.extract.BenefitsReadBudget.totalMs(3))
        assertEquals(null, read.stop)
        assertEquals(setOf("71008", "42005", "33006"), read.benefits.keys)
        delay(1_000)
        val coverage = log.readLines().filter { " coverage: " in it }.map { it.substringAfter("MileStoneBenefits: ") }
        assertEquals("one coverage line per card: $coverage", 3, coverage.size)
        coverage.forEach { line ->
            assertTrue(line, Regex("^fixture coverage:( [a-zA-Z]+=([0-9]+|[A-Z_]+))+$").matches(line))
            assertFalse("a card number reached the log: $line", listOf("71008", "42005", "33006").any { it in line })
        }
        // The first card reads its activity page; no card's second page was cut.
        assertTrue(coverage.toString(), coverage.first().endsWith("second=ACTIVITY secondOutcome=READ"))
        assertTrue(coverage.toString(), coverage.none { "CUT_BY_BUDGET" in it })
    }

    private suspend fun readStandaloneCardSwitch(wrongCard: Boolean = false, rewardsLink: Boolean = false,
        wrongRevisit: Boolean = false, budgetMs: Long = 120_000, stallRevisit: Boolean = false,
        onRevisitAttempt: () -> Unit = {}): Pair<BenefitsRead, List<RefreshDetail>> {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val spec = BenefitsSpec(entryUrl = "https://$HOST/assets/fixtures/benefits-rewards.html", host = HOST,
            paths = setOf("/assets/fixtures"), selectors = StaticCatalogRepository.AMEX_BENEFITS.selectors + mapOf(
                "activityLink" to "a[href*='benefits-activity']", "viewAllLink" to "a[href*='benefits-view-all']",
                "activityPath" to "/assets/fixtures/benefits-activity", "rewardsPath" to "/assets/fixtures/benefits-",
                "viewAllPath" to "/assets/fixtures/benefits-view-all"))
        val progress = mutableListOf<com.bendourthe.milestone.sync.RefreshDetail>()
        val source = HeadlessWebViewBenefitsSource(WebViewProfileBackend(), interceptor = { request ->
            val response = if (request.url.path == "/assets/fixtures/revisit-observed") {
                onRevisitAttempt()
                WebResourceResponse("text/plain", "utf-8", "ok".byteInputStream())
            } else loader.shouldInterceptRequest(request.url)
            if (request.url.path == "/assets/fixtures/benefits-rewards.html" && response != null) {
                val html = response.data.bufferedReader().use { it.readText() }
                    .replace("benefits-rewards-2.html", "benefits-view-all.html?card=" + if (wrongCard) "33006" else "42005")
                WebResourceResponse("text/html", "utf-8", html.byteInputStream())
            } else if (wrongRevisit && request.url.path == "/assets/fixtures/benefits-rewards-3.html" && response != null) {
                val html = response.data.bufferedReader().use { it.readText() }.replace("42005", "52005")
                WebResourceResponse("text/html", "utf-8", html.byteInputStream())
            } else if (rewardsLink && request.url.path == "/assets/fixtures/benefits-view-all.html" && response != null) {
                val html = response.data.bufferedReader().use { it.readText() }.replace("</body>",
                    "<a href='https://$HOST/assets/fixtures/benefits-rewards-${if (wrongRevisit) 3 else 2}.html' " +
                        (if (stallRevisit) "onclick=\"fetch('/assets/fixtures/revisit-observed');return false;\"" else "") + ">Rewards</a></body>")
                WebResourceResponse("text/html", "utf-8", html.byteInputStream())
            } else response
        }, onReadProgress = { _, _, _, detail -> progress += detail })
        val read = source.read(program.copy(benefits = spec), host, budgetMs)
        return read to progress
    }

    @Test fun aCardSwitchLandingDirectlyOnItsListDoesNotStarveLaterCards() = runBlocking {
        val (read, progress) = readStandaloneCardSwitch()
        assertEquals(null, read.stop)
        assertTrue(read.failed.isEmpty())
        assertEquals(setOf("71008", "42005", "33006"), read.benefits.keys)
        assertEquals(setOf(BenefitSection.LISTED), read.sections["42005"])
        assertTrue(read.benefits.getValue("42005").all { it.section == BenefitSection.LISTED })
        assertTrue(progress.any { it.step == RefreshStep.CARDS_FOUND && it.current == 3 })
        assertTrue(progress.any { it.current == 3 && it.total == 3 })
        assertTrue(progress.any { it.step == RefreshStep.CARD_READ && it.current == 1 })
        assertTrue(progress.any { it.step == RefreshStep.CARD_PARTIAL && it.current == 2 })
        assertFalse(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
    }

    @Test fun aStandaloneListRevisitsItsExistingRewardsLinkAndReadsTrackers() = runBlocking {
        val (read, progress) = readStandaloneCardSwitch(rewardsLink = true)
        assertEquals(null, read.stop)
        assertTrue(read.failed.isEmpty())
        assertEquals(BenefitsRead.ALL_SECTIONS, read.sections["42005"])
        assertEquals(4, read.benefits.getValue("42005").count { it.section != BenefitSection.LISTED })
        assertEquals(4, read.benefits.getValue("42005").count { it.section == BenefitSection.LISTED })
        assertTrue(progress.any { it.step == RefreshStep.READING_TRACKERS && it.current == 2 })
        assertTrue(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
        assertEquals(setOf("71008", "42005", "33006"), read.benefits.keys)
    }

    @Test fun aRewardsRevisitWithoutTheRequestedCardKeepsListAndContinues() = runBlocking {
        val (read, progress) = readStandaloneCardSwitch(rewardsLink = true, wrongRevisit = true)
        assertEquals(null, read.stop)
        assertTrue(read.failed.isEmpty())
        assertEquals(BenefitsRead.LIST_SECTIONS, read.sections["42005"])
        assertTrue(read.benefits.getValue("42005").all { it.section == BenefitSection.LISTED })
        assertTrue(read.benefits.containsKey("33006"))
        assertFalse(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
        assertTrue(progress.any { it.step == RefreshStep.CARD_PARTIAL && it.current == 2 })
    }

    @Test fun insufficientSecondPageBudgetSkipsTrackerRevisitAndKeepsLaterCards() = runBlocking {
        val (read, progress) = readStandaloneCardSwitch(rewardsLink = true, budgetMs = 70_000)
        assertEquals(null, read.stop)
        assertEquals(BenefitsRead.LIST_SECTIONS, read.sections["42005"])
        assertTrue(read.benefits.containsKey("33006"))
        assertFalse(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
        assertTrue(progress.any { it.step == RefreshStep.CARD_PARTIAL && it.current == 2 })
    }

    @Test fun aNonNavigatingRewardsLinkIsTriedOnceThenContinuesWithPartialData() = runBlocking {
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        val (read, progress) = readStandaloneCardSwitch(rewardsLink = true, stallRevisit = true,
            onRevisitAttempt = { attempts.incrementAndGet() })
        assertEquals(1, attempts.get())
        assertEquals(null, read.stop)
        assertEquals(BenefitsRead.LIST_SECTIONS, read.sections["42005"])
        assertTrue(read.benefits.containsKey("33006"))
        assertTrue(progress.any { it.step == RefreshStep.CARD_PARTIAL && it.current == 2 })
        assertFalse(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
    }

    @Test fun aRejectedStandaloneCardStillAllowsLaterCardsWithoutSuccessFeedback() = runBlocking {
        val (read, progress) = readStandaloneCardSwitch(wrongCard = true)
        assertEquals(null, read.stop)
        assertEquals(setOf("42005"), read.failed)
        assertEquals(setOf("71008", "33006"), read.benefits.keys)
        assertFalse(read.sections.containsKey("42005"))
        assertTrue(progress.any { it.step == RefreshStep.CARD_NOT_READ && it.current == 2 })
        assertFalse(progress.any { it.step == RefreshStep.CARD_READ && it.current == 2 })
    }

    @Test
    fun aRefreshStoresTheBalanceThenEveryCardsBenefits() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val (manager, cards) = benefitsManager(host) { loader.shouldInterceptRequest(it.url) }
        accounts.addAccount("fixture", AccountStatus.CONNECTED, 1)
        sessions.markConnected("fixture", 1)

        withTimeout(40_000) { manager.refreshAll(RefreshReason.SCHEDULED).join() }
        assertEquals(142_500L, accounts.observeAccounts().first().single().balance)

        val stored = storedAfter(cards, 0)
        assertEquals(
            listOf("71008" to "Fixture Platinum Card", "42005" to "Fixture Hotel Card", "33006" to "Fixture Basic Card"),
            stored.map { it.lastDigits to it.name },
        )
        assertEquals(mapOf("trackers" to 4, "listed" to 3), sections(cards, "71008"))
        // The Hotel and Basic cards have no activity page: their Rewards trackers and their view-all lists are stored together.
        assertEquals(mapOf("trackers" to 4, "listed" to 4), sections(cards, "42005"))
        // The Basic card's Rewards page settles empty; its list page shows one tracker, so that page's tracker is kept
        // (ADR-0008, 2026-12-13: the card's page with the most trackers wins).
        assertEquals(mapOf("trackers" to 1, "listed" to 4), sections(cards, "33006"))
    }

    @Test
    fun aFailingViewAllPageKeepsTheStoredListWhileTheTrackersUpdate() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        var failViewAll = false
        val (manager, cards) = benefitsManager(host) { request ->
            if (failViewAll && request.url.path.orEmpty().contains("benefits-view-all")) {
                WebResourceResponse("text/html", "utf-8", 500, "Server Error", emptyMap(), "".byteInputStream())
            } else {
                loader.shouldInterceptRequest(request.url)
            }
        }
        accounts.addAccount("fixture", AccountStatus.CONNECTED, 1)
        sessions.markConnected("fixture", 1)

        withTimeout(40_000) { manager.refreshAll(RefreshReason.SCHEDULED).join() }
        val firstRead = storedAfter(cards, 0).maxOf { it.benefitsReadEpochMs!! }
        assertEquals(mapOf("trackers" to 4, "listed" to 4), sections(cards, "42005"))

        failViewAll = true
        // The first read's job ends just after its last write; a refresh while it still runs would start no second read.
        delay(2_000)
        // One scheduled run per period (ADR-0013), so the second read is an explicit Benefits refresh. It signs in
        // first, then waits on the failing view-all page until its budget ends, so it needs more than 40 s here.
        withTimeout(90_000) { manager.refreshPage(RefreshPage.BENEFITS).join() }
        storedAfter(cards, firstRead)
        // The second read reached only the Rewards page: the trackers were replaced, the list from the first read stays.
        assertEquals(mapOf("trackers" to 4, "listed" to 4), sections(cards, "42005"))
        assertEquals(mapOf("listed" to 4), sections(cards, "33006"))
    }

    private object PassThroughAead : Aead {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray) = ciphertext
    }

    private companion object {
        const val HOST = "appassets.androidplatform.net"
    }
    @Test fun startupOffersOffStillReadsTheFixtureBalanceAndAllowsConfirmedManualOffers() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val chase = program.copy(programId = "chase")
        val fixtureCatalog = object : CatalogRepository {
            override val programs = listOf(chase)
            override fun program(programId: String) = programs.firstOrNull { it.programId == programId }
            override fun search(query: String) = programs
        }
        val offerReads = java.util.concurrent.atomic.AtomicInteger()
        val actionPasses = java.util.concurrent.atomic.AtomicInteger()
        val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val manager = SyncManager(accounts, sessions, fixtureCatalog,
            HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) }),
            refreshScope, host = { host }, cards = RoomCardRepository(db),
            offersSource = { _, _, _ -> offerReads.incrementAndGet(); Unit },
            offersAutomation = object : OffersAutomation {
                override fun enabled(program: Program, host: WebViewHost) = true
                override suspend fun run(program: Program, host: WebViewHost, budgetMs: Long) { actionPasses.incrementAndGet() }
            })
        try {
            accounts.addAccount("chase", AccountStatus.CONNECTED, 1)
            sessions.markConnected("chase", 1)
            withTimeout(40_000) { manager.refreshAll(RefreshReason.SCHEDULED, includeOffers = false).join() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val saved = accounts.observeAccounts().first().single()
            assertEquals(AccountStatus.CONNECTED, saved.status)
            assertTrue("The actual WebView read must update the stored account", saved.lastUpdatedEpochMs != null)
            assertEquals("Startup-off must not reach the Offers source", 0, offerReads.get())
            assertEquals("Startup-off must not reach the action runner", 0, actionPasses.get())
            // Each page refreshes only its own work (ADR-0013): the explicit Offers refresh reaches the Offers source.
            withTimeout(40_000) { manager.refreshPage(RefreshPage.OFFERS).join() }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals("An explicit Offers refresh reaches its Offers work", 1, offerReads.get())
            assertEquals(1, actionPasses.get())
            assertTrue(manager.refreshingPages.value.isEmpty())
        } finally { refreshScope.cancel() }
    }

    @Test fun freshStartupDoesNotLoadTheIssuerButExplicitRefreshStillWorks() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val manager = SyncManager(accounts, sessions, catalog,
            HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = {
                if (it.isForMainFrame) requests.incrementAndGet()
                loader.shouldInterceptRequest(it.url)
            }), scope, host = { host }, scheduledBefore = { it - 60_000 })
        accounts.addAccount("fixture", AccountStatus.CONNECTED, 1)
        accounts.applySyncResult("fixture", com.bendourthe.milestone.domain.SyncResult.Success(142_500), System.currentTimeMillis())
        sessions.markConnected("fixture", 1)
        withTimeout(40_000) { manager.refreshAll(RefreshReason.SCHEDULED).join() }
        assertEquals(0, requests.get())
        withTimeout(40_000) { manager.refresh("fixture", RefreshReason.MANUAL).join() }
        assertTrue(requests.get() > 0)
        assertEquals(AccountStatus.CONNECTED, accounts.observeAccounts().first().single().status)
    }

    @Test fun anIssuerNetworkFailureDoesNotRequestSavedCredentialsOrReloadTheWholeAttempt() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val requests = java.util.concurrent.atomic.AtomicInteger()
        val credentialPlans = java.util.concurrent.atomic.AtomicInteger()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val source = HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = {
                if (it.isForMainFrame) requests.incrementAndGet()
                WebResourceResponse("text/html", "utf-8", 503, "Unavailable", emptyMap(),
                    "<html><body>Fixture unavailable</body></html>".byteInputStream())
            }, autoSignIn = { _, _ ->
                credentialPlans.incrementAndGet()
                com.bendourthe.milestone.sync.webview.AutoSignInSupport.NONE
            })
        val manager = SyncManager(accounts, sessions, catalog, BalanceSource { program, viewHost, budget, signIn ->
            reads.incrementAndGet()
            source.fetch(program, viewHost, budget, signIn)
        }, scope, host = { host }, canSignInAutomatically = { true })
        accounts.addAccount("fixture", AccountStatus.CONNECTED, 1)
        sessions.markConnected("fixture", 1)
        withTimeout(40_000) { manager.refreshAll(RefreshReason.MANUAL).join() }
        // The existing same-view 5xx recovery reloads once; the whole refresh is not restarted.
        assertEquals(2, requests.get())
        assertEquals(1, reads.get())
        assertEquals(0, credentialPlans.get())
        // Android may deliver a generic transport error before the HTTP-code callback.
        assertTrue(accounts.observeAccounts().first().single().lastError is com.bendourthe.milestone.domain.FailureReason.Network)
    }

    @Test fun hyattSavedSignInUsesThePublishedPasswordRouteAndReturnsToItsDashboard() = runBlocking {
        lateinit var host: WebViewHost
        scenario.onActivity { host = ActivityWebViewHost(it) }
        val liveProgram = StaticCatalogRepository().program("hyatt")!!
        val fixtureProgram = liveProgram.copy(syncCapability = SyncCapability.Automatic(
            ExtractionSpec.Selector(SelectorStrategy.CSS, ".points-balance", Regex("/profile/"), Regex("/member/sign-in"))))
        val paths = java.util.Collections.synchronizedList(mutableListOf<String>())
        val credentials = java.util.concurrent.atomic.AtomicInteger()
        val source = HeadlessWebViewBalanceSource(WebViewProfileBackend(), interceptor = { request ->
            val path = request.url.path.orEmpty()
            if (request.isForMainFrame) paths += path
            when (path) {
                "/en-US/member/sign-in/traditional" -> WebResourceResponse("text/html", "utf-8", testAssets.assets.open("fixtures/hyatt-traditional-sign-in.html"))
                "/profile/en-US/account-overview" -> WebResourceResponse("text/html", "utf-8", "<div class='points-balance'>142,500</div>".byteInputStream())
                else -> WebResourceResponse("text/html", "utf-8", "<div>Unexpected fixture path</div>".byteInputStream())
            }
        }, autoSignIn = { _, _ ->
            com.bendourthe.milestone.sync.webview.AutoSignInSupport(
                com.bendourthe.milestone.sync.webview.AutoSignInPlan(true, false),
                credentials = { credentials.incrementAndGet(); com.bendourthe.milestone.data.credentials.Credentials("fixture-member", "fixture-password", "Fixture") },
                awaitCode = { error("This fixture requires no verification code") })
        })
        val result = withTimeout(40_000) { source.fetch(fixtureProgram, host, 30_000, signIn = true) }
        assertEquals(com.bendourthe.milestone.domain.SyncResult.Success(142_500), result)
        assertEquals(listOf("/en-US/member/sign-in/traditional", "/profile/en-US/account-overview"), paths.toList())
        assertEquals(1, credentials.get())
    }

}
