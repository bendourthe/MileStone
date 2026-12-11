package com.bendourthe.milestone.sync.webview

import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.bendourthe.milestone.domain.*
import com.bendourthe.milestone.sync.extract.BindingHasher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AmexOfferAddControlTest {
    @get:Rule val activity = ActivityScenarioRule(ComponentActivity::class.java)

    @Test fun onlyMatchingReservedOfferReceivesOneClick() = runBlocking {
        val product = "Hilton Honors American Express Aspire Card"
        val html = """
            <div data-testid="simple_switcher_selected_option_display" aria-label="Fixture card">
              <span data-testid="simple_switcher_display_name">$product</span>
              <span data-testid="simple_switcher_display_number_val">12345</span>
            </div>
            <script>
              const rows = ['a','b'].map(id => ({offerId:id, title:'Example '+id, offerType:'MERCHANT',
                enrollmentDetails:{status:'NOT_ENROLLED'}}));
              const props = {offersList:rows};
              for (const row of rows) {
                const button = document.createElement('button');
                button.textContent = '+';
                button.dataset.testid = 'merchantOfferListAddButton';
                let cursor = {};
                button['__reactFiber' + String.fromCharCode(36) + 'fixture'] = cursor;
                for (let depth=1; depth<=7; depth++) {
                  cursor.return = {}; cursor = cursor.return;
                  if (depth===5) cursor.key = row.offerId;
                  if (depth===7) cursor.memoizedProps = props;
                }
                button.onclick = () => { row.enrollmentDetails.status = 'ENROLLED'; button.remove(); };
                document.body.appendChild(button);
              }
            </script>
        """.trimIndent()
        lateinit var view: WebView
        val ready = CountDownLatch(1)
        activity.scenario.onActivity { owner ->
            view = WebView(owner)
            view.settings.javaScriptEnabled = true
            owner.setContentView(view)
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { ready.countDown() }
            }
            val page = "https://global.americanexpress.com/offers"
            view.loadDataWithBaseURL(page, html, "text/html", "UTF-8", page)
        }
        try {
            assertTrue(ready.await(20, TimeUnit.SECONDS))
            val reader = AmexOffersPageReader(view) { 1 }
            val card = requireNotNull(reader.selected())
            val keys = BindingHasher(ByteArray(32) { 2 })
            val source = OfferSourceKey("amex", OfferSourceKind.AMEX_CARD, keys.hash("amex:offers-card", "$product:12345"))
            fun target(id: String) = OfferActionTarget(OfferActionKey("amex", source.accountHash, keys.hash("amex:offer", id)),
                CardKey("amex","12345"), source, 1)
            assertFalse(reader.clickReserved(target("b"), card, keys) { false })
            assertFalse(reader.clickReserved(target("missing"), card, keys) { true })
            assertEquals(listOf("a","b"), requireNotNull(reader.available(card)).rows.map { it.id })
            activity.scenario.onActivity { view.evaluateJavascript("props.hasNextPage = true", null) }
            assertFalse(requireNotNull(reader.available(card)).complete)
            assertFalse(reader.clickReserved(target("b"), card, keys) { true })
            activity.scenario.onActivity { view.evaluateJavascript("props.hasNextPage = false; props.totalOffers = rows.length", null) }
            val reservedRow = requireNotNull(reader.available(card)).rows.single { it.id == "b" }
            activity.scenario.onActivity { view.evaluateJavascript("rows[1].title = 'Changed terms'", null) }
            assertFalse(reader.clickReserved(target("b"), card, keys, reservedRow) { true })
            activity.scenario.onActivity { view.evaluateJavascript("rows[1].title = 'Example b'", null) }
            assertTrue(reader.clickReserved(target("b"), card, keys, reservedRow) { true })
            assertFalse(reader.clickReserved(target("b"), card, keys) { true })
            assertEquals(listOf("a"), requireNotNull(reader.available(card)).rows.map { it.id })
            assertNull(reader.added(card))
            assertTrue(reader.clickReserved(target("a"), card, keys) { true })
            assertNull(reader.available(card))
            activity.scenario.onActivity {
                view.evaluateJavascript("""document.body.insertAdjacentHTML('beforeend',
                    '<main aria-busy="true"><p>No offers available for this card.</p></main>')""", null)
            }
            assertNull(reader.available(card))
            activity.scenario.onActivity { view.evaluateJavascript("document.querySelector('main').removeAttribute('aria-busy')", null) }
            val empty = requireNotNull(reader.available(card))
            assertTrue(empty.complete)
            assertTrue(empty.rows.isEmpty())
        } finally {
            activity.scenario.onActivity { owner -> owner.setContentView(FrameLayout(owner)); view.destroy() }
        }
    }
}
