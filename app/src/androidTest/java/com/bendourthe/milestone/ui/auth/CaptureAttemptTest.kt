package com.bendourthe.milestone.ui.auth

import android.content.ContextWrapper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry

@RunWith(AndroidJUnit4::class)
class CaptureAttemptTest {
    @get:Rule val folder = TemporaryFolder()
    private fun context() = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getFilesDir() = folder.root
    }
    private fun receipt() = Json.parseToJsonElement(folder.root.resolve(CaptureAttempt.FILE_NAME).readText()).jsonObject

    @Test fun recordsStartedAndFailedAttemptsUsingOnlyFixedDiagnosticFields() {
        assertTrue(CaptureAttempt.record(context(), CaptureAttempt.Status.STARTED))
        assertEquals("STARTED", receipt()["status"]!!.jsonPrimitive.content)
        assertTrue(CaptureAttempt.record(context(), CaptureAttempt.Status.FAILED, CaptureIssue.NOT_READY))
        val value = receipt()
        assertEquals(setOf("version", "status", "updated_at_ms", "issue"), value.keys)
        assertEquals("FAILED", value["status"]!!.jsonPrimitive.content)
        assertEquals("NOT_READY", value["issue"]!!.jsonPrimitive.content)
        assertTrue(value["updated_at_ms"]!!.jsonPrimitive.content.toLong() > 0)
    }

    @Test fun successfulSaveReplacesAStaleFailureWithoutRetainingItsReason() {
        assertTrue(CaptureAttempt.record(context(), CaptureAttempt.Status.FAILED, CaptureIssue.STALE))
        assertTrue(CaptureAttempt.record(context(), CaptureAttempt.Status.SAVED_MAIN))
        assertEquals("SAVED_MAIN", receipt()["status"]!!.jsonPrimitive.content)
        assertFalse(receipt().containsKey("issue"))
        assertEquals(1, folder.root.listFiles().orEmpty().size)
    }
}
