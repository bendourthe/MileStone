package com.bendourthe.milestone.sync

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewAssetLoader
import com.bendourthe.milestone.data.RoomAccountRepository
import com.bendourthe.milestone.data.db.MileStoneDatabase
import com.bendourthe.milestone.data.session.TinkSessionStore
import com.bendourthe.milestone.domain.AccountStatus
import com.bendourthe.milestone.domain.CatalogRepository
import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.FailureReason
import com.bendourthe.milestone.domain.Program
import com.bendourthe.milestone.domain.ProgramCategory
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.SyncResult
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import com.bendourthe.milestone.sync.extract.SignInStop
import com.bendourthe.milestone.data.credentials.Credentials
import com.bendourthe.milestone.sync.webview.ActivityWebViewHost
import com.bendourthe.milestone.sync.webview.AutoSignInPlan
import com.bendourthe.milestone.sync.webview.AutoSignInSupport
import com.bendourthe.milestone.sync.webview.LoginBridge
import com.bendourthe.milestone.sync.webview.WebViewProfileBackend
import com.google.crypto.tink.Aead
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Drives the real bridge and extraction script against synthetic pages served on an allowlisted host. */
@RunWith(AndroidJUnit4::class)
class BridgeFixtureTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val testAssets = InstrumentationRegistry.getInstrumentation().context
    private val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(testAssets)).build()
    private val db = Room.inMemoryDatabaseBuilder(app, MileStoneDatabase::class.java).build()
    private val accounts = RoomAccountRepository(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessionFile = File(app.cacheDir, "bridge-fixture-sessions.pb").apply { delete() }
    private val sessions = TinkSessionStore(sessionFile, PassThroughAead, scope) {}
    private val noCatalog = object : CatalogRepository {
        override val programs = emptyList<Program>()
        override fun program(programId: String): Program? = null
        override fun search(query: String) = emptyList<Program>()
    }
    private val syncManager = SyncManager(accounts, sessions, noCatalog, { _, _, _, _ -> SyncResult.Unsupported }, scope, host = { null })
    private val scenario = ActivityScenario.launch(ComponentActivity::class.java)
    private var bridge: LoginBridge? = null

    @After
    fun tearDown() {
        scenario.onActivity { bridge?.destroy() }
        scenario.close()
        db.close()
        scope.cancel()
        sessionFile.delete()
    }

    private fun fixtureProgram(page: String, dashboard: String = "dashboard.html", reveal: String? = null, textKeywords: Set<String> = emptySet(), checkSessionAtLogin: Boolean = false) = Program(
        programId = "fixture",
        displayName = "Fixture Rewards",
        category = ProgramCategory.HOTEL,
        monogram = "FR",
        logoKey = null,
        isPopular = false,
        brandColorArgb = 0xFF336699,
        unitLabel = "pts",
        loginUrl = "https://$HOST/assets/fixtures/$page",
        dashboardUrl = "https://$HOST/assets/fixtures/$dashboard",
        allowedHosts = setOf(HOST),
        identityProviderHosts = emptySet(),
        syncCapability = SyncCapability.Automatic(
            ExtractionSpec.Selector(SelectorStrategy.CSS, ".points-balance", loggedInUrlPattern = Regex("/fixtures/"), loginUrlPattern = Regex("/signin"), revealSelector = reveal, checkSessionAtLogin = checkSessionAtLogin),
        ),
        textKeywords = textKeywords,
    )

    private fun open(
        page: String,
        headless: Boolean = false,
        autoSignIn: AutoSignInSupport = AutoSignInSupport.NONE,
        serve: (WebResourceRequest) -> WebResourceResponse? = { loader.shouldInterceptRequest(it.url) },
        login: String = page,
        scriptTimeoutMs: Long = BridgeProtocol.DEFAULT_TIMEOUT_MS,
        reveal: String? = null,
        textKeywords: Set<String> = emptySet(),
        programId: String = "fixture",
        checkSessionAtLogin: Boolean = false,
        approvalAllowed: Boolean = false,
        approvalWaitMs: Long = com.bendourthe.milestone.sync.webview.APPROVAL_WAIT_MS,
    ): LoginBridge {
        lateinit var created: LoginBridge
        scenario.onActivity { activity ->
            created = LoginBridge(
                WebView(activity), fixtureProgram(login, dashboard = if (headless) page else "dashboard.html", reveal, textKeywords, checkSessionAtLogin).copy(programId = programId), WebViewProfileBackend(), serve,
                headless = headless, scriptTimeoutMs = scriptTimeoutMs, autoSignIn = autoSignIn,
                approvalAllowedNow = { approvalAllowed }, approvalWaitMs = approvalWaitMs,
            )
            activity.setContentView(created.webView)
            created.start()
        }
        bridge = created
        return created
    }

    private fun firstEvent(page: String): BridgeEvent = runBlocking { withTimeout(15_000) { open(page).events.first() } }

    @Test
    fun dashboardFixtureCreatesConnectedAccount() = runBlocking {
        val event = firstEvent("dashboard.html")
        assertEquals(BridgeEvent.Extracted(142_500), event)
        assertEquals(SyncResult.Success(142_500), syncManager.applyInteractive("fixture", SyncResult.Success((event as BridgeEvent.Extracted).balance)))
        val account = accounts.observeAccounts().first().single()
        assertEquals(142_500L, account.balance)
        assertEquals(AccountStatus.CONNECTED, account.status)
    }

    @Test
    fun forgedMessageFromSubframeIsIgnored() = runBlocking {
        val event = withTimeoutOrNull(6_000) { open("forged.html").events.first() }
        assertNull(event)
    }

    @Test
    fun twoMatchesAreAmbiguous() {
        assertEquals(BridgeEvent.Failed(FailureReason.SelectorAmbiguous), firstEvent("ambiguous.html"))
    }

    @Test
    fun passwordFieldAtDashboardUrlRequiresLogin() {
        assertEquals(BridgeEvent.LoginRequired, firstEvent("login-at-dashboard.html"))
    }

    @Test
    fun aMomentaryServerErrorOnTheBalancePageIsLoadedOnceMore() = runBlocking {
        var balancePageLoads = 0
        val event = withTimeout(20_000) {
            open("dashboard.html", headless = true, serve = { request ->
                if (request.isForMainFrame && request.url.path.orEmpty().endsWith("/dashboard.html") && balancePageLoads++ == 0) {
                    WebResourceResponse("text/html", "utf-8", 500, "Internal Server Error", emptyMap(), "".byteInputStream())
                } else {
                    loader.shouldInterceptRequest(request.url)
                }
            }).events.first()
        }
        assertEquals(BridgeEvent.Extracted(142_500), event)
        assertEquals(2, balancePageLoads)
    }

    @Test
    fun aZeroShownWhileTheAccountLoadsIsNotReadAsTheBalance() = runBlocking {
        val event = withTimeout(20_000) { open("zero-then-balance.html", headless = true).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun externalFormSubmitWinsOverUnrelatedHeaderSignIn() = runBlocking {
        val event = withTimeout(30_000) { open("external-submit.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test fun manualSignInLeavesThePasswordFormForTheOwner() = runBlocking {
        var lookups = 0
        val support = AutoSignInSupport(AutoSignInPlan(true, false),
            credentials = { lookups++; Credentials("fixture", "fixture-password", "") }, awaitCode = { null })
        val event = withTimeout(20_000) {
            open("external-submit.html", autoSignIn = support.forManualSignIn()).events.first()
        }
        assertEquals(BridgeEvent.LoginRequired, event)
        assertEquals(0, lookups)
    }

    @Test fun manualSignInKeepsTheExistingAuthorizedTextCodeFlow() = runBlocking {
        val support = AutoSignInSupport(AutoSignInPlan(true, true),
            credentials = { error("Manual sign-in must not read the saved password") }, awaitCode = { "123456" })
        val event = withTimeout(20_000) {
            open("resumed-code.html", autoSignIn = support.forManualSignIn(), textKeywords = setOf("fixture")).events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun submissionDiagnosticsExposeOnlyStructuralCounts() = runBlocking {
        val opened = open("submit-shape.html")
        assertEquals(BridgeEvent.LoginRequired, withTimeout(15_000) { opened.events.first() })
        val observed = kotlinx.coroutines.CompletableDeferred<String>()
        scenario.onActivity { opened.inspectSubmissionShape { observed.complete(it) } }
        assertEquals("\"1,1,1,1,1,1,1,1,1,1\"", withTimeout(5_000) { observed.await() })
    }

    @Test
    fun anEmailFirstSignInGetsTheEmailThenThePasswordAndReadsTheBalance() = runBlocking {
        val saved = AutoSignInSupport(
            AutoSignInPlan(canFill = true, readTexts = false),
            credentials = { Credentials("owner@example.test", "fixture-password", "") },
            awaitCode = { null },
        )
        val event = withTimeout(30_000) { open("identity-first.html", headless = true, autoSignIn = saved).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun anEmailedLinkSignInTakesThePasswordRouteAndFillsEmailPasswordAndLastName() = runBlocking {
        val saved = AutoSignInSupport(
            AutoSignInPlan(canFill = true, readTexts = false),
            credentials = { Credentials("owner@example.test", "fixture-password", "Fixture") },
            awaitCode = { null },
        )
        val event = withTimeout(30_000) { open("password-route.html", headless = true, autoSignIn = saved).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test fun semanticTextTypesFillMembershipPasswordAndSurname() = runBlocking {
        val support = AutoSignInSupport(AutoSignInPlan(true, false),
            credentials = { Credentials("fixture-member", "fixture-password", "Fixture") }, awaitCode = { null })
        val event = withTimeout(15_000) { open("semantic-text-sign-in.html", headless = true,
            autoSignIn = support, scriptTimeoutMs = 8_000).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun anUnansweredPasswordSubmitStopsWithoutAPasswordReplay() = runBlocking {
        val event = withTimeout(40_000) { open("ignored-first-press.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED), event)
        val submissions = CompletableDeferred<String>()
        scenario.onActivity { bridge!!.webView.evaluateJavascript("presses") { submissions.complete(it) } }
        assertEquals("1", withTimeout(5_000) { submissions.await() })
    }

    @Test
    fun aPasswordRefusedWithAnErrorStopsWithoutPressingAgain() = runBlocking {
        val event = withTimeout(40_000) { open("refused-with-error.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
    }

    @Test
    fun aRefusalShownOnlyAsPlainTextStopsAsRefused() = runBlocking {
        val event = withTimeout(40_000) { open("refused-plain-text.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
    }

    @Test
    fun aRefusalShownOnTheUsernameBoxStopsAsRefused() = runBlocking {
        val event = withTimeout(40_000) { open("refused-username-box.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
    }

    @Test
    fun standingTextThatReadsLikeARefusalIsNotJudgedRefused() = runBlocking {
        // Not refused: the page answered nothing new, so the stop is unfinished and the password was pressed once.
        val event = withTimeout(45_000) { open("standing-help-text-signin.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED), event)
        val submissions = CompletableDeferred<String>()
        scenario.onActivity { bridge!!.webView.evaluateJavascript("presses") { submissions.complete(it) } }
        assertEquals("1", withTimeout(5_000) { submissions.await() })
    }

    @Test
    fun aRefusalIsDeliveredEvenWhenThePageHangsBeforeItsDiagnosticsAnswer() = runBlocking {
        val id = "fixture-hang"
        val before = diagnostics(id).toSet()
        val event = withTimeout(30_000) {
            open("refused-diagnostics-hang.html", headless = true, autoSignIn = saved(), programId = id).events.first()
        }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
        assertEquals("sign-in stopped (REFUSED); diagnostics unavailable: the page did not answer",
            awaitLine(id, "diagnostics unavailable", before))
    }

    @Test
    fun aVisiblePasswordRefusalIsKeptWhenThePageDeadlineWins() = runBlocking {
        // The fixture refuses synchronously; its 15 s refusal settle outlasts this page's deadline.
        val event = withTimeout(20_000) {
            open(
                "refused-with-error.html",
                headless = true,
                autoSignIn = saved(),
                scriptTimeoutMs = 10_000,
            ).events.first()
        }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
    }

    @Test
    fun aStandingNoticeAndAScreenReaderAnnouncementAreNotARefusedPassword() = runBlocking {
        val event = withTimeout(45_000) { open("standing-notice-signin.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED), event)
        val submissions = CompletableDeferred<String>()
        scenario.onActivity { bridge!!.webView.evaluateJavascript("presses") { submissions.complete(it) } }
        assertEquals("1", withTimeout(5_000) { submissions.await() })
    }

    @Test
    fun aLateSavedPasswordIsNotSubmittedTwice() = runBlocking {
        val existing = saved()
        val delayed = AutoSignInSupport(
            existing.plan,
            credentials = { delay(7_000); existing.credentials() },
            awaitCode = existing.awaitCode,
        )
        val event = withTimeout(45_000) {
            open("standing-notice-signin.html", headless = true, autoSignIn = delayed, scriptTimeoutMs = 20_000).events.first()
        }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED), event)
        val submissions = CompletableDeferred<String>()
        scenario.onActivity { bridge!!.webView.evaluateJavascript("presses") { submissions.complete(it) } }
        assertEquals("1", withTimeout(5_000) { submissions.await() })
    }

    @Test
    fun aRefusalShownByChangingAStandingNoticeStillStopsAsRefused() = runBlocking {
        val event = withTimeout(40_000) { open("refused-in-standing-notice.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.REFUSED), event)
    }

    @Test
    fun aUsernameMarkedInvalidWithoutAMessageIsNotARefusedPassword() = runBlocking {
        val event = withTimeout(45_000) { open("invalid-username-no-message.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNFINISHED), event)
        val submissions = CompletableDeferred<String>()
        scenario.onActivity { bridge!!.webView.evaluateJavascript("presses") { submissions.complete(it) } }
        assertEquals("1", withTimeout(5_000) { submissions.await() })
    }

    @Test
    fun loadingWordsInTheBalanceElementAreWaitedOutInsteadOfReadAsTheBalance() = runBlocking {
        val event = withTimeout(20_000) { open("loading-text-then-balance.html", headless = true).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun aSignedOutHomePageOpensTheSignInPageAndReadsTheBalance() = runBlocking {
        val event = withTimeout(40_000) {
            open("signed-out-home.html", headless = true, autoSignIn = saved(), login = "identity-first.html", scriptTimeoutMs = 15_000).events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun deltaSessionProbeRecognizesTheSignInFormWithoutWaitingOnTheHomePage() = runBlocking {
        val delta = com.bendourthe.milestone.data.catalog.StaticCatalogRepository().program("delta")!!
        val spec = (delta.syncCapability as SyncCapability.Automatic).spec as ExtractionSpec.Selector
        var homeLoads = 0
        val credentialReads = java.util.concurrent.atomic.AtomicInteger()
        val readOnly = AutoSignInSupport(AutoSignInPlan.NONE, { credentialReads.incrementAndGet(); null }, { null })
        val event = withTimeout(15_000) {
            open("signed-out-home.html", headless = true, autoSignIn = readOnly, login = "login-at-dashboard.html",
                checkSessionAtLogin = spec.checkSessionAtLogin, serve = { request ->
                    if (request.isForMainFrame && request.url.path.orEmpty().endsWith("/signed-out-home.html")) homeLoads++
                    loader.shouldInterceptRequest(request.url)
                }).events.first()
        }
        assertEquals(BridgeEvent.LoginRequired, event)
        assertEquals(0, homeLoads)
        assertEquals(0, credentialReads.get())
    }

    @Test
    fun aLiveSessionProbeRedirectsToTheDashboardWithoutSubmittingCredentials() = runBlocking {
        val credentialReads = java.util.concurrent.atomic.AtomicInteger()
        val readOnly = AutoSignInSupport(AutoSignInPlan.NONE, { credentialReads.incrementAndGet(); null }, { null })
        val mainRequests = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val event = withTimeoutOrNull(15_000) {
            open("dashboard.html", headless = true, autoSignIn = readOnly, login = "session-probe-redirect.html", checkSessionAtLogin = true,
                serve = { request ->
                    if (request.isForMainFrame) request.url.lastPathSegment?.takeIf {
                        it in setOf("session-probe-redirect.html", "dashboard.html")
                    }?.let(mainRequests::add)
                    loader.shouldInterceptRequest(request.url)
                }).events.first()
        }
        assertEquals("probe=${"session-probe-redirect.html" in mainRequests} dashboard=${"dashboard.html" in mainRequests}",
            BridgeEvent.Extracted(142_500), event)
        assertEquals(0, credentialReads.get())
    }

    @Test
    fun aPersonalOrBusinessChoiceAfterSignInPicksPersonal() = runBlocking {
        val event = withTimeout(30_000) { open("account-choice.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun aSaveDevicePromptThatWantsADeviceNameIsDeclinedAfterSignIn() = runBlocking {
        // Owner report 2026-12-18: Amex asked to save the device under a name after the texted code, and the sign-in stopped.
        val event = withTimeout(30_000) { open("save-device-prompt.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun aBalanceShownOnlyInAnAccountPanelIsReadAfterPressingItsButton() = runBlocking {
        val event = withTimeout(20_000) {
            open("panel-balance.html", headless = true, reveal = "[data-testid='account-drawer']").events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun theHiddenWebViewBehindTheAppKeepsDrawingSoAnimationFramesRun() = runBlocking {
        lateinit var activity: ComponentActivity
        scenario.onActivity { activity = it }
        val event = withTimeout(20_000) {
            ActivityWebViewHost(activity).withAttachedWebView { webView ->
                val hidden = LoginBridge(webView, fixtureProgram("after-frames.html", dashboard = "after-frames.html"), WebViewProfileBackend(), { loader.shouldInterceptRequest(it.url) }, headless = true)
                try {
                    hidden.start()
                    withTimeoutOrNull(15_000) { hidden.events.first() }
                } finally {
                    hidden.destroy(destroyWebView = false)
                }
            }
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun aTextedCodeBoxNamedOnlyByItsLabelGetsTheCodeAndSignsIn() = runBlocking {
        val texts = AutoSignInSupport(
            AutoSignInPlan(canFill = true, readTexts = true),
            credentials = { Credentials("12345678", "fixture-password", "") },
            awaitCode = { "123456" },
        )
        val event = withTimeout(30_000) {
            open("code-by-label.html", headless = true, autoSignIn = texts, textKeywords = setOf("fixture")).events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun aTextedCodeSplitIntoOneBoxPerDigitIsTypedDigitByDigit() = runBlocking {
        val texts = AutoSignInSupport(
            AutoSignInPlan(canFill = true, readTexts = true),
            credentials = { Credentials("12345678", "fixture-password", "") },
            awaitCode = { "123456" },
        )
        val event = withTimeout(30_000) {
            open("code-by-digits.html", headless = true, autoSignIn = texts, textKeywords = setOf("fixture")).events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test
    fun narrowNumericDigitBoxesWithNoLengthLimitAreACodeToo() = runBlocking {
        // United, 2026-12-21: six inputmode="numeric" boxes with no maxlength stopped the sign-in as unfinished.
        val texts = AutoSignInSupport(
            AutoSignInPlan(canFill = true, readTexts = true),
            credentials = { Credentials("12345678", "fixture-password", "") },
            awaitCode = { "123456" },
        )
        val event = withTimeout(30_000) {
            open("code-by-digits-unbounded.html", headless = true, autoSignIn = texts, textKeywords = setOf("fixture")).events.first()
        }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }


    @Test fun resumedVerificationReadsAuthorizedTextWithoutSubmittingCredentials() = runBlocking {
        var fills = 0
        val support = AutoSignInSupport(AutoSignInPlan(true, true),
            credentials = { fills++; Credentials("fixture", "fixture-password", "") }, awaitCode = { "123456" })
        val event = withTimeout(20_000) { open("resumed-code.html", headless = true,
            autoSignIn = support, textKeywords = setOf("fixture")).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
        assertEquals(0, fills)
    }

    @Test fun codeWithoutTextPermissionReportsCodeNeededInsteadOfWaitingForTimeout() = runBlocking {
        val event = withTimeout(10_000) { open("resumed-code.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE), event)
    }

    @Test fun unmaskedTextDeliveryOptionFollowsTheRenderedSendControl() = runBlocking {
        val support = AutoSignInSupport(AutoSignInPlan(true, true),
            credentials = { error("A verification-only page must not request a password") }, awaitCode = { "123456" })
        val event = withTimeout(20_000) { open("sms-delivery-choice.html", headless = true,
            autoSignIn = support, textKeywords = setOf("fixture")).events.first() }
        assertEquals(BridgeEvent.Extracted(9_876), event)
    }

    @Test fun confirmItsYouUsesExistingAuthorizedTextWithoutSettingUpEmail() = runBlocking {
        val support = AutoSignInSupport(AutoSignInPlan(true, true),
            credentials = { error("A resumed verification must not read a password") }, awaitCode = { "123456" })
        val opened = open("confirm-you-text-choice.html", headless = true, autoSignIn = support,
            textKeywords = setOf("fixture"), scriptTimeoutMs = 10_000)
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(20_000) { opened.events.first() })
        val setup = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("window.emailSetups") { setup.complete(it) } }
        assertEquals("0", withTimeout(5_000) { setup.await() })
    }

    @Test fun confirmItsYouDoesNotRequestTextWithoutExistingPermission() = runBlocking {
        val opened = open("confirm-you-text-choice.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 10_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE), withTimeout(15_000) { opened.events.first() })
        val actions = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("window.textRequests + window.emailSetups") { actions.complete(it) } }
        assertEquals("0", withTimeout(5_000) { actions.await() })
    }

    @Test fun settingUpEmailRequiresTheUserAndNeverClicksTheSetupControl() = runBlocking {
        val opened = open("confirm-you-email-setup.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 10_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.VERIFICATION_REQUIRED), withTimeout(15_000) { opened.events.first() })
        val setup = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("window.emailSetups") { setup.complete(it) } }
        assertEquals("0", withTimeout(5_000) { setup.await() })
    }

    @Test fun explicitEmailAndAuthenticatorCodeFieldsNeverWaitForOrEnterATextCode() = runBlocking {
        for (fixture in listOf("email-code.html", "authenticator-code.html")) {
            val support = AutoSignInSupport(AutoSignInPlan(true, true),
                credentials = { error("Must not read a password") }, awaitCode = { error("Must not wait for SMS") })
            val opened = open(fixture, headless = true, autoSignIn = support, textKeywords = setOf("fixture"), scriptTimeoutMs = 10_000)
            assertEquals(fixture, BridgeEvent.AutoSignInStopped(SignInStop.VERIFICATION_REQUIRED), withTimeout(15_000) { opened.events.first() })
            val submissions = CompletableDeferred<String>()
            scenario.onActivity { opened.webView.evaluateJavascript("window.submissions") { submissions.complete(it) } }
            assertEquals("0", withTimeout(5_000) { submissions.await() })
        }
    }

    @Test fun appApprovalWithoutATapIsReportedAsApprovalNeeded() = runBlocking {
        val event = withTimeout(10_000) { open("app-approval.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.APPROVAL_NEEDED), event)
    }

    @Test fun ambiguousTextDestinationsRequireTheUserRatherThanChoosingOne() = runBlocking {
        val event = withTimeout(10_000) { open("ambiguous-sms.html", headless = true, autoSignIn = saved()).events.first() }
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.VERIFICATION_REQUIRED), event)
    }


    @Test fun textDeliveryIsNotRequestedWhenReadingTextsIsOff() = runBlocking {
        val opened = open("sms-delivery-choice.html", headless = true, autoSignIn = saved())
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.NO_CODE), withTimeout(10_000) { opened.events.first() })
        val selected = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("document.querySelector('input').checked") { selected.complete(it) } }
        assertEquals("false", withTimeout(5_000) { selected.await() })
    }

    @Test fun aFormOwnedPasswordRouteSubmitWinsOverTheHeaderSignIn() = runBlocking {
        val opened = open("password-action.html", headless = true, autoSignIn = saved())
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(30_000) { opened.events.first() })
        val wrong = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("wrongPresses") { wrong.complete(it) } }
        assertEquals("0", withTimeout(5_000) { wrong.await() })
    }


    @Test fun aReadOnlyUsernameFirstPageReportsSignInWithoutSubmitting() = runBlocking {
        val opened = open("identity-only-login.html", headless = true)
        assertEquals(BridgeEvent.LoginRequired, withTimeout(8_000) { opened.events.first() })
        val count = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("submitCount") { count.complete(it) } }
        assertEquals("0", withTimeout(5_000) { count.await() })
    }

    @Test fun aNewsletterFieldDoesNotTurnACurrentAccountPageIntoASignIn() = runBlocking {
        val opened = open("newsletter-with-balance.html", headless = true)
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(8_000) { opened.events.first() })
    }

    @Test fun aPasswordFormWaitsForValidationBeforeItsSingleSubmit() = runBlocking {
        val opened = open("pending-validation.html", headless = true, autoSignIn = saved())
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(15_000) { opened.events.first() })
        val counts = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("[submitCount,ignoredCount].join(',')") { counts.complete(it) } }
        assertEquals("\"1,0\"", withTimeout(5_000) { counts.await() })
    }

    @Test fun aPageChangeCancelsThePendingPasswordSubmit() = runBlocking {
        val opened = open("cancel-pending-submit.html", headless = true, autoSignIn = saved())
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(8_000) { opened.events.first() })
        val count = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("submitCount") { count.complete(it) } }
        assertEquals("0", withTimeout(5_000) { count.await() })
    }

    @Test fun aDisabledFormSubmitWaitsRatherThanPressingTheHeaderSignIn() = runBlocking {
        val opened = open("disabled-form-submit.html", headless = true, autoSignIn = saved())
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(15_000) { opened.events.first() })
        val counts = CompletableDeferred<String>()
        scenario.onActivity { opened.webView.evaluateJavascript("[submitCount,wrongPresses].join(',')") { counts.complete(it) } }
        assertEquals("\"1,0\"", withTimeout(5_000) { counts.await() })
    }

    @Test fun formReadinessCountsDisabledControlsAndHiddenInvalidFields() = runBlocking {
        val opened = open("blocked-form-readiness.html")
        assertEquals(BridgeEvent.LoginRequired, withTimeout(15_000) { opened.events.first() })
        val counts = CompletableDeferred<String>()
        scenario.onActivity { opened.inspectFormReadiness { counts.complete(it) } }
        assertEquals("\"1,1,2,1,1,1,1,1,1,0\"", withTimeout(5_000) { counts.await() })
    }

    @Test fun formReadinessRejectsAnUnexpectedPageResult() = runBlocking {
        val opened = open("blocked-form-readiness.html")
        assertEquals(BridgeEvent.LoginRequired, withTimeout(15_000) { opened.events.first() })
        val armed = CompletableDeferred<Unit>()
        scenario.onActivity { opened.webView.evaluateJavascript("Array.prototype.join=function(){return 'fixture-sentinel'}") { armed.complete(Unit) } }
        withTimeout(5_000) { armed.await() }
        val counts = CompletableDeferred<String>()
        scenario.onActivity { opened.inspectFormReadiness { counts.complete(it) } }
        assertEquals("unavailable", withTimeout(5_000) { counts.await() })
    }

    @Test fun aHeadlessPageLoadRecordsStructureBeforeItsBalanceRead() = runBlocking {
        val log = File(app.noBackupFilesDir, "diagnostics.log")
        fun shapes() = if (log.exists()) log.readLines().filter { "fixture-load-shape loaded page shape " in it } else emptyList()
        val before = shapes().toSet()
        val opened = open("newsletter-with-balance.html", headless = true, programId = "fixture-load-shape")
        assertEquals(BridgeEvent.Extracted(9_876), withTimeout(15_000) { opened.events.first() })
        val shape = withTimeout(5_000) {
            var added = shapes().lastOrNull { it !in before }
            while (added == null) { delay(50); added = shapes().lastOrNull { it !in before } }
            added.substringAfterLast(": ")
        }
        assertEquals(true, Regex("\"\\d+(?:,\\d+){6},(?:loading|interactive|complete),\\d+\"").matches(shape))
    }

    // ---- v0.9.0 Phase 1: verification inventory and robot checks ----------------------------------------------

    /** Serves the fixtures and answers every other host (challenge providers) with an empty page, so nothing leaves the device. */
    private val offline: (WebResourceRequest) -> WebResourceResponse? = { request ->
        if (request.url.host == HOST) loader.shouldInterceptRequest(request.url)
        else WebResourceResponse("text/html", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
    }

    private fun diagnostics(programId: String): List<String> {
        val log = File(app.noBackupFilesDir, "diagnostics.log")
        return if (log.exists()) log.readLines().filter { " $programId " in it } else emptyList()
    }

    private suspend fun awaitLine(programId: String, marker: String, before: Set<String>): String = withTimeout(10_000) {
        var line = diagnostics(programId).lastOrNull { marker in it && it !in before }
        while (line == null) { delay(50); line = diagnostics(programId).lastOrNull { marker in it && it !in before } }
        line.substringAfter("$programId ")
    }

    @Test fun anApprovalOnlyPageWithANotificationLabelIsInventoriedAsAppApproval() = runBlocking {
        val id = "fixture-inv-approval"
        val before = diagnostics(id).toSet()
        open("amex-approval-send-notification.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 6_000, programId = id)
        assertEquals("methods=APP_APPROVAL:1 another=0 inventory=1", awaitLine(id, "methods=", before))
    }

    @Test fun everyMethodOnAListIsCountedOnceAndAnotherWayIsSeparate() = runBlocking {
        val id = "fixture-inv-all"
        val before = diagnostics(id).toSet()
        open("method-list-all.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 6_000, programId = id)
        assertEquals(
            "methods=APP_APPROVAL:1,SMS_CODE:1,EMAIL_CODE:1,VOICE_CALL:1,AUTHENTICATOR:1,PASSKEY:1 another=1 inventory=1",
            awaitLine(id, "methods=", before),
        )
    }

    @Test fun aCodeAlreadySentNamesBothChannels() = runBlocking {
        val id = "fixture-inv-sent"
        val before = diagnostics(id).toSet()
        val waiting = AutoSignInSupport(AutoSignInPlan(canFill = true, readTexts = true),
            credentials = { Credentials("owner@example.test", "fixture-password", "") }, awaitCode = { delay(5_000); null })
        open("code-sent-both.html", headless = true, autoSignIn = waiting, textKeywords = setOf("fixture"), scriptTimeoutMs = 8_000, programId = id)
        assertEquals("code-sent channels=SMS_CODE,EMAIL_CODE", awaitLine(id, "code-sent", before))
    }

    @Test fun aPushAlreadySentIsReportedWithoutAnyClick() = runBlocking {
        val id = "fixture-inv-pending"
        val before = diagnostics(id).toSet()
        open("approval-pending-auto.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 8_000, programId = id)
        // Since Phase 3 a push the site already sent is waited for, never clicked (D4).
        assertEquals("waiting for app approval up to 120 s", awaitLine(id, "waiting for app approval", before))
    }

    @Test fun anUnrecognizedVerificationStepStopsAsChangedSteps() = runBlocking {
        val opened = open("unknown-verification.html", headless = true, autoSignIn = saved(), scriptTimeoutMs = 8_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNKNOWN_STEP), withTimeout(12_000) { opened.events.first() })
    }

    private fun submits(bridge: LoginBridge): String {
        val result = CompletableDeferred<String>()
        scenario.onActivity { bridge.webView.evaluateJavascript("String(window.submits||0)+':'+((document.getElementById('p')||{}).value||'').length") { result.complete(it) } }
        return runBlocking { withTimeout(5_000) { result.await() } }
    }

    @Test fun aVisibleCheckboxChallengeStopsBeforeAnythingIsTyped() = runBlocking {
        val opened = open("captcha-checkbox.html", headless = true, autoSignIn = saved(), serve = offline, scriptTimeoutMs = 8_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.CHALLENGE), withTimeout(10_000) { opened.events.first() })
        assertEquals("\"0:0\"", submits(opened))
    }

    @Test fun anInvisibleBadgeAndASilentWidgetAreNotChallenges() = runBlocking {
        for (page in listOf("captcha-invisible-badge.html", "turnstile-noninteractive.html")) {
            val opened = open(page, headless = true, serve = offline, scriptTimeoutMs = 8_000)
            assertEquals(page, BridgeEvent.LoginRequired, withTimeout(10_000) { opened.events.first() })
        }
    }

    @Test fun aPressAndHoldPageIsAChallenge() = runBlocking {
        val opened = open("press-and-hold.html", headless = true, serve = offline, scriptTimeoutMs = 8_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.CHALLENGE), withTimeout(10_000) { opened.events.first() })
    }

    @Test fun aChallengeAfterThePasswordStopsWithoutASecondSubmission() = runBlocking {
        val opened = open("captcha-after-password.html", headless = true, autoSignIn = saved(), serve = offline, scriptTimeoutMs = 10_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.CHALLENGE), withTimeout(15_000) { opened.events.first() })
        assertEquals("\"1:0\"", submits(opened))
    }

    // ---- v0.9.0 Phase 2: method router with fallback -------------------------------------------------------

    private fun readsCodes(mail: Boolean = false, code: (com.bendourthe.milestone.sync.mfa.CodeRequest) -> String?) = AutoSignInSupport(
        AutoSignInPlan(canFill = true, readTexts = true, readMail = mail),
        credentials = { error("A verification-only page must not request a password") },
        awaitCode = { request -> code(request) },
    )

    private fun page(bridge: LoginBridge, script: String): String {
        val result = CompletableDeferred<String>()
        scenario.onActivity { bridge.webView.evaluateJavascript(script) { result.complete(it) } }
        return runBlocking { withTimeout(5_000) { result.await() } }
    }

    @Test fun approvalWithoutPresenceFallsBackThroughAnotherWayToATextedCode() = runBlocking {
        val opened = open("approval-then-another-way-sms.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes { "123456" }, scriptTimeoutMs = 15_000)
        assertEquals(BridgeEvent.Extracted(12_345), withTimeout(25_000) { opened.events.first() })
        assertEquals("\"0:1\"", page(opened, "String(window.approvals||0)+':'+String(window.textClicks||0)"))
        assertEquals(com.bendourthe.milestone.sync.mfa.VerificationMethod.SMS_CODE, opened.succeededMethod)
    }

    @Test fun aTextThatNeverArrivesFallsBackToAnEmailedCode() = runBlocking {
        val sources = mutableListOf<com.bendourthe.milestone.sync.mfa.CodeSource>()
        val opened = open("sms-no-code-then-email-list.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes(mail = true) { request ->
                sources += request.source
                if (request.source == com.bendourthe.milestone.sync.mfa.CodeSource.MAIL) "654321" else null
            }, scriptTimeoutMs = 15_000)
        assertEquals(BridgeEvent.Extracted(6_789), withTimeout(25_000) { opened.events.first() })
        assertEquals(listOf(com.bendourthe.milestone.sync.mfa.CodeSource.SMS, com.bendourthe.milestone.sync.mfa.CodeSource.MAIL), sources.toList())
        assertEquals(com.bendourthe.milestone.sync.mfa.VerificationMethod.EMAIL_CODE, opened.succeededMethod)
    }

    @Test fun aRejectedCodeStopsWithoutEnteringASecondCode() = runBlocking {
        val opened = open("code-rejected.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes { "111111" }, scriptTimeoutMs = 15_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.CODE_REJECTED), withTimeout(25_000) { opened.events.first() })
        assertEquals("\"1\"", page(opened, "String(window.submits||0)"))
    }

    @Test fun anAccountReportingButtonIsNeverPressed() = runBlocking {
        val opened = open("this-wasnt-me-only-submit.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes { null }, scriptTimeoutMs = 10_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.UNKNOWN_STEP), withTimeout(15_000) { opened.events.first() })
        assertEquals("\"0\"", page(opened, "String(window.reported||0)"))
    }

    @Test fun aPreselectedApprovalIsReplacedByTheChosenTextBeforeContinuing() = runBlocking {
        val opened = open("preselected-approval-radio.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes { null }, scriptTimeoutMs = 6_000)
        withTimeout(15_000) { opened.events.first() }
        assertEquals("\"sms\"", page(opened, "String(window.sent)"))
    }

    @Test fun anOptionInsertedLaterIsNeverPressedInPlaceOfTheChosenOne() = runBlocking {
        val opened = open("late-option-inserted.html", headless = true, textKeywords = setOf("fixture"),
            autoSignIn = readsCodes { null }, scriptTimeoutMs = 8_000)
        withTimeout(15_000) { opened.events.first() }
        delay(1_500)
        assertEquals(false, page(opened, "String(window.clicked||'')").contains("approval"))
    }

    // ---- v0.9.0 Phase 3: app approval with one tap ----------------------------------------------------------

    @Test fun anApprovalWithPresenceIsSentOnceAndWaitedForUntilTheAccountPage() = runBlocking {
        val opened = open("approval-wait-success.html", headless = true, autoSignIn = saved(), approvalAllowed = true, scriptTimeoutMs = 8_000)
        assertEquals(BridgeEvent.Extracted(4_321), withTimeout(30_000) { opened.events.first() })
        assertEquals("\"1\"", page(opened, "String(window.approvals||0)"))
        assertEquals(com.bendourthe.milestone.sync.mfa.VerificationMethod.APP_APPROVAL, opened.succeededMethod)
    }

    @Test fun anApprovalThatNeverComesEndsAsApprovalNeededWithOnePush() = runBlocking {
        val opened = open("approval-wait-never.html", headless = true, autoSignIn = saved(), approvalAllowed = true,
            approvalWaitMs = 4_000, scriptTimeoutMs = 3_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.APPROVAL_NEEDED), withTimeout(20_000) { opened.events.first() })
        assertEquals("\"1\"", page(opened, "String(window.approvals||0)"))
    }

    @Test fun aDeniedApprovalIsNeverSentAgain() = runBlocking {
        val opened = open("approval-denied.html", headless = true, autoSignIn = saved(), approvalAllowed = true, scriptTimeoutMs = 8_000)
        assertEquals(BridgeEvent.AutoSignInStopped(SignInStop.APPROVAL_NEEDED), withTimeout(20_000) { opened.events.first() })
        assertEquals("\"1\"", page(opened, "String(window.approvals||0)"))
    }

    @Test fun anApprovalOnAServiceOwnedDisplayCompletesAfterTheActivityStops() = runBlocking {
        val program = fixtureProgram("approval-wait-success.html", dashboard = "approval-wait-success.html")
        val source = com.bendourthe.milestone.sync.webview.HeadlessWebViewBalanceSource(
            WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) },
            autoSignIn = { _, _ -> saved() },
        )
        val host = com.bendourthe.milestone.sync.background.VirtualDisplayWebViewHost(app)
        val context = SignInContext(RefreshReason.MANUAL, program.programId, SignInDeadline()) { true }
        val result = scope.async(Dispatchers.Main) {
            kotlinx.coroutines.withContext(context) { source.fetch(program, host, 60_000, signIn = true) }
        }
        // The user switches to the issuer's app to approve: MileStone's own window stops.
        delay(2_000)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        assertEquals(com.bendourthe.milestone.domain.SyncResult.Success(4_321), withTimeout(40_000) { result.await() })
    }

    @Test fun aRefreshOverFixtureProgramsLogsEachStepsWaitAndWorkInsideItsBudget() = runBlocking {
        val fixtures = listOf("fixture-lane-a", "fixture-lane-b").map { fixtureProgram("dashboard.html").copy(programId = it) }
        val catalog = object : CatalogRepository {
            override val programs = fixtures
            override fun program(programId: String): Program? = fixtures.firstOrNull { it.programId == programId }
            override fun search(query: String) = fixtures
        }
        val host = com.bendourthe.milestone.sync.background.VirtualDisplayWebViewHost(app)
        val source = com.bendourthe.milestone.sync.webview.HeadlessWebViewBalanceSource(
            WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) },
            autoSignIn = { _, _ -> saved() },
        )
        val manager = SyncManager(accounts, sessions, catalog, source, scope, host = { host })
        val before = fixtures.flatMap { diagnostics(it.programId) }.toSet()
        fixtures.map { p -> scope.async(Dispatchers.Main) { manager.connect(p.programId, serviceHost = host) } }
            .forEach { assertEquals(SyncResult.Success(142_500), withTimeout(60_000) { it.await() }) }
        withTimeout(60_000) { manager.refreshAll(RefreshReason.MANUAL).join() }
        for (p in fixtures) {
            val steps = diagnostics(p.programId).filter { it !in before && " wait=" in it }.map { it.substringAfter("${p.programId} ") }
            steps.forEach { android.util.Log.i("LaneEvidence", "${p.programId} $it") }
            val signIn = steps.single { it.startsWith("sign-in wait=") }
            assertTrue(signIn, signIn.substringAfter("work=").toLong() < SyncManager.AUTO_SIGN_IN_TIMEOUT_MS)
            val read = steps.single { it.startsWith("session-read wait=") }
            assertTrue(read, read.substringAfter("work=").toLong() < SyncManager.FETCH_TIMEOUT_MS)
        }
    }

    @Test fun aKeepAliveReadOnASignInFormSignsInOnceAndTheNextRunReadsTheLiveSession() = runBlocking {
        val id = "fixture-keepalive"
        var program = fixtureProgram("external-submit.html", dashboard = "external-submit.html").copy(programId = id)
        val catalog = object : CatalogRepository {
            override val programs get() = listOf(program)
            override fun program(programId: String): Program? = program.takeIf { it.programId == programId }
            override fun search(query: String) = listOf(program)
        }
        val host = com.bendourthe.milestone.sync.background.VirtualDisplayWebViewHost(app)
        val source = com.bendourthe.milestone.sync.webview.HeadlessWebViewBalanceSource(
            WebViewProfileBackend(), interceptor = { loader.shouldInterceptRequest(it.url) },
            autoSignIn = { _, _ -> saved() },
        )
        var now = System.currentTimeMillis()
        accounts.addAccount(id, AccountStatus.CONNECTED, now - 3_600_000)
        sessions.markConnected(id, now - 3_600_000)
        val policy = com.bendourthe.milestone.sync.background.BackgroundSignInPolicy(sessions, accounts, { true },
            now = { java.time.LocalDateTime.of(2026, 12, 16, 10, 0) })
        val manager = SyncManager(accounts, sessions, catalog, source, scope, host = { host }, clock = { now },
            canSignInAutomatically = { true }, backgroundSignIn = policy)
        val before = diagnostics(id).toSet()
        // The issuer ended the session: the balance page shows its sign-in form.
        withTimeout(120_000) { manager.refreshAll(RefreshReason.KEEP_ALIVE).join() }
        assertEquals(9_876L, accounts.observeAccounts().first().single { it.programId == id }.balance)
        // The next keep-alive finds the session alive and reads the balance without signing in.
        program = program.copy(dashboardUrl = "https://$HOST/assets/fixtures/dashboard.html")
        now += 3_600_000
        withTimeout(60_000) { manager.refreshAll(RefreshReason.KEEP_ALIVE).join() }
        val lines = diagnostics(id).filter { it !in before }.map { it.substringAfter("$id ") }
        lines.filter { "signIn=true" in it || "background sign-in" in it || "refresh " in it }
            .forEach { android.util.Log.i("KeepAliveEvidence", "$id $it") }
        assertEquals(1, lines.count { it == "sign-in starting: reason=KEEP_ALIVE signIn=true" })
        assertEquals(1, lines.count { it == "background sign-in allowed" })
        assertEquals(142_500L, accounts.observeAccounts().first().single { it.programId == id }.balance)
    }

    private fun saved() = AutoSignInSupport(
        AutoSignInPlan(canFill = true, readTexts = false),
        credentials = { Credentials("owner@example.test", "fixture-password", "") },
        awaitCode = { null },
    )

    private object PassThroughAead : Aead {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray) = ciphertext
    }

    private companion object {
        const val HOST = "appassets.androidplatform.net"
    }
}
