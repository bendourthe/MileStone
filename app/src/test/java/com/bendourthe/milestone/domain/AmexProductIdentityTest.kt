package com.bendourthe.milestone.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AmexProductIdentityTest {
    @Test fun aspireDoesNotBecomeTheGenericHiltonProduct() {
        for (name in listOf("Hilton Honors American Express Aspire Card", "Hilton Aspire"))
            assertEquals("card_amex_hilton_honors_aspire", CardProducts.match("amex", name)?.art)
        assertEquals("card_amex_hilton_honors", CardProducts.match("amex", "Hilton Honors American Express Card")?.art)
        assertEquals("card_amex_hilton_honors_surpass", CardProducts.match("amex", "Hilton Honors Surpass")?.art)
    }
}
