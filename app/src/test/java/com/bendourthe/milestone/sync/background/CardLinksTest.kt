package com.bendourthe.milestone.sync.background

import android.app.Application
import android.content.Intent
import android.os.BadParcelableException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bendourthe.milestone.domain.CardKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** MainActivity is exported, so only a reminder's own intent may choose a card page (G31). */
@RunWith(AndroidJUnit4::class)
class CardLinksTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val gold = CardKey("amex", "71008")

    private fun read(intent: Intent?) = CardLinks.cardOf(app, intent) { it == "amex" }

    @Test
    fun aRemindersOwnIntentNamesItsCard() {
        assertEquals(gold, read(CardLinks.intent(app, gold)))
        assertEquals("a later reminder keeps the same token", gold, read(CardLinks.intent(app, gold)))
    }

    @Test
    fun itReachesTheRunningAppWithoutClearingIt() {
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            CardLinks.intent(app, gold).flags,
        )
    }

    @Test
    fun anotherAppsIntentIsIgnored() {
        assertNull(read(null))
        assertNull(read(Intent(Intent.ACTION_MAIN)))
        assertNull("no token", read(CardLinks.intent(app, gold).apply { removeExtra(CardLinks.EXTRA_TOKEN) }))
        assertNull("wrong token", read(CardLinks.intent(app, gold).putExtra(CardLinks.EXTRA_TOKEN, "guess")))
    }

    @Test
    fun anUnknownProgramOrMalformedCardIsIgnored() {
        assertNull(read(CardLinks.intent(app, CardKey("unknown", "71008"))))
        assertNull(read(CardLinks.intent(app, gold).putExtra(CardLinks.EXTRA_LAST_DIGITS, "../x")))
        assertNull(read(CardLinks.intent(app, gold).apply { removeExtra(CardLinks.EXTRA_LAST_DIGITS) }))
    }

    @Test
    fun anExtraThatCannotBeUnpackedIsIgnored() {
        val hostile = object : Intent(CardLinks.ACTION_OPEN_CARD) {
            override fun getStringExtra(name: String?): String? = throw BadParcelableException("unknown class")
        }
        assertNull(read(hostile))
    }
}
