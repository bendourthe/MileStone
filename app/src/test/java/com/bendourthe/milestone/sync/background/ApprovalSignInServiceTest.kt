package com.bendourthe.milestone.sync.background

import android.content.Intent
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ApprovalSignInServiceTest {
    @Test
    fun aStartTheServiceIgnoresStillEntersTheForegroundSoAndroidNeverEndsTheApp() {
        // A start it ignores (no program, or a second Approve tap while a sign-in runs) leaves through the same early
        // return; Android requires startForeground for every startForegroundService call.
        val controller = Robolectric.buildService(ApprovalSignInService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(), 0, 1)
        assertNotNull(shadowOf(service).lastForegroundNotification)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }
}
