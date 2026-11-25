package com.bendourthe.milestone.ui.auth

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChaseFrameEnvelopeTest {
    private val nonce = "a".repeat(32)
    private val html = "<html data-milestone-snapshot=\"open-shadow-v1\"><body>Fixture</body></html>"
    private fun wire(body: String = html) = buildJsonObject { put("version", 1); put("nonce", nonce); put("html", body) }.toString()

    @Test fun acceptsOnlyTheBoundedSnapshotFormatWithTheCurrentNonce() {
        assertEquals(html, ChaseFrameCapture.decode(wire(), nonce))
        assertNull(ChaseFrameCapture.decode(wire(), "b".repeat(32)))
        assertNull(ChaseFrameCapture.decode(wire(), "invalid"))
        assertFalse(ChaseFrameCapture.Result.Snapshot(html).toString().contains("Fixture"))
    }

    @Test fun rejectsUnknownDuplicateFieldsAndTrailingDocuments() {
        for (source in listOf(wire().dropLast(1) + ",\"origin\":\"trusted\"}", wire().dropLast(1) + ",\"nonce\":\"$nonce\"}", wire() + "{}")) {
            assertNull(ChaseFrameCapture.decode(source, nonce))
        }
    }

    @Test fun rejectsNullWrongTypesAndMissingFields() {
        for (source in listOf("null", "[]", "{}", "{\"version\":\"1\",\"nonce\":\"$nonce\",\"html\":null}", "{\"version\":1,\"nonce\":\"$nonce\",\"html\":false}")) {
            assertNull(ChaseFrameCapture.decode(source, nonce))
        }
    }

    @Test fun rejectsOversizedOrPartialHtmlWithoutReturningPageText() {
        assertNull(ChaseFrameCapture.decode(wire("<body>partial</body>"), nonce))
        assertNull(ChaseFrameCapture.decode(wire("<html>unmarked</html>"), nonce))
        assertNull(ChaseFrameCapture.decode(wire(html + "x".repeat(2_097_152)), nonce))
    }
}
