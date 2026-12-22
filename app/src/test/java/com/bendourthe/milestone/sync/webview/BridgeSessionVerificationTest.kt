package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.domain.ExtractionSpec
import com.bendourthe.milestone.domain.SelectorStrategy
import com.bendourthe.milestone.domain.SyncCapability
import com.bendourthe.milestone.domain.testProgram
import com.bendourthe.milestone.sync.extract.BridgeEvent
import com.bendourthe.milestone.sync.extract.BridgeProtocol
import com.bendourthe.milestone.sync.extract.SignInStop
import com.bendourthe.milestone.sync.mfa.CodeSource
import com.bendourthe.milestone.sync.mfa.VerificationMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.9.0 Phases 1 and 2: a hidden sign-in stops at a robot check and routes verification methods with fallback;
 * a visible sign-in only logs what pages offer (ADR-0012).
 */
class BridgeSessionVerificationTest {
    private val program = testProgram(
        "amex",
        capability = SyncCapability.Automatic(ExtractionSpec.Selector(SelectorStrategy.CSS, ".points", Regex("/account"), Regex("/login"))),
    ).copy(allowedHosts = setOf("www.americanexpress.com"), textKeywords = setOf("amex"))
    private val origin = "https://www.americanexpress.com"
    private var nonces = 0
    private var present = false

    private fun session(headless: Boolean = true, plan: AutoSignInPlan = AutoSignInPlan(canFill = true, readTexts = true)) =
        BridgeSession(program, headless = headless, autoSignIn = plan, approvalAllowedNow = { present }) { "nonce-${++nonces}" }
            .apply { send("""{"type":"ready"}""") }

    private fun BridgeSession.send(json: String) = onMessage(json, origin, isMainFrame = true)
    private fun BridgeSession.offer(id: Int, counts: String, another: Boolean = false) =
        send("""{"type":"methods","nonce":"nonce-$nonces","inventoryId":$id,"counts":{$counts},"anotherWay":$another}""")
    private fun BridgeSession.codeField() = send("""{"type":"code","nonce":"nonce-$nonces"}""")
    private fun stopped(why: SignInStop) = BridgeAction.Emit(BridgeEvent.AutoSignInStopped(why))
    private fun use(method: VerificationMethod, inventory: Int) =
        BridgeAction.UseMethod(method, BridgeProtocol.useMethodCommand("nonce-$nonces", method, inventory))

    @Test
    fun choosingATextedCodeMarksTheSignInAsTextingTheOwner() {
        // Owner request 2026-12-21: a text MileStone caused must be announced as MileStone's.
        val hidden = session()
        assertFalse(hidden.textCodeExpected)
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, """"SMS_CODE":1"""))
        assertTrue(hidden.textCodeExpected)
    }

    @Test
    fun aCodeBoxMarksATextEvenWhenTextsAreNotReadAndTheSignInStops() {
        val hidden = session(plan = AutoSignInPlan(canFill = true, readTexts = false))
        assertEquals(stopped(SignInStop.NO_CODE), hidden.codeField())
        assertTrue("The issuer texted before MileStone stopped", hidden.textCodeExpected)
    }

    @Test
    fun onlyATextedChannelCountsWhenThePageReportsACodeSent() {
        val email = session()
        email.send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["EMAIL_CODE"]}""")
        assertFalse(email.textCodeExpected)
        val text = session()
        text.send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["SMS_CODE"]}""")
        assertTrue(text.textCodeExpected)
    }

    @Test
    fun aHiddenSignInStopsAtTheFirstRobotCheck() {
        val hidden = session()
        assertEquals(stopped(SignInStop.CHALLENGE), hidden.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""))
        assertTrue(hidden.finished)
        assertNull(hidden.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""))
    }

    @Test
    fun aVisibleSignInLeavesTheRobotCheckToTheUserAndOnlyLogsOffers() {
        val visible = session(headless = false)
        assertNull(visible.send("""{"type":"challenge","nonce":"nonce-$nonces"}"""))
        assertEquals(BridgeAction.Log("methods=APP_APPROVAL:1,SMS_CODE:2 another=1 inventory=2"), visible.offer(2, """"SMS_CODE":2,"APP_APPROVAL":1""", another = true))
        assertFalse(visible.finished)
    }

    @Test
    fun aRobotCheckTurnsSwipesOffUntilTheNextPageOrAHistoryMove() {
        val visible = session(headless = false)
        assertFalse(visible.challengeShown)
        visible.send("""{"type":"challenge","nonce":"nonce-$nonces"}""")
        assertTrue(visible.challengeShown)
        visible.onHistoryMove()
        assertFalse(visible.challengeShown)
        visible.send("""{"type":"challenge","nonce":"nonce-$nonces"}""")
        visible.onNavigated("https://example.test/next")
        assertFalse(visible.challengeShown)
    }

    @Test
    fun aTextedCodeIsChosenOverApprovalAndWaitsTheFullTimeWithNoFallback() {
        val hidden = session()
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, """"APP_APPROVAL":1,"SMS_CODE":1"""))
        // Approval needs presence, which this run lacks, so the texted code is the last method: 120 s.
        assertEquals(BridgeAction.AwaitCode(CodeSource.SMS, AutoSignInSupport.CODE_WAIT_MS), hidden.codeField())
    }

    @Test
    fun anEmailedCodeIsNeverChosenWhileMailIsNotRead() {
        // v0.9.0 decision 6.1: saved sign-ins never read mail, so email is not a fallback either.
        val hidden = session()
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, """"SMS_CODE":1,"EMAIL_CODE":1"""))
        assertEquals(BridgeAction.AwaitCode(CodeSource.SMS, AutoSignInSupport.CODE_WAIT_MS), hidden.codeField())
        val emailOnly = session()
        org.junit.Assert.assertNotEquals(use(VerificationMethod.EMAIL_CODE, 1), emailOnly.offer(1, """"EMAIL_CODE":1"""))
    }

    @Test
    fun aMissingTextFallsBackToEmailThenStopsWithoutRepeatingAMethod() {
        val hidden = session(plan = AutoSignInPlan(canFill = true, readTexts = true, readMail = true))
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, """"SMS_CODE":1,"EMAIL_CODE":1"""))
        // An emailed code remains, so the text gets the shorter window.
        assertEquals(BridgeAction.AwaitCode(CodeSource.SMS, AutoSignInSupport.SMS_WAIT_WITH_FALLBACK_MS), hidden.codeField())
        assertEquals(BridgeAction.Reply(BridgeProtocol.anotherWayCommand("nonce-$nonces", 0)), hidden.codeUnavailable())
        assertEquals(use(VerificationMethod.EMAIL_CODE, 2), hidden.offer(2, """"SMS_CODE":1,"EMAIL_CODE":1"""))
        assertEquals(BridgeAction.AwaitCode(CodeSource.MAIL, AutoSignInSupport.EMAIL_WAIT_MS),
            hidden.send("""{"type":"verification","nonce":"nonce-$nonces"}"""))
        assertEquals(stopped(SignInStop.NO_CODE), hidden.codeUnavailable())
    }

    @Test
    fun approvalWithoutPresenceStopsForTheUserAndWithPresenceIsChosen() {
        assertEquals(stopped(SignInStop.APPROVAL_NEEDED), session().offer(1, """"APP_APPROVAL":1"""))
        present = true
        val withPresence = session()
        assertEquals(use(VerificationMethod.APP_APPROVAL, 1), withPresence.offer(1, """"APP_APPROVAL":1"""))
    }

    @Test
    fun noFourthMethodIsChosenAfterThree() {
        present = true
        val hidden = session(plan = AutoSignInPlan(canFill = true, readTexts = true, readMail = true))
        val every = """"SMS_CODE":1,"EMAIL_CODE":1,"APP_APPROVAL":1"""
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, every))
        assertEquals(use(VerificationMethod.EMAIL_CODE, 2), hidden.offer(2, every))
        assertEquals(use(VerificationMethod.APP_APPROVAL, 3), hidden.offer(3, every))
        // While the approval is awaited the same offer is only logged; when it expires nothing is left to try.
        assertTrue(hidden.offer(4, every) is BridgeAction.Log)
        assertEquals(stopped(SignInStop.APPROVAL_NEEDED), hidden.approvalExpired())
    }

    @Test
    fun aRejectedCodeAndAnUnknownStepStopAtOnce() {
        assertEquals(stopped(SignInStop.CODE_REJECTED),
            session().send("""{"type":"methodResult","nonce":"nonce-$nonces","method":"SMS_CODE","outcome":"REJECTED"}"""))
        assertEquals(stopped(SignInStop.UNKNOWN_STEP), session().send("""{"type":"unknownStep","nonce":"nonce-$nonces"}"""))
        assertEquals(stopped(SignInStop.UNKNOWN_STEP), session().offer(1, ""))
    }

    @Test
    fun theLearnedMethodGoesFirstAndOnlyABalanceRecordsTheOneThatWorked() {
        val hidden = session(plan = AutoSignInPlan(canFill = true, readTexts = true, readMail = true, preferred = VerificationMethod.EMAIL_CODE))
        assertEquals(use(VerificationMethod.EMAIL_CODE, 1), hidden.offer(1, """"SMS_CODE":1,"EMAIL_CODE":1"""))
        assertNull(hidden.succeededMethod)
        hidden.send("""{"type":"balance","raw":"1,000","matchCount":1,"nonce":"nonce-$nonces"}""")
        assertEquals(VerificationMethod.EMAIL_CODE, hidden.succeededMethod)
    }

    @Test
    fun aCodeAlreadySentWaitsOnTheChannelMileStoneMayRead() {
        assertEquals(BridgeAction.AwaitCode(CodeSource.SMS, AutoSignInSupport.CODE_WAIT_MS),
            session().send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["EMAIL_CODE","SMS_CODE"]}"""))
        assertEquals(stopped(SignInStop.NO_CODE),
            session(plan = AutoSignInPlan(canFill = true, readTexts = false)).send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["SMS_CODE"]}"""))
    }

    @Test
    fun aCodeSentReportThatSettlesAfterTheCodeWasEnteredIsOnlyLogged() {
        val hidden = session()
        assertEquals(use(VerificationMethod.SMS_CODE, 1), hidden.offer(1, """"SMS_CODE":1"""))
        assertEquals(BridgeAction.AwaitCode(CodeSource.SMS, AutoSignInSupport.CODE_WAIT_MS), hidden.codeField())
        hidden.codeCommand("123456")
        assertEquals(BridgeAction.Log("code-sent channels=SMS_CODE"),
            hidden.send("""{"type":"codeSent","nonce":"nonce-$nonces","channels":["SMS_CODE"]}"""))
        assertFalse(hidden.finished)
    }

    @Test
    fun aChosenApprovalIsWaitedForAndAnExpiryOrDenialNeverResendsIt() {
        present = true
        val waiting = session()
        assertEquals(use(VerificationMethod.APP_APPROVAL, 1), waiting.offer(1, """"APP_APPROVAL":1"""))
        // A page timeout during the wait re-arms the page instead of ending the sign-in.
        assertTrue(waiting.send("""{"type":"timeout","nonce":"nonce-$nonces"}""") is BridgeAction.Reply)
        assertEquals(stopped(SignInStop.APPROVAL_NEEDED), waiting.approvalExpired())

        val denied = session()
        assertEquals(use(VerificationMethod.APP_APPROVAL, 1), denied.offer(1, """"APP_APPROVAL":1"""))
        assertEquals(stopped(SignInStop.APPROVAL_NEEDED),
            denied.send("""{"type":"methodResult","nonce":"nonce-$nonces","method":"APP_APPROVAL","outcome":"DENIED"}"""))
    }

    @Test
    fun aPushTheSiteAlreadySentIsWaitedForWithoutPressingAnything() {
        val hidden = session()
        assertEquals(BridgeAction.AwaitApproval(), hidden.send("""{"type":"approvalPending","nonce":"nonce-$nonces"}"""))
        assertEquals(BridgeAction.Log("approval-pending"), hidden.send("""{"type":"approvalPending","nonce":"nonce-$nonces"}"""))
        hidden.send("""{"type":"balance","raw":"2,000","matchCount":1,"nonce":"nonce-$nonces"}""")
        assertEquals(VerificationMethod.APP_APPROVAL, hidden.succeededMethod)
    }

    @Test
    fun anExpiredApprovalFallsBackToAnotherAllowedMethod() {
        present = true
        val hidden = session(plan = AutoSignInPlan(canFill = true, readTexts = true, preferred = VerificationMethod.APP_APPROVAL))
        assertEquals(use(VerificationMethod.APP_APPROVAL, 1), hidden.offer(1, """"APP_APPROVAL":1,"SMS_CODE":1"""))
        assertEquals(BridgeAction.Reply(BridgeProtocol.anotherWayCommand("nonce-$nonces", 0)), hidden.approvalExpired())
    }
}
