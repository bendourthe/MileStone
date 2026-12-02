package com.bendourthe.milestone.ui.auth

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CaptureSavedBenefitsControlTest {
    @get:Rule val temporary = TemporaryFolder()
    private val control = "syntheticAccountABC"
    private fun snapshot(inputs: String = "<input type=\"radio\" id=\"$control\" checked>", count: String = "1") =
        "<html data-milestone-snapshot=\"open-shadow-v1\" data-milestone-benefits-selected-control-count=\"$count\"><body data-testid=\"benefits-hub-page\"><div data-testid=\"card-selector-sheet\">$inputs</div></body></html>"
    private fun save(name: String, html: String) = temporary.root.resolve(name).apply { writeText(html) }

    @Test fun readsSelectedControlFromTheKnownSerializedFormat() {
        save("chase-1000000000000.html", snapshot())
        assertEquals(control, captureSavedBenefitsControl(temporary.root))
    }

    @Test fun ignoresNewerOffersAndOtherProgramFiles() {
        save("chase-1000000000000.html", snapshot())
        save("chase-1000000000001.html", "<html data-milestone-snapshot=\"open-shadow-v1\"><body>Offers</body></html>")
        save("amex-1000000000002.html", snapshot().replace(control, "syntheticOtherAccount"))
        assertEquals(control, captureSavedBenefitsControl(temporary.root))
    }

    @Test fun latestAmbiguityDoesNotFallBackToAnOlderCard() {
        save("chase-1000000000000.html", snapshot())
        save("chase-1000000000001.html", snapshot(count = "2"))
        assertNull(captureSavedBenefitsControl(temporary.root))
    }

    @Test fun refusesMultipleCheckedControlsAndAttributeImitations() {
        val file = save("chase-1000000000000.html", snapshot())
        file.writeText(snapshot("<input type=\"radio\" id=\"$control\" checked><input type=\"radio\" id=\"syntheticOtherAccount\" checked>"))
        assertNull(captureSavedBenefitsControl(temporary.root))
        file.writeText(snapshot("<input type=\"radio\" id=\"$control\" title=\" checked \" >"))
        assertNull(captureSavedBenefitsControl(temporary.root))
        file.writeText(snapshot("<input type=\"radio\" id=\"$control\" id=\"syntheticOtherAccount\" checked>"))
        assertNull(captureSavedBenefitsControl(temporary.root))
    }

    @Test fun refusesLegacyOversizedAndDisplayOnlyEvidence() {
        val file = save("chase-1000000000000.html", snapshot().replace("open-shadow-v1", "legacy"))
        assertNull(captureSavedBenefitsControl(temporary.root))
        file.writeText(snapshot().replace(control, "1234"))
        assertNull(captureSavedBenefitsControl(temporary.root))
        file.writeText("x".repeat(2_105_345))
        assertNull(captureSavedBenefitsControl(temporary.root))
    }

    @Test fun emptyDirectoryHasNoBinding() {
        assertNull(captureSavedBenefitsControl(temporary.root))
    }
}
