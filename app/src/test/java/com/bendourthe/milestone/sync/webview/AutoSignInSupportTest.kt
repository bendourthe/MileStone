package com.bendourthe.milestone.sync.webview

import com.bendourthe.milestone.data.credentials.Credentials
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSignInSupportTest {
    @Test fun manualSignInNeverLooksUpTheSavedPasswordAndKeepsAuthorizedCodeReading() = runBlocking {
        var lookups = 0
        var requested: com.bendourthe.milestone.sync.mfa.CodeRequest? = null
        val saved = AutoSignInSupport(AutoSignInPlan(true, true),
            credentials = { lookups++; Credentials("fixture", "fixture-password", "") },
            awaitCode = { request -> requested = request; "123456" })
        val manual = saved.forManualSignIn()
        assertFalse(manual.plan.canFill)
        assertTrue(manual.plan.readTexts)
        assertNull(manual.credentials())
        assertEquals(0, lookups)
        val request = com.bendourthe.milestone.sync.mfa.CodeRequest(com.bendourthe.milestone.sync.mfa.CodeSource.SMS, 60_000, 42L)
        assertEquals("123456", manual.awaitCode(request))
        assertEquals(request, requested)
        assertTrue(saved.plan.canFill)
    }

    @Test fun manualSignInDoesNotGrantTextPermission() {
        val saved = AutoSignInSupport(AutoSignInPlan(true, false), { null }, { null })
        assertEquals(AutoSignInPlan.NONE, saved.forManualSignIn().plan)
    }

    @Test fun absentSupportRemainsAbsent() {
        assertSame(AutoSignInSupport.NONE, AutoSignInSupport.NONE.forManualSignIn())
    }
}
