package com.bendourthe.milestone.sync.webview

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class AmexOfferExpirationTest {
    @Test fun onlyUnambiguousFullDatesCanExpireAnOffer() {
        val day = LocalDate.of(2028, 2, 29).toEpochDay()
        for (label in listOf("2028-02-29", "Expires on 2/29/2028", "Ends Feb 29, 2028", "February 29, 2028")) {
            assertEquals(day, AmexOffersSource.expiryDay(label))
        }
        for (label in listOf(null, "", "Expires tomorrow", "Ends 2/29/2027", "Dec 31", "Through 12/9 or later")) {
            assertNull(AmexOffersSource.expiryDay(label))
        }
    }
}
