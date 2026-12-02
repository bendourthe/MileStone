package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.data.catalog.StaticCatalogRepository
import com.bendourthe.milestone.sync.extract.BridgeEvent
import org.junit.Assert.*
import org.junit.Test

class DeltaSessionProbeTest {
    private val catalog = StaticCatalogRepository()
    private val delta = catalog.program("delta")!!
    private fun session() = BridgeSession(delta, headless = true, autoSignIn = AutoSignInPlan.NONE) { "fixture-nonce" }

    @Test fun deltaChecksTheExistingSessionAtTheIssuerLoginRouteWithoutCredentialPermission() {
        val session = session()
        assertEquals(delta.loginUrl, session.firstUrl)
        assertFalse(session.signInSubmitted)
    }

    @Test fun aVisibleSignInFormReportsReconnectInsteadOfFillingInTheReadOnlyProbe() {
        val session = session()
        assertEquals(delta.loginUrl, session.firstUrl)
        session.onNavigated(session.firstUrl)
        assertTrue(session.onMessage("""{"type":"ready"}""", "https://www.delta.com", true) is BridgeAction.Reply)
        assertEquals(BridgeAction.Emit(BridgeEvent.LoginRequired), session.onMessage(
            """{"type":"login","nonce":"fixture-nonce"}""", "https://www.delta.com", true))
        assertFalse(session.signInSubmitted)
    }

    @Test fun anExistingSessionCanRedirectToTheDashboardAndReadNormally() {
        val session = session()
        assertEquals(delta.loginUrl, session.firstUrl)
        session.onNavigated(delta.dashboardUrl)
        session.onMessage("""{"type":"ready"}""", "https://www.delta.com", true)
        assertEquals(BridgeAction.Emit(BridgeEvent.Extracted(9876)), session.onMessage(
            """{"type":"balance","raw":"9876","matchCount":1,"nonce":"fixture-nonce"}""", "https://www.delta.com", true))
        assertFalse(session.signInSubmitted)
    }

    @Test fun unrelatedProgramsKeepTheirReadOnlyDashboardEntry() {
        val program = catalog.program("chase")!!
        assertEquals(program.dashboardUrl, BridgeSession(program, headless = true, autoSignIn = AutoSignInPlan.NONE).firstUrl)
    }
}
